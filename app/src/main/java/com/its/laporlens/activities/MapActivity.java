package com.its.laporlens.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.GpsHelper;
import com.its.laporlens.sensors.SensorSnapshotHelper;
import com.its.laporlens.utils.GeoMathHelper;
import com.its.laporlens.utils.ImageUtils;
import com.its.laporlens.utils.RouteHelper;
import com.its.laporlens.utils.SessionManager;

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;
import org.osmdroid.views.overlay.Polyline;

import java.util.List;
import java.util.Locale;

public class MapActivity extends AppCompatActivity {

    private MapView map;
    private DbHelper db;
    private SessionManager session;
    private GpsHelper gpsHelper;
    private Location currentLocation;
    private Report selectedReport;

    private Marker userLocationMarker;
    private Polyline activeRouteLine;

    private TextView txtMapCount, txtRouteInfo;
    private MaterialCardView cardInfo;
    private ImageView imgMapThumb;
    private TextView txtMapStatus, txtMapCategory, txtMapTitle, txtMapSensor, txtMapDistance;
    private Button btnMapDetail, btnMapRoute;

    private int focusReportId = -1;
    private boolean hasAutoCenteredOnUser = false;

    private final ActivityResultLauncher<String[]> locationPermLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                Boolean fine = results.get(Manifest.permission.ACCESS_FINE_LOCATION);
                Boolean coarse = results.get(Manifest.permission.ACCESS_COARSE_LOCATION);
                if (Boolean.TRUE.equals(fine) || Boolean.TRUE.equals(coarse)) {
                    gpsHelper.start();
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Configuration.getInstance().load(
                getApplicationContext(),
                getApplicationContext().getSharedPreferences("osmdroid_prefs", MODE_PRIVATE)
        );
        Configuration.getInstance().setUserAgentValue(getPackageName());

        setContentView(R.layout.activity_map);

        MaterialToolbar toolbar = findViewById(R.id.toolbarMap);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        db = new DbHelper(this);
        session = new SessionManager(this);

        map = findViewById(R.id.mapView);
        txtMapCount = findViewById(R.id.txtMapCount);
        txtRouteInfo = findViewById(R.id.txtRouteInfo);
        cardInfo = findViewById(R.id.cardInfo);
        imgMapThumb = findViewById(R.id.imgMapThumb);
        txtMapStatus = findViewById(R.id.txtMapStatus);
        txtMapCategory = findViewById(R.id.txtMapCategory);
        txtMapTitle = findViewById(R.id.txtMapTitle);
        txtMapSensor = findViewById(R.id.txtMapSensor);
        txtMapDistance = findViewById(R.id.txtMapDistance);
        btnMapDetail = findViewById(R.id.btnMapDetail);
        btnMapRoute = findViewById(R.id.btnMapRoute);

        findViewById(R.id.btnMapClose).setOnClickListener(v -> {
            cardInfo.setVisibility(View.GONE);
            clearActiveRoute();
        });

        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);

        findViewById(R.id.btnZoomIn).setOnClickListener(v -> map.getController().zoomIn());
        findViewById(R.id.btnZoomOut).setOnClickListener(v -> map.getController().zoomOut());

        // Titik awal: jika dikirim fokus laporan -> fokus ke laporan;
        // jika tidak -> pakai lokasi terakhir pengguna (atau Kampus ITS jika belum pernah dapat GPS)
        double focusLat = session.getLastLat() != 0.0 ? session.getLastLat() : GeoMathHelper.ITS_DEFAULT_LAT;
        double focusLng = session.getLastLng() != 0.0 ? session.getLastLng() : GeoMathHelper.ITS_DEFAULT_LNG;
        double startZoom = 16.5;

        if (getIntent() != null) {
            focusReportId = getIntent().getIntExtra("FOCUS_REPORT_ID", -1);
            if (getIntent().hasExtra("FOCUS_LAT") && getIntent().hasExtra("FOCUS_LNG")) {
                double lat = getIntent().getDoubleExtra("FOCUS_LAT", focusLat);
                double lng = getIntent().getDoubleExtra("FOCUS_LNG", focusLng);
                if (lat != 0.0 || lng != 0.0) {
                    focusLat = lat;
                    focusLng = lng;
                    startZoom = 18.0;
                    hasAutoCenteredOnUser = true; // Jangan override fokus laporan tertentu
                }
            }
        }

        map.getController().setZoom(startZoom);
        map.getController().setCenter(new GeoPoint(focusLat, focusLng));

        gpsHelper = new GpsHelper(this);
        gpsHelper.setListener(new GpsHelper.LocationUpdateListener() {
            @Override
            public void onLocationUpdated(Location location, boolean isMock) {
                if (location == null) return;
                currentLocation = location;
                updateUserMarkerOnMap(location);

                // Otomatis arahkan peta ke lokasi GPS asli pengguna saat pertama kali terkunci!
                if (!hasAutoCenteredOnUser) {
                    hasAutoCenteredOnUser = true;
                    map.getController().setZoom(17.0);
                    map.getController().animateTo(new GeoPoint(location.getLatitude(), location.getLongitude()));
                }

                if (selectedReport != null && cardInfo.getVisibility() == View.VISIBLE) {
                    updateDistanceLabel(selectedReport);
                }
            }

            @Override
            public void onProviderStatusChanged(String statusMessage) {}
        });

        requestLocationPermissionIfNeeded();
        loadReportsOnMap();
    }

    private void updateUserMarkerOnMap(Location location) {
        if (map == null || location == null) return;
        GeoPoint userPoint = new GeoPoint(location.getLatitude(), location.getLongitude());
        if (userLocationMarker == null) {
            userLocationMarker = new Marker(map);
            userLocationMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            userLocationMarker.setTitle("Lokasi Anda Sekarang");
            userLocationMarker.setSnippet(String.format(Locale.US, "Akurasi ±%.0f m", location.getAccuracy()));
            Drawable icon = ContextCompat.getDrawable(this, R.drawable.ic_user_pin);
            if (icon != null) {
                userLocationMarker.setIcon(icon);
            }
            map.getOverlays().add(userLocationMarker);
        }
        userLocationMarker.setPosition(userPoint);
        userLocationMarker.setSnippet(String.format(Locale.US, "Akurasi ±%.0f m", location.getAccuracy()));
        map.invalidate();
    }

    private void requestLocationPermissionIfNeeded() {
        boolean fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!fine && !coarse) {
            locationPermLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (map != null) map.onResume();
        if (gpsHelper != null) gpsHelper.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (map != null) map.onPause();
        if (gpsHelper != null) gpsHelper.stop();
    }

    private void loadReportsOnMap() {
        map.getOverlays().clear();
        userLocationMarker = null;
        activeRouteLine = null;

        List<Report> reports = db.getAllReports();
        int validCount = 0;
        Report focusedReport = null;

        for (Report r : reports) {
            if (r.getLatitude() == 0.0 && r.getLongitude() == 0.0) continue;
            validCount++;

            GeoPoint point = new GeoPoint(r.getLatitude(), r.getLongitude());

            // Marker Laporan
            Marker marker = new Marker(map);
            marker.setPosition(point);
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            marker.setTitle(r.getTitle());
            marker.setSnippet(r.getCategory() + " • " + r.getStatus());

            marker.setOnMarkerClickListener((m, mapView) -> {
                showReportBottomCard(r);
                mapView.getController().animateTo(m.getPosition());
                return true;
            });
            map.getOverlays().add(marker);

            if (focusReportId != -1 && r.getId() == focusReportId) {
                focusedReport = r;
            }
        }

        if (currentLocation != null) {
            updateUserMarkerOnMap(currentLocation);
        }

        txtMapCount.setText(validCount + " Laporan");
        map.invalidate();

        if (focusedReport != null) {
            showReportBottomCard(focusedReport);
            map.getController().animateTo(new GeoPoint(focusedReport.getLatitude(), focusedReport.getLongitude()));
        }
    }

    private void showReportBottomCard(Report r) {
        selectedReport = r;
        cardInfo.setVisibility(View.VISIBLE);

        txtMapTitle.setText(r.getTitle());
        txtMapCategory.setText(r.getCategory());

        String status = r.getStatus() != null ? r.getStatus() : "Menunggu";
        txtMapStatus.setText(status);
        if ("Selesai".equalsIgnoreCase(status)) {
            applyBadge(txtMapStatus, R.color.success, R.color.success_bg);
        } else if ("Diproses".equalsIgnoreCase(status)) {
            applyBadge(txtMapStatus, R.color.warning, R.color.warning_bg);
        } else {
            applyBadge(txtMapStatus, R.color.danger, R.color.danger_bg);
        }

        txtMapSensor.setText(String.format(Locale.US,
                "Cahaya: %.0f Lux (%s)",
                r.getLightLux(),
                r.getLightCondition() != null ? r.getLightCondition() : SensorSnapshotHelper.classifyLight(r.getLightLux())));

        updateDistanceLabel(r);

        imgMapThumb.setImageResource(R.drawable.ic_empty_reports);
        if (r.getPhotoPath() != null && !r.getPhotoPath().isEmpty()) {
            ImageUtils.loadBitmapAsync(r.getPhotoPath(), 180, 180, true, bitmap -> {
                if (bitmap != null && selectedReport != null && selectedReport.getId() == r.getId()) {
                    imgMapThumb.setImageBitmap(bitmap);
                }
            });
        }

        btnMapRoute.setOnClickListener(v -> drawWalkingRouteToReport(r));

        btnMapDetail.setOnClickListener(v -> {
            Intent intent = new Intent(MapActivity.this, DetailReportActivity.class);
            intent.putExtra("REPORT_ID", r.getId());
            startActivity(intent);
        });
    }

    private void drawWalkingRouteToReport(Report target) {
        double startLat;
        double startLng;
        final boolean usingFallbackStart;
        if (currentLocation != null) {
            startLat = currentLocation.getLatitude();
            startLng = currentLocation.getLongitude();
            usingFallbackStart = false;
        } else if (session.getLastLat() != 0.0 || session.getLastLng() != 0.0) {
            startLat = session.getLastLat();
            startLng = session.getLastLng();
            usingFallbackStart = false;
        } else {
            startLat = GeoMathHelper.ITS_DEFAULT_LAT;
            startLng = GeoMathHelper.ITS_DEFAULT_LNG;
            usingFallbackStart = true;
            gpsHelper.requestImmediateFix();
        }

        float[] checkDist = new float[1];
        Location.distanceBetween(startLat, startLng, target.getLatitude(), target.getLongitude(), checkDist);
        if (checkDist[0] < 5f) {
            clearActiveRoute();
            txtRouteInfo.setText("Anda sudah berada tepat di lokasi laporan ini (±" + Math.round(checkDist[0]) + " m)");
            txtRouteInfo.setVisibility(View.VISIBLE);
            applyBadge(txtRouteInfo, R.color.success, R.color.success_bg);
            Toast.makeText(this, "Anda sudah berada di titik lokasi laporan ini!", Toast.LENGTH_SHORT).show();
            return;
        }

        btnMapRoute.setEnabled(false);
        btnMapRoute.setText("Memuat...");

        RouteHelper.fetchWalkingRoute(startLat, startLng, target.getLatitude(), target.getLongitude(),
                new RouteHelper.RouteCallback() {
                    @Override
                    public void onRouteReady(RouteHelper.RouteResult result) {
                        btnMapRoute.setEnabled(true);
                        btnMapRoute.setText("Rute Jalan");

                        clearActiveRoute();

                        activeRouteLine = new Polyline(map);
                        activeRouteLine.setPoints(result.points);
                        activeRouteLine.getOutlinePaint().setColor(Color.parseColor("#0E7490"));
                        activeRouteLine.getOutlinePaint().setStrokeWidth(12f);
                        activeRouteLine.getOutlinePaint().setStrokeCap(android.graphics.Paint.Cap.ROUND);
                        activeRouteLine.getOutlinePaint().setStrokeJoin(android.graphics.Paint.Join.ROUND);
                        map.getOverlays().add(0, activeRouteLine);
                        map.invalidate();

                        String modeTag = result.fromOsrm ? "OSRM" : "Garis Lurus";
                        String originTag = usingFallbackStart ? " dari Pusat ITS" : "";
                        String info = String.format(Locale.US,
                                "Rute Jalan Kaki%s (%s): %s • Estimasi ~%.0f menit",
                                originTag,
                                modeTag,
                                GeoMathHelper.formatDistance((float) result.distanceMeters),
                                result.durationMinutes);
                        txtRouteInfo.setText(info);
                        txtRouteInfo.setVisibility(View.VISIBLE);
                        applyBadge(txtRouteInfo, R.color.accent, R.color.accent_soft);

                        map.post(() -> {
                            try {
                                BoundingBox box = BoundingBox.fromGeoPointsSafe(result.points);
                                map.zoomToBoundingBox(box, true, 140);
                            } catch (Exception ignored) {}
                        });
                    }

                    @Override
                    public void onRouteError(String message) {
                        btnMapRoute.setEnabled(true);
                        btnMapRoute.setText("Rute Jalan");
                        Toast.makeText(MapActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void clearActiveRoute() {
        if (activeRouteLine != null) {
            map.getOverlays().remove(activeRouteLine);
            activeRouteLine = null;
            map.invalidate();
        }
        txtRouteInfo.setVisibility(View.GONE);
    }

    private void updateDistanceLabel(Report r) {
        if (currentLocation != null) {
            Location reportLoc = new Location("report");
            reportLoc.setLatitude(r.getLatitude());
            reportLoc.setLongitude(r.getLongitude());
            float distMeters = currentLocation.distanceTo(reportLoc);
            txtMapDistance.setText("Jarak dari posisi Anda: " + GeoMathHelper.formatDistance(distMeters));
            txtMapDistance.setTextColor(ContextCompat.getColor(this, R.color.success));
        } else {
            txtMapDistance.setText("Jarak: Menunggu sinyal GPS perangkat...");
            txtMapDistance.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_map, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_my_location) {
            gpsHelper.requestImmediateFix();
            if (currentLocation != null) {
                GeoPoint myPoint = new GeoPoint(currentLocation.getLatitude(), currentLocation.getLongitude());
                map.getController().setZoom(17.5);
                map.getController().animateTo(myPoint);
                Toast.makeText(this, "Fokus ke lokasi Anda sekarang", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Sedang mencari sinyal GPS Anda...", Toast.LENGTH_SHORT).show();
            }
            return true;
        } else if (id == R.id.action_map_standard) {
            map.setTileSource(TileSourceFactory.MAPNIK);
            Toast.makeText(this, "Layer: Peta Standar (MAPNIK)", Toast.LENGTH_SHORT).show();
            return true;
        } else if (id == R.id.action_map_topo) {
            map.setTileSource(TileSourceFactory.OpenTopo);
            Toast.makeText(this, "Layer: Peta Topografi (OpenTopo)", Toast.LENGTH_SHORT).show();
            return true;
        } else if (id == R.id.action_map_alt) {
            map.setTileSource(TileSourceFactory.USGS_TOPO);
            Toast.makeText(this, "Layer: Peta Alternatif (USGS Topo)", Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void applyBadge(TextView tv, int textColorRes, int bgColorRes) {
        tv.setTextColor(ContextCompat.getColor(this, textColorRes));
        Drawable bg = ContextCompat.getDrawable(this, R.drawable.bg_badge_rounded);
        if (bg != null) {
            Drawable wrapped = DrawableCompat.wrap(bg.mutate());
            DrawableCompat.setTint(wrapped, ContextCompat.getColor(this, bgColorRes));
            tv.setBackground(wrapped);
        }
    }
}
