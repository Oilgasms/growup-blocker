#!/usr/bin/env bash
# Builds GrowUp.apk with the plain Android SDK tools (no Gradle needed).
# Needs: Java 17+, unzip, and internet access to dl.google.com on the first run.
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$PWD/.sdk}"
SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"

if [ ! -f "$SDK/platforms/android-34/android.jar" ] || ! ls "$SDK"/build-tools/*/aapt2 >/dev/null 2>&1; then
  if [ ! -x "$SDKMANAGER" ]; then
    echo "Getting the Android SDK (one-time, ~150 MB)..."
    mkdir -p "$SDK/cmdline-tools"
    curl -fsSL -o /tmp/cmdtools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
    rm -rf "$SDK/cmdline-tools/latest" "$SDK/cmdline-tools/cmdline-tools"
    unzip -q /tmp/cmdtools.zip -d "$SDK/cmdline-tools"
    mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"
  fi
  yes | "$SDKMANAGER" --sdk_root="$SDK" --licenses >/dev/null || true
  "$SDKMANAGER" --sdk_root="$SDK" "platforms;android-34" "build-tools;34.0.0"
fi
JAR="$SDK/platforms/android-34/android.jar"
# Use the newest build-tools installed.
BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"
BT="${BT%/}"
echo "Using $BT"

rm -rf build && mkdir -p build/compiled build/classes build/dex
"$BT/aapt2" compile --dir res -o build/compiled
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml build/compiled/*.flat
javac -source 8 -target 8 -bootclasspath "$JAR" -cp "$JAR" -d build/classes \
  -Xlint:-options src/com/growup/blocker/*.java
"$BT/d8" --release --min-api 26 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

# A personal signing key, made once and kept next to this script.
# Keep it: updates to the app must be signed with the same key.
[ -f growup.keystore ] || keytool -genkeypair -keystore growup.keystore -storepass growup1 \
  -keypass growup1 -alias growup -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=GrowUp" >/dev/null 2>&1
"$BT/apksigner" sign --ks growup.keystore --ks-pass pass:growup1 --out GrowUp.apk build/aligned.apk
echo "Built: $PWD/GrowUp.apk"
