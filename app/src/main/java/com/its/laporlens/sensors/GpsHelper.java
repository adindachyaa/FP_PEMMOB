package com.its.laporlens.sensors;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

public class GpsHelper {

    public interface LocationUpdateListener {
        void onLocationUpdated(Location location, boolean isMock);
        void onProviderStatusChanged(String statusMessage);
    }

    private final Context appContext;
    private final LocationManager locationManager;
    private Location lastLocation;
    private boolean isMock = false;
    private boolean isRunning = false;
    private LocationUpdateListener listener;

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(@NonNull Location location) {
            updateLocation(location);
        }

        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {}

        @Override
        public void onProviderEnabled(@NonNull String provider) {
            if (listener != null) {
                listener.onProviderStatusChanged("Provider " + provider + " aktif");
            }
        }

        @Override
        public void onProviderDisabled(@NonNull String provider) {
            if (listener != null) {
                listener.onProviderStatusChanged("Provider " + provider + " nonaktif");
            }
        }
    };

    public GpsHelper(Context context) {
        this.appContext = context.getApplicationContext();
        this.locationManager = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
    }

    public void setListener(LocationUpdateListener listener) {
        this.listener = listener;
    }

    public boolean hasLocationPermission() {
        boolean fine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        return fine || coarse;
    }

    @SuppressLint("MissingPermission")
    public void start() {
        if (locationManager == null) {
            if (listener != null) listener.onProviderStatusChanged("Sensor GPS tidak tersedia");
            return;
        }
        if (!hasLocationPermission()) {
            if (listener != null) listener.onProviderStatusChanged("Izin lokasi belum diberikan");
            return;
        }
        if (isRunning) return;

        try {
            // 1. Segera cek getLastKnownLocation dari GPS & Network agar cepat saat demo di dalam kelas
            Location bestLast = getBestLastKnownLocation();
            if (bestLast != null) {
                updateLocation(bestLast);
            }

            // 2. Kombinasi GPS_PROVIDER + NETWORK_PROVIDER
            boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean networkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);

            if (networkEnabled) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 1f, locationListener);
            }
            if (gpsEnabled) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 1f, locationListener);
            }

            if (!gpsEnabled && !networkEnabled && listener != null) {
                listener.onProviderStatusChanged("GPS & Lokasi Jaringan mati");
            }
            isRunning = true;
        } catch (SecurityException se) {
            if (listener != null) listener.onProviderStatusChanged("Izin lokasi ditolak");
        } catch (Exception e) {
            if (listener != null) listener.onProviderStatusChanged("Gagal memuat GPS");
        }
    }

    @SuppressLint("MissingPermission")
    private Location getBestLastKnownLocation() {
        if (locationManager == null || !hasLocationPermission()) return null;
        Location gpsLoc = null;
        Location netLoc = null;
        Location passiveLoc = null;
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                gpsLoc = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            }
        } catch (Exception ignored) {}
        try {
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                netLoc = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            }
        } catch (Exception ignored) {}
        try {
            passiveLoc = locationManager.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER);
        } catch (Exception ignored) {}

        Location best = pickBetterLocation(gpsLoc, netLoc);
        return pickBetterLocation(best, passiveLoc);
    }

    private Location pickBetterLocation(Location a, Location b) {
        if (a == null) return b;
        if (b == null) return a;
        long timeDelta = a.getTime() - b.getTime();
        if (timeDelta > 60_000) return a;
        if (timeDelta < -60_000) return b;
        return a.getAccuracy() <= b.getAccuracy() ? a : b;
    }

    private void updateLocation(Location location) {
        if (location == null) return;
        // Prefer more accurate fix unless existing fix is stale (>15s)
        if (lastLocation != null) {
            long timeDelta = location.getTime() - lastLocation.getTime();
            boolean isMuchWorse = location.getAccuracy() > lastLocation.getAccuracy() + 30f && timeDelta < 15_000;
            if (isMuchWorse) return;
        }
        lastLocation = location;
        isMock = checkIsMock(location);
        if (listener != null) {
            listener.onLocationUpdated(location, isMock);
        }
    }

    @SuppressWarnings("deprecation")
    private boolean checkIsMock(Location location) {
        if (location == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return location.isMock();
        } else {
            return location.isFromMockProvider();
        }
    }

    public void stop() {
        if (locationManager != null && isRunning) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (Exception ignored) {}
            isRunning = false;
        }
    }

    public Location getLastLocation() {
        return lastLocation;
    }

    public boolean isMock() {
        return isMock;
    }
}
