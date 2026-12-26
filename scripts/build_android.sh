#!/usr/bin/env bash
# Sohel Ice Fishing - one-command APK build (no Gradle).
#
# Needs:  Android SDK (platform android-34, build-tools 34.0.0, NDK 27.x, cmake 3.22.1),
#         a JDK 17, python3 + Pillow.
# Usage:  ANDROID_HOME=/path/to/sdk JAVA_HOME=/path/to/jdk ./scripts/build_android.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VERSION_CODE=1
VERSION_NAME="1.0"
APK_NAME="Sohel_Ice_Fishing_v1_0.apk"

: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK folder}"
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 folder}"

SDK="$ANDROID_HOME"
BT="$SDK/build-tools/34.0.0"
PLATFORM_JAR="$SDK/platforms/android-34/android.jar"

# d8 / apksigner / keytool are shell wrappers that call `java` from PATH
export PATH="$JAVA_HOME/bin:$PATH"

CMAKE="$SDK/cmake/3.22.1/bin/cmake"
[ -x "$CMAKE" ] || CMAKE="$(command -v cmake || true)"
[ -n "$CMAKE" ] || { echo "cmake not found (install the SDK package cmake;3.22.1)"; exit 1; }

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}}"
[ -d "$NDK" ] || { echo "Android NDK not found under $SDK/ndk"; exit 1; }

for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$PLATFORM_JAR"; do
  [ -e "$f" ] || { echo "missing: $f"; exit 1; }
done

BUILD="$ROOT/build/android"
rm -rf "$BUILD"
mkdir -p "$BUILD/native" "$BUILD/classes" "$BUILD/dex" "$BUILD/gen" "$ROOT/dist"

echo "== 1/6  artwork (python + Pillow) =="
python3 "$ROOT/scripts/make_assets.py"

echo "== 2/6  native core  ->  libicefishing.so (arm64-v8a) =="
# The SDK ships ninja next to cmake; use it when make is not installed.
NINJA="$SDK/cmake/3.22.1/bin/ninja"
[ -x "$NINJA" ] || NINJA="$(command -v ninja || true)"
CMAKE_GEN=()
if [ -n "$NINJA" ]; then
  CMAKE_GEN=(-G Ninja -DCMAKE_MAKE_PROGRAM="$NINJA")
fi
"$CMAKE" -S "$ROOT" -B "$BUILD/native" "${CMAKE_GEN[@]}" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 \
  -DCMAKE_BUILD_TYPE=Release > /dev/null
"$CMAKE" --build "$BUILD/native" -j 4
SO="$BUILD/native/libicefishing.so"
[ -f "$SO" ] || { echo "libicefishing.so was not built"; exit 1; }

echo "== 3/6  resources  ->  base.apk + R.java =="
"$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/base.apk" \
  -I "$PLATFORM_JAR" \
  --manifest "$ROOT/android/AndroidManifest.xml" \
  -A "$ROOT/assets" \
  --java "$BUILD/gen" \
  --min-sdk-version 24 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  "$BUILD/res.zip"

echo "== 4/6  java  ->  classes  ->  classes.dex =="
find "$ROOT/android/java" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$JAVA_HOME/bin/javac" -source 8 -target 8 -nowarn -encoding UTF-8 \
  -bootclasspath "$PLATFORM_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"

find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BT/d8" -JXmx768m --release --lib "$PLATFORM_JAR" --min-api 24 \
  --output "$BUILD/dex" @"$BUILD/classes.txt"

echo "== 5/6  pack classes.dex + lib/arm64-v8a/libicefishing.so =="
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
( cd "$BUILD/dex" && zip -q "$BUILD/unsigned.apk" classes.dex )
mkdir -p "$BUILD/lib/arm64-v8a"
cp "$SO" "$BUILD/lib/arm64-v8a/libicefishing.so"
( cd "$BUILD" && zip -q -r unsigned.apk lib )

echo "== 6/6  zipalign + sign =="
KS_DIR="$ROOT/keystore"
KS="$KS_DIR/sohel_ice_fishing.jks"
KS_PROPS="$KS_DIR/keystore.properties"

if [ ! -f "$KS" ]; then
  echo "  creating a new private signing keystore (keep it safe, never commit it)"
  mkdir -p "$KS_DIR"
  PASS="$(python3 -c 'import secrets;print(secrets.token_urlsafe(24))')"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -alias sohel \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$PASS" -keypass "$PASS" \
    -dname "CN=Sohel Ice Fishing, O=Sohel, C=IN" > /dev/null 2>&1
  printf 'storeFile=keystore/sohel_ice_fishing.jks\nstorePassword=%s\nkeyAlias=sohel\nkeyPassword=%s\n' \
    "$PASS" "$PASS" > "$KS_PROPS"
  chmod 600 "$KS" "$KS_PROPS"
fi

# shellcheck disable=SC1090
source "$KS_PROPS"

"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
"$BT/apksigner" sign \
  --ks "$ROOT/$storeFile" \
  --ks-pass "pass:$storePassword" \
  --key-pass "pass:$keyPassword" \
  --ks-key-alias "$keyAlias" \
  --out "$ROOT/dist/$APK_NAME" \
  "$BUILD/aligned.apk"

"$BT/apksigner" verify "$ROOT/dist/$APK_NAME"
echo
echo "BUILT: $ROOT/dist/$APK_NAME  ($(stat -c %s "$ROOT/dist/$APK_NAME") bytes)"
