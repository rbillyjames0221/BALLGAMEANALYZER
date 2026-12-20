#!/usr/bin/env bash
# Direct SDK build: no third-party app dependencies or Gradle download.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-35/android.jar}"
BT="${ANDROID_BUILD_TOOLS:-$SDK/build-tools/35.0.0}"
BUILD="$PWD/build/direct"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/res" "$PWD/build/outputs"
rm -rf "$BUILD/classes" "$BUILD/dex" "$BUILD/res"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/res"
"$BT/aapt2" compile --dir app/src/main/res -o "$BUILD/res.zip"
"$BT/aapt2" link -I "$ANDROID_JAR" --manifest app/src/main/AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 34 --version-code 3 --version-name 0.3.0 --debug-mode -o "$BUILD/base.apk" "$BUILD/res.zip"
mapfile -t SOURCES < <(find app/src/main/java -name '*.java' | sort)
if [[ -n "${ECJ_JAR:-}" ]]; then
  java -jar "$ECJ_JAR" -8 -encoding UTF-8 -bootclasspath "$ANDROID_JAR:$BT/core-lambda-stubs.jar" -classpath "$ANDROID_JAR" -d "$BUILD/classes" "${SOURCES[@]}"
else
  javac -source 8 -target 8 -encoding UTF-8 -bootclasspath "$ANDROID_JAR:$BT/core-lambda-stubs.jar" -classpath "$ANDROID_JAR" -d "$BUILD/classes" "${SOURCES[@]}"
fi
mapfile -t CLASSES < <(find "$BUILD/classes" -name '*.class' | sort)
"$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD/dex" "${CLASSES[@]}"
cp "$BUILD/base.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q -j "$BUILD/unaligned.apk" classes*.dex)
"$BT/zipalign" -f 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"
KEYSTORE="${DEBUG_KEYSTORE:-$BUILD/debug.keystore}"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000 >/dev/null
fi
APK="$PWD/build/outputs/BallGameAnalyzer-debug.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android --out "$APK" "$BUILD/aligned.apk"
"$BT/apksigner" verify --verbose "$APK"
"$BT/aapt2" dump badging "$APK" | sed -n '1,8p'
echo "APK: $APK"
