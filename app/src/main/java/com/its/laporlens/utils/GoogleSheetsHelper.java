package com.its.laporlens.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.SensorSnapshotHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sinkronisasi 2 Arah ke Google Sheets via Google Apps Script Web App URL:
 * - POST (upsert laporan baru beserta photo_base64, update status tindak lanjut Admin, & cloud delete)
 * - GET (tarik seluruh laporan + decode photo_base64 ke penyimpanan lokal)
 */
public class GoogleSheetsHelper {

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Pattern NUMBER_PATTERN = Pattern.compile("-?\\d+(?:\\.\\d+)?");

    public interface SyncCallback {
        void onSuccess(String message);
        void onError(String error);
    }

    public interface BatchSyncCallback {
        void onReportSynced(int reportId);
        void onComplete(int syncedCount, int failedCount);
    }

    public interface FetchCallback {
        void onFetched(List<Report> cloudReports);
        void onError(String error);
    }

    public static String validateWebhookUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "URL Google Apps Script belum diisi.";
        }
        String u = url.trim();
        if (!u.startsWith("https://")) {
            return "URL harus diawali https://";
        }
        if (u.contains("script.google.com") && !u.endsWith("/exec")) {
            return "URL Apps Script harus URL Web App yang berakhiran /exec (bukan /edit atau /dev).";
        }
        return null;
    }

    public static void syncSingleReport(String webhookUrl, Report report, SyncCallback callback) {
        if (webhookUrl == null || webhookUrl.trim().isEmpty()) {
            if (callback != null) mainHandler.post(() -> callback.onError("URL Google Apps Script belum diatur."));
            return;
        }
        executor.execute(() -> {
            boolean ok = postReportToWebhook(webhookUrl.trim(), report, "upsert", true);
            if (callback != null) {
                if (ok) {
                    mainHandler.post(() -> callback.onSuccess("Tersinkron ke Google Sheets"));
                } else {
                    mainHandler.post(() -> callback.onError("Gagal sinkronisasi ke Google Sheets. Periksa URL/internet."));
                }
            }
        });
    }

    public static void updateStatusInCloud(String webhookUrl, Report report, SyncCallback callback) {
        if (webhookUrl == null || webhookUrl.trim().isEmpty() || report == null) {
            if (callback != null) mainHandler.post(() -> callback.onError("URL Google Apps Script belum diatur."));
            return;
        }
        executor.execute(() -> {
            boolean ok = postReportToWebhook(webhookUrl.trim(), report, "update_status", false);
            if (callback != null) {
                if (ok) {
                    mainHandler.post(() -> callback.onSuccess("Status tersinkron ke Google Sheets"));
                } else {
                    mainHandler.post(() -> callback.onError("Gagal memperbarui status di Google Sheets."));
                }
            }
        });
    }

    public static void deleteReportFromSheets(String webhookUrl, Report report, SyncCallback callback) {
        String err = validateWebhookUrl(webhookUrl);
        if (err != null || report == null) {
            if (callback != null) mainHandler.post(() -> callback.onError(err != null ? err : "Laporan kosong"));
            return;
        }
        executor.execute(() -> {
            boolean ok = postDeleteToWebhook(webhookUrl.trim(), report);
            if (callback != null) {
                if (ok) {
                    mainHandler.post(() -> callback.onSuccess("Laporan dihapus dari Google Sheets ✓"));
                } else {
                    mainHandler.post(() -> callback.onError("Gagal menghapus di Google Sheets."));
                }
            }
        });
    }

    public static void syncBatchReports(String webhookUrl, List<Report> reports, BatchSyncCallback callback) {
        if (webhookUrl == null || webhookUrl.trim().isEmpty() || reports == null || reports.isEmpty()) {
            mainHandler.post(() -> callback.onComplete(0, 0));
            return;
        }
        executor.execute(() -> {
            int okCount = 0;
            int failCount = 0;
            for (Report r : reports) {
                if (r.isSynced()) continue;
                if (postReportToWebhook(webhookUrl.trim(), r, "upsert", true)) {
                    okCount++;
                    final int syncedId = r.getId();
                    mainHandler.post(() -> callback.onReportSynced(syncedId));
                } else {
                    failCount++;
                }
            }
            final int finalOk = okCount;
            final int finalFail = failCount;
            mainHandler.post(() -> callback.onComplete(finalOk, finalFail));
        });
    }

    public static void fetchReportsFromCloud(Context context, String webhookUrl, FetchCallback callback) {
        if (webhookUrl == null || webhookUrl.trim().isEmpty()) {
            mainHandler.post(() -> callback.onError("URL Google Apps Script belum diatur."));
            return;
        }
        Context appCtx = context != null ? context.getApplicationContext() : null;
        executor.execute(() -> {
            try {
                String body = executeGetFollowingRedirects(webhookUrl.trim());
                if (body == null || body.trim().isEmpty()) {
                    mainHandler.post(() -> callback.onError("Respons kosong dari Google Sheets."));
                    return;
                }

                String trimmed = body.trim();
                if (trimmed.startsWith("<")) {
                    mainHandler.post(() -> callback.onError(
                            "Apps Script belum mendukung doGet() atau akses belum 'Siapa saja'."));
                    return;
                }

                JSONArray arr;
                if (trimmed.startsWith("[")) {
                    arr = new JSONArray(trimmed);
                } else {
                    JSONObject obj = new JSONObject(trimmed);
                    arr = obj.optJSONArray("reports");
                    if (arr == null) arr = obj.optJSONArray("data");
                }

                List<Report> list = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        Report r = jsonToReport(appCtx, item);
                        if (r != null) list.add(r);
                    }
                }
                mainHandler.post(() -> callback.onFetched(list));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError("Gagal menarik data Cloud: " + e.getMessage()));
            }
        });
    }

    private static String executeGetFollowingRedirects(String initialUrl) throws Exception {
        String currentUrl = initialUrl;
        for (int redirect = 0; redirect < 6; redirect++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Accept", "application/json");
                conn.setConnectTimeout(18000);
                conn.setReadTimeout(20000);

                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    if (location == null || location.isEmpty()) break;
                    currentUrl = location;
                    continue;
                }

                if (code == HttpURLConnection.HTTP_OK) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    return sb.toString();
                } else {
                    throw new Exception("HTTP " + code);
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static boolean postDeleteToWebhook(String webhookUrl, Report r) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("action", "delete");
            payload.put("created_at", r.getCreatedAt() != null ? r.getCreatedAt() : "");
            payload.put("reporter_nrp", r.getReporterNrp() != null ? r.getReporterNrp() : "");
            payload.put("title", r.getTitle() != null ? r.getTitle() : "");
            return sendJsonPost(webhookUrl, payload.toString());
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean postReportToWebhook(String webhookUrl, Report r, String action, boolean includePhoto) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("action", action);
            payload.put("id", r.getId());
            payload.put("created_at", r.getCreatedAt());
            payload.put("reporter_name", r.getReporterName());
            payload.put("reporter_nrp", r.getReporterNrp());
            payload.put("title", r.getTitle());
            payload.put("category", r.getCategory());
            payload.put("urgency", r.getUrgency());
            payload.put("status", r.getStatus());
            payload.put("description", r.getDescription());
            payload.put("address", r.getAddress());
            payload.put("latitude", r.getLatitude());
            payload.put("longitude", r.getLongitude());
            payload.put("gps_accuracy", r.getGpsAccuracy());
            payload.put("is_mock_gps", r.isMockLocation() ? "MOCK" : "Asli");
            payload.put("azimuth", String.format(Locale.US, "%.1f°", r.getAzimuth()));
            payload.put("pitch", String.format(Locale.US, "%.1f°", r.getPitch()));
            payload.put("light_lux", String.format(Locale.US, "%.1f Lux (%s)",
                    r.getLightLux(), r.getLightCondition()));
            payload.put("weather", r.getWeatherInfo() != null ? r.getWeatherInfo() : "-");
            payload.put("ai_note", r.getAiConsistencyNote() != null ? r.getAiConsistencyNote() : "-");
            payload.put("follow_up_note", r.getFollowUpNote() != null ? r.getFollowUpNote() : "-");

            if (includePhoto && r.getPhotoPath() != null && !r.getPhotoPath().isEmpty()) {
                payload.put("photo_base64", encodePhotoThumbnail(r.getPhotoPath()));
            } else {
                payload.put("photo_base64", "");
            }

            return sendJsonPost(webhookUrl, payload.toString());
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean sendJsonPost(String webhookUrl, String jsonBody) {
        HttpURLConnection conn = null;
        HttpURLConnection redirectConn = null;
        try {
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);

            URL url = new URL(webhookUrl);
            conn = (HttpURLConnection) url.openConnection();
            // WAJIB false: Google Apps Script mengembalikan 302 setelah doPost selesai.
            // Jika true, HttpURLConnection Android mengirim ulang POST ke URL redirect -> HTTP 405.
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("User-Agent", "LaporLens-ITS/1.0");
            conn.setFixedLengthStreamingMode(bytes.length);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes, 0, bytes.length);
                os.flush();
            }

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                if (location == null || location.trim().isEmpty()) return false;
                if (location.contains("accounts.google.com") || location.contains("ServiceLogin")) return false;
                redirectConn = (HttpURLConnection) new URL(location).openConnection();
                redirectConn.setInstanceFollowRedirects(true);
                redirectConn.setRequestMethod("GET");
                redirectConn.setConnectTimeout(15000);
                redirectConn.setReadTimeout(15000);
                int rCode = redirectConn.getResponseCode();
                return rCode == 200 || rCode == 201;
            }
            return code == 200 || code == 201;
        } catch (Exception e) {
            return false;
        } finally {
            if (redirectConn != null) redirectConn.disconnect();
            if (conn != null) conn.disconnect();
        }
    }

    private static String encodePhotoThumbnail(String photoPath) {
        try {
            Bitmap bmp = ImageUtils.decodeSampledBitmap(photoPath, 360, 360);
            if (bmp == null) return "";
            Bitmap scaled = ImageUtils.scaleToMaxDimension(bmp, 360);
            String b64 = ImageUtils.encodeBitmapToBase64Jpeg(scaled, 62);
            if (scaled != bmp) scaled.recycle();
            bmp.recycle();
            if (b64.length() > 45000) {
                Bitmap small = ImageUtils.decodeSampledBitmap(photoPath, 240, 240);
                if (small != null) {
                    b64 = ImageUtils.encodeBitmapToBase64Jpeg(small, 50);
                    small.recycle();
                }
            }
            return b64.length() <= 48000 ? b64 : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static Report jsonToReport(Context appCtx, JSONObject o) {
        String title = o.optString("title", "").trim();
        if (title.isEmpty()) return null;

        Report r = new Report();
        String rawTime = o.optString("created_at", "").trim();
        r.setCreatedAt(normalizeTimestamp(rawTime));
        r.setReporterName(o.optString("reporter_name", "Mahasiswa ITS"));
        r.setReporterNrp(normalizeNrp(o.optString("reporter_nrp", "-")));
        r.setTitle(title);
        r.setCategory(o.optString("category", "Lainnya"));
        r.setUrgency(o.optString("urgency", "Sedang"));
        r.setStatus(o.optString("status", "Menunggu"));
        r.setDescription(o.optString("description", "-"));
        r.setAddress(o.optString("address", "Area Kampus ITS"));
        r.setLatitude(parseDoubleFlexible(o.opt("latitude"), 0.0));
        r.setLongitude(parseDoubleFlexible(o.opt("longitude"), 0.0));
        r.setGpsAccuracy(parseDoubleFlexible(o.opt("gps_accuracy"), 15.0));

        String mockStr = o.optString("is_mock_gps", "Asli");
        r.setMockLocation(mockStr.toLowerCase(Locale.US).contains("mock") || "ya".equalsIgnoreCase(mockStr));

        r.setAzimuth(parseDoubleFlexible(o.opt("azimuth"), 0.0));
        r.setPitch(parseDoubleFlexible(o.opt("pitch"), 0.0));
        r.setRoll(0.0);

        double lux = parseDoubleFlexible(o.opt("light_lux"), 150.0);
        r.setLightLux(lux);
        r.setLightCondition(SensorSnapshotHelper.classifyLight(lux));
        r.setStable(true);

        String weather = o.optString("weather", "");
        r.setWeatherInfo("-".equals(weather) ? "" : weather);

        String aiNote = o.optString("ai_note", "");
        r.setAiConsistencyNote("-".equals(aiNote) ? "" : aiNote);

        String followUp = o.optString("follow_up_note", "");
        r.setFollowUpNote("-".equals(followUp) ? "" : followUp);

        String photoBase64 = o.optString("photo_base64", "").trim();
        if (appCtx != null && !photoBase64.isEmpty()) {
            r.setPhotoPath(saveBase64PhotoToLocal(appCtx, photoBase64, r.getTitle(), r.getCreatedAt()));
        } else {
            r.setPhotoPath("");
        }

        r.setSynced(true);
        return r;
    }

    private static String saveBase64PhotoToLocal(Context ctx, String base64, String title, String createdAt) {
        try {
            String cleaned = base64;
            int commaIdx = cleaned.indexOf(',');
            if (commaIdx >= 0) cleaned = cleaned.substring(commaIdx + 1);
            byte[] decodedBytes = Base64.decode(cleaned, Base64.DEFAULT);
            if (decodedBytes == null || decodedBytes.length < 100) return "";

            File dir = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (dir == null) return "";
            if (!dir.exists()) dir.mkdirs();

            String key = (title + "_" + createdAt).replaceAll("[^a-zA-Z0-9]", "_");
            if (key.length() > 40) key = key.substring(0, 40);
            File file = new File(dir, "CLOUD_" + key + ".jpg");
            if (!file.exists() || file.length() == 0) {
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(decodedBytes);
                    fos.flush();
                }
            }
            return file.getAbsolutePath();
        } catch (Exception e) {
            return "";
        }
    }

    private static String normalizeTimestamp(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        }
        String s = raw.trim();
        if (s.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) {
            return s;
        }
        int paren = s.indexOf('(');
        String cleaned = paren > 0 ? s.substring(0, paren).trim() : s;
        String[] patterns = {
                "EEE MMM dd yyyy HH:mm:ss 'GMT'Z",
                "EEE MMM dd yyyy HH:mm:ss",
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss"
        };
        for (String p : patterns) {
            try {
                Date parsed = new SimpleDateFormat(p, Locale.US).parse(cleaned);
                if (parsed != null) {
                    return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(parsed);
                }
            } catch (Exception ignored) {}
        }
        return s;
    }

    private static String normalizeNrp(String rawNrp) {
        if (rawNrp == null) return "-";
        String s = rawNrp.trim();
        if ("1".equals(s)) return "0000000001";
        return s.isEmpty() ? "-" : s;
    }

    private static double parseDoubleFlexible(Object raw, double fallback) {
        if (raw == null) return fallback;
        if (raw instanceof Number) return ((Number) raw).doubleValue();
        String s = String.valueOf(raw).replace(",", ".");
        Matcher m = NUMBER_PATTERN.matcher(s);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group());
            } catch (Exception ignored) {}
        }
        return fallback;
    }
}
