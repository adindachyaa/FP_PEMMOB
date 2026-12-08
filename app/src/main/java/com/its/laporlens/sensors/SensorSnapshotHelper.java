package com.its.laporlens.sensors;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * Helper sensor cahaya (Lux) real-time untuk halaman Buat Laporan.
 */
public class SensorSnapshotHelper implements SensorEventListener {

    public interface SensorUpdateListener {
        void onSensorUpdated(double lux);
    }

    private final SensorManager sensorManager;
    private Sensor lightSensor;
    private boolean hasLightSensor = false;

    private double lux = 150.0; // Fallback indoor yang wajar bila device tanpa light sensor

    private long lastNotifyTimeMs = 0L;
    private static final long UI_THROTTLE_MS = 120L;

    private SensorUpdateListener listener;

    public SensorSnapshotHelper(Context context) {
        sensorManager = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
            hasLightSensor = (lightSensor != null);
        }
    }

    public void setListener(SensorUpdateListener listener) {
        this.listener = listener;
    }

    public void start() {
        if (sensorManager == null) return;
        if (lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_UI);
        }
    }

    public void stop() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null || event.values == null) return;

        if (event.sensor.getType() == Sensor.TYPE_LIGHT) {
            lux = Math.max(0.0, event.values[0]);
            long now = System.currentTimeMillis();
            if (listener != null && (now - lastNotifyTimeMs >= UI_THROTTLE_MS)) {
                lastNotifyTimeMs = now;
                listener.onSensorUpdated(lux);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    public double getLux() { return lux; }

    public boolean hasLightSensor() { return hasLightSensor; }

    public String getLightCategory() {
        return classifyLight(lux);
    }

    public static String classifyLight(double luxValue) {
        if (luxValue < 10.0) return "Gelap";
        if (luxValue < 50.0) return "Redup";
        if (luxValue < 500.0) return "Indoor";
        return "Outdoor";
    }
}
