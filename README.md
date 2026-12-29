# Bukit Manager

Semua akun Muse dalam satu tempat — **200 slot akun**, masing-masing dengan
sesi loginnya sendiri, dalam satu aplikasi Android bertema perbukitan
(hijau zamrud, krem pasir, oranye terakota).

Setiap slot membuka [muse.ai](https://muse.ai) di WebView dengan
direktori data terpisah (proses `:slotN` + `WebView.setDataDirectorySuffix`),
sehingga cookie dan sesi login antar slot tidak tercampur. Akun Muse
disiapkan oleh pengguna sendiri.

## Fitur

- **200 slot akun terpisah** — tiap slot login akun Muse yang berbeda,
  sesinya tersimpan sendiri-sendiri.
- **Dashboard** — header bukit berlapis, daftar slot beradapter (ringan untuk
  200 slot), kolom pencarian nama/nomor slot, status terakhir dibuka,
  avatar inisial berwarna per slot.
- **Broadcast** — kirim satu pesan ke semua slot. Slot yang sedang terbuka
  menerimanya saat itu juga; slot lain menerimanya saat dibuka. Kalau kotak
  chat tidak ditemukan (mis. belum login), pesan disalin ke clipboard agar
  tinggal ditempel (paste) manual.
- **Monitor** — ringkasan slot yang pernah dibuka dan status broadcast
  terakhir (terkirim / tersalin / pending) untuk ke-200 slot.
- **Pengaturan** — 3 tema warna (Zamrud, Senja Terakota, Kabut Pagi),
  edit nama & warna avatar per slot (tekan lama kartu slot), info versi.
- **Di dalam slot** — top bar ringkas, floating dock (Dashboard / Broadcast /
  Muat Ulang), menu hapus data slot itu saja (logout tanpa mengganggu slot
  lain), dukungan upload file, tombol Back menavigasi riwayat WebView dulu.

## Cara Install

1. Unduh `BukitManager-1.0.0.apk`.
2. Buka file APK di HP Android (minimal Android 9 / API 28). Izinkan
   "instal aplikasi dari sumber ini" bila diminta.
3. Untuk **update**: instal APK baru **menimpa** versi lama, jangan
   uninstall — agar sesi login semua slot tetap tersimpan.

SHA-256 APK rilis 1.0.0:

```
ae1323f8a1ceb794f26c2cc7fc8f9c7f8b541b1e851dd92ac5e9674a104d2071
```

## Cara Pakai

1. Di halaman **Akun**, buka sebuah slot lalu login akun Muse di halaman
   yang muncul. Sesi tersimpan di slot itu.
2. Ulangi untuk akun lain di slot yang berbeda. Gunakan kolom pencarian
   untuk melompat ke slot tertentu (ketik nama atau nomor, mis. `150`).
3. Tekan lama kartu slot (atau tombol ✎) untuk mengganti nama dan warna
   avatar slot tersebut.
4. Tombol **Broadcast** di dashboard (atau di floating dock dalam slot)
   mengirim satu pesan ke semua slot.
5. Halaman **Monitor** menunjukkan status tiap slot dan broadcast terakhir.
6. Untuk logout satu akun: buka slotnya → menu ⋮ → "Hapus data slot ini".

## Keterbatasan (jujur)

- 200 slot tersedia dan sesinya tersimpan terpisah, tetapi jumlah slot yang
  **aktif bersamaan dibatasi RAM HP**. Android akan menutup proses slot di
  latar bila memori penuh; membuka slot lagi memulihkan sesinya karena
  datanya tersimpan di penyimpanan.
- Broadcast instan hanya sampai ke slot yang prosesnya sedang berjalan.
  Slot lain menerima broadcast saat dibuka, setelah halaman termuat.
- Pengiriman broadcast ke halaman muse.ai bersifat *best-effort*: aplikasi
  mencari kotak input chat dan tombol kirim di halaman. Jika UI muse.ai
  berubah atau slot belum login, pesan disalin ke clipboard untuk ditempel
  manual, dan statusnya tercatat di Monitor sebagai "tersalin".
- Aplikasi ini hanya membuka muse.ai di dalam slot; tidak ada server
  perantara dan tidak ada data yang dikirim ke pihak lain selain muse.ai.

## Cara Build dari Source

Tanpa Gradle/AndroidX — Java murni, dibangun manual dengan
aapt2 → javac → d8 → zipalign → apksigner.

Prasyarat:

- JDK 17
- Android SDK: `platforms;android-34` dan `build-tools;34.0.0`
- Python 3 (+ Pillow hanya bila ingin membuat ulang ikon)

Lalu:

```bash
export JAVA_HOME=/path/ke/jdk-17
export ANDROID_SDK_ROOT=/path/ke/android-sdk
export KEYSTORE=/path/di/luar/repo/bukit-manager.keystore
export KEYSTORE_PASSWORD='password-keystore-anda'
./build.sh
```

Hasilnya `BukitManager-1.0.0.apk` di folder induk (bisa diubah lewat
environment `OUTPUT`).

> **Penting soal keystore:** simpan keystore **di luar repo** dan jangan
> pernah commit keystore atau password-nya ke GitHub (sudah dikecualikan di
> `.gitignore`). APK update harus ditandatangani keystore yang sama agar
> bisa diinstal menimpa versi lama tanpa kehilangan sesi akun. Cadangkan
> keystore dan password-nya di tempat aman.

Struktur source:

```
src/com/bukit/manager/   kode Java (dashboard, slot, broadcast, monitor)
res/                     resource Android + ikon semua densitas
gen_slots.py             generate AndroidManifest + 200 SlotNActivity ke build/
make_icons.py            generate ikon bukit berlapis + matahari
build.sh                 script build APK end-to-end
```

Package: `com.bukit.manager` • versionName 1.0.0 • minSdk 28 • targetSdk 34.
