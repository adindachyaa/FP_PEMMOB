package com.its.laporlens.utils;

import android.os.Handler;
import android.os.Looper;

import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.SensorSnapshotHelper;

import org.json.JSONObject;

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
 */
public class GoogleSheetsHelper {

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

    public static void syncSingleReport(String webhookUrl, Report report, SyncCallback callback) {
        if (webhookUrl == null || webhookUrl.trim().isEmpty()) {
            mainHandler.post(() -> callback.onError("URL Google Apps Script belum diatur."));
            return;
        }
        executor.execute(() -> {
            boolean ok = postReportToWebhook(webhookUrl.trim(), report);
            if (ok) {
                mainHandler.post(() -> callback.onSuccess("Tersinkron ke Google Sheets"));
            } else {
                mainHandler.post(() -> callback.onError("Gagal sinkronisasi ke Google Sheets. Periksa URL/internet."));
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
                if (postReportToWebhook(webhookUrl.trim(), r)) {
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

    private static boolean postReportToWebhook(String webhookUrl, Report r) {
        HttpURLConnection conn = null;
        try {
            JSONObject payload = new JSONObject();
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
            payload.put("azimuth", String.format(Locale.US, "%.1f° (%s)",
                    r.getAzimuth(), SensorSnapshotHelper.getCompassDirection(r.getAzimuth())));
            payload.put("pitch", String.format(Locale.US, "%.1f° (%s)",
                    r.getPitch(), SensorSnapshotHelper.classifyTilt(r.getPitch())));
            payload.put("light_lux", String.format(Locale.US, "%.1f Lux (%s)",
                    r.getLightLux(), r.getLightCondition()));
            payload.put("weather", r.getWeatherInfo() != null ? r.getWeatherInfo() : "-");
            payload.put("ai_note", r.getAiConsistencyNote() != null ? r.getAiConsistencyNote() : "-");
            payload.put("follow_up_note", r.getFollowUpNote() != null ? r.getFollowUpNote() : "-");

            URL url = new URL(webhookUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(12000);
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                os.write(bytes, 0, bytes.length);
            }

            int code = conn.getResponseCode();
            // Google Apps Script sering mengembalikan 302 redirect setelah sukses mengeksekusi doPost
            return code == 200 || code == 201 || code == 302;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
