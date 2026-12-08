package com.its.laporlens.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.LruCache;

import com.its.laporlens.sensors.SensorSnapshotHelper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Helper dekode bitmap aman (hemat memori, koreksi rotasi EXIF, background thread,
 * LRU cache thumbnail, dan Forensic Sensor Watermark Stamping permanen ke JPEG).
 */
public class ImageUtils {

    private static final ExecutorService imageExecutor = Executors.newFixedThreadPool(2);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> thumbCache = new LruCache<String, Bitmap>(24) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return 1;
        }
    };

    public interface BitmapCallback {
        void onLoaded(Bitmap bitmap);
    }

    public interface WatermarkCallback {
        void onCompleted(boolean success);
    }

    public static void loadBitmapAsync(String path, int reqWidth, int reqHeight, boolean useCache, BitmapCallback callback) {
        if (path == null || path.trim().isEmpty()) {
            mainHandler.post(() -> callback.onLoaded(null));
            return;
        }
        String cacheKey = path + "_" + reqWidth + "x" + reqHeight;
        if (useCache) {
            Bitmap cached = thumbCache.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                mainHandler.post(() -> callback.onLoaded(cached));
                return;
            }
        }
        imageExecutor.execute(() -> {
            Bitmap bmp = decodeSampledBitmap(path, reqWidth, reqHeight);
            if (bmp != null && useCache) {
                thumbCache.put(cacheKey, bmp);
            }
            mainHandler.post(() -> callback.onLoaded(bmp));
        });
    }

    /**
     * Membakar (stamp) watermark bukti forensik 4 sensor + cuaca secara permanen ke bagian bawah foto JPEG.
     */
    public static void stampForensicWatermark(
            String photoPath,
            String timestamp,
            double lat,
            double lng,
            double accuracy,
            boolean isMock,
            double azimuth,
            double pitch,
            double lux,
            String weatherShort,
            WatermarkCallback callback
    ) {
        imageExecutor.execute(() -> {
            if (photoPath == null || photoPath.trim().isEmpty()) {
                mainHandler.post(() -> callback.onCompleted(false));
                return;
            }
            Bitmap decoded = null;
            Bitmap mutable = null;
            try {
                // Decode resolusi tinggi yang efisien (~1400px) agar watermark tajam & file tetap ringan
                decoded = decodeSampledBitmap(photoPath, 1400, 1400);
                if (decoded == null) {
                    mainHandler.post(() -> callback.onCompleted(false));
                    return;
                }

                mutable = decoded.copy(Bitmap.Config.ARGB_8888, true);
                decoded.recycle();
                decoded = null;

                Canvas canvas = new Canvas(mutable);
                int w = mutable.getWidth();
                int h = mutable.getHeight();
                float scale = Math.max(0.75f, w / 900f);

                int barHeight = Math.round(108 * scale);
                int top = Math.max(0, h - barHeight);

                Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                bgPaint.setColor(Color.argb(198, 18, 24, 32));
                canvas.drawRect(0, top, w, h, bgPaint);

                // Garis aksen terracotta coral di tepi atas watermark
                Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                accentPaint.setColor(Color.parseColor("#C85A32"));
                canvas.drawRect(0, top, w, top + Math.max(3f, 4f * scale), accentPaint);

                float padX = 20f * scale;
                Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                titlePaint.setColor(Color.parseColor("#F5A97F"));
                titlePaint.setTextSize(17f * scale);
                titlePaint.setFakeBoldText(true);

                Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                linePaint.setColor(Color.WHITE);
                linePaint.setTextSize(15f * scale);

                Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                subPaint.setColor(Color.parseColor("#D2E4EC"));
                subPaint.setTextSize(14f * scale);

                String headerText = "LAPORLENS ITS  •  VERIFIED SENSOR EVIDENCE";
                String weatherText = (weatherShort != null && !weatherShort.isEmpty()) ? "  •  " + weatherShort : "";
                String line1 = String.format(Locale.US, "%s%s", timestamp != null ? timestamp : "-", weatherText);
                String line2 = String.format(Locale.US,
                        "GPS %.5f, %.5f (±%.0fm %s)  |  %.0f° %s  |  %.0f Lux  |  %s",
                        lat, lng, accuracy, isMock ? "MOCK!" : "Asli",
                        azimuth, SensorSnapshotHelper.getCompassShort(azimuth),
                        lux, SensorSnapshotHelper.classifyTilt(pitch));

                canvas.drawText(headerText, padX, top + 28f * scale, titlePaint);
                canvas.drawText(line1, padX, top + 56f * scale, linePaint);
                canvas.drawText(line2, padX, top + 84f * scale, subPaint);

                try (FileOutputStream fos = new FileOutputStream(photoPath)) {
                    mutable.compress(Bitmap.CompressFormat.JPEG, 88, fos);
                    fos.flush();
                }

                // Bersihkan cache jika ada entry lama untuk file ini
                thumbCache.evictAll();
                mainHandler.post(() -> callback.onCompleted(true));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onCompleted(false));
            } finally {
                if (decoded != null && !decoded.isRecycled()) decoded.recycle();
                if (mutable != null && !mutable.isRecycled()) mutable.recycle();
            }
        });
    }

    public static Bitmap decodeSampledBitmap(String path, int reqWidth, int reqHeight) {
        if (path == null || path.trim().isEmpty()) return null;
        File file = new File(path);
        if (!file.exists()) return null;

        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, opts);

            opts.inSampleSize = calculateInSampleSize(opts, reqWidth, reqHeight);
            opts.inJustDecodeBounds = false;
            Bitmap bitmap = BitmapFactory.decodeFile(path, opts);
            if (bitmap == null) return null;

            return applyExifRotation(path, bitmap);
        } catch (OutOfMemoryError | Exception e) {
            return null;
        }
    }

    public static Bitmap scaleToMaxDimension(Bitmap src, int maxDim) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxDim && h <= maxDim) return src;

        float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
        int newW = Math.max(1, Math.round(w * ratio));
        int newH = Math.max(1, Math.round(h * ratio));
        return Bitmap.createScaledBitmap(src, newW, newH, true);
    }

    public static String encodeBitmapToBase64Jpeg(Bitmap bitmap, int quality) {
        if (bitmap == null) return "";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos);
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
    }

    public static double computeAverageBrightness(Bitmap bitmap) {
        if (bitmap == null) return 128.0;
        Bitmap small = Bitmap.createScaledBitmap(bitmap, 48, 48, true);
        int w = small.getWidth();
        int h = small.getHeight();
        long sum = 0;
        int count = w * h;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int px = small.getPixel(x, y);
                int r = (px >> 16) & 0xFF;
                int g = (px >> 8) & 0xFF;
                int b = px & 0xFF;
                sum += (long) (0.299 * r + 0.587 * g + 0.114 * b);
            }
        }
        if (small != bitmap) small.recycle();
        return count > 0 ? (double) sum / count : 128.0;
    }

    private static int calculateInSampleSize(BitmapFactory.Options options, int reqWidth, int reqHeight) {
        final int height = options.outHeight;
        final int width = options.outWidth;
        int inSampleSize = 1;
        if (height > reqHeight || width > reqWidth) {
            final int halfHeight = height / 2;
            final int halfWidth = width / 2;
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return Math.max(1, inSampleSize);
    }

    private static Bitmap applyExifRotation(String path, Bitmap bitmap) {
        try {
            ExifInterface exif = new ExifInterface(path);
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            int degrees = 0;
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) degrees = 90;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) degrees = 180;
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) degrees = 270;

            if (degrees == 0) return bitmap;
            Matrix matrix = new Matrix();
            matrix.postRotate(degrees);
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            return rotated;
        } catch (Exception e) {
            return bitmap;
        }
    }
}
