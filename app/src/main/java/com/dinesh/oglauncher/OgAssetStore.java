package com.dinesh.oglauncher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Discovers, caches, and hot-reloads custom OG assets from app-specific external storage
 * (/sdcard/Android/data/com.dinesh.oglauncher/files/, Scoped Storage native) with fallback
 * to /sdcard/OGLauncher/:
 *  - cards/<packageName>.{jpg,png,webp}   (640x360 app cards)
 *  - heroes/<packageName>.{mp4,jpg,png}   (per-app hero backdrops)
 *  - {home,dragon,katana,cinema,apps}.{mp4,jpg,png}
 */
public class OgAssetStore {

    public static final File LEGACY_DIR = new File("/sdcard/OGLauncher");

    private static final String[] IMAGE_EXTS = {".jpg", ".jpeg", ".png", ".webp"};

    private final List<File> rootDirs = new ArrayList<>();
    private final LruCache<String, Bitmap> cardCache;
    private final LruCache<String, Bitmap> backdropCache;
    private final Map<String, File> cardIndex = new HashMap<>();
    private final Map<String, File> heroVideoIndex = new HashMap<>();
    private final Map<String, File> heroImageIndex = new HashMap<>();
    private final List<File> homeScenes = new ArrayList<>();

    public OgAssetStore(@NonNull Context context) {
        File extFiles = context.getExternalFilesDir(null);
        if (extFiles != null) {
            rootDirs.add(extFiles);
        }
        rootDirs.add(LEGACY_DIR);

        // 10 MB LRU cache for 640x360 cards + 14 MB for 1280x720 tab/hero posters (RGB_565)
        cardCache = new LruCache<String, Bitmap>(10 * 1024) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
        backdropCache = new LruCache<String, Bitmap>(14 * 1024) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
        rescan();
    }

    public boolean hasAnyCustomAssets() {
        return !cardIndex.isEmpty() || !homeScenes.isEmpty() || getTabImage("home") != null;
    }

    public void rescan() {
        cardCache.evictAll();
        backdropCache.evictAll();
        cardIndex.clear();
        heroVideoIndex.clear();
        heroImageIndex.clear();
        homeScenes.clear();

        // Scan legacy first, then primary app-external dir so primary overrides legacy
        for (int i = rootDirs.size() - 1; i >= 0; i--) {
            File root = rootDirs.get(i);
            indexDirectory(new File(root, "cards"), cardIndex, null);
            indexDirectory(new File(root, "heroes"), heroImageIndex, heroVideoIndex);
        }

        String[] ordered = {"home.mp4", "dragon.mp4", "katana.mp4", "og.mp4", "scene1.mp4", "scene2.mp4"};
        for (String name : ordered) {
            File f = findInRoots(name, 4096);
            if (f != null) {
                homeScenes.add(f);
            }
        }
    }

    @Nullable
    private File findInRoots(String relName, long minBytes) {
        for (File root : rootDirs) {
            File f = new File(root, relName);
            if (isReadableFile(f, minBytes)) return f;
        }
        return null;
    }

    /** Pre-warms tab posters and custom cards off the UI thread for instant 60 FPS switching. */
    public void preloadAllAsync(@Nullable Runnable onDone) {
        new Thread(() -> {
            String[] tabs = {"home", "dragon", "katana", "cinema", "apps"};
            for (String t : tabs) {
                File img = getTabImage(t);
                if (img != null) getCachedBackdrop(img);
            }
            for (String pkg : new ArrayList<>(cardIndex.keySet())) {
                getCustomCard(pkg);
            }
            if (onDone != null) onDone.run();
        }, "og-asset-preload").start();
    }

    @Nullable
    public Bitmap getCachedBackdrop(@Nullable File file) {
        if (file == null || !isReadableFile(file, 512)) return null;
        String key = file.getAbsolutePath();
        Bitmap cached = backdropCache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;

        Bitmap bmp = decodeSampled(file, 1280, 720);
        if (bmp != null) {
            backdropCache.put(key, bmp);
        }
        return bmp;
    }

    private void indexDirectory(File dir, @Nullable Map<String, File> imgMap, @Nullable Map<String, File> vidMap) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!isReadableFile(f, 512)) continue;
            String name = f.getName();
            int dot = name.lastIndexOf('.');
            if (dot <= 0) continue;
            String base = name.substring(0, dot);
            String ext = name.substring(dot).toLowerCase();
            if (vidMap != null && ".mp4".equals(ext) && f.length() > 4096) {
                vidMap.put(base, f);
            } else if (imgMap != null && isImageExt(ext)) {
                imgMap.put(base, f);
            }
        }
    }

    private boolean isImageExt(String ext) {
        for (String e : IMAGE_EXTS) {
            if (e.equals(ext)) return true;
        }
        return false;
    }

    private boolean isReadableFile(@Nullable File f, long minBytes) {
        return f != null && f.exists() && f.isFile() && f.canRead() && f.length() >= minBytes;
    }

    @Nullable
    public Bitmap getCustomCard(@NonNull String packageName) {
        Bitmap cached = cardCache.get(packageName);
        if (cached != null && !cached.isRecycled()) return cached;

        File file = cardIndex.get(packageName);
        if (file == null || !isReadableFile(file, 512)) return null;

        Bitmap bmp = decodeSampled(file, 640, 360);
        if (bmp != null) {
            cardCache.put(packageName, bmp);
        }
        return bmp;
    }

    public boolean hasCustomCard(@NonNull String packageName) {
        return cardIndex.containsKey(packageName);
    }

    @Nullable
    public File getAppHeroVideo(@NonNull String packageName) {
        File f = heroVideoIndex.get(packageName);
        return isReadableFile(f, 4096) ? f : null;
    }

    @Nullable
    public File getAppHeroImage(@NonNull String packageName) {
        File f = heroImageIndex.get(packageName);
        return isReadableFile(f, 512) ? f : null;
    }

    @Nullable
    public File getTabVideo(@NonNull String baseName) {
        return findInRoots(baseName + ".mp4", 4096);
    }

    @Nullable
    public File getTabImage(@NonNull String baseName) {
        for (String ext : IMAGE_EXTS) {
            File f = findInRoots(baseName + ext, 512);
            if (f != null) return f;
        }
        return null;
    }

    public List<File> getHomeScenes() {
        return homeScenes;
    }

    @Nullable
    private Bitmap decodeSampled(File file, int reqW, int reqH) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int sample = 1;
            while (opts.outWidth / sample > reqW * 2 || opts.outHeight / sample > reqH * 2) {
                sample *= 2;
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Exception e) {
            return null;
        }
    }
}
