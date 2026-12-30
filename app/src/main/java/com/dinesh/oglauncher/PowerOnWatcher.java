package com.dinesh.oglauncher;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.tv.TvContract;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Every power-on shows OG, then opens the input named in power_on_input, whichever app or input was used
 * last. It lives in the Home service because MainActivity sees a wake only when it is in front.
 */
final class PowerOnWatcher implements Application.ActivityLifecycleCallbacks {

    /** Time for OG to resume by itself when it was already in front. */
    private static final long WAKE_DELAY_MS = 800;
    /** Google TV opens the last used input a moment after boot. OG has to come after it. */
    private static final long BOOT_DELAY_MS = 5_000;

    private final AccessibilityService service;
    private final String inputId;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable showOg = this::showOg;
    private final Runnable openInput = this::openInput;
    private boolean ogResumed;
    private boolean pending;

    PowerOnWatcher(@NonNull AccessibilityService service) {
        this.service = service;
        inputId = service.getString(R.string.power_on_input);
        service.getApplication().registerActivityLifecycleCallbacks(this);
    }

    void onBoot() {
        pending = !inputId.isEmpty();
        handler.postDelayed(showOg, BOOT_DELAY_MS);
    }

    void onScreenOff() {
        handler.removeCallbacksAndMessages(null);
        pending = !inputId.isEmpty();
    }

    void onScreenOn() {
        if (ogResumed) openInputAfterIntro();
        handler.postDelayed(showOg, WAKE_DELAY_MS);
    }

    void release() {
        handler.removeCallbacksAndMessages(null);
        service.getApplication().unregisterActivityLifecycleCallbacks(this);
    }

    private void showOg() {
        // A second start would interrupt an intro that is already running.
        if (!pending || ogResumed) return;
        service.startActivity(new Intent(service, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    private void openInputAfterIntro() {
        if (!pending) return;
        handler.removeCallbacks(openInput);
        handler.postDelayed(openInput, PowerOnIntro.TOTAL_MS);
    }

    private void openInput() {
        pending = false;
        try {
            service.startActivity(new Intent(Intent.ACTION_VIEW,
                    TvContract.buildChannelUriForPassthroughInput(inputId))
                    .setPackage(service.getString(R.string.live_tv_package))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w("OgPowerOn", "Could not open the power-on input", e);
        }
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        if (!(activity instanceof MainActivity)) return;
        ogResumed = true;
        openInputAfterIntro();
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        if (!(activity instanceof MainActivity)) return;
        ogResumed = false;
        handler.removeCallbacks(openInput);
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
    }
}
