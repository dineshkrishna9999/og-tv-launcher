package com.dinesh.oglauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/**
 * Observes Google TV Home without filtering keys, so its native dashboard and volume handling remain
 * available. Based on CleanYourTV's stock_home_redirect with key_filter disabled.
 */
public final class StockHomeRedirectService extends AccessibilityService {
    private static final String STOCK_PACKAGE = "com.google.android.apps.tv.launcherx";
    private final Set<String> homeActivities = new HashSet<>();

    @Override
    protected void onServiceConnected() {
        homeActivities.clear();
        Intent home = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME).setPackage(STOCK_PACKAGE);
        for (ResolveInfo result : getPackageManager().queryIntentActivities(
                home, PackageManager.MATCH_DISABLED_COMPONENTS)) {
            homeActivities.add(result.activityInfo.name);
        }
        probeAtBoot();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || !STOCK_PACKAGE.contentEquals(event.getPackageName() == null
                        ? "" : event.getPackageName())
                || event.getClassName() == null
                || !homeActivities.contains(event.getClassName().toString())) return;

        // Do not use ACTION_MAIN + CATEGORY_HOME: Google must retain its system Home task so its
        // dashboard and global app-button receivers can still launch activities in the background.
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w("OgHomeRedirect", "Could not open OG Home", e);
        }
    }

    private void probeAtBoot() {
        if (homeActivities.isEmpty() || SystemClock.elapsedRealtime() >= 180_000) return;
        int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        SharedPreferences prefs = getSharedPreferences("home_redirect", MODE_PRIVATE);
        if (boot < 0 || prefs.getInt("probed_boot", -1) == boot) return;
        prefs.edit().putInt("probed_boot", boot).apply();
        try {
            startActivity(new Intent(this, HomeProbeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w("OgHomeRedirect", "Could not refresh the boot window event", e);
        }
    }

    @Override
    public void onInterrupt() {
    }
}
