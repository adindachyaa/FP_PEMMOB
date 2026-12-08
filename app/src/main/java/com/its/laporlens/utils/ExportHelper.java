package com.its.laporlens.utils;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.FileProvider;

import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.SensorSnapshotHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ExportHelper {

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface ExportCallback {
        void onExportSuccess(Uri uri, String fileName);
        void onExportError(String error);
    }

    public static void exportCsv(Context context, List<Report> reports, ExportCallback callback) {
        Context appCtx = context.getApplicationContext();
        executor.execute(() -> {
            if (reports == null || reports.isEmpty()) {
                mainHandler.post(() -> callback.onExportError("Belum ada data laporan untuk diekspor."));
                return;
            }
            try {
                File dir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
                if (dir == null) {
                    mainHandler.post(() -> callback.onExportError("Direktori dokumen tidak tersedia."));
                    return;
                }
                if (!dir.exists()) dir.mkdirs();

                String fileName = "LaporLens_ITS_Laporan_" + System.currentTimeMillis() + ".csv";
                File file = new File(dir, fileName);

                try (FileWriter writer = new FileWriter(file)) {
                    writer.append("ID,Pelapor,NRP,Judul,Kategori,Urgensi,Status,Waktu,Latitude,Longitude,Akurasi_m,Mock_GPS,Azimuth,Pitch,Roll,Lux,Kondisi_Cahaya,Stabil,Cuaca,Cloud_Sync,Alamat,Catatan_AI,Tindak_Lanjut\n");
                    for (Report r : reports) {
                        writer.append(String.valueOf(r.getId())).append(",");
                        writer.append(csvEscape(r.getReporterName())).append(",");
                        writer.append(csvEscape(r.getReporterNrp())).append(",");
                        writer.append(csvEscape(r.getTitle())).append(",");
                        writer.append(csvEscape(r.getCategory())).append(",");
                        writer.append(csvEscape(r.getUrgency())).append(",");
                        writer.append(csvEscape(r.getStatus())).append(",");
                        writer.append(csvEscape(r.getCreatedAt())).append(",");
                        writer.append(String.format(Locale.US, "%.6f", r.getLatitude())).append(",");
                        writer.append(String.format(Locale.US, "%.6f", r.getLongitude())).append(",");
                        writer.append(String.format(Locale.US, "%.1f", r.getGpsAccuracy())).append(",");
                        writer.append(r.isMockLocation() ? "Ya" : "Tidak").append(",");
                        writer.append(String.format(Locale.US, "%.1f", r.getAzimuth())).append(",");
                        writer.append(String.format(Locale.US, "%.1f", r.getPitch())).append(",");
                        writer.append(String.format(Locale.US, "%.1f", r.getRoll())).append(",");
                        writer.append(String.format(Locale.US, "%.1f", r.getLightLux())).append(",");
                        writer.append(csvEscape(r.getLightCondition())).append(",");
                        writer.append(r.isStable() ? "Stabil" : "Goyang").append(",");
                        writer.append(csvEscape(r.getWeatherInfo())).append(",");
                        writer.append(r.isSynced() ? "Ya" : "Belum").append(",");
                        writer.append(csvEscape(r.getAddress())).append(",");
                        writer.append(csvEscape(r.getAiConsistencyNote())).append(",");
                        writer.append(csvEscape(r.getFollowUpNote())).append("\n");
                    }
                    writer.flush();
                }

                Uri uri = FileProvider.getUriForFile(appCtx, appCtx.getPackageName() + ".fileprovider", file);
                mainHandler.post(() -> callback.onExportSuccess(uri, fileName));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onExportError("Gagal ekspor CSV: " + e.getMessage()));
            }
        });
    }

    public static void exportPdf(Context context, Report report, ExportCallback callback) {
        Context appCtx = context.getApplicationContext();
        executor.execute(() -> {
            if (report == null) {
                mainHandler.post(() -> callback.onExportError("Data laporan tidak valid."));
                return;
            }
            PdfDocument document = new PdfDocument();
            try {
                PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(595, 842, 1).create();
                PdfDocument.Page page = document.startPage(pageInfo);
                Canvas canvas = page.getCanvas();

                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

                // Header Banner Deep Marine + Coral Strip
                paint.setColor(Color.parseColor("#1D3557"));
                canvas.drawRect(0, 0, 595, 82, paint);
                paint.setColor(Color.parseColor("#C85A32"));
                canvas.drawRect(0, 82, 595, 86, paint);

                paint.setColor(Color.WHITE);
                paint.setTextSize(19f);
                paint.setFakeBoldText(true);
                canvas.drawText("LAPORLENS ITS — BUKTI LAPORAN FASILITAS", 36, 38, paint);

                paint.setTextSize(10.5f);
                paint.setFakeBoldText(false);
                paint.setColor(Color.parseColor("#D2E4EC"));
                canvas.drawText("Terverifikasi 4 Sensor Kontekstual, Cuaca Real-Time & Analisis Gemini AI", 36, 60, paint);

                int y = 108;

                // Foto Laporan (sudah memiliki watermark forensik permanen)
                Bitmap photo = ImageUtils.decodeSampledBitmap(report.getPhotoPath(), 520, 260);
                if (photo != null) {
                    RectF dest = new RectF(36, y, 559, y + 195);
                    Rect src = new Rect(0, 0, photo.getWidth(), photo.getHeight());
                    canvas.drawBitmap(photo, src, dest, null);
                    photo.recycle();
                    y += 212;
                }

                // Judul & Info
                paint.setColor(Color.parseColor("#1A232E"));
                paint.setTextSize(16.5f);
                paint.setFakeBoldText(true);
                for (String line : wrapText(report.getTitle(), paint, 523)) {
                    canvas.drawText(line, 36, y, paint);
                    y += 20;
                }

                paint.setColor(Color.parseColor("#5F6B7A"));
                paint.setTextSize(10.5f);
                paint.setFakeBoldText(false);
                canvas.drawText(
                        "Kategori: " + report.getCategory() + "  |  Urgensi: " + report.getUrgency()
                                + "  |  Status: " + report.getStatus(),
                        36, y, paint
                );
                y += 16;
                canvas.drawText(
                        "Pelapor: " + report.getReporterName() + " (" + report.getReporterNrp()
                                + ")  |  Waktu: " + report.getCreatedAt(),
                        36, y, paint
                );
                y += 22;

                paint.setColor(Color.parseColor("#E2DDD4"));
                canvas.drawLine(36, y, 559, y, paint);
                y += 18;

                // Deskripsi
                paint.setColor(Color.parseColor("#1D3557"));
                paint.setTextSize(11.5f);
                paint.setFakeBoldText(true);
                canvas.drawText("DESKRIPSI LAPORAN", 36, y, paint);
                y += 16;

                paint.setColor(Color.parseColor("#1A232E"));
                paint.setTextSize(11f);
                paint.setFakeBoldText(false);
                String descText = (report.getDescription() != null && !report.getDescription().isEmpty())
                        ? report.getDescription() : "-";
                for (String line : wrapText(descText, paint, 523)) {
                    if (y > 760) break;
                    canvas.drawText(line, 36, y, paint);
                    y += 15;
                }
                y += 12;

                // Kotak Bukti 4 Sensor + Cuaca
                int boxTop = y;
                paint.setColor(Color.parseColor("#F8F6F1"));
                canvas.drawRoundRect(new RectF(36, boxTop, 559, boxTop + 144), 10, 10, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.parseColor("#E2DDD4"));
                paint.setStrokeWidth(1f);
                canvas.drawRoundRect(new RectF(36, boxTop, 559, boxTop + 144), 10, 10, paint);
                paint.setStyle(Paint.Style.FILL);

                y = boxTop + 20;
                paint.setColor(Color.parseColor("#1D3557"));
                paint.setTextSize(11.5f);
                paint.setFakeBoldText(true);
                canvas.drawText("BUKTI KONTEKSTUAL 4 SENSOR & CUACA", 50, y, paint);
                y += 19;

                paint.setColor(Color.parseColor("#1A232E"));
                paint.setTextSize(10.5f);
                paint.setFakeBoldText(false);

                canvas.drawText(String.format(Locale.US,
                        "• GPS: %.6f, %.6f (Akurasi ±%.1fm) — %s",
                        report.getLatitude(), report.getLongitude(), report.getGpsAccuracy(),
                        report.isMockLocation() ? "TERINDIKASI MOCK GPS" : "Lokasi Asli"), 50, y, paint);
                y += 17;

                canvas.drawText(String.format(Locale.US,
                        "• Arah Bidik (Kompas): %.1f° (%s)",
                        report.getAzimuth(), SensorSnapshotHelper.getCompassDirection(report.getAzimuth())), 50, y, paint);
                y += 17;

                canvas.drawText(String.format(Locale.US,
                        "• Kemiringan Kamera: Pitch %.1f° (%s) | Roll %.1f° | %s",
                        report.getPitch(), SensorSnapshotHelper.classifyTilt(report.getPitch()),
                        report.getRoll(), report.isStable() ? "Stabil" : "Goyang"), 50, y, paint);
                y += 17;

                canvas.drawText(String.format(Locale.US,
                        "• Pencahayaan: %.1f Lux (%s)",
                        report.getLightLux(), report.getLightCondition()), 50, y, paint);
                y += 17;

                String weatherStr = (report.getWeatherInfo() != null && !report.getWeatherInfo().isEmpty())
                        ? report.getWeatherInfo() : "Tidak tercatat";
                canvas.drawText("• Cuaca Lokasi (Open-Meteo): " + weatherStr, 50, y, paint);
                y += 17;

                String addrText = "Alamat: " + (report.getAddress() != null ? report.getAddress() : "-");
                List<String> addrLines = wrapText(addrText, paint, 495);
                if (!addrLines.isEmpty()) {
                    canvas.drawText("• " + addrLines.get(0), 50, y, paint);
                }

                y = boxTop + 162;

                if (report.getAiConsistencyNote() != null && !report.getAiConsistencyNote().trim().isEmpty() && y < 745) {
                    paint.setColor(Color.parseColor("#256D7B"));
                    paint.setTextSize(11f);
                    paint.setFakeBoldText(true);
                    canvas.drawText("VALIDASI KONSISTENSI AI", 36, y, paint);
                    y += 15;

                    paint.setColor(Color.parseColor("#1A232E"));
                    paint.setTextSize(10f);
                    paint.setFakeBoldText(false);
                    for (String line : wrapText(report.getAiConsistencyNote(), paint, 523)) {
                        if (y > 785) break;
                        canvas.drawText(line, 36, y, paint);
                        y += 14;
                    }
                    y += 8;
                }

                if (report.getFollowUpNote() != null && !report.getFollowUpNote().trim().isEmpty() && y < 780) {
                    paint.setColor(Color.parseColor("#2E6F5E"));
                    paint.setTextSize(11f);
                    paint.setFakeBoldText(true);
                    canvas.drawText("CATATAN TINDAK LANJUT PENGELOLA", 36, y, paint);
                    y += 15;

                    paint.setColor(Color.parseColor("#1A232E"));
                    paint.setTextSize(10f);
                    paint.setFakeBoldText(false);
                    for (String line : wrapText(report.getFollowUpNote(), paint, 523)) {
                        if (y > 808) break;
                        canvas.drawText(line, 36, y, paint);
                        y += 14;
                    }
                }

                paint.setColor(Color.parseColor("#5F6B7A"));
                paint.setTextSize(9f);
                canvas.drawText("Dokumen resmi LaporLens ITS • ID Laporan #" + report.getId()
                        + (report.isSynced() ? " • Tersinkron Cloud" : ""), 36, 824, paint);

                document.finishPage(page);

                File dir = appCtx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
                if (dir == null) {
                    mainHandler.post(() -> callback.onExportError("Direktori dokumen tidak tersedia."));
                    return;
                }
                if (!dir.exists()) dir.mkdirs();

                String fileName = "LaporLens_Laporan_" + report.getId() + ".pdf";
                File file = new File(dir, fileName);
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    document.writeTo(fos);
                }

                Uri uri = FileProvider.getUriForFile(appCtx, appCtx.getPackageName() + ".fileprovider", file);
                mainHandler.post(() -> callback.onExportSuccess(uri, fileName));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onExportError("Gagal ekspor PDF: " + e.getMessage()));
            } finally {
                document.close();
            }
        });
    }

    public static void shareFile(Context context, Uri uri, String mimeType, String subject) {
        if (context == null || uri == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(mimeType);
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        if (subject != null) {
            intent.putExtra(Intent.EXTRA_SUBJECT, subject);
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        context.startActivity(Intent.createChooser(intent, "Bagikan Dokumen Laporan via"));
    }

    private static String csvEscape(String value) {
        if (value == null) return "\"\"";
        String escaped = value.replace("\"", "\"\"").replace("\n", " ").replace("\r", " ");
        return "\"" + escaped + "\"";
    }

    private static List<String> wrapText(String text, Paint paint, float maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        String[] paragraphs = text.split("\n");
        for (String paragraph : paragraphs) {
            String[] words = paragraph.split("\\s+");
            StringBuilder current = new StringBuilder();
            for (String word : words) {
                String candidate = current.length() == 0 ? word : current + " " + word;
                if (paint.measureText(candidate) <= maxWidth) {
                    current = new StringBuilder(candidate);
                } else {
                    if (current.length() > 0) lines.add(current.toString());
                    current = new StringBuilder(word);
                }
            }
            if (current.length() > 0) lines.add(current.toString());
        }
        return lines;
    }
}
