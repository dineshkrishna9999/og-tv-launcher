package com.dinesh.oglauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;

/**
 * Warm dark layer over every app, for late viewing. It is an accessibility overlay because that needs
 * no extra permission. It never takes focus or keys, so the remote works as usual.
 */
final class NightShade {

    enum Mode {
        OFF("Off", 0),
        AUTO("Auto · 10 PM", 0x5C160A00),
        SOFT("Soft", 0x5C160A00),
        DEEP("Deep", 0x9C120800);

        final String label;
        final int color;

        Mode(String label, int color) {
            this.label = label;
            this.color = color;
        }

        Mode step(int by) {
            Mode[] all = values();
            return all[(ordinal() + by + all.length) % all.length];
        }
    }

    private static final String PREFS = "og_launcher_prefs";
    private static final String KEY_MODE = "night_mode";
    private static final long AUTO_CHECK_MS = 60_000;
    private static final long FADE_MS = 500;

    private final AccessibilityService service;
    private final WindowManager windows;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::apply;
    private View layer;

    NightShade(@NonNull AccessibilityService service) {
        this.service = service;
        windows = (WindowManager) service.getSystemService(Context.WINDOW_SERVICE);
    }

    static Mode savedMode(@NonNull Context ctx) {
        String name = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, Mode.OFF.name());
        for (Mode m : Mode.values()) {
            if (m.name().equals(name)) return m;
        }
        return Mode.OFF;
    }

    void setMode(@NonNull Mode mode) {
        service.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.name()).apply();
        apply();
    }

    void apply() {
        handler.removeCallbacks(check);
        Mode mode = savedMode(service);
        boolean visible = mode == Mode.AUTO ? NightHours.isNight() : mode != Mode.OFF;
        if (visible) {
            show(mode.color);
        } else {
            hide();
        }
        if (mode == Mode.AUTO) handler.postDelayed(check, AUTO_CHECK_MS);
    }

    private void show(int color) {
        if (layer == null) {
            layer = new View(service);
            layer.setAlpha(0f);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            windows.addView(layer, lp);
        }
        layer.setBackgroundColor(color);
        layer.animate().alpha(1f).setDuration(FADE_MS).start();
    }

    private void hide() {
        if (layer == null) return;
        View old = layer;
        layer = null;
        old.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> windows.removeView(old)).start();
    }

    void release() {
        handler.removeCallbacks(check);
        if (layer != null) windows.removeView(layer);
        layer = null;
    }
}
