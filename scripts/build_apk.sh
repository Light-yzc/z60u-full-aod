#!/usr/bin/env bash
set -euo pipefail

# Reproducible CLI build script for Z60UFullAod.apk (no Android Studio / Gradle daemon required)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APP_DIR="$ROOT/app"
WORK_DIR="${WORK_DIR:-/tmp/z60u_aod_build}"
SDK_DIR="$WORK_DIR/sdk"
BUILD_DIR="$WORK_DIR/out"
ORT_VERSION="1.19.2"

mkdir -p "$SDK_DIR" "$BUILD_DIR"

OS_TAG="mac"
if [[ "$(uname -s)" == "Linux" ]]; then
  OS_TAG="linux"
fi

if [[ ! -f "$SDK_DIR/platforms/android-34/android.jar" ]]; then
  echo "[1/5] Downloading minimal Android SDK (platform-34 + build-tools 34.0.0)..."
  CMDLINE_ZIP="$WORK_DIR/cmdline-tools.zip"
  curl -L -o "$CMDLINE_ZIP" "https://dl.google.com/android/repository/commandlinetools-${OS_TAG}-11076708_latest.zip"
  mkdir -p "$SDK_DIR/cmdline-tools"
  unzip -q -o "$CMDLINE_ZIP" -d "$SDK_DIR/cmdline-tools"
  mv -f "$SDK_DIR/cmdline-tools/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
  yes | "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK_DIR" \
    "platforms;android-34" "build-tools;34.0.0" >/dev/null
fi

AAPT2="$SDK_DIR/build-tools/34.0.0/aapt2"
D8="$SDK_DIR/build-tools/34.0.0/d8"
ZIPALIGN="$SDK_DIR/build-tools/34.0.0/zipalign"
APKSIGNER="$SDK_DIR/build-tools/34.0.0/apksigner"
ANDROID_JAR="$SDK_DIR/platforms/android-34/android.jar"

ORT_DIR="$WORK_DIR/ort"
mkdir -p "$ORT_DIR"
if [[ ! -f "$ORT_DIR/classes.jar" ]]; then
  echo "[2/5] Fetching onnxruntime-android:${ORT_VERSION}..."
  curl -L -o "$ORT_DIR/ort.aar" \
    "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/${ORT_VERSION}/onnxruntime-android-${ORT_VERSION}.aar"
  unzip -q -o "$ORT_DIR/ort.aar" -d "$ORT_DIR"
fi

ASSETS_DIR="$BUILD_DIR/assets"
mkdir -p "$ASSETS_DIR"
if [[ ! -f "$ASSETS_DIR/lineart.onnx" ]]; then
  echo "[3/5] Downloading Informative Drawings / ControlNet v1.1 Lineart ONNX models..."
  curl -L -o "$ASSETS_DIR/lineart.onnx" \
    "https://huggingface.co/Xenova/controlnet-v1-1-annotators/resolve/main/onnx/lineart.onnx"
  curl -L -o "$ASSETS_DIR/lineart_coarse.onnx" \
    "https://huggingface.co/Xenova/controlnet-v1-1-annotators/resolve/main/onnx/lineart_coarse.onnx"
fi

echo "[4/5] Compiling resources, Java sources, and DEX..."
rm -rf "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/apk_stage"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/apk_stage/lib/arm64-v8a"

"$AAPT2" compile --dir "$APP_DIR/res" -o "$BUILD_DIR/res.zip"
"$AAPT2" link -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  -A "$ASSETS_DIR" \
  -o "$BUILD_DIR/unsigned_unaligned.apk" \
  --java "$BUILD_DIR/gen" \
  "$BUILD_DIR/res.zip"

javac --release 11 \
  -cp "$ANDROID_JAR:$ORT_DIR/classes.jar" \
  -d "$BUILD_DIR/classes" \
  $(find "$APP_DIR/src" "$BUILD_DIR/gen" -name "*.java")

"$D8" --min-api 29 \
  --lib "$ANDROID_JAR" \
  --output "$BUILD_DIR/dex" \
  $(find "$BUILD_DIR/classes" -name "*.class") \
  "$ORT_DIR/classes.jar"

cp "$BUILD_DIR/unsigned_unaligned.apk" "$BUILD_DIR/stage.apk"
cp "$BUILD_DIR/dex/"classes*.dex "$BUILD_DIR/apk_stage/"
cp "$ORT_DIR/jni/arm64-v8a/"*.so "$BUILD_DIR/apk_stage/lib/arm64-v8a/"

(
  cd "$BUILD_DIR/apk_stage"
  zip -q -r "$BUILD_DIR/stage.apk" classes*.dex
  zip -q -0 -r "$BUILD_DIR/stage.apk" lib/
)

echo "[5/5] Aligning and signing APK..."
"$ZIPALIGN" -f -p 4 "$BUILD_DIR/stage.apk" "$BUILD_DIR/aligned.apk"

KEYSTORE="$WORK_DIR/debug.keystore"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi

OUT_APK="$ROOT/Z60UFullAod.apk"
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --out "$OUT_APK" "$BUILD_DIR/aligned.apk"
echo "Built signed APK -> $OUT_APK ($(du -h "$OUT_APK" | cut -f1))"
