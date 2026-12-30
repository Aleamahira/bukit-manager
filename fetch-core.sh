#!/usr/bin/env bash
# Unduh core tunnel resmi untuk Bukit Manager 1.2.4+:
#  - AndroidLibXrayLite libv2ray.aar v26.12.22 (Xray-core, MPL-2.0;
#    wrapper 2dust) dari GitHub Releases resmi.
#  - AndroidX WebKit 1.13.0 AAR (Apache-2.0) dari Google Maven,
#    untuk ProxyController WebView.
# Biner hasil ekstrak masuk libs/ (tidak ikut snapshot teks GitHub);
# checksum diverifikasi sebelum dipakai.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p libs/arm64-v8a libs/armeabi-v7a .core-cache
cd .core-cache

XRAY_URL="https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.22/libv2ray.aar"
XRAY_SHA="6dd2e2a0d7a07713790b96109020667594db920153c5a0e924a7dbfa166330e0"
WEBKIT_URL="https://dl.google.com/dl/android/maven2/androidx/webkit/webkit/1.13.0/webkit-1.13.0.aar"
WEBKIT_SHA="001c836ea612e835991288a7a66877f25288e4cf5ec89729ee7ae066e3491a35"

fetch() { # url file sha
  if [ ! -f "$2" ]; then
    echo "==> unduh $2"
    curl -L --fail -o "$2" "$1"
  fi
  echo "$3  $2" | sha256sum -c -
}
fetch "$XRAY_URL" libv2ray.aar "$XRAY_SHA"
fetch "$WEBKIT_URL" webkit-1.13.0.aar "$WEBKIT_SHA"

echo "==> ekstrak kelas + .so (arm64-v8a, armeabi-v7a)"
unzip -oq libv2ray.aar classes.jar jni/arm64-v8a/libgojni.so \
  jni/armeabi-v7a/libgojni.so
cp classes.jar ../libs/libv2ray-classes.jar
cp jni/arm64-v8a/libgojni.so ../libs/arm64-v8a/
cp jni/armeabi-v7a/libgojni.so ../libs/armeabi-v7a/
unzip -oq webkit-1.13.0.aar classes.jar -d webkit
cp webkit/classes.jar ../libs/webkit-classes.jar
ls -la ../libs ../libs/arm64-v8a ../libs/armeabi-v7a
echo "Core siap di libs/"
