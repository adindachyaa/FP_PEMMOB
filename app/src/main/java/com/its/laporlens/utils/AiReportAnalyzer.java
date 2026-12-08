package com.its.laporlens.utils;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.its.laporlens.BuildConfig;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.SensorSnapshotHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AiReportAnalyzer {

    private static final String TAG = "AiReportAnalyzer";
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface AiCallback {
        void onSuccess(String category, String urgency, String description, String consistencyNote, boolean fromGemini);
        void onError(String errorMsg);
    }

    public interface SummaryCallback {
        void onSummaryReady(String headline, String priorityAction, String riskInsight, boolean fromGemini);
    }

    public static void analyzePhotoPath(
            String photoPath,
            double lux,
            double pitch,
            double azimuth,
            boolean isStable,
            boolean isMockGps,
            String address,
            String weatherInfo,
            AiCallback callback
    ) {
        executor.execute(() -> {
            try {
                Bitmap decoded = ImageUtils.decodeSampledBitmap(photoPath, 512, 512);
                if (decoded == null) {
                    mainHandler.post(() -> callback.onError("Gagal membaca file foto untuk dianalisis."));
                    return;
                }

                Bitmap scaled = ImageUtils.scaleToMaxDimension(decoded, 512);
                double avgBrightness = ImageUtils.computeAverageBrightness(scaled);
                String base64Image = ImageUtils.encodeBitmapToBase64Jpeg(scaled, 70);

                if (scaled != decoded) scaled.recycle();
                decoded.recycle();

                String apiKey = BuildConfig.GEMINI_API_KEY;
                if (apiKey == null || apiKey.trim().isEmpty()) {
                    runLocalFallback(lux, pitch, azimuth, isStable, isMockGps, address, weatherInfo, avgBrightness, callback);
                    return;
                }

                String tiltLabel = SensorSnapshotHelper.classifyTilt(pitch);
                String lightLabel = SensorSnapshotHelper.classifyLight(lux);
                String compassDir = SensorSnapshotHelper.getCompassDirection(azimuth);
                String safeAddr = (address != null && !address.trim().isEmpty()) ? address : "Area Kampus ITS Surabaya";
                String safeWeather = (weatherInfo != null && !weatherInfo.trim().isEmpty()) ? weatherInfo : "Tidak tersedia";

                String prompt = String.format(Locale.US,
                        "Anda adalah asisten pelaporan fasilitas kampus LaporLens ITS. " +
                        "Analisis foto kerusakan/kondisi fasilitas ini bersama metadata sensor & cuaca: " +
                        "Cahaya=%.1f Lux (%s), Kemiringan Pitch=%.1f° (%s), Arah Kompas=%.0f° (%s), " +
                        "Stabil=%s, MockGPS=%s, Cuaca=%s, Lokasi=%s. " +
                        "Pilih suggested_category HANYA salah satu dari: " +
                        "\"Listrik & Lampu\", \"Jalan & Lantai\", \"Sanitasi\", \"Furnitur\", \"Lainnya\". " +
                        "Pilih urgency_level HANYA salah satu dari: \"Ringan\", \"Sedang\", \"Darurat\". " +
                        "Tulis draft_description singkat 2-3 kalimat bahasa Indonesia formal yang objektif. " +
                        "Tulis consistency_note 1-2 kalimat tentang kecocokan kondisi visual foto dengan data sensor & cuaca. " +
                        "Balas HANYA dengan JSON murni tanpa markdown: " +
                        "{\"suggested_category\":\"...\",\"urgency_level\":\"...\",\"draft_description\":\"...\",\"consistency_note\":\"...\"}",
                        lux, lightLabel, pitch, tiltLabel, azimuth, compassDir,
                        isStable ? "Ya" : "Tidak", isMockGps ? "Terdeteksi" : "Asli", safeWeather, safeAddr
                );

                JSONObject textPart = new JSONObject();
                textPart.put("text", prompt);

                JSONObject inlineData = new JSONObject();
                inlineData.put("mimeType", "image/jpeg");
                inlineData.put("data", base64Image);

                JSONObject imagePart = new JSONObject();
                imagePart.put("inlineData", inlineData);

                JSONArray parts = new JSONArray();
                parts.put(textPart);
                parts.put(imagePart);

                String aiText = callGeminiApi(apiKey.trim(), parts);
                if (aiText != null) {
                    JSONObject result = new JSONObject(extractJsonObject(aiText));
                    String category = normalizeCategory(result.optString("suggested_category", "Lainnya"));
                    String urgency = normalizeUrgency(result.optString("urgency_level", "Sedang"));
                    String description = result.optString("draft_description", "").trim();
                    String note = result.optString("consistency_note", "Terverifikasi oleh Gemini AI & data sensor.").trim();

                    mainHandler.post(() -> callback.onSuccess(category, urgency, description, note, true));
                } else {
                    runLocalFallback(lux, pitch, azimuth, isStable, isMockGps, address, weatherInfo, avgBrightness, callback);
                }
            } catch (Exception e) {
                Log.e(TAG, "Gemini photo analysis error", e);
                runLocalFallback(lux, pitch, azimuth, isStable, isMockGps, address, weatherInfo, 120.0, callback);
            }
        });
    }

    /**
     * Ringkasan Eksekutif AI Multi-Laporan untuk Dashboard Sarpras ITS.
     */
    public static void analyzeCampusSummary(List<Report> reports, SummaryCallback callback) {
        executor.execute(() -> {
            if (reports == null || reports.isEmpty()) {
                mainHandler.post(() -> callback.onSummaryReady(
                        "Belum ada laporan fasilitas masuk.",
                        "Ambil laporan pertama dengan 4 sensor untuk mulai memantau kondisi kampus ITS.",
                        "Analisis tren otomatis akan aktif begitu minimal 1 laporan tersimpan.",
                        false
                ));
                return;
            }

            String apiKey = BuildConfig.GEMINI_API_KEY;
            if (apiKey != null && !apiKey.trim().isEmpty()) {
                try {
                    StringBuilder summaryInput = new StringBuilder();
                    int limit = Math.min(reports.size(), 25);
                    for (int i = 0; i < limit; i++) {
                        Report r = reports.get(i);
                        summaryInput.append(String.format(Locale.US,
                                "- [%s | %s | %s] %s | Lux: %.0f | Cuaca: %s | Alamat: %s\n",
                                r.getCategory(), r.getUrgency(), r.getStatus(),
                                r.getTitle(), r.getLightLux(),
                                r.getWeatherInfo() != null ? r.getWeatherInfo() : "-",
                                r.getAddress() != null ? r.getAddress() : "-"));
                    }

                    String prompt = "Anda adalah konsultan manajemen fasilitas kampus ITS (LaporLens). " +
                            "Berikut daftar " + reports.size() + " laporan fasilitas terbaru:\n" + summaryInput +
                            "\nBerikan ringkasan eksekutif berbahasa Indonesia profesional. " +
                            "Balas HANYA JSON murni tanpa markdown: " +
                            "{\"headline\":\"1 kalimat status umum kampus\"," +
                            "\"priority_action\":\"2 kalimat rekomendasi tindakan prioritas untuk tim Sarpras ITS\"," +
                            "\"risk_insight\":\"1-2 kalimat pola risiko berdasarkan kategori, urgensi, cahaya, atau cuaca\"}";

                    JSONObject textPart = new JSONObject();
                    textPart.put("text", prompt);
                    JSONArray parts = new JSONArray();
                    parts.put(textPart);

                    String aiText = callGeminiApi(apiKey.trim(), parts);
                    if (aiText != null) {
                        JSONObject res = new JSONObject(extractJsonObject(aiText));
                        String headline = res.optString("headline", "Ringkasan kondisi fasilitas ITS tersedia.");
                        String priority = res.optString("priority_action", "Prioritaskan laporan berstatus Menunggu dengan urgensi Darurat.");
                        String risk = res.optString("risk_insight", "Pantau area dengan intensitas cahaya rendah dan laporan berulang.");
                        mainHandler.post(() -> callback.onSummaryReady(headline, priority, risk, true));
                        return;
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Gemini summary failed, falling back locally", e);
                }
            }

            runLocalSummaryFallback(reports, callback);
        });
    }

    private static String callGeminiApi(String apiKey, JSONArray parts) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);

            JSONObject content = new JSONObject();
            content.put("parts", parts);
            JSONArray contents = new JSONArray();
            contents.put(content);
            JSONObject body = new JSONObject();
            body.put("contents", contents);

            try (OutputStream os = conn.getOutputStream()) {
                byte[] input = body.toString().getBytes(StandardCharsets.UTF_8);
                os.write(input, 0, input.length);
            }

            if (conn.getResponseCode() == 200) {
                StringBuilder response = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) response.append(line.trim());
                }
                JSONObject json = new JSONObject(response.toString());
                return json.getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text");
            }
        } catch (Exception e) {
            Log.e(TAG, "HTTP Gemini call error", e);
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static void runLocalSummaryFallback(List<Report> reports, SummaryCallback callback) {
        int total = reports.size();
        int emergencyOpen = 0;
        int waiting = 0;
        int lowLightCount = 0;
        Map<String, Integer> catCounts = new HashMap<>();

        for (Report r : reports) {
            String cat = r.getCategory() != null ? r.getCategory() : "Lainnya";
            catCounts.put(cat, catCounts.getOrDefault(cat, 0) + 1);
            boolean isDone = "Selesai".equalsIgnoreCase(r.getStatus());
            if ("Menunggu".equalsIgnoreCase(r.getStatus())) waiting++;
            if ("Darurat".equalsIgnoreCase(r.getUrgency()) && !isDone) emergencyOpen++;
            if (r.getLightLux() < 30.0) lowLightCount++;
        }

        String topCat = "Lainnya";
        int topCount = 0;
        for (Map.Entry<String, Integer> entry : catCounts.entrySet()) {
            if (entry.getValue() > topCount) {
                topCount = entry.getValue();
                topCat = entry.getKey();
            }
        }

        String headline = String.format(Locale.US,
                "Tercatat %d laporan fasilitas (%d masih menunggu), dominan pada kategori %s (%d laporan).",
                total, waiting, topCat, topCount);

        String priority;
        if (emergencyOpen > 0) {
            priority = String.format(Locale.US,
                    "SEGERA tangani %d laporan berstatus DARURAT yang belum selesai, lalu jadwalkan tim Sarpras ITS untuk inspeksi kategori %s.",
                    emergencyOpen, topCat);
        } else {
            priority = String.format(Locale.US,
                    "Tidak ada laporan darurat tertunda. Fokuskan pemeliharaan rutin pada kategori %s yang memiliki volume laporan tertinggi.",
                    topCat);
        }

        String risk = lowLightCount > 0
                ? String.format(Locale.US, "Terdeteksi %d laporan dengan pencahayaan rendah (<30 Lux) yang berisiko mengurangi keamanan area kampus di malam hari.", lowLightCount)
                : "Sebagian besar laporan diambil pada pencahayaan memadai; verifikasi kerucut arah di peta untuk memetakan klaster kerusakan.";

        mainHandler.post(() -> callback.onSummaryReady(headline, priority, risk, false));
    }

    private static void runLocalFallback(
            double lux, double pitch, double azimuth,
            boolean isStable, boolean isMockGps,
            String address, String weatherInfo, double avgBrightness,
            AiCallback callback
    ) {
        String tiltLabel = SensorSnapshotHelper.classifyTilt(pitch);
        String lightLabel = SensorSnapshotHelper.classifyLight(lux);
        String dirLabel = SensorSnapshotHelper.getCompassDirection(azimuth);
        String safeAddr = (address != null && !address.trim().isEmpty()) ? address : "area Kampus ITS Surabaya";
        String weatherClause = (weatherInfo != null && !weatherInfo.trim().isEmpty())
                ? " Kondisi cuaca tercatat " + weatherInfo + "." : "";

        String category;
        String urgency;
        String desc;

        if (lux < 30.0 || (pitch > 20.0 && avgBrightness < 95.0)) {
            category = "Listrik & Lampu";
            urgency = (lux < 10.0) ? "Darurat" : "Sedang";
            desc = String.format(Locale.US,
                    "Ditemukan kondisi pencahayaan kurang memadai (%.0f Lux / %s) pada fasilitas di %s. " +
                    "Pengambilan foto dilakukan menghadap arah %s dengan sudut %s.%s " +
                    "Mohon pengecekan instalasi lampu atau kelistrikan oleh tim sarana ITS.",
                    lux, lightLabel, safeAddr, dirLabel, tiltLabel.toLowerCase(Locale.US), weatherClause);
        } else if (pitch < -20.0) {
            category = "Jalan & Lantai";
            urgency = "Sedang";
            desc = String.format(Locale.US,
                    "Dilaporkan indikasi kerusakan permukaan jalan, paving, atau lantai di sekitar %s. " +
                    "Foto diambil dari sudut menunduk (%.1f°) menghadap arah %s pada pencahayaan %s.%s " +
                    "Disarankan pemeriksaan dan perbaikan demi keselamatan civitas akademika.",
                    safeAddr, pitch, dirLabel, lightLabel.toLowerCase(Locale.US), weatherClause);
        } else if (pitch > 20.0) {
            category = "Listrik & Lampu";
            urgency = "Sedang";
            desc = String.format(Locale.US,
                    "Ditemukan kendala pada fasilitas bagian atas/plafon atau penerangan di %s. " +
                    "Kamera diarahkan mendongak (%.1f°) ke arah %s dengan intensitas cahaya %.0f Lux.%s",
                    safeAddr, pitch, dirLabel, lux, weatherClause);
        } else {
            category = "Furnitur";
            urgency = "Ringan";
            desc = String.format(Locale.US,
                    "Dilaporkan kondisi fasilitas kampus yang memerlukan pemeliharaan di %s. " +
                    "Dokumentasi diambil sejajar (%.1f°) ke arah %s dalam pencahayaan %s (%.0f Lux).%s",
                    safeAddr, pitch, dirLabel, lightLabel.toLowerCase(Locale.US), lux, weatherClause);
        }

        StringBuilder consistency = new StringBuilder("Analisis Lokal: ");
        boolean sensorDark = lux < 30.0;
        boolean photoDark = avgBrightness < 85.0;
        boolean sensorBright = lux > 300.0;
        boolean photoBright = avgBrightness > 150.0;

        if ((sensorDark && photoBright) || (sensorBright && photoDark)) {
            consistency.append(String.format(Locale.US,
                    "Terdapat selisih antara sensor cahaya (%.0f Lux) dan kecerahan foto (%.0f/255), kemungkinan flash aktif atau bayangan. ",
                    lux, avgBrightness));
        } else {
            consistency.append(String.format(Locale.US,
                    "Kecerahan foto (%.0f/255) konsisten dengan sensor cahaya (%.0f Lux - %s). ",
                    avgBrightness, lux, lightLabel));
        }
        consistency.append("Kamera ").append(tiltLabel).append(isStable ? " (stabil)" : " (goyang)");
        consistency.append(isMockGps ? ". PERINGATAN: Mock GPS terdeteksi!" : ", GPS asli terverifikasi.");

        final String finalNote = consistency.toString();
        mainHandler.post(() -> callback.onSuccess(category, urgency, desc, finalNote, false));
    }

    private static String extractJsonObject(String raw) {
        if (raw == null) return "{}";
        String cleaned = raw.replace("```json", "").replace("```", "").trim();
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return cleaned.substring(start, end + 1);
        }
        return cleaned;
    }

    private static String normalizeCategory(String raw) {
        if (raw == null) return "Lainnya";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.contains("listrik") || s.contains("lampu")) return "Listrik & Lampu";
        if (s.contains("jalan") || s.contains("lantai") || s.contains("parkir")) return "Jalan & Lantai";
        if (s.contains("sanitasi") || s.contains("air") || s.contains("toilet") || s.contains("kebersihan")) return "Sanitasi";
        if (s.contains("furnitur") || s.contains("kursi") || s.contains("meja") || s.contains("ruang")) return "Furnitur";
        return "Lainnya";
    }

    private static String normalizeUrgency(String raw) {
        if (raw == null) return "Sedang";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.contains("darurat") || s.contains("tinggi") || s.contains("high")) return "Darurat";
        if (s.contains("ringan") || s.contains("rendah") || s.contains("low")) return "Ringan";
        return "Sedang";
    }
}
