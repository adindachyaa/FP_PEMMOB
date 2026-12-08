package com.its.laporlens.sensors;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

public class SensorSnapshotHelper implements SensorEventListener {

    public interface SensorUpdateListener {
        void onSensorUpdated(double azimuth, double pitch, double roll, double lux, boolean isStable);
    }

    private final SensorManager sensorManager;
    private Sensor rotationSensor;
    private Sensor accelSensor;
    private Sensor magSensor;
    private Sensor lightSensor;

    // Pre-allocated arrays (Prinsip Emas #4: tanpa alokasi objek berat di onSensorChanged)
    private final float[] rotationMatrix = new float[9];
    private final float[] orientationValues = new float[3];
    private final float[] lastAccel = new float[3];
    private final float[] lastMag = new float[3];

    private boolean hasAccelData = false;
    private boolean hasMagData = false;
    private boolean hasRotationVector = false;
    private boolean hasLightSensor = false;
    private boolean hasCompassSensor = false;
    private boolean hasAccelSensor = false;

    private double azimuth = 0.0;
    private double pitch = 0.0;
    private double roll = 0.0;
    private double lux = 150.0; // Fallback indoor yang wajar bila device tanpa light sensor
    private boolean isStable = true;

    private long lastNotifyTimeMs = 0L;
    private static final long UI_THROTTLE_MS = 120L;

    private SensorUpdateListener listener;

    public SensorSnapshotHelper(Context context) {
        sensorManager = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
            lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);

            hasRotationVector = (rotationSensor != null);
            hasAccelSensor = (accelSensor != null);
            hasCompassSensor = hasRotationVector || (accelSensor != null && magSensor != null);
            hasLightSensor = (lightSensor != null);
        }
    }

    public void setListener(SensorUpdateListener listener) {
        this.listener = listener;
    }

    public void start() {
        if (sensorManager == null) return;
        // Prinsip Emas #1 & #2: Null-check sensor & gunakan SENSOR_DELAY_UI
        if (hasRotationVector && rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI);
        } else {
            if (magSensor != null) {
                sensorManager.registerListener(this, magSensor, SensorManager.SENSOR_DELAY_UI);
            }
        }
        if (accelSensor != null) {
            sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI);
        }
        if (lightSensor != null) {
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_UI);
        }
    }

    public void stop() {
        // Prinsip Emas #3: Selalu unregister di onPause()
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.sensor == null || event.values == null) return;

        int type = event.sensor.getType();
        if (type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
            computeOrientationFromRotationMatrix();
        } else if (type == Sensor.TYPE_ACCELEROMETER) {
            lastAccel[0] = event.values[0];
            lastAccel[1] = event.values[1];
            lastAccel[2] = event.values[2];
            hasAccelData = true;

            double magnitude = Math.sqrt(
                    lastAccel[0] * lastAccel[0] +
                    lastAccel[1] * lastAccel[1] +
                    lastAccel[2] * lastAccel[2]
            );
            isStable = Math.abs(magnitude - SensorManager.GRAVITY_EARTH) < 1.6;

            if (!hasRotationVector) {
                if (hasMagData) {
                    updateOrientationFallback();
                } else {
                    // Fallback pitch/roll dari accelerometer saja bila tidak ada magnetometer
                    pitch = Math.toDegrees(Math.atan2(-lastAccel[2], Math.sqrt(lastAccel[0] * lastAccel[0] + lastAccel[1] * lastAccel[1])));
                    roll = Math.toDegrees(Math.atan2(lastAccel[0], lastAccel[1]));
                }
            }
        } else if (type == Sensor.TYPE_MAGNETIC_FIELD) {
            lastMag[0] = event.values[0];
            lastMag[1] = event.values[1];
            lastMag[2] = event.values[2];
            hasMagData = true;

            if (!hasRotationVector && hasAccelData) {
                updateOrientationFallback();
            }
        } else if (type == Sensor.TYPE_LIGHT) {
            lux = Math.max(0.0, event.values[0]);
        }

        long now = System.currentTimeMillis();
        if (listener != null && (now - lastNotifyTimeMs >= UI_THROTTLE_MS)) {
            lastNotifyTimeMs = now;
            listener.onSensorUpdated(azimuth, pitch, roll, lux, isStable);
        }
    }

    private void updateOrientationFallback() {
        if (SensorManager.getRotationMatrix(rotationMatrix, null, lastAccel, lastMag)) {
            computeOrientationFromRotationMatrix();
        }
    }

    private void computeOrientationFromRotationMatrix() {
        // Vektor arah kamera belakang (device -Z) di koordinat dunia (East, North, Up):
        // (-R[2], -R[5], -R[8])
        double camEast = -rotationMatrix[2];
        double camNorth = -rotationMatrix[5];
        double camUp = -rotationMatrix[8];

        // Elevation/Pitch kamera: 0 = sejajar horizon, > 0 = mendongak ke atas, < 0 = menunduk ke bawah
        double clampedUp = Math.max(-1.0, Math.min(1.0, camUp));
        pitch = Math.toDegrees(Math.asin(clampedUp));

        // Roll: kemiringan kiri/kanan saat kamera dipegang
        roll = Math.toDegrees(Math.atan2(rotationMatrix[6], rotationMatrix[7]));

        // Azimuth: gunakan arah kamera belakang bila ponsel tidak datar total; jika datar di meja pakai orientasi top-edge
        if (Math.abs(camUp) < 0.92) {
            double az = Math.toDegrees(Math.atan2(camEast, camNorth));
            if (az < 0) az += 360.0;
            azimuth = az;
        } else {
            SensorManager.getOrientation(rotationMatrix, orientationValues);
            double az = Math.toDegrees(orientationValues[0]);
            if (az < 0) az += 360.0;
            azimuth = az;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    public double getAzimuth() { return azimuth; }
    public double getPitch() { return pitch; }
    public double getRoll() { return roll; }
    public double getLux() { return lux; }
    public boolean isStable() { return isStable; }

    public boolean hasCompassSensor() { return hasCompassSensor; }
    public boolean hasAccelSensor() { return hasAccelSensor; }
    public boolean hasLightSensor() { return hasLightSensor; }

    public String getCompassDirection() {
        return getCompassDirection(azimuth);
    }

    public static String getCompassDirection(double az) {
        double a = ((az % 360.0) + 360.0) % 360.0;
        if (a >= 337.5 || a < 22.5) return "Utara";
        if (a < 67.5) return "Timur Laut";
        if (a < 112.5) return "Timur";
        if (a < 157.5) return "Tenggara";
        if (a < 202.5) return "Selatan";
        if (a < 247.5) return "Barat Daya";
        if (a < 292.5) return "Barat";
        return "Barat Laut";
    }

    public static String getCompassShort(double az) {
        double a = ((az % 360.0) + 360.0) % 360.0;
        if (a >= 337.5 || a < 22.5) return "U";
        if (a < 67.5) return "TL";
        if (a < 112.5) return "T";
        if (a < 157.5) return "TG";
        if (a < 202.5) return "S";
        if (a < 247.5) return "BD";
        if (a < 292.5) return "B";
        return "BL";
    }

    public String getLightCategory() {
        return classifyLight(lux);
    }

    public static String classifyLight(double luxValue) {
        if (luxValue < 10.0) return "Gelap";
        if (luxValue < 50.0) return "Redup";
        if (luxValue < 500.0) return "Indoor";
        return "Outdoor";
    }

    public static String classifyTilt(double pitchDeg) {
        if (pitchDeg > 20.0) return "Mendongak";
        if (pitchDeg < -20.0) return "Menunduk";
        return "Sejajar";
    }
}
