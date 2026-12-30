package com.dinesh.oglauncher;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * OG screensaver: slow scenes with a large clock. Stills only, so the video decoder can rest.
 * The clock moves with every scene to protect the panel, and everything dims at night.
 */
public final class OgDreamService extends DreamService {

    private static final long SCENE_MS = 24_000;
    private static final long CROSSFADE_MS = 2_400;
    private static final float ZOOM = 1.09f;
    private static final float NIGHT_SHADE = 0.62f;
    private static final float NIGHT_CLOCK = 0.55f;
    private static final int[] BUILT_IN = {R.drawable.bg_home, R.drawable.bg_cinema, R.drawable.bg_apps};
    /** Clock offsets in dp, one per scene. */
    private static final int[][] CLOCK_STEPS = {{0, 0}, {26, -18}, {10, -40}, {40, -8}, {18, -28}};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable nextScene = this::showNextScene;
    private OgAssetStore assets;
    private List<File> scenes;
    private ImageView front, back;
    private View shade, clock;
    private int index;
    private boolean showing;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setContentView(R.layout.dream_og);
        front = findViewById(R.id.dream_front);
        back = findViewById(R.id.dream_back);
        shade = findViewById(R.id.dream_shade);
        clock = findViewById(R.id.dream_clock);
        assets = new OgAssetStore(this);
        scenes = assets.getAllScenes();
        Collections.shuffle(scenes);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        showing = true;
        showNextScene();
    }

    @Override
    public void onDreamingStopped() {
        showing = false;
        handler.removeCallbacks(nextScene);
        front.animate().cancel();
        back.animate().cancel();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        assets.release();
        super.onDetachedFromWindow();
    }

    private void showNextScene() {
        applyNight();
        if (scenes.isEmpty()) {
            front.setImageResource(BUILT_IN[index % BUILT_IN.length]);
            reveal();
        } else {
            assets.loadBackdrop(scenes.get(index % scenes.size()), this::showBitmap);
        }
        handler.postDelayed(nextScene, SCENE_MS);
    }

    private void showBitmap(Bitmap bitmap) {
        if (!showing) return;
        if (bitmap == null) {
            // A broken file must not hold the screensaver on one scene.
            index++;
            return;
        }
        front.setImageBitmap(bitmap);
        reveal();
    }

    private void reveal() {
        boolean zoomIn = index % 2 == 0;
        front.animate().cancel();
        front.setAlpha(0f);
        front.setScaleX(zoomIn ? 1f : ZOOM);
        front.setScaleY(zoomIn ? 1f : ZOOM);
        front.bringToFront();
        shade.bringToFront();
        clock.bringToFront();
        front.animate().alpha(1f).setDuration(CROSSFADE_MS).setInterpolator(new LinearInterpolator()).start();
        front.animate().scaleX(zoomIn ? ZOOM : 1f).scaleY(zoomIn ? ZOOM : 1f)
                .setDuration(SCENE_MS + CROSSFADE_MS).setInterpolator(new LinearInterpolator()).start();

        float density = getResources().getDisplayMetrics().density;
        int[] step = CLOCK_STEPS[index % CLOCK_STEPS.length];
        clock.animate().translationX(step[0] * density).translationY(step[1] * density)
                .setDuration(CROSSFADE_MS).start();

        ImageView shown = front;
        front = back;
        back = shown;
        index++;
    }

    private void applyNight() {
        boolean night = NightHours.isNight();
        setScreenBright(!night);
        shade.animate().alpha(night ? NIGHT_SHADE : 0f).setDuration(CROSSFADE_MS).start();
        clock.animate().alpha(night ? NIGHT_CLOCK : 1f).setDuration(CROSSFADE_MS).start();
    }
}
