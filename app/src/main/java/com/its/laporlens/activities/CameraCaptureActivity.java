package com.its.laporlens.activities;

import android.hardware.Camera;
import android.os.Bundle;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.its.laporlens.R;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Layar kamera internal LaporLens dengan tombol Kembali (Back) yang jelas,
 * tombol jepret (shutter), dan tombol putar kamera depan/belakang.
 */
@SuppressWarnings("deprecation")
public class CameraCaptureActivity extends AppCompatActivity implements SurfaceHolder.Callback {

    public static final String EXTRA_OUTPUT_PATH = "extra_output_path";

    private SurfaceView previewView;
    private SurfaceHolder surfaceHolder;
    private View btnShutter;
    private View btnSwitchCamera;

    private Camera camera;
    private int currentCameraId = 0;
    private boolean surfaceReady = false;
    private boolean isCapturing = false;
    private String outputPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_camera_capture);

        outputPath = getIntent() != null ? getIntent().getStringExtra(EXTRA_OUTPUT_PATH) : null;
        if (outputPath == null || outputPath.trim().isEmpty()) {
            Toast.makeText(this, "Path penyimpanan foto tidak valid", Toast.LENGTH_SHORT).show();
            setResult(RESULT_CANCELED);
            finish();
            return;
        }

        previewView = findViewById(R.id.cameraPreview);
        btnShutter = findViewById(R.id.btnShutter);
        btnSwitchCamera = findViewById(R.id.btnSwitchCamera);

        findViewById(R.id.btnCameraBack).setOnClickListener(v -> {
            setResult(RESULT_CANCELED);
            finish();
        });

        currentCameraId = findDefaultBackCameraId();
        if (Camera.getNumberOfCameras() <= 1) {
            btnSwitchCamera.setVisibility(View.GONE);
        }

        btnSwitchCamera.setOnClickListener(v -> {
            if (isCapturing || Camera.getNumberOfCameras() <= 1) return;
            currentCameraId = (currentCameraId + 1) % Camera.getNumberOfCameras();
            releaseCamera();
            if (surfaceReady) openAndStartPreview();
        });

        btnShutter.setOnClickListener(v -> capturePhoto());

        surfaceHolder = previewView.getHolder();
        surfaceHolder.addCallback(this);
    }

    private int findDefaultBackCameraId() {
        int count = Camera.getNumberOfCameras();
        Camera.CameraInfo info = new Camera.CameraInfo();
        for (int i = 0; i < count; i++) {
            Camera.getCameraInfo(i, info);
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) return i;
        }
        return 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (surfaceReady && camera == null) {
            openAndStartPreview();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseCamera();
    }

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        surfaceReady = true;
        openAndStartPreview();
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        if (camera == null) return;
        try {
            camera.stopPreview();
            configureCameraParameters();
            camera.setPreviewDisplay(holder);
            camera.startPreview();
        } catch (Exception ignored) {
        }
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        surfaceReady = false;
        releaseCamera();
    }

    private void openAndStartPreview() {
        if (Camera.getNumberOfCameras() == 0) {
            Toast.makeText(this, "Kamera tidak tersedia di perangkat ini", Toast.LENGTH_LONG).show();
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        try {
            camera = Camera.open(currentCameraId);
            configureCameraParameters();
            camera.setPreviewDisplay(surfaceHolder);
            camera.startPreview();
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka kamera: " + e.getMessage(), Toast.LENGTH_LONG).show();
            releaseCamera();
            setResult(RESULT_CANCELED);
            finish();
        }
    }

    private void configureCameraParameters() {
        if (camera == null) return;
        int displayOrientation = computeDisplayOrientation(currentCameraId);
        camera.setDisplayOrientation(displayOrientation);

        Camera.Parameters params = camera.getParameters();
        List<String> focusModes = params.getSupportedFocusModes();
        if (focusModes != null && focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
            params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
        }

        // Pilih ukuran foto yang tajam tapi tidak terlalu besar (<= 1920px) agar hemat memori
        Camera.Size bestPic = chooseBestSize(params.getSupportedPictureSizes(), 1920);
        if (bestPic != null) {
            params.setPictureSize(bestPic.width, bestPic.height);
        }

        params.setJpegQuality(90);
        params.setRotation(computeJpegRotation(currentCameraId));

        try {
            camera.setParameters(params);
        } catch (Exception ignored) {
        }
    }

    private Camera.Size chooseBestSize(List<Camera.Size> sizes, int maxDim) {
        if (sizes == null || sizes.isEmpty()) return null;
        Camera.Size best = null;
        long bestArea = 0;
        for (Camera.Size s : sizes) {
            if (Math.max(s.width, s.height) <= maxDim) {
                long area = (long) s.width * s.height;
                if (area > bestArea) {
                    bestArea = area;
                    best = s;
                }
            }
        }
        return best != null ? best : sizes.get(0);
    }

    private int computeDisplayOrientation(int cameraId) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(cameraId, info);
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        if (rotation == Surface.ROTATION_90) degrees = 90;
        else if (rotation == Surface.ROTATION_180) degrees = 180;
        else if (rotation == Surface.ROTATION_270) degrees = 270;

        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            int result = (info.orientation + degrees) % 360;
            return (360 - result) % 360;
        } else {
            return (info.orientation - degrees + 360) % 360;
        }
    }

    private int computeJpegRotation(int cameraId) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(cameraId, info);
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        if (rotation == Surface.ROTATION_90) degrees = 90;
        else if (rotation == Surface.ROTATION_180) degrees = 180;
        else if (rotation == Surface.ROTATION_270) degrees = 270;

        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            return (info.orientation - degrees + 360) % 360;
        } else {
            return (info.orientation + degrees) % 360;
        }
    }

    private void capturePhoto() {
        if (camera == null || isCapturing) return;
        isCapturing = true;
        btnShutter.setEnabled(false);

        try {
            camera.takePicture(null, null, (data, cam) -> {
                boolean saved = false;
                if (data != null && data.length > 0) {
                    try (FileOutputStream fos = new FileOutputStream(outputPath)) {
                        fos.write(data);
                        fos.flush();
                        saved = true;
                    } catch (IOException e) {
                        Toast.makeText(CameraCaptureActivity.this,
                                "Gagal menyimpan foto: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }
                releaseCamera();
                setResult(saved ? RESULT_OK : RESULT_CANCELED);
                finish();
            });
        } catch (Exception e) {
            isCapturing = false;
            btnShutter.setEnabled(true);
            Toast.makeText(this, "Gagal mengambil foto, coba lagi", Toast.LENGTH_SHORT).show();
        }
    }

    private void releaseCamera() {
        if (camera != null) {
            try {
                camera.stopPreview();
            } catch (Exception ignored) {
            }
            try {
                camera.release();
            } catch (Exception ignored) {
            }
            camera = null;
        }
    }
}
