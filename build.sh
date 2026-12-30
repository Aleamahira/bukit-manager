#!/usr/bin/env bash
# Build Bukit Manager APK tanpa Gradle/AndroidX:
# aapt2 -> javac -> d8 -> zipalign -> apksigner.
#
# Prasyarat: JDK 17 + Android SDK (platform android-34, build-tools 35.0.0
# disarankan; d8 34 crash membaca bytecode core Xray terbaru).
# Lokasi dicari dari environment, atau folder ../toolchain bila ada:
#   JAVA_HOME          folder JDK
#   ANDROID_SDK_ROOT   folder Android SDK
#   KEYSTORE           path keystore (default ../keystore/bukit-manager.keystore)
#   KEYSTORE_PASSWORD  password keystore (wajib; jangan tulis di repo)
#   OUTPUT             path APK hasil (default ../BukitManager-1.2.6.apk)
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
BUILD="$ROOT/build"

# --- cari toolchain ---
if [ -z "${JAVA_HOME:-}" ]; then
  for d in "$ROOT"/../toolchain/jdk-17*; do
    [ -d "$d" ] && JAVA_HOME="$d" && break
  done
fi
if [ -z "${ANDROID_SDK_ROOT:-}" ] && [ -d "$ROOT/../toolchain/android-sdk" ]; then
  ANDROID_SDK_ROOT="$ROOT/../toolchain/android-sdk"
fi
: "${JAVA_HOME:?Set JAVA_HOME ke folder JDK 17}"
: "${ANDROID_SDK_ROOT:?Set ANDROID_SDK_ROOT ke folder Android SDK}"
# d8 34.0.0 crash (NPE) membaca bytecode kelas core Xray/AndroidX
# terbaru; pakai build-tools 35 bila tersedia.
if [ -d "$ANDROID_SDK_ROOT/build-tools/35.0.0" ]; then
  BT="$ANDROID_SDK_ROOT/build-tools/35.0.0"
else
  BT="$ANDROID_SDK_ROOT/build-tools/34.0.0"
fi
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/android-34/android.jar"
KEYSTORE="${KEYSTORE:-$ROOT/../keystore/bukit-manager.keystore}"
OUTPUT="${OUTPUT:-$ROOT/../BukitManager-1.2.6.apk}"
: "${KEYSTORE_PASSWORD:?Set KEYSTORE_PASSWORD (password keystore) di environment}"

export JAVA_HOME
export PATH="$JAVA_HOME/bin:$BT:$PATH"

echo "==> Core Xray + AndroidX WebKit (libs/)"
if [ ! -f libs/arm64-v8a/libgojni.so ] || [ ! -f libs/webkit-classes.jar ]; then
  bash fetch-core.sh
fi

echo "==> Generate manifest + 200 slot"
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/gen"
python3 gen_slots.py 200

echo "==> Ikon (bila belum ada)"
if [ ! -f res/mipmap-xxxhdpi/ic_launcher.png ]; then
  python3 make_icons.py
fi

echo "==> aapt2 compile + link"
aapt2 compile --dir res -o "$BUILD/res.zip"
aapt2 link -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$BUILD/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --min-sdk-version 28 \
  --target-sdk-version 34 \
  --version-code 12 \
  --version-name 1.2.6 \
  "$BUILD/res.zip"

echo "==> javac"
find src "$BUILD/gen" "$BUILD/gen-src" -name '*.java' > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 \
  -classpath "$ANDROID_JAR:libs/libv2ray-classes.jar:libs/webkit-classes.jar" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

echo "==> d8"
jar cf "$BUILD/classes.jar" -C "$BUILD/classes" .
d8 --lib "$ANDROID_JAR" --min-api 28 --output "$BUILD/dex" \
  "$BUILD/classes.jar" libs/libv2ray-classes.jar libs/webkit-classes.jar

echo "==> gabung dex + zipalign"
cp "$BUILD/unsigned.apk" "$BUILD/with-dex.apk"
(cd "$BUILD/dex" && zip -q "$BUILD/with-dex.apk" classes*.dex)
# Core Xray native (arm64-v8a + armeabi-v7a). Terkompresi di APK;
# android:extractNativeLibs="true" membuat Android mengekstraknya
# saat instal.
mkdir -p "$BUILD/lib/arm64-v8a" "$BUILD/lib/armeabi-v7a"
cp libs/arm64-v8a/libgojni.so "$BUILD/lib/arm64-v8a/"
cp libs/armeabi-v7a/libgojni.so "$BUILD/lib/armeabi-v7a/"
(cd "$BUILD" && zip -q -9 "$BUILD/with-dex.apk" \
  lib/arm64-v8a/libgojni.so lib/armeabi-v7a/libgojni.so)
zipalign -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"

echo "==> keystore"
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -alias bukit-manager \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KEYSTORE_PASSWORD" -keypass "$KEYSTORE_PASSWORD" \
    -dname "CN=Bukit Manager, O=Bukit Manager, C=ID"
fi

echo "==> apksigner"
mkdir -p "$(dirname "$OUTPUT")"
apksigner sign \
  --v1-signing-enabled=true \
  --v2-signing-enabled=true \
  --v3-signing-enabled=true \
  --ks "$KEYSTORE" \
  --ks-key-alias bukit-manager \
  --ks-pass "pass:$KEYSTORE_PASSWORD" \
  --key-pass "pass:$KEYSTORE_PASSWORD" \
  --out "$OUTPUT" \
  "$BUILD/aligned.apk"

echo "==> verifikasi"
apksigner verify --verbose "$OUTPUT"
aapt2 dump badging "$OUTPUT" > "$BUILD/badging.txt"
head -5 "$BUILD/badging.txt"
echo "APK jadi: $OUTPUT"
sha256sum "$OUTPUT"
