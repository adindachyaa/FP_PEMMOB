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
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.its.laporlens.utils.SessionManager;

import java.util.concurrent.Executor;

public class GpsHelper {

    public interface LocationUpdateListener {
        void onLocationUpdated(Location location, boolean isMock);
        void onProviderStatusChanged(String statusMessage);
    }

    private final Context appContext;
    private final LocationManager locationManager;
    private final SessionManager session;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Executor mainExecutor = mainHandler::post;

    private Location lastLocation;
    private boolean isMock = false;
    private boolean isRunning = false;
    private CancellationSignal currentLocSignal;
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
        this.session = new SessionManager(appContext);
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
            // 1. Segera ambil getLastKnownLocation terbaik agar koordinat langsung muncul
            Location bestLast = getBestLastKnownLocation();
            if (bestLast != null) {
                updateLocation(bestLast);
            }

            // 2. Kombinasi GPS_PROVIDER + NETWORK_PROVIDER
            boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            boolean networkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);

            if (networkEnabled) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1500L, 1f, locationListener);
            }
            if (gpsEnabled) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 1f, locationListener);
            }

            // 3. Minta single fix cepat (Android 11+ getCurrentLocation) agar lokasi asli cepat terkunci di dalam ruangan
            requestImmediateFix();

            if (!gpsEnabled && !networkEnabled && listener != null) {
                listener.onProviderStatusChanged("Aktifkan GPS / Layanan Lokasi HP Anda");
            }
            isRunning = true;
        } catch (SecurityException se) {
            if (listener != null) listener.onProviderStatusChanged("Izin lokasi ditolak");
        } catch (Exception e) {
            if (listener != null) listener.onProviderStatusChanged("Gagal memuat GPS");
        }
    }

    @SuppressLint("MissingPermission")
    public void requestImmediateFix() {
        if (locationManager == null || !hasLocationPermission()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                if (currentLocSignal != null) {
                    currentLocSignal.cancel();
                }
                currentLocSignal = new CancellationSignal();

                if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    locationManager.getCurrentLocation(
                            LocationManager.NETWORK_PROVIDER,
                            currentLocSignal,
                            mainExecutor,
                            location -> {
                                if (location != null) updateLocation(location);
                            }
                    );
                }
                if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    locationManager.getCurrentLocation(
                            LocationManager.GPS_PROVIDER,
                            currentLocSignal,
                            mainExecutor,
                            location -> {
                                if (location != null) updateLocation(location);
                            }
                    );
                }
            } catch (Exception ignored) {}
        } else {
            Location bestLast = getBestLastKnownLocation();
            if (bestLast != null) updateLocation(bestLast);
        }
    }

    @SuppressLint("MissingPermission")
    private Location getBestLastKnownLocation() {
        if (locationManager == null || !hasLocationPermission()) return null;
        Location gpsLoc = null;
        Location netLoc = null;
        Location passiveLoc = null;
        try {
            gpsLoc = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}
        try {
            netLoc = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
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
        if (lastLocation != null) {
            long timeDelta = location.getTime() - lastLocation.getTime();
            boolean isMuchWorse = location.getAccuracy() > lastLocation.getAccuracy() + 35f && timeDelta < 15_000;
            if (isMuchWorse) return;
        }
        lastLocation = location;
        isMock = checkIsMock(location);
        session.saveLastCoordinates(location.getLatitude(), location.getLongitude());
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
        if (currentLocSignal != null) {
            try {
                currentLocSignal.cancel();
            } catch (Exception ignored) {}
            currentLocSignal = null;
        }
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
