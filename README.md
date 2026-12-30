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

## Baru di 1.3.15

- **Fail-closed per slot** — slot yang ikut tunnel bersama,
  memakai profil VPS khusus, atau slot video bersih tidak pernah
  membuka halaman, subresource, websocket, atau unduhan lewat
  jalur langsung saat tunnelnya gagal/mati/belum terverifikasi.
  Proxy slot diarahkan ke port mati (bukan dicabut, yang dulu
  membuka koneksi langsung), permintaan WebView diblokir, slot
  ditahan di layar "Tunnel belum sehat" dengan tombol Hubungkan
  sekarang, dan reshuffle otomatis tetap memulihkan tunnel
  selama slot tertahan. Unduhan dari slot itu ditolak bila
  tunnel belum sehat; bila sehat, unduhan berjalan lewat proxy
  tunnel yang sama, bukan dilempar ke browser luar. Avatar
  profil juga hanya diunduh lewat tunnel. Slot **Tanpa tunnel**
  tetap bebas seperti sebelumnya. Ide disiplin koneksi ini dari
  analisis CloudMuse v3.6, ditulis sendiri untuk Bukit.
- **Pill IP terverifikasi di top bar slot** — hijau bila tunnel
  sehat dengan IP keluar + negara terverifikasi lewat jalur yang
  sama dengan halaman, merah bila tunnel gagal/belum
  terverifikasi, abu-abu untuk slot Tanpa tunnel. Ketuk pill
  untuk detail penetapan, profil, IP keluar, fase, dan error
  terakhir slot itu.

## Baru di 1.3.14

- **allowInsecure tidak ditulis lagi** — core Xray 26.12.22
  menghapus fitur `allowInsecure`, sehingga config TLS yang
  memintanya (mis. VLESS India dari Serendib) membuat core gagal
  start: "Failed to build TLS config. The feature
  \"allowInsecure\" has been removed...". Generator sekarang
  menerjemahkannya ke mekanisme baru: `pinnedPeerCertSha256`
  (pcs) bila tautan membawanya, atau `verifyPeerCertByName`
  (vcn) memakai SNI/host config. Parser membaca parameter
  `insecure`/`allowInsecure`/`pcs`/`vcn` dari tautan VMess/VLESS.
- **Config yang tidak bisa diverifikasi dilewati** — config TLS
  allowInsecure tanpa nama sertifikat (SNI/host hanya IP) dan
  tanpa pcs tidak lagi gagal start berulang: config itu dilewati
  dengan alasan jelas di riwayat percobaan dan reshuffle otomatis
  lanjut ke config berikutnya sampai ada yang start-nya lolos.
  Config lama tersimpan yang memicu error ini ikut tertangani.

## Baru di 1.3.13

- **Account Proxy dihapus total** — kolom, chip Direct/Clash/
  v2ray, dan teks penjelasnya hilang dari dialog Edit slot
  (permintaan Alea: "hapus saja dari tampilan jika tidak
  fungsi"). Proxy manual yang tersimpan di slot mana pun
  dibersihkan permanen oleh migrasi dan diabaikan dari backup
  lama; semua jalur koneksi hanya lewat tab VPS/tunnel. Alias,
  Note, Lock Timezone, dan Paste Cookies tetap ada.
- **ERR_EMPTY_RESPONSE memicu pemulihan** — error muat utama itu
  saat tunnel seharusnya aktif kini sama seperti error proxy
  lain: proxy gagal dicabut, reshuffle tunnel maks. 8, slot
  dimuat ulang setelah lolos uji.
- **Preset wilayah dimatikan sekali jalan lagi** — preset yang
  sempat menyala di slot lama (mis. India Kolkata + en-IN)
  dimatikan migrasi 1.3.13; bawaan mati seperti 1.3.0, tetap
  opt-in manual di dialog Edit.

## Baru di 1.3.12

- **Slot video bersih** — alur khusus tetap memakai Muse sendiri
  untuk akun yang berpeluang tembus generate video. Tombol
  **🎬 Video bersih** di dashboard (atau menu ⋮ kartu slot kosong)
  menampilkan status kesiapan: negara tunnel terpilih, IP keluar
  terverifikasi, dan slot bersih/belum dibuka/sudah tercemar.
  Menyiapkannya me-reset slot, menetapkan ikut tunnel bersama
  negara terpilih, menyalakan Wajib lewat VPS, dan mematikan
  preset wilayah/bahasa/timezone/proxy manual. Slot tidak terbuka
  sebelum tunnel bersama sehat. Sesi pertamanya tanpa hook
  kuota/token scrape/scrape profil, sinyal halaman bawaan seperti
  1.3.0. Langkahnya: siapkan slot → hubungkan tunnel sampai IP
  terverifikasi → baru buka slot dan login akun Muse yang belum
  pernah dibuka lewat jalur biasa → obrolan baru → minta video.
  Ini memberi peluang, bukan jaminan tembus; kunci wilayah bisa
  juga melekat pada akunnya.

## Baru di 1.3.11

- **ANR saat menghubungkan diperbaiki** — dulu percobaan hubungkan
  memegang kunci yang sama dengan yang ditunggu thread UI selama
  uji IP keluar + endpoint Muse, sehingga aplikasi membeku
  ("tidak menanggapi"). Sekarang kunci koneksi, core, dan file
  keadaan terpisah; pembersihan profil dari UI berjalan asinkron;
  rebuild halaman VPS selama menghubungkan digabungkan.
- **Timeout + bisa dibatalkan** — satu percobaan hubungkan dibatasi
  total 45 detik (timeout per langkah 6-8 detik), progres tahap
  tampil di kartu status, ada tombol **Batalkan menghubungkan**,
  dan kegagalan lanjut ke config/reshuffle berikutnya tanpa
  membekukan aplikasi.

## Baru di 1.3.10

- **Fallback config otomatis bila daftar kosong** — daftar protokol
  terpilih bisa kosong untuk negara itu (mis. Serendib India VMess
  0 server saat VLESS ada 5). Tombol Tambahkan/Reshuffle kini
  beralih sendiri: protokol satunya dari sumber sama, lalu sumber
  cadangan iboxz dan morpheusadam untuk negara yang sama, dan
  mengisi kolom nama + tautan otomatis. Jalur yang akhirnya dipakai
  ditulis di status; pesan isi manual hanya bila semua jalur kosong.

## Baru di 1.3.9

- **Profil duplikat server sama dibersihkan** — impor/reshuffle
  config dengan protokol + host + port yang sama tidak lagi
  membuat profil baru (dulu dedupe hanya membandingkan tautan
  persis, jadi VMess India server yang sama dengan nama/host
  header berbeda menumpuk dua profil yang statusnya bertabrakan).
  Duplikat lama dibersihkan sekali jalan saat dashboard/slot/
  service dibuka: profil aktif/sehat dipertahankan, penetapan
  slot diarahkan ke profil itu, entri error duplikat dibuang.
- **Layar tahan dan kartu status satu keadaan sehat** — sehat =
  terhubung + heartbeat segar + IP keluar terverifikasi. Layar
  "Wajib lewat VPS" tidak muncul bila profil aktif terhubung
  sehat, dan pemeriksaan berkalanya memakai definisi yang sama
  dengan kartu status.
- **Reshuffle berhenti begitu ada profil sehat** — status error
  profil lama/duplikat tidak lagi memicu pengacakan; kandidat
  reshuffle server sama memakai profil tersimpan (sehat = berhenti,
  tidak sehat = cari server lain). Halaman Muse error sungguhan
  tetap boleh reshuffle ke server lain.
- **Tombol kartu profil tidak tumpang tindih** — baris
  "Jadikan aktif/Tes server" dan tombol Hubungkan diberi tinggi
  serta jarak atas eksplisit.
- Sinyal wilayah tetap seperti 1.3.8/1.3.0 (tanpa hook
  document-start, preset wilayah opt-in manual).

## Baru di 1.3.8

- **Sinyal wilayah dikembalikan seperti 1.3.0** — laporan Alea:
  APK baru masih terdeteksi wilayahnya (video Muse terkunci),
  sedangkan 1.3.0 tadi biasa/tembus. Beda paling mencurigakan
  sejak 1.3.0 adalah hook document-start (1.3.2: intersep
  fetch/XHR/WebSocket kuota sebelum script halaman jalan) dan
  override timezone (1.3.2) + bahasa halaman (1.3.7) yang
  membuat sinyal halaman tidak wajar/tidak selaras (Intl dan
  navigator.language diubah, tetapi Accept-Language dan sinyal
  perangkat lain tetap Indonesia). Di 1.3.8 hook document-start
  dihapus — hook kuota dipasang belakangan setelah halaman
  termuat seperti 1.3.0 — preset wilayah/bahasa/kunci timezone
  yang sempat menyala dimatikan sekali jalan lewat migrasi dan
  jadi opt-in manual saja di dialog Edit slot, dan saran preset
  otomatis di kartu status VPS dihapus. Routing tunnel Xray
  (DNS detour, sniffing, mux mati, blokir QUIC, UseIPv4,
  domainStrategy AsIs) tidak berubah sejak 1.2.8, jadi sama
  dengan 1.3.0 dan dipertahankan. Bypass proxy hanya untuk
  domain sumber config/pemeriksaan (1.3.6), bukan muse.ai.
  Belum terbukti video tembus lagi sampai diuji di perangkat.

## Baru di 1.3.7

- **Preset wilayah mengikuti negara VPS** — dialog Edit slot kini
  punya pilihan Bahasa halaman, centang "Preset wilayah mengikuti
  negara VPS", dan tombol satu ketuk "Mode wilayah <negara>"
  (mis. India → timezone Asia/Kolkata + bahasa en-IN; Singapura →
  Asia/Singapore + en-SG; Jepang → Asia/Tokyo + ja-JP; 41 negara
  tab VPS terpetakan). Sebelumnya slot tanpa Lock Timezone membaca
  timezone + bahasa perangkat (mis. Asia/Jakarta + id-ID) walau IP
  keluar tunnel Mumbai, sehingga sinyal wilayah halaman tidak
  selaras dengan IP. Preset mengunci timezone
  (Intl.DateTimeFormat + getTimezoneOffset) dan bahasa halaman
  (navigator.language/languages) sejak document-start; header
  Accept-Language WebView tidak punya API per slot. Geolokasi
  WebView kini dimatikan eksplisit. Kartu status tab VPS
  menyarankan preset ini saat tunnel terhubung. Ini menyelaraskan
  sinyal wilayah, bukan jaminan fitur wilayah akun terbuka —
  kunci wilayah bisa juga melekat pada akunnya.
- Preset/bahasa ikut backup pengaturan dan terhapus saat reset slot.

## Baru di 1.3.6

- **Jendela pemeriksaan Serendib lewat jalur biasa** — proses utama
  ikut memasang ProxyOverride WebView saat tunnel terhubung,
  sehingga halaman pemeriksaan config (vpnlk.online) diarahkan ke
  proxy tunnel dan gagal `ERR_PROXY_CONNECTION_FAILED` bila tunnel
  mati/lambat. Sekarang override proses utama dicabut sebelum
  jendela pemeriksaan dibuka (halaman dimuat setelah pencabutan
  selesai) dan dipulihkan sesudahnya; domain sumber config
  (vpnlk.online, raw.githubusercontent.com,
  *.githubusercontent.com) dan pemeriksaan Turnstile
  (challenges.cloudflare.com) juga jadi bypass rule di semua
  ProxyConfig, dan pengambilan daftar config memakai
  `Proxy.NO_PROXY` eksplisit. Proxy slot (proses sendiri) tidak
  terganggu.
- **Status tunnel jujur saat IP gagal diperiksa** — bila status
  Terhubung tetapi pemeriksaan IP keluar lewat tunnel gagal,
  tunnel ditandai tidak sehat (core profil bersama dimatikan,
  keadaan error + alasan tampil, proxy slot dicabut) dan reshuffle
  otomatis ke config berikutnya langsung dimulai, bukan tetap
  menulis Terhubung. Revive otomatis profil lama ditahan selama
  reshuffle berjalan agar tidak balapan.

## Baru di 1.3.5

- **Tombol "Hubungkan sekarang" di layar tahan Wajib lewat VPS** —
  menghubungkan profil aktif (atau mengacak config lain bila gagal)
  langsung dari layar tahan, lalu slot terbuka otomatis setelah
  tunnel lolos uji. Layar tahan juga memeriksa berkala dan membuka
  slot sendiri begitu tunnel terbukti aktif.
- **Sinkronisasi status tunnel** — jendela heartbeat diperlebar
  45→90 detik agar jeda doze/MIUI tidak membuat layar tahan muncul
  padahal tunnel diaktifkan. Bila core mati sendiri saat saklar
  Wajib VPS menyala, service menghidupkan kembali profil aktif
  otomatis (maks. 3 percobaan, status di notifikasi + kartu VPS).

## Baru di 1.3.4

- **Proxy gratis per akun dihapus, VPS dimaksimalkan** — tombol
  "Cari proxy gratis"/"Reshuffle proxy" (1.3.3) di dialog Edit slot
  dihapus sesuai permintaan; Account Proxy manual dan pilihan ala
  Muse Switcher lain (alias, note, Lock Timezone, Paste Cookies)
  tetap ada. Semua config gratis kini lewat tab VPS.
- **Pilihan negara di tab VPS** — chip negara geser samping:
  India, Singapura, Jepang, Korea Selatan, Hong Kong, Taiwan,
  Thailand, Vietnam, Malaysia, Uni Emirat Arab, Turki, Belanda,
  Jerman, Inggris, Prancis, Italia, Spanyol, Polandia, Swedia,
  Swiss, Austria, Belgia, Ceko, Denmark, Finlandia, Irlandia,
  Norwegia, Portugal, Rumania, Ukraina, Afrika Selatan, Amerika
  Serikat, Kanada, Brasil, Meksiko, Argentina, Chile, Kolombia,
  Peru, Australia, Selandia Baru (negara yang daftar config
  Serendib Nodes-nya terisi saat diperiksa 30 Des 2026). Tombol
  Tambahkan/Reshuffle mengambil config negara terpilih, nama
  profil mengikuti negara, dan pilihan tersimpan.
- **Sumber config cadangan** — selain Serendib Nodes (utama), ada
  pilihan sumber daftar subscription publik iboxz
  (free-v2ray-collector) dan morpheusadam (v2ray-config bundel
  top teruji). Keduanya daftar terbuka untuk diimpor klien
  V2Ray/Xray; kandidat disaring protokol + negara dari remark
  config dan divalidasi parser sebelum terisi otomatis.
  Reshuffle otomatis menghormati negara terpilih dulu, lalu
  negara cadangan, dan dua percobaan terakhir lintas sumber
  (iboxz lalu morpheusadam).
- **Soal Urban VPN** — diteliti: Urban tidak menyediakan
  config/endpoint terbuka untuk ditanam di aplikasi lain;
  servernya hanya bisa dipakai lewat aplikasi/ekstensi Urban
  sendiri, dan Android WebView tidak bisa menjalankan ekstensi
  Chrome. Jadi tidak ada jalur sah tanpa install; pengalaman
  pakainya digantikan config gratis per negara di atas: pilih
  negara, ketuk Tambahkan, terhubung, tanpa aplikasi lain.

## Baru di 1.3.3

- **Error proxy memicu pemulihan otomatis** — `ERR_PROXY_CONNECTION_FAILED`
  (dan error proxy/koneksi sejenis) pada muatan utama slot saat tunnel
  seharusnya aktif kini memicu jalur yang sama seperti halaman error
  Muse: ProxyController yang menunjuk port mati dicabut, config
  berikutnya diacak otomatis (maks. 8, cooldown 45 detik), dan slot
  dimuat ulang setelah tunnel baru lolos uji. Syarat pemicunya fase
  tunnel terhubung/menghubungkan atau saklar Wajib VPS — bukan port
  proxy terbaca aktif, karena saat core mati heartbeat basi dan port
  terbaca 0 padahal tunnel seharusnya jalan.
- **Cari proxy gratis di Account Proxy** (dihapus di 1.3.4) — tombol "Cari proxy gratis"
  + "Reshuffle proxy" di dialog Edit slot mengambil daftar proxy
  HTTP/HTTPS publik dari API Geonode (negara diutamakan India,
  Singapura, Jepang, Belanda, Jerman; daftar di-cache 10 menit),
  menguji kandidat satu per satu benar-benar menjangkau muse.ai
  (halaman 200 + /api/session menjawab), dan mengisi kolom Account
  Proxy otomatis dengan yang lolos; reshuffle memberi proxy berbeda.
  Peringatan tampil di UI: proxy gratis pihak ketiga bisa lambat/
  tidak stabil dan lalu lintas melewati server orang lain; config
  VPS Serendib tetap pilihan utama.
- **Penjaga heartbeat tunnel di slot** — heartbeat diperiksa tiap 15
  detik selama slot terbuka dan saat slot dibuka; basi/mati berarti
  proxy dicabut dan tunnel dihidupkan kembali lewat reshuffle, bukan
  membiarkan slot memuat halaman lewat port mati.

## Baru di 1.3.2

- **Reshuffle otomatis dari slot Muse** — server config gratis bisa
  lolos uji endpoint tetapi tidak stabil untuk sesi Muse sungguhan
  (halaman "Ada masalah / Coba lagi", atau cangkang chat kosong:
  kotak "Kirim pesan" ada tetapi isi percakapan tidak termuat).
  Bila slot Muse menampilkan halaman error asli (deteksi ketat
  1.3.1) atau cangkang kosong pada dua pemeriksaan berjarak 12 detik
  saat tunnel aktif, aplikasi otomatis mengacak config berikutnya
  (maks. 8 percobaan lintas negara, cooldown 45 detik antar pemicu
  dari slot), menghubungkannya, dan kembali ke slot itu sendiri
  setelah tunnel baru lolos uji — tanpa harus ke tab VPS manual.
  Percakapan baru yang sehat (sapaan + saran) dan riwayat yang
  termuat tidak ikut terpicu. Bila 8 config gagal semua, rantai
  berhenti dengan pesan jelas di tab VPS. Slot berprofil khusus:
  config baru menjadi profil slot itu.
- **Kuota Muse di kartu dashboard** — hook kuota kini dipasang
  sejak document-start (sebelum script halaman jalan; sebelumnya
  terlambat sehingga respons kuota awal terlewat), mengintersep
  fetch/XHR, pesan WebSocket sesi, dan cache local/sessionStorage.
  Field yang dikenali diperluas: persen terpakai/sisa berbagai nama,
  fraksi 0-1, pasangan used/total berkonteks kuota. Angka yang
  terbaca tersimpan dan tampil "Kuota Muse sisa N%" di kartu
  dashboard maupun chip slot. Bila belum terbaca, kartu slot Muse
  yang pernah dibuka menampilkan "Kuota belum terbaca • buka slot"
  dan dialog Edit memberi petunjuk membuka menu
  profil/pengaturan/langganan Muse. Tanpa angka karangan.
- **Pilihan akun ala Muse Switcher** di dialog Edit slot:
  Account Alias, Note (tampil ringkas di kartu), Lock Timezone
  (Ikuti sistem, Los Angeles, New York, London, Berlin, Singapore,
  Seoul, Tokyo, Hong Kong, Taipei, Shanghai, Ho Chi Minh, Kolkata,
  UTC — diterapkan ke Intl/Date halaman sejak document-start),
  Account Proxy manual per slot (HTTP/HTTPS/SOCKS5 ber-auth, chip
  Direct / Clash 7890 / v2ray 10808, relay loopback lokal untuk
  auth, didahulukan atas profil VPS), dan Paste Cookies (header /
  Netscape / JSON, diterapkan ke sesi slot saat dibuka, tidak
  ditampilkan lagi, tidak ikut backup). Note/timezone ikut backup;
  kredensial proxy disamarkan di backup; semua terhapus saat reset.

## Baru di 1.3.1

- **Toast palsu "Muse menolak server VPS ini" diperbaiki** — deteksi
  halaman error Muse diperketat: halaman harus pendek, memuat tombol
  "Coba lagi", dan tidak memuat kotak chat/sidebar obrolan. Frasa
  "Ada masalah" di isi percakapan yang termuat normal tidak lagi
  memicu peringatan.
- **Penangkapan kuota asli diperluas** — hook dipasang sejak halaman
  mulai dimuat, semua kunci localStorage berbau kuota/usage/plan
  dipindai berkala, field persen yang dikenali lebih banyak, dan
  respons JSON `/api/` halaman Muse sendiri ikut dibaca. Tetap tanpa
  permintaan tambahan dan tanpa angka karangan.

## Baru di 1.3.0

- **VPS per slot** (ide proxy per akun dari
  [muse-switcher](https://github.com/lucaisgrowing/muse-switcher),
  MIT — kode ditulis sendiri untuk Bukit): tiap slot bisa ikut tunnel
  bersama, tanpa tunnel, atau memakai profil VPS-nya sendiri lewat
  menu ⋮ kartu → "VPS slot ini" / dialog Edit. Profil khusus berjalan
  sebagai instance Xray sendiri dengan port lokal berbeda, jadi IP-nya
  berbeda dan berjalan bersamaan (maks. 4 tunnel). Status, IP keluar,
  latensi tes, dan port tiap profil tampil di tab VPS; penetapan
  terlihat di kartu akun. Saklar Wajib lewat VPS menghormati penetapan
  per slot (slot "tanpa tunnel" bebas, slot profil khusus ditahan
  sampai profilnya terhubung). Tambahkan/Reshuffle Serendib tetap ada.
  Catatan: muse-switcher Android satu proses sehingga proxy-nya
  berganti saat pindah akun; Bukit tiap slot proses sendiri, jadi
  proxy per slot benar-benar bersamaan.
- **Sinkron kuota asli Muse** (pola muse-switcher): saat slot Muse
  dibuka, hook fetch/XHR di halaman membaca field persen dari respons
  JSON usage/quota/plan yang halaman itu sendiri minta, plus cache
  kuota localStorage sesi slot. Angka asli tampil sebagai "Kuota Muse
  sisa N%" di kartu dan chip slot, mendahului isian manual. Bila
  halaman tidak memuat data kuota, tampil isian manual / persen
  halaman / perkiraan token seperti sebelumnya, berlabel jelas.
  Tidak ada angka karangan dan tidak ada permintaan tambahan ke server.
- **Ikon aplikasi logo Muse**: M biru satu goresan di latar putih
  (legacy + adaptive), digenerate `make_icons.py`. Nama aplikasi
  tetap Bukit Manager; logo header dashboard tetap Bukit.

## Baru di 1.2.9

- **Reshuffle otomatis benar-benar berlanjut** — rantai tidak lagi
  berhenti setelah 1 percobaan (penyebab lama: syarat kolom VPS
  harus sudah terbangun, dedupe pesan error yang persis sama, dan
  kegagalan ambil config/dialog pemeriksaan yang tidak melanjutkan
  rantai). Sekarang setiap kegagalan lanjut ke config berikutnya
  lintas negara (India, Singapura, Jepang, Belanda, Jerman) sampai
  8 percobaan, dengan progres terlihat.
- **Kriteria uji Muse diperbaiki** — HTTP 403 JSON dari
  `/api/auth/check` tanpa cookie sesi adalah jawaban auth biasa dan
  berarti Muse terjangkau (bukti: halaman 200, aset 200,
  `/api/session` 401, `/api/auth/check` 403). Hanya 403 berbukti
  WAF/region (HTML/tantangan/cloudflare/blocked), 5xx, atau timeout
  yang dinyatakan gagal. Bukti content-type/server/body dicatat di
  diagnostik.

## Baru di 1.2.8

- **Uji Muse diperdalam per endpoint** — halaman depan muse.ai
  bisa 200 walau API/websocket ditolak server config gratis.
  Sekarang Hubungkan menguji halaman, aset statis, `/api/session`,
  `/api/auth/check`, dan host websocket `hatch.metaaivm.com` lewat
  tunnel; status terhubung hanya bila semuanya lolos. Hasil uji
  per endpoint tampil di kartu status.
- **Reshuffle otomatis lintas negara** — maks. 6 profil tersimpan,
  lalu maks. 8 config baru: India dulu, kemudian Singapura,
  Jepang, Belanda, Jerman dari Serendib Nodes. Riwayat tiap
  percobaan + alasan gagalnya tampil di kartu status.
- **Anti IP campuran** — DNS tanpa fallback langsung, QUIC/UDP 443
  diblokir di core agar WebView jatuh ke HTTP/2 TCP lewat tunnel,
  egress IPv4 saja. Proxy WebView tanpa aturan DIRECT/bypass
  selain loopback, jadi seluruh lalu lintas slot konsisten lewat
  tunnel saat aktif.
- **Tombol Salin diagnostik** di tab VPS: versi, profil aktif
  (tanpa UUID/tautan), fase status, IP keluar, hasil uji Muse
  per endpoint, dan riwayat percobaan — siap ditempel ke laporan.

## Baru di 1.2.7

- **Uji Muse sebelum dinyatakan terhubung + Reshuffle otomatis** —
  IP keluar terbaca Mumbai saja belum cukup: server config gratis
  bisa ditolak Muse (halaman "Ada masalah"). Sekarang tombol
  **Hubungkan** menguji `https://muse.ai` lewat tunnel; bila
  gagal, aplikasi otomatis mencoba profil tersimpan berikutnya,
  lalu mengacak config India lain dari Serendib Nodes (maks. 3
  config baru), mengimpor dan menghubungkannya sendiri sampai ada
  yang lolos uji Muse. Progres percobaan tampil di kartu status.
- **Reload slot menunggu proxy selesai dipasang/dicabut** —
  sebelumnya slot dimuat ulang balapan dengan ProxyController,
  sehingga halaman error/"tidak tersedia" sampai refresh manual.
  Sekarang reload terjadi sekali, setelah callback proxy selesai,
  baik saat tunnel baru terhubung maupun saat diputuskan.
- **Konfigurasi Xray diperbaiki**: DNS lewat tunnel (detour proxy),
  sniffing http/tls/quic di inbound lokal, mux dimatikan eksplisit
  (tidak kompatibel dengan flow REALITY dan koneksi panjang Muse).
- Halaman error Muse saat tunnel aktif memunculkan petunjuk
  Reshuffle sekali, tanpa menutupi kotak chat.

## Baru di 1.2.6

- **Perbaikan status tunnel + slot putih** — akar masalahnya:
  pemeriksaan aktif tunnel memakai socket di thread UI (selalu gagal
  di Android), jadi status selalu "Belum terhubung" dan layar tahan
  Wajib VPS muncul walau tunnel jalan; sebaliknya proxy WebView
  dipasang hanya dari file keadaan sehingga bisa menunjuk port mati
  dan slot tampil putih. Sekarang service menulis **heartbeat** tiap
  10 detik selama core hidup, status punya fase
  menghubungkan/terhubung/gagal dengan **alasan kegagalan tampil
  persisten** di kartu status, proxy slot hanya dipasang setelah
  tunnel terbukti aktif dan dicabut otomatis bila tunnel putus
  (slot dimuat ulang jalur biasa, atau layar tahan bila Wajib VPS),
  dan label IP keluar membedakan **lewat tunnel** vs **langsung
  perangkat**.

## Baru di 1.2.5

- **Tombol Tambahkan otomatis + Reshuffle di halaman VPS** — ketuk
  **+ VMess** / **+ VLESS** / **+ Profil baru**, aplikasi mengambil
  daftar config gratis server **India** dari **Serendib Nodes**
  (`vpnlk.online/country/in/vmess|vless`), memilih ping terkecil,
  membuka halaman config-nya di WebView dalam aplikasi (pemeriksaan
  singkat situs diselesaikan normal di sana), lalu mengisi kolom
  **nama profil** (mis. "VMess India • 62 ms") dan **tautan**
  `vmess://`/`vless://` otomatis. Tinggal ketuk **Impor & Simpan
  Profil** lalu **Hubungkan**. Tombol **🔀 Acak / Reshuffle**
  mengambil config India lain secara acak (berbeda dari sebelumnya,
  diutamakan separuh ping terkecil). Satu permintaan daftar per
  ketuk, timeout jelas, error ditampilkan apa adanya, dan kolom
  tetap bisa diisi manual. Tidak ada config karangan.
- **Tutorial video dihapus dari aplikasi** — tidak ada lagi tombol
  atau tautan tutorial; panduan singkat di halaman VPS tetap ada.

## Baru di 1.2.4

- **Tunnel VPS terhubung langsung dari dalam aplikasi — tanpa
  install aplikasi lain.** Core **Xray resmi** (AndroidLibXrayLite
  v26.12.22, `libgojni.so` arm64-v8a + armeabi-v7a) ditanam di APK
  dan dijalankan sebagai proxy lokal HTTP/SOCKS di `127.0.0.1`;
  WebView tiap slot diarahkan ke proxy itu lewat AndroidX WebKit
  **ProxyController** di proses slot masing-masing. Tombol
  **Hubungkan** pada profil menyalakan core, lalu status
  "terhubung" hanya tampil setelah **tes IP keluar lewat tunnel
  berhasil** (IP + kota/negara ditampilkan, mis. Mumbai, India);
  bila tes gagal core dimatikan dan alasannya ditampilkan.
  **Putuskan** mematikan core dan mencabut proxy semua slot.
  Service foreground menjaga tunnel tetap hidup saat dashboard
  ditutup. Saklar **Wajib lewat VPS** tetap menahan slot bila
  tunnel mati. APK membesar menjadi ±25 MB karena core-nya; itu
  diterima demi tidak perlu memasang v2rayNG.
- Profil REALITY kini membaca `pbk`/`sid`/`spx`/`fp` dari tautan;
  VMess membaca `aid`/`scy`. Konfigurasi Xray dihasilkan dari
  profil aktif (TCP/WS/gRPC/HTTPUpgrade/XHTTP, TLS/REALITY, flow).

## Baru di 1.2.3

- **Halaman VPN dihapus, diganti VPS (gaya Gemuse)** — tab bawah kini
  **Akun, Monitor, VPS, Sesi, Pengaturan**. Ninja VPN dan Urban VPN
  tidak lagi ditampilkan. Halaman **VPS** berisi profil koneksi
  **VMess/VLESS**: impor tautan `vmess://` (base64 JSON maupun format
  `uuid@host`) dan `vless://` dengan transport TCP, WebSocket, gRPC,
  HTTPUpgrade, XHTTP, keamanan TLS/REALITY, dan flow
  `xtls-rprx-vision`; tautan divalidasi (host, port, UUID) dan
  VLESS TCP tanpa TLS/REALITY ditolak. Profil tersimpan **terenkripsi
  AES-GCM dengan kunci Android Keystore**, bisa dipilih sebagai profil
  aktif, diuji jangkauan servernya (tes TCP host:port + latensi),
  disalin tautannya, dan dihapus. Kartu status menampilkan tunnel
  perangkat yang sebenarnya aktif/tidak dan tombol **Periksa IP
  keluar**.
- **Panduan alur tutorial di halaman VPS** — tombol **+ Profil baru /
  + VLESS / + VMess**, panduan singkat ala tutorial Gebang Studio
  (ambil config gratis di **Serendib Nodes** `vpnlk.online`: filter
  India, tipe VMess, ping terkecil; beri nama "VMess India"; tempel
  config), tombol **Buka Serendib Nodes**, saklar **Wajib lewat VPS** (slot
  ditahan dan halaman tidak dimuat bila tunnel belum aktif, agar akun
  tidak terbuka lewat jalur biasa), tombol **Hubungkan** per profil
  (salin tautan + buka aplikasi tunnel), dan **Periksa IP keluar**
  yang menampilkan IP beserta kota/negara bila terdeteksi (mis.
  Mumbai, India). Peringatan jujur ikut ditampilkan: config gratis
  berarti lalu lintas melewati server orang lain.
- **Batas jujur tunnel** — core Xray/tun2socks **belum ditanam** di
  versi ini: biner resmi AndroidLibXrayLite berukuran ±63 MB untuk
  semua arsitektur, jauh lebih besar dari APK Bukit Manager (±215 KB),
  dan binernya tidak bisa ikut source teks di GitHub sehingga build
  tidak bisa direproduksi dari repo. Koneksi dijalankan aplikasi
  tunnel (v2rayNG/NekoBox/sing-box): salin tautan profil, impor dari
  clipboard di aplikasi itu, tekan Connect, lalu periksa IP keluar di
  halaman VPS. Status tidak pernah dikarang "terhubung".

## Baru di 1.2.2

- **Chip token persen di dalam slot/percakapan** — top bar slot (semua
  platform Muse, Claude, Gemini, ChatGPT) kini menampilkan chip kecil
  token dengan mini progress bar, tanpa menutupi kotak chat. Sumber
  angkanya berurutan dan selalu berlabel jujur: **1)** persen sisa yang
  kamu isi manual di dialog Edit (mis. "Sisa token 72% • 31B", selalu
  didahulukan); **2)** persen pemakaian yang benar-benar tampil di
  halaman platform, dibaca berkala dan berlabel "(halaman)" — mis.
  "Token terpakai 28% (halaman)" atau "Sisa token 72% (halaman)";
  **3)** bila tidak ada data persen, perkiraan token dari teks percakapan
  yang terlihat di halaman (~4 karakter per token), berlabel jelas
  "≈12rb token chat (perkiraan)" — ini perkiraan konteks terlihat,
  **bukan** sisa kuota. Ketuk chip untuk membuka Edit dan mengisi sisa
  token + persen cepat dari dalam percakapan. Kartu dashboard menampilkan
  data yang sama (manual didahulukan, lalu persen halaman).
- **Ninja VPN pilihan utama** — halaman **VPN** kini menaruh **Ninja
  VPN** di atas: gratis tanpa daftar akun, tombol besar **Aktifkan Ninja
  VPN** bila aplikasinya terpasang (membuka Ninja agar kamu menekan
  Connect), atau **Pasang Ninja VPN (sekali saja)** ke Play Store bila
  belum. Pasang sekali, sesudah itu cukup buka dari Bukit Manager dan
  tekan Connect; kembali ke Bukit Manager, status VPN di atas terbaca
  aktif dan semua slot ikut memakai IP VPN. Batasnya jujur: Ninja adalah
  aplikasi terpisah (`app.ninjavpn.android`), jadi tidak bisa diaktifkan
  dari dalam Bukit Manager tanpa memasangnya sekali; ekstensi Chrome
  Ninja VPN adalah produk berbeda dan tidak bisa jalan di WebView
  Android. Urban VPN (extension + peringatan keamanan + tombol aplikasi)
  tetap ada sebagai pilihan kedua yang diringkas.

## Baru di 1.2.1

- **Hapus / reset profil per slot** (semua platform Muse, Claude,
  Gemini, ChatGPT) — menu **⋮** pada kartu akun, dialog **Edit**, dan menu
  ⋮ di dalam slot kini punya **Hapus profil (reset slot)** berwarna merah
  dengan konfirmasi. Reset menghapus nama, foto, grup, favorit, sisa
  token, dan sesi login (logout); platform kembali ke Muse dan slot
  tampil kosong seperti baru ("Akun N", Belum dibuka). **Hapus foto
  profil** juga tampil di menu bila slot punya foto. Akun di platformnya
  sendiri tidak terhapus, hanya sesi di HP ini, dan slot lain tidak
  terpengaruh. Cara kerja sesi: metadata dihapus dari dashboard dan
  penanda reset ditulis; bila proses slot sedang berjalan ia diperintah
  membersihkan cookie/localStorage/cache-nya saat itu juga lalu menutup
  diri, bila tidak berjalan sesi dibersihkan saat slot dibuka sekali lagi
  **sebelum** halaman dimuat.
- **Tombol + di percakapan: kamera + galeri** — lampiran di
  Muse/Claude/Gemini/ChatGPT kini menawarkan **Ambil foto (kamera)**,
  **Rekam video (kamera)** bila halaman menerima video, dan **Pilih dari
  galeri/file**, menghormati jenis file yang diminta halaman (gambar /
  video / dokumen) dan pilihan banyak file. Kamera memakai delegasi
  intent Android dengan `FileProvider` sendiri
  (`com.bukit.manager.fileprovider`); aplikasi tidak meminta izin CAMERA.
  Batal memilih tidak membuat kotak chat macet.
- **VPN Extension (jujur)** — halaman **VPN** kini menjelaskan bahwa
  extension Urban VPN Proxy hanya untuk browser komputer
  (Chrome/Edge/Firefox): Android WebView dan Chrome Android tidak bisa
  menjalankan ekstensi Chrome, jadi extension tidak bisa dipasang/aktif
  di dalam Bukit Manager dan aplikasi tidak berpura-pura extension
  berjalan. Tombol **Buka Urban VPN Proxy Extension** membuka halaman
  resmi extension di Chrome Web Store untuk browser yang mendukung
  ekstensi, disertai **peringatan keamanan**: extension itu pernah
  dilaporkan peneliti keamanan mengumpulkan percakapan AI (ChatGPT,
  Claude, Gemini, dll.), jadi untuk akun Muse/AI lebih aman memakai
  aplikasi VPN resmi atau VPN lain tepercaya. Status VPN perangkat yang
  nyata dan satu tombol **Buka/Unduh Urban VPN** (aplikasi) tetap ada
  sebagai satu-satunya cara VPN Urban melindungi slot di HP ini.
- **Dialog menu mengikuti tema** — menu ⋮ kartu, menu di dalam slot,
  pemilih platform, Bukit Talk, pilihan lampiran, dan dialog konfirmasi
  kini memakai warna/sudut membulat tema aktif (terbaca di Ivory Emerald
  maupun Bukit Pro gelap), item destruktif berwarna merah; tidak lagi
  putih polos gaya lama.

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
  sebelum membuka slot bila ingin IP berbeda. (Sejak 1.2.1 halaman ini
  juga menjelaskan VPN extension dan peringatan keamanannya.)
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
  terbuka tombol disembunyikan agar tidak menutupi kotak chat), menu
  **Hapus profil (reset slot)** untuk mengosongkan slot itu saja tanpa
  mengganggu slot lain, tombol **+** percakapan dengan pilihan kamera
  foto/video atau galeri/file, tombol Back menavigasi riwayat WebView
  dulu.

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

1. Unduh `BukitManager-1.2.9.apk` dari halaman Releases.
2. Buka file APK di HP Android (minimal Android 9 / API 28). Izinkan
   "instal aplikasi dari sumber ini" bila diminta.
3. Untuk **update**: instal APK baru **menimpa** versi lama, jangan
   uninstall — agar sesi login semua slot tetap tersimpan. Pengaturan,
   favorit, dan grup dari versi sebelumnya tetap terbawa.

SHA-256 APK rilis 1.2.9: lihat catatan rilis v1.2.9 di GitHub.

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
   pilih/hapus foto, atau **Hapus profil (reset slot)** untuk
   mengosongkan slot seperti baru. Tekan lama kartu juga membuka Edit.
   Foto profil
   diambil otomatis dari akun yang login bila halaman platform
   menampilkannya.
4. Tombol **Broadcast** mengirim satu pesan ke target pilihan (semua /
   favorit / platform / grup). Gunakan **Template…** untuk memakai pesan
   tersimpan, atau "Simpan sebagai template" untuk menyimpan pesan baru.
   **Bukit Talk** adalah jalan pintas broadcast + akun terakhir aktif.
5. **Monitor** menunjukkan status slot & broadcast, **Sesi** daftar akun
   terakhir aktif, dan **VPS** berisi profil VMess/VLESS terenkripsi
   yang terhubung langsung dari dalam aplikasi (core Xray bawaan,
   tanpa aplikasi tunnel lain) beserta IP keluar terverifikasi.
   Chip token di atas percakapan slot
   menampilkan persen token akun itu; ketuk chip untuk mengisi manual.
6. Di **Pengaturan**, ekspor backup JSON sebelum ganti HP atau untuk
   berjaga-jaga; impor untuk memulihkan pengaturan. Sesi login tidak
   termasuk dalam backup.
7. Di dalam slot, ketuk tombol kecil **⋯** di tepi kanan untuk menu
   Dashboard / Broadcast / Muat Ulang. Geser tombol itu ke atas/bawah bila
   posisinya mengganggu; posisinya diingat untuk semua slot.
8. Untuk logout/reset satu akun: menu ⋮ pada kartu (atau di dalam slot)
   → **Hapus profil (reset slot)** → konfirmasi. Slot jadi kosong seperti
   baru; akun di platformnya tidak terhapus.
9. Untuk melampirkan foto/video di percakapan: ketuk tombol **+** di
   halaman platform, lalu pilih **Ambil foto/Rekam video (kamera)** atau
   **Pilih dari galeri/file**.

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
- Sisa kuota token **tidak** bisa dibaca otomatis secara andal dari web
  platform. Chip token di slot menampilkan, berurutan: persen sisa isian
  manual pengguna, persen pemakaian yang benar-benar tampil di halaman
  (berlabel "halaman"), atau perkiraan token teks percakapan yang
  terlihat (berlabel "perkiraan", bukan sisa kuota). Aplikasi tidak
  mengarang sisa kuota.
- Tunnel VPS bawaan mengarahkan lalu lintas **WebView slot** lewat
  proxy lokal core Xray; aplikasi lain di HP tidak ikut lewat tunnel
  (bukan VPN sistem). Satu tunnel aktif berarti semua slot berbagi
  IP keluar yang sama. Config gratis dari penyedia publik berarti
  lalu lintas melewati server orang lain — pakai untuk kebutuhan
  region, bukan perbankan/sandi penting.
- Reset profil membersihkan sesi dari proses slot itu sendiri: bila slot
  tidak sedang berjalan, sesi baru benar-benar terhapus saat slot dibuka
  sekali lagi (sebelum halaman dimuat); metadata profil sudah hilang dari
  dashboard sejak reset dikonfirmasi.
- Login Claude/Gemini/ChatGPT di WebView mengikuti kebijakan masing-masing
  platform; sebagian platform dapat meminta verifikasi tambahan.
- Backup hanya mencakup pengaturan aplikasi, **bukan sesi login dan bukan
  file foto profil**. Pindah HP tetap memerlukan login ulang di tiap slot.
- Aplikasi membuka situs platform di dalam slot dan mengecek update ke
  api.github.com; tidak ada server perantara dan tidak ada data yang
  dikirim ke pihak lain selain situs platform itu dan GitHub (cek versi).

## Cara Build dari Source

Tanpa Gradle — Java murni, dibangun manual dengan
aapt2 → javac → d8 → zipalign → apksigner. Core Xray
(AndroidLibXrayLite, MPL-2.0) dan AndroidX WebKit (Apache-2.0)
diunduh resmi oleh `fetch-core.sh` dengan verifikasi SHA-256 ke
folder `libs/` (biner tidak ikut repo teks):

- `libv2ray.aar` v26.12.22 dari
  github.com/2dust/AndroidLibXrayLite/releases — SHA-256
  `6dd2e2a0d7a07713790b96109020667594db920153c5a0e924a7dbfa166330e0`
- `webkit-1.13.0.aar` dari Google Maven — SHA-256
  `001c836ea612e835991288a7a66877f25288e4cf5ec89729ee7ae066e3491a35`

Prasyarat:

- JDK 17
- Android SDK: `platforms;android-34` dan `build-tools;35.0.0`
  (d8 34 crash membaca bytecode core Xray terbaru)
- Python 3 (+ Pillow hanya bila ingin membuat ulang ikon)

Lalu:

```bash
export JAVA_HOME=/path/ke/jdk-17
export ANDROID_SDK_ROOT=/path/ke/android-sdk
export KEYSTORE=/path/di/luar/repo/bukit-manager.keystore
export KEYSTORE_PASSWORD='password-keystore-anda'
./build.sh
```

Hasilnya `BukitManager-1.2.9.apk` di folder induk (bisa diubah lewat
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
fetch-core.sh            unduh + verifikasi core Xray & AndroidX WebKit ke libs/
```

Package: `com.bukit.manager` • versionName 1.2.9 • versionCode 15 •
minSdk 28 • targetSdk 34.
