package com.dinesh.oglauncher;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Observes Google TV or Android TV Home without filtering keys, so the native dashboard and volume handling
 * remain available. Based on CleanYourTV's stock_home_redirect with key_filter disabled.
 * It also hosts the sleep timer, night mode, power-on input and per-app volume, which have to work while
 * another app is in front.
 */
public final class StockHomeRedirectService extends AccessibilityService {
    private static final String GOOGLE_TV_HOME = "com.google.android.apps.tv.launcherx";
    private static final String ANDROID_TV_HOME = "com.google.android.tvlauncher";
    private static final List<String> STOCK_PACKAGES = Arrays.asList(GOOGLE_TV_HOME, ANDROID_TV_HOME);
    /** LauncherDeepLink is an alias. Accessibility events carry the name of the real class. */
    private static final String GOOGLE_LINK_ACTIVITY = "com.google.apps.tiktok.nav.gateway.GatewayActivity";
    private static final long GOOGLE_LINK_MS = 4000;
    private static final String CLOSE_REASON = "reason";
    private static final String HOME_KEY = "homekey";
    private static final long HOME_KEY_DELAY_MS = 300;
    @Nullable
    private static StockHomeRedirectService running;

    private final Set<String> homeActivities = new HashSet<>();
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                powerOnWatcher.onScreenOn();
                return;
            }
            // The TV is already in standby, so an old timer must not switch it off again later.
            sleepTimer.clear();
            powerOnWatcher.onScreenOff();
        }
    };
    /** Home on a Google result page stays in the same window, so no window event reports it. */
    private final BroadcastReceiver homeKeyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!showingGoogleResult || !HOME_KEY.equals(intent.getStringExtra(CLOSE_REASON))) return;
            // The stock Home starts on the same key press. OG has to start after it to end up in front.
            handler.postDelayed(StockHomeRedirectService.this::openOgHome, HOME_KEY_DELAY_MS);
        }
    };
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AppVolume appVolume;
    private PowerOnWatcher powerOnWatcher;
    private SleepTimer sleepTimer;
    private NightShade nightShade;
    private long googleLinkAt;
    private boolean showingGoogleResult;

    /** Null until the person enables this service in Accessibility settings. */
    @Nullable
    static StockHomeRedirectService running() {
        return running;
    }

    SleepTimer sleepTimer() {
        return sleepTimer;
    }

    NightShade nightShade() {
        return nightShade;
    }

    @Override
    protected void onServiceConnected() {
        releaseHelpers();
        sleepTimer = new SleepTimer(this);
        nightShade = new NightShade(this);
        nightShade.apply();
        appVolume = new AppVolume(this);
        powerOnWatcher = new PowerOnWatcher(this);
        IntentFilter screenFilter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screenFilter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, screenFilter);
        registerHomeKey();
        running = this;

        homeActivities.clear();
        for (String stockPackage : STOCK_PACKAGES) {
            Intent home = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME).setPackage(stockPackage);
            for (ResolveInfo result : getPackageManager().queryIntentActivities(
                    home, PackageManager.MATCH_DISABLED_COMPONENTS)) {
                homeActivities.add(result.activityInfo.name);
            }
        }
        probeAtBoot();
    }

    /** The exported flag only exists from Android 13. Older versions have no choice to declare. */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerHomeKey() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(homeKeyReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(homeKeyReceiver, filter);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null || event.getClassName() == null) return;
        String pkg = event.getPackageName().toString();
        String className = event.getClassName().toString();
        appVolume.onWindow(pkg, className);
        if (!STOCK_PACKAGES.contains(pkg)) return;
        if (GOOGLE_LINK_ACTIVITY.equals(className)) {
            googleLinkAt = SystemClock.elapsedRealtime();
            return;
        }
        if (!homeActivities.contains(className)) return;
        if (openedByGoogleLink()) {
            showingGoogleResult = true;
            return;
        }
        openOgHome();
    }

    private void openOgHome() {
        showingGoogleResult = false;
        // Do not use ACTION_MAIN + CATEGORY_HOME: Google must retain its system Home task so its
        // dashboard and global app-button receivers can still launch activities in the background.
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w("OgHomeRedirect", "Could not open OG Home", e);
        }
    }

    /** Google voice shows its answers, and opens apps, through the stock Home. Leaving would cancel the request. */
    private boolean openedByGoogleLink() {
        return googleLinkAt > 0 && SystemClock.elapsedRealtime() - googleLinkAt < GOOGLE_LINK_MS;
    }

    private void probeAtBoot() {
        if (homeActivities.isEmpty() || SystemClock.elapsedRealtime() >= 180_000) return;
        int boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        SharedPreferences prefs = getSharedPreferences("home_redirect", MODE_PRIVATE);
        if (boot < 0 || prefs.getInt("probed_boot", -1) == boot) return;
        prefs.edit().putInt("probed_boot", boot).apply();
        powerOnWatcher.onBoot();
        try {
            startActivity(new Intent(this, HomeProbeActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w("OgHomeRedirect", "Could not refresh the boot window event", e);
        }
    }

    private void releaseHelpers() {
        if (running == null) return;
        running = null;
        unregisterReceiver(screenReceiver);
        unregisterReceiver(homeKeyReceiver);
        handler.removeCallbacksAndMessages(null);
        powerOnWatcher.release();
        appVolume.release();
        sleepTimer.release();
        nightShade.release();
    }

    @Override
    public void onDestroy() {
        releaseHelpers();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
    }
}
