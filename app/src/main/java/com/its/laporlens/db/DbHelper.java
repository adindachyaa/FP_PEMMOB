package com.its.laporlens.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.its.laporlens.models.Report;

import java.util.ArrayList;
import java.util.List;

public class DbHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "laporlens.db";
    private static final int DATABASE_VERSION = 1;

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
                "password_hash TEXT NOT NULL" +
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
                "azimuth REAL," +
                "pitch REAL," +
                "roll REAL," +
                "light_lux REAL," +
                "light_condition TEXT," +
                "is_stable INTEGER DEFAULT 1," +
                "ai_consistency_note TEXT," +
                "created_at TEXT NOT NULL" +
                ")";

        db.execSQL(createUsersTable);
        db.execSQL(createReportsTable);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS reports");
        db.execSQL("DROP TABLE IF EXISTS users");
        onCreate(db);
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
        cv.put("azimuth", r.getAzimuth());
        cv.put("pitch", r.getPitch());
        cv.put("roll", r.getRoll());
        cv.put("light_lux", r.getLightLux());
        cv.put("light_condition", safeStr(r.getLightCondition(), "Indoor"));
        cv.put("is_stable", r.isStable() ? 1 : 0);
        cv.put("ai_consistency_note", safeStr(r.getAiConsistencyNote(), ""));
        cv.put("created_at", safeStr(r.getCreatedAt(), ""));

        return db.insert("reports", null, cv);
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
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("status", safeStr(status, "Menunggu"));
        cv.put("follow_up_note", note != null ? note.trim() : "");
        int rows = db.update("reports", cv, "id=?", new String[]{String.valueOf(id)});
        return rows > 0;
    }

    public boolean deleteReport(int id) {
        SQLiteDatabase db = this.getWritableDatabase();
        int rows = db.delete("reports", "id=?", new String[]{String.valueOf(id)});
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
        r.setAzimuth(c.getDouble(c.getColumnIndexOrThrow("azimuth")));
        r.setPitch(c.getDouble(c.getColumnIndexOrThrow("pitch")));
        r.setRoll(c.getDouble(c.getColumnIndexOrThrow("roll")));
        r.setLightLux(c.getDouble(c.getColumnIndexOrThrow("light_lux")));
        r.setLightCondition(safeStr(c.getString(c.getColumnIndexOrThrow("light_condition")), "Indoor"));
        r.setStable(c.getInt(c.getColumnIndexOrThrow("is_stable")) == 1);
        r.setAiConsistencyNote(c.getString(c.getColumnIndexOrThrow("ai_consistency_note")));
        r.setCreatedAt(safeStr(c.getString(c.getColumnIndexOrThrow("created_at")), ""));
        return r;
    }

    private String safeStr(String value, String fallback) {
        return (value != null && !value.trim().isEmpty()) ? value : fallback;
    }
}
