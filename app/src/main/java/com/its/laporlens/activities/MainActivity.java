package com.its.laporlens.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.its.laporlens.R;
import com.its.laporlens.adapters.ReportAdapter;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.AutoDarkModeHelper;
import com.its.laporlens.sensors.GpsHelper;
import com.its.laporlens.utils.AiReportAnalyzer;
import com.its.laporlens.utils.ExportHelper;
import com.its.laporlens.utils.GeoMathHelper;
import com.its.laporlens.utils.GoogleSheetsHelper;
import com.its.laporlens.utils.NotificationHelper;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.VibrationHelper;
import com.its.laporlens.utils.WeatherHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private static final String[] CATEGORIES = {
            "Semua", "Listrik & Lampu", "Jalan & Lantai", "Sanitasi", "Furnitur", "Lainnya"
    };

    private DbHelper db;
    private SessionManager session;
    private AutoDarkModeHelper autoDarkHelper;
    private GpsHelper gpsHelper;

    private ListView listView;
    private View layoutEmptyState;
    private TextView txtEmptyTitle;
    private TextView txtEmptyDesc;
    private ReportAdapter adapter;

    private final List<Report> allReports = new ArrayList<>();
    private final List<Report> filteredReports = new ArrayList<>();

    private TextView txtTotal, txtMenunggu, txtProses, txtSelesai, txtWeatherMain;
    private MaterialCardView cardStatTotal, cardStatMenunggu, cardStatProses, cardStatSelesai;
    private EditText editSearch;
    private LinearLayout layoutCategoryChips;

    private String selectedCategory = "Semua";
    private String selectedStatusFilter = "Semua";
    private String searchQuery = "";
    private boolean hasFetchedLiveWeather = false;
    private boolean isCloudSyncing = false;
    private int lastWarnedNearbyReportId = -1;
    private static final double NEARBY_RADIUS_METERS = 50.0;
    private static final long ADMIN_POLL_INTERVAL_MS = 6000L;
    private static final long STUDENT_POLL_INTERVAL_MS = 15000L;

    private final Handler autoSyncHandler = new Handler(Looper.getMainLooper());
    private final Runnable autoSyncRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            String sheetsUrl = session != null ? session.getSheetsWebhookUrl() : "";
            if (sheetsUrl != null && !sheetsUrl.trim().isEmpty()
                    && GoogleSheetsHelper.validateWebhookUrl(sheetsUrl) == null) {
                performTwoWayCloudSync(sheetsUrl, false);
            }
            long interval = (session != null && session.isAdmin())
                    ? ADMIN_POLL_INTERVAL_MS
                    : STUDENT_POLL_INTERVAL_MS;
            autoSyncHandler.postDelayed(this, interval);
        }
    };

    private final ActivityResultLauncher<String[]> locPermLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> {
                Boolean fine = results.get(Manifest.permission.ACCESS_FINE_LOCATION);
                Boolean coarse = results.get(Manifest.permission.ACCESS_COARSE_LOCATION);
                if (Boolean.TRUE.equals(fine) || Boolean.TRUE.equals(coarse)) {
                    gpsHelper.start();
                } else {
                    fetchWeatherForCoords(GeoMathHelper.ITS_DEFAULT_LAT, GeoMathHelper.ITS_DEFAULT_LNG, false);
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        session = new SessionManager(this);
        if (!session.isLoggedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_main);

        db = new DbHelper(this);
        autoDarkHelper = new AutoDarkModeHelper(this);
        gpsHelper = new GpsHelper(this);
        selectedCategory = session.getLastCategoryFilter();

        // Header User Info
        TextView txtGreeting = findViewById(R.id.txtGreeting);
        TextView txtUserSub = findViewById(R.id.txtUserSub);
        txtWeatherMain = findViewById(R.id.txtWeatherMain);

        String fullName = session.getNama();
        String firstName = (fullName != null && !fullName.trim().isEmpty())
                ? fullName.trim().split("\\s+")[0] : "Mahasiswa";
        txtGreeting.setText("Halo, " + firstName);
        txtUserSub.setText(session.isAdmin()
                ? "ADMIN • " + session.getDepartemen()
                : session.getNrp() + " • " + session.getDepartemen());

        // Stat Counters + Interactive Filter Cards
        txtTotal = findViewById(R.id.txtTotal);
        txtMenunggu = findViewById(R.id.txtMenunggu);
        txtProses = findViewById(R.id.txtProses);
        txtSelesai = findViewById(R.id.txtSelesai);

        cardStatTotal = findViewById(R.id.cardStatTotal);
        cardStatMenunggu = findViewById(R.id.cardStatMenunggu);
        cardStatProses = findViewById(R.id.cardStatProses);
        cardStatSelesai = findViewById(R.id.cardStatSelesai);

        cardStatTotal.setOnClickListener(v -> setStatusFilter("Semua"));
        cardStatMenunggu.setOnClickListener(v -> setStatusFilter("Menunggu"));
        cardStatProses.setOnClickListener(v -> setStatusFilter("Diproses"));
        cardStatSelesai.setOnClickListener(v -> setStatusFilter("Selesai"));

        // Search & Categories
        editSearch = findViewById(R.id.editSearch);
        layoutCategoryChips = findViewById(R.id.layoutCategoryChips);
        buildCategoryChips();

        editSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null ? s.toString().trim() : "";
                applyFilters();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        // ListView & Empty State
        listView = findViewById(R.id.listViewReports);
        layoutEmptyState = findViewById(R.id.layoutEmptyState);
        txtEmptyTitle = findViewById(R.id.txtEmptyTitle);
        txtEmptyDesc = findViewById(R.id.txtEmptyDesc);

        adapter = new ReportAdapter(this, R.layout.item_report, filteredReports);
        listView.setAdapter(adapter);

        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < filteredReports.size()) {
                Intent intent = new Intent(MainActivity.this, DetailReportActivity.class);
                intent.putExtra("REPORT_ID", filteredReports.get(position).getId());
                startActivity(intent);
            }
        });

        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < filteredReports.size()) {
                Report target = filteredReports.get(position);
                if (!session.isAdmin()) {
                    Toast.makeText(MainActivity.this,
                            "Hanya Admin yang dapat menghapus laporan", Toast.LENGTH_SHORT).show();
                    return true;
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Hapus Laporan?")
                        .setMessage("Laporan \"" + target.getTitle() + "\" akan dihapus permanen dari HP dan Google Sheets.")
                        .setPositiveButton("Hapus", (dialog, which) -> {
                            session.markReportDeleted(target.getTitle(), target.getCreatedAt());
                            db.deleteReport(target.getId());
                            loadReports();
                            String sheetsUrl = session.getSheetsWebhookUrl();
                            if (sheetsUrl != null && !sheetsUrl.trim().isEmpty()) {
                                // Jeda auto-sync sementara agar polling tidak menarik balik laporan sebelum hapus Cloud selesai
                                stopLiveAutoSyncPolling();
                                isCloudSyncing = true;
                                Toast.makeText(MainActivity.this, "Menghapus laporan dari HP & Cloud...", Toast.LENGTH_SHORT).show();
                                GoogleSheetsHelper.deleteReportFromSheets(sheetsUrl, target, new GoogleSheetsHelper.SyncCallback() {
                                    @Override
                                    public void onSuccess(String message) {
                                        isCloudSyncing = false;
                                        if (!isFinishing() && !isDestroyed()) {
                                            Toast.makeText(MainActivity.this, "Laporan dihapus permanen ✓", Toast.LENGTH_SHORT).show();
                                            long interval = session.isAdmin() ? ADMIN_POLL_INTERVAL_MS : STUDENT_POLL_INTERVAL_MS;
                                            autoSyncHandler.postDelayed(autoSyncRunnable, interval);
                                        }
                                    }

                                    @Override
                                    public void onError(String error) {
                                        isCloudSyncing = false;
                                        if (!isFinishing() && !isDestroyed()) {
                                            Toast.makeText(MainActivity.this,
                                                    "Terhapus di HP, gagal hapus di Sheets: " + error, Toast.LENGTH_LONG).show();
                                            long interval = session.isAdmin() ? ADMIN_POLL_INTERVAL_MS : STUDENT_POLL_INTERVAL_MS;
                                            autoSyncHandler.postDelayed(autoSyncRunnable, interval);
                                        }
                                    }
                                });
                            } else {
                                Toast.makeText(MainActivity.this, "Laporan dihapus ✓", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("Batal", null)
                        .show();
            }
            return true;
        });

        // Header & Dock Actions
        findViewById(R.id.btnProfile).setOnClickListener(v -> showProfileDialog());
        findViewById(R.id.btnQuickAiChat).setOnClickListener(v -> startActivity(new Intent(this, AiChatbotActivity.class)));
        View btnQuickCloudSync = findViewById(R.id.btnQuickCloudSync);
        View cardAiSummary = findViewById(R.id.cardAiSummary);
        if (session.isAdmin()) {
            btnQuickCloudSync.setVisibility(View.VISIBLE);
            btnQuickCloudSync.setOnClickListener(v -> triggerQuickCloudSync());
            cardAiSummary.setVisibility(View.VISIBLE);
            cardAiSummary.setOnClickListener(v -> showAiExecutiveSummaryDialog());
        } else {
            btnQuickCloudSync.setVisibility(View.GONE);
            cardAiSummary.setVisibility(View.GONE);
        }
        findViewById(R.id.btnQuickExport).setOnClickListener(v -> showExportDialog());
        findViewById(R.id.btnExport).setOnClickListener(v -> showExportDialog());
        findViewById(R.id.btnMap).setOnClickListener(v -> startActivity(new Intent(this, MapActivity.class)));
        findViewById(R.id.btnAdd).setOnClickListener(v -> startActivity(new Intent(this, CreateReportActivity.class)));
        findViewById(R.id.btnEmptyCreate).setOnClickListener(v -> startActivity(new Intent(this, CreateReportActivity.class)));
        findViewById(R.id.layoutWeatherBar).setOnClickListener(v -> refreshWeatherNow());

        setupGpsAndWeather();
    }

    private void setupGpsAndWeather() {
        gpsHelper.setListener(new GpsHelper.LocationUpdateListener() {
            @Override
            public void onLocationUpdated(Location location, boolean isMock) {
                if (location != null) {
                    if (!hasFetchedLiveWeather) {
                        hasFetchedLiveWeather = true;
                        fetchWeatherForCoords(location.getLatitude(), location.getLongitude(), true);
                    }
                    if (!session.isAdmin()) {
                        checkNearbyReportForStudent(location.getLatitude(), location.getLongitude());
                    }
                }
            }

            @Override
            public void onProviderStatusChanged(String statusMessage) {}
        });

        boolean fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean needNotifPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED;

        if (!fine && !coarse) {
            if (needNotifPerm) {
                locPermLauncher.launch(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.POST_NOTIFICATIONS
                });
            } else {
                locPermLauncher.launch(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                });
            }
        } else {
            if (needNotifPerm) {
                locPermLauncher.launch(new String[]{Manifest.permission.POST_NOTIFICATIONS});
            }
            double savedLat = session.getLastLat();
            double savedLng = session.getLastLng();
            if (savedLat != 0.0 || savedLng != 0.0) {
                fetchWeatherForCoords(savedLat, savedLng, true);
            } else {
                fetchWeatherForCoords(GeoMathHelper.ITS_DEFAULT_LAT, GeoMathHelper.ITS_DEFAULT_LNG, false);
            }
        }
    }

    private void refreshWeatherNow() {
        txtWeatherMain.setText("Memperbarui cuaca lokasi...");
        gpsHelper.requestImmediateFix();
        Location loc = gpsHelper.getLastLocation();
        if (loc != null) {
            fetchWeatherForCoords(loc.getLatitude(), loc.getLongitude(), true);
        } else if (session.getLastLat() != 0.0 || session.getLastLng() != 0.0) {
            fetchWeatherForCoords(session.getLastLat(), session.getLastLng(), true);
        } else {
            fetchWeatherForCoords(GeoMathHelper.ITS_DEFAULT_LAT, GeoMathHelper.ITS_DEFAULT_LNG, false);
        }
    }

    private void fetchWeatherForCoords(double lat, double lng, boolean isUserLocation) {
        WeatherHelper.fetchCurrentWeather(lat, lng, new WeatherHelper.WeatherCallback() {
            @Override
            public void onWeatherLoaded(WeatherHelper.WeatherInfo info) {
                String prefix = isUserLocation ? "Lokasi Anda: " : "Area ITS: ";
                txtWeatherMain.setText(prefix + info.summary);
            }

            @Override
            public void onWeatherError(String message) {
                txtWeatherMain.setText("Cuaca: " + message + " (ketuk untuk coba lagi)");
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadReports();
        if (gpsHelper != null && gpsHelper.hasLocationPermission()) {
            gpsHelper.start();
        }
        if (session.isAutoDarkMode()) {
            autoDarkHelper.start();
        }
        // Otomatis tarik laporan & pembaruan status dari Google Sheets (2 arah) secara real-time tanpa perlu pencet Sync
        startLiveAutoSyncPolling();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopLiveAutoSyncPolling();
        if (gpsHelper != null) gpsHelper.stop();
        autoDarkHelper.stop();
    }

    private void startLiveAutoSyncPolling() {
        autoSyncHandler.removeCallbacks(autoSyncRunnable);
        String sheetsUrl = session.getSheetsWebhookUrl();
        if (sheetsUrl != null && !sheetsUrl.trim().isEmpty()
                && GoogleSheetsHelper.validateWebhookUrl(sheetsUrl) == null) {
            performTwoWayCloudSync(sheetsUrl, false);
            long interval = session.isAdmin() ? ADMIN_POLL_INTERVAL_MS : STUDENT_POLL_INTERVAL_MS;
            autoSyncHandler.postDelayed(autoSyncRunnable, interval);
        }
    }

    private void stopLiveAutoSyncPolling() {
        autoSyncHandler.removeCallbacks(autoSyncRunnable);
    }

    private void setStatusFilter(String status) {
        selectedStatusFilter = status;
        updateStatCardHighlights();
        applyFilters();
    }

    private void updateStatCardHighlights() {
        int activeStroke = ContextCompat.getColor(this, R.color.accent);
        int normalStroke = ContextCompat.getColor(this, R.color.border);
        int dp2 = Math.round(2 * getResources().getDisplayMetrics().density);
        int dp1 = Math.round(1 * getResources().getDisplayMetrics().density);

        styleStatCard(cardStatTotal, "Semua".equals(selectedStatusFilter), activeStroke, normalStroke, dp2, dp1);
        styleStatCard(cardStatMenunggu, "Menunggu".equals(selectedStatusFilter), activeStroke, normalStroke, dp2, dp1);
        styleStatCard(cardStatProses, "Diproses".equals(selectedStatusFilter), activeStroke, normalStroke, dp2, dp1);
        styleStatCard(cardStatSelesai, "Selesai".equals(selectedStatusFilter), activeStroke, normalStroke, dp2, dp1);
    }

    private void styleStatCard(MaterialCardView card, boolean active, int activeColor, int normalColor, int dp2, int dp1) {
        card.setStrokeColor(active ? activeColor : normalColor);
        card.setStrokeWidth(active ? dp2 : dp1);
    }

    private void buildCategoryChips() {
        layoutCategoryChips.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(13 * density);
        int padV = Math.round(6 * density);
        int marginEnd = Math.round(7 * density);

        for (String category : CATEGORIES) {
            TextView chip = new TextView(this);
            chip.setText(category);
            chip.setTextSize(11.5f);
            chip.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.setMarginEnd(marginEnd);
            chip.setLayoutParams(params);
            chip.setTag(category);

            styleCategoryChip(chip, category.equalsIgnoreCase(selectedCategory));

            chip.setOnClickListener(v -> {
                selectedCategory = category;
                session.setLastCategoryFilter(category);
                updateCategoryChipStyles();
                applyFilters();
            });

            layoutCategoryChips.addView(chip);
        }
    }

    private void updateCategoryChipStyles() {
        for (int i = 0; i < layoutCategoryChips.getChildCount(); i++) {
            View child = layoutCategoryChips.getChildAt(i);
            if (child instanceof TextView) {
                String tag = String.valueOf(child.getTag());
                styleCategoryChip((TextView) child, tag.equalsIgnoreCase(selectedCategory));
            }
        }
    }

    private void styleCategoryChip(TextView chip, boolean isSelected) {
        Drawable bg = ContextCompat.getDrawable(this, R.drawable.bg_pill_soft);
        if (bg != null) {
            Drawable wrapped = DrawableCompat.wrap(bg.mutate());
            if (isSelected) {
                DrawableCompat.setTint(wrapped, ContextCompat.getColor(this, R.color.chip_selected_bg));
                chip.setTextColor(ContextCompat.getColor(this, R.color.chip_selected_text));
            } else {
                DrawableCompat.setTint(wrapped, ContextCompat.getColor(this, R.color.chip_unselected_bg));
                chip.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
            }
            chip.setBackground(wrapped);
        }
    }

    private void loadReports() {
        allReports.clear();
        allReports.addAll(db.getAllReports());

        int total = allReports.size();
        int menunggu = 0;
        int diproses = 0;
        int selesai = 0;

        for (Report r : allReports) {
            if ("Selesai".equalsIgnoreCase(r.getStatus())) selesai++;
            else if ("Diproses".equalsIgnoreCase(r.getStatus())) diproses++;
            else menunggu++;
        }

        txtTotal.setText(String.valueOf(total));
        txtMenunggu.setText(String.valueOf(menunggu));
        txtProses.setText(String.valueOf(diproses));
        txtSelesai.setText(String.valueOf(selesai));

        applyFilters();
    }

    private void applyFilters() {
        filteredReports.clear();
        String queryLower = searchQuery.toLowerCase(Locale.US);

        for (Report r : allReports) {
            boolean matchesStatus = "Semua".equalsIgnoreCase(selectedStatusFilter)
                    || (r.getStatus() != null && r.getStatus().equalsIgnoreCase(selectedStatusFilter));

            boolean matchesCategory = "Semua".equalsIgnoreCase(selectedCategory)
                    || (r.getCategory() != null && r.getCategory().equalsIgnoreCase(selectedCategory));

            boolean matchesQuery = queryLower.isEmpty()
                    || containsLower(r.getTitle(), queryLower)
                    || containsLower(r.getAddress(), queryLower)
                    || containsLower(r.getReporterName(), queryLower)
                    || containsLower(r.getCategory(), queryLower)
                    || containsLower(r.getWeatherInfo(), queryLower)
                    || containsLower(r.getStatus(), queryLower);

            if (matchesStatus && matchesCategory && matchesQuery) {
                filteredReports.add(r);
            }
        }

        adapter.notifyDataSetChanged();

        if (filteredReports.isEmpty()) {
            listView.setVisibility(View.GONE);
            layoutEmptyState.setVisibility(View.VISIBLE);
            if (!allReports.isEmpty()) {
                txtEmptyTitle.setText("Tidak Ada Laporan yang Cocok");
                txtEmptyDesc.setText("Coba reset filter status/kategori ke \"Semua\" atau ubah kata kunci pencarian.");
            } else {
                txtEmptyTitle.setText("Belum Ada Laporan Fasilitas");
                txtEmptyDesc.setText("Mulai laporkan fasilitas kampus dengan bukti 4 sensor, cuaca live, dan watermark forensik:");
            }
        } else {
            listView.setVisibility(View.VISIBLE);
            layoutEmptyState.setVisibility(View.GONE);
        }
    }

    private boolean containsLower(String source, String queryLower) {
        return source != null && source.toLowerCase(Locale.US).contains(queryLower);
    }

    private void showAiExecutiveSummaryDialog() {
        if (!session.isAdmin()) return;
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_ai_summary, null);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(view).create();

        TextView txtSource = view.findViewById(R.id.txtSummarySource);
        LinearLayout layoutBars = view.findViewById(R.id.layoutCategoryBars);
        View layoutLoading = view.findViewById(R.id.layoutSummaryLoading);
        View layoutContent = view.findViewById(R.id.layoutSummaryContent);
        TextView txtHeadline = view.findViewById(R.id.txtSummaryHeadline);
        TextView txtPriority = view.findViewById(R.id.txtSummaryPriority);
        TextView txtRisk = view.findViewById(R.id.txtSummaryRisk);

        renderCategoryBarChart(layoutBars);

        view.findViewById(R.id.btnCloseSummary).setOnClickListener(v -> dialog.dismiss());
        applyRoundedTransparentDialogWindow(dialog);
        dialog.show();

        AiReportAnalyzer.analyzeCampusSummary(new ArrayList<>(allReports), (headline, priorityAction, riskInsight, fromGemini) -> {
            if (!dialog.isShowing()) return;
            layoutLoading.setVisibility(View.GONE);
            layoutContent.setVisibility(View.VISIBLE);
            txtSource.setText(fromGemini
                    ? "Dianalisis oleh Gemini 2.5 Flash (" + allReports.size() + " laporan)"
                    : "Analitik Cerdas Lokal (" + allReports.size() + " laporan)");
            txtHeadline.setText(headline);
            txtPriority.setText(priorityAction);
            txtRisk.setText(riskInsight);
        });
    }

    private void renderCategoryBarChart(LinearLayout container) {
        container.removeAllViews();
        if (allReports.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("Belum ada data laporan untuk grafik kategori.");
            tv.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
            tv.setTextSize(11.5f);
            container.addView(tv);
            return;
        }

        String[] cats = {"Listrik & Lampu", "Jalan & Lantai", "Sanitasi", "Furnitur", "Lainnya"};
        int[] colors = {
                ContextCompat.getColor(this, R.color.warning),
                ContextCompat.getColor(this, R.color.accent),
                ContextCompat.getColor(this, R.color.teal),
                ContextCompat.getColor(this, R.color.primary),
                ContextCompat.getColor(this, R.color.success)
        };

        Map<String, Integer> counts = new HashMap<>();
        for (Report r : allReports) {
            String c = r.getCategory() != null ? r.getCategory() : "Lainnya";
            counts.put(c, counts.getOrDefault(c, 0) + 1);
        }

        int total = allReports.size();
        float density = getResources().getDisplayMetrics().density;

        for (int i = 0; i < cats.length; i++) {
            int count = counts.getOrDefault(cats[i], 0);
            int pct = Math.round((count * 100f) / total);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = Math.round(7 * density);
            row.setLayoutParams(rowLp);

            LinearLayout labelRow = new LinearLayout(this);
            labelRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView tvName = new TextView(this);
            tvName.setText(cats[i]);
            tvName.setTextSize(11f);
            tvName.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
            tvName.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvVal = new TextView(this);
            tvVal.setText(count + " (" + pct + "%)");
            tvVal.setTextSize(11f);
            tvVal.setTextColor(colors[i]);

            labelRow.addView(tvName);
            labelRow.addView(tvVal);

            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            bar.setProgress(pct);
            bar.getProgressDrawable().setTint(colors[i]);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.round(6 * density));
            barLp.topMargin = Math.round(3 * density);
            bar.setLayoutParams(barLp);

            row.addView(labelRow);
            row.addView(bar);
            container.addView(row);
        }
    }

    private void triggerQuickCloudSync() {
        String url = session.getSheetsWebhookUrl();
        if (url == null || url.trim().isEmpty()) {
            Toast.makeText(this, "Masukkan URL Google Apps Script di menu Profil terlebih dahulu", Toast.LENGTH_LONG).show();
            showProfileDialog();
            return;
        }
        performTwoWayCloudSync(url, true);
    }

    /**
     * Sinkronisasi 2 Arah (Upload lokal yang belum tersinkron + Pull laporan & status terbaru dari Google Sheets).
     */
    private void performTwoWayCloudSync(String url, boolean userTriggered) {
        String urlErr = GoogleSheetsHelper.validateWebhookUrl(url);
        if (urlErr != null) {
            if (userTriggered) Toast.makeText(this, urlErr, Toast.LENGTH_LONG).show();
            return;
        }
        if (isCloudSyncing) return;
        isCloudSyncing = true;

        if (userTriggered) {
            Toast.makeText(this, "Menyinkronkan 2 arah dengan Google Sheets...", Toast.LENGTH_SHORT).show();
        }
        // Tahap 1: Push laporan lokal yang belum tersinkron ke Google Sheets
        GoogleSheetsHelper.syncBatchReports(url, new ArrayList<>(allReports), new GoogleSheetsHelper.BatchSyncCallback() {
            @Override
            public void onReportSynced(int reportId) {
                db.markReportSynced(reportId, true);
            }

            @Override
            public void onComplete(int pushedCount, int failedPush) {
                // Tahap 2: Pull seluruh laporan & foto Base64 dari Google Sheets (HTTP GET)
                GoogleSheetsHelper.fetchReportsFromCloud(MainActivity.this, url, new GoogleSheetsHelper.FetchCallback() {
                    @Override
                    public void onFetched(List<Report> cloudReports) {
                        isCloudSyncing = false;
                        if (isFinishing() || isDestroyed()) return;
                        List<Report> newlyInserted = new ArrayList<>();
                        int updatedCount = 0;

                        for (Report cloudReport : cloudReports) {
                            if (session.isReportDeleted(cloudReport.getTitle(), cloudReport.getCreatedAt())) {
                                continue;
                            }
                            DbHelper.UpsertResult res = db.upsertReportFromCloud(cloudReport);
                            if (res.action == DbHelper.UPSERT_INSERTED && res.reportId > 0) {
                                Report saved = db.getReportById(res.reportId);
                                if (saved != null) newlyInserted.add(saved);
                            } else if (res.action == DbHelper.UPSERT_UPDATED) {
                                updatedCount++;
                            }
                        }

                        loadReports();

                        // 1) Role Admin: Getar tunggal jika laporan baru masuk, DOUBLE GETAR jika 2+ laporan di radius dekat!
                        if (session.isAdmin() && !newlyInserted.isEmpty()) {
                            boolean hasNearbyCluster = false;
                            for (Report r : newlyInserted) {
                                if (db.hasNearbyNeighborReport(r, NEARBY_RADIUS_METERS)) {
                                    hasNearbyCluster = true;
                                    break;
                                }
                            }
                            if (hasNearbyCluster) {
                                VibrationHelper.vibrateDoubleCluster(MainActivity.this);
                                Toast.makeText(MainActivity.this,
                                        "Peringatan Admin: " + newlyInserted.size() + " laporan baru & ada 2+ laporan dalam radius dekat (<50m)!",
                                        Toast.LENGTH_LONG).show();
                            } else {
                                VibrationHelper.vibrateSingleIncoming(MainActivity.this);
                                Toast.makeText(MainActivity.this,
                                        newlyInserted.size() + " laporan baru masuk dari Google Sheets!",
                                        Toast.LENGTH_LONG).show();
                            }
                            NotificationHelper.showAdminIncomingNotification(
                                    MainActivity.this,
                                    newlyInserted.size(),
                                    hasNearbyCluster,
                                    newlyInserted.get(0).getId()
                            );
                        } else if (!session.isAdmin()) {
                            // 2) Role Mahasiswa: Cek apakah setelah pull ada laporan aktif di dekat posisi mahasiswa
                            Location loc = gpsHelper != null ? gpsHelper.getLastLocation() : null;
                            double lat = loc != null ? loc.getLatitude() : session.getLastLat();
                            double lng = loc != null ? loc.getLongitude() : session.getLastLng();
                            if (lat != 0.0 || lng != 0.0) {
                                checkNearbyReportForStudent(lat, lng);
                            }
                        }

                        if (userTriggered) {
                            String msg = String.format(Locale.US,
                                    "Sinkronisasi selesai: %d dikirim, %d laporan baru, %d status diperbarui.",
                                    pushedCount, newlyInserted.size(), updatedCount);
                            Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                        } else if (updatedCount > 0 && !session.isAdmin()) {
                            Toast.makeText(MainActivity.this,
                                    updatedCount + " status laporan diperbarui dari Admin.",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onError(String error) {
                        isCloudSyncing = false;
                        loadReports();
                        if (userTriggered) {
                            Toast.makeText(MainActivity.this,
                                    "Upload: " + pushedCount + " berhasil. Pull gagal: " + error,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    /**
     * Role Mahasiswa: Bergetar + tampilkan notifikasi jika ada laporan aktif dalam radius dekat
     * dari lokasi mahasiswa saat ini (mencegah duplikasi laporan).
     */
    private void checkNearbyReportForStudent(double lat, double lng) {
        if (session.isAdmin()) return;
        DbHelper.NearbyMatch match = db.findNearestOpenReport(lat, lng, NEARBY_RADIUS_METERS, -1);
        if (match != null && match.report != null && match.report.getId() != lastWarnedNearbyReportId) {
            lastWarnedNearbyReportId = match.report.getId();
            VibrationHelper.vibrateWarning(this);
            NotificationHelper.showNearbyDuplicateNotification(
                    this,
                    match.report.getId(),
                    match.report.getTitle(),
                    match.distanceMeters
            );
            Toast.makeText(this,
                    String.format(Locale.US,
                            "Info: Sudah ada laporan \"%s\" (~%.0fm dari Anda). Cek dulu agar tidak duplikat.",
                            match.report.getTitle(), match.distanceMeters),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showProfileDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_profile, null);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(view).create();

        TextView txtName = view.findViewById(R.id.txtProfileName);
        TextView txtNrp = view.findViewById(R.id.txtProfileNrp);
        TextView txtDept = view.findViewById(R.id.txtProfileDept);
        TextView txtAutoDarkHint = view.findViewById(R.id.txtAutoDarkHint);
        SwitchCompat switchAutoDark = view.findViewById(R.id.switchAutoDark);
        TextInputEditText editSheetsUrl = view.findViewById(R.id.editSheetsUrl);

        txtName.setText(session.getNama());
        txtNrp.setText(session.isAdmin()
                ? "ID Admin: " + session.getNrp() + " • Role: Admin Pengelola"
                : "NRP: " + session.getNrp() + " • Role: Mahasiswa");
        txtDept.setText(session.getDepartemen());
        editSheetsUrl.setText(session.getSheetsWebhookUrl());

        View layoutSheetsSection = view.findViewById(R.id.layoutSheetsSection);
        if (layoutSheetsSection != null) {
            layoutSheetsSection.setVisibility(session.isAdmin() ? View.VISIBLE : View.GONE);
        }

        if (!autoDarkHelper.isSupported()) {
            txtAutoDarkHint.setText("Sensor cahaya tidak tersedia di perangkat ini");
            switchAutoDark.setEnabled(false);
        } else {
            switchAutoDark.setChecked(session.isAutoDarkMode());
            switchAutoDark.setOnCheckedChangeListener((buttonView, isChecked) -> {
                session.setAutoDarkMode(isChecked);
                if (isChecked) {
                    autoDarkHelper.start();
                    Toast.makeText(MainActivity.this, "Auto Dark Mode sensor cahaya diaktifkan", Toast.LENGTH_SHORT).show();
                } else {
                    autoDarkHelper.stop();
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                    Toast.makeText(MainActivity.this, "Auto Dark Mode dinonaktifkan", Toast.LENGTH_SHORT).show();
                }
            });
        }

        view.findViewById(R.id.txtSheetsGuide).setOnClickListener(v -> showSheetsGuideDialog());

        view.findViewById(R.id.btnSaveSheetsUrl).setOnClickListener(v -> {
            String url = editSheetsUrl.getText() != null ? editSheetsUrl.getText().toString().trim() : "";
            session.setSheetsWebhookUrl(url);
            Toast.makeText(MainActivity.this, url.isEmpty() ? "URL Google Sheets dihapus" : "URL Google Sheets tersimpan!", Toast.LENGTH_SHORT).show();
        });

        view.findViewById(R.id.btnSyncAllNow).setOnClickListener(v -> {
            String url = editSheetsUrl.getText() != null ? editSheetsUrl.getText().toString().trim() : "";
            session.setSheetsWebhookUrl(url);
            if (url.isEmpty()) {
                Toast.makeText(MainActivity.this, "Tempel URL Web App Google Apps Script dulu", Toast.LENGTH_SHORT).show();
                return;
            }
            dialog.dismiss();
            performTwoWayCloudSync(url, true);
        });

        view.findViewById(R.id.btnLogout).setOnClickListener(v -> {
            session.logoutUser();
            dialog.dismiss();
            Intent intent = new Intent(MainActivity.this, LoginActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });

        applyRoundedTransparentDialogWindow(dialog);
        dialog.show();
    }

    private void applyRoundedTransparentDialogWindow(AlertDialog dialog) {
        if (dialog != null && dialog.getWindow() != null) {
            int insetPx = Math.round(16 * getResources().getDisplayMetrics().density);
            dialog.getWindow().setBackgroundDrawable(
                    new InsetDrawable(new ColorDrawable(Color.TRANSPARENT), insetPx)
            );
        }
    }

    private void showSheetsGuideDialog() {
        String guide = "Cara aktifkan Sinkronisasi 2 Arah Google Sheets (URL Tetap Sama):\n\n" +
                "1. Buka Google Sheets → Ekstensi → Apps Script.\n" +
                "2. Tempel kode doPost(e) + doGet(e) terbaru dari README.md.\n" +
                "3. Klik Terapkan (Deploy) → Kelola deployment → ikon Pensil (Edit).\n" +
                "4. Pilih Versi baru (New version) → akses 'Siapa saja' → Terapkan.\n" +
                "5. Tempel URL Web App (/exec) di kotak ini pada HP Admin & Mahasiswa. " +
                "Laporan teman akan otomatis masuk ke HP Admin & update status Admin ikut kembali ke HP Mahasiswa!";

        new AlertDialog.Builder(this)
                .setTitle("Panduan Sinkron 2 Arah Google Sheets")
                .setMessage(guide)
                .setPositiveButton("Mengerti", null)
                .show();
    }

    private void showExportDialog() {
        if (allReports.isEmpty()) {
            Toast.makeText(this, "Belum ada laporan untuk diekspor", Toast.LENGTH_SHORT).show();
            return;
        }

        String[] options = {
                "Ekspor PDF (Laporan Terbaru)",
                "Ekspor CSV (Seluruh Laporan - " + allReports.size() + " data)"
        };

        new AlertDialog.Builder(this)
                .setTitle("Ekspor & Bagikan Laporan")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        Report target = !filteredReports.isEmpty() ? filteredReports.get(0) : allReports.get(0);
                        Toast.makeText(this, "Membuat dokumen PDF...", Toast.LENGTH_SHORT).show();
                        ExportHelper.exportPdf(this, target, new ExportHelper.ExportCallback() {
                            @Override
                            public void onExportSuccess(Uri uri, String fileName) {
                                ExportHelper.shareFile(MainActivity.this, uri, "application/pdf", "Laporan LaporLens ITS - " + target.getTitle());
                            }

                            @Override
                            public void onExportError(String error) {
                                Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show();
                            }
                        });
                    } else {
                        Toast.makeText(this, "Membuat file CSV...", Toast.LENGTH_SHORT).show();
                        ExportHelper.exportCsv(this, allReports, new ExportHelper.ExportCallback() {
                            @Override
                            public void onExportSuccess(Uri uri, String fileName) {
                                ExportHelper.shareFile(MainActivity.this, uri, "text/csv", "Rekap Laporan LaporLens ITS");
                            }

                            @Override
                            public void onExportError(String error) {
                                Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }
}
