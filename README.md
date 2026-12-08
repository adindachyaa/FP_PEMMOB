# LaporLens ITS

Aplikasi Android native berbasis **Java + XML (Material Components)** untuk pelaporan kerusakan fasilitas Kampus Institut Teknologi Sepuluh Nopember (ITS) dengan **bukti kontekstual otomatis dari 4 sensor** (GPS, Kompas, Kemiringan/Accelerometer, Cahaya/Lux) dan **analisis foto otomatis menggunakan Gemini AI**.

## Fitur Utama

1. **Autentikasi Mahasiswa ITS (`LoginActivity` & `RegisterActivity`)**
   - Registrasi & login dengan NRP unik dan enkripsi kata sandi **SHA-256** di database lokal SQLite (`laporlens.db`).
   - Manajemen sesi login, filter terakhir, dan preferensi Auto Dark Mode menggunakan `SharedPreferences`.
2. **Dashboard & Daftar Laporan (`MainActivity`)**
   - Statistik status laporan (*Total, Menunggu, Diproses, Selesai*), pencarian teks, dan filter kategori horizontal.
   - Daftar laporan menggunakan `ListView` + Custom `ArrayAdapter` (`ReportAdapter`) dengan *ViewHolder pattern*, thumbnail *rounded*, badge status/urgensi, dan 3 pill metadata sensor.
   - Fitur hapus laporan (*long-click* dengan dialog konfirmasi), dialog profil, dan **Auto Dark Mode berbasis Sensor Cahaya (Lux)** dengan hysteresis (`< 10 Lux` → Night Mode, `> 80 Lux` → Light Mode).
3. **Pengambilan Foto + Kunci 4 Sensor Real-Time + Analisis AI (`CreateReportActivity`)**
   - Dashboard Grid 2×2 real-time untuk **GPS** (kombinasi `GPS_PROVIDER` + `NETWORK_PROVIDER` + `getLastKnownLocation()` + deteksi Mock GPS), **Kompas** (`TYPE_ROTATION_VECTOR` / fallback `ACCEL` + `MAG`), **Kemiringan & Stabilitas** (Pitch, Roll, Stabil/Goyang), serta **Cahaya (Lux)**.
   - Mengunci (*snapshot*) seluruh nilai sensor sebelum kamera dibuka (`ACTION_IMAGE_CAPTURE` + `FileProvider`).
   - Integrasi **Gemini 2.5 Flash API** untuk mengisi kategori, urgensi, draf deskripsi, dan validasi konsistensi sensor (dengan *fallback* lokal otomatis jika offline atau API key belum diisi).
4. **Detail Laporan & Tindak Lanjut (`DetailReportActivity`)**
   - Hero foto, ringkasan 4 sensor kontekstual, catatan AI, serta dialog perbarui status tindak lanjut ke SQLite.
   - Aksi cepat: fokus ke peta kerucut arah, buka Google Maps eksternal (`geo:`), hubungi pengelola ITS (`ACTION_DIAL`), dan ekspor/bagikan **PDF** (`PdfDocument` + `FileProvider`).
5. **Peta Laporan & Kerucut Arah Pandang (`MapActivity`)**
   - Peta OpenStreetMap (`osmdroid`) berpusat di Kampus ITS Surabaya lengkap dengan **Polygon Kerucut Arah Pandang (FOV Cone 40m, ±25°)**.
   - Bottom info card saat marker diklik (foto mini, status, azimuth, lux, dan jarak dari posisi pengguna) serta menu ganti tile layer peta dan fokus lokasi pengguna.
6. **Ekspor Dokumen (`ExportHelper`)**
   - Ekspor laporan tunggal ke **PDF** (beserta foto & kotak bukti sensor) dan seluruh laporan ke **CSV**, lalu bagikan melalui `Intent.ACTION_SEND`.

## Konfigurasi Gemini API Key

File `local.properties` diabaikan oleh Git agar API key tidak bocor. Setelah melakukan `git clone`, tambahkan baris berikut ke file `local.properties` di root proyek:

```properties
sdk.dir=PATH_ANDROID_SDK_ANDA
GEMINI_API_KEY=ISI_API_KEY_GEMINI_ANDA
```

> Jika `GEMINI_API_KEY` dibiarkan kosong, fitur analisis AI tetap berjalan menggunakan mode *fallback* lokal berbasis data sensor dan kecerahan foto.

## Tech Stack
- **Bahasa**: 100% Java (JDK 8 compatibility)
- **Min SDK / Target SDK**: API 26 (Android 8.0) – API 34 (Android 14)
- **UI**: AndroidX, Material Components, ConstraintLayout, Custom Vector Drawables (Light & Dark Mode)
- **Database & Storage**: SQLite (`SQLiteOpenHelper`), SharedPreferences, `FileProvider`, `PdfDocument`
- **Peta**: OSMDroid (`org.osmdroid:osmdroid-android:6.1.18`)
