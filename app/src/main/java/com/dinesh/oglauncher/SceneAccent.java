package com.dinesh.oglauncher;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Picks the dominant vivid hue of a backdrop so focus accents match the scene
 * (gold on a sunset, crimson on noir). Runs on a 32x18 thumbnail: well under 1 ms.
 */
final class SceneAccent {

    @ColorInt static final int DEFAULT = 0xFFE52236;
    private static final int BINS = 12;
    private static final Map<Bitmap, Integer> CACHE = new WeakHashMap<>();

    private SceneAccent() {}

    @ColorInt
    static int from(@Nullable Bitmap src) {
        if (src == null || src.isRecycled()) return DEFAULT;
        Integer cached = CACHE.get(src);
        if (cached != null) return cached;

        Bitmap thumb = Bitmap.createScaledBitmap(src, 32, 18, true);
        int[] px = new int[32 * 18];
        thumb.getPixels(px, 0, 32, 0, 0, 32, 18);
        if (thumb != src) thumb.recycle();

        float[] weight = new float[BINS];
        float[] sumH = new float[BINS];
        float[] hsv = new float[3];
        for (int c : px) {
            Color.colorToHSV(c, hsv);
            if (hsv[2] < 0.3f || hsv[1] < 0.3f) continue;
            float w = hsv[1] * hsv[2];
            int bin = (int) (hsv[0] / 360f * BINS) % BINS;
            weight[bin] += w;
            sumH[bin] += hsv[0] * w;
        }

        int best = -1;
        float bestW = 0f;
        for (int i = 0; i < BINS; i++) {
            if (weight[i] > bestW) {
                bestW = weight[i];
                best = i;
            }
        }

        int accent = DEFAULT;
        // A near-greyscale scene keeps the signature crimson.
        if (best >= 0 && bestW > px.length * 0.04f) {
            float hue = sumH[best] / weight[best];
            accent = Color.HSVToColor(new float[]{hue, 0.78f, 0.96f});
        }
        CACHE.put(src, accent);
        return accent;
    }

    @ColorInt
    static int withAlpha(@ColorInt int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
