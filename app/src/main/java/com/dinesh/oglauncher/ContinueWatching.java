package com.dinesh.oglauncher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.media.tv.TvContract.WatchNextPrograms;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads what streaming apps share in Android's Watch Next table. Needs READ_TV_LISTINGS, which the
 * install script grants. An app that shares nothing simply has no entry.
 */
final class ContinueWatching {

    static final class Entry {
        final String packageName;
        final String title;
        final String subtitle;
        final int progressPercent;
        final Intent intent;
        private final long lastEngaged;

        private Entry(String packageName, String title, String subtitle, int progressPercent, Intent intent,
                      long lastEngaged) {
            this.packageName = packageName;
            this.title = title;
            this.subtitle = subtitle;
            this.progressPercent = progressPercent;
            this.intent = intent;
            this.lastEngaged = lastEngaged;
        }
    }

    private static final String TAG = "OgContinue";
    private static final String PERMISSION = "android.permission.READ_TV_LISTINGS";
    private static final int MAX_ENTRIES = 8;
    private static final int FINISHED_PERCENT = 95;
    private static final long MAX_AGE_MS = 45L * 24 * 60 * 60 * 1000;

    // Named columns on purpose: a null projection fails on some TVs that lack a default column.
    private static final String[] COLUMNS = {
            WatchNextPrograms.COLUMN_PACKAGE_NAME,
            WatchNextPrograms.COLUMN_TITLE,
            WatchNextPrograms.COLUMN_EPISODE_TITLE,
            WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            WatchNextPrograms.COLUMN_INTENT_URI,
            WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
            WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
            WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            WatchNextPrograms.COLUMN_DURATION_MILLIS,
    };

    private ContinueWatching() {
    }

    /** Blocking read. Call it off the UI thread. */
    @NonNull
    static List<Entry> load(@NonNull Context ctx) {
        List<Entry> entries = new ArrayList<>();
        if (ctx.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) return entries;
        // No selection: the provider rejects one from an app without its privileged permission.
        try (Cursor c = ctx.getContentResolver().query(
                TvContract.WatchNextPrograms.CONTENT_URI, COLUMNS, null, null, null)) {
            while (c != null && c.moveToNext()) {
                Entry entry = read(ctx, c);
                if (entry != null) entries.add(entry);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Watch Next is not readable on this TV", e);
        }
        Collections.sort(entries, (a, b) -> Long.compare(b.lastEngaged, a.lastEngaged));
        return newestPerTitle(entries);
    }

    private static List<Entry> newestPerTitle(List<Entry> sorted) {
        List<Entry> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Entry e : sorted) {
            if (result.size() == MAX_ENTRIES) break;
            if (seen.add(e.packageName + '\n' + e.title)) result.add(e);
        }
        return result;
    }

    @Nullable
    private static Entry read(Context ctx, Cursor c) {
        String pkg = c.getString(0);
        String title = c.getString(1);
        int type = c.getInt(6);
        long engaged = c.getLong(7);
        long duration = c.getLong(9);
        int progress = duration > 0 ? (int) Math.min(100, c.getLong(8) * 100 / duration) : 0;

        boolean resumable = type == WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                || type == WatchNextPrograms.WATCH_NEXT_TYPE_NEXT;
        boolean recent = System.currentTimeMillis() - engaged < MAX_AGE_MS;
        if (!resumable || !recent || progress >= FINISHED_PERCENT
                || TextUtils.isEmpty(pkg) || TextUtils.isEmpty(title)) return null;

        Intent intent = safeIntent(ctx, pkg, c.getString(5));
        if (intent == null) return null;
        return new Entry(pkg, title, episodeLine(c.getString(3), c.getString(4), c.getString(2)), progress, intent, engaged);
    }

    /** The row comes from another app, so its link may only open that same app. */
    @Nullable
    private static Intent safeIntent(Context ctx, String pkg, @Nullable String uri) {
        if (TextUtils.isEmpty(uri)) return null;
        try {
            Intent intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME);
            intent.setSelector(null);
            intent.setComponent(intent.getComponent() != null
                    && pkg.equals(intent.getComponent().getPackageName()) ? intent.getComponent() : null);
            intent.setPackage(pkg);
            intent.setClipData(null);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return intent.resolveActivity(ctx.getPackageManager()) != null ? intent : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static String episodeLine(String season, String episode, String episodeTitle) {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(season)) sb.append('S').append(season);
        if (!TextUtils.isEmpty(episode)) sb.append(sb.length() > 0 ? " " : "").append('E').append(episode);
        if (!TextUtils.isEmpty(episodeTitle)) sb.append(sb.length() > 0 ? "  ·  " : "").append(episodeTitle);
        return sb.toString();
    }
}
