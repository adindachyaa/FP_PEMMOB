package com.its.laporlens.utils;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.its.laporlens.models.Report;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sinkronisasi laporan ke Google Sheets secara real-time via Google Apps Script Web App URL (Gratis).
 * Menangani redirect 302 Google Apps Script (POST -> GET script.googleusercontent.com) secara manual
 * agar tidak gagal HTTP 405 atau tertukar halaman login Google.
 */
public class GoogleSheetsHelper {

    private static final String TAG = "GoogleSheetsHelper";
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface SyncCallback {
        void onSuccess(String message);
        void onError(String error);
    }

    public interface BatchSyncCallback {
        void onReportSynced(int reportId);
        void onComplete(int syncedCount, int failedCount);
    }

    private static class PostResult {
        final boolean ok;
        final String message;

        PostResult(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    public static void syncSingleReport(String webhookUrl, Report report, SyncCallback callback) {
        String validationErr = validateWebhookUrl(webhookUrl);
        if (validationErr != null) {
            mainHandler.post(() -> callback.onError(validationErr));
            return;
        }
        executor.execute(() -> {
            PostResult res = postReportToWebhook(webhookUrl.trim(), report);
            if (res.ok) {
                mainHandler.post(() -> callback.onSuccess(res.message));
            } else {
                mainHandler.post(() -> callback.onError(res.message));
            }
        });
    }

    public static void syncBatchReports(String webhookUrl, List<Report> reports, BatchSyncCallback callback) {
        if (validateWebhookUrl(webhookUrl) != null || reports == null || reports.isEmpty()) {
            mainHandler.post(() -> callback.onComplete(0, 0));
            return;
        }
        executor.execute(() -> {
            int okCount = 0;
            int failCount = 0;
            for (Report r : reports) {
                if (r.isSynced()) continue;
                PostResult res = postReportToWebhook(webhookUrl.trim(), r);
                if (res.ok) {
                    okCount++;
                    final int syncedId = r.getId();
                    mainHandler.post(() -> callback.onReportSynced(syncedId));
                } else {
                    Log.w(TAG, "Batch sync failed for report #" + r.getId() + ": " + res.message);
                    failCount++;
                }
            }
            final int finalOk = okCount;
            final int finalFail = failCount;
            mainHandler.post(() -> callback.onComplete(finalOk, finalFail));
        });
    }

    public static String validateWebhookUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return "URL Google Apps Script belum diatur di menu Profil.";
        }
        String u = url.trim();
        if (u.contains("docs.google.com/spreadsheets")) {
            return "URL salah! Gunakan URL Web App Apps Script (https://script.google.com/macros/s/.../exec), bukan link Spreadsheet.";
        }
        if (!u.startsWith("https://")) {
            return "URL harus diawali https:// (contoh: https://script.google.com/macros/s/.../exec).";
        }
        if (u.contains("script.google.com") && u.endsWith("/dev")) {
            return "URL berakhiran /dev tidak bisa diakses dari HP. Deploy sebagai Web App lalu salin URL yang berakhiran /exec.";
        }
        return null;
    }

    private static PostResult postReportToWebhook(String webhookUrl, Report r) {
        HttpURLConnection conn = null;
        HttpURLConnection redirectConn = null;
        try {
            JSONObject payload = new JSONObject();
            payload.put("id", r.getId());
            payload.put("created_at", safe(r.getCreatedAt()));
            payload.put("reporter_name", safe(r.getReporterName()));
            payload.put("reporter_nrp", safe(r.getReporterNrp()));
            payload.put("title", safe(r.getTitle()));
            payload.put("category", safe(r.getCategory()));
            payload.put("urgency", safe(r.getUrgency()));
            payload.put("status", safe(r.getStatus()));
            payload.put("description", safe(r.getDescription()));
            payload.put("address", safe(r.getAddress()));
            payload.put("latitude", r.getLatitude());
            payload.put("longitude", r.getLongitude());
            payload.put("gps_accuracy", r.getGpsAccuracy());
            payload.put("is_mock_gps", r.isMockLocation() ? "MOCK" : "Asli");
            payload.put("azimuth", "-");
            payload.put("pitch", "-");
            payload.put("light_lux", String.format(Locale.US, "%.1f Lux (%s)",
                    r.getLightLux(), safe(r.getLightCondition())));
            payload.put("weather", safe(r.getWeatherInfo()));
            payload.put("ai_note", safe(r.getAiConsistencyNote()));
            payload.put("follow_up_note", safe(r.getFollowUpNote()));

            byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);

            URL url = new URL(webhookUrl);
            conn = (HttpURLConnection) url.openConnection();
            // WAJIB false: Google Apps Script mengembalikan 302 setelah doPost selesai.
            // Jika true, HttpURLConnection Android sering mengirim ulang POST ke URL redirect -> HTTP 405.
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
                os.write(bytes);
                os.flush();
            }

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                if (location == null || location.trim().isEmpty()) {
                    return new PostResult(false, "Redirect Google tanpa tujuan (HTTP " + code + ").");
                }
                if (location.contains("accounts.google.com") || location.contains("ServiceLogin")) {
                    return new PostResult(false,
                            "Akses ditolak Google! Di Apps Script, atur 'Yang memiliki akses' ke 'Siapa saja (Anyone)' lalu Deploy ulang.");
                }
                // Ikuti redirect Google Apps Script dengan GET untuk membaca hasil eksekusi doPost
                redirectConn = (HttpURLConnection) new URL(location).openConnection();
                redirectConn.setInstanceFollowRedirects(true);
                redirectConn.setRequestMethod("GET");
                redirectConn.setConnectTimeout(15000);
                redirectConn.setReadTimeout(15000);
                int rCode = redirectConn.getResponseCode();
                String rBody = readStream(rCode >= 400 ? redirectConn.getErrorStream() : redirectConn.getInputStream());
                return evaluateResponse(rCode, rBody);
            }

            String body = readStream(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
            return evaluateResponse(code, body);
        } catch (Exception e) {
            Log.e(TAG, "postReportToWebhook failed", e);
            return new PostResult(false, "Gagal terhubung ke Google Sheets: " + e.getMessage());
        } finally {
            if (redirectConn != null) redirectConn.disconnect();
            if (conn != null) conn.disconnect();
        }
    }

    private static PostResult evaluateResponse(int code, String body) {
        String lower = body != null ? body.toLowerCase(Locale.US) : "";
        if (code == 200 || code == 201) {
            if (lower.contains("<!doctype html") || lower.contains("<html")) {
                if (lower.contains("servicelogin") || lower.contains("sign in")) {
                    return new PostResult(false,
                            "Perlu login Google! Atur akses Web App ke 'Siapa saja (Anyone)' di Apps Script.");
                }
                if (lower.contains("script function not found") || lower.contains("exception") || lower.contains("error")) {
                    return new PostResult(false,
                            "Script Apps Script error. Pastikan fungsi bernama doPost(e) sudah disimpan & di-Deploy ulang.");
                }
            }
            return new PostResult(true, "Tersinkron ke Google Sheets ✓");
        }
        if (code == 401 || code == 403) {
            return new PostResult(false,
                    "Akses ditolak (HTTP " + code + "). Pastikan Web App diatur ke 'Siapa saja (Anyone)'.");
        }
        if (code == 404) {
            return new PostResult(false,
                    "URL Apps Script tidak ditemukan (HTTP 404). Cek kembali URL /exec Anda.");
        }
        return new PostResult(false, "Gagal sinkronisasi (HTTP " + code + "). Periksa URL Apps Script & koneksi internet.");
    }

    private static String readStream(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            int maxLen = 2000;
            while ((line = br.readLine()) != null && sb.length() < maxLen) {
                sb.append(line).append('\n');
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    private static String safe(String s) {
        return (s != null && !s.trim().isEmpty()) ? s.trim() : "-";
    }
}
