package com.example.gesturecontrol;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

public class GestureAccessibilityService extends AccessibilityService {
    public static GestureAccessibilityService instance;
    private static final int SIZE = 48;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View cursor;
    private WindowManager.LayoutParams lp;
    private volatile float cx, cy;

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        cursor = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.argb(160, 0, 150, 255));
        d.setStroke(4, Color.WHITE);
        cursor.setBackground(d);
        lp = new WindowManager.LayoutParams(SIZE, SIZE,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        wm.addView(cursor, lp);
    }

    public void moveCursor(float x, float y) {
        cx = x; cy = y;
        main.post(() -> {
            lp.x = (int) x - SIZE / 2;
            lp.y = (int) y - SIZE / 2;
            wm.updateViewLayout(cursor, lp);
        });
    }

    public void tap() { stroke(50); }

    public void doubleTap() {
        stroke(50);
        main.postDelayed(() -> stroke(50), 140);
    }

    public void longPress() { stroke(700); }

    public void back() { performGlobalAction(GLOBAL_ACTION_BACK); }
    public void home() { performGlobalAction(GLOBAL_ACTION_HOME); }

    private void stroke(long duration) {
        Path p = new Path();
        p.moveTo(cx, cy);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, duration))
                .build();
        dispatchGesture(g, null, null);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        if (cursor != null) wm.removeView(cursor);
        return super.onUnbind(intent);
    }
}
