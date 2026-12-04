package com.example.gesturecontrol;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LifecycleService;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GestureService extends LifecycleService {
    private static final int IDLE = 0, MOVE = 1, CLICK = 2, DOUBLE = 3, RIGHT = 4;
    private static final float MARGIN = 0.2f;
    private static final float ALPHA = 0.35f;
    private static final int STABLE_FRAMES = 3;
    private static final long COOLDOWN_MS = 600;

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private HandLandmarker landmarker;
    private int screenW, screenH;
    private float sx = -1, sy = -1;
    private int candidate = IDLE, stable = 0, current = IDLE;
    private long lastAction = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;

        NotificationChannel ch = new NotificationChannel("gesture", "Gesture control",
                NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        Notification n = new NotificationCompat.Builder(this, "gesture")
                .setContentTitle("Gesture control is active")
                .setContentText("Camera is on. Stop it from the app.")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true).build();
        ServiceCompat.startForeground(this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);

        landmarker = HandLandmarker.createFromOptions(this,
                HandLandmarker.HandLandmarkerOptions.builder()
                        .setBaseOptions(BaseOptions.builder()
                                .setModelAssetPath("hand_landmarker.task").build())
                        .setRunningMode(RunningMode.LIVE_STREAM)
                        .setNumHands(1)
                        .setResultListener((result, input) -> onResult(result))
                        .build());

        startCamera();
    }

    private void startCamera() {
        var future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                analysis.setAnalyzer(exec, image -> {
                    Bitmap bmp = Bitmap.createBitmap(image.getWidth(), image.getHeight(),
                            Bitmap.Config.ARGB_8888);
                    bmp.copyPixelsFromBuffer(image.getPlanes()[0].getBuffer());
                    Matrix m = new Matrix();
                    m.postRotate(image.getImageInfo().getRotationDegrees());
                    Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(),
                            bmp.getHeight(), m, true);
                    image.close();
                    landmarker.detectAsync(new BitmapImageBuilder(rotated).build(),
                            SystemClock.uptimeMillis());
                });
                provider.unbindAll();
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            } catch (Exception e) {
                stopSelf();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void onResult(HandLandmarkerResult result) {
        GestureAccessibilityService svc = GestureAccessibilityService.instance;
        if (svc == null) return;

        int g = IDLE;
        List<NormalizedLandmark> l = null;
        if (!result.landmarks().isEmpty()) {
            l = result.landmarks().get(0);
            g = classify(l);
        }

        if (g == candidate) stable++; else { candidate = g; stable = 1; }
        if (stable < STABLE_FRAMES || candidate == current) {
            if (current == MOVE && l != null) moveCursor(svc, l);
            return;
        }
        current = candidate;

        long now = SystemClock.uptimeMillis();
        if (now - lastAction > COOLDOWN_MS) {
            if (current == CLICK) { svc.tap(); lastAction = now; }
            else if (current == DOUBLE) { svc.doubleTap(); lastAction = now; }
            else if (current == RIGHT) { svc.longPress(); lastAction = now; }
        }
    }

    private int classify(List<NormalizedLandmark> l) {
        boolean index = l.get(8).y() < l.get(6).y();
        boolean middle = l.get(12).y() < l.get(10).y();
        boolean thumb = dist(l.get(4), l.get(17)) > dist(l.get(3), l.get(17));

        if (!index && !middle) return IDLE;
        if (index && middle && thumb) return RIGHT;
        if (index && middle) return DOUBLE;
        if (index && thumb) return CLICK;
        if (index) return MOVE;
        return IDLE;
    }

    private void moveCursor(GestureAccessibilityService svc, List<NormalizedLandmark> l) {
        float x = 1f - l.get(8).x();
        float y = l.get(8).y();
        float nx = clamp((x - MARGIN) / (1 - 2 * MARGIN));
        float ny = clamp((y - MARGIN) / (1 - 2 * MARGIN));
        float tx = nx * screenW, ty = ny * screenH;
        if (sx < 0) { sx = tx; sy = ty; }
        sx += (tx - sx) * ALPHA;
        sy += (ty - sy) * ALPHA;
        svc.moveCursor(sx, sy);
    }

    private static float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static float dist(NormalizedLandmark a, NormalizedLandmark b) {
        float dx = a.x() - b.x(), dy = a.y() - b.y();
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (landmarker != null) landmarker.close();
        exec.shutdown();
        super.onDestroy();
    }
}
