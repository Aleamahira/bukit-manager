#!/usr/bin/env python3
"""Generate AndroidManifest.xml + 200 subclass SlotNActivity.

Tiap slot adalah Activity di prosesnya sendiri (android:process=":slotN")
agar WebView.setDataDirectorySuffix("slotN") di BukitApp memberi tiap slot
cookie/localStorage/sesi login yang terpisah total.

Hasil generate ditulis ke build/ (tidak perlu di-commit).
"""
import os
import sys

SLOT_COUNT = int(sys.argv[1]) if len(sys.argv) > 1 else 200
ROOT = os.path.dirname(os.path.abspath(__file__))
BUILD = os.path.join(ROOT, "build")
GEN_SRC = os.path.join(BUILD, "gen-src", "com", "bukit", "manager")
os.makedirs(GEN_SRC, exist_ok=True)

# --- subclass SlotNActivity ---
for n in range(1, SLOT_COUNT + 1):
    path = os.path.join(GEN_SRC, f"Slot{n}Activity.java")
    with open(path, "w", encoding="utf-8") as f:
        f.write(
            "package com.bukit.manager;\n\n"
            f"/** Slot {n}: proses :slot{n}, sesi login terpisah. Dihasilkan gen_slots.py. */\n"
            f"public class Slot{n}Activity extends SlotActivity {{\n"
            f"    @Override protected int slotNumber() {{ return {n}; }}\n"
            "}\n"
        )

# --- AndroidManifest.xml ---
slot_activities = "\n".join(
    f'''        <activity
            android:name=".Slot{n}Activity"
            android:process=":slot{n}"
            android:exported="false"
            android:launchMode="singleTop"
            android:configChanges="orientation|screenSize|keyboardHidden"
            android:windowSoftInputMode="adjustResize"
            android:label="Slot {n}" />'''
    for n in range(1, SLOT_COUNT + 1)
)

manifest = f'''<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.bukit.manager"
    android:versionCode="26"
    android:versionName="1.3.10">

    <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="34" />

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

    <!-- Kamera dipakai lewat delegasi intent (ACTION_IMAGE_CAPTURE);
         aplikasi sendiri tidak meminta izin CAMERA. -->
    <uses-feature android:name="android.hardware.camera"
        android:required="false" />

    <application
        android:name=".BukitApp"
        android:label="@string/app_name"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:theme="@style/AppTheme"
        android:allowBackup="true"
        android:hardwareAccelerated="true"
        android:usesCleartextTraffic="false"
        android:extractNativeLibs="true"
        android:supportsRtl="true">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:launchMode="singleTop"
            android:configChanges="orientation|screenSize|keyboardHidden"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

{slot_activities}

        <!-- Service tunnel VPS bawaan (core Xray, proses utama). -->
        <service
            android:name=".VpsTunnelService"
            android:exported="false"
            android:foregroundServiceType="dataSync" />

        <!-- Penyedia file hasil kamera untuk tombol + di percakapan slot. -->
        <provider
            android:name=".FileProvider"
            android:authorities="com.bukit.manager.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true" />
    </application>
</manifest>
'''

with open(os.path.join(BUILD, "AndroidManifest.xml"), "w", encoding="utf-8") as f:
    f.write(manifest)

print(f"Generated manifest + {SLOT_COUNT} slot activities in {BUILD}")
