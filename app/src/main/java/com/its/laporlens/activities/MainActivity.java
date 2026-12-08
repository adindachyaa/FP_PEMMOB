package com.its.laporlens.activities;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.its.laporlens.R;
import com.its.laporlens.adapters.ReportAdapter;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.models.Report;
import com.its.laporlens.sensors.AutoDarkModeHelper;
import com.its.laporlens.utils.ExportHelper;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.UiAnimHelper;
import com.its.laporlens.utils.VoiceAssistantDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String[] CATEGORIES = {
            "Semua", "Listrik & Lampu", "Jalan & Lantai", "Sanitasi", "Furnitur", "Lainnya"
    };

    private DbHelper db;
    private SessionManager session;
    private AutoDarkModeHelper autoDarkHelper;

    private ListView listView;
    private View layoutEmptyState;
    private TextView txtEmptyTitle;
    private TextView txtEmptyDesc;
    private ReportAdapter adapter;

    private final List<Report> allReports = new ArrayList<>();
    private final List<Report> filteredReports = new ArrayList<>();

    private TextView txtTotal;
    private TextView txtMenunggu;
    private TextView txtProses;
    private TextView txtSelesai;
    private EditText editSearch;
    private LinearLayout layoutCategoryChips;

    private String selectedCategory = "Semua";
    private String searchQuery = "";

    private VoiceAssistantDialog voiceDialog;

    private final ActivityResultLauncher<String> micPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                if (granted) {
                    if (voiceDialog != null) voiceDialog.startListening();
                } else {
                    Toast.makeText(this, "Izin mikrofon diperlukan untuk asisten suara (atau ketik pertanyaan)", Toast.LENGTH_LONG).show();
                }
            }
    );

    private final ActivityResultLauncher<String[]> locationPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),
            results -> { /* lokasi dipakai saat pertanyaan "di sekitarku" */ }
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
        selectedCategory = session.getLastCategoryFilter();

        // Header User Info
        TextView txtGreeting = findViewById(R.id.txtGreeting);
        TextView txtUserSub = findViewById(R.id.txtUserSub);
        String fullName = session.getNama();
        String firstName = (fullName != null && !fullName.trim().isEmpty())
                ? fullName.trim().split("\\s+")[0] : "Mahasiswa";
        txtGreeting.setText("Halo, " + firstName);
        txtUserSub.setText(session.getNrp() + " • " + session.getDepartemen());

        // Stat Counters
        txtTotal = findViewById(R.id.txtTotal);
        txtMenunggu = findViewById(R.id.txtMenunggu);
        txtProses = findViewById(R.id.txtProses);
        txtSelesai = findViewById(R.id.txtSelesai);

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
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Hapus Laporan?")
                        .setMessage("Laporan \"" + target.getTitle() + "\" akan dihapus permanen dari database lokal.")
                        .setPositiveButton("Hapus", (dialog, which) -> {
                            db.deleteReport(target.getId());
                            Toast.makeText(MainActivity.this, "Laporan dihapus", Toast.LENGTH_SHORT).show();
                            loadReports();
                        })
                        .setNegativeButton("Batal", null)
                        .show();
            }
            return true;
        });

        // Header & Dock Actions
        findViewById(R.id.btnProfile).setOnClickListener(v -> showProfileDialog());
        findViewById(R.id.btnQuickExport).setOnClickListener(v -> showExportDialog());
        findViewById(R.id.btnExport).setOnClickListener(v -> showExportDialog());
        findViewById(R.id.btnMap).setOnClickListener(v -> startActivity(new Intent(this, MapActivity.class)));
        findViewById(R.id.btnAdd).setOnClickListener(v -> startActivity(new Intent(this, CreateReportActivity.class)));
        findViewById(R.id.btnEmptyCreate).setOnClickListener(v -> startActivity(new Intent(this, CreateReportActivity.class)));

        findViewById(R.id.btnMicHeader).setOnClickListener(v ->
                startActivity(new Intent(this, AiChatbotActivity.class)));
        findViewById(R.id.btnAiChatFab).setOnClickListener(v ->
                startActivity(new Intent(this, AiChatbotActivity.class)));

        UiAnimHelper.animateEntrance(
                findViewById(R.id.layoutStats),
                findViewById(R.id.layoutSearch),
                findViewById(R.id.scrollCategories)
        );
    }

    private boolean hasLocationPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Lokasi terakhir terbaik dari semua provider (untuk pertanyaan "di sekitarku"). */
    private Location getBestLastKnownLocation() {
        if (!hasLocationPermission()) return null;
        LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (lm == null) return null;
        Location best = null;
        try {
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (SecurityException ignored) {
        }
        return best;
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadReports();
        if (session.isAutoDarkMode()) {
            autoDarkHelper.start();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        autoDarkHelper.stop();
    }

    private void buildCategoryChips() {
        layoutCategoryChips.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(14 * density);
        int padV = Math.round(7 * density);
        int marginEnd = Math.round(8 * density);

        for (String category : CATEGORIES) {
            TextView chip = new TextView(this);
            chip.setText(category);
            chip.setTextSize(12f);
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
            UiAnimHelper.attachHoverEffect(chip);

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
            if ("Selesai".equalsIgnoreCase(r.getStatus())) {
                selesai++;
            } else if ("Diproses".equalsIgnoreCase(r.getStatus())) {
                diproses++;
            } else {
                menunggu++;
            }
        }

        UiAnimHelper.animateCounter(txtTotal, total);
        UiAnimHelper.animateCounter(txtMenunggu, menunggu);
        UiAnimHelper.animateCounter(txtProses, diproses);
        UiAnimHelper.animateCounter(txtSelesai, selesai);

        applyFilters();
    }

    private void applyFilters() {
        filteredReports.clear();
        String queryLower = searchQuery.toLowerCase(Locale.US);

        for (Report r : allReports) {
            boolean matchesCategory = "Semua".equalsIgnoreCase(selectedCategory)
                    || (r.getCategory() != null && r.getCategory().equalsIgnoreCase(selectedCategory));

            boolean matchesQuery = queryLower.isEmpty()
                    || containsLower(r.getTitle(), queryLower)
                    || containsLower(r.getAddress(), queryLower)
                    || containsLower(r.getReporterName(), queryLower)
                    || containsLower(r.getCategory(), queryLower)
                    || containsLower(r.getStatus(), queryLower);

            if (matchesCategory && matchesQuery) {
                filteredReports.add(r);
            }
        }

        adapter.notifyDataSetChanged();

        if (filteredReports.isEmpty()) {
            listView.setVisibility(View.GONE);
            layoutEmptyState.setVisibility(View.VISIBLE);
            if (!allReports.isEmpty()) {
                txtEmptyTitle.setText("Tidak Ada Laporan yang Cocok");
                txtEmptyDesc.setText("Coba ubah kata kunci pencarian atau pilih kategori \"Semua\".");
            } else {
                txtEmptyTitle.setText("Belum Ada Laporan Fasilitas");
                txtEmptyDesc.setText("Laporkan kerusakan fasilitas ITS dalam 3 langkah mudah dengan bukti sensor otomatis:");
            }
        } else {
            listView.setVisibility(View.VISIBLE);
            layoutEmptyState.setVisibility(View.GONE);
        }
    }

    private boolean containsLower(String source, String queryLower) {
        return source != null && source.toLowerCase(Locale.US).contains(queryLower);
    }

    private void showProfileDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_profile, null);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(view).create();

        TextView txtName = view.findViewById(R.id.txtProfileName);
        TextView txtNrp = view.findViewById(R.id.txtProfileNrp);
        TextView txtDept = view.findViewById(R.id.txtProfileDept);
        TextView txtAutoDarkHint = view.findViewById(R.id.txtAutoDarkHint);
        SwitchCompat switchAutoDark = view.findViewById(R.id.switchAutoDark);

        txtName.setText(session.getNama());
        txtNrp.setText("NRP: " + session.getNrp());
        txtDept.setText(session.getDepartemen());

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

        view.findViewById(R.id.btnLogout).setOnClickListener(v -> {
            session.logoutUser();
            dialog.dismiss();
            Intent intent = new Intent(MainActivity.this, LoginActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });

        dialog.show();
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
