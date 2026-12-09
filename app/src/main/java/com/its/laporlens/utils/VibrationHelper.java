package com.its.laporlens.utils;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/**
 * Helper aktuator getar (Vibrator) kompatibel API 26-34.
 * Dibedakan pola getarnya untuk Role Admin dan Role Mahasiswa:
 * - Admin (1 laporan baru masuk): getar tunggal singkat (vibrateSingleIncoming)
 * - Admin (2+ laporan dalam radius dekat): double getar tegas (vibrateDoubleCluster)
 * - Mahasiswa (ada laporan dekat lokasi / cegah duplikat): pola peringatan ganda (vibrateWarning)
 */
public class VibrationHelper {

    /**
     * Getar tunggal untuk Role Admin saat ada laporan baru masuk.
     */
    public static void vibrateSingleIncoming(Context context) {
        if (context == null) return;
        Vibrator vibrator = getVibrator(context);
        if (vibrator == null || !vibrator.hasVibrator()) return;

        try {
            vibrator.vibrate(VibrationEffect.createOneShot(220, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (SecurityException ignored) {
        }
    }

    /**
     * Double getar tegas untuk Role Admin ketika terdapat 2 atau lebih laporan
     * di dalam radius yang berdekatan (indikasi klaster masalah / duplikat).
     */
    public static void vibrateDoubleCluster(Context context) {
        if (context == null) return;
        Vibrator vibrator = getVibrator(context);
        if (vibrator == null || !vibrator.hasVibrator()) return;

        long[] pattern = new long[]{0, 260, 140, 320};
        try {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } catch (SecurityException ignored) {
        }
    }

    /**
     * Pola getar peringatan ganda untuk Role Mahasiswa saat ada laporan lain
     * di dekat lokasi pengguna (mencegah laporan duplikat).
     */
    public static void vibrateWarning(Context context) {
        if (context == null) return;
        Vibrator vibrator = getVibrator(context);
        if (vibrator == null || !vibrator.hasVibrator()) return;

        long[] pattern = new long[]{0, 180, 110, 220};
        try {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } catch (SecurityException ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private static Vibrator getVibrator(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager vm = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm != null ? vm.getDefaultVibrator() : null;
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }
}
