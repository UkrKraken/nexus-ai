#!/usr/bin/env bash
# Verify actual packaged binaries, including libraries brought in transitively.
set -euo pipefail
apk=${1:-app/build/outputs/apk/debug/app-debug.apk}
bt="$ANDROID_HOME/build-tools/35.0.0"
"$bt/apksigner" verify --verbose "$apk"
"$bt/zipalign" -c -P 16 4 "$apk"
info=$("$bt/aapt" dump badging "$apk")
grep -F "package: name='ai.nexus'" <<< "$info"
grep -F "native-code: 'arm64-v8a'" <<< "$info"
grep -F "launchable-activity: name='ai.nexus.MainActivity'" <<< "$info"
if grep -F "android.permission.INTERNET" <<< "$info"; then
    echo 'Unexpected network access' >&2
    exit 1
fi
python3 - "$apk" <<'PY'
import struct
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as archive:
    libs = [n for n in archive.namelist() if n.endswith('.so')]
    for name in ['nexus', 'maplibre', 'tess', 'sherpa-onnx-jni', 'onnxruntime']:
        assert 'lib/arm64-v8a/lib' + name + '.so' in libs, name
    for path in libs:
        data = archive.read(path)
        assert path.startswith('lib/arm64-v8a/') and data[:6] == b'\x7fELF\x02\x01', path
        start, = struct.unpack_from('<Q', data, 32)
        width, count = struct.unpack_from('<HH', data, 54)
        for i in range(count):
            pos = start + width*i
            kind, = struct.unpack_from('<I', data, pos)
            if kind == 1:
                align, = struct.unpack_from('<Q', data, pos+48)
                assert align >= 16384, path
    print(len(libs), 'ARM64 libraries aligned for 16 KiB pages')
PY
sha256sum "$apk"
