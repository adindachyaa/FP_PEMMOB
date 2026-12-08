package com.its.laporlens.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.its.laporlens.activities.LoginActivity;
import com.its.laporlens.models.Report;
import com.its.laporlens.models.StatusHistory;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class DbHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "laporlens.db";
    private static final int DATABASE_VERSION = 5;

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_MAHASISWA = "mahasiswa";
    public static final String DEFAULT_ADMIN_NRP = "0000000001";

    private static final String HISTORY_CREATE_SQL = "CREATE TABLE status_history (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "report_id INTEGER NOT NULL," +
            "status TEXT NOT NULL," +
            "note TEXT," +
            "changed_by TEXT," +
            "changed_at TEXT NOT NULL" +
            ")";

    private static final String REPORTS_CREATE_SQL = "CREATE TABLE reports (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "reporter_nrp TEXT NOT NULL," +
            "reporter_name TEXT NOT NULL," +
            "title TEXT NOT NULL," +
            "category TEXT NOT NULL," +
            "urgency TEXT NOT NULL," +
            "description TEXT NOT NULL," +
            "status TEXT NOT NULL DEFAULT 'Menunggu'," +
            "follow_up_note TEXT," +
            "photo_path TEXT NOT NULL," +
            "latitude REAL," +
            "longitude REAL," +
            "gps_accuracy REAL," +
            "is_mock_location INTEGER DEFAULT 0," +
            "address TEXT," +
            "light_lux REAL," +
            "light_condition TEXT," +
            "ai_consistency_note TEXT," +
            "created_at TEXT NOT NULL" +
            ")";

    // Kolom yang dipertahankan saat migrasi (tanpa pitch, roll, is_stable, azimuth)
    private static final String REPORTS_COLUMNS =
            "id, reporter_nrp, reporter_name, title, category, urgency, description, status, follow_up_note, " +
            "photo_path, latitude, longitude, gps_accuracy, is_mock_location, address, " +
            "light_lux, light_condition, ai_consistency_note, created_at";

    public DbHelper(Context context) {
        super(context.getApplicationContext(), DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String createUsersTable = "CREATE TABLE users (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "nrp TEXT UNIQUE NOT NULL," +
                "nama TEXT NOT NULL," +
                "departemen TEXT NOT NULL," +
                "password_hash TEXT NOT NULL," +
                "role TEXT NOT NULL DEFAULT 'mahasiswa'" +
                ")";

        String createReportsTable = REPORTS_CREATE_SQL;

        db.execSQL(createUsersTable);
        db.execSQL(createReportsTable);
        db.execSQL(HISTORY_CREATE_SQL);
        seedDefaultAdmin(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Migrasi bertahap tanpa menghapus data pengguna/laporan.
        if (oldVersion < 2) {
            // v1 -> v2: hapus kolom pitch, roll, is_stable (diganti fitur Mic).
            db.beginTransaction();
            try {
                db.execSQL("ALTER TABLE reports RENAME TO reports_old");
                db.execSQL(REPORTS_CREATE_SQL);
                db.execSQL("INSERT INTO reports (" + REPORTS_COLUMNS + ") SELECT " + REPORTS_COLUMNS + " FROM reports_old");
                db.execSQL("DROP TABLE reports_old");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        if (oldVersion < 3) {
            // v2 -> v3: tabel riwayat status + isi awal dari data laporan yang sudah ada.
            db.beginTransaction();
            try {
                db.execSQL(HISTORY_CREATE_SQL);
                db.execSQL("INSERT INTO status_history (report_id, status, note, changed_by, changed_at) " +
                        "SELECT id, 'Menunggu', 'Laporan dibuat', reporter_name, created_at FROM reports ORDER BY id");
                db.execSQL("INSERT INTO status_history (report_id, status, note, changed_by, changed_at) " +
                        "SELECT id, status, follow_up_note, 'Pengelola', created_at FROM reports " +
                        "WHERE status <> 'Menunggu' ORDER BY id");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        if (oldVersion < 4) {
            // v3 -> v4: hapus kolom azimuth (kompas dihapus).
            db.beginTransaction();
            try {
                db.execSQL("ALTER TABLE reports RENAME TO reports_old");
                db.execSQL(REPORTS_CREATE_SQL);
                db.execSQL("INSERT INTO reports (" + REPORTS_COLUMNS + ") SELECT " + REPORTS_COLUMNS + " FROM reports_old");
                db.execSQL("DROP TABLE reports_old");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        if (oldVersion < 5) {
            // v4 -> v5: tambah kolom role pada users + akun admin bawaan.
            db.beginTransaction();
            try {
                db.execSQL("ALTER TABLE users ADD COLUMN role TEXT NOT NULL DEFAULT 'mahasiswa'");
                seedDefaultAdmin(db);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    private void seedDefaultAdmin(SQLiteDatabase db) {
        ContentValues admin = new ContentValues();
        admin.put("nrp", DEFAULT_ADMIN_NRP);
        admin.put("nama", "Admin Pengelola ITS");
        admin.put("departemen", "Sarana & Prasarana ITS");
        admin.put("password_hash", LoginActivity.hashPassword("admin123"));
        admin.put("role", ROLE_ADMIN);
        db.insertWithOnConflict("users", null, admin, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public String getUserRole(String nrp) {
        if (nrp == null || nrp.trim().isEmpty()) return ROLE_MAHASISWA;
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT role FROM users WHERE nrp=?", new String[]{nrp.trim()});
            if (cursor != null && cursor.moveToFirst()) {
                String role = cursor.getString(0);
                if (role != null && !role.trim().isEmpty()) return role.trim();
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        return ROLE_MAHASISWA;
    }

    public boolean isNrpExists(String nrp) {
        if (nrp == null || nrp.trim().isEmpty()) return false;
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT id FROM users WHERE nrp=?", new String[]{nrp.trim()});
            return cursor != null && cursor.getCount() > 0;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    public boolean registerUser(String nrp, String nama, String departemen, String passwordHash) {
        if (nrp == null || nama == null || departemen == null || passwordHash == null) return false;
        if (isNrpExists(nrp)) return false;

        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("nrp", nrp.trim());
        values.put("nama", nama.trim());
        values.put("departemen", departemen.trim());
        values.put("password_hash", passwordHash);

        long result = db.insert("users", null, values);
        return result != -1;
    }

    public boolean checkLogin(String nrp, String passwordHash) {
        if (nrp == null || passwordHash == null) return false;
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                    "SELECT id FROM users WHERE nrp=? AND password_hash=?",
                    new String[]{nrp.trim(), passwordHash}
            );
            return cursor != null && cursor.getCount() > 0;
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    public String[] getUserDetails(String nrp) {
        String[] details = new String[]{"Mahasiswa ITS", "Teknik Informatika"};
        if (nrp == null) return details;
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT nama, departemen FROM users WHERE nrp=?", new String[]{nrp.trim()});
            if (cursor != null && cursor.moveToFirst()) {
                String nama = cursor.getString(0);
                String dept = cursor.getString(1);
                if (nama != null && !nama.isEmpty()) details[0] = nama;
                if (dept != null && !dept.isEmpty()) details[1] = dept;
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        return details;
    }

    public long insertReport(Report r) {
        if (r == null) return -1;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("reporter_nrp", safeStr(r.getReporterNrp(), "-"));
        cv.put("reporter_name", safeStr(r.getReporterName(), "Mahasiswa ITS"));
        cv.put("title", safeStr(r.getTitle(), "Laporan Fasilitas"));
        cv.put("category", safeStr(r.getCategory(), "Lainnya"));
        cv.put("urgency", safeStr(r.getUrgency(), "Sedang"));
        cv.put("description", safeStr(r.getDescription(), "-"));
        cv.put("status", safeStr(r.getStatus(), "Menunggu"));
        cv.put("follow_up_note", r.getFollowUpNote());
        cv.put("photo_path", safeStr(r.getPhotoPath(), ""));
        cv.put("latitude", r.getLatitude());
        cv.put("longitude", r.getLongitude());
        cv.put("gps_accuracy", r.getGpsAccuracy());
        cv.put("is_mock_location", r.isMockLocation() ? 1 : 0);
        cv.put("address", safeStr(r.getAddress(), "Kampus ITS Sukolilo"));
        cv.put("light_lux", r.getLightLux());
        cv.put("light_condition", safeStr(r.getLightCondition(), "Indoor"));
        cv.put("ai_consistency_note", safeStr(r.getAiConsistencyNote(), ""));
        cv.put("created_at", safeStr(r.getCreatedAt(), ""));

        long newId = db.insert("reports", null, cv);
        if (newId != -1) {
            addStatusHistory(db, (int) newId, safeStr(r.getStatus(), "Menunggu"), "Laporan dibuat",
                    safeStr(r.getReporterName(), "Mahasiswa ITS"), safeStr(r.getCreatedAt(), nowString()));
        }
        return newId;
    }

    public List<Report> getAllReports() {
        List<Report> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT * FROM reports ORDER BY id DESC", null);
            if (cursor != null && cursor.moveToFirst()) {
                do {
                    list.add(cursorToReport(cursor));
                } while (cursor.moveToNext());
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        return list;
    }

    public Report getReportById(int id) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = null;
        try {
            cursor = db.rawQuery("SELECT * FROM reports WHERE id=?", new String[]{String.valueOf(id)});
            if (cursor != null && cursor.moveToFirst()) {
                return cursorToReport(cursor);
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        return null;
    }

    public boolean updateReportStatus(int id, String status, String note) {
        return updateReportStatus(id, status, note, null);
    }

    /** Ubah status + catat ke riwayat status (changedBy = nama pengubah). */
    public boolean updateReportStatus(int id, String status, String note, String changedBy) {
        SQLiteDatabase db = this.getWritableDatabase();
        String safeStatus = safeStr(status, "Menunggu");
        String safeNote = note != null ? note.trim() : "";
        ContentValues cv = new ContentValues();
        cv.put("status", safeStatus);
        cv.put("follow_up_note", safeNote);
        int rows = db.update("reports", cv, "id=?", new String[]{String.valueOf(id)});
        if (rows > 0) {
            addStatusHistory(db, id, safeStatus, safeNote, safeStr(changedBy, "Pengelola"), nowString());
        }
        return rows > 0;
    }

    private void addStatusHistory(SQLiteDatabase db, int reportId, String status, String note,
                                  String changedBy, String changedAt) {
        ContentValues h = new ContentValues();
        h.put("report_id", reportId);
        h.put("status", status);
        h.put("note", note);
        h.put("changed_by", changedBy);
        h.put("changed_at", changedAt);
        db.insert("status_history", null, h);
    }

    /** Riwayat status laporan, urut dari yang paling lama ke terbaru. */
    public List<StatusHistory> getStatusHistory(int reportId) {
        List<StatusHistory> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT id, report_id, status, note, changed_by, changed_at " +
                    "FROM status_history WHERE report_id=? ORDER BY id ASC", new String[]{String.valueOf(reportId)});
            while (c != null && c.moveToNext()) {
                StatusHistory h = new StatusHistory();
                h.setId(c.getInt(0));
                h.setReportId(c.getInt(1));
                h.setStatus(c.getString(2));
                h.setNote(c.getString(3));
                h.setChangedBy(c.getString(4));
                h.setChangedAt(c.getString(5));
                list.add(h);
            }
        } finally {
            if (c != null) c.close();
        }
        return list;
    }

    private static String nowString() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    }

    public boolean deleteReport(int id) {
        SQLiteDatabase db = this.getWritableDatabase();
        int rows = db.delete("reports", "id=?", new String[]{String.valueOf(id)});
        db.delete("status_history", "report_id=?", new String[]{String.valueOf(id)});
        return rows > 0;
    }

    private Report cursorToReport(Cursor c) {
        Report r = new Report();
        r.setId(c.getInt(c.getColumnIndexOrThrow("id")));
        r.setReporterNrp(safeStr(c.getString(c.getColumnIndexOrThrow("reporter_nrp")), "-"));
        r.setReporterName(safeStr(c.getString(c.getColumnIndexOrThrow("reporter_name")), "Mahasiswa ITS"));
        r.setTitle(safeStr(c.getString(c.getColumnIndexOrThrow("title")), "Laporan Fasilitas"));
        r.setCategory(safeStr(c.getString(c.getColumnIndexOrThrow("category")), "Lainnya"));
        r.setUrgency(safeStr(c.getString(c.getColumnIndexOrThrow("urgency")), "Sedang"));
        r.setDescription(safeStr(c.getString(c.getColumnIndexOrThrow("description")), ""));
        r.setStatus(safeStr(c.getString(c.getColumnIndexOrThrow("status")), "Menunggu"));
        r.setFollowUpNote(c.getString(c.getColumnIndexOrThrow("follow_up_note")));
        r.setPhotoPath(safeStr(c.getString(c.getColumnIndexOrThrow("photo_path")), ""));
        r.setLatitude(c.getDouble(c.getColumnIndexOrThrow("latitude")));
        r.setLongitude(c.getDouble(c.getColumnIndexOrThrow("longitude")));
        r.setGpsAccuracy(c.getDouble(c.getColumnIndexOrThrow("gps_accuracy")));
        r.setMockLocation(c.getInt(c.getColumnIndexOrThrow("is_mock_location")) == 1);
        r.setAddress(safeStr(c.getString(c.getColumnIndexOrThrow("address")), ""));
        r.setLightLux(c.getDouble(c.getColumnIndexOrThrow("light_lux")));
        r.setLightCondition(safeStr(c.getString(c.getColumnIndexOrThrow("light_condition")), "Indoor"));
        r.setAiConsistencyNote(c.getString(c.getColumnIndexOrThrow("ai_consistency_note")));
        r.setCreatedAt(safeStr(c.getString(c.getColumnIndexOrThrow("created_at")), ""));
        return r;
    }

    private String safeStr(String value, String fallback) {
        return (value != null && !value.trim().isEmpty()) ? value : fallback;
    }
}
