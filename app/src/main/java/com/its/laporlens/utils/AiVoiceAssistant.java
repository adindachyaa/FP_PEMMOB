package com.its.laporlens.utils;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.its.laporlens.BuildConfig;
import com.its.laporlens.models.Report;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asisten suara: memahami pertanyaan (hasil speech-to-text) seperti
 * "disekitarku ada laporan apa?", "berikan aku laporan hari ini",
 * atau "laporan mengenai kursi rusak", lalu menjawab berdasarkan data laporan.
 *
 * Filter (lokasi / tanggal / status / topik) dijalankan secara lokal. Jika GEMINI_API_KEY terisi,
 * hasil filter dikirim ke Gemini untuk dirangkai menjadi jawaban natural; jika tidak, dipakai jawaban lokal.
 */
public class AiVoiceAssistant {

    private static final String TAG = "AiVoiceAssistant";
    private static final float NEARBY_RADIUS_M = 500f;
    private static final int MAX_LIST = 10;
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onAnswer(String answer, boolean fromGemini);
    }

    public static class ReportDraft {
        public final String title;
        public final String category;
        public final String urgency;
        public final String description;

        public ReportDraft(String title, String category, String urgency, String description) {
            this.title = title;
            this.category = category;
            this.urgency = urgency;
            this.description = description;
        }
    }

    public interface DraftCallback {
        void onDraftReady(ReportDraft draft, String message, boolean fromGemini);
    }

    /** Deteksi apakah pengguna ingin membuat draf laporan baru lewat suara/chat. */
    public static boolean isCreateReportIntent(String question) {
        if (question == null) return false;
        String lower = question.trim().toLowerCase(Locale.US);
        if (lower.isEmpty()) return false;
        // Jangan salah tangkap pertanyaan pencarian laporan
        if (containsAny(lower, "berikan aku laporan", "ada laporan apa", "tampilkan laporan",
                "cari laporan", "laporan hari ini", "laporan kemarin", "laporan mengenai", "disekitarku", "di sekitarku")) {
            return false;
        }
        return containsAny(lower,
                "buatkan laporan", "buat laporan", "bikin laporan", "bikinkan laporan",
                "tolong lapor", "mau lapor", "ingin lapor", "saya lapor", "aku lapor",
                "laporkan ", "draf laporan", "draft laporan")
                || lower.startsWith("lapor ");
    }

    /**
     * Membuat draf laporan (Judul, Kategori, Urgensi, Deskripsi) dari ucapan/teks pengguna.
     * Menggunakan Gemini 2.5 Flash jika GEMINI_API_KEY terisi, dengan fallback lokal otomatis.
     */
    public static void generateReportDraft(String spokenText, DraftCallback callback) {
        final String raw = spokenText == null ? "" : spokenText.trim();
        final ReportDraft localDraft = buildLocalDraft(raw);

        String apiKey = BuildConfig.GEMINI_API_KEY;
        if (apiKey == null || apiKey.trim().isEmpty()) {
            callback.onDraftReady(localDraft, formatDraftMessage(localDraft), false);
            return;
        }

        executor.execute(() -> {
            ReportDraft aiDraft = requestGeminiDraft(apiKey.trim(), raw);
            if (aiDraft != null) {
                mainHandler.post(() -> callback.onDraftReady(aiDraft, formatDraftMessage(aiDraft), true));
            } else {
                mainHandler.post(() -> callback.onDraftReady(localDraft, formatDraftMessage(localDraft), false));
            }
        });
    }

    private static ReportDraft requestGeminiDraft(String apiKey, String spokenText) {
        HttpURLConnection conn = null;
        try {
            String prompt = "Anda adalah asisten pelaporan fasilitas kampus LaporLens ITS. "
                    + "Ubah ucapan mahasiswa berikut menjadi draf laporan terstruktur: \"" + spokenText + "\". "
                    + "Aturan: "
                    + "1) title: judul singkat maksimal 8 kata bahasa Indonesia. "
                    + "2) category: pilih HANYA salah satu dari \"Listrik & Lampu\", \"Jalan & Lantai\", \"Sanitasi\", \"Furnitur\", \"Lainnya\". "
                    + "3) urgency: pilih HANYA salah satu dari \"Ringan\", \"Sedang\", \"Darurat\". "
                    + "4) description: 2 kalimat bahasa Indonesia formal dan objektif menjelaskan masalahnya. "
                    + "Balas HANYA dengan JSON murni tanpa markdown: "
                    + "{\"title\":\"...\",\"category\":\"...\",\"urgency\":\"...\",\"description\":\"...\"}";

            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);

            JSONObject body = new JSONObject().put("contents",
                    new JSONArray().put(new JSONObject().put("parts",
                            new JSONArray().put(new JSONObject().put("text", prompt)))));

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            if (conn.getResponseCode() != 200) {
                Log.w(TAG, "Gemini draft HTTP " + conn.getResponseCode());
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line.trim());
            }
            String rawText = new JSONObject(sb.toString()).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim();

            String cleaned = rawText.replace("```json", "").replace("```", "").trim();
            int start = cleaned.indexOf('{');
            int end = cleaned.lastIndexOf('}');
            if (start >= 0 && end > start) cleaned = cleaned.substring(start, end + 1);

            JSONObject obj = new JSONObject(cleaned);
            String title = obj.optString("title", "").trim();
            String category = normalizeCategory(obj.optString("category", "Lainnya"));
            String urgency = normalizeUrgency(obj.optString("urgency", "Sedang"));
            String desc = obj.optString("description", "").trim();
            if (title.isEmpty() || desc.isEmpty()) return null;
            return new ReportDraft(title, category, urgency, desc);
        } catch (Exception e) {
            Log.e(TAG, "Gemini draft generation failed", e);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static ReportDraft buildLocalDraft(String spokenText) {
        String lower = spokenText.toLowerCase(Locale.US);

        String category = "Lainnya";
        if (containsAny(lower, "lampu", "listrik", "kabel", "stop kontak", "saklar", "konslet", "proyektor", "ac ", " ac", "kipas", "gelap", "mati")) {
            category = "Listrik & Lampu";
        } else if (containsAny(lower, "jalan", "lantai", "paving", "tangga", "licin", "retak", "berlubang", "lubang", "trotoar", "parkir", "genangan")) {
            category = "Jalan & Lantai";
        } else if (containsAny(lower, "toilet", "wc", "air", "kran", "keran", "wastafel", "pipa", "bocor", "mampet", "saluran", "sampah", "bau")) {
            category = "Sanitasi";
        } else if (containsAny(lower, "kursi", "meja", "pintu", "jendela", "kaca", "papan", "lemari", "bangku", "gagang", "kunci", "plafon")) {
            category = "Furnitur";
        }

        String urgency = "Sedang";
        if (containsAny(lower, "darurat", "bahaya", "berbahaya", "konslet", "api", "asap", "parah", "ambruk", "pecah", "banjir", "tersengat")) {
            urgency = "Darurat";
        } else if (containsAny(lower, "ringan", "kecil", "kusam", "sedikit", "kotor")) {
            urgency = "Ringan";
        }

        // Bersihkan frasa perintah di awal untuk dijadikan judul
        String core = spokenText
                .replaceAll("(?i)^(tolong\\s+)?(buatkan|buat|bikin|bikinkan|draf|draft)\\s+(aku\\s+|saya\\s+)?laporan\\s*(mengenai|tentang|soal|,|:)?\\s*", "")
                .replaceAll("(?i)^(tolong\\s+|saya\\s+|aku\\s+)?(mau\\s+|ingin\\s+)?(laporkan|lapor)\\s*(mengenai|tentang|soal|,|:)?\\s*", "")
                .trim();
        if (core.isEmpty()) core = "Kerusakan Fasilitas Kampus ITS";

        String title = core.length() > 52 ? core.substring(0, 52).trim() : core;
        title = Character.toUpperCase(title.charAt(0)) + title.substring(1);

        String capCore = Character.toUpperCase(core.charAt(0)) + core.substring(1);
        if (!capCore.endsWith(".")) capCore += ".";
        String desc = "Dilaporkan kerusakan fasilitas kampus: " + capCore
                + " Mohon pengecekan dan tindak lanjut oleh tim pengelola sarana ITS.";

        return new ReportDraft(title, category, urgency, desc);
    }

    private static String formatDraftMessage(ReportDraft d) {
        return "Saya sudah menyiapkan draf laporan untukmu:\n\n"
                + "• Judul: " + d.title + "\n"
                + "• Kategori: " + d.category + "\n"
                + "• Urgensi: " + d.urgency + "\n"
                + "• Deskripsi: " + d.description + "\n\n"
                + "Tekan tombol di bawah untuk langsung mengisinya ke form laporan, lalu tinggal ambil foto bukti.";
    }

    private static String normalizeCategory(String raw) {
        if (raw == null) return "Lainnya";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.contains("listrik") || s.contains("lampu")) return "Listrik & Lampu";
        if (s.contains("jalan") || s.contains("lantai") || s.contains("parkir")) return "Jalan & Lantai";
        if (s.contains("sanitasi") || s.contains("air") || s.contains("toilet")) return "Sanitasi";
        if (s.contains("furnitur") || s.contains("kursi") || s.contains("meja")) return "Furnitur";
        return "Lainnya";
    }

    private static String normalizeUrgency(String raw) {
        if (raw == null) return "Sedang";
        String s = raw.trim().toLowerCase(Locale.US);
        if (s.contains("darurat") || s.contains("tinggi")) return "Darurat";
        if (s.contains("ringan") || s.contains("rendah")) return "Ringan";
        return "Sedang";
    }

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "laporan", "lapor", "berikan", "beri", "berikanlah", "aku", "saya", "tolong", "dong", "ada", "apa",
            "saja", "aja", "di", "disekitarku", "sekitarku", "sekitar", "sekitarnya", "dekat", "terdekat", "sini",
            "disini", "hari", "ini", "ya", "yang", "mengenai", "tentang", "soal", "tampilkan", "tunjukkan",
            "tunjukan", "lihat", "cari", "carikan", "semua", "kemarin", "rusak", "kerusakan", "dengan", "dan",
            "untuk", "ke", "dari", "saat", "sekarang", "masalah", "nama", "mana", "apakah", "minta", "kasih",
            "tunjuk", "selesai", "diproses", "proses", "menunggu", "darurat", "kah", "sebuah", "para", "tadi",
            "lokasiku", "posisiku", "sedang", "masih", "udah", "sudah", "belum", "berapa", "jumlah", "kita",
            "yg", "ga", "gk", "ku", "mu", "ni", "tu", "si", "lo", "lu", "ok", "oh", "di", "ke", "ya", "an"
    ));

    public static void ask(String question, List<Report> allReports, Location userLocation, Callback callback) {
        final String q = question == null ? "" : question.trim();
        if (q.isEmpty()) {
            callback.onAnswer("Saya belum mendengar pertanyaanmu. Coba ucapkan lagi.", false);
            return;
        }
        final List<Report> reports = allReports != null ? allReports : new ArrayList<Report>();
        final String lower = q.toLowerCase(Locale.US);

        boolean wantNearby = containsAny(lower, "sekitar", "dekat", "disini", "di sini", "lokasiku", "posisiku", "sini");
        boolean wantToday = lower.contains("hari ini") || lower.contains("hari ni");
        boolean wantYesterday = lower.contains("kemarin");
        String statusFilter = null;
        if (containsAny(lower, "selesai")) statusFilter = "Selesai";
        else if (containsAny(lower, "diproses", "sedang proses", "proses")) statusFilter = "Diproses";
        else if (containsAny(lower, "menunggu")) statusFilter = "Menunggu";
        boolean wantUrgent = lower.contains("darurat");
        List<String> topics = extractTopics(lower);

        List<Report> result = new ArrayList<>(reports);
        List<String> filterDesc = new ArrayList<>();
        final boolean[] noLocation = {false};

        if (wantToday || wantYesterday) {
            Calendar cal = Calendar.getInstance();
            if (wantYesterday && !wantToday) cal.add(Calendar.DAY_OF_YEAR, -1);
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
            List<Report> tmp = new ArrayList<>();
            for (Report r : result) {
                if (r.getCreatedAt() != null && r.getCreatedAt().startsWith(day)) tmp.add(r);
            }
            result = tmp;
            filterDesc.add(wantToday ? "hari ini" : "kemarin");
        }

        if (statusFilter != null) {
            List<Report> tmp = new ArrayList<>();
            for (Report r : result) {
                if (statusFilter.equalsIgnoreCase(r.getStatus())) tmp.add(r);
            }
            result = tmp;
            filterDesc.add("status " + statusFilter);
        }

        if (wantUrgent) {
            List<Report> tmp = new ArrayList<>();
            for (Report r : result) {
                if ("Darurat".equalsIgnoreCase(r.getUrgency())) tmp.add(r);
            }
            result = tmp;
            filterDesc.add("urgensi Darurat");
        }

        if (!topics.isEmpty()) {
            final List<String> fTopics = topics;
            List<Report> tmp = new ArrayList<>();
            for (Report r : result) {
                if (topicScore(r, fTopics) > 0) tmp.add(r);
            }
            Collections.sort(tmp, (a, b) -> topicScore(b, fTopics) - topicScore(a, fTopics));
            result = tmp;
            filterDesc.add("topik \"" + join(topics) + "\"");
        }

        final float[] distances = new float[result.size()];
        boolean hasDistances = false;
        if (wantNearby) {
            if (userLocation == null) {
                noLocation[0] = true;
            } else {
                List<Report> tmp = new ArrayList<>();
                final List<float[]> dists = new ArrayList<>();
                for (Report r : result) {
                    if (r.getLatitude() == 0.0 && r.getLongitude() == 0.0) continue;
                    float[] out = new float[1];
                    Location.distanceBetween(userLocation.getLatitude(), userLocation.getLongitude(),
                            r.getLatitude(), r.getLongitude(), out);
                    if (out[0] <= NEARBY_RADIUS_M) {
                        tmp.add(r);
                        dists.add(out);
                    }
                }
                // urutkan berdasarkan jarak terdekat
                Integer[] idx = new Integer[tmp.size()];
                for (int i = 0; i < idx.length; i++) idx[i] = i;
                Arrays.sort(idx, (a, b) -> Float.compare(dists.get(a)[0], dists.get(b)[0]));
                List<Report> sorted = new ArrayList<>();
                for (int i = 0; i < idx.length && i < distances.length; i++) {
                    sorted.add(tmp.get(idx[i]));
                    distances[i] = dists.get(idx[i])[0];
                }
                result = sorted;
                hasDistances = true;
                filterDesc.add("radius " + (int) NEARBY_RADIUS_M + " m dari posisimu");
            }
        }

        if (noLocation[0]) {
            callback.onAnswer("Lokasimu belum terdeteksi, jadi saya belum bisa mencari laporan di sekitarmu. "
                    + "Pastikan izin lokasi aktif dan tunggu GPS terkunci, lalu coba lagi.", false);
            return;
        }

        // Tanpa filter apa pun: tampilkan laporan terbaru.
        boolean noFilter = filterDesc.isEmpty();
        if (noFilter) {
            filterDesc.add("terbaru");
            result = new ArrayList<>(reports);
        }

        final String filterText = join(filterDesc);
        final List<Report> finalResult = result;
        final float[] finalDistances = distances;
        final boolean finalHasDist = hasDistances;
        final String localAnswer = buildLocalAnswer(finalResult, filterText, finalHasDist, finalDistances);

        String apiKey = BuildConfig.GEMINI_API_KEY;
        if (finalResult.isEmpty() || apiKey == null || apiKey.trim().isEmpty()) {
            callback.onAnswer(localAnswer, false);
            return;
        }

        executor.execute(() -> {
            String ai = askGemini(apiKey.trim(), q, filterText, finalResult, finalHasDist, finalDistances);
            if (ai != null && !ai.isEmpty()) {
                mainHandler.post(() -> callback.onAnswer(ai, true));
            } else {
                mainHandler.post(() -> callback.onAnswer(localAnswer, false));
            }
        });
    }

    private static String buildLocalAnswer(List<Report> list, String filterText, boolean hasDist, float[] dist) {
        if (list.isEmpty()) {
            return "Tidak ada laporan yang cocok (" + filterText + ").";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Ditemukan ").append(list.size()).append(" laporan (").append(filterText).append("):\n\n");
        int n = Math.min(list.size(), MAX_LIST);
        for (int i = 0; i < n; i++) {
            Report r = list.get(i);
            sb.append(i + 1).append(". ").append(r.getTitle())
                    .append("\n   ").append(r.getCategory())
                    .append(" • ").append(r.getStatus())
                    .append(" • ").append(r.getUrgency());
            if (hasDist && i < dist.length) {
                sb.append(" • ").append(GeoMathHelper.formatDistance(dist[i]));
            }
            if (r.getCreatedAt() != null && !r.getCreatedAt().isEmpty()) {
                sb.append("\n   ").append(r.getCreatedAt());
            }
            sb.append("\n\n");
        }
        if (list.size() > n) {
            sb.append("...dan ").append(list.size() - n).append(" laporan lainnya.");
        }
        return sb.toString().trim();
    }

    private static String askGemini(String apiKey, String question, String filterText,
                                    List<Report> list, boolean hasDist, float[] dist) {
        HttpURLConnection conn = null;
        try {
            JSONArray data = new JSONArray();
            int n = Math.min(list.size(), 15);
            for (int i = 0; i < n; i++) {
                Report r = list.get(i);
                JSONObject o = new JSONObject();
                o.put("judul", r.getTitle());
                o.put("kategori", r.getCategory());
                o.put("status", r.getStatus());
                o.put("urgensi", r.getUrgency());
                o.put("deskripsi", r.getDescription());
                o.put("alamat", r.getAddress());
                o.put("waktu", r.getCreatedAt());
                if (hasDist && i < dist.length) o.put("jarak_m", Math.round(dist[i]));
                data.put(o);
            }

            String prompt = "Anda adalah asisten suara LaporLens ITS untuk pelaporan kerusakan fasilitas kampus. "
                    + "Pertanyaan pengguna (hasil speech-to-text): \"" + question + "\". "
                    + "Filter yang sudah diterapkan: " + filterText + ". "
                    + "Total laporan cocok: " + list.size() + " (data di bawah maksimal 15 teratas). "
                    + "Jawab dalam bahasa Indonesia, ringkas (maksimal 6 kalimat), natural seperti berbicara, "
                    + "HANYA berdasarkan data berikut, jangan mengarang. Data JSON: " + data.toString();

            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);

            JSONObject textPart = new JSONObject().put("text", prompt);
            JSONObject content = new JSONObject().put("parts", new JSONArray().put(textPart));
            JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            if (conn.getResponseCode() != 200) {
                Log.w(TAG, "Gemini HTTP " + conn.getResponseCode());
                return null;
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line.trim());
            }
            return new JSONObject(sb.toString()).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim();
        } catch (Exception e) {
            Log.e(TAG, "Gemini voice query failed", e);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<String> extractTopics(String lower) {
        List<String> topics = new ArrayList<>();
        for (String t : lower.replaceAll("[^a-z0-9 ]", " ").split("\\s+")) {
            // Izinkan kata 2 huruf seperti "ac", "wc", "tv", "if" selama bukan stop-word
            if (t.length() >= 2 && !STOP_WORDS.contains(t) && !topics.contains(t)) topics.add(t);
        }
        return topics;
    }

    private static int topicScore(Report r, List<String> topics) {
        String hay = " " + (((r.getTitle() == null ? "" : r.getTitle()) + " "
                + (r.getDescription() == null ? "" : r.getDescription()) + " "
                + (r.getCategory() == null ? "" : r.getCategory()) + " "
                + (r.getAddress() == null ? "" : r.getAddress())).toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9 ]", " ")) + " ";
        int score = 0;
        for (String t : topics) {
            if (t.length() == 2) {
                // Untuk kata 2 huruf (misal "ac", "wc"), cocokkan kata utuh agar tidak cocok dengan "kaca"/"baca"
                if (hay.contains(" " + t + " ")) score++;
            } else if (hay.contains(t)) {
                score++;
            }
        }
        return score;
    }

    private static boolean containsAny(String s, String... keys) {
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
