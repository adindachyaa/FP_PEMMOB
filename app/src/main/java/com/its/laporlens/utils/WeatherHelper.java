package com.its.laporlens.utils;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mengambil data cuaca real-time berdasarkan koordinat GPS via Open-Meteo Public API (Gratis, tanpa API key).
 */
public class WeatherHelper {

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static class WeatherInfo {
        public final double tempC;
        public final int humidity;
        public final double windKmh;
        public final int weatherCode;
        public final String condition;
        public final String summary;
        public final String shortLabel;

        public WeatherInfo(double tempC, int humidity, double windKmh, int weatherCode, String condition) {
            this.tempC = tempC;
            this.humidity = humidity;
            this.windKmh = windKmh;
            this.weatherCode = weatherCode;
            this.condition = condition;
            this.shortLabel = String.format(Locale.US, "%.0f°C • %s", tempC, condition);
            this.summary = String.format(Locale.US, "%s • %.1f°C • Kelembapan %d%% • Angin %.0f km/j",
                    condition, tempC, humidity, windKmh);
        }
    }

    public interface WeatherCallback {
        void onWeatherLoaded(WeatherInfo info);
        void onWeatherError(String message);
    }

    public static void fetchCurrentWeather(double lat, double lng, WeatherCallback callback) {
        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String urlStr = String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m&timezone=auto",
                        lat, lng);
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                int code = conn.getResponseCode();
                if (code == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }

                    JSONObject root = new JSONObject(sb.toString());
                    JSONObject current = root.getJSONObject("current");
                    double temp = current.optDouble("temperature_2m", 29.0);
                    int humidity = current.optInt("relative_humidity_2m", 70);
                    int wmo = current.optInt("weather_code", 1);
                    double wind = current.optDouble("wind_speed_10m", 8.0);

                    WeatherInfo info = new WeatherInfo(temp, humidity, wind, wmo, decodeWmoCode(wmo));
                    mainHandler.post(() -> callback.onWeatherLoaded(info));
                } else {
                    mainHandler.post(() -> callback.onWeatherError("Cuaca tidak tersedia (HTTP " + code + ")"));
                }
            } catch (Exception e) {
                mainHandler.post(() -> callback.onWeatherError("Cuaca offline"));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static String decodeWmoCode(int code) {
        if (code == 0) return "Cerah";
        if (code == 1 || code == 2) return "Cerah Berawan";
        if (code == 3) return "Berawan";
        if (code == 45 || code == 48) return "Berkabut";
        if (code >= 51 && code <= 57) return "Gerimis";
        if (code >= 61 && code <= 65) return "Hujan";
        if (code >= 80 && code <= 82) return "Hujan Deras";
        if (code >= 95) return "Badai Petir";
        return "Berawan";
    }
}
