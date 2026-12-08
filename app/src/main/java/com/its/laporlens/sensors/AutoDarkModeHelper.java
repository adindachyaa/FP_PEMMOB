package com.its.laporlens.sensors;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Light Sensor listener untuk fitur Auto Dark Mode dengan Hysteresis:
 * - lux < 10  -> Aktifkan Night Mode
 * - lux > 80  -> Aktifkan Light Mode
 * - 10..80    -> Zona deadband (tidak mengubah tema agar tidak berkedip)
 */
public class AutoDarkModeHelper implements SensorEventListener {

    private final SensorManager sensorManager;
    private final Sensor lightSensor;
    private boolean isRegistered = false;
    private long lastSwitchTimeMs = 0L;
    private static final long SWITCH_COOLDOWN_MS = 2500L;

    public AutoDarkModeHelper(Context context) {
        sensorManager = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        lightSensor = (sensorManager != null) ? sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) : null;
    }

    public boolean isSupported() {
        return lightSensor != null;
    }

    public void start() {
        if (sensorManager != null && lightSensor != null && !isRegistered) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_UI);
            isRegistered = true;
        }
    }

    public void stop() {
        if (sensorManager != null && isRegistered) {
            sensorManager.unregisterListener(this);
            isRegistered = false;
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length == 0) return;

        long now = System.currentTimeMillis();
        if (now - lastSwitchTimeMs < SWITCH_COOLDOWN_MS) return;

        float lux = event.values[0];
        int currentMode = AppCompatDelegate.getDefaultNightMode();

        if (lux < 10.0f && currentMode != AppCompatDelegate.MODE_NIGHT_YES) {
            lastSwitchTimeMs = now;
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        } else if (lux > 80.0f && currentMode != AppCompatDelegate.MODE_NIGHT_NO) {
            lastSwitchTimeMs = now;
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
