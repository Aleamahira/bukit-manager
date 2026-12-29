# Bukit Manager

Semua akun Muse dalam satu tempat — **200 slot akun**, masing-masing dengan
sesi loginnya sendiri, dalam satu aplikasi Android dengan desain terang
ivory emerald yang tenang dan profesional.

Setiap slot membuka [muse.ai](https://muse.ai) di WebView dengan
direktori data terpisah (proses `:slotN` + `WebView.setDataDirectorySuffix`),
sehingga cookie dan sesi login antar slot tidak tercampur. Akun Muse
disiapkan oleh pengguna sendiri.

## Fitur

- **200 slot akun terpisah** — tiap slot login akun Muse yang berbeda,
  sesinya tersimpan sendiri-sendiri.
- **Dashboard kompak ivory emerald** — header ringkas satu baris (logo
  kecil + wordmark + tombol Broadcast), strip ringkasan slot terpakai,
  pencarian nama/nomor/grup, chip filter ramping, dan daftar slot
  beradapter (ringan untuk 200 slot) yang naik ke atas sehingga sekitar
  5–6 kartu akun terlihat sekaligus, status terakhir dibuka.
- **Favorit & filter** — tandai slot favorit (bintang di kartu), saring
  daftar: Semua / Favorit / Terakhir dibuka / Belum dibuka / grup tertentu.
  Filter bekerja bersama pencarian.
- **Grup/label akun** — beri label teks bebas per slot (mis. Kerja,
  Pribadi, Klien A) dengan pilihan warna label; tampil sebagai chip di
  kartu slot dan bisa dipakai untuk filter serta target broadcast.
- **Broadcast lebih pintar** — kirim satu pesan ke **semua slot, favorit
  saja, atau grup tertentu**. Simpan pesan yang sering dipakai sebagai
  **template** bernama. Slot target yang sedang terbuka menerimanya saat
  itu juga; slot target lain menerimanya saat dibuka. Slot di luar target
  tidak menerima apa pun. Kalau kotak chat tidak ditemukan (mis. belum
  login), pesan disalin ke clipboard agar tinggal ditempel manual.
- **Monitor** — ringkasan slot yang pernah dibuka, jumlah favorit, dan
  status broadcast terakhir terhadap total targetnya
  (terkirim / tersalin / pending) untuk ke-200 slot.
- **Backup pengaturan** — ekspor/impor nama slot, warna avatar, favorit,
  grup, template broadcast, dan tema ke file JSON lewat pemilih file
  Android. **Sesi login tidak ikut terbackup** dan tidak terpengaruh impor.
- **Cek update** — aplikasi mengecek versi terbaru di GitHub Releases
  maksimal sekali sehari (atau manual di Pengaturan) dan menawarkan
  unduhan APK bila ada versi lebih baru. Tanpa tracking lain.
- **Pengaturan** — 3 tema warna tenang (Ivory Emerald, Charcoal Sage,
  Sage Mist), backup, cek update, edit nama/warna/favorit/grup per slot
  (tombol ✎ Edit di kartu slot), info versi.
- **Di dalam slot** — top bar ringkas dengan tombol ikon kompak, tombol
  menu melayang kecil **⋯** di tepi kanan (ketuk untuk membuka panel
  Dashboard / Broadcast / Muat Ulang; panel tertutup lagi saat diketuk
  ulang, diketuk di luar, setelah aksi dipilih, atau otomatis 4 detik;
  tombol bisa digeser vertikal dan posisinya diingat; saat keyboard
  terbuka tombol disembunyikan agar tidak menutupi kotak chat), menu hapus
  data slot itu saja (logout tanpa mengganggu slot lain), dukungan upload
  file, tombol Back menavigasi riwayat WebView dulu.

## Perbaikan 1.1.3

- Layout dashboard dirapatkan agar daftar akun lebih ke atas dan lebih
  banyak akun tampil di layar pertama: header jadi satu baris ringkas
  (logo kecil di kiri, Broadcast di kanan), pencarian dan strip ringkasan
  slot terpakai lebih ramping, judul/filter/kartu akun lebih kompak, dan
  navigasi bawah lebih tipis. Targetnya sekitar 5–6 kartu akun terlihat
  sekaligus (sebelumnya sekitar 2–3).

## Perbaikan 1.1.2

- Panel menu di dalam slot tidak lagi tampil terus-menerus menutupi kotak
  chat. Sekarang hanya ada tombol melayang kecil **⋯** di tepi kanan:
  ketuk untuk membuka panel Dashboard / Broadcast / Muat Ulang, ketuk lagi
  (atau ketuk di luar panel) untuk menutupnya; panel juga tertutup
  otomatis setelah 4 detik dan setelah aksi dipilih. Tombol bisa digeser
  vertikal di tepi kanan dan posisinya diingat. Saat keyboard layar
  terbuka, tombol disembunyikan agar kotak chat dan tombol kirim Muse
  tidak tertutup. Tombol reload/menu di top bar slot dibuat kompak.

## Perbaikan 1.1.1

- Tombol **✎ Edit** yang terlihat di tiap kartu slot untuk mengganti nama
  Muse per akun (sebelumnya hanya lewat tekan lama kartu, sehingga sulit
  ditemukan). Ketuk nama/avatar slot juga membuka dialog edit, dengan kolom
  nama langsung fokus dan keyboard muncul.

## Cara Install

1. Unduh `BukitManager-1.1.3.apk` dari halaman Releases.
2. Buka file APK di HP Android (minimal Android 9 / API 28). Izinkan
   "instal aplikasi dari sumber ini" bila diminta.
3. Untuk **update**: instal APK baru **menimpa** versi lama, jangan
   uninstall — agar sesi login semua slot tetap tersimpan. Pengaturan,
   favorit, dan grup dari versi sebelumnya tetap terbawa.

SHA-256 APK rilis 1.1.3: lihat catatan rilis v1.1.3 di GitHub.

## Cara Pakai

1. Di halaman **Akun**, buka sebuah slot lalu login akun Muse di halaman
   yang muncul. Sesi tersimpan di slot itu.
2. Ulangi untuk akun lain di slot yang berbeda. Gunakan pencarian dan
   chip filter untuk melompat ke slot tertentu.
3. Ketuk bintang di kartu untuk favorit. Untuk mengganti **nama Muse**
   per akun, ketuk tombol **✎ Edit** di kartu slot (atau ketuk nama/avatar
   slot), ubah kolom "Nama Muse / nama akun", lalu **Simpan** — nama baru
   langsung tampil di dashboard. Di dialog yang sama bisa juga mengganti
   warna avatar, favorit, dan grup/label. Tekan lama kartu juga tetap bisa.
4. Tombol **Broadcast** mengirim satu pesan ke target pilihan (semua /
   favorit / grup). Gunakan **Template…** untuk memakai pesan tersimpan,
   atau "Simpan sebagai template" untuk menyimpan pesan baru.
5. Halaman **Monitor** menunjukkan status tiap slot dan broadcast terakhir.
6. Di **Pengaturan**, ekspor backup JSON sebelum ganti HP atau untuk
   berjaga-jaga; impor untuk memulihkan pengaturan. Sesi login tidak
   termasuk dalam backup.
7. Di dalam slot, ketuk tombol kecil **⋯** di tepi kanan untuk menu
   Dashboard / Broadcast / Muat Ulang. Geser tombol itu ke atas/bawah bila
   posisinya mengganggu; posisinya diingat untuk semua slot.
8. Untuk logout satu akun: buka slotnya → menu ⋮ → "Hapus data slot ini".

## Keterbatasan (jujur)

- 200 slot tersedia dan sesinya tersimpan terpisah, tetapi jumlah slot yang
  **aktif bersamaan dibatasi RAM HP**. Android akan menutup proses slot di
  latar bila memori penuh; membuka slot lagi memulihkan sesinya karena
  datanya tersimpan di penyimpanan.
- Broadcast instan hanya sampai ke slot target yang prosesnya sedang
  berjalan. Slot target lain menerima broadcast saat dibuka, setelah
  halaman termuat.
- Pengiriman broadcast ke halaman muse.ai bersifat *best-effort*: aplikasi
  mencari kotak input chat dan tombol kirim di halaman. Jika UI muse.ai
  berubah atau slot belum login, pesan disalin ke clipboard untuk ditempel
  manual, dan statusnya tercatat di Monitor sebagai "tersalin".
- Backup hanya mencakup pengaturan aplikasi, **bukan sesi login**. Pindah
  HP tetap memerlukan login ulang di tiap slot.
- Aplikasi membuka muse.ai di dalam slot dan mengecek update ke
  api.github.com; tidak ada server perantara dan tidak ada data yang
  dikirim ke pihak lain selain muse.ai dan GitHub (cek versi).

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

Hasilnya `BukitManager-1.1.3.apk` di folder induk (bisa diubah lewat
environment `OUTPUT`).

> **Penting soal keystore:** simpan keystore **di luar repo** dan jangan
> pernah commit keystore atau password-nya ke GitHub (sudah dikecualikan di
> `.gitignore`). APK update harus ditandatangani keystore yang sama agar
> bisa diinstal menimpa versi lama tanpa kehilangan sesi akun. Cadangkan
> keystore dan password-nya di tempat aman.

Struktur source:

```
src/com/bukit/manager/   kode Java (dashboard, slot, broadcast, monitor, update)
res/                     resource Android + ikon semua densitas
gen_slots.py             generate AndroidManifest + 200 SlotNActivity ke build/
make_icons.py            generate logo/ikon B + bukit (ivory emerald)
build.sh                 script build APK end-to-end
```

Package: `com.bukit.manager` • versionName 1.1.3 • versionCode 5 •
minSdk 28 • targetSdk 34.
