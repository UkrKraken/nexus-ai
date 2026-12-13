#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .gradle/nexus
cd .gradle/nexus
fetch() {
  local name=$1 hash=$2 url=$3
  if ! echo "$hash  $name" | sha256sum --check --status; then
    curl -fsSL --retry 3 "$url" -o "$name.part"
    echo "$hash  $name.part" | sha256sum --check
    mv "$name.part" "$name"
  fi
  if [[ $name == *.tgz && ! -e "$name.ok" ]]; then
    tar -xzf "$name"
    touch "$name.ok"
  fi
}
fetch llama.tgz 6b32557024e487545792397d7620561951012bf2a3def54f979835ab097c488b https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/b6089
fetch whisper.tgz 166140e9a6d8a36f787a2bd77f8f44dd64874f12dd8359ff7c1f4f9acb86202e https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.7.6
fetch sherpa.aar 5a629a899888cb2760e245d9d5340858b15591aee7fa13644cf57199ff2829b9 https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.14/sherpa-onnx-1.12.14.aar
