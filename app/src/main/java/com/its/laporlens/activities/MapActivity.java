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

import org.osmdroid.config.Configuration;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;

import java.util.List;
import java.util.Locale;

public class MapActivity extends AppCompatActivity {

    private MapView map;
    private DbHelper db;
    private GpsHelper gpsHelper;
    private Location currentLocation;
    private Report selectedReport;

    private TextView txtMapCount;
    private MaterialCardView cardInfo;
    private ImageView imgMapThumb;
    private TextView txtMapStatus, txtMapCategory, txtMapTitle, txtMapSensor, txtMapDistance;
    private Button btnMapDetail;

    private int focusReportId = -1;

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
        map = findViewById(R.id.mapView);
        txtMapCount = findViewById(R.id.txtMapCount);
        cardInfo = findViewById(R.id.cardInfo);
        imgMapThumb = findViewById(R.id.imgMapThumb);
        txtMapStatus = findViewById(R.id.txtMapStatus);
        txtMapCategory = findViewById(R.id.txtMapCategory);
        txtMapTitle = findViewById(R.id.txtMapTitle);
        txtMapSensor = findViewById(R.id.txtMapSensor);
        txtMapDistance = findViewById(R.id.txtMapDistance);
        btnMapDetail = findViewById(R.id.btnMapDetail);

        findViewById(R.id.btnMapClose).setOnClickListener(v -> cardInfo.setVisibility(View.GONE));

        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);

        // Default fokus Kampus ITS Surabaya (-7.2820, 112.7949, zoom 16.5)
        double focusLat = GeoMathHelper.ITS_DEFAULT_LAT;
        double focusLng = GeoMathHelper.ITS_DEFAULT_LNG;
        double startZoom = 16.5;

        if (getIntent() != null) {
            focusReportId = getIntent().getIntExtra("FOCUS_REPORT_ID", -1);
            if (getIntent().hasExtra("FOCUS_LAT") && getIntent().hasExtra("FOCUS_LNG")) {
                double lat = getIntent().getDoubleExtra("FOCUS_LAT", GeoMathHelper.ITS_DEFAULT_LAT);
                double lng = getIntent().getDoubleExtra("FOCUS_LNG", GeoMathHelper.ITS_DEFAULT_LNG);
                if (lat != 0.0 || lng != 0.0) {
                    focusLat = lat;
                    focusLng = lng;
                    startZoom = 18.0;
                }
            }
        }

        map.getController().setZoom(startZoom);
        map.getController().setCenter(new GeoPoint(focusLat, focusLng));

        gpsHelper = new GpsHelper(this);
        gpsHelper.setListener(new GpsHelper.LocationUpdateListener() {
            @Override
            public void onLocationUpdated(Location location, boolean isMock) {
                currentLocation = location;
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
        List<Report> reports = db.getAllReports();
        int validCount = 0;
        Report focusedReport = null;

        for (Report r : reports) {
            if (r.getLatitude() == 0.0 && r.getLongitude() == 0.0) continue;
            validCount++;

            GeoPoint point = new GeoPoint(r.getLatitude(), r.getLongitude());

            // 1. Gambar Polygon Kerucut Arah Pandang (FOV Cone): 40m, sudut buka ±25° (50°)
            List<GeoPoint> conePoints = GeoMathHelper.calculateFOVPolygon(
                    r.getLatitude(), r.getLongitude(), r.getAzimuth(), 40.0, 50.0
            );
            Polygon cone = new Polygon(map);
            cone.setPoints(conePoints);
            cone.getFillPaint().setColor(Color.parseColor("#402B4C7E"));
            cone.getOutlinePaint().setColor(Color.parseColor("#2B4C7E"));
            cone.getOutlinePaint().setStrokeWidth(2.5f);
            cone.setTitle("Arah Bidik: " + String.format(Locale.US, "%.0f°", r.getAzimuth()));
            map.getOverlays().add(cone);

            // 2. Gambar Marker Laporan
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
                "Arah: %.0f° (%s) • %.0f Lux (%s)",
                r.getAzimuth(),
                SensorSnapshotHelper.getCompassShort(r.getAzimuth()),
                r.getLightLux(),
                r.getLightCondition() != null ? r.getLightCondition() : SensorSnapshotHelper.classifyLight(r.getLightLux())));

        updateDistanceLabel(r);

        // Mini Thumbnail Async
        imgMapThumb.setImageResource(R.drawable.ic_empty_reports);
        if (r.getPhotoPath() != null && !r.getPhotoPath().isEmpty()) {
            ImageUtils.loadBitmapAsync(r.getPhotoPath(), 180, 180, true, bitmap -> {
                if (bitmap != null && selectedReport != null && selectedReport.getId() == r.getId()) {
                    imgMapThumb.setImageBitmap(bitmap);
                }
            });
        }

        btnMapDetail.setOnClickListener(v -> {
            Intent intent = new Intent(MapActivity.this, DetailReportActivity.class);
            intent.putExtra("REPORT_ID", r.getId());
            startActivity(intent);
        });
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
            if (currentLocation != null) {
                GeoPoint myPoint = new GeoPoint(currentLocation.getLatitude(), currentLocation.getLongitude());
                map.getController().setZoom(17.5);
                map.getController().animateTo(myPoint);
                Toast.makeText(this, "Fokus ke lokasi Anda sekarang", Toast.LENGTH_SHORT).show();
            } else {
                map.getController().setZoom(16.5);
                map.getController().animateTo(new GeoPoint(GeoMathHelper.ITS_DEFAULT_LAT, GeoMathHelper.ITS_DEFAULT_LNG));
                Toast.makeText(this, "GPS belum terkunci — fokus ke Kampus ITS", Toast.LENGTH_SHORT).show();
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
