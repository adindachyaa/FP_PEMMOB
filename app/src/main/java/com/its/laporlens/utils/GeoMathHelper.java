package com.its.laporlens.utils;

import org.osmdroid.util.GeoPoint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class GeoMathHelper {

    public static final double ITS_DEFAULT_LAT = -7.2820;
    public static final double ITS_DEFAULT_LNG = 112.7949;

    /**
     * Menghitung koordinat Polygon Kerucut Arah Pandang (FOV Cone) sepanjang distanceMeters
     * dengan sudut buka fovDegrees (±fovDegrees/2 dari azimuth laporan).
     */
    public static List<GeoPoint> calculateFOVPolygon(
            double lat, double lon, double azimuth, double distanceMeters, double fovDegrees
    ) {
        List<GeoPoint> points = new ArrayList<>();
        points.add(new GeoPoint(lat, lon)); // apex (titik kamera)

        double earthRadius = 6378137.0;
        double startAngle = azimuth - (fovDegrees / 2.0);
        double endAngle = azimuth + (fovDegrees / 2.0);

        int steps = 12;
        double stepAngle = (endAngle - startAngle) / steps;

        double latRad = Math.toRadians(lat);
        double lonRad = Math.toRadians(lon);
        double dByR = distanceMeters / earthRadius;
        double sinLat = Math.sin(latRad);
        double cosLat = Math.cos(latRad);
        double sinD = Math.sin(dByR);
        double cosD = Math.cos(dByR);

        for (int i = 0; i <= steps; i++) {
            double angleDeg = startAngle + (i * stepAngle);
            double angleRad = Math.toRadians(angleDeg);

            double newLatRad = Math.asin(sinLat * cosD + cosLat * sinD * Math.cos(angleRad));
            double newLonRad = lonRad + Math.atan2(
                    Math.sin(angleRad) * sinD * cosLat,
                    cosD - sinLat * Math.sin(newLatRad)
            );

            points.add(new GeoPoint(Math.toDegrees(newLatRad), Math.toDegrees(newLonRad)));
        }
        points.add(new GeoPoint(lat, lon)); // tutup polygon
        return points;
    }

    public static String formatDistance(float meters) {
        if (meters < 1000f) {
            return String.format(Locale.US, "%.0f m", meters);
        } else {
            return String.format(Locale.US, "%.2f km", meters / 1000f);
        }
    }
}
