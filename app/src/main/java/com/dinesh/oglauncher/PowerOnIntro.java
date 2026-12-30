package com.dinesh.oglauncher;

import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;

/** Short OG logo reveal when the TV starts or wakes. Any key skips it. */
final class PowerOnIntro {

    private static final long REVEAL_MS = 900;
    static final long TOTAL_MS = 1500;
    private static final long FADE_MS = 260;

    private final View overlay;
    private final View logo;
    private final View laser;
    private final Runnable finish = this::finish;
    private Runnable onEnd;

    PowerOnIntro(@NonNull View overlay) {
        this.overlay = overlay;
        logo = overlay.findViewById(R.id.intro_logo);
        laser = overlay.findViewById(R.id.intro_laser);
    }

    boolean isRunning() {
        return onEnd != null;
    }

    void play(@NonNull Runnable onEnd) {
        this.onEnd = onEnd;
        overlay.animate().cancel();
        overlay.setAlpha(1f);
        overlay.setVisibility(View.VISIBLE);

        PathInterpolator ease = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
        logo.setAlpha(0f);
        logo.setScaleX(1.22f);
        logo.setScaleY(1.22f);
        logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(REVEAL_MS).setInterpolator(ease).start();

        laser.setAlpha(1f);
        laser.setScaleX(0f);
        laser.animate().scaleX(1f).setStartDelay(220).setDuration(REVEAL_MS).setInterpolator(ease).start();

        overlay.removeCallbacks(finish);
        overlay.postDelayed(finish, TOTAL_MS);
    }

    void finish() {
        if (!isRunning()) return;
        overlay.removeCallbacks(finish);
        Runnable next = onEnd;
        onEnd = null;
        next.run();
        overlay.animate().alpha(0f).setDuration(FADE_MS)
                .withEndAction(() -> overlay.setVisibility(View.GONE)).start();
    }

    /** Drops the intro without running the next step, for when another screen takes over. */
    void abort() {
        overlay.removeCallbacks(finish);
        overlay.animate().cancel();
        overlay.setVisibility(View.GONE);
        onEnd = null;
    }
}
