package com.its.laporlens.utils;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/**
 * Helper sensor getar (Vibrator) kompatibel API 26-34.
 */
public class VibrationHelper {

    /**
     * Pola getar peringatan ganda untuk notifikasi laporan duplikat di sekitar lokasi.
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
