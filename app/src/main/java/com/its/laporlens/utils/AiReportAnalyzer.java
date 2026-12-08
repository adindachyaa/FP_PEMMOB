package com.its.laporlens.utils;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.its.laporlens.BuildConfig;
import com.its.laporlens.sensors.SensorSnapshotHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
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

    /**
     * Menganalisis foto (dikompresi max 512px, JPEG 70) + metadata sensor di background thread.
     * Menggunakan Gemini 2.5 Flash API, dengan fallback lokal berbasis aturan & kecerahan piksel foto.
     */
    public static void analyzePhotoPath(
            String photoPath,
            double lux,
            double pitch,
            double azimuth,
            boolean isStable,
            boolean isMockGps,
            String address,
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
                    runLocalFallback(lux, pitch, azimuth, isStable, isMockGps, address, avgBrightness, callback);
                    return;
                }

                HttpURLConnection conn = null;
                try {
                    URL url = new URL(
                            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key="
                                    + apiKey.trim()
                    );
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(20000);
                    conn.setDoOutput(true);

                    String tiltLabel = SensorSnapshotHelper.classifyTilt(pitch);
                    String lightLabel = SensorSnapshotHelper.classifyLight(lux);
                    String compassDir = SensorSnapshotHelper.getCompassDirection(azimuth);
                    String safeAddr = (address != null && !address.trim().isEmpty()) ? address : "Area Kampus ITS Surabaya";

                    String prompt = String.format(Locale.US,
                            "Anda adalah asisten pelaporan fasilitas kampus LaporLens ITS. " +
                            "Analisis foto kerusakan/kondisi fasilitas ini bersama metadata sensor: " +
                            "Cahaya=%.1f Lux (%s), Kemiringan Pitch=%.1f° (%s), Arah Kompas=%.0f° (%s), " +
                            "Stabil=%s, MockGPS=%s, Lokasi=%s. " +
                            "Pilih suggested_category HANYA salah satu dari: " +
                            "\"Listrik & Lampu\", \"Jalan & Lantai\", \"Sanitasi\", \"Furnitur\", \"Lainnya\". " +
                            "Pilih urgency_level HANYA salah satu dari: \"Ringan\", \"Sedang\", \"Darurat\". " +
                            "Tulis draft_description singkat 2-3 kalimat bahasa Indonesia formal yang objektif. " +
                            "Tulis consistency_note 1-2 kalimat tentang kecocokan kondisi visual foto dengan data sensor (pencahayaan, sudut kamera, keaslian lokasi). " +
                            "Balas HANYA dengan JSON murni tanpa markdown: " +
                            "{\"suggested_category\":\"...\",\"urgency_level\":\"...\",\"draft_description\":\"...\",\"consistency_note\":\"...\"}",
                            lux, lightLabel, pitch, tiltLabel, azimuth, compassDir,
                            isStable ? "Ya" : "Tidak", isMockGps ? "Terdeteksi" : "Asli", safeAddr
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

                    JSONObject content = new JSONObject();
                    content.put("parts", parts);

                    JSONArray contents = new JSONArray();
                    contents.put(content);

                    JSONObject requestBody = new JSONObject();
                    requestBody.put("contents", contents);

                    try (OutputStream os = conn.getOutputStream()) {
                        byte[] input = requestBody.toString().getBytes(StandardCharsets.UTF_8);
                        os.write(input, 0, input.length);
                    }

                    int responseCode = conn.getResponseCode();
                    if (responseCode == 200) {
                        StringBuilder response = new StringBuilder();
                        try (BufferedReader br = new BufferedReader(
                                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                response.append(line.trim());
                            }
                        }

                        JSONObject jsonResponse = new JSONObject(response.toString());
                        String aiText = jsonResponse.getJSONArray("candidates")
                                .getJSONObject(0)
                                .getJSONObject("content")
                                .getJSONArray("parts")
                                .getJSONObject(0)
                                .getString("text");

                        String cleanedJson = extractJsonObject(aiText);
                        JSONObject result = new JSONObject(cleanedJson);

                        String category = normalizeCategory(result.optString("suggested_category", "Lainnya"));
                        String urgency = normalizeUrgency(result.optString("urgency_level", "Sedang"));
                        String description = result.optString("draft_description", "").trim();
                        String note = result.optString("consistency_note", "Terverifikasi oleh Gemini AI & data sensor.").trim();

                        mainHandler.post(() -> callback.onSuccess(category, urgency, description, note, true));
                    } else {
                        Log.w(TAG, "Gemini API HTTP " + responseCode + ", switching to local fallback.");
                        runLocalFallback(lux, pitch, azimuth, isStable, isMockGps, address, avgBrightness, callback);
                    }
                } finally {
                    if (conn != null) conn.disconnect();
                }
            } catch (Exception e) {
                Log.e(TAG, "Gemini request failed, switching to local fallback.", e);
                runLocalFallback(lux, pitch, azimuth, isStable, isMockGps, address, 120.0, callback);
            }
        });
    }

    private static void runLocalFallback(
            double lux,
            double pitch,
            double azimuth,
            boolean isStable,
            boolean isMockGps,
            String address,
            double avgBrightness,
            AiCallback callback
    ) {
        String tiltLabel = SensorSnapshotHelper.classifyTilt(pitch);
        String lightLabel = SensorSnapshotHelper.classifyLight(lux);
        String dirLabel = SensorSnapshotHelper.getCompassDirection(azimuth);
        String safeAddr = (address != null && !address.trim().isEmpty()) ? address : "area Kampus ITS Surabaya";

        String category;
        String urgency;
        String desc;

        if (lux < 30.0 || (pitch > 20.0 && avgBrightness < 95.0)) {
            category = "Listrik & Lampu";
            urgency = (lux < 10.0) ? "Darurat" : "Sedang";
            desc = String.format(Locale.US,
                    "Ditemukan kondisi pencahayaan kurang memadai (%.0f Lux / %s) pada fasilitas di %s. " +
                    "Pengambilan foto dilakukan menghadap arah %s dengan posisi kamera %s. " +
                    "Mohon pengecekan instalasi lampu atau kelistrikan oleh tim sarana ITS.",
                    lux, lightLabel, safeAddr, dirLabel, tiltLabel.toLowerCase(Locale.US));
        } else if (pitch < -20.0) {
            category = "Jalan & Lantai";
            urgency = "Sedang";
            desc = String.format(Locale.US,
                    "Dilaporkan indikasi kerusakan permukaan jalan, paving, atau lantai di sekitar %s. " +
                    "Foto diambil dari sudut menunduk (%.1f°) menghadap arah %s pada pencahayaan %s. " +
                    "Disarankan pemeriksaan dan perbaikan demi keselamatan civitas akademika.",
                    safeAddr, pitch, dirLabel, lightLabel.toLowerCase(Locale.US));
        } else if (pitch > 20.0) {
            category = "Listrik & Lampu";
            urgency = "Sedang";
            desc = String.format(Locale.US,
                    "Ditemukan kendala pada fasilitas bagian atas/plafon atau penerangan di %s. " +
                    "Kamera diarahkan mendongak (%.1f°) ke arah %s dengan intensitas cahaya %.0f Lux. " +
                    "Mohon tindak lanjut pemeliharaan oleh pengelola gedung.",
                    safeAddr, pitch, dirLabel, lux);
        } else {
            category = "Furnitur";
            urgency = "Ringan";
            desc = String.format(Locale.US,
                    "Dilaporkan kondisi fasilitas kampus yang memerlukan pemeliharaan di %s. " +
                    "Dokumentasi diambil sejajar (%.1f°) ke arah %s dalam kondisi pencahayaan %s (%.0f Lux).",
                    safeAddr, pitch, dirLabel, lightLabel.toLowerCase(Locale.US), lux);
        }

        // Validasi konsistensi antara cahaya sensor Lux dan kecerahan piksel foto
        StringBuilder consistency = new StringBuilder();
        consistency.append("Analisis Lokal: ");
        boolean sensorDark = lux < 30.0;
        boolean photoDark = avgBrightness < 85.0;
        boolean sensorBright = lux > 300.0;
        boolean photoBright = avgBrightness > 150.0;

        if ((sensorDark && photoBright) || (sensorBright && photoDark)) {
            consistency.append(String.format(Locale.US,
                    "Terdapat perbedaan antara sensor cahaya (%.0f Lux) dan kecerahan foto (%.0f/255), kemungkinan lampu flash aktif atau objek tertutup bayangan. ",
                    lux, avgBrightness));
        } else {
            consistency.append(String.format(Locale.US,
                    "Kecerahan foto (%.0f/255) konsisten dengan sensor cahaya (%.0f Lux - %s). ",
                    avgBrightness, lux, lightLabel));
        }

        consistency.append("Sudut kamera ").append(tiltLabel);
        consistency.append(isStable ? " (stabil)" : " (sedikit goyang)");
        if (isMockGps) {
            consistency.append(". PERINGATAN: Lokasi Mock GPS terdeteksi!");
        } else {
            consistency.append(", GPS terverifikasi asli.");
        }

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
