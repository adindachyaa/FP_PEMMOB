package com.its.laporlens.utils;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.osmdroid.util.GeoPoint;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mengambil rute jalan kaki real-time dari posisi pengguna ke lokasi laporan via OSRM Public API.
 */
public class RouteHelper {

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static class RouteResult {
        public final List<GeoPoint> points;
        public final double distanceMeters;
        public final double durationMinutes;
        public final boolean fromOsrm;

        public RouteResult(List<GeoPoint> points, double distanceMeters, double durationMinutes, boolean fromOsrm) {
            this.points = points;
            this.distanceMeters = distanceMeters;
            this.durationMinutes = durationMinutes;
            this.fromOsrm = fromOsrm;
        }
    }

    public interface RouteCallback {
        void onRouteReady(RouteResult result);
        void onRouteError(String message);
    }

    public static void fetchWalkingRoute(
            double startLat, double startLng,
            double endLat, double endLng,
            RouteCallback callback
    ) {
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String urlStr = String.format(Locale.US,
                        "https://router.project-osrm.org/route/v1/foot/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson",
                        startLng, startLat, endLng, endLat);
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "LaporLens-ITS/2.0");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(12000);

                if (conn.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }

                    JSONObject root = new JSONObject(sb.toString());
                    JSONArray routes = root.optJSONArray("routes");
                    if (routes != null && routes.length() > 0) {
                        JSONObject route = routes.getJSONObject(0);
                        double dist = route.optDouble("distance", 0.0);
                        double durSec = route.optDouble("duration", 0.0);
                        JSONArray coords = route.getJSONObject("geometry").getJSONArray("coordinates");

                        List<GeoPoint> points = new ArrayList<>();
                        for (int i = 0; i < coords.length(); i++) {
                            JSONArray pair = coords.getJSONArray(i);
                            double lon = pair.getDouble(0);
                            double lat = pair.getDouble(1);
                            points.add(new GeoPoint(lat, lon));
                        }

                        if (!points.isEmpty()) {
                            RouteResult result = new RouteResult(points, dist, Math.max(1.0, durSec / 60.0), true);
                            mainHandler.post(() -> callback.onRouteReady(result));
                            return;
                        }
                    }
                }
                fallbackDirectRoute(startLat, startLng, endLat, endLng, callback);
            } catch (Exception e) {
                fallbackDirectRoute(startLat, startLng, endLat, endLng, callback);
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static void fallbackDirectRoute(
            double startLat, double startLng,
            double endLat, double endLng,
            RouteCallback callback
    ) {
        List<GeoPoint> direct = new ArrayList<>();
        direct.add(new GeoPoint(startLat, startLng));
        direct.add(new GeoPoint(endLat, endLng));

        float[] distArr = new float[1];
        Location.distanceBetween(startLat, startLng, endLat, endLng, distArr);
        double dist = distArr[0];
        double estMin = Math.max(1.0, dist / 80.0); // ~4.8 km/jam jalan kaki

        RouteResult fallback = new RouteResult(direct, dist, estMin, false);
        mainHandler.post(() -> callback.onRouteReady(fallback));
    }
}
