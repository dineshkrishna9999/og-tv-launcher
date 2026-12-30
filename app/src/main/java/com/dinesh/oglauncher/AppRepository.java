package com.dinesh.oglauncher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Discovers installed Android TV apps and organizes them for Dinesh's TCL TV:
 * Home Signature Dock, Cinema Streaming/Players, and Apps Categories + Recent.
 */
public class AppRepository {

    public static class AppItem {
        public final String packageName;
        public final String label;
        @Nullable public final Drawable banner;
        @Nullable public final Drawable icon;
        public final boolean isLeanback;

        public AppItem(String packageName, String label, @Nullable Drawable banner,
                       @Nullable Drawable icon, boolean isLeanback) {
            this.packageName = packageName;
            this.label = label;
            this.banner = banner;
            this.icon = icon;
            this.isLeanback = isLeanback;
        }
    }

    private static final String PREFS = "og_launcher_prefs";
    private static final String KEY_RECENT = "recent_packages";
    private static final String KEY_PINNED = "pinned_packages";

    // Curated priority order for Dinesh's Signature Home Dock
    private static final List<String> DOCK_PRIORITY = Arrays.asList(
            "in.startv.hotstar",
            "org.smarttube.stable",
            "com.google.android.youtube.tv",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "com.google.android.youtube.tvmusic",
            "org.videolan.vlc",
            "org.courville.nova",
            "com.mxtech.videoplayer.ad",
            "com.tcl.tv",
            "com.yablio.sendfilestotv"
    );

    private static final Set<String> STREAMING_PKGS = new LinkedHashSet<>(Arrays.asList(
            "in.startv.hotstar",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "org.smarttube.stable",
            "com.google.android.youtube.tv",
            "com.google.android.youtube.tvmusic",
            "com.sonyliv",
            "com.graymatrix.did",
            "com.jio.media.stb.ondemand",
            "com.aha.aha",
            "com.apple.atve.androidtv.appletv",
            "com.disney.disneyplus",
            "com.spotify.tv.android",
            "com.tcl.tv"
    ));

    private static final Set<String> PLAYER_PKGS = new LinkedHashSet<>(Arrays.asList(
            "org.videolan.vlc",
            "org.courville.nova",
            "com.mxtech.videoplayer.ad",
            "com.mxtech.videoplayer.pro",
            "com.brouken.player",
            "org.xbmc.kodi",
            "com.yablio.sendfilestotv",
            "com.plexapp.android",
            "org.jellyfin.androidtv"
    ));

    private static final Set<String> HIDDEN_PKGS = new LinkedHashSet<>(Arrays.asList(
            "com.dinesh.oglauncher",
            "com.gathin.tvhome"
    ));

    private final Context context;
    private final PackageManager pm;
    private final SharedPreferences prefs;

    private final List<AppItem> allApps = new ArrayList<>();
    private final Map<String, AppItem> byPackage = new LinkedHashMap<>();

    public AppRepository(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.pm = this.context.getPackageManager();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public void reload() {
        allApps.clear();
        byPackage.clear();

        // 1. Leanback TV apps first (have TV banners)
        Intent leanback = new Intent(Intent.ACTION_MAIN);
        leanback.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        addResolved(pm.queryIntentActivities(leanback, 0), true);

        // 2. Standard launcher apps (sideloaded tools, browsers, players)
        Intent standard = new Intent(Intent.ACTION_MAIN);
        standard.addCategory(Intent.CATEGORY_LAUNCHER);
        addResolved(pm.queryIntentActivities(standard, 0), false);

        allApps.addAll(byPackage.values());
        Collections.sort(allApps, Comparator.comparing(a -> a.label.toLowerCase()));
    }

    private void addResolved(List<ResolveInfo> list, boolean leanback) {
        if (list == null) return;
        for (ResolveInfo ri : list) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || ai.packageName == null) continue;
            String pkg = ai.packageName;
            if (HIDDEN_PKGS.contains(pkg) || byPackage.containsKey(pkg)) continue;

            CharSequence rawLabel = ri.loadLabel(pm);
            String label = rawLabel != null ? rawLabel.toString().trim() : pkg;
            if ("TV".equalsIgnoreCase(label) && "com.tcl.tv".equals(pkg)) {
                label = "Act Dish TV";
            }

            Drawable banner = null;
            try {
                banner = ai.loadBanner(pm);
                if (banner == null && ai.applicationInfo != null) {
                    banner = pm.getApplicationBanner(ai.applicationInfo);
                }
            } catch (Exception ignored) {
            }

            Drawable icon = null;
            try {
                icon = ri.loadIcon(pm);
            } catch (Exception ignored) {
            }

            byPackage.put(pkg, new AppItem(pkg, label, banner, icon, leanback));
        }
    }

    public boolean isPinned(@NonNull String pkg) {
        return getPinnedPackages().contains(pkg);
    }

    public boolean togglePin(@NonNull String pkg) {
        LinkedHashSet<String> pinned = getPinnedPackages();
        boolean nowPinned;
        if (pinned.contains(pkg)) {
            pinned.remove(pkg);
            nowPinned = false;
        } else {
            LinkedHashSet<String> updated = new LinkedHashSet<>();
            updated.add(pkg);
            updated.addAll(pinned);
            pinned = updated;
            nowPinned = true;
        }
        StringBuilder sb = new StringBuilder();
        for (String p : pinned) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        prefs.edit().putString(KEY_PINNED, sb.toString()).apply();
        return nowPinned;
    }

    private LinkedHashSet<String> getPinnedPackages() {
        String raw = prefs.getString(KEY_PINNED, "");
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String p : raw.split(",")) {
                if (!p.isEmpty()) set.add(p);
            }
        }
        return set;
    }

    public List<AppItem> getHomeDock() {
        List<AppItem> dock = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String pkg : getPinnedPackages()) {
            AppItem item = byPackage.get(pkg);
            if (item != null && seen.add(pkg)) dock.add(item);
        }
        for (String pkg : DOCK_PRIORITY) {
            AppItem item = byPackage.get(pkg);
            if (item != null && seen.add(pkg)) dock.add(item);
        }
        if (dock.size() < 6) {
            for (AppItem item : allApps) {
                if (seen.add(item.packageName)) {
                    dock.add(item);
                    if (dock.size() >= 8) break;
                }
            }
        }
        return dock;
    }

    public List<AppItem> getStreamingApps() {
        List<AppItem> res = new ArrayList<>();
        for (String pkg : STREAMING_PKGS) {
            AppItem item = byPackage.get(pkg);
            if (item != null) res.add(item);
        }
        return res;
    }

    public List<AppItem> getPlayerApps() {
        List<AppItem> res = new ArrayList<>();
        for (String pkg : PLAYER_PKGS) {
            AppItem item = byPackage.get(pkg);
            if (item != null) res.add(item);
        }
        return res;
    }

    public List<AppItem> getUtilityApps() {
        List<AppItem> res = new ArrayList<>();
        for (AppItem item : allApps) {
            if (!STREAMING_PKGS.contains(item.packageName) && !PLAYER_PKGS.contains(item.packageName)) {
                res.add(item);
            }
        }
        return res;
    }

    public List<AppItem> getAllApps() {
        return new ArrayList<>(allApps);
    }

    public List<AppItem> getRecentApps() {
        String raw = prefs.getString(KEY_RECENT, "");
        List<AppItem> res = new ArrayList<>();
        if (raw != null && !raw.isEmpty()) {
            for (String pkg : raw.split(",")) {
                AppItem item = byPackage.get(pkg);
                if (item != null) res.add(item);
            }
        }
        return res;
    }

    public void recordLaunch(@NonNull String pkg) {
        String raw = prefs.getString(KEY_RECENT, "");
        LinkedHashSet<String> set = new LinkedHashSet<>();
        set.add(pkg);
        if (raw != null && !raw.isEmpty()) {
            for (String p : raw.split(",")) {
                if (!p.isEmpty()) set.add(p);
                if (set.size() >= 12) break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String p : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        prefs.edit().putString(KEY_RECENT, sb.toString()).apply();
    }

    @Nullable
    public Intent getLaunchIntent(@NonNull String pkg) {
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) {
            intent = pm.getLaunchIntentForPackage(pkg);
        }
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return intent;
    }
}
