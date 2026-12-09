package com.its.laporlens.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import com.its.laporlens.models.Report;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

    public interface FetchCallback {
        void onSuccess(List<Report> reports);
        void onError(String error);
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

    public static void deleteReportFromSheets(String webhookUrl, Report report, SyncCallback callback) {
        String validationErr = validateWebhookUrl(webhookUrl);
        if (validationErr != null || report == null) {
            if (callback != null) mainHandler.post(() -> callback.onError(validationErr != null ? validationErr : "Laporan kosong"));
            return;
        }
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "delete");
                payload.put("created_at", safe(report.getCreatedAt()));
                payload.put("title", safe(report.getTitle()));
                PostResult res = postJsonToWebhook(webhookUrl.trim(), payload.toString());
                if (callback != null) {
                    if (res.ok) mainHandler.post(() -> callback.onSuccess("Laporan dihapus dari Cloud ✓"));
                    else mainHandler.post(() -> callback.onError(res.message));
                }
            } catch (Exception e) {
                if (callback != null) mainHandler.post(() -> callback.onError("Gagal hapus dari Cloud: " + e.getMessage()));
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

    public static void fetchReportsFromSheets(String webhookUrl, FetchCallback callback) {
        fetchReportsFromSheets(null, webhookUrl, callback);
    }

    public static void fetchReportsFromSheets(Context context, String webhookUrl, FetchCallback callback) {
        String validationErr = validateWebhookUrl(webhookUrl);
        if (validationErr != null) {
            mainHandler.post(() -> callback.onError(validationErr));
            return;
        }
        final Context appCtx = context != null ? context.getApplicationContext() : null;
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(webhookUrl.trim());
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Accept", "application/json, text/plain, */*");
                conn.setRequestProperty("User-Agent", "LaporLens-ITS/1.0");
                conn.setConnectTimeout(25000);
                conn.setReadTimeout(25000);

                int code = conn.getResponseCode();
                String body = readStreamFull(code >= 400 ? conn.getErrorStream() : conn.getInputStream());
                String trimmed = body != null ? body.trim() : "";
                String lower = trimmed.toLowerCase(Locale.US);

                if (code != 200) {
                    mainHandler.post(() -> callback.onError("Gagal mengambil data cloud (HTTP " + code + ")."));
                    return;
                }
                if (lower.contains("<!doctype html") || lower.contains("<html")) {
                    if (lower.contains("servicelogin") || lower.contains("sign in")) {
                        mainHandler.post(() -> callback.onError("Perlu akses publik! Atur Web App Apps Script ke 'Siapa saja (Anyone)'."));
                    } else if (lower.contains("doget") || lower.contains("script function not found")) {
                        mainHandler.post(() -> callback.onError("Fungsi doGet(e) belum ditambahkan di Apps Script. Perbarui script & Deploy versi baru."));
                    } else {
                        mainHandler.post(() -> callback.onError("Respons Apps Script bukan JSON. Pastikan doGet(e) sudah di-Deploy."));
                    }
                    return;
                }

                JSONArray arr;
                if (trimmed.startsWith("[")) {
                    arr = new JSONArray(trimmed);
                } else {
                    JSONObject root = new JSONObject(trimmed);
                    arr = root.optJSONArray("reports");
                    if (arr == null) arr = root.optJSONArray("data");
                    if (arr == null) arr = new JSONArray();
                }

                List<Report> result = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    Report r = parseRemoteReport(appCtx, obj);
                    if (r != null) result.add(r);
                }
                mainHandler.post(() -> callback.onSuccess(result));
            } catch (Exception e) {
                Log.e(TAG, "fetchReportsFromSheets failed", e);
                mainHandler.post(() -> callback.onError("Gagal menarik laporan cloud: " + e.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static Report parseRemoteReport(Context appCtx, JSONObject obj) {
        String title = optClean(obj, "title");
        if (title.isEmpty() || "-".equals(title)) return null;

        Report r = new Report();
        r.setCreatedAt(optClean(obj, "created_at"));
        r.setReporterName(orDefault(optClean(obj, "reporter_name"), "Mahasiswa ITS"));
        r.setReporterNrp(orDefault(optClean(obj, "reporter_nrp"), "-"));
        r.setTitle(title);
        r.setCategory(orDefault(optClean(obj, "category"), "Lainnya"));
        r.setUrgency(orDefault(optClean(obj, "urgency"), "Sedang"));
        r.setStatus(orDefault(optClean(obj, "status"), "Menunggu"));
        r.setDescription(orDefault(optClean(obj, "description"), "-"));
        r.setAddress(orDefault(optClean(obj, "address"), "Kampus ITS Sukolilo"));
        r.setLatitude(parseDoubleSafe(obj, "latitude", 0.0));
        r.setLongitude(parseDoubleSafe(obj, "longitude", 0.0));
        r.setGpsAccuracy(parseDoubleSafe(obj, "gps_accuracy", 15.0));
        r.setMockLocation("MOCK".equalsIgnoreCase(optClean(obj, "is_mock_gps")));

        String luxRaw = optClean(obj, "light_lux");
        double luxVal = parseLeadingDouble(luxRaw, 150.0);
        r.setLightLux(luxVal);
        r.setLightCondition(extractLightCondition(luxRaw, luxVal));

        r.setWeatherInfo(cleanDash(optClean(obj, "weather")));
        r.setAiConsistencyNote(cleanDash(optClean(obj, "ai_note")));
        r.setFollowUpNote(cleanDash(optClean(obj, "follow_up_note")));

        String photoB64 = cleanDash(optClean(obj, "photo_base64"));
        String localPhoto = decodeBase64ToLocalFile(appCtx, photoB64, r.getCreatedAt(), title);
        r.setPhotoPath(localPhoto);
        r.setAzimuth(0.0);
        r.setPitch(0.0);
        r.setRoll(0.0);
        r.setStable(true);
        r.setSynced(true);
        return r;
    }

    /**
     * Kompres foto lokal ke JPEG ringan (< 45.000 karakter Base64 agar aman masuk 1 sel Google Sheets).
     */
    private static String encodePhotoToCompactBase64(String photoPath) {
        if (photoPath == null || photoPath.trim().isEmpty()) return "";
        File f = new File(photoPath);
        if (!f.exists() || f.length() == 0) return "";

        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(photoPath, opts);
            int maxDim = 480;
            int sample = 1;
            while ((opts.outWidth / sample) > maxDim * 2 || (opts.outHeight / sample) > maxDim * 2) {
                sample *= 2;
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            Bitmap src = BitmapFactory.decodeFile(photoPath, opts);
            if (src == null) return "";

            int w = src.getWidth();
            int h = src.getHeight();
            float scale = Math.min(1f, (float) maxDim / Math.max(w, h));
            Bitmap scaled = (scale < 1f)
                    ? Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true)
                    : src;
            if (scaled != src) src.recycle();

            int[] qualities = {58, 45, 34, 25};
            String bestB64 = "";
            for (int q : qualities) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                scaled.compress(Bitmap.CompressFormat.JPEG, q, baos);
                byte[] jpeg = baos.toByteArray();
                String b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP);
                bestB64 = b64;
                if (b64.length() <= 45000) break;
            }
            scaled.recycle();
            return bestB64.length() <= 48000 ? bestB64 : "";
        } catch (Exception e) {
            Log.w(TAG, "encodePhotoToCompactBase64 failed: " + e.getMessage());
            return "";
        }
    }

    private static String decodeBase64ToLocalFile(Context appCtx, String base64, String createdAt, String title) {
        if (appCtx == null || base64 == null || base64.length() < 64) return "";
        try {
            File dir = appCtx.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (dir == null) dir = appCtx.getFilesDir();
            if (!dir.exists()) dir.mkdirs();

            String key = (createdAt != null ? createdAt : "") + "|" + (title != null ? title : "");
            String fileName = "CLOUD_" + Integer.toHexString(key.hashCode()) + ".jpg";
            File outFile = new File(dir, fileName);
            if (outFile.exists() && outFile.length() > 100) {
                return outFile.getAbsolutePath();
            }

            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            if (bytes == null || bytes.length < 100) return "";
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(bytes);
                fos.flush();
            }
            return outFile.getAbsolutePath();
        } catch (Exception e) {
            Log.w(TAG, "decodeBase64ToLocalFile failed: " + e.getMessage());
            return "";
        }
    }

    private static String optClean(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return "";
        String val = String.valueOf(obj.opt(key)).trim();
        return "null".equalsIgnoreCase(val) ? "" : val;
    }

    private static String orDefault(String val, String fallback) {
        return (val == null || val.isEmpty() || "-".equals(val)) ? fallback : val;
    }

    private static String cleanDash(String val) {
        return (val == null || "-".equals(val)) ? "" : val;
    }

    private static double parseDoubleSafe(JSONObject obj, String key, double fallback) {
        String s = optClean(obj, key).replace(",", ".");
        if (s.isEmpty() || "-".equals(s)) return fallback;
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static double parseLeadingDouble(String raw, double fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        StringBuilder num = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.' || (c == '-' && num.length() == 0)) {
                num.append(c);
            } else if (num.length() > 0) {
                break;
            }
        }
        if (num.length() == 0) return fallback;
        try {
            return Double.parseDouble(num.toString());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String extractLightCondition(String raw, double luxVal) {
        if (raw != null) {
            int open = raw.indexOf('(');
            int close = raw.indexOf(')');
            if (open >= 0 && close > open + 1) {
                return raw.substring(open + 1, close).trim();
            }
        }
        if (luxVal < 10.0) return "Gelap";
        if (luxVal < 50.0) return "Redup";
        if (luxVal < 500.0) return "Indoor";
        return "Outdoor";
    }

    private static String readStreamFull(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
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
            payload.put("photo_base64", encodePhotoToCompactBase64(r.getPhotoPath()));

            return postJsonToWebhook(webhookUrl, payload.toString());
        } catch (Exception e) {
            Log.e(TAG, "postReportToWebhook failed", e);
            return new PostResult(false, "Gagal terhubung ke Google Sheets: " + e.getMessage());
        }
    }

    private static PostResult postJsonToWebhook(String webhookUrl, String jsonBody) {
        HttpURLConnection conn = null;
        HttpURLConnection redirectConn = null;
        try {
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);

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
            Log.e(TAG, "postJsonToWebhook failed", e);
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
