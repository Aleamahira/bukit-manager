# Bukit Manager

Semua akun AI dalam satu tempat — **200 slot akun** multi-platform
(**Muse, Claude, Gemini, ChatGPT**), masing-masing dengan sesi loginnya
sendiri, dalam satu aplikasi Android. Sejak 1.2.0 tampilannya grid akun
gaya dashboard modern dengan tema bawaan **Bukit Pro** (gelap hijau tua +
lime); tema lama tetap bisa dipilih.

Setiap slot membuka situs platformnya (muse.ai / claude.ai /
gemini.google.com / chatgpt.com) di WebView dengan direktori data
terpisah (proses `:slotN` + `WebView.setDataDirectorySuffix`), sehingga
cookie dan sesi login antar slot tidak tercampur. Akun disiapkan oleh
pengguna sendiri.

## Baru di 1.2.0

- **Tampilan grid seperti referensi** — header "BUKIT MANAGER" + lonceng
  cek update, kartu **Ringkasan Akun** dengan ring progres slot terpakai
  platform terpilih, tab platform **Muse / Claude / Gemini / ChatGPT**,
  tombol **Broadcast** dan **Bukit Talk** sejajar, pencarian ramping, lalu
  **grid 2 kolom kartu akun** (foto profil bulat, nama, status
  Aktif/Terakhir aktif/Belum dibuka, menu ⋮, sisa token + progress bar,
  bintang favorit, chip grup). Layout tetap kompak agar banyak akun
  terlihat sekaligus. Navigasi bawah 5 item: **Akun, Monitor, VPN, Sesi,
  Pengaturan**.
- **Tema Bukit Pro** (gelap hijau tua + aksen lime) jadi bawaan baru;
  Ivory Emerald, Charcoal Sage, dan Sage Mist tetap tersedia di
  Pengaturan, dan layout grid berlaku di semua tema.
- **Multi-platform per slot** — tiap slot ditetapkan platformnya (data
  lama otomatis Muse). Tab platform menyaring akun platform itu; slot
  kosong bisa dijadikan akun platform terpilih lewat tombol pada tab yang
  masih kosong, atau diganti lewat menu ⋮ → Edit / Ganti platform. Sesi
  tetap terisolasi per slot. Broadcast bisa ditargetkan per platform juga.
- **Foto profil sesuai akun** — saat slot dibuka, aplikasi berusaha
  mengambil foto dan nama profil dari akun yang sudah login di halaman
  platform (best-effort) dan menyimpannya lokal untuk kartu dashboard.
  Nama hasil ambil otomatis hanya dipakai bila slot belum diberi nama
  manual. Bila foto tidak ditemukan, kartu menampilkan inisial/nomor, dan
  kamu bisa **memilih foto sendiri dari galeri** (menu ⋮ → Edit / Pilih
  foto) atau menghapusnya. Foto pilihanmu tidak ditimpa foto otomatis.
- **Sisa token (manual, jujur)** — Muse dan platform lain tidak
  menampilkan sisa token yang bisa dibaca andal dari web, jadi aplikasi
  **tidak mengarang angka**. Isi sendiri di menu ⋮ → Edit, mis. `31B`
  plus persen sisa untuk progress bar kartu. Bila halaman slot memuat
  teks pemakaian yang jelas, info terakhir terlihat disimpan dan
  ditampilkan di dialog Edit dengan konteksnya. Belum diisi = tampil
  "Sisa token —".
- **VPN Urban** — halaman **VPN** menunjukkan status VPN perangkat
  ("VPN aktif" / "VPN tidak aktif", diperiksa dari sistem) dan tombol
  **Buka Urban VPN** bila aplikasi resminya terpasang, atau **Unduh Urban
  VPN di Play Store** bila belum. Bukit Manager tidak menyediakan server
  VPN sendiri dan tidak menanam layanan Urban VPN; VPN berlaku untuk
  seluruh perangkat termasuk semua slot, jadi aktifkan Urban VPN dulu
  sebelum membuka slot bila ingin IP berbeda.
- **Bukit Talk** — jalan pintas broadcast + buka cepat akun terakhir
  aktif. Ini bukan chat antar-akun sungguhan dan tidak ada badge pesan
  karangan.
- **Halaman Sesi** — daftar slot yang pernah dibuka (nama, platform,
  terakhir aktif, tombol Buka); sesi tersimpan terpisah per slot.
- Backup JSON sekarang ikut menyertakan platform dan sisa token manual.
  File foto profil dan sesi login tetap **tidak** ikut backup.

## Fitur

- **200 slot akun terpisah** — tiap slot login akun berbeda
  (Muse/Claude/Gemini/ChatGPT), sesinya tersimpan sendiri-sendiri.
- **Dashboard grid kompak** — kartu ringkasan + tab platform, Broadcast +
  Bukit Talk, pencarian nama/nomor/grup, chip filter ramping, dan grid
  2 kolom kartu akun beradapter (ringan untuk 200 slot).
- **Favorit & filter** — tandai slot favorit (bintang di kartu), saring
  daftar: Semua / Favorit / Terakhir dibuka / Belum dibuka / grup tertentu.
  Filter bekerja bersama pencarian.
- **Grup/label akun** — beri label teks bebas per slot (mis. Kerja,
  Pribadi, Klien A) dengan pilihan warna label; tampil sebagai chip di
  kartu slot dan bisa dipakai untuk filter serta target broadcast.
- **Broadcast lebih pintar** — kirim satu pesan ke **semua slot, favorit,
  platform tertentu, atau grup tertentu**. Simpan pesan yang sering dipakai sebagai
  **template** bernama. Slot target yang sedang terbuka menerimanya saat
  itu juga; slot target lain menerimanya saat dibuka. Slot di luar target
  tidak menerima apa pun. Kalau kotak chat tidak ditemukan (mis. belum
  login), pesan disalin ke clipboard agar tinggal ditempel manual.
- **Monitor** — ringkasan slot yang pernah dibuka, jumlah favorit, dan
  status broadcast terakhir terhadap total targetnya
  (terkirim / tersalin / pending) untuk ke-200 slot.
- **Backup pengaturan** — ekspor/impor nama slot, warna avatar, favorit,
  grup, platform, sisa token manual, template broadcast, dan tema ke file
  JSON lewat pemilih file Android. **Sesi login dan file foto profil
  tidak ikut terbackup** dan tidak terpengaruh impor.
- **Cek update** — aplikasi mengecek versi terbaru di GitHub Releases
  maksimal sekali sehari (atau manual di Pengaturan) dan menawarkan
  unduhan APK bila ada versi lebih baru. Tanpa tracking lain.
- **Pengaturan** — 4 tema (Bukit Pro, Ivory Emerald, Charcoal Sage,
  Sage Mist), backup, cek update, penjelasan platform/foto/sisa token/VPN,
  info versi. Edit akun lewat menu ⋮ pada kartu (atau tekan lama kartu).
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

1. Unduh `BukitManager-1.2.0.apk` dari halaman Releases.
2. Buka file APK di HP Android (minimal Android 9 / API 28). Izinkan
   "instal aplikasi dari sumber ini" bila diminta.
3. Untuk **update**: instal APK baru **menimpa** versi lama, jangan
   uninstall — agar sesi login semua slot tetap tersimpan. Pengaturan,
   favorit, dan grup dari versi sebelumnya tetap terbawa.

SHA-256 APK rilis 1.2.0: lihat catatan rilis v1.2.0 di GitHub.

## Cara Pakai

1. Di halaman **Akun**, pilih tab platform (Muse/Claude/Gemini/ChatGPT),
   buka sebuah slot lalu login akun di halaman yang muncul. Sesi tersimpan
   di slot itu. Tab platform yang masih kosong punya tombol untuk
   menjadikan slot kosong berikutnya akun platform tersebut.
2. Ulangi untuk akun lain di slot yang berbeda. Gunakan pencarian dan
   chip filter untuk melompat ke slot tertentu.
3. Ketuk kartu untuk membuka akun, bintang untuk favorit, dan menu **⋮**
   untuk **Edit** (nama, platform, sisa token manual + persen, foto
   profil dari galeri, warna avatar, favorit, grup/label), ganti platform,
   atau pilih foto. Tekan lama kartu juga membuka Edit. Foto profil
   diambil otomatis dari akun yang login bila halaman platform
   menampilkannya.
4. Tombol **Broadcast** mengirim satu pesan ke target pilihan (semua /
   favorit / platform / grup). Gunakan **Template…** untuk memakai pesan
   tersimpan, atau "Simpan sebagai template" untuk menyimpan pesan baru.
   **Bukit Talk** adalah jalan pintas broadcast + akun terakhir aktif.
5. **Monitor** menunjukkan status slot & broadcast, **Sesi** daftar akun
   terakhir aktif, dan **VPN** status VPN + tombol Urban VPN resmi.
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
- Pengiriman broadcast ke halaman platform bersifat *best-effort*:
  aplikasi mencari kotak input chat dan tombol kirim di halaman. Jika UI
  platform berubah atau slot belum login, pesan disalin ke clipboard
  untuk ditempel manual, dan statusnya tercatat di Monitor "tersalin".
- Foto/nama profil otomatis bersifat *best-effort*: bergantung pada
  tampilan halaman platform yang sudah login. Bila tidak ditemukan, kartu
  memakai inisial/nomor dan foto bisa dipilih manual dari galeri.
- Sisa token **tidak** bisa dibaca otomatis secara andal dari web
  platform, jadi diisi manual oleh pengguna; aplikasi tidak mengarang
  angka token.
- VPN dijalankan aplikasi resmi Urban VPN (atau VPN lain pilihanmu) dan
  berlaku untuk seluruh perangkat; Bukit Manager hanya menampilkan status
  VPN sistem dan jalan pintas membuka Urban VPN/Play Store.
- Login Claude/Gemini/ChatGPT di WebView mengikuti kebijakan masing-masing
  platform; sebagian platform dapat meminta verifikasi tambahan.
- Backup hanya mencakup pengaturan aplikasi, **bukan sesi login dan bukan
  file foto profil**. Pindah HP tetap memerlukan login ulang di tiap slot.
- Aplikasi membuka situs platform di dalam slot dan mengecek update ke
  api.github.com; tidak ada server perantara dan tidak ada data yang
  dikirim ke pihak lain selain situs platform itu dan GitHub (cek versi).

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

Hasilnya `BukitManager-1.2.0.apk` di folder induk (bisa diubah lewat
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

Package: `com.bukit.manager` • versionName 1.2.0 • versionCode 6 •
minSdk 28 • targetSdk 34.
