package com.its.laporlens.utils;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.its.laporlens.R;
import com.its.laporlens.activities.DetailReportActivity;
import com.its.laporlens.activities.MainActivity;

/**
 * Helper notifikasi lokal Android untuk:
 * 1) Mahasiswa: peringatan ada laporan di dekat lokasi (mencegah laporan duplikat).
 * 2) Admin: notifikasi laporan baru masuk atau klaster 2+ laporan dalam radius dekat.
 */
public class NotificationHelper {

    private static final String CHANNEL_ID = "laporlens_alerts";
    private static final String CHANNEL_NAME = "Peringatan & Laporan LaporLens";

    private static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Notifikasi laporan baru untuk Admin dan peringatan laporan terdekat untuk Mahasiswa");
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private static boolean canPostNotification(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public static void showNearbyDuplicateNotification(
            Context context,
            int reportId,
            String reportTitle,
            float distanceMeters
    ) {
        if (context == null || !canPostNotification(context)) return;
        ensureChannel(context);

        Intent intent = new Intent(context, DetailReportActivity.class);
        intent.putExtra("REPORT_ID", reportId);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        PendingIntent pi = PendingIntent.getActivity(
                context,
                1000 + reportId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String body = "Sudah ada laporan \"" + reportTitle + "\" sekitar "
                + Math.round(distanceMeters) + " m dari lokasi Anda. Ketuk untuk melihat agar tidak terjadi duplikat.";

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_gps)
                .setContentTitle("Laporan Terdekat Terdeteksi")
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi);

        try {
            NotificationManagerCompat.from(context).notify(2001, builder.build());
        } catch (SecurityException ignored) {}
    }

    public static void showAdminIncomingNotification(
            Context context,
            int newCount,
            boolean hasNearbyCluster,
            int targetReportId
    ) {
        if (context == null || !canPostNotification(context)) return;
        ensureChannel(context);

        Intent intent;
        if (targetReportId > 0) {
            intent = new Intent(context, DetailReportActivity.class);
            intent.putExtra("REPORT_ID", targetReportId);
        } else {
            intent = new Intent(context, MainActivity.class);
        }
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        PendingIntent pi = PendingIntent.getActivity(
                context,
                3000 + Math.max(0, targetReportId),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String title = hasNearbyCluster
                ? "Peringatan Admin: Klaster Laporan Berdekatan!"
                : "Laporan Baru Masuk (Admin)";
        String body = hasNearbyCluster
                ? newCount + " laporan baru masuk & terdeteksi 2+ laporan dalam radius dekat (<50m). Segera cek lokasi tersebut."
                : newCount + " laporan fasilitas baru telah masuk dari Google Sheets.";

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_check_shield)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi);

        try {
            NotificationManagerCompat.from(context).notify(2002, builder.build());
        } catch (SecurityException ignored) {}
    }
}
