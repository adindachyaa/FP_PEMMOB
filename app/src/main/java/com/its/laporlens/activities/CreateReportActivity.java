package com.its.laporlens.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.drawable.DrawableCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.GpsHelper;
import com.its.laporlens.sensors.SensorSnapshotHelper;
import com.its.laporlens.utils.GeoMathHelper;
import com.its.laporlens.utils.GoogleSheetsHelper;
import com.its.laporlens.utils.ImageUtils;
import com.its.laporlens.utils.NotificationHelper;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.VibrationHelper;
import com.its.laporlens.utils.WeatherHelper;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CreateReportActivity extends AppCompatActivity {

    public static final String EXTRA_DRAFT_TITLE = "extra_draft_title";
    public static final String EXTRA_DRAFT_CATEGORY = "extra_draft_category";
    public static final String EXTRA_DRAFT_URGENCY = "extra_draft_urgency";
    public static final String EXTRA_DRAFT_DESC = "extra_draft_desc";

    private static final String[] CATEGORIES = {
            "Listrik & Lampu", "Jalan & Lantai", "Sanitasi", "Furnitur", "Lainnya"
    };
    private static final String[] URGENCIES = {
            "Ringan", "Sedang", "Darurat"
    };

    private static final String STATE_PHOTO_PATH = "state_photo_path";
    private static final String STATE_LOCKED = "state_locked";
    private static final String STATE_LUX = "state_lux";
    private static final String STATE_LAT = "state_lat";
    private static final String STATE_LNG = "state_lng";
    private static final String STATE_ACC = "state_acc";
    private static final String STATE_MOCK = "state_mock";
    private static final String STATE_TIMESTAMP = "state_timestamp";
    private static final String STATE_WEATHER = "state_weather";
    private static final String STATE_WEATHER_SHORT = "state_weather_short";

    private final ExecutorService geocodeExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Sensor UI Views
    private TextView txtSensorModeBadge, txtPermissionHint;
    private TextView txtGpsValue, txtGpsSub, txtGpsBadge;
    private ProgressBar progressLux;
    private TextView txtLightValue, txtLightSub, txtLightBadge;
    private TextView txtWeatherCreate;

    // Photo & Overlay UI
    private View layoutPhotoPlaceholder, layoutLockedOverlay;
    private ImageView imgPreview;
    private TextView txtLockedMetaLine1, txtLockedMetaLine2;
    private Button btnCapture, btnSave;

    // Form UI
    private TextInputEditText editTitle, editAddress, editDesc;
    private Spinner spinnerCategory, spinnerUrgency;

    private SensorSnapshotHelper sensorHelper;
    private GpsHelper gpsHelper;
    private DbHelper db;
    private SessionManager session;

    // Snapshot / Locked Values
    private boolean isSensorLocked = false;
    private double lockedLux = 150.0;
    private double lockedLat = 0.0;
    private double lockedLng = 0.0;
    private double lockedAccuracy = 0.0;
    private boolean lockedIsMock = false;
    private String lockedTimestamp = "";
    private String liveWeatherSummary = "";
    private String liveWeatherShort = "";
    private String lockedWeatherSummary = "";
    private String lockedWeatherShort = "";
    private String currentPhotoPath = null;
    private String pendingPhotoPath = null;
    private boolean pendingCameraAfterPermission = false;
    private boolean hasGeocodedLiveAddress = false;
    private boolean hasFetchedLiveWeather = false;
    private boolean hasWarnedNearbyDuplicate = false;
    private static final double NEARBY_DUPLICATE_RADIUS_METERS = 50.0;

    private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                Boolean fineGranted = results.get(Manifest.permission.ACCESS_FINE_LOCATION);
                Boolean coarseGranted = results.get(Manifest.permission.ACCESS_COARSE_LOCATION);
                Boolean camGranted = results.get(Manifest.permission.CAMERA);

                if (Boolean.TRUE.equals(fineGranted) || Boolean.TRUE.equals(coarseGranted)) {
                    gpsHelper.start();
                    txtPermissionHint.setText("4 Sensor Aktif");
                    txtPermissionHint.setTextColor(ContextCompat.getColor(this, R.color.success));
                } else {
                    txtPermissionHint.setText("Izin Lokasi Ditolak");
                    txtPermissionHint.setTextColor(ContextCompat.getColor(this, R.color.danger));
                }

                if (pendingCameraAfterPermission) {
                    pendingCameraAfterPermission = false;
                    if (Boolean.TRUE.equals(camGranted)) {
                        launchCameraIntent();
                    } else {
                        Toast.makeText(this, "Izin kamera diperlukan untuk mengambil foto bukti", Toast.LENGTH_LONG).show();
                    }
                }
            }
    );

    private final ActivityResultLauncher<Intent> takePictureLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && pendingPhotoPath != null) {
                    File f = new File(pendingPhotoPath);
                    if (f.exists() && f.length() > 0) {
                        currentPhotoPath = pendingPhotoPath;
                        isSensorLocked = true;
                        stampWatermarkAndShowPreview();
                    } else {
                        Toast.makeText(this, "File foto kosong, silakan ulangi", Toast.LENGTH_SHORT).show();
                    }
                } else if (pendingPhotoPath != null) {
                    File unused = new File(pendingPhotoPath);
                    if (unused.exists()) unused.delete();
                }
                pendingPhotoPath = null;
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_create_report);

        db = new DbHelper(this);
        session = new SessionManager(this);

        bindViews();
        setupSpinners();
        setupSensors();

        if (savedInstanceState != null) {
            restoreSavedState(savedInstanceState);
        } else {
            applyChatbotDraftIfPresent();
        }

        findViewById(R.id.btnBackCreate).setOnClickListener(v -> finish());
        findViewById(R.id.btnRefreshGps).setOnClickListener(v -> {
            if (isSensorLocked) {
                Toast.makeText(this, "Sensor sudah terkunci pada foto. Ambil ulang foto untuk memperbarui.", Toast.LENGTH_SHORT).show();
                return;
            }
            txtGpsSub.setText("Memperbarui sinyal GPS...");
            gpsHelper.requestImmediateFix();
            Toast.makeText(this, "Meminta sinyal GPS terbaru...", Toast.LENGTH_SHORT).show();
        });
        btnCapture.setOnClickListener(v -> handleCaptureClick());
        btnSave.setOnClickListener(v -> saveReport());
        findViewById(R.id.cardMic).setOnClickListener(v -> startActivity(new Intent(this, AiChatbotActivity.class)));
        findViewById(R.id.btnMicAssistant).setOnClickListener(v -> startActivity(new Intent(this, AiChatbotActivity.class)));

        requestInitialPermissionsIfNeeded();
    }

    private void applyChatbotDraftIfPresent() {
        Intent intent = getIntent();
        if (intent == null) return;
        String draftTitle = intent.getStringExtra(EXTRA_DRAFT_TITLE);
        String draftCat = intent.getStringExtra(EXTRA_DRAFT_CATEGORY);
        String draftUrg = intent.getStringExtra(EXTRA_DRAFT_URGENCY);
        String draftDesc = intent.getStringExtra(EXTRA_DRAFT_DESC);

        if (draftTitle != null && !draftTitle.trim().isEmpty()) {
            editTitle.setText(draftTitle.trim());
        }
        if (draftCat != null && !draftCat.trim().isEmpty()) {
            setSpinnerSelection(spinnerCategory, draftCat.trim());
        }
        if (draftUrg != null && !draftUrg.trim().isEmpty()) {
            setSpinnerSelection(spinnerUrgency, draftUrg.trim());
        }
        if (draftDesc != null && !draftDesc.trim().isEmpty()) {
            editDesc.setText(draftDesc.trim());
        }
    }

    private void setSpinnerSelection(Spinner spinner, String value) {
        if (spinner.getAdapter() != null) {
            for (int i = 0; i < spinner.getAdapter().getCount(); i++) {
                if (spinner.getItemAtPosition(i).toString().equalsIgnoreCase(value)) {
                    spinner.setSelection(i);
                    break;
                }
            }
        }
    }

    private void bindViews() {
        txtSensorModeBadge = findViewById(R.id.txtSensorModeBadge);
        txtPermissionHint = findViewById(R.id.txtPermissionHint);

        txtGpsValue = findViewById(R.id.txtGpsValue);
        txtGpsSub = findViewById(R.id.txtGpsSub);
        txtGpsBadge = findViewById(R.id.txtGpsBadge);

        txtLightValue = findViewById(R.id.txtLightValue);
        txtLightSub = findViewById(R.id.txtLightSub);
        txtLightBadge = findViewById(R.id.txtLightBadge);
        progressLux = findViewById(R.id.progressLux);

        txtWeatherCreate = findViewById(R.id.txtWeatherCreate);

        layoutPhotoPlaceholder = findViewById(R.id.layoutPhotoPlaceholder);
        layoutLockedOverlay = findViewById(R.id.layoutLockedOverlay);
        imgPreview = findViewById(R.id.imgPreview);
        txtLockedMetaLine1 = findViewById(R.id.txtLockedMetaLine1);
        txtLockedMetaLine2 = findViewById(R.id.txtLockedMetaLine2);

        btnCapture = findViewById(R.id.btnCapture);
        btnSave = findViewById(R.id.btnSave);

        editTitle = findViewById(R.id.editTitle);
        editAddress = findViewById(R.id.editAddress);
        editDesc = findViewById(R.id.editDesc);
        spinnerCategory = findViewById(R.id.spinnerCategory);
        spinnerUrgency = findViewById(R.id.spinnerUrgency);
    }

    private void setupSpinners() {
        ArrayAdapter<String> catAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, CATEGORIES);
        catAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerCategory.setAdapter(catAdapter);

        ArrayAdapter<String> urgAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, URGENCIES);
        urgAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerUrgency.setAdapter(urgAdapter);
        spinnerUrgency.setSelection(1);
    }

    private void setupSensors() {
        sensorHelper = new SensorSnapshotHelper(this);
        sensorHelper.setListener(lux -> {
            if (!isSensorLocked) {
                updateSensorCardsUi(lux);
            }
        });

        gpsHelper = new GpsHelper(this);
        gpsHelper.setListener(new GpsHelper.LocationUpdateListener() {
            @Override
            public void onLocationUpdated(Location location, boolean isMock) {
                if (!isSensorLocked && location != null) {
                    updateGpsCardUi(location.getLatitude(), location.getLongitude(), location.getAccuracy(), isMock);
                    if (!hasGeocodedLiveAddress) {
                        hasGeocodedLiveAddress = true;
                        fetchAddressAsync(location.getLatitude(), location.getLongitude());
                    }
                    if (!hasFetchedLiveWeather) {
                        hasFetchedLiveWeather = true;
                        fetchWeatherAsync(location.getLatitude(), location.getLongitude());
                    }
                    if (!session.isAdmin() && !hasWarnedNearbyDuplicate) {
                        checkNearbyDuplicateForStudent(location.getLatitude(), location.getLongitude());
                    }
                }
            }

            @Override
            public void onProviderStatusChanged(String statusMessage) {
                if (!isSensorLocked && gpsHelper.getLastLocation() == null) {
                    txtGpsSub.setText(statusMessage);
                }
            }
        });

        // Muat cuaca awal memakai koordinat terakhir yang tersimpan agar cepat tampil
        double initLat = session.getLastLat() != 0.0 ? session.getLastLat() : GeoMathHelper.ITS_DEFAULT_LAT;
        double initLng = session.getLastLng() != 0.0 ? session.getLastLng() : GeoMathHelper.ITS_DEFAULT_LNG;
        fetchWeatherAsync(initLat, initLng);
    }

    /**
     * Role Mahasiswa: Saat ada laporan aktif di radius dekat (<50m), aktifkan getar + notifikasi
     * + dialog peringatan agar tidak membuat laporan duplikat.
     */
    private void checkNearbyDuplicateForStudent(double lat, double lng) {
        DbHelper.NearbyMatch match = db.findNearestOpenReport(lat, lng, NEARBY_DUPLICATE_RADIUS_METERS, -1);
        if (match == null || match.report == null) return;

        hasWarnedNearbyDuplicate = true;
        VibrationHelper.vibrateWarning(this);
        NotificationHelper.showNearbyDuplicateNotification(
                this,
                match.report.getId(),
                match.report.getTitle(),
                match.distanceMeters
        );

        String message = String.format(Locale.US,
                "Ditemukan laporan aktif \"%s\" (Kategori: %s, Status: %s) berjarak sekitar %.0f meter dari posisi Anda.\n\n" +
                        "Periksa terlebih dahulu agar tidak terjadi laporan duplikat.",
                match.report.getTitle(),
                match.report.getCategory(),
                match.report.getStatus(),
                match.distanceMeters);

        new AlertDialog.Builder(this)
                .setTitle("Laporan Serupa di Dekat Anda!")
                .setMessage(message)
                .setPositiveButton("Lihat Laporan", (dialog, which) -> {
                    Intent i = new Intent(CreateReportActivity.this, DetailReportActivity.class);
                    i.putExtra("REPORT_ID", match.report.getId());
                    startActivity(i);
                })
                .setNegativeButton("Tetap Lapor Baru", null)
                .show();
    }

    private void fetchWeatherAsync(double lat, double lng) {
        WeatherHelper.fetchCurrentWeather(lat, lng, new WeatherHelper.WeatherCallback() {
            @Override
            public void onWeatherLoaded(WeatherHelper.WeatherInfo info) {
                liveWeatherSummary = info.summary;
                liveWeatherShort = info.shortLabel;
                if (!isSensorLocked) {
                    txtWeatherCreate.setText("Cuaca Live: " + info.summary);
                }
            }

            @Override
            public void onWeatherError(String message) {
                if (!isSensorLocked && liveWeatherSummary.isEmpty()) {
                    txtWeatherCreate.setText("Cuaca: " + message);
                }
            }
        });
    }

    private void requestInitialPermissionsIfNeeded() {
        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean hasCam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;

        if (!hasFine || !hasCam) {
            permissionLauncher.launch(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.CAMERA
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        sensorHelper.start();
        gpsHelper.start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        sensorHelper.stop();
        gpsHelper.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        geocodeExecutor.shutdownNow();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_PHOTO_PATH, currentPhotoPath != null ? currentPhotoPath : pendingPhotoPath);
        outState.putBoolean(STATE_LOCKED, isSensorLocked);
        outState.putDouble(STATE_LUX, lockedLux);
        outState.putDouble(STATE_LAT, lockedLat);
        outState.putDouble(STATE_LNG, lockedLng);
        outState.putDouble(STATE_ACC, lockedAccuracy);
        outState.putBoolean(STATE_MOCK, lockedIsMock);
        outState.putString(STATE_TIMESTAMP, lockedTimestamp);
        outState.putString(STATE_WEATHER, lockedWeatherSummary);
        outState.putString(STATE_WEATHER_SHORT, lockedWeatherShort);
    }

    private void restoreSavedState(Bundle s) {
        currentPhotoPath = s.getString(STATE_PHOTO_PATH);
        isSensorLocked = s.getBoolean(STATE_LOCKED, false);
        lockedLux = s.getDouble(STATE_LUX, 150.0);
        lockedLat = s.getDouble(STATE_LAT, 0.0);
        lockedLng = s.getDouble(STATE_LNG, 0.0);
        lockedAccuracy = s.getDouble(STATE_ACC, 0.0);
        lockedIsMock = s.getBoolean(STATE_MOCK, false);
        lockedTimestamp = s.getString(STATE_TIMESTAMP, "");
        lockedWeatherSummary = s.getString(STATE_WEATHER, "");
        lockedWeatherShort = s.getString(STATE_WEATHER_SHORT, "");

        if (isSensorLocked && currentPhotoPath != null) {
            showCapturedPhotoAndLockedSummary();
        }
    }

    private void updateSensorCardsUi(double lux) {
        // Interactive Light Meter
        String lightCat = SensorSnapshotHelper.classifyLight(lux);
        txtLightValue.setText(String.format(Locale.US, "%.0f Lux", lux));
        txtLightBadge.setText(lightCat);
        progressLux.setProgress((int) Math.max(0, Math.min(1000, Math.round(lux))));

        if (!sensorHelper.hasLightSensor()) {
            applyBadge(txtLightBadge, R.color.primary, R.color.primary_soft);
            txtLightSub.setText("Sensor cahaya fallback");
            txtLightSub.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
        } else if (lux < 30.0) {
            applyBadge(txtLightBadge, R.color.danger, R.color.danger_bg);
            txtLightSub.setText("Peringatan: < 30 Lux!");
            txtLightSub.setTextColor(ContextCompat.getColor(this, R.color.danger));
        } else if (lux < 50.0) {
            applyBadge(txtLightBadge, R.color.warning, R.color.warning_bg);
            txtLightSub.setText("Cahaya agak redup");
            txtLightSub.setTextColor(ContextCompat.getColor(this, R.color.warning));
        } else {
            applyBadge(txtLightBadge, R.color.success, R.color.success_bg);
            txtLightSub.setText("Pencahayaan memadai");
            txtLightSub.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
        }
    }

    private void updateGpsCardUi(double lat, double lng, double accuracy, boolean isMock) {
        txtGpsValue.setText(String.format(Locale.US, "%.5f, %.5f", lat, lng));
        txtGpsSub.setText(String.format(Locale.US, "Akurasi ±%.1f m", accuracy));
        if (isMock) {
            txtGpsBadge.setText("MOCK!");
            applyBadge(txtGpsBadge, R.color.danger, R.color.danger_bg);
        } else {
            txtGpsBadge.setText("Asli");
            applyBadge(txtGpsBadge, R.color.success, R.color.success_bg);
        }
    }

    private void handleCaptureClick() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            pendingCameraAfterPermission = true;
            permissionLauncher.launch(new String[]{
                    Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            });
            return;
        }
        launchCameraIntent();
    }

    private void launchCameraIntent() {
        // Kunci sensor + cuaca + timestamp SEBELUM kamera memicu onPause()
        lockedLux = sensorHelper.getLux();
        lockedWeatherSummary = liveWeatherSummary;
        lockedWeatherShort = liveWeatherShort;
        lockedTimestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());

        Location loc = gpsHelper.getLastLocation();
        if (loc != null) {
            lockedLat = loc.getLatitude();
            lockedLng = loc.getLongitude();
            lockedAccuracy = loc.getAccuracy();
            lockedIsMock = gpsHelper.isMock();
        } else if (session.getLastLat() != 0.0 || session.getLastLng() != 0.0) {
            lockedLat = session.getLastLat();
            lockedLng = session.getLastLng();
            lockedAccuracy = 30.0;
            lockedIsMock = false;
            Toast.makeText(this, "Memakai lokasi terakhir perangkat Anda", Toast.LENGTH_SHORT).show();
        } else {
            lockedLat = GeoMathHelper.ITS_DEFAULT_LAT;
            lockedLng = GeoMathHelper.ITS_DEFAULT_LNG;
            lockedAccuracy = 35.0;
            lockedIsMock = false;
            Toast.makeText(this, "GPS belum terkunci — memakai titik fallback ITS", Toast.LENGTH_SHORT).show();
        }
        fetchAddressAsync(lockedLat, lockedLng);

        try {
            File photoFile = createImageFile();
            Intent camIntent = new Intent(this, CameraCaptureActivity.class);
            camIntent.putExtra(CameraCaptureActivity.EXTRA_OUTPUT_PATH, photoFile.getAbsolutePath());
            takePictureLauncher.launch(camIntent);
        } catch (IOException ex) {
            Toast.makeText(this, "Gagal menyiapkan file penyimpanan foto: " + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private File createImageFile() throws IOException {
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (storageDir != null && !storageDir.exists()) {
            storageDir.mkdirs();
        }
        File image = File.createTempFile("LAPORLENS_" + timeStamp + "_", ".jpg", storageDir);
        pendingPhotoPath = image.getAbsolutePath();
        return image;
    }

    private void stampWatermarkAndShowPreview() {
        Toast.makeText(this, "Memasang Watermark Forensik Sensor...", Toast.LENGTH_SHORT).show();
        ImageUtils.stampForensicWatermark(
                currentPhotoPath,
                lockedTimestamp,
                lockedLat,
                lockedLng,
                lockedAccuracy,
                lockedIsMock,
                lockedLux,
                lockedWeatherShort,
                success -> {
                    showCapturedPhotoAndLockedSummary();
                    if (success) {
                        Toast.makeText(CreateReportActivity.this, "Foto & Watermark Forensik terkunci ✓", Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    private void showCapturedPhotoAndLockedSummary() {
        layoutPhotoPlaceholder.setVisibility(View.GONE);
        imgPreview.setVisibility(View.VISIBLE);
        layoutLockedOverlay.setVisibility(View.VISIBLE);

        txtSensorModeBadge.setText("TERKUNCI");
        btnCapture.setText("Ambil Ulang Foto & Kunci Ulang Sensor");

        updateSensorCardsUi(lockedLux);
        updateGpsCardUi(lockedLat, lockedLng, lockedAccuracy, lockedIsMock);
        if (lockedWeatherSummary != null && !lockedWeatherSummary.isEmpty()) {
            txtWeatherCreate.setText("Cuaca Terkunci: " + lockedWeatherSummary);
        }

        txtLockedMetaLine1.setText("WATERMARK FORENSIK TERPASANG ✓ • "
                + String.format(Locale.US, "%.0f Lux (%s)",
                lockedLux, SensorSnapshotHelper.classifyLight(lockedLux)));

        txtLockedMetaLine2.setText(String.format(Locale.US,
                "GPS %.5f, %.5f (±%.0fm %s) • %s",
                lockedLat, lockedLng, lockedAccuracy,
                lockedIsMock ? "MOCK" : "Asli", lockedTimestamp));

        ImageUtils.loadBitmapAsync(currentPhotoPath, 960, 640, false, bitmap -> {
            if (bitmap != null) {
                imgPreview.setImageBitmap(bitmap);
            }
        });
    }

    private void fetchAddressAsync(double lat, double lon) {
        geocodeExecutor.execute(() -> {
            String resolved = String.format(Locale.US, "Lokasi (%.5f, %.5f)", lat, lon);
            try {
                if (Geocoder.isPresent()) {
                    Geocoder geocoder = new Geocoder(getApplicationContext(), new Locale("id", "ID"));
                    @SuppressWarnings("deprecation")
                    List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);
                    if (addresses != null && !addresses.isEmpty() && addresses.get(0).getAddressLine(0) != null) {
                        resolved = addresses.get(0).getAddressLine(0);
                    }
                }
            } catch (Exception ignored) {}
            final String finalAddr = resolved;
            mainHandler.post(() -> {
                if (editAddress != null) {
                    String current = editAddress.getText() != null ? editAddress.getText().toString().trim() : "";
                    if (current.isEmpty() || current.startsWith("Lokasi (")) {
                        editAddress.setText(finalAddr);
                    }
                }
            });
        });
    }

    private void saveReport() {
        if (currentPhotoPath == null || !new File(currentPhotoPath).exists()) {
            Toast.makeText(this, "Silakan kunci sensor & ambil foto bukti terlebih dahulu", Toast.LENGTH_SHORT).show();
            return;
        }

        String title = editTitle.getText() != null ? editTitle.getText().toString().trim() : "";
        if (title.isEmpty()) {
            editTitle.setError("Judul laporan wajib diisi");
            editTitle.requestFocus();
            return;
        }

        String desc = editDesc.getText() != null ? editDesc.getText().toString().trim() : "";
        if (desc.isEmpty()) {
            editDesc.setError("Deskripsi laporan wajib diisi");
            editDesc.requestFocus();
            return;
        }

        String address = editAddress.getText() != null ? editAddress.getText().toString().trim() : "";
        if (address.isEmpty()) {
            address = String.format(Locale.US, "Lokasi (%.5f, %.5f)", lockedLat, lockedLng);
        }

        Report report = new Report();
        report.setReporterNrp(session.getNrp());
        report.setReporterName(session.getNama());
        report.setTitle(title);
        report.setCategory(spinnerCategory.getSelectedItem() != null ? spinnerCategory.getSelectedItem().toString() : "Lainnya");
        report.setUrgency(spinnerUrgency.getSelectedItem() != null ? spinnerUrgency.getSelectedItem().toString() : "Sedang");
        report.setDescription(desc);
        report.setStatus("Menunggu");
        report.setFollowUpNote("");
        report.setPhotoPath(currentPhotoPath);
        report.setLatitude(lockedLat);
        report.setLongitude(lockedLng);
        report.setGpsAccuracy(lockedAccuracy);
        report.setMockLocation(lockedIsMock);
        report.setAddress(address);
        report.setAzimuth(0.0);
        report.setPitch(0.0);
        report.setRoll(0.0);
        report.setLightLux(lockedLux);
        report.setLightCondition(SensorSnapshotHelper.classifyLight(lockedLux));
        report.setStable(true);
        report.setAiConsistencyNote("");
        report.setWeatherInfo(lockedWeatherSummary != null ? lockedWeatherSummary : liveWeatherSummary);
        report.setSynced(false);
        report.setCreatedAt(lockedTimestamp != null && !lockedTimestamp.isEmpty()
                ? lockedTimestamp
                : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));

        long rowId = db.insertReport(report);
        if (rowId > 0) {
            report.setId((int) rowId);
            if (session.isAdmin()) {
                if (db.hasNearbyNeighborReport(report, NEARBY_DUPLICATE_RADIUS_METERS)) {
                    VibrationHelper.vibrateDoubleCluster(this);
                } else {
                    VibrationHelper.vibrateSingleIncoming(this);
                }
            }
            String sheetsUrl = session.getSheetsWebhookUrl();
            if (sheetsUrl != null && !sheetsUrl.trim().isEmpty()) {
                // Auto-sync ke Google Sheets di background tanpa menghambat UI
                final DbHelper bgDb = db;
                GoogleSheetsHelper.syncSingleReport(sheetsUrl, report, new GoogleSheetsHelper.SyncCallback() {
                    @Override public void onSuccess(String message) {
                        bgDb.markReportSynced(report.getId(), true);
                    }
                    @Override public void onError(String error) {}
                });
                Toast.makeText(this, "Laporan disimpan & dikirim ke Google Sheets!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Laporan terverifikasi sensor berhasil disimpan!", Toast.LENGTH_SHORT).show();
            }
            finish();
        } else {
            Toast.makeText(this, "Gagal menyimpan laporan ke database", Toast.LENGTH_LONG).show();
        }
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
