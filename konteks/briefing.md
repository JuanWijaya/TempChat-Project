# Briefing TempChat

## Ringkasan proyek

TempChat adalah aplikasi Android untuk komunikasi sementara antarperangkat yang berdekatan, baik **satu lawan satu (1-on-1)** maupun **obrolan grup**, menggunakan Bluetooth Classic tanpa internet. Pengguna dapat mengirim pesan teks, voice note (VN), foto dari kamera atau galeri, audio, kontak, serta dokumen. Seluruh isi sesi dikelola sementara oleh TempChat dan dihapus ketika sesi berakhir. Pengguna dapat menyimpan media atau file yang diterima ke perangkat secara permanen melalui tombol simpan/unduh; salinan yang telah diekspor tersebut tetap ada setelah sesi selesai.

## Tujuan

Bangun aplikasi Android yang benar-benar dapat digunakan pada perangkat fisik untuk:

1. Membuat atau bergabung dengan sesi **1-on-1** maupun **grup** melalui Bluetooth Classic tanpa memerlukan internet.
2. Bertukar pesan teks secara dua arah (1-on-1) maupun multi-perangkat melalui Host sebagai relay (grup).
3. Merekam dan mengirim VN, serta langsung menampilkan pemutar VN di ruang chat.
4. Mengambil foto dengan kamera atau memilih dari galeri dan mengirimkannya dengan pratinjau langsung di ruang chat.
5. Mengirim berbagai kategori lampiran (galeri, kamera, kontak, audio, dokumen) dengan model unduh yang ringan dan indikator progres.
6. Menutup atau keluar dari sesi dan menghapus seluruh data sementara TempChat pada perangkat yang mengakhiri sesi.

Android 16 adalah perangkat target utama untuk pengembangan dan demonstrasi. Jangan mengasumsikan bahwa Android 16 adalah satu-satunya versi yang harus didukung; pertahankan kompatibilitas proyek yang sudah ada kecuali pengguna menentukan sebaliknya.

## Keputusan produk yang sudah disepakati

- TempChat mendukung dua mode sesi: **1-on-1** (dua perangkat) dan **Grup** (topologi star via Bluetooth Classic RFCOMM dengan 1 perangkat **Host** sebagai server/relay dan hingga 5 **Peserta**).
- Pesan, VN, foto, dan file yang belum disimpan permanen hanya berada di penyimpanan sementara privat TempChat selama sesi.
- **Model Transfer Lampiran (Model 1 — Preview & Download tanpa Tolak/Terima):**
  - Media ringan seperti **VN** dan **foto berukuran ≤ 2 MB** ditransfer otomatis ke penyimpanan sementara aplikasi agar penerima langsung melihat pratinjau foto atau memutar VN di ruang chat, disertai tombol **Simpan ke perangkat** untuk menyimpan salinan permanen.
  - **Dokumen, audio, kontak, atau foto/file berukuran > 2 MB** tidak ditransfer paksa otomatis; penerima melihat kartu informasi (nama, jenis, ukuran) dengan tombol **Unduh** (serta **Batalkan** saat proses transfer berjalan). Setelah selesai diunduh ke penyimpanan sementara, penerima dapat melihat pratinjau atau menekan **Simpan ke perangkat**.
- Penerima memiliki tombol **Simpan ke perangkat**. Salinan yang diekspor ke penyimpanan yang dipilih pengguna tetap permanen dan tidak dihapus saat sesi berakhir.
- **Aturan pengakhiran sesi:**
  - Pada mode **1-on-1**, kedua perangkat memiliki tombol **Akhiri sesi**. Konfirmasi akan memberi tahu perangkat lawan, menampilkan **Sesi berakhir** di kedua sisi, menghapus data sementara, lalu menutup koneksi.
  - Pada mode **Grup**, **Peserta** memiliki tombol **Keluar grup** (menghapus data sementara di perangkat peserta tersebut tanpa membubarkan grup bagi anggota lain), sedangkan **Host** memiliki tombol **Bubarkan grup** (mengakhiri sesi untuk seluruh anggota dan menghapus data sementara).
- Menutup aplikasi atau kehilangan koneksi ke lawan/Host mengakhiri sesi pada perangkat terkait. Jika aplikasi tidak aktif sehingga tidak dapat menampilkan dialog saat itu, tampilkan status sesi berakhir ketika aplikasi dibuka kembali.
- VN dan foto adalah media yang direkam/diambil terlebih dahulu, kemudian dikirim sebagai lampiran. Bukan panggilan audio/video langsung atau live streaming.
- Gunakan Bluetooth Classic/RFCOMM sebagai jalur komunikasi untuk pertukaran data 1-on-1 dan relay grup.

## Aktor dan alur utama

Ada dua peran: **Pembuat sesi (Host)** dan **Peserta**. Pada mode grup, Host bertindak sebagai koordinator koneksi serta relay pesan dan cache sementara lampiran untuk peserta lain.

### Membuat sesi dan chat

1. Pengguna membuka TempChat dari halaman landing, mengetuk **Mulai Chat**, lalu memilih mode **1-on-1** atau **Grup** (**Buat sesi** / **Gabung sesi**).
2. Aplikasi menjelaskan dan meminta izin Bluetooth yang diperlukan. Jika dibutuhkan, gunakan dialog sistem Android untuk mengaktifkan Bluetooth atau membuat perangkat dapat ditemukan.
3. Pada mode 1-on-1, setelah perangkat terhubung langsung masuk ke ruang chat. Pada mode grup, Host dapat melihat daftar peserta yang bergabung dan masuk ke ruang chat kapan saja (peserta baru tetap dapat bergabung selama kapasitas grup belum penuh).
4. Setelah terhubung, aplikasi menampilkan ruang chat, header info koneksi/daftar anggota grup, pengatur tema terang/gelap, serta input teks, emoji, kamera cepat, VN, dan menu lampiran 5 kategori.

### Mengirim dan mengunduh media/file (Model 1)

1. Pengirim menyiapkan konten (VN, foto kamera, atau file dari kategori galeri/kontak/audio/dokumen) dan meninjau pratinjau/metadata sebelum mengirim.
2. Pada mode grup, kiriman peserta ditransfer ke Host terlebih dahulu agar Host dapat menyebarkan penawaran dan melayani unduhan ke peserta lain.
3. Untuk VN dan foto ≤ 2 MB, perangkat penerima otomatis mengunduhnya ke penyimpanan sementara agar langsung dapat diputar/dipratinjau. Untuk dokumen, audio, kontak, dan file > 2 MB, penerima melihat kartu metadata dengan tombol **Unduh**.
4. Saat transfer berjalan, pengguna melihat indikator progres dan opsi **Batalkan**.
5. Konten yang selesai diunduh ke penyimpanan sementara dapat dilihat/diputar di TempChat dan memiliki tombol **Simpan ke perangkat** untuk menyalin ke folder permanen lewat pemilih dokumen sistem.

### Mengakhiri atau keluar sesi

1. Pada **1-on-1**, salah satu pengguna memilih **Akhiri sesi** dan mengonfirmasi. Aplikasi mengirim `SESSION_END`, membersihkan data sementara, dan menutup socket di kedua perangkat.
2. Pada **Grup**:
   - Jika **Peserta** memilih **Keluar grup**, peserta mengirim `GROUP_LEAVE`, membersihkan data sementara di perangkatnya sendiri, dan menutup koneksi; anggota grup lainnya tetap terhubung.
   - Jika **Host** memilih **Bubarkan grup**, Host mengirim `SESSION_END` ke seluruh peserta, membersihkan data sementara, dan menutup semua socket.
3. Jika koneksi putus mendadak atau aplikasi ditutup, tandai sesi berakhir dan bersihkan data sementara sesegera mungkin; lakukan pembersihan sisa saat aplikasi diluncurkan kembali.

## Cakupan MVP & Revisi Terkini

### Termasuk

- Android native dengan Kotlin & Jetpack Compose (tema terang/gelap).
- Mode **1-on-1** dan mode **Chat Grup** (topologi star via Bluetooth Classic RFCOMM, hingga 5 peserta).
- Penemuan/pemilihan perangkat dan koneksi Bluetooth Classic.
- Pesan teks dua arah dan relay grup dengan nama/identitas pengirim.
- Dukungan emoji, rekam/pratinjau/kirim/putar VN, tombol kamera cepat, serta menu lampiran 5 kategori (galeri, kamera, kontak, audio, dokumen).
- Model 1 transfer lampiran: auto-transfer VN & foto ≤ 2 MB untuk pratinjau langsung, serta tombol **Unduh** untuk file besar/dokumen tanpa alur Tolak/Terima.
- Progres, pembatalan, dan pesan kegagalan transfer.
- Simpan salinan file/media ke lokasi pilihan pengguna menggunakan pemilih dokumen Android.
- Pengakhiran sesi / keluar grup dan penghapusan pesan/file sementara TempChat.
- Penanganan izin, Bluetooth mati/tidak tersedia, koneksi putus, dan pembersihan sisa data saat aplikasi dibuka kembali.

### Di luar cakupan

- Panggilan suara/video langsung atau live camera streaming.
- Akun, server, cloud, sinkronisasi, atau ketergantungan internet.
- Riwayat chat permanen, backup, atau pemulihan sesi.
- Fitur sosial seperti status online permanen, profil akun, dan notifikasi push.
- Migrasi Host otomatis jika Host grup keluar mendadak.
- Janji penghapusan salinan yang sengaja disimpan pengguna di luar TempChat.

## Persyaratan fungsional

- **FR-01 Koneksi:** pengguna dapat membuat dan bergabung ke sesi 1-on-1 maupun grup; UI selalu menunjukkan status mencari, menunggu, menghubungkan, tersambung, jumlah peserta grup, atau terputus.
- **FR-02 Teks & Identitas:** teks dikirim dua arah atau di-relay di grup, dibedakan berdasarkan pengirim (beserta nama pengirim di grup), dan hanya tampil selama sesi.
- **FR-03 VN:** minta izin mikrofon pada saat diperlukan; rekam, pratinjau, batalkan atau kirim; penerima dapat langsung memutar VN di ruang chat.
- **FR-04 Kamera:** sediakan aksi kamera cepat maupun dari menu lampiran untuk mengambil foto, pratinjau, batalkan atau kirim.
- **FR-05 Lampiran (Model 1):** sebelum mengirim, tampilkan metadata; VN & foto ≤ 2 MB otomatis ditransfer ke penyimpanan sementara untuk pratinjau, sedangkan dokumen/audio/kontak/file > 2 MB menyediakan tombol **Unduh**; tampilkan progres, opsi **Batalkan**, dan hasil transfer.
- **FR-06 Simpan:** tombol **Simpan ke perangkat** mengekspor salinan yang diterima melalui pemilih dokumen sistem. Keberhasilan simpan ditampilkan kepada pengguna.
- **FR-07 Akhiri / Keluar Sesi:** konfirmasi pengakhiran/keluar grup, pemberitahuan ke lawan/Host/peserta sebelum socket ditutup jika koneksi tersedia, pembersihan data aplikasi sementara, dan penutupan koneksi sesuai peran.
- **FR-08 Pemulihan:** sesi tidak dilanjutkan setelah aplikasi ditutup atau koneksi terputus; data sementara tertinggal dibersihkan pada pemulihan/lain kali aplikasi dibuka.

## Rancangan teknis

- Gunakan Kotlin, Jetpack Compose, dan struktur Android yang sudah ada.
- Isolasi Bluetooth dalam komponen `BluetoothController` / `AndroidBluetoothController`. Untuk mode grup, Host mempertahankan `BluetoothServerSocket` untuk menerima beberapa `BluetoothSocket` peserta (masing-masing dengan reader coroutine dan antrean tulis tersendiri).
- Gunakan protokol aplikasi ber-framing (`FrameCodec`) dengan tipe pesan eksplisit: `TEXT`, `ATTACHMENT_OFFER`, `ATTACHMENT_ACCEPT` (permintaan unduh), `TRANSFER_CHUNK`, `TRANSFER_COMPLETE`, `TRANSFER_CANCEL`, `SESSION_END`, `HEARTBEAT`, serta paket grup (`GROUP_JOIN_HELLO`, `GROUP_WELCOME`, `GROUP_MEMBER_LIST`, `GROUP_TEXT`, `GROUP_ATTACHMENT_OFFER`, `GROUP_LEAVE`).
- Setiap lampiran memiliki ID, nama, MIME type, ukuran byte, jenis konten, dan durasi bila itu VN. Kirim lampiran dalam potongan (chunk) dengan antrean per-peer agar transfer antarpeserta tidak saling menumpuk/merusak stream.
- Simpan pesan dan media sesi dalam memori/lokasi privat sementara aplikasi (`TempStorageManager`). Pada grup, Host menyimpan salinan lampiran sementara untuk melayani permintaan unduh peserta lain selama sesi aktif.
- Sediakan satu `SessionManager` sebagai pemilik siklus hidup sesi, manajemen anggota grup, transfer, dan pembersihan data.
- Minta izin Android seperlunya dan pada saat fitur digunakan: izin Bluetooth Nearby devices yang relevan, mikrofon untuk VN, dan kamera untuk foto.

## Prinsip pengalaman pengguna

- Aksi utama mudah ditemukan: **Mulai Chat**, pilihan **1-on-1** & **Grup** (**Buat sesi** / **Gabung sesi**), teks, emoji, kamera cepat, mikrofon, lampiran 5 kategori, pengatur tema, dan **Akhiri / Keluar sesi**.
- Tampilkan status transfer dan ukuran/durasi media dengan jelas pada kartu lampiran maupun tombol **Unduh**.
- Bedakan dengan jelas antara pratinjau sementara di ruang chat dan **Simpan ke perangkat** (ekspor permanen).
- Tampilkan teks yang jelas saat Bluetooth/izin tidak tersedia.
- Jangan mengklaim file yang disimpan pengguna akan terhapus oleh TempChat.
- Beri tahu pengguna bahwa rekaman suara dan foto hanya dikirim setelah tindakan **Kirim**.

## Kriteria penerimaan

- Dua ponsel dapat membuat koneksi 1-on-1, serta hingga beberapa ponsel (Host + peserta) dapat membuat dan berkomunikasi dalam sesi grup melalui Bluetooth Classic tanpa internet.
- VN dan foto ringan yang dikirim langsung terunduh ke penyimpanan sementara penerima dan bisa langsung diputar/dilihat tanpa tombol Terima/Tolak.
- Dokumen/file besar menampilkan kartu dengan tombol **Unduh**, progres transfer, opsi **Batalkan**, dan **Simpan ke perangkat** setelah selesai.
- Di grup, pesan dan lampiran menampilkan nama pengirim; peserta yang keluar grup hanya mengakhiri sesi di perangkatnya sendiri, sedangkan Host yang membubarkan grup mengakhiri sesi untuk semua anggota.
- Menyimpan media membuat salinan permanen di lokasi pengguna; salinan tersebut masih ada setelah sesi berakhir, sedangkan seluruh pesan dan file sementara TempChat terhapus bersih.

## Catatan batas klaim

Pembersihan hanya menjamin penghapusan data yang dikelola TempChat. Aplikasi tidak dapat menghapus salinan yang telah diekspor pengguna atau mengendalikan rekam layar, screenshot, maupun salinan eksternal. Pairing/bonding Bluetooth yang dikelola Android dapat tetap ada setelah sesi berakhir.
