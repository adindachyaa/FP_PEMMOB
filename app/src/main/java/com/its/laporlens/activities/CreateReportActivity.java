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
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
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
import com.its.laporlens.utils.ImageUtils;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.UiAnimHelper;
import com.its.laporlens.utils.VibrationHelper;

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

    private final ExecutorService geocodeExecutor = Executors.newSingleThreadExecutor();
    private static final float DUPLICATE_RADIUS_METERS = 10f;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Sensor UI Views
    private TextView txtSensorModeBadge, txtPermissionHint;
    private TextView txtGpsValue, txtGpsSub, txtGpsBadge;
    private TextView txtLightValue, txtLightSub, txtLightBadge;

    // Photo & Overlay UI
    private View layoutPhotoPlaceholder, layoutLockedOverlay;
    private View cardDuplicateWarning;
    private TextView txtDuplicateInfo;
    private Button btnViewDuplicate;
    private int alertedDuplicateReportId = -1;
    private boolean duplicateDismissed = false;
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
    private String currentPhotoPath = null;
    private String pendingPhotoPath = null;
    private boolean pendingCameraAfterPermission = false;
    private boolean hasGeocodedLiveAddress = false;

    private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                Boolean fineGranted = results.get(Manifest.permission.ACCESS_FINE_LOCATION);
                Boolean coarseGranted = results.get(Manifest.permission.ACCESS_COARSE_LOCATION);
                Boolean camGranted = results.get(Manifest.permission.CAMERA);

                if (Boolean.TRUE.equals(fineGranted) || Boolean.TRUE.equals(coarseGranted)) {
                    gpsHelper.start();
                    txtPermissionHint.setText("Sensor Aktif");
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
                        showCapturedPhotoAndLockedSummary();
                        Toast.makeText(this, "Foto & sensor berhasil dikunci!", Toast.LENGTH_SHORT).show();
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
            applyAiDraftIfPresent();
        }

        findViewById(R.id.btnBackCreate).setOnClickListener(v -> finish());
        btnCapture.setOnClickListener(v -> handleCaptureClick());
        btnSave.setOnClickListener(v -> saveReport());

        findViewById(R.id.cardMic).setOnClickListener(v -> startActivity(new Intent(this, AiChatbotActivity.class)));
        findViewById(R.id.btnMicAssistant).setOnClickListener(v -> startActivity(new Intent(this, AiChatbotActivity.class)));
        findViewById(R.id.btnAiChatCreateFab).setOnClickListener(v -> startActivity(new Intent(this, AiChatbotActivity.class)));

        if (!isSensorLocked) {
            UiAnimHelper.startPulse(txtSensorModeBadge);
        }

        requestInitialPermissionsIfNeeded();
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

        layoutPhotoPlaceholder = findViewById(R.id.layoutPhotoPlaceholder);
        layoutLockedOverlay = findViewById(R.id.layoutLockedOverlay);
        cardDuplicateWarning = findViewById(R.id.cardDuplicateWarning);
        txtDuplicateInfo = findViewById(R.id.txtDuplicateInfo);
        btnViewDuplicate = findViewById(R.id.btnViewDuplicate);
        findViewById(R.id.btnDismissDuplicate).setOnClickListener(v -> {
            duplicateDismissed = true;
            cardDuplicateWarning.setVisibility(View.GONE);
        });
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
        spinnerUrgency.setSelection(1); // Default Sedang
    }

    private void applyAiDraftIfPresent() {
        Intent intent = getIntent();
        if (intent == null) return;
        String draftTitle = intent.getStringExtra(EXTRA_DRAFT_TITLE);
        String draftCat = intent.getStringExtra(EXTRA_DRAFT_CATEGORY);
        String draftUrg = intent.getStringExtra(EXTRA_DRAFT_URGENCY);
        String draftDesc = intent.getStringExtra(EXTRA_DRAFT_DESC);

        boolean applied = false;
        if (draftTitle != null && !draftTitle.trim().isEmpty()) {
            editTitle.setText(draftTitle.trim());
            applied = true;
        }
        if (draftDesc != null && !draftDesc.trim().isEmpty()) {
            editDesc.setText(draftDesc.trim());
            applied = true;
        }
        if (draftCat != null) selectSpinnerItem(spinnerCategory, draftCat);
        if (draftUrg != null) selectSpinnerItem(spinnerUrgency, draftUrg);

        if (applied) {
            Toast.makeText(this, "Draf dari LaporLens AI terisi — silakan ambil foto bukti!", Toast.LENGTH_LONG).show();
        }
    }

    private void selectSpinnerItem(Spinner spinner, String value) {
        if (spinner == null || value == null || spinner.getAdapter() == null) return;
        ArrayAdapter<?> adapter = (ArrayAdapter<?>) spinner.getAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            Object item = adapter.getItem(i);
            if (item != null && item.toString().equalsIgnoreCase(value.trim())) {
                spinner.setSelection(i);
                return;
            }
        }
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
                    checkNearbyDuplicateReport(location.getLatitude(), location.getLongitude());
                    if (!hasGeocodedLiveAddress) {
                        hasGeocodedLiveAddress = true;
                        fetchAddressAsync(location.getLatitude(), location.getLongitude());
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

        if (isSensorLocked && currentPhotoPath != null) {
            showCapturedPhotoAndLockedSummary();
        }
    }

    private void updateSensorCardsUi(double lux) {
        // Light Sensor
        String lightCat = SensorSnapshotHelper.classifyLight(lux);
        txtLightValue.setText(String.format(Locale.US, "%.0f Lux", lux));
        txtLightBadge.setText(lightCat);

        if (!sensorHelper.hasLightSensor()) {
            applyBadge(txtLightBadge, R.color.primary, R.color.primary_soft);
            txtLightSub.setText("Sensor cahaya fallback");
            txtLightSub.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
        } else if (lux < 30.0) {
            applyBadge(txtLightBadge, R.color.danger, R.color.danger_bg);
            txtLightSub.setText("Peringatan: Cahaya < 30 Lux!");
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

    private void lockCurrentSensors() {
        lockedLux = sensorHelper.getLux();
        lockedTimestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());

        Location loc = gpsHelper.getLastLocation();
        if (loc != null) {
            lockedLat = loc.getLatitude();
            lockedLng = loc.getLongitude();
            lockedAccuracy = loc.getAccuracy();
            lockedIsMock = gpsHelper.isMock();
        } else {
            // Fallback koordinat Kampus ITS Surabaya bila demo di dalam ruang tanpa sinyal GPS sama sekali
            lockedLat = GeoMathHelper.ITS_DEFAULT_LAT;
            lockedLng = GeoMathHelper.ITS_DEFAULT_LNG;
            lockedAccuracy = 25.0;
            lockedIsMock = false;
        }
        fetchAddressAsync(lockedLat, lockedLng);
        checkNearbyDuplicateReport(lockedLat, lockedLng);
    }

    /**
     * Cek apakah ada laporan aktif (belum Selesai) dalam radius 10 meter.
     * Jika ada, picu getar peringatan sekali per laporan dan tampilkan banner.
     */
    private void checkNearbyDuplicateReport(double lat, double lon) {
        if (duplicateDismissed || (lat == 0.0 && lon == 0.0)) return;
        List<Report> all = db.getAllReports();
        Report closest = null;
        float minDist = Float.MAX_VALUE;
        float[] distOut = new float[1];

        for (Report r : all) {
            if ("Selesai".equalsIgnoreCase(r.getStatus())) continue;
            if (r.getLatitude() == 0.0 && r.getLongitude() == 0.0) continue;
            Location.distanceBetween(lat, lon, r.getLatitude(), r.getLongitude(), distOut);
            if (distOut[0] <= DUPLICATE_RADIUS_METERS && distOut[0] < minDist) {
                minDist = distOut[0];
                closest = r;
            }
        }

        if (closest != null) {
            final Report target = closest;
            txtDuplicateInfo.setText(String.format(Locale.US,
                    "\"%s\" (%s dari lokasimu • %s). Cek dulu agar tidak melapor ganda.",
                    target.getTitle(),
                    GeoMathHelper.formatDistance(minDist),
                    target.getStatus()));
            btnViewDuplicate.setOnClickListener(v -> {
                Intent i = new Intent(CreateReportActivity.this, DetailReportActivity.class);
                i.putExtra("REPORT_ID", target.getId());
                startActivity(i);
            });
            if (cardDuplicateWarning.getVisibility() != View.VISIBLE) {
                cardDuplicateWarning.setVisibility(View.VISIBLE);
                UiAnimHelper.animateEntrance(cardDuplicateWarning);
            }
            if (target.getId() != alertedDuplicateReportId) {
                alertedDuplicateReportId = target.getId();
                VibrationHelper.vibrateWarning(this);
            }
        } else {
            cardDuplicateWarning.setVisibility(View.GONE);
        }
    }

    private void launchCameraIntent() {
        // WAJIB: Kunci snapshot sensor + timestamp + status mock GPS SEBELUM onPause() dipicu kamera
        lockCurrentSensors();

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

    private void showCapturedPhotoAndLockedSummary() {
        layoutPhotoPlaceholder.setVisibility(View.GONE);
        imgPreview.setVisibility(View.VISIBLE);
        layoutLockedOverlay.setVisibility(View.VISIBLE);

        txtSensorModeBadge.setText("TERKUNCI");
        UiAnimHelper.stopPulse(txtSensorModeBadge);
        btnCapture.setText("Ambil Ulang Foto & Kunci Ulang Sensor");

        updateSensorCardsUi(lockedLux);
        updateGpsCardUi(lockedLat, lockedLng, lockedAccuracy, lockedIsMock);

        String line1 = String.format(Locale.US,
                "TERKUNCI • %.0f Lux (%s) | Mic aktif",
                lockedLux,
                SensorSnapshotHelper.classifyLight(lockedLux));

        String line2 = String.format(Locale.US,
                "GPS %.5f, %.5f (±%.0fm %s) • %s",
                lockedLat, lockedLng, lockedAccuracy,
                lockedIsMock ? "MOCK" : "Asli",
                lockedTimestamp);

        txtLockedMetaLine1.setText(line1);
        txtLockedMetaLine2.setText(line2);

        ImageUtils.loadBitmapAsync(currentPhotoPath, 900, 600, false, bitmap -> {
            if (bitmap != null) {
                imgPreview.setImageBitmap(bitmap);
            }
        });
    }

    private void fetchAddressAsync(double lat, double lon) {
        geocodeExecutor.execute(() -> {
            String resolved = String.format(Locale.US, "Kampus ITS Sukolilo (%.5f, %.5f)", lat, lon);
            try {
                if (Geocoder.isPresent()) {
                    Geocoder geocoder = new Geocoder(getApplicationContext(), new Locale("id", "ID"));
                    @SuppressWarnings("deprecation")
                    List<Address> addresses = geocoder.getFromLocation(lat, lon, 1);
                    if (addresses != null && !addresses.isEmpty() && addresses.get(0).getAddressLine(0) != null) {
                        resolved = addresses.get(0).getAddressLine(0);
                    }
                }
            } catch (Exception ignored) {
                // Gunakan fallback alamat koordinat kampus ITS
            }
            final String finalAddr = resolved;
            mainHandler.post(() -> {
                if (editAddress != null) {
                    String current = editAddress.getText() != null ? editAddress.getText().toString().trim() : "";
                    if (current.isEmpty() || current.startsWith("Kampus ITS Sukolilo (")) {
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
            address = String.format(Locale.US, "Kampus ITS Sukolilo (%.5f, %.5f)", lockedLat, lockedLng);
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
        report.setLightLux(lockedLux);
        report.setLightCondition(SensorSnapshotHelper.classifyLight(lockedLux));
        report.setAiConsistencyNote("");
        report.setCreatedAt(lockedTimestamp != null && !lockedTimestamp.isEmpty()
                ? lockedTimestamp
                : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));

        long rowId = db.insertReport(report);
        if (rowId > 0) {
            Toast.makeText(this, "Laporan terverifikasi sensor berhasil disimpan!", Toast.LENGTH_SHORT).show();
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
