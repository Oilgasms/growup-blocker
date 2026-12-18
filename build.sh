#!/usr/bin/env bash
# Builds the Grow Up Android apps with the plain Android SDK tools (no Gradle).
#   GrowUp.apk          - the Reels/Facebook blocker   (root: ./AndroidManifest.xml, ./src, ./res)
#   GrowUpLauncher.apk  - the e-ink home screen         (./launcher/...)
# Needs: Java 17+, unzip, and internet to dl.google.com on the first run.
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
BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"; BT="${BT%/}"
echo "Using $BT"

# A personal signing key, made once and kept in the repo. Updates must use the same key.
[ -f growup.keystore ] || keytool -genkeypair -keystore growup.keystore -storepass growup1 \
  -keypass growup1 -alias growup -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=GrowUp" >/dev/null 2>&1

# build_app <source dir> <output apk>
build_app() {
  local dir="$1" out="$2" b="build/$2"
  echo "== building $out from $dir"
  rm -rf "$b" && mkdir -p "$b/compiled" "$b/classes" "$b/dex"
  "$BT/aapt2" compile --dir "$dir/res" -o "$b/compiled"
  local ASSETS=()
  [ -d "$dir/assets" ] && ASSETS=(-A "$dir/assets")
  "$BT/aapt2" link -o "$b/base.apk" -I "$JAR" --manifest "$dir/AndroidManifest.xml" "${ASSETS[@]}" "$b"/compiled/*.flat
  local LIBS=() CP="$JAR"
  for l in "$dir"/libs/*.jar; do [ -f "$l" ] && LIBS+=("$l") && CP="$CP:$l"; done   # e.g. ZXing for barcodes
  javac --release 8 -cp "$CP" -d "$b/classes" -Xlint:-options $(find "$dir/src" -name '*.java')
  "$BT/d8" --release --min-api 26 --lib "$JAR" --output "$b/dex" $(find "$b/classes" -name '*.class') "${LIBS[@]}"
  cp "$b/base.apk" "$b/unsigned.apk"
  (cd "$b/dex" && zip -q ../unsigned.apk classes.dex)
  "$BT/zipalign" -f 4 "$b/unsigned.apk" "$b/aligned.apk"
  "$BT/apksigner" sign --ks growup.keystore --ks-pass pass:growup1 --out "$out" "$b/aligned.apk"
  echo "Built: $PWD/$out"
}

build_app "." GrowUp.apk
[ -d launcher ] && build_app launcher GrowUpLauncher.apk
