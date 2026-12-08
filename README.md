# LaporLens ITS

Aplikasi Android native berbasis **100% Java + XML (Material Components)** untuk pelaporan kerusakan fasilitas Kampus Institut Teknologi Sepuluh Nopember (ITS) dengan **bukti foto kamera langsung, sensor perangkat (GPS, Cahaya/Lux, Mikrofon), Cuaca Real-Time, Watermark Forensik, Peta Rute OSRM, Chatbot Gemini AI, dan Sinkronisasi Cloud Google Sheets**.

## Fitur Unggulan

1. **Desain Modern Deep Teal & Logo Baru (Light & Dark Mode)**
   - Palet modern *Deep Teal* (`#0B2B30` → `#115E66` → `#0C7A7F`) dengan latar bersih `#F7FCFC` (*Light Mode*) dan *Deep Ocean Teal* (`#07171A` / `#0E2428`) pada *Dark Mode*.
   - Animasi interaktif *hover/press* pada kartu dan tombol, kartu statistik yang bisa diketuk untuk memfilter status, serta **Auto Dark Mode berbasis Sensor Cahaya** dengan *hysteresis* (`< 10 Lux` → Dark, `> 80 Lux` → Light).
2. **Autentikasi & Hak Akses Role Mahasiswa vs Admin (`LoginActivity`, `RegisterActivity`, `DbHelper` v6)**
   - Registrasi & login NRP unik dengan enkripsi **SHA-256** di SQLite (`laporlens.db`) dan migrasi database bertahap tanpa menghapus data lama.
   - **Akun Admin bawaan:** NRP `0000000001`, password `admin123`.
   - **Hak akses khusus Admin:** mengubah status tindak lanjut (*Menunggu → Diproses → Selesai*) beserta timeline `status_history`, mengakses **Ringkasan Tren & Prioritas AI**, serta mengatur & menyinkronkan **Google Sheets**.
   - Penghapusan laporan (*long-click*) hanya diizinkan untuk pelapor pemilik laporan atau Admin.
3. **Pelaporan Kamera Internal + Sensor Real-Time + Cuaca & Watermark Forensik (`CreateReportActivity`, `CameraCaptureActivity`)**
   - **Kamera Internal dengan Tombol Kembali (`← Kembali`):** pengambilan foto bukti langsung dari kamera aplikasi (lengkap dengan tombol jepret & putar kamera depan/belakang) agar bukti selalu aktual.
   - **GPS Akurat (`GpsHelper`):** kombinasi `GPS_PROVIDER`, `NETWORK_PROVIDER`, `getLastKnownLocation()`, dan `getCurrentLocation()` (Android 11+) + deteksi *Mock GPS*, konversi alamat otomatis (*Geocoder*), dan tombol refresh GPS.
   - **Light Sensor (`TYPE_LIGHT`):** pengukur intensitas cahaya (Lux) real-time + peringatan `< 30 Lux`.
   - **Live Cuaca (Open-Meteo API):** otomatis mengambil suhu, kondisi cuaca, kelembapan, dan kecepatan angin di lokasi pengguna (gratis tanpa API key).
   - **Watermark Forensik Permanen:** otomatis mencetak stempel tanggal, cuaca, GPS (status asli/mock), dan Lux ke bagian bawah file foto JPEG menggunakan Android `Canvas`.
4. **Chatbot LaporLens AI + Sensor Mikrofon + Voice-to-Report (`AiChatbotActivity`, `AiVoiceAssistant`)**
   - **Tanya-Jawab Kontekstual (Gemini 2.5 Flash + Fallback Lokal):** memahami pertanyaan seperti *"Di sekitarku ada laporan apa?"* (radius 500 m), *"Berikan aku laporan hari ini"*, *"Laporan darurat"*, dan pencarian topik spesifik (*"Laporan mengenai AC rusak"* / *"kursi rusak"*).
   - **Sensor Mikrofon (*Speech-to-Text* `id-ID`) & *Text-to-Speech*:** teks ucapan tampil *real-time* saat bicara, dilengkapi tombol shortcut cepat serta toggle `Suara: ON/OFF`.
   - **Voice-to-Report:** ubah ucapan keluhan menjadi draf laporan terstruktur (Judul, Kategori, Urgensi, Deskripsi) lalu isi otomatis ke form Buat Laporan dalam satu ketukan.
   - **Ringkasan Tren & Prioritas AI (Khusus Admin):** grafik kategori & rekomendasi prioritas penanganan untuk Sarpras ITS.
5. **Peta Interaktif OSMDroid + Rute Jalan Kaki OSRM (`MapActivity`)**
   - Otomatis fokus ke **lokasi GPS pengguna** dengan penanda posisi real-time serta pilihan 3 layer peta.
   - Menampilkan marker seluruh laporan, kartu info (foto mini, status, cahaya, jarak), serta **Rute Jalan Kaki real-time via OSRM Public API** lengkap dengan garis *Polyline* dan estimasi jarak/waktu tempuh.
6. **Ekspor PDF Proporsional, CSV & Sinkronisasi Cloud Google Sheets (`ExportHelper`, `GoogleSheetsHelper`)**
   - **Ekspor PDF** laporan tunggal dengan foto proporsional (*fit-center*, tidak melar/ter-stretch), watermark forensik, dan kotak bukti sensor+cuaca, serta **Ekspor CSV** seluruh laporan via `FileProvider`.
   - **Sinkronisasi Cloud Google Sheets (Khusus Admin):** auto-sync otomatis saat laporan baru disimpan (jika URL sudah diatur) serta tombol sync manual dengan penanganan redirect `302` Apps Script dan validasi URL.

---

## Konfigurasi Gemini API Key

Tambahkan di file `local.properties` pada root proyek (di-ignore Git agar API key tidak bocor):

```properties
sdk.dir=PATH_ANDROID_SDK_ANDA
GEMINI_API_KEY=ISI_API_KEY_GEMINI_ANDA
```

> Jika `GEMINI_API_KEY` dibiarkan kosong, Chatbot AI dan Voice-to-Report tetap berjalan normal menggunakan mode *fallback* lokal.

---

## Cara Hubungkan Cloud Sync ke Google Sheets (Khusus Admin, Gratis)

1. Buka [Google Sheets](https://sheets.google.com) dan buat spreadsheet baru (judul bebas, misalnya `Data Laporan LaporLens ITS`).
2. Klik menu **Ekstensi (Extensions) → Apps Script**.
3. Hapus isi editor lalu tempel kode berikut:

```javascript
function doPost(e) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getActiveSheet();
  if (sheet.getLastRow() === 0) {
    sheet.appendRow([
      "ID", "Waktu", "Pelapor", "NRP", "Judul", "Kategori", "Urgensi",
      "Status", "Deskripsi", "Alamat", "Latitude", "Longitude",
      "Akurasi (m)", "Status GPS", "Cahaya", "Cuaca", "Tindak Lanjut"
    ]);
  }
  var d = JSON.parse(e.postData.contents);
  sheet.appendRow([
    d.id, d.created_at, d.reporter_name, d.reporter_nrp, d.title, d.category,
    d.urgency, d.status, d.description, d.address, d.latitude, d.longitude,
    d.gps_accuracy, d.is_mock_gps, d.light_lux, d.weather, d.follow_up_note
  ]);
  return ContentService.createTextOutput(JSON.stringify({ status: "ok" }))
    .setMimeType(ContentService.MimeType.JSON);
}
```

4. Klik **Simpan (💾)** → **Terapkan (Deploy) → Deployment Baru → Aplikasi Web (Web App)**.
5. Atur *Yang memiliki akses* ke **Siapa saja (Anyone)** → klik **Terapkan** → salin URL Web App (`https://script.google.com/macros/s/.../exec`).
6. Login sebagai **Admin** (`0000000001` / `admin123`) → ketuk ikon **Profil** → tempel URL `/exec` di bagian **Sinkronisasi Cloud (Google Sheets)** → klik **Simpan URL**.

---

## Tech Stack
- **Bahasa:** 100% Java (JDK 8 compatibility)
- **Min SDK / Target SDK:** API 26 (Android 8.0) – API 34 (Android 14)
- **UI:** AndroidX, Material Components, ConstraintLayout, Light & Dark Mode (*Deep Teal*)
- **Database & Storage:** SQLite (`SQLiteOpenHelper` v6), `SharedPreferences`, `FileProvider`, `PdfDocument`
- **Peta & API:** OSMDroid (`6.1.18`), Open-Meteo API, OSRM Public API, Gemini 2.5 Flash API, Google Apps Script Web App
