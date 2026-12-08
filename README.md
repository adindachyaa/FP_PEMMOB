# LaporLens ITS

Aplikasi Android native berbasis **100% Java + XML (Material Components)** untuk pelaporan kerusakan fasilitas Kampus Institut Teknologi Sepuluh Nopember (ITS) dengan **bukti kontekstual otomatis 4 Sensor + Cuaca Real-Time + Watermark Forensik + Peta Rute OSRM + Gemini AI + Sinkronisasi Cloud Google Sheets**.

## Fitur Unggulan

1. **Desain Interaktif Warm Editorial Campus (Light & Dark Mode)**
   - Palet hangat *Alabaster* (`#F3F1EC`), gradasi *Deep Marine-Teal* (`#162B47` → `#2A6472`), aksen *Terracotta Coral* (`#C85A32`), *Botanical Sage* (`#2E6F5E`), dan *Golden Ochre* (`#C67F1E`).
   - Kartu statistik interaktif (ketuk untuk memfilter status), jarum kompas yang berputar *real-time*, meter visual kemiringan & Lux, serta **Auto Dark Mode berbasis Sensor Cahaya** dengan hysteresis (`< 10 Lux` → Night, `> 80 Lux` → Light).
2. **Autentikasi Role Mahasiswa & Admin (`LoginActivity`, `RegisterActivity`, `DbHelper` v6)**
   - Registrasi & login NRP unik dengan hash **SHA-256** di SQLite (`laporlens.db`), plus akun Admin bawaan (`NRP: 0000000001`, password `admin123`) untuk hak akses memperbarui status tindak lanjut dan mencatat `status_history`.
3. **Live 4-Sensor Dashboard + Cuaca Real-Time + Watermark Forensik (`CreateReportActivity`)**
   - **GPS Akurat**: Kombinasi `GPS_PROVIDER`, `NETWORK_PROVIDER`, `getLastKnownLocation()`, dan `getCurrentLocation()` (Android 11+) + deteksi Mock GPS & tombol refresh instan.
   - **Kompas Interaktif**: `TYPE_ROTATION_VECTOR` (fallback `ACCEL` + `MAG`) dengan jarum kompas berputar real-time.
   - **Accelerometer**: Kemiringan kamera (`Pitch`/`Roll`: Menunduk/Sejajar/Mendongak) + indikator kestabilan tangan (`Stabil` vs `Goyang!`).
   - **Light Sensor**: Pengukur intensitas cahaya (Lux) + peringatan `< 30 Lux`.
   - **Live Cuaca (Open-Meteo API)**: Otomatis mengambil suhu, kondisi cuaca, kelembapan, dan kecepatan angin di lokasi pengguna (gratis tanpa API key).
   - **Watermark Forensik Permanen**: Otomatis mencetak stempel tanggal, cuaca, GPS, kompas, Lux, dan sudut kamera ke bagian bawah file foto JPEG asli menggunakan Android `Canvas`.
4. **Kecerdasan Buatan Multimodal & Chatbot Suara (`AiReportAnalyzer`, `AiChatbotActivity`)**
   - **Analisis Foto + Sensor + Cuaca (Gemini 2.5 Flash)**: Otomatis mengisi kategori, urgensi, draf deskripsi formal, dan validasi konsistensi sensor (dengan *fallback* lokal cerdas bila offline).
   - **Ringkasan Eksekutif AI + Grafik Kategori**: Analisis multi-laporan untuk prioritas perbaikan tim Sarpras ITS.
   - **Chatbot Suara AI**: Tanya-jawab interaktif dengan mikrofon (*Speech-to-Text*) dan *Text-to-Speech* serta pembuatan draf laporan dari suara.
5. **Peta Interaktif OSMDroid + Kerucut Arah + Rute Jalan Kaki OSRM (`MapActivity`)**
   - Otomatis fokus ke **lokasi GPS asli pengguna** dengan penanda posisi user real-time.
   - Menampilkan marker setiap laporan, **Polygon Kerucut Arah Pandang (FOV Cone 40m, ±25°)**, dan **Rute Jalan Kaki real-time via OSRM Public API** lengkap dengan garis *Polyline* dan estimasi jarak/waktu tempuh.
6. **Ekspor PDF/CSV & Sinkronisasi Cloud Google Sheets (`ExportHelper`, `GoogleSheetsHelper`)**
   - Ekspor dokumen **PDF** (beserta foto ber-watermark & kotak bukti sensor+cuaca) dan **CSV** via `FileProvider`.
   - Sinkronisasi real-time ke **Google Sheets** via URL Web App Google Apps Script di menu Profil.

---

## Konfigurasi Gemini API Key

Tambahkan di file `local.properties` pada root proyek (tidak di-commit ke Git):

```properties
sdk.dir=PATH_ANDROID_SDK_ANDA
GEMINI_API_KEY=ISI_API_KEY_GEMINI_ANDA
```

---

## Cara Hubungkan Cloud Sync ke Google Sheets (Gratis, 2 Menit)

1. Buka [Google Sheets](https://sheets.google.com) dan buat spreadsheet baru.
2. Klik menu **Ekstensi (Extensions) → Apps Script**.
3. Hapus isi editor lalu tempel kode berikut:

```javascript
function doPost(e) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getActiveSheet();
  if (sheet.getLastRow() === 0) {
    sheet.appendRow([
      "ID", "Waktu", "Pelapor", "NRP", "Judul", "Kategori", "Urgensi",
      "Status", "Deskripsi", "Alamat", "Latitude", "Longitude", "Akurasi (m)",
      "Status GPS", "Kompas", "Kemiringan", "Cahaya", "Cuaca", "Catatan AI", "Tindak Lanjut"
    ]);
  }
  var d = JSON.parse(e.postData.contents);
  sheet.appendRow([
    d.id, d.created_at, d.reporter_name, d.reporter_nrp, d.title, d.category,
    d.urgency, d.status, d.description, d.address, d.latitude, d.longitude,
    d.gps_accuracy, d.is_mock_gps, d.azimuth, d.pitch, d.light_lux,
    d.weather, d.ai_note, d.follow_up_note
  ]);
  return ContentService.createTextOutput(JSON.stringify({ status: "ok" }))
    .setMimeType(ContentService.MimeType.JSON);
}
```

4. Klik **Terapkan (Deploy) → Deployment Baru → Aplikasi Web (Web App)**.
5. Atur *Yang memiliki akses* ke **Siapa saja (Anyone)** → klik **Terapkan** → salin URL Web App (`https://script.google.com/macros/s/.../exec`).
6. Buka aplikasi LaporLens → ketuk ikon **Profil** → tempel URL tersebut pada bagian **Sinkronisasi Cloud (Google Sheets)** → klik **Simpan URL**.
