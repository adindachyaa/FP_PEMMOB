package com.its.laporlens.activities;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.models.Report;
import com.its.laporlens.models.StatusHistory;
import com.its.laporlens.sensors.SensorSnapshotHelper;
import com.its.laporlens.utils.ExportHelper;
import com.its.laporlens.utils.ImageUtils;
import com.its.laporlens.utils.SessionManager;

import java.util.List;
import java.util.Locale;

public class DetailReportActivity extends AppCompatActivity {

    private ImageView imgPhoto;
    private TextView txtReportIdBadge, txtStatus, txtUrgency, txtCategory, txtTitle, txtDesc;
    private TextView txtDetReporter, txtDetTime, txtDetAddr;
    private TextView txtDetGps, txtDetMock;
    private TextView txtDetLight, txtDetLightCond;
    private TextView txtDetAi, txtDetFollowUp;
    private LinearLayout layoutStatusHistory;

    private DbHelper db;
    private SessionManager session;
    private Report report;
    private int reportId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail_report);

        if (getIntent() == null || !getIntent().hasExtra("REPORT_ID")) {
            Toast.makeText(this, "ID laporan tidak ditemukan", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        reportId = getIntent().getIntExtra("REPORT_ID", -1);
        if (reportId == -1) {
            finish();
            return;
        }

        db = new DbHelper(this);
        session = new SessionManager(this);
        bindViews();
        loadReportData();

        findViewById(R.id.btnBackDetail).setOnClickListener(v -> finish());
        View btnUpdateStatus = findViewById(R.id.btnUpdateStatus);
        if (session.isAdmin()) {
            btnUpdateStatus.setVisibility(View.VISIBLE);
            btnUpdateStatus.setOnClickListener(v -> showUpdateStatusDialog());
        } else {
            btnUpdateStatus.setVisibility(View.GONE);
        }

        findViewById(R.id.btnMapCone).setOnClickListener(v -> {
            if (report == null) return;
            Intent intent = new Intent(DetailReportActivity.this, MapActivity.class);
            intent.putExtra("FOCUS_REPORT_ID", report.getId());
            intent.putExtra("FOCUS_LAT", report.getLatitude());
            intent.putExtra("FOCUS_LNG", report.getLongitude());
            startActivity(intent);
        });

        findViewById(R.id.btnMapExternal).setOnClickListener(v -> openExternalMaps());
        findViewById(R.id.btnCall).setOnClickListener(v -> dialItsFacilityManager());
        findViewById(R.id.btnPdf).setOnClickListener(v -> exportCurrentPdf());
    }

    private void bindViews() {
        imgPhoto = findViewById(R.id.imgPhoto);
        txtReportIdBadge = findViewById(R.id.txtReportIdBadge);
        txtStatus = findViewById(R.id.txtStatus);
        txtUrgency = findViewById(R.id.txtUrgency);
        txtCategory = findViewById(R.id.txtCategory);
        txtTitle = findViewById(R.id.txtTitle);
        txtDesc = findViewById(R.id.txtDesc);

        txtDetReporter = findViewById(R.id.txtDetReporter);
        txtDetTime = findViewById(R.id.txtDetTime);
        txtDetAddr = findViewById(R.id.txtDetAddr);

        txtDetGps = findViewById(R.id.txtDetGps);
        txtDetMock = findViewById(R.id.txtDetMock);
        txtDetLight = findViewById(R.id.txtDetLight);
        txtDetLightCond = findViewById(R.id.txtDetLightCond);

        txtDetAi = findViewById(R.id.txtDetAi);
        txtDetFollowUp = findViewById(R.id.txtDetFollowUp);
        layoutStatusHistory = findViewById(R.id.layoutStatusHistory);
    }

    private void loadReportData() {
        report = db.getReportById(reportId);
        if (report == null) {
            Toast.makeText(this, "Data laporan sudah dihapus", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        txtReportIdBadge.setText("Laporan #" + report.getId());
        txtCategory.setText(report.getCategory());
        txtTitle.setText(report.getTitle());
        txtDesc.setText(report.getDescription());

        // Status Badge
        String status = report.getStatus() != null ? report.getStatus() : "Menunggu";
        txtStatus.setText(status);
        if ("Selesai".equalsIgnoreCase(status)) {
            applyBadge(txtStatus, R.color.success, R.color.success_bg);
        } else if ("Diproses".equalsIgnoreCase(status)) {
            applyBadge(txtStatus, R.color.warning, R.color.warning_bg);
        } else {
            applyBadge(txtStatus, R.color.danger, R.color.danger_bg);
        }

        // Urgency Badge
        String urgency = report.getUrgency() != null ? report.getUrgency() : "Sedang";
        txtUrgency.setText("Urgensi: " + urgency);
        if ("Darurat".equalsIgnoreCase(urgency)) {
            applyBadge(txtUrgency, R.color.danger, R.color.danger_bg);
        } else if ("Sedang".equalsIgnoreCase(urgency)) {
            applyBadge(txtUrgency, R.color.warning, R.color.warning_bg);
        } else {
            applyBadge(txtUrgency, R.color.primary, R.color.primary_soft);
        }

        // Metadata Info
        txtDetReporter.setText("Pelapor: " + report.getReporterName() + " (" + report.getReporterNrp() + ")");
        txtDetTime.setText("Waktu Pengambilan: " + report.getCreatedAt());
        txtDetAddr.setText(report.getAddress() != null && !report.getAddress().isEmpty()
                ? report.getAddress() : "Kampus ITS Sukolilo, Surabaya");

        // 4 Sensor Grid
        txtDetGps.setText(String.format(Locale.US, "%.5f, %.5f", report.getLatitude(), report.getLongitude()));
        if (report.isMockLocation()) {
            txtDetMock.setText("MOCK GPS TERDETEKSI!");
            txtDetMock.setTextColor(ContextCompat.getColor(this, R.color.danger));
        } else {
            txtDetMock.setText(String.format(Locale.US, "Lokasi Asli (±%.1fm)", report.getGpsAccuracy()));
            txtDetMock.setTextColor(ContextCompat.getColor(this, R.color.success));
        }

        txtDetLight.setText(String.format(Locale.US, "%.1f Lux", report.getLightLux()));
        String lightCond = report.getLightCondition() != null ? report.getLightCondition()
                : SensorSnapshotHelper.classifyLight(report.getLightLux());
        txtDetLightCond.setText("Kondisi: " + lightCond);

        // AI & Follow Up Notes
        String aiNote = report.getAiConsistencyNote();
        if (aiNote != null && !aiNote.trim().isEmpty()) {
            txtDetAi.setText(aiNote.trim());
        } else {
            txtDetAi.setText("Laporan disimpan tanpa analisis AI otomatis.");
        }

        String followUp = report.getFollowUpNote();
        if (followUp != null && !followUp.trim().isEmpty()) {
            txtDetFollowUp.setText(followUp.trim());
            txtDetFollowUp.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
        } else {
            txtDetFollowUp.setText("Belum ada catatan tindak lanjut dari pengelola fasilitas.");
            txtDetFollowUp.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
        }

        // Load Hero Photo Async
        renderStatusHistory();
        if (report.getPhotoPath() != null && !report.getPhotoPath().isEmpty()) {
            ImageUtils.loadBitmapAsync(report.getPhotoPath(), 1080, 720, false, bitmap -> {
                if (bitmap != null) {
                    imgPhoto.setImageBitmap(bitmap);
                } else {
                    imgPhoto.setImageResource(R.drawable.ic_empty_reports);
                }
            });
        }
    }

    private void renderStatusHistory() {
        layoutStatusHistory.removeAllViews();
        List<StatusHistory> history = db.getStatusHistory(reportId);
        float d = getResources().getDisplayMetrics().density;

        if (history.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Belum ada riwayat status.");
            empty.setTextSize(12f);
            empty.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
            layoutStatusHistory.addView(empty);
            return;
        }

        // Tampilkan dari yang terbaru di atas (timeline).
        for (int i = history.size() - 1; i >= 0; i--) {
            StatusHistory h = history.get(i);
            boolean latest = (i == history.size() - 1);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = Math.round(10 * d);
            row.setLayoutParams(rowParams);

            TextView dot = new TextView(this);
            dot.setText("\u25CF");
            dot.setTextSize(latest ? 16f : 12f);
            dot.setTextColor(ContextCompat.getColor(this, statusColor(h.getStatus())));
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(
                    Math.round(22 * d), LinearLayout.LayoutParams.WRAP_CONTENT);
            dot.setLayoutParams(dotParams);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView title = new TextView(this);
            title.setText(h.getStatus() + (latest ? "  (terkini)" : ""));
            title.setTextSize(13f);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setTextColor(ContextCompat.getColor(this, statusColor(h.getStatus())));
            col.addView(title);

            TextView meta = new TextView(this);
            String by = (h.getChangedBy() != null && !h.getChangedBy().isEmpty()) ? " \u2022 oleh " + h.getChangedBy() : "";
            meta.setText(h.getChangedAt() + by);
            meta.setTextSize(11f);
            meta.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));
            col.addView(meta);

            if (h.getNote() != null && !h.getNote().trim().isEmpty()) {
                TextView note = new TextView(this);
                note.setText(h.getNote().trim());
                note.setTextSize(12f);
                note.setTextColor(ContextCompat.getColor(this, R.color.textPrimary));
                col.addView(note);
            }

            row.addView(dot);
            row.addView(col);
            layoutStatusHistory.addView(row);
        }
    }

    private int statusColor(String status) {
        if ("Selesai".equalsIgnoreCase(status)) return R.color.success;
        if ("Diproses".equalsIgnoreCase(status)) return R.color.warning;
        return R.color.danger;
    }

    private void showUpdateStatusDialog() {
        if (report == null || !session.isAdmin()) return;
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_update_status, null);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(view).create();

        Spinner spinnerStatus = view.findViewById(R.id.spinnerUpdateStatus);
        TextInputEditText editNote = view.findViewById(R.id.editUpdateNote);
        Button btnSave = view.findViewById(R.id.btnSaveStatus);
        Button btnCancel = view.findViewById(R.id.btnCancelStatus);

        String[] statuses = {"Menunggu", "Diproses", "Selesai"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, statuses);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerStatus.setAdapter(adapter);

        for (int i = 0; i < statuses.length; i++) {
            if (statuses[i].equalsIgnoreCase(report.getStatus())) {
                spinnerStatus.setSelection(i);
                break;
            }
        }

        if (report.getFollowUpNote() != null) {
            editNote.setText(report.getFollowUpNote());
        }

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnSave.setOnClickListener(v -> {
            String newStatus = spinnerStatus.getSelectedItem() != null
                    ? spinnerStatus.getSelectedItem().toString() : "Menunggu";
            String newNote = editNote.getText() != null ? editNote.getText().toString().trim() : "";

            if (db.updateReportStatus(reportId, newStatus, newNote, new com.its.laporlens.utils.SessionManager(this).getNama())) {
                Toast.makeText(DetailReportActivity.this, "Status laporan diperbarui: " + newStatus, Toast.LENGTH_SHORT).show();
                loadReportData();
            } else {
                Toast.makeText(DetailReportActivity.this, "Gagal memperbarui status", Toast.LENGTH_SHORT).show();
            }
            dialog.dismiss();
        });

        dialog.show();
    }

    private void openExternalMaps() {
        if (report == null) return;
        String label = Uri.encode(report.getTitle() != null ? report.getTitle() : "Lokasi Laporan ITS");
        Uri geoUri = Uri.parse(String.format(Locale.US,
                "geo:%f,%f?q=%f,%f(%s)",
                report.getLatitude(), report.getLongitude(),
                report.getLatitude(), report.getLongitude(), label));

        Intent mapIntent = new Intent(Intent.ACTION_VIEW, geoUri);
        mapIntent.setPackage("com.google.android.apps.maps");
        if (mapIntent.resolveActivity(getPackageManager()) != null) {
            startActivity(mapIntent);
        } else {
            // Fallback ke aplikasi peta generik bila Google Maps tidak terpasang
            Intent genericIntent = new Intent(Intent.ACTION_VIEW, geoUri);
            if (genericIntent.resolveActivity(getPackageManager()) != null) {
                startActivity(genericIntent);
            } else {
                Toast.makeText(this, "Tidak ada aplikasi peta eksternal yang tersedia", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void dialItsFacilityManager() {
        Intent dialIntent = new Intent(Intent.ACTION_DIAL);
        dialIntent.setData(Uri.parse("tel:" + getString(R.string.its_phone)));
        if (dialIntent.resolveActivity(getPackageManager()) != null) {
            startActivity(dialIntent);
        } else {
            Toast.makeText(this, "Aplikasi telepon tidak tersedia", Toast.LENGTH_SHORT).show();
        }
    }

    private void exportCurrentPdf() {
        if (report == null) return;
        Toast.makeText(this, "Membuat PDF laporan...", Toast.LENGTH_SHORT).show();
        ExportHelper.exportPdf(this, report, new ExportHelper.ExportCallback() {
            @Override
            public void onExportSuccess(Uri uri, String fileName) {
                ExportHelper.shareFile(
                        DetailReportActivity.this,
                        uri,
                        "application/pdf",
                        "Laporan LaporLens ITS - " + report.getTitle()
                );
            }

            @Override
            public void onExportError(String error) {
                Toast.makeText(DetailReportActivity.this, error, Toast.LENGTH_LONG).show();
            }
        });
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
