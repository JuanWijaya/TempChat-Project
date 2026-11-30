# Rules Eksekusi Antigravity untuk TempChat

Gunakan file ini bersama `briefing.md`. `briefing.md` adalah sumber kebenaran untuk tujuan, fitur, alur, dan keputusan produk. Aturan berikut mengarahkan cara kerja agen saat mengimplementasikannya.

## 1. Mulai dengan memahami proyek

- Periksa struktur repository, README, konfigurasi Gradle, versi Android, pola UI, dan kode yang sudah ada sebelum mengedit.
- Pertahankan struktur dan konvensi yang sudah berjalan jika sesuai kebutuhan.
- Jika repository kosong, buat kerangka Android Kotlin minimal yang dapat dijalankan.
- Jangan menimpa atau menghapus pekerjaan pengguna yang sudah ada.
- Sebelum perubahan besar, jelaskan secara singkat file/modul yang akan disentuh dan alasannya.

## 2. Ikuti spesifikasi

- Perlakukan `briefing.md` sebagai acuan produk utama.
- Implementasikan MVP bertahap: fondasi aplikasi, koneksi dua perangkat, chat teks, transfer lampiran, VN/foto, simpan ke perangkat, lalu pengakhiran dan pembersihan sesi.
- Jangan menambahkan akun, cloud, internet, grup, panggilan langsung, live streaming, atau riwayat permanen tanpa permintaan eksplisit.
- Jangan mengubah keputusan penyimpanan: data TempChat bersifat sementara; salinan yang sengaja disimpan pengguna bersifat permanen.
- Jangan mengklaim aplikasi bekerja di dua perangkat bila hanya diuji di emulator atau secara lokal pada satu perangkat.
- Jika spesifikasi tidak menyebut detail kecil, pilih solusi paling sederhana yang tetap sesuai; catat asumsi penting dalam ringkasan pekerjaan.
- Jika keputusan produk yang saling bertentangan menghalangi implementasi, berhenti pada titik itu dan tanyakan satu pertanyaan yang spesifik. Tetap lanjutkan pekerjaan independen yang tidak bergantung pada jawaban tersebut.

## 3. Bangun komunikasi yang benar

- Bluetooth, perekaman audio, transfer file, dan operasi penyimpanan harus berjalan di luar thread UI.
- Pisahkan UI dari koneksi/protokol/siklus hidup sesi agar fitur mudah dirawat.
- Gunakan tipe pesan dan framing data eksplisit untuk stream Bluetooth. Jangan mengasumsikan batas `read()` sama dengan batas pesan.
- Lampiran dikirim sebagai metadata/penawaran, menunggu persetujuan penerima, lalu ditransfer dalam chunk dengan ukuran yang wajar.
- Tangani accept, reject, cancel, kegagalan, koneksi putus, dan file berukuran nol/terlalu besar dengan status yang jelas.
- Jangan memuat seluruh file besar ke RAM; gunakan stream dan penyimpanan sementara.
- Pastikan hanya satu sesi aktif sesuai ruang lingkup MVP.

## 4. Jaga siklus hidup dan data

- Satu pemilik sesi harus mengatur status koneksi, operasi transfer aktif, penutupan socket, dan pembersihan berkas sementara.
- Ketika sesi berakhir normal, kirim notifikasi `SESSION_END` sebelum menutup koneksi bila masih tersedia; kemudian bersihkan pesan, VN, foto, dan file sementara milik TempChat.
- Ketika aplikasi ditutup, proses dihentikan, atau koneksi hilang, sesi tidak boleh dipulihkan sebagai sesi aktif. Bersihkan sisa data sementara saat lifecycle memungkinkan dan pada peluncuran berikutnya.
- Kegagalan menghapus satu file tidak boleh membuat UI mengklaim penghapusan berhasil; catat status/error secara aman dan ulangi pembersihan saat startup.
- File yang diekspor pengguna ke lokasi di luar ruang privat aplikasi tidak boleh ikut dihapus saat sesi berakhir.
- Jangan menyimpan isi chat/media sesi ke log, analytics, database permanen, atau backup.
- Jangan tampilkan alamat perangkat atau data sensitif lain di log produksi kecuali memang diperlukan untuk debug lokal.

## 5. Izin dan privasi

- Minta izin runtime pada saat fitur terkait dipakai, bukan sekaligus tanpa konteks.
- Minta hanya izin Android yang diperlukan implementasi aktif.
- Tangani izin ditolak, ditolak permanen, Bluetooth mati, perangkat tidak mendukung Bluetooth, mikrofon/kamera tidak tersedia, dan pembatalan dari UI sistem.
- Jangan merekam atau mengambil foto tanpa aksi pengguna yang terlihat.
- Tampilkan pratinjau dan minta tindakan **Kirim** sebelum media yang direkam/diambil dikirim.
- Jelaskan batas penghapusan: TempChat dapat menghapus data yang dikelolanya, bukan salinan yang telah disimpan pengguna atau status pairing Android.

## 6. UX dan aksesibilitas

- Semua operasi asynchronous harus memiliki status loading/progres dan hasil sukses/gagal yang terlihat.
- Tombol **Akhiri sesi** harus berbeda dari tombol tolak/batalkan transfer.
- Jangan membiarkan tombol mengirim dapat ditekan berkali-kali saat satu transfer sedang berlangsung, kecuali memang dirancang untuk antrean.
- Gunakan label tombol yang jelas, ukuran teks terbaca, dukungan rotasi/layout yang wajar, dan deskripsi aksesibel untuk ikon penting.
- Pesan error harus menyebut langkah yang dapat dilakukan pengguna, bukan hanya kode teknis.

## 7. Ketergantungan dan perubahan

- Gunakan Android/Kotlin API dan library yang sudah dipakai repository bila memungkinkan.
- Tambahkan dependency baru hanya jika memberi manfaat nyata; jelaskan fungsi dan dampaknya dalam ringkasan.
- Jangan mengganti framework, menaikkan minimum SDK, mengubah application ID, atau menghapus fitur yang sudah ada tanpa alasan dan persetujuan pengguna.
- Pisahkan perubahan fitur yang tidak terkait. Hindari refactor luas saat membangun fitur kecil.
- Jangan memasukkan rahasia, kunci, token, atau informasi pribadi ke repository.

## 8. Verifikasi dan laporan kerja

- Untuk setiap perubahan, periksa diff dan pastikan tidak ada file yang berubah di luar tujuan.
- Gunakan build atau pemeriksaan yang sudah tersedia di repository bila aman dan dapat dijalankan; laporkan perintah/pemeriksaan yang berhasil dan yang belum dapat dilakukan.
- Jangan menambahkan rangkaian test baru tanpa kebutuhan yang jelas. Jika verifikasi perangkat fisik diperlukan, berikan langkah manual spesifik untuk dua ponsel.
- Sebelum menyatakan selesai, jelaskan fitur yang dibuat, cara menjalankan, hasil verifikasi, asumsi, dan keterbatasan yang masih ada.
- Jangan menyembunyikan kegagalan build, TODO penting, atau fitur yang baru berupa mock UI.
- Jangan mengklaim pengujian Bluetooth, audio, atau kamera berhasil kecuali benar-benar dijalankan pada perangkat yang sesuai.

## 9. Urutan kerja yang dianjurkan

1. Audit repository dan rangkum kondisi awal.
2. Pastikan aplikasi dapat dibangun dan dibuka.
3. Implementasikan status sesi serta koneksi Bluetooth dua arah.
4. Implementasikan chat teks dan framing protokol.
5. Implementasikan penawaran/persetujuan, transfer chunk, progres, dan pembatalan.
6. Tambahkan VN sebagai lampiran yang dapat dipratinjau dan diputar.
7. Tambahkan kamera untuk mengambil foto, pratinjau, dan pengiriman.
8. Tambahkan ekspor permanen melalui pemilih lokasi sistem.
9. Implementasikan akhiri sesi, deteksi putus koneksi, dan pembersihan.
10. Verifikasi pada dua perangkat fisik, khususnya Android 16, dan laporkan secara jujur bagian yang belum teruji.
