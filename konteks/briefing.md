# Briefing TempChat

## Ringkasan proyek

TempChat adalah aplikasi Android untuk komunikasi sementara antara dua ponsel yang berdekatan. Aplikasi menggunakan Bluetooth untuk menghubungkan perangkat dan mengirim pesan teks, voice note (VN), foto dari kamera, serta file. Isi sesi dikelola sementara oleh TempChat dan dihapus ketika sesi berakhir. Pengguna dapat menyimpan media yang diterima ke perangkat; salinan yang disimpan itu tetap ada setelah sesi selesai.

## Tujuan

Bangun aplikasi Android yang benar-benar dapat digunakan pada dua perangkat fisik untuk:

1. Membuat atau bergabung dengan sesi satu lawan satu melalui Bluetooth tanpa memerlukan internet.
2. Bertukar pesan teks secara dua arah.
3. Merekam dan mengirim VN.
4. Mengambil foto dengan kamera dan mengirimkannya.
5. Mengirim file umum dengan persetujuan penerima serta indikator progres.
6. Menutup sesi dari kedua perangkat dan menghapus data sementara TempChat.

Android 16 adalah perangkat target utama untuk pengembangan dan demonstrasi. Jangan mengasumsikan bahwa Android 16 adalah satu-satunya versi yang harus didukung; pertahankan kompatibilitas proyek yang sudah ada kecuali pengguna menentukan sebaliknya.

## Keputusan produk yang sudah disepakati

- Fokus versi awal adalah koneksi dua perangkat, bukan grup.
- Pesan, VN, foto, dan file yang belum disimpan hanya berada di TempChat selama sesi.
- Penerima memiliki tombol **Simpan ke perangkat**. Salinan yang diekspor ke penyimpanan yang dipilih pengguna tetap permanen dan tidak dihapus saat sesi berakhir.
- Tombol **Akhiri sesi** ada pada kedua perangkat.
- Saat pengguna mengonfirmasi pengakhiran, aplikasi memberi tahu perangkat lain, menampilkan status **Sesi berakhir** di kedua sisi, menghapus data sementara milik TempChat, lalu menutup koneksi.
- Menutup aplikasi atau kehilangan koneksi mengakhiri sesi. Jika aplikasi tidak aktif sehingga tidak dapat menampilkan dialog saat itu, tampilkan status sesi berakhir ketika aplikasi dibuka kembali.
- VN dan foto adalah media yang direkam/diambil terlebih dahulu, kemudian dikirim sebagai lampiran. Bukan panggilan audio/video langsung atau live streaming.
- Gunakan Bluetooth Classic/RFCOMM sebagai jalur komunikasi awal yang sesuai untuk pertukaran data dua arah dan lampiran.

## Aktor dan alur utama

Ada dua aktor: **Pembuat sesi** dan **Peserta**. Kedua perangkat dapat mengirim maupun menerima setelah sesi tersambung.

### Membuat sesi dan chat

1. Pengguna membuka TempChat dan memilih **Buat sesi** atau **Gabung sesi**.
2. Aplikasi menjelaskan dan meminta izin Bluetooth yang diperlukan. Jika dibutuhkan, gunakan dialog sistem Android untuk mengaktifkan Bluetooth atau membuat perangkat dapat ditemukan.
3. Pengguna memilih perangkat yang tersedia atau menerima koneksi.
4. Setelah terhubung, aplikasi menampilkan ruang chat dan status koneksi.
5. Pengguna mengirim teks, merekam VN, mengambil foto, atau memilih file.

### Mengirim media/file

1. Pengirim menyiapkan konten dan melihat nama/jenis/ukuran atau durasinya sebelum mengirim.
2. Penerima melihat permintaan dengan metadata yang sesuai, lalu memilih **Terima** atau **Tolak**.
3. Jika diterima, aplikasi mengirim data dengan progres yang terlihat dan status berhasil/gagal/dibatalkan.
4. Konten yang berhasil diterima dapat dilihat atau diputar di TempChat dan memiliki tombol **Simpan ke perangkat**.
5. Jika pengguna menyimpan, aplikasi membuka pemilih lokasi sistem dan menyalin konten ke lokasi yang dipilih.

### Mengakhiri sesi

1. Salah satu pengguna memilih **Akhiri sesi**.
2. Perangkat yang memulai menampilkan konfirmasi lokal.
3. Jika pengguna memilih **Ya**, kirim pesan akhir sesi ke perangkat lain sebelum menutup koneksi.
4. Kedua perangkat menampilkan **Sesi berakhir**, membuang pesan dan media sementara TempChat, lalu menutup socket.
5. Jika koneksi putus mendadak atau aplikasi ditutup, tandai sesi berakhir dan bersihkan data sementara sesegera mungkin; lakukan pembersihan sisa saat aplikasi diluncurkan kembali.

## Cakupan MVP

### Termasuk

- Android native dengan Kotlin.
- Satu koneksi aktif antara dua perangkat.
- Penemuan/pemilihan perangkat dan koneksi Bluetooth Classic.
- Pesan teks dua arah.
- Rekam, pratinjau, kirim, dan putar VN.
- Ambil foto, pratinjau, dan kirim foto.
- Pilih dan kirim file umum.
- Persetujuan penerima untuk lampiran sebelum transfer.
- Progres, pembatalan, dan pesan kegagalan transfer.
- Simpan salinan file/media ke lokasi pilihan pengguna menggunakan pemilih dokumen Android.
- Pengakhiran sesi dan penghapusan pesan/file sementara TempChat.
- Penanganan izin, Bluetooth mati/tidak tersedia, koneksi putus, dan aplikasi dibuka kembali setelah sesi berakhir.

### Di luar MVP

- Panggilan suara/video langsung atau live camera streaming.
- Chat grup atau lebih dari dua perangkat.
- Akun, server, cloud, sinkronisasi, atau ketergantungan internet.
- Riwayat chat permanen, backup, atau pemulihan sesi.
- Fitur sosial seperti status online, profil, kontak, dan notifikasi push.
- Janji penghapusan salinan yang sengaja disimpan pengguna di luar TempChat.

## Persyaratan fungsional

- **FR-01 Koneksi:** pengguna dapat membuat dan bergabung ke sesi; UI selalu menunjukkan status mencari, menunggu, menghubungkan, tersambung, atau terputus.
- **FR-02 Teks:** teks dikirim dua arah, dibedakan berdasarkan pengirim, dan ditampilkan selama sesi.
- **FR-03 VN:** minta izin mikrofon pada saat diperlukan; rekam, pratinjau, batalkan atau kirim; penerima dapat memutar VN.
- **FR-04 Kamera:** sediakan aksi kamera untuk mengambil foto, pratinjau, batalkan atau kirim.
- **FR-05 Lampiran:** sebelum mengirim, tampilkan metadata yang diketahui; penerima dapat menerima/menolak; tampilkan progres dan hasil transfer.
- **FR-06 Simpan:** tombol **Simpan ke perangkat** mengekspor salinan yang diterima melalui pemilih dokumen sistem. Keberhasilan simpan ditampilkan kepada pengguna.
- **FR-07 Akhiri sesi:** konfirmasi pengakhiran, pemberitahuan ke peer sebelum socket ditutup jika koneksi tersedia, status akhir di kedua sisi, pembersihan data aplikasi, dan penutupan koneksi.
- **FR-08 Pemulihan:** sesi tidak dilanjutkan setelah aplikasi ditutup atau koneksi terputus; data sementara tertinggal dibersihkan pada pemulihan/lain kali aplikasi dibuka.

## Rancangan teknis awal

- Gunakan Kotlin dan struktur Android yang sudah ada. Jika proyek masih kosong, pilih pola UI native Android yang konsisten dan sederhana; jangan menambahkan framework besar tanpa alasan.
- Isolasi Bluetooth dalam komponen koneksi tersendiri. Operasi socket dan transfer tidak boleh memblokir UI.
- Gunakan protokol aplikasi dengan tipe pesan eksplisit, misalnya `TEXT`, `ATTACHMENT_OFFER`, `ATTACHMENT_ACCEPT`, `ATTACHMENT_REJECT`, `TRANSFER_CHUNK`, `TRANSFER_COMPLETE`, `TRANSFER_CANCEL`, `SESSION_END`, dan `HEARTBEAT` jika diperlukan.
- Setiap lampiran memiliki ID, nama, MIME type, ukuran byte, jenis konten, dan durasi bila itu VN. Gunakan framing/panjang data yang jelas agar stream dapat dibaca kembali dengan benar; jangan menganggap satu pemanggilan read sama dengan satu pesan lengkap.
- Kirim lampiran dalam potongan (chunk), dengan penanganan progres, kegagalan, dan pembatalan.
- Simpan pesan dan media sesi dalam memori/lokasi privat sementara aplikasi. Bedakan jelas file sementara dari salinan yang diekspor pengguna.
- Sediakan satu komponen/session manager yang menjadi pemilik siklus hidup sesi dan bertanggung jawab pada penutupan socket serta pembersihan data.
- Minta izin Android seperlunya dan pada saat fitur digunakan: izin Bluetooth Nearby devices yang relevan, mikrofon untuk VN, dan kamera bila implementasi kamera di dalam aplikasi memerlukannya. Jelaskan tujuan izin sebelum dialog sistem.

## Prinsip pengalaman pengguna

- Aksi utama mudah ditemukan: **Buat sesi**, **Gabung sesi**, tombol teks, mikrofon, kamera, lampiran, dan **Akhiri sesi**.
- Tampilkan status transfer dan ukuran/durasi media sebelum penerima menyetujui.
- Bedakan **Tolak transfer** dari **Akhiri sesi**.
- Tampilkan teks yang jelas saat Bluetooth/izin tidak tersedia.
- Jangan mengklaim file yang disimpan pengguna akan terhapus oleh TempChat.
- Beri tahu pengguna bahwa rekaman suara dan foto hanya dikirim setelah tindakan **Kirim**.

## Kriteria penerimaan MVP

- Dua ponsel Android 16 dapat membuat koneksi, bertukar teks, dan mengakhiri sesi.
- VN yang direkam di satu ponsel dapat dikirim, diterima, dan diputar di ponsel lain.
- Foto yang diambil lewat alur kamera aplikasi dapat dikirim dan ditampilkan di perangkat penerima.
- File/media tidak dikirim sebelum penerima menyetujui.
- Progres dan hasil transfer terlihat, termasuk jika transfer gagal atau dibatalkan.
- Menyimpan media membuat salinan di lokasi pengguna; salinan tersebut masih ada setelah sesi berakhir.
- Setelah sesi normal berakhir, pesan dan lampiran sementara tidak muncul sebagai riwayat ketika aplikasi memulai sesi berikutnya.
- Koneksi terputus atau aplikasi ditutup tidak menyebabkan sesi lama dianggap aktif saat dibuka lagi.

## Catatan batas klaim

Pembersihan hanya menjamin penghapusan data yang dikelola TempChat. Aplikasi tidak dapat menghapus salinan yang telah diekspor pengguna atau mengendalikan rekam layar, screenshot, maupun salinan eksternal. Pairing/bonding Bluetooth yang dikelola Android dapat tetap ada setelah sesi berakhir.
