package com.its.laporlens.utils;

import java.util.Locale;

public class GeoMathHelper {

    public static final double ITS_DEFAULT_LAT = -7.2820;
    public static final double ITS_DEFAULT_LNG = 112.7949;

    public static String formatDistance(float meters) {
        if (meters < 1000f) {
            return String.format(Locale.US, "%.0f m", meters);
        } else {
            return String.format(Locale.US, "%.2f km", meters / 1000f);
        }
    }
}
