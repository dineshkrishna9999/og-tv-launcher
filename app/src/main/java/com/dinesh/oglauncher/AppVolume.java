package com.dinesh.oglauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Gives each app its own TV speaker volume. OG and Live TV always start at their set level.
 * Every other app comes back at the level it was left at.
 */
final class AppVolume {

    private static final String PREFS = "app_volume";
    private static final int STREAM = AudioManager.STREAM_MUSIC;
    private static final int STEP = 2;
    private static final long STEP_MS = 50;

    /** Panels that open over an app. Closing one must not reset the volume of the app below it. */
    private static final Set<String> PANELS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.tv.launcherx",
            "com.google.android.tvlauncher",
            "com.android.tv.settings",
            "com.tcl.suspension",
            "com.tcl.dashboard",
            "com.tcl.smartalexa"));

    private static final Set<Integer> HEADPHONES = new HashSet<>(Arrays.asList(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET));

    private final AudioManager audio;
    private final PackageManager pm;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable step = this::step;
    private final String ogPackage;
    private final String liveTvPackage;
    private final int ogVolume;
    private final int liveTvVolume;
    private final boolean enabled;

    private String current = "";
    private boolean gliding;
    private int target;
    private int lastSet;

    AppVolume(@NonNull Context context) {
        audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        pm = context.getPackageManager();
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        ogPackage = context.getPackageName();
        liveTvPackage = context.getString(R.string.live_tv_package);
        ogVolume = context.getResources().getInteger(R.integer.og_volume);
        liveTvVolume = context.getResources().getInteger(R.integer.live_tv_volume);
        enabled = context.getResources().getBoolean(R.bool.per_app_volume);
    }

    void onWindow(@NonNull String pkg, @NonNull String className) {
        if (!enabled || pkg.equals(current) || PANELS.contains(pkg)) return;
        if (pkg.equals(ogPackage)) {
            // The screensaver is in this package too, and it can start over any app.
            if (!className.equals(MainActivity.class.getName())) return;
        } else if (!isApp(pkg)) {
            return;
        }
        boolean speaker = !headphonesConnected();
        if (speaker) remember();
        stopGlide();
        current = pkg;
        // Muted stays muted: setting a level would switch the sound back on.
        if (speaker && !audio.isStreamMute(STREAM)) moveTo(levelFor(pkg));
    }

    void release() {
        stopGlide();
    }

    private boolean isApp(String pkg) {
        return pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null;
    }

    private int levelFor(String pkg) {
        if (pkg.equals(ogPackage)) return ogVolume;
        if (pkg.equals(liveTvPackage)) return liveTvVolume;
        return prefs.getInt(pkg, ogVolume);
    }

    private void remember() {
        if (current.isEmpty() || current.equals(ogPackage) || current.equals(liveTvPackage)
                || audio.isStreamMute(STREAM)) return;
        prefs.edit().putInt(current, gliding ? target : audio.getStreamVolume(STREAM)).apply();
    }

    /** Louder is a short glide, so 20 to 60 is not a shock. Quieter is immediate. */
    private void moveTo(int level) {
        target = Math.min(level, audio.getStreamMaxVolume(STREAM));
        lastSet = audio.getStreamVolume(STREAM);
        if (target <= lastSet) {
            audio.setStreamVolume(STREAM, target, 0);
            return;
        }
        gliding = true;
        step();
    }

    private void step() {
        // The person pressed a volume or mute key during the glide. Their choice wins.
        if (audio.isStreamMute(STREAM) || audio.getStreamVolume(STREAM) != lastSet) {
            gliding = false;
            return;
        }
        lastSet = Math.min(target, lastSet + STEP);
        audio.setStreamVolume(STREAM, lastSet, 0);
        gliding = lastSet < target;
        if (gliding) handler.postDelayed(step, STEP_MS);
    }

    private void stopGlide() {
        handler.removeCallbacks(step);
        gliding = false;
    }

    private boolean headphonesConnected() {
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (HEADPHONES.contains(device.getType())) return true;
        }
        return false;
    }
}
