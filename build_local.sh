#!/usr/bin/env bash
set -euo pipefail
INPUT_APK="${1:-work/gboard.apkm}"
OUT_APK="${2:-work/Reiko.apk}"
mkdir -p work
[ -f "$INPUT_APK" ] || { echo "Положите gboard.apkm в $INPUT_APK"; exit 1; }
MERGED="$INPUT_APK"
if [[ "$INPUT_APK" == *.apkm ]]; then
  MERGED="work/gboard-merged.apk"
  [ -f work/APKEditor.jar ] || curl -fsSL -L -o work/APKEditor.jar "https://github.com/REAndroid/APKEditor/releases/download/V1.4.9/APKEditor-1.4.9.jar"
  java -jar work/APKEditor.jar m -i "$INPUT_APK" -o "$MERGED" -validate-modules
fi
(cd pixelboard-patches && ./gradlew :patches:buildAndroid --no-daemon)
PATCH_VERSION="$(grep -E '^version\s*=' pixelboard-patches/gradle.properties | cut -d'=' -f2 | tr -d ' ')"
MPP_FILE="pixelboard-patches/patches/build/libs/patches-${PATCH_VERSION}.mpp"
[ -f "$MPP_FILE" ] || MPP_FILE="$(ls pixelboard-patches/patches/build/libs/patches-*.mpp | grep -v 'javadoc' | grep -v 'sources' | head -n 1)"
java -Dpixelboard.includeUpdater=true -jar tools/patcher.jar patch --patches="$MPP_FILE" --options-file=options.json --striplibs=arm64-v8a --out="$OUT_APK" --result-file=work/patching-result.json "$MERGED"
echo "Готово: $OUT_APK"
