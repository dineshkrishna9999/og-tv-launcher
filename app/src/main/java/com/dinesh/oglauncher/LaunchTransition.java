package com.dinesh.oglauncher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Grows the pressed card into a full-screen scene before its app opens, and folds it back on return.
 * It only scales and moves one full-size layer, because relayout per frame is too slow on a TV GPU.
 */
final class LaunchTransition {

    private static final long OPEN_MS = 340;
    private static final long CLOSE_MS = 300;
    private static final float CARD_RADIUS_DP = 12f;

    private final View overlay;
    private final ImageView heroLayer;
    private final ImageView cardLayer;
    private final View console;
    private final float cardRadius;

    private ValueAnimator animator;
    private float progress;
    private float startX, startY, startScaleX, startScaleY;

    LaunchTransition(@NonNull View overlay, @NonNull ImageView heroLayer, @NonNull ImageView cardLayer,
                     @NonNull View console) {
        this.overlay = overlay;
        this.heroLayer = heroLayer;
        this.cardLayer = cardLayer;
        this.console = console;
        cardRadius = CARD_RADIUS_DP * overlay.getResources().getDisplayMetrics().density;
        overlay.setPivotX(0f);
        overlay.setPivotY(0f);
        overlay.setClipToOutline(true);
        overlay.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                // The layer is scaled down, so the radius is scaled up to look like the card's corner.
                float radius = cardRadius * (1f - progress) / Math.max(0.05f, view.getScaleX());
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
    }

    boolean isActive() {
        return overlay.getVisibility() == View.VISIBLE;
    }

    void open(@NonNull View card, @Nullable Bitmap hero, @NonNull Runnable onOpened) {
        int[] cardPos = new int[2];
        int[] rootPos = new int[2];
        card.getLocationInWindow(cardPos);
        ((View) overlay.getParent()).getLocationInWindow(rootPos);
        startX = cardPos[0] - rootPos[0];
        startY = cardPos[1] - rootPos[1];
        startScaleX = card.getWidth() * card.getScaleX() / overlay.getWidth();
        startScaleY = card.getHeight() * card.getScaleY() / overlay.getHeight();

        cardLayer.setImageBitmap(snapshot(card));
        heroLayer.setImageBitmap(hero);
        apply(0f);
        overlay.setVisibility(View.VISIBLE);
        animateTo(1f, OPEN_MS, onOpened);
    }

    void close() {
        if (!isActive()) return;
        animateTo(0f, CLOSE_MS, this::clear);
    }

    void clear() {
        if (animator != null) animator.cancel();
        overlay.setVisibility(View.GONE);
        heroLayer.setImageDrawable(null);
        cardLayer.setImageDrawable(null);
        console.setAlpha(1f);
    }

    private void animateTo(float target, long duration, Runnable onEnd) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(duration);
        animator.setInterpolator(new PathInterpolator(0.3f, 0f, 0.1f, 1f));
        animator.addUpdateListener(a -> apply((float) a.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!cancelled) onEnd.run();
            }
        });
        animator.start();
    }

    private void apply(float p) {
        progress = p;
        overlay.setTranslationX(startX * (1f - p));
        overlay.setTranslationY(startY * (1f - p));
        overlay.setScaleX(startScaleX + (1f - startScaleX) * p);
        overlay.setScaleY(startScaleY + (1f - startScaleY) * p);
        overlay.invalidateOutline();
        cardLayer.setAlpha(1f - Math.min(1f, p / 0.45f));
        console.setAlpha(1f - Math.min(1f, p / 0.6f));
    }

    private static Bitmap snapshot(View card) {
        Bitmap bmp = Bitmap.createBitmap(card.getWidth(), card.getHeight(), Bitmap.Config.ARGB_8888);
        card.draw(new Canvas(bmp));
        return bmp;
    }
}
