#include <jni.h>
#include <llama.h>
#include <whisper.h>
#include <algorithm>
#include <atomic>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
std::atomic_bool stopped{false};
std::once_flag backend;
bool aborted(void*) { return stopped.load(); }
bool progress(float, void*) { return !stopped.load(); }

std::string str(JNIEnv* env, jbyteArray data) {
    std::string s(env->GetArrayLength(data), 0);
    env->GetByteArrayRegion(data, 0, s.size(), reinterpret_cast<jbyte*>(s.data()));
    return s;
}
jbyteArray bytes(JNIEnv* env, const std::string& s) {
    auto data = env->NewByteArray(s.size());
    if (data) env->SetByteArrayRegion(data, 0, s.size(), reinterpret_cast<const jbyte*>(s.data()));
    return data;
}
void fail(JNIEnv* env, const char* what) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), what);
}
void require(bool ok, const char* what) {
    if (!ok) throw std::runtime_error(what);
}
using Model = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
Model openModel(const std::string& path, bool inspect) {
    std::call_once(backend, [] { llama_backend_init(); });
    auto p = llama_model_default_params();
    p.n_gpu_layers = 0;
    p.vocab_only = inspect;
    p.progress_callback = progress;
    Model model(llama_model_load_from_file(path.c_str(), p), llama_model_free);
    require(model != nullptr, "GGUF load failed");
    char arch[64]{};
    llama_model_meta_val_str(model.get(), "general.architecture", arch, sizeof arch);
    require(std::string(arch) == "qwen2" || std::string(arch) == "qwen3", "Expected Qwen2/3");
    require(llama_model_chat_template(model.get(), nullptr), "Missing chat template");
    return model;
}
}

extern "C" JNIEXPORT void JNICALL Java_ai_nexus_Native_abort(JNIEnv*, jobject, jboolean value) {
    stopped.store(value);
}
extern "C" JNIEXPORT void JNICALL Java_ai_nexus_Native_inspect(JNIEnv* env, jobject, jbyteArray path) {
    try { openModel(str(env, path), true); }
    catch (const std::exception& e) { fail(env, e.what()); }
}

extern "C" JNIEXPORT void JNICALL Java_ai_nexus_Native_generate(
    JNIEnv* env, jobject, jbyteArray path, jbyteArray system, jbyteArray input,
    jint context, jint limit, jint threads, jfloat temp, jfloat top, jobject sink) {
    try {
        auto model = openModel(str(env, path), false);
        auto p = llama_context_default_params();
        p.n_ctx = context;
        p.n_batch = 256;
        p.n_threads = p.n_threads_batch = threads;
        p.abort_callback = aborted;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(
            llama_init_from_model(model.get(), p), llama_free);
        require(ctx != nullptr, "Context allocation failed");
        auto sys = str(env, system), user = str(env, input);
        llama_chat_message messages[] = {{"system", sys.c_str()}, {"user", user.c_str()}};
        const char* tmpl = llama_model_chat_template(model.get(), nullptr);
        std::string prompt(2 * (sys.size() + user.size()) + 2048, 0);
        int n = llama_chat_apply_template(tmpl, messages, 2, true, prompt.data(), prompt.size());
        require(n > 0 && n < (int)prompt.size(), "Unsupported template");
        prompt.resize(n);
        char arch[64]{};
        llama_model_meta_val_str(model.get(), "general.architecture", arch, sizeof arch);
        if (std::string(arch) == "qwen3") prompt += "<think>\n\n</think>\n\n";
        auto vocab = llama_model_get_vocab(model.get());
        std::vector<llama_token> tokens(context);
        n = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), context, true, true);
        require(n > 0 && n < context, "Context full");
        auto onPiece = env->GetMethodID(env->GetObjectClass(sink), "piece", "([B)V");
        if (!onPiece) return;
        // Empty piece marks load completion, before prompt evaluation.
        env->CallVoidMethod(sink, onPiece, bytes(env, ""));
        for (int i = 0; i < n && !stopped; i += 256) {
            auto batch = llama_batch_get_one(tokens.data() + i, std::min(256, n - i));
            require(llama_decode(ctx.get(), batch) == 0, "Prompt decode failed");
        }
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(top, 1));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(temp));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
        for (int i = 0; i < limit && n+i < context && !stopped; ++i) {
            auto token = llama_sampler_sample(sampler.get(), ctx.get(), -1);
            if (llama_vocab_is_eog(vocab, token)) break;
            char buf[4096];
            int size = llama_token_to_piece(vocab, token, buf, sizeof buf, 0, false);
            require(size >= 0, "Invalid token");
            if (size) {
                auto data = bytes(env, std::string(buf, size));
                if (!data) return;
                env->CallVoidMethod(sink, onPiece, data);
                env->DeleteLocalRef(data);
                if (env->ExceptionCheck()) return;
            }
            require(llama_decode(ctx.get(), llama_batch_get_one(&token, 1)) == 0, "Decode failed");
        }
    } catch (const std::exception& e) { fail(env, e.what()); }
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_ai_nexus_Native_transcribe(
    JNIEnv* env, jobject, jbyteArray path, jfloatArray samples, jbyteArray language, jint threads) {
    try {
        auto cp = whisper_context_default_params();
        cp.use_gpu = false;
        std::unique_ptr<whisper_context, decltype(&whisper_free)> ctx(
            whisper_init_from_file_with_params(str(env, path).c_str(), cp), whisper_free);
        require(ctx && whisper_is_multilingual(ctx.get()), "Expected multilingual Whisper");
        std::vector<float> pcm(env->GetArrayLength(samples));
        env->GetFloatArrayRegion(samples, 0, pcm.size(), pcm.data());
        auto lang = str(env, language);
        auto p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        p.language = lang.c_str();
        p.n_threads = threads;
        p.print_realtime = p.print_progress = p.print_timestamps = p.print_special = false;
        p.no_context = true;
        p.abort_callback = aborted;
        require(whisper_full(ctx.get(), p, pcm.data(), pcm.size()) == 0, "Whisper decode failed");
        std::string result;
        for (int i=0; i<whisper_full_n_segments(ctx.get()); ++i)
            result += whisper_full_get_segment_text(ctx.get(), i);
        return bytes(env, result);
    } catch (const std::exception& e) { fail(env, e.what()); return nullptr; }
}
