package com.dinesh.oglauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;

/**
 * Puts the TV in standby after a chosen time. Only an accessibility service may do that without root.
 * The end time is saved, so the timer survives if Android restarts the service.
 */
final class SleepTimer {

    private static final int[] MINUTES = {0, 15, 30, 45, 60, 90, 120};
    private static final String PREFS = "og_sleep_timer";
    private static final String KEY_CHOICE = "minutes";
    private static final String KEY_END = "end_time";
    private static final long MINUTE_MS = 60_000;
    private static final long WARNING_MS = MINUTE_MS;

    private final AccessibilityService service;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable warn;
    private final Runnable sleep;

    SleepTimer(@NonNull AccessibilityService service) {
        this.service = service;
        warn = () -> Toast.makeText(service, R.string.sleep_warning, Toast.LENGTH_LONG).show();
        sleep = this::goToSleep;
        long end = prefs(service).getLong(KEY_END, 0);
        if (end > System.currentTimeMillis()) {
            schedule(end);
        } else {
            clear();
        }
    }

    static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
    }

    /** Minutes left, rounded up, or 0 when the timer is off. */
    static int minutesLeft(@NonNull Context ctx) {
        long left = prefs(ctx).getLong(KEY_END, 0) - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) ((left + MINUTE_MS - 1) / MINUTE_MS);
    }

    /** Moves to the next or previous choice and restarts the countdown from now. */
    void step(int by) {
        int current = minutesLeft(service) == 0 ? 0 : prefs(service).getInt(KEY_CHOICE, 0);
        int index = 0;
        for (int i = 0; i < MINUTES.length; i++) {
            if (MINUTES[i] == current) index = i;
        }
        int minutes = MINUTES[(index + by + MINUTES.length) % MINUTES.length];
        clear();
        if (minutes == 0) return;
        long end = System.currentTimeMillis() + minutes * MINUTE_MS;
        prefs(service).edit().putInt(KEY_CHOICE, minutes).putLong(KEY_END, end).apply();
        schedule(end);
    }

    void clear() {
        handler.removeCallbacks(warn);
        handler.removeCallbacks(sleep);
        prefs(service).edit().clear().apply();
    }

    void release() {
        handler.removeCallbacks(warn);
        handler.removeCallbacks(sleep);
    }

    private void schedule(long end) {
        long left = end - System.currentTimeMillis();
        if (left > WARNING_MS) handler.postDelayed(warn, left - WARNING_MS);
        handler.postDelayed(sleep, left);
    }

    private void goToSleep() {
        clear();
        if (isSupported() && !service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) {
            Log.w("OgSleepTimer", "The TV refused to go to standby");
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
