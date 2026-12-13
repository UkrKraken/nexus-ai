package ai.nexus

import android.Manifest
import android.app.ActivityManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import java.time.*
import kotlinx.coroutines.*

@Composable fun Models(vm: Assistant) = with(vm) {
    var sha by remember { mutableStateOf("") }
    Panel {
        Heading("Qwen · CPU / GGUF")
        Text("Qwen3 1.7B Q4_K_M · ≈ 1,1 ГБ\nQwen2.5 Instruct 0.5B / 1.5B · ≈ 0,4 / 1 ГБ")
        Hint("Только доверенные пакеты. Инструкции и лицензии в MODEL_SETUP.md. Загрузки по сети отключены.")
        Field(sha,"SHA-256 · необязательно") { sha = it.trim() }
        DocumentButton("GGUF",vm,"llm",sha)
    }
    Panel {
        Heading("Whisper · Piper · OCR · OSM")
        Hint("Whisper tiny / base multilingual, Piper в ZIP, tessdata 4.1.0, карты .nexusmap")
        Actions {
            listOf("asr" to "Whisper","voice" to "Piper","map" to "Карта","rus" to "rus","ukr" to "ukr","eng" to "eng").forEach {
                DocumentButton(it.second,vm,it.first,sha)
            }
        }
        Hint("Свободно " + (app.filesDir.usableSpace shr 20) + " MiB")
    }
    packs.forEach { p ->
        Panel {
            Heading(p.key)
            SelectionContainer { Hint((p.size shr 20).toString() + " MiB · SHA-256 " + p.sha) }
            Actions {
                Btn(if (pack(p.kind)==p) "✓" else "Выбрать",!busy) { choose(p) }
                Confirm("Удалить","Удалить пакет?") { launchTask {
                    if (p.kind=="map") clearRegion()
                    check(files.directory(p).deleteRecursively())
                    dao.drop(p)
                } }
            }
        }
    }
}
@Composable fun Settings(vm: Assistant) = with(vm) {
    @Composable fun choices(key: String, items: List<String>, default: String) {
        Actions { items.forEach { item ->
            FilterChip(selected = get(key,default)==item, onClick = { set(key,item) },label = { Text(item) })
        } }
    }
    Panel {
        Heading("Language · Tema")
        choices("language", listOf("ru","uk","en"), "ru")
        choices("theme", listOf("system","dark","light"), "system")
        Field(get("name","NEXUS AI"),"Имя") { set("name",it.take(24)) }
        Field(get("persona","Объясняй кратко"),"Стиль ответа",4) { set("persona",it.take(260)) }
    }
    Panel {
        Heading("Профиль CPU")
        Actions {
            listOf("Экономный","Баланс","Эксперимент").forEachIndexed { i, s ->
                Btn(s) {
                    set("context",listOf("1024","2048","4096")[i])
                    set("threads",listOf("2","3","4")[i])
                    set("limit",listOf("128","256","512")[i])
                }
            }
        }
        Hint("Context")
        choices("context",listOf("1024","2048","4096"),"2048")
        Hint("Max tokens")
        choices("limit",listOf("64","128","256","512"),"256")
        Hint("Threads")
        choices("threads",listOf("1","2","3","4"),"3")
        Hint("Temperature")
        choices("temp",listOf("0.2","0.65","0.9"),"0.65")
        Hint("Top P")
        choices("top",listOf("0.7","0.9","1"),"0.9")
        Hint("Скорость речи")
        choices("speed",listOf("0.8","1","1.2"),"1")
        Hint("Громкость")
        choices("volume",listOf("0.3","0.6","0.9","1"),"0.9")
        Toggle("Системный офлайн-голос",get("system")=="yes") { set("system",if (it) "yes" else "no") }
        Btn("Тест голоса",!busy) { launchTask { testSpeech() } }
    }
    Confirm("Стереть все данные","Стереть историю, настройки, карты и модели?") {
        app.getSystemService(ActivityManager::class.java).clearApplicationUserData()
    }
}

@Composable fun VoiceScreen(vm: Assistant) = with(vm) {
    val request = rememberLauncherForActivityResult(RequestPermission()) { if (it) voice() else status = "Микрофон недоступен" }
    val pulse = if (mic || phase == Phase.SPEAKING) {
        rememberInfiniteTransition(label = "audio").animateFloat(.80f,1f,infiniteRepeatable(tween(850), RepeatMode.Reverse),label = "pulse").value
    } else .9f
    Column(Modifier.fillMaxWidth(),horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(208.dp)) {
            val r = size.minDimension * .43f * pulse
            drawCircle(Color(0x30564FE2),r * 1.13f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF9CF2F2),Color(0xFF786BF4),Color(0xFF36238F)),
                center = center * .7f,radius = r * 1.45f),r)
        }
        Heading(phase.name)
        Hint(speechMetrics)
    }
    if (pack("asr")==null) Btn("Импорт Whisper") { page = Page.MODELS }
    Panel {
        Hint("Полудуплекс · микрофон только на экране. До 25 с. Нажмите ещё раз для отправки или прервите ответ.")
        Toggle("Hands-free",handsFree) { handsFree = it }
        Toggle("Без звука",mute) { mute = it; if (it && phase==Phase.SPEAKING) stop() }
        Actions {
            Button(onClick = { if (mic) finishListening = true else request.launch(Manifest.permission.RECORD_AUDIO) },
                enabled = mic || !busy) { Text(if (mic) "Отправить" else "Говорить") }
            Btn("Стоп",busy) { stop() }
            Btn("Тест TTS",!busy) { launchTask { testSpeech() } }
        }
    }
    val messages by remember(current) { dao.messages(current) }.collectAsState(emptyList())
    Text(stream.ifBlank { messages.lastOrNull()?.body.orEmpty() }.takeLast(1200))
}

@Composable fun Memory(vm: Assistant) = with(vm) {
    val all by remember { dao.memories() }.collectAsState(emptyList())
    var edit by remember { mutableStateOf(Memo("Факт","")) }
    Panel {
        Toggle("Учитывать память",enabled("memory")) { on -> launchTask { dao.save(result("memory").copy(disabled = !on)) } }
        Hint("Только подтверждённые вами записи. Не вводите секреты. Удаление записи не меняет историю чата.")
        Actions {
            listOf("Факт","Выбор","Вывод").forEach {
                FilterChip(edit.kind==it,{ edit = edit.copy(kind=it) }, { Text(it) })
            }
        }
        Field(edit.body,"Запись",4) { edit = edit.copy(body = it.take(500)) }
        Btn("Сохранить",edit.body.isNotBlank() && enabled("memory")) {
            launchTask { dao.save(edit); edit = Memo("Факт","") }
        }
    }
    all.forEach { m -> Panel {
        Hint(m.kind)
        Text(m.body)
        Actions {
            Btn("Изменить") { edit = m }
            Confirm("Удалить","Удалить запись?") { launchTask { dao.drop(m) } }
        }
    } }
}

@Composable fun Study(vm: Assistant) = with(vm) {
    val docs by remember { dao.docs() }.collectAsState(emptyList())
    var q by remember { mutableStateOf("") }
    Panel {
        Field(subject,"Предмет · пусто для всех") { subject = it.take(48); hits = emptyList() }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            listOf("Математика","Українська","English","История","Физика","Биология","Python","C++","Java").forEach {
                Btn(it) { subject = it; hits = emptyList() }
            }
        }
        DocumentButton("+ TXT, MD, PDF, CSV, DOCX, HTML",vm,"doc")
        Field(q,"Тема или решение",4) { q = it; hits = emptyList() }
        Actions {
            Btn("Найти",q.isNotBlank()) { launchTask {
                need("rag")
                hits = library.search(q,subject)
                if (hits.isEmpty()) status = "Нет источников"
            } }
            listOf("Объясни по шагам","Подсказка","Проверь решение","Карточки","Тест","Конспект").forEach { mode ->
                Btn(mode,q.isNotBlank()) {
                    draft = "$mode · $subject. Используй материалы библиотеки, укажи, если их нет. $q"
                    page = Page.CHAT
                }
            }
        }
        Hint("Модель может ошибаться. Код не исполняется. Поиск по словам, без embeddings.")
    }
    hits.forEach { Panel { Heading(it.source()); Text(it.body) } }
    docs.filter { subject.isBlank() || it.subject==subject }.forEach { doc ->
        Panel {
            Heading(doc.name)
            Hint(doc.subject)
            Actions {
                Btn("Индексировать") { launchTask { library.index(doc,dao.chunks(doc.id).map { it.page to it.body }) } }
                Confirm("Удалить","Удалить документ и индекс?") { launchTask { dao.drop(doc); hits = emptyList() } }
            }
        }
    }
}
@Composable fun Scanner(vm: Assistant) = with(vm) {
    val camera = rememberLauncherForActivityResult(TakePicturePreview()) { if (it!=null) { picture = it; scan = "" } }
    Panel {
        Hint("Tesseract · " + get("ocrLang","rus") + " · язык выбирается в моделях. Камера возвращает уменьшенное фото.")
        Actions {
            DocumentButton("Фото",vm,"image")
            Btn("Камера") { runCatching { camera.launch(null) }.onFailure { status = "Камера недоступна" } }
        }
        picture?.let { bmp ->
            Image(bmp.asImageBitmap(),"Фото", Modifier.fillMaxWidth().height(220.dp))
            Actions {
                Btn("↻") { picture = Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height, Matrix().apply { postRotate(90f) },true) }
                Btn("Обрезать 10%",bmp.width>10 && bmp.height>10) {
                    picture = Bitmap.createBitmap(bmp,bmp.width/10,bmp.height/10,bmp.width*8/10,bmp.height*8/10)
                }
                Btn("OCR",!busy) { launchTask {
                    need("ocr")
                    val lang = get("ocrLang","rus")
                    scan = ocr(bmp,files.directory(required(lang)),lang)
                } }
            }
        }
        Field(scan,"Распознанный текст",10) { scan = it }
        Actions {
            Btn("В чат",scan.isNotBlank()) { draft = scan; page = Page.CHAT }
            Btn("В библиотеку",scan.isNotBlank()) { launchTask { need("rag"); library.index(Doc("OCR",subject),listOf(1 to scan)); status="✓" } }
            Btn("TXT") { export = "scan.txt" to scan }
        }
    }
}
@Composable fun Utilities(vm: Assistant) = with(vm) {
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    Panel {
        Heading("Калькулятор")
        Hint("sin(deg(30)), cos, tan, ln, sqrt, pi, ^ · 2 km to m")
        Field(input,"Выражение") { input = it.take(256); output="" }
        Text(output)
        Actions {
            Btn("=") { launchTask { need("calculator"); output = Calculator.calculate(input) } }
            Btn("Объяснить",output.isNotEmpty()) { draft = "Объясни по шагам: $input = $output"; page = Page.CHAT }
        }
    }
    val all by remember { dao.reminders() }.collectAsState(emptyList())
    val permission = rememberLauncherForActivityResult(RequestPermission()) {
        status = if (it) "Подтвердите напоминание" else "Уведомления запрещены"
    }
    Panel {
        Heading("Напоминания")
        Hint("Локальное время · " + ZoneId.systemDefault() + " · Android может задержать уведомление")
        Field(reminderText,"Текст",3) { reminderText = it.take(260) }
        Field(date,"YYYY-MM-DD HH:mm") { date = it.take(16) }
        Toggle("Каждый день",daily) { daily = it }
        Btn("Подтвердить",!busy) {
            if (Build.VERSION.SDK_INT >= 33 && !app.notificationsAllowed()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else launchTask { remind() }
        }
        if (editing!=null) Btn("Отменить правку") { editing = null; reminderText = "" }
    }
    all.forEach { r -> Panel {
        Text(r.body)
        val stamp = Instant.ofEpochMilli(r.due).atZone(ZoneId.systemDefault()).format(dateFormat)
        Hint(stamp + if (r.daily) " ↻" else "")
        Actions {
            Btn("Изменить") { editing = r; date = stamp; daily = r.daily; reminderText = r.body }
            Btn("Отменить") { launchTask { cancelReminder(r) } }
        }
    } }
}

@Composable fun Tests(vm: Assistant) = with(vm) {
    var info by remember { mutableStateOf("") }
    LaunchedEffect(busy) { info = withContext(Dispatchers.IO) { device() } }
    Panel {
        Text(info)
        Hint(metrics + "\n" + speechMetrics)
        Actions {
            Btn("JSON",!busy) { launchTask { export = "diagnostics.json" to report() } }
            Btn("TXT",!busy) { launchTask { export = "diagnostics.txt" to report() } }
        }
        Hint("ASR: произнесите фразу. GPS: выйдите на открытое место. Hands-free: два цикла вручную. PASS относится только к проверке в журнале.")
    }
    modules.forEach { module -> key(module) {
        val c = result(module)
        val permissions = rememberLauncherForActivityResult(RequestMultiplePermissions()) { diagnose(module) }
        Panel {
            Heading(module + "   ·   " + c.status)
            Hint(c.ms.toString() + " ms  " + c.note + "   " + c.manual)
            Actions {
                Btn("Тест",!busy && !c.disabled) {
                    when (module) {
                        "gps" -> permissions.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION))
                        "asr" -> permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        else -> diagnose(module)
                    }
                }
                Btn(if (c.disabled) "Включить" else "Отключить",!busy && module !in listOf("privacy","resources")) {
                    launchTask { dao.save(c.copy(disabled = !c.disabled)) }
                }
                listOf("✓","×").forEach { sign -> Btn("Вручную $sign",!busy) { launchTask { dao.save(c.copy(manual = "Manual $sign")) } } }
            }
        }
    } }
}
