package com.dinesh.oglauncher;

import android.app.ActivityManager;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Slide-in Control Center: live clock, network, volume, storage and memory, plus
 * shortcuts into system settings. Refreshes every 2 s only while visible.
 */
final class ControlCenter {

    interface Sounds {
        void select();
    }

    private static final long REFRESH_MS = 2000;

    private final Context ctx;
    private final Dialog dialog;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Sounds sounds;
    private final int accent;
    private final float density;
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("h:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault());

    private final TextView sleepValue, nightValue;
    private final TextView clock, date, netTitle, netDetail, volValue, storageValue, memoryValue;
    private final ProgressBar volBar, storageBar, memoryBar;
    private final ViewGroup bars;
    private final AudioManager audio;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    static void show(@NonNull Context ctx, int accent, @NonNull Sounds sounds, boolean focusNetwork) {
        new ControlCenter(ctx, accent, sounds).open(focusNetwork);
    }

    private ControlCenter(Context ctx, int accent, Sounds sounds) {
        this.ctx = ctx;
        this.accent = accent;
        this.sounds = sounds;
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);

        dialog = new Dialog(ctx, R.style.OgDialog);
        dialog.setContentView(R.layout.dialog_control_center);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.END | Gravity.FILL_VERTICAL);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.4f);
        }

        clock = dialog.findViewById(R.id.cc_clock);
        date = dialog.findViewById(R.id.cc_date);
        netTitle = dialog.findViewById(R.id.cc_net_title);
        netDetail = dialog.findViewById(R.id.cc_net_detail);
        sleepValue = dialog.findViewById(R.id.cc_sleep_value);
        nightValue = dialog.findViewById(R.id.cc_night_value);
        volValue = dialog.findViewById(R.id.cc_vol_value);
        storageValue = dialog.findViewById(R.id.cc_storage_value);
        memoryValue = dialog.findViewById(R.id.cc_memory_value);
        volBar = dialog.findViewById(R.id.cc_vol_bar);
        storageBar = dialog.findViewById(R.id.cc_storage_bar);
        memoryBar = dialog.findViewById(R.id.cc_memory_bar);
        bars = dialog.findViewById(R.id.cc_bars);

        ((TextView) dialog.findViewById(R.id.cc_eyebrow)).setTextColor(accent);
        ColorStateList tint = ColorStateList.valueOf(accent);
        ColorStateList track = ColorStateList.valueOf(0x33FFFFFF);
        for (ProgressBar pb : new ProgressBar[]{volBar, storageBar, memoryBar}) {
            pb.setProgressTintList(tint);
            pb.setProgressBackgroundTintList(track);
            pb.setMax(100);
        }

        for (int id : new int[]{R.id.cc_network, R.id.cc_volume, R.id.cc_sleep, R.id.cc_night, R.id.cc_go_wifi,
                R.id.cc_go_bt, R.id.cc_go_display, R.id.cc_go_all}) {
            dialog.findViewById(id).setBackground(tileBackground());
        }

        wire();
    }

    private StateListDrawable tileBackground() {
        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(10f * density);
        focused.setColor(SceneAccent.withAlpha(accent, 0x38));
        focused.setStroke(Math.round(2f * density), accent);
        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(10f * density);
        normal.setColor(0x8C12141B);
        normal.setStroke(Math.max(1, Math.round(density)), 0x40FFFFFF);
        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[0], normal);
        return sld;
    }

    private void wire() {
        View network = dialog.findViewById(R.id.cc_network);
        network.setOnClickListener(v -> openSettings(Settings.ACTION_WIFI_SETTINGS));

        View volume = dialog.findViewById(R.id.cc_volume);
        volume.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN || audio == null) return false;
            int dir;
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) dir = AudioManager.ADJUST_RAISE;
            else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) dir = AudioManager.ADJUST_LOWER;
            else return false;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0);
            refreshVolume();
            return true;
        });
        volume.setOnClickListener(v -> {
            if (audio == null) return;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
            refreshVolume();
        });

        wireStepper(R.id.cc_sleep, (service, by) -> service.sleepTimer().step(by));
        wireStepper(R.id.cc_night, (service, by) ->
                service.nightShade().setMode(NightShade.savedMode(ctx).step(by)));

        dialog.findViewById(R.id.cc_go_wifi).setOnClickListener(v -> openSettings(Settings.ACTION_WIFI_SETTINGS));
        dialog.findViewById(R.id.cc_go_bt).setOnClickListener(v -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS));
        dialog.findViewById(R.id.cc_go_display).setOnClickListener(v -> openSettings(Settings.ACTION_DISPLAY_SETTINGS));
        dialog.findViewById(R.id.cc_go_all).setOnClickListener(v -> openSettings(Settings.ACTION_SETTINGS));

        dialog.setOnDismissListener(d -> handler.removeCallbacks(ticker));
    }

    private interface Stepper {
        void step(StockHomeRedirectService service, int by);
    }

    /** OK moves to the next choice. Left and right stay free for moving between the two tiles. */
    private void wireStepper(int tileId, Stepper stepper) {
        dialog.findViewById(tileId).setOnClickListener(v -> {
            StockHomeRedirectService service = StockHomeRedirectService.running();
            if (service == null) {
                openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                return;
            }
            sounds.select();
            stepper.step(service, 1);
            refreshComfort();
        });
    }

    private void refreshComfort() {
        if (StockHomeRedirectService.running() == null) {
            sleepValue.setText(R.string.cc_needs_service);
            nightValue.setText(R.string.cc_needs_service);
            return;
        }
        int left = SleepTimer.minutesLeft(ctx);
        sleepValue.setText(left == 0 ? ctx.getString(R.string.cc_off) : ctx.getString(R.string.cc_minutes, left));
        nightValue.setText(NightShade.savedMode(ctx).label);
    }

    private void open(boolean focusNetwork) {
        dialog.show();
        View root = dialog.findViewById(R.id.cc_root);
        root.setTranslationX(420f * density);
        root.setAlpha(0f);
        root.animate().translationX(0f).alpha(1f).setDuration(280)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
        dialog.findViewById(focusNetwork ? R.id.cc_network : R.id.cc_volume).requestFocus();
        ticker.run();
    }

    private void openSettings(String action) {
        sounds.select();
        dialog.dismiss();
        try {
            ctx.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            try {
                ctx.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception ignored) {
            }
        }
    }

    private void refresh() {
        Date now = new Date();
        clock.setText(clockFmt.format(now));
        date.setText(dateFmt.format(now));
        refreshNetwork();
        refreshVolume();
        refreshComfort();
        refreshStorage();
        refreshMemory();
    }

    private void refreshNetwork() {
        String title = "Offline";
        String detail = "No network connection";
        int level = 0;
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm != null && cm.getActiveNetwork() != null
                    ? cm.getNetworkCapabilities(cm.getActiveNetwork()) : null;
            if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                title = "Ethernet";
                detail = "Wired connection";
                level = 4;
            } else if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                @SuppressWarnings("deprecation")
                WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
                int rssi = info != null ? info.getRssi()
                        : Build.VERSION.SDK_INT >= 29 ? nc.getSignalStrength() : -100;
                level = WifiManager.calculateSignalLevel(rssi, 5);
                String[] quality = {"Very weak", "Weak", "Fair", "Good", "Excellent"};
                StringBuilder sb = new StringBuilder(quality[Math.max(0, Math.min(4, level))]);
                if (info != null) {
                    int f = info.getFrequency();
                    if (f > 0) sb.append("  ·  ").append(f >= 5900 ? "6 GHz" : f >= 4900 ? "5 GHz" : "2.4 GHz");
                    if (info.getLinkSpeed() > 0) sb.append("  ·  ").append(info.getLinkSpeed()).append(" Mbps");
                }
                boolean validated = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                title = validated ? "Wi-Fi connected" : "Wi-Fi · no internet";
                detail = sb.toString();
            }
        } catch (Exception ignored) {
        }
        netTitle.setText(title);
        netDetail.setText(detail);
        for (int i = 0; i < bars.getChildCount(); i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(2f * density);
            g.setColor(i < level ? accent : 0x40FFFFFF);
            bars.getChildAt(i).setBackground(g);
        }
    }

    private void refreshVolume() {
        if (audio == null) return;
        int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        int cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean muted = audio.isStreamMute(AudioManager.STREAM_MUSIC);
        volValue.setText(muted ? "Muted · " + cur : String.valueOf(cur));
        volBar.setProgress(cur * 100 / max);
        volBar.setAlpha(muted ? 0.35f : 1f);
    }

    private void refreshStorage() {
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            long total = fs.getTotalBytes();
            long free = fs.getAvailableBytes();
            storageValue.setText(gb(free) + " free of " + gb(total));
            storageBar.setProgress(total > 0 ? (int) ((total - free) * 100 / total) : 0);
        } catch (Exception ignored) {
        }
    }

    private void refreshMemory() {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        memoryValue.setText(gb(mi.availMem) + " free of " + gb(mi.totalMem));
        memoryBar.setProgress(mi.totalMem > 0 ? (int) ((mi.totalMem - mi.availMem) * 100 / mi.totalMem) : 0);
    }

    private static String gb(long bytes) {
        return String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824f);
    }
}
