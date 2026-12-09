package com.its.laporlens.utils;

import android.content.Context;
import android.content.SharedPreferences;

public class SessionManager {
    private static final String PREF_NAME = "LaporLensPrefs";
    private static final String KEY_IS_LOGGED_IN = "is_logged_in";
    private static final String KEY_NRP = "nrp";
    private static final String KEY_NAMA = "nama";
    private static final String KEY_DEPARTEMEN = "departemen";
    private static final String KEY_ROLE = "role";
    private static final String KEY_LAST_CATEGORY_FILTER = "last_category_filter";
    private static final String KEY_AUTO_DARK_MODE = "auto_dark_mode";
    private static final String KEY_SHEETS_URL = "sheets_webhook_url";
    // Tempel URL Web App Apps Script (.../exec) di sini jika ingin semua HP langsung tersambung otomatis
    public static final String DEFAULT_SHEETS_URL = "https://script.google.com/macros/s/AKfycbwCEWP1m0L-hSNpi7VhFRw767LyN7xnNdlIb5WZXxCbaZEiIH9I7BoCaOyM9cFLZXDf/exec";
    private static final String KEY_LAST_LAT = "last_known_lat";
    private static final String KEY_LAST_LNG = "last_known_lng";

    private final SharedPreferences pref;
    private final SharedPreferences.Editor editor;

    public SessionManager(Context context) {
        pref = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        editor = pref.edit();
    }

    public void createLoginSession(String nrp, String nama, String departemen) {
        createLoginSession(nrp, nama, departemen, "mahasiswa");
    }

    public void createLoginSession(String nrp, String nama, String departemen, String role) {
        editor.putBoolean(KEY_IS_LOGGED_IN, true);
        editor.putString(KEY_NRP, nrp != null ? nrp : "");
        editor.putString(KEY_NAMA, nama != null ? nama : "Mahasiswa ITS");
        editor.putString(KEY_DEPARTEMEN, departemen != null ? departemen : "ITS Surabaya");
        editor.putString(KEY_ROLE, role != null && !role.trim().isEmpty() ? role.trim() : "mahasiswa");
        editor.apply();
    }

    public boolean isLoggedIn() {
        return pref.getBoolean(KEY_IS_LOGGED_IN, false);
    }

    public void logoutUser() {
        boolean autoDark = isAutoDarkMode();
        String sheetsUrl = getSheetsWebhookUrl();
        editor.clear();
        editor.putBoolean(KEY_AUTO_DARK_MODE, autoDark);
        editor.putString(KEY_SHEETS_URL, sheetsUrl);
        editor.apply();
    }

    public String getNrp() { return pref.getString(KEY_NRP, ""); }
    public String getNama() { return pref.getString(KEY_NAMA, "Mahasiswa ITS"); }
    public String getDepartemen() { return pref.getString(KEY_DEPARTEMEN, "ITS Surabaya"); }
    public String getRole() { return pref.getString(KEY_ROLE, "mahasiswa"); }
    public boolean isAdmin() { return "admin".equalsIgnoreCase(getRole()); }

    public void setLastCategoryFilter(String category) {
        editor.putString(KEY_LAST_CATEGORY_FILTER, category != null ? category : "Semua");
        editor.apply();
    }

    public String getLastCategoryFilter() {
        return pref.getString(KEY_LAST_CATEGORY_FILTER, "Semua");
    }

    public void setAutoDarkMode(boolean enabled) {
        editor.putBoolean(KEY_AUTO_DARK_MODE, enabled);
        editor.apply();
    }

    public boolean isAutoDarkMode() {
        return pref.getBoolean(KEY_AUTO_DARK_MODE, false);
    }

    public void setSheetsWebhookUrl(String url) {
        editor.putString(KEY_SHEETS_URL, url != null ? url.trim() : "");
        editor.apply();
    }

    public String getSheetsWebhookUrl() {
        String saved = pref.getString(KEY_SHEETS_URL, "");
        if (saved != null && !saved.trim().isEmpty()) {
            return saved.trim();
        }
        return DEFAULT_SHEETS_URL;
    }

    public void saveLastCoordinates(double lat, double lng) {
        if (lat == 0.0 && lng == 0.0) return;
        editor.putString(KEY_LAST_LAT, String.valueOf(lat));
        editor.putString(KEY_LAST_LNG, String.valueOf(lng));
        editor.apply();
    }

    public double getLastLat() {
        try {
            return Double.parseDouble(pref.getString(KEY_LAST_LAT, "0"));
        } catch (Exception e) {
            return 0.0;
        }
    }

    public double getLastLng() {
        try {
            return Double.parseDouble(pref.getString(KEY_LAST_LNG, "0"));
        } catch (Exception e) {
            return 0.0;
        }
    }
}
