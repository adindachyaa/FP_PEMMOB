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

## Cara Hubungkan Cloud Sync 2 Arah ke Google Sheets (POST + GET, URL Tetap Sama)

1. Buka [Google Sheets](https://sheets.google.com) yang sudah kamu buat (atau buat baru).
2. Klik menu **Ekstensi (Extensions) → Apps Script**.
3. Hapus isi editor lalu tempel kode **2 arah (`doPost` + `doGet`)** berikut:

```javascript
function doPost(e) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getActiveSheet();
  var headers = [
    "ID", "Waktu", "Pelapor", "NRP", "Judul", "Kategori", "Urgensi",
    "Status", "Deskripsi", "Alamat", "Latitude", "Longitude",
    "Akurasi (m)", "Status GPS", "Cahaya", "Cuaca", "Tindak Lanjut"
  ];
  if (sheet.getLastRow() === 0) {
    sheet.appendRow(headers);
  }

  var d = JSON.parse(e.postData.contents);
  var data = sheet.getDataRange().getValues();
  var headerRow = data[0];
  var idxWaktu = headerRow.indexOf("Waktu");
  var idxNrp = headerRow.indexOf("NRP");
  var idxJudul = headerRow.indexOf("Judul");
  var idxStatus = headerRow.indexOf("Status");
  var idxNote = headerRow.indexOf("Tindak Lanjut");

  // Cek apakah baris laporan sudah ada (untuk update status Admin / cegah duplikat)
  for (var i = 1; i < data.length; i++) {
    var sameWaktu = idxWaktu >= 0 && String(data[i][idxWaktu]) === String(d.created_at || "");
    var sameNrp = idxNrp >= 0 && String(data[i][idxNrp]) === String(d.reporter_nrp || "");
    var sameJudul = idxJudul >= 0 && String(data[i][idxJudul]) === String(d.title || "");
    if (sameWaktu && sameNrp && sameJudul) {
      if (idxStatus >= 0 && d.status) sheet.getRange(i + 1, idxStatus + 1).setValue(d.status);
      if (idxNote >= 0 && d.follow_up_note !== undefined) sheet.getRange(i + 1, idxNote + 1).setValue(d.follow_up_note);
      return ContentService.createTextOutput(JSON.stringify({ status: "updated" }))
        .setMimeType(ContentService.MimeType.JSON);
    }
  }

  // Jika belum ada, tambahkan baris baru sesuai urutan header yang ada
  var newRow = [];
  for (var c = 0; c < headerRow.length; c++) {
    var h = String(headerRow[c]);
    if (h === "ID") newRow.push(d.id || "");
    else if (h === "Waktu") newRow.push(d.created_at || "");
    else if (h === "Pelapor") newRow.push(d.reporter_name || "");
    else if (h === "NRP") newRow.push(d.reporter_nrp || "");
    else if (h === "Judul") newRow.push(d.title || "");
    else if (h === "Kategori") newRow.push(d.category || "");
    else if (h === "Urgensi") newRow.push(d.urgency || "");
    else if (h === "Status") newRow.push(d.status || "Menunggu");
    else if (h === "Deskripsi") newRow.push(d.description || "");
    else if (h === "Alamat") newRow.push(d.address || "");
    else if (h === "Latitude") newRow.push(d.latitude || 0);
    else if (h === "Longitude") newRow.push(d.longitude || 0);
    else if (h === "Akurasi (m)") newRow.push(d.gps_accuracy || 0);
    else if (h === "Status GPS") newRow.push(d.is_mock_gps || "Asli");
    else if (h === "Kompas") newRow.push(d.azimuth || "");
    else if (h === "Kemiringan") newRow.push(d.pitch || "");
    else if (h === "Cahaya") newRow.push(d.light_lux || "");
    else if (h === "Cuaca") newRow.push(d.weather || "");
    else if (h === "Catatan AI") newRow.push(d.ai_note || "");
    else if (h === "Tindak Lanjut") newRow.push(d.follow_up_note || "");
    else newRow.push("");
  }
  sheet.appendRow(newRow);

  return ContentService.createTextOutput(JSON.stringify({ status: "ok" }))
    .setMimeType(ContentService.MimeType.JSON);
}

function doGet(e) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getActiveSheet();
  var data = sheet.getDataRange().getValues();
  var reports = [];
  if (data.length > 1) {
    var header = data[0];
    for (var i = 1; i < data.length; i++) {
      var row = data[i];
      var obj = {};
      for (var c = 0; c < header.length; c++) {
        var h = String(header[c]);
        if (h === "Waktu") obj.created_at = String(row[c]);
        else if (h === "Pelapor") obj.reporter_name = String(row[c]);
        else if (h === "NRP") obj.reporter_nrp = String(row[c]);
        else if (h === "Judul") obj.title = String(row[c]);
        else if (h === "Kategori") obj.category = String(row[c]);
        else if (h === "Urgensi") obj.urgency = String(row[c]);
        else if (h === "Status") obj.status = String(row[c]);
        else if (h === "Deskripsi") obj.description = String(row[c]);
        else if (h === "Alamat") obj.address = String(row[c]);
        else if (h === "Latitude") obj.latitude = row[c];
        else if (h === "Longitude") obj.longitude = row[c];
        else if (h === "Akurasi (m)") obj.gps_accuracy = row[c];
        else if (h === "Status GPS") obj.is_mock_gps = String(row[c]);
        else if (h === "Cahaya") obj.light_lux = String(row[c]);
        else if (h === "Cuaca") obj.weather = String(row[c]);
        else if (h === "Catatan AI") obj.ai_note = String(row[c]);
        else if (h === "Tindak Lanjut") obj.follow_up_note = String(row[c]);
      }
      if (obj.title && obj.title.trim() !== "") reports.push(obj);
    }
  }
  return ContentService.createTextOutput(JSON.stringify({ status: "ok", reports: reports }))
    .setMimeType(ContentService.MimeType.JSON);
}
```

4. **Jika sudah punya link deployment lama (agar URL tetap sama):**
   Klik **Simpan (💾)** → **Terapkan (Deploy) → Kelola deployment (Manage deployments)** → klik ikon **Pensil (Edit)** → ubah Versi ke **Versi baru (New version)** → pastikan akses **Siapa saja (Anyone)** → klik **Terapkan (Deploy)**.
5. Tempel URL Web App (`/exec`) pada menu **Profil → Sinkronisasi Cloud (Google Sheets)** di HP Mahasiswa dan HP Admin → klik **Simpan URL**.

---

## Tech Stack
- **Bahasa:** 100% Java (JDK 8 compatibility)
- **Min SDK / Target SDK:** API 26 (Android 8.0) – API 34 (Android 14)
- **UI:** AndroidX, Material Components, ConstraintLayout, Light & Dark Mode (*Deep Teal*)
- **Database & Storage:** SQLite (`SQLiteOpenHelper` v6), `SharedPreferences`, `FileProvider`, `PdfDocument`
- **Peta & API:** OSMDroid (`6.1.18`), Open-Meteo API, OSRM Public API, Gemini 2.5 Flash API, Google Apps Script Web App
