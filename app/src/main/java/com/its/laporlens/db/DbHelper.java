package com.its.laporlens.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.location.Location;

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
    private static final int DATABASE_VERSION = 6;

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_MAHASISWA = "mahasiswa";
    public static final String DEFAULT_ADMIN_NRP = "0000000001";

    public static final int UPSERT_UNCHANGED = 0;
    public static final int UPSERT_INSERTED = 1;
    public static final int UPSERT_UPDATED = 2;

    public static class UpsertResult {
        public final int action;
        public final int reportId;

        public UpsertResult(int action, int reportId) {
            this.action = action;
            this.reportId = reportId;
        }
    }

    public static class NearbyMatch {
        public final Report report;
        public final float distanceMeters;

        public NearbyMatch(Report report, float distanceMeters) {
            this.report = report;
            this.distanceMeters = distanceMeters;
        }
    }

    private static final String HISTORY_CREATE_SQL = "CREATE TABLE IF NOT EXISTS status_history (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "report_id INTEGER NOT NULL," +
            "status TEXT NOT NULL," +
            "note TEXT," +
            "changed_by TEXT," +
            "changed_at TEXT NOT NULL" +
            ")";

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

        String createReportsTable = "CREATE TABLE reports (" +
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
                "azimuth REAL DEFAULT 0," +
                "pitch REAL DEFAULT 0," +
                "roll REAL DEFAULT 0," +
                "light_lux REAL," +
                "light_condition TEXT," +
                "is_stable INTEGER DEFAULT 1," +
                "ai_consistency_note TEXT," +
                "weather_info TEXT," +
                "is_synced INTEGER DEFAULT 0," +
                "created_at TEXT NOT NULL" +
                ")";

        db.execSQL(createUsersTable);
        db.execSQL(createReportsTable);
        db.execSQL(HISTORY_CREATE_SQL);
        seedDefaultAdmin(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 3) {
            db.execSQL(HISTORY_CREATE_SQL);
        }
        if (oldVersion < 5) {
            safeAddColumn(db, "users", "role", "TEXT NOT NULL DEFAULT 'mahasiswa'");
            seedDefaultAdmin(db);
        }
        if (oldVersion < 6) {
            safeAddColumn(db, "reports", "azimuth", "REAL DEFAULT 0");
            safeAddColumn(db, "reports", "pitch", "REAL DEFAULT 0");
            safeAddColumn(db, "reports", "roll", "REAL DEFAULT 0");
            safeAddColumn(db, "reports", "is_stable", "INTEGER DEFAULT 1");
            safeAddColumn(db, "reports", "weather_info", "TEXT");
            safeAddColumn(db, "reports", "is_synced", "INTEGER DEFAULT 0");
            db.execSQL(HISTORY_CREATE_SQL);
            seedDefaultAdmin(db);
        }
    }

    private void safeAddColumn(SQLiteDatabase db, String table, String column, String definition) {
        try {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        } catch (Exception ignored) {
            // Kolom sudah ada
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
        values.put("role", ROLE_MAHASISWA);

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
        String createdAt = safeStr(r.getCreatedAt(), nowString());
        String status = safeStr(r.getStatus(), "Menunggu");

        ContentValues cv = new ContentValues();
        cv.put("reporter_nrp", safeStr(r.getReporterNrp(), "-"));
        cv.put("reporter_name", safeStr(r.getReporterName(), "Mahasiswa ITS"));
        cv.put("title", safeStr(r.getTitle(), "Laporan Fasilitas"));
        cv.put("category", safeStr(r.getCategory(), "Lainnya"));
        cv.put("urgency", safeStr(r.getUrgency(), "Sedang"));
        cv.put("description", safeStr(r.getDescription(), "-"));
        cv.put("status", status);
        cv.put("follow_up_note", r.getFollowUpNote());
        cv.put("photo_path", safeStr(r.getPhotoPath(), ""));
        cv.put("latitude", r.getLatitude());
        cv.put("longitude", r.getLongitude());
        cv.put("gps_accuracy", r.getGpsAccuracy());
        cv.put("is_mock_location", r.isMockLocation() ? 1 : 0);
        cv.put("address", safeStr(r.getAddress(), "Kampus ITS Sukolilo"));
        cv.put("azimuth", r.getAzimuth());
        cv.put("pitch", r.getPitch());
        cv.put("roll", r.getRoll());
        cv.put("light_lux", r.getLightLux());
        cv.put("light_condition", safeStr(r.getLightCondition(), "Indoor"));
        cv.put("is_stable", r.isStable() ? 1 : 0);
        cv.put("ai_consistency_note", safeStr(r.getAiConsistencyNote(), ""));
        cv.put("weather_info", safeStr(r.getWeatherInfo(), ""));
        cv.put("is_synced", r.isSynced() ? 1 : 0);
        cv.put("created_at", createdAt);

        long id = db.insert("reports", null, cv);
        if (id > 0) {
            addStatusHistory(db, (int) id, status, "Laporan dibuat", safeStr(r.getReporterName(), "Mahasiswa ITS"), createdAt);
        }
        return id;
    }

    /**
     * Memasukkan atau memperbarui laporan yang ditarik dari Google Sheets tanpa membuat duplikat.
     * Deduplikasi memakai pasangan (created_at + title).
     * Mengembalikan jumlah laporan baru atau yang statusnya diperbarui.
     */
    public int upsertSyncedReports(List<Report> remoteReports) {
        if (remoteReports == null || remoteReports.isEmpty()) return 0;
        SQLiteDatabase db = this.getWritableDatabase();
        int changedCount = 0;

        for (Report r : remoteReports) {
            if (r == null || r.getTitle() == null || r.getTitle().trim().isEmpty()) continue;
            String title = r.getTitle().trim();
            String createdAt = safeStr(r.getCreatedAt(), "");
            String remoteStatus = safeStr(r.getStatus(), "Menunggu");
            String remoteNote = r.getFollowUpNote() != null ? r.getFollowUpNote().trim() : "";

            Cursor c = null;
            try {
                if (!createdAt.isEmpty()) {
                    c = db.rawQuery(
                            "SELECT id, status, follow_up_note, photo_path FROM reports WHERE created_at=? AND title=? LIMIT 1",
                            new String[]{createdAt, title}
                    );
                } else {
                    c = db.rawQuery(
                            "SELECT id, status, follow_up_note, photo_path FROM reports WHERE title=? AND reporter_nrp=? LIMIT 1",
                            new String[]{title, safeStr(r.getReporterNrp(), "-")}
                    );
                }

                if (c != null && c.moveToFirst()) {
                    int existingId = c.getInt(0);
                    String localStatus = c.getString(1);
                    String localNote = c.getString(2);
                    String localPhoto = c.getString(3);
                    String remotePhoto = r.getPhotoPath() != null ? r.getPhotoPath().trim() : "";
                    boolean statusChanged = !remoteStatus.equalsIgnoreCase(localStatus != null ? localStatus : "");
                    boolean noteChanged = !remoteNote.equals(localNote != null ? localNote : "");
                    boolean photoAdded = (localPhoto == null || localPhoto.trim().isEmpty()) && !remotePhoto.isEmpty();
                    if (statusChanged || noteChanged || photoAdded) {
                        ContentValues upd = new ContentValues();
                        upd.put("status", remoteStatus);
                        upd.put("follow_up_note", remoteNote);
                        if (photoAdded) {
                            upd.put("photo_path", remotePhoto);
                        }
                        upd.put("is_synced", 1);
                        db.update("reports", upd, "id=?", new String[]{String.valueOf(existingId)});
                        if (statusChanged) {
                            addStatusHistory(db, existingId, remoteStatus, remoteNote, "Sinkron Cloud", nowString());
                        }
                        changedCount++;
                    }
                } else {
                    r.setSynced(true);
                    long newId = insertReport(r);
                    if (newId > 0) changedCount++;
                }
            } finally {
                if (c != null) c.close();
            }
        }
        return changedCount;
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

    public boolean markReportSynced(int id, boolean synced) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("is_synced", synced ? 1 : 0);
        int rows = db.update("reports", cv, "id=?", new String[]{String.valueOf(id)});
        return rows > 0;
    }

    public boolean deleteReport(int id) {
        SQLiteDatabase db = this.getWritableDatabase();
        int rows = db.delete("reports", "id=?", new String[]{String.valueOf(id)});
        db.delete("status_history", "report_id=?", new String[]{String.valueOf(id)});
        return rows > 0;
    }

    /**
     * Upsert laporan yang ditarik dari Google Sheets ke SQLite lokal tanpa duplikat.
     * Mencocokkan berdasarkan created_at + reporter_nrp + title.
     * Jika sudah ada dan status/catatan tindak lanjut berubah di Cloud, otomatis perbarui lokal.
     */
    public UpsertResult upsertReportFromCloud(Report cloud) {
        if (cloud == null || cloud.getTitle() == null || cloud.getTitle().trim().isEmpty()) {
            return new UpsertResult(UPSERT_UNCHANGED, -1);
        }

        SQLiteDatabase db = this.getWritableDatabase();
        Cursor c = null;
        try {
            String nrp = safeStr(cloud.getReporterNrp(), "-");
            String title = cloud.getTitle().trim();
            String createdAt = safeStr(cloud.getCreatedAt(), "");

            c = db.rawQuery(
                    "SELECT id, status, follow_up_note, photo_path FROM reports WHERE reporter_nrp=? AND title=?",
                    new String[]{nrp, title}
            );
            if (c != null && c.moveToFirst()) {
                int existingId = c.getInt(0);
                String localStatus = safeStr(c.getString(1), "Menunggu");
                String localNote = c.getString(2) != null ? c.getString(2).trim() : "";
                String localPhoto = c.getString(3) != null ? c.getString(3).trim() : "";

                String cloudStatus = safeStr(cloud.getStatus(), "Menunggu");
                String cloudNote = cloud.getFollowUpNote() != null ? cloud.getFollowUpNote().trim() : "";
                String cloudPhoto = cloud.getPhotoPath() != null ? cloud.getPhotoPath().trim() : "";

                boolean photoNeedsFill = localPhoto.isEmpty() && !cloudPhoto.isEmpty();
                boolean statusChanged = !localStatus.equalsIgnoreCase(cloudStatus) || !localNote.equals(cloudNote);

                if (statusChanged || photoNeedsFill) {
                    ContentValues cv = new ContentValues();
                    cv.put("status", cloudStatus);
                    cv.put("follow_up_note", cloudNote);
                    if (photoNeedsFill) cv.put("photo_path", cloudPhoto);
                    cv.put("is_synced", 1);
                    db.update("reports", cv, "id=?", new String[]{String.valueOf(existingId)});
                    if (statusChanged) {
                        addStatusHistory(db, existingId, cloudStatus, cloudNote, "Sinkronisasi Cloud", nowString());
                        return new UpsertResult(UPSERT_UPDATED, existingId);
                    }
                    return new UpsertResult(UPSERT_UNCHANGED, existingId);
                } else {
                    markReportSynced(existingId, true);
                    return new UpsertResult(UPSERT_UNCHANGED, existingId);
                }
            }
        } finally {
            if (c != null) c.close();
        }

        cloud.setSynced(true);
        long newId = insertReport(cloud);
        return newId > 0
                ? new UpsertResult(UPSERT_INSERTED, (int) newId)
                : new UpsertResult(UPSERT_UNCHANGED, -1);
    }

    /**
     * Cari laporan aktif (belum Selesai) terdekat dalam radiusMeters dari koordinat (lat, lng).
     */
    public NearbyMatch findNearestOpenReport(double lat, double lng, double radiusMeters, int excludeId) {
        if (lat == 0.0 && lng == 0.0) return null;
        List<Report> all = getAllReports();
        NearbyMatch best = null;
        float[] dist = new float[1];

        for (Report r : all) {
            if (r.getId() == excludeId) continue;
            if ("Selesai".equalsIgnoreCase(r.getStatus())) continue;
            if (r.getLatitude() == 0.0 && r.getLongitude() == 0.0) continue;

            Location.distanceBetween(lat, lng, r.getLatitude(), r.getLongitude(), dist);
            if (dist[0] <= radiusMeters) {
                if (best == null || dist[0] < best.distanceMeters) {
                    best = new NearbyMatch(r, dist[0]);
                }
            }
        }
        return best;
    }

    /**
     * Cek apakah suatu laporan memiliki laporan lain (minimal 1 tetangga -> total >= 2 laporan)
     * di dalam radiusMeters (untuk memicu double getar peringatan klaster pada Role Admin).
     */
    public boolean hasNearbyNeighborReport(Report target, double radiusMeters) {
        if (target == null || (target.getLatitude() == 0.0 && target.getLongitude() == 0.0)) return false;
        List<Report> all = getAllReports();
        float[] dist = new float[1];
        for (Report other : all) {
            if (other.getId() == target.getId()) continue;
            if (other.getLatitude() == 0.0 && other.getLongitude() == 0.0) continue;
            Location.distanceBetween(
                    target.getLatitude(), target.getLongitude(),
                    other.getLatitude(), other.getLongitude(),
                    dist
            );
            if (dist[0] <= radiusMeters) {
                return true;
            }
        }
        return false;
    }

    private static String nowString() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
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

        r.setAzimuth(getDoubleOrDefault(c, "azimuth", 0.0));
        r.setPitch(getDoubleOrDefault(c, "pitch", 0.0));
        r.setRoll(getDoubleOrDefault(c, "roll", 0.0));
        r.setLightLux(c.getDouble(c.getColumnIndexOrThrow("light_lux")));
        r.setLightCondition(safeStr(c.getString(c.getColumnIndexOrThrow("light_condition")), "Indoor"));
        r.setStable(getIntOrDefault(c, "is_stable", 1) == 1);
        r.setAiConsistencyNote(c.getString(c.getColumnIndexOrThrow("ai_consistency_note")));
        r.setWeatherInfo(getStringOrDefault(c, "weather_info", ""));
        r.setSynced(getIntOrDefault(c, "is_synced", 0) == 1);
        r.setCreatedAt(safeStr(c.getString(c.getColumnIndexOrThrow("created_at")), ""));
        return r;
    }

    private double getDoubleOrDefault(Cursor c, String col, double fallback) {
        int idx = c.getColumnIndex(col);
        return idx >= 0 && !c.isNull(idx) ? c.getDouble(idx) : fallback;
    }

    private int getIntOrDefault(Cursor c, String col, int fallback) {
        int idx = c.getColumnIndex(col);
        return idx >= 0 && !c.isNull(idx) ? c.getInt(idx) : fallback;
    }

    private String getStringOrDefault(Cursor c, String col, String fallback) {
        int idx = c.getColumnIndex(col);
        return idx >= 0 && !c.isNull(idx) ? c.getString(idx) : fallback;
    }

    private String safeStr(String value, String fallback) {
        return (value != null && !value.trim().isEmpty()) ? value : fallback;
    }
}
