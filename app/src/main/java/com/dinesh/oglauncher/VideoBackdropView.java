package com.dinesh.oglauncher;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.Surface;
import android.view.TextureView;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 60 FPS Zero-Jank Video & Poster Backdrop:
 * - Instant crossfade between pre-cached poster bitmaps (zero disk I/O on UI thread).
 * - Debounced (320ms) hardware MP4 startup so rapid tab switching never stutters.
 * - All MediaPlayer stop/release IPC runs off the UI thread on a dedicated serial executor.
 */
public class VideoBackdropView extends FrameLayout implements TextureView.SurfaceTextureListener {

    public interface VideoStateListener {
        void onVideoPlayingChanged(boolean playing);
    }

    public interface AccentListener {
        void onSceneAccent(int color);
    }

    private final ImageView bgBack;
    private final ImageView bgFront;
    private final TextureView textureView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService playerExec = Executors.newSingleThreadExecutor();
    private final DecelerateInterpolator easeOut = new DecelerateInterpolator(1.6f);

    private MediaPlayer mediaPlayer;
    private Surface surface;
    private File pendingVideoFile;
    private File activeVideoFile;
    private Runnable pendingVideoStart;
    private VideoStateListener stateListener;
    private AccentListener accentListener;
    private ObjectAnimator kenBurns;
    private boolean active = true;
    private int sceneToken = 0;

    public VideoBackdropView(@NonNull Context context) {
        this(context, null);
    }

    public VideoBackdropView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        bgBack = createImageLayer(context);
        bgFront = createImageLayer(context);
        addView(bgBack);
        addView(bgFront);

        textureView = new TextureView(context);
        textureView.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        textureView.setSurfaceTextureListener(this);
        textureView.setAlpha(0f);
        addView(textureView);
    }

    private ImageView createImageLayer(Context ctx) {
        ImageView iv = new ImageView(ctx);
        iv.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        return iv;
    }

    public void setVideoStateListener(@Nullable VideoStateListener listener) {
        this.stateListener = listener;
    }

    public void setAccentListener(@Nullable AccentListener listener) {
        this.accentListener = listener;
    }

    public void setScene(@Nullable File videoFile, @Nullable Bitmap preloadedPoster, @DrawableRes int fallbackRes) {
        final int token = ++sceneToken;

        // 1. Crossfade static poster immediately on GPU (<1ms, zero main-thread I/O)
        bgBack.setImageDrawable(bgFront.getDrawable());
        bgFront.animate().cancel();
        if (preloadedPoster != null && !preloadedPoster.isRecycled()) {
            bgFront.setImageBitmap(preloadedPoster);
        } else {
            bgFront.setImageResource(fallbackRes);
        }
        bgFront.setAlpha(0f);
        bgFront.animate().alpha(1f).setDuration(360).setInterpolator(easeOut).start();
        bgBack.setScaleX(bgFront.getScaleX());
        bgBack.setScaleY(bgFront.getScaleY());
        startKenBurns();

        if (accentListener != null) {
            accentListener.onSceneAccent(SceneAccent.from(preloadedPoster));
        }

        // 2. Cancel any queued video start from a tab we just passed through
        if (pendingVideoStart != null) {
            mainHandler.removeCallbacks(pendingVideoStart);
            pendingVideoStart = null;
        }

        if (videoFile != null && videoFile.equals(activeVideoFile) && textureView.getAlpha() > 0.5f) {
            stopKenBurns();
            return;
        }

        textureView.animate().cancel();
        textureView.animate().alpha(0f).setDuration(160).start();
        pendingVideoFile = videoFile;

        if (videoFile != null && videoFile.exists() && videoFile.canRead()) {
            pendingVideoStart = () -> {
                if (active && surface != null && token == sceneToken) {
                    startVideoAsync(videoFile, token);
                }
            };
            mainHandler.postDelayed(pendingVideoStart, 320);
        } else {
            releasePlayerAsync();
            notifyPlaying(false);
        }
    }

    public void resumeVideo() {
        active = true;
        final int token = ++sceneToken;
        if (pendingVideoFile == null) startKenBurns();
        if (pendingVideoFile != null && surface != null) {
            File target = pendingVideoFile;
            pendingVideoStart = () -> {
                if (active && surface != null && token == sceneToken) {
                    startVideoAsync(target, token);
                }
            };
            mainHandler.postDelayed(pendingVideoStart, 180);
        }
    }

    public void stopVideo() {
        active = false;
        sceneToken++;
        stopKenBurns();
        if (pendingVideoStart != null) {
            mainHandler.removeCallbacks(pendingVideoStart);
            pendingVideoStart = null;
        }
        textureView.animate().cancel();
        textureView.setAlpha(0f);
        releasePlayerAsync();
        notifyPlaying(false);
    }

    private void startVideoAsync(@NonNull File file, int token) {
        final Surface targetSurface = surface;
        if (targetSurface == null) return;

        playerExec.execute(() -> {
            releasePlayerInternal();
            if (!active || token != sceneToken) return;
            try {
                MediaPlayer mp = new MediaPlayer();
                mp.setDataSource(file.getAbsolutePath());
                mp.setSurface(targetSurface);
                mp.setLooping(true);
                mp.setVolume(0f, 0f);
                mp.setOnVideoSizeChangedListener((player, w, h) ->
                        mainHandler.post(() -> applyCenterCrop(w, h)));
                mp.setOnPreparedListener(player -> {
                    if (!active || token != sceneToken) {
                        playerExec.execute(this::releasePlayerInternal);
                        return;
                    }
                    int vw = player.getVideoWidth();
                    int vh = player.getVideoHeight();
                    mainHandler.post(() -> {
                        if (!active || token != sceneToken) return;
                        applyCenterCrop(vw, vh);
                        try {
                            player.start();
                            activeVideoFile = file;
                            textureView.animate().alpha(1f).setDuration(300).setInterpolator(easeOut).start();
                            notifyPlaying(true);
                        } catch (Exception ignored) {
                        }
                    });
                });
                mp.setOnErrorListener((player, what, extra) -> {
                    playerExec.execute(this::releasePlayerInternal);
                    mainHandler.post(() -> {
                        textureView.setAlpha(0f);
                        notifyPlaying(false);
                    });
                    return true;
                });
                mp.prepareAsync();
                mediaPlayer = mp;
            } catch (Exception ignored) {
                releasePlayerInternal();
                mainHandler.post(() -> {
                    textureView.setAlpha(0f);
                    notifyPlaying(false);
                });
            }
        });
    }

    private void releasePlayerAsync() {
        playerExec.execute(this::releasePlayerInternal);
    }

    private void releasePlayerInternal() {
        activeVideoFile = null;
        MediaPlayer mp = mediaPlayer;
        mediaPlayer = null;
        if (mp != null) {
            try {
                if (mp.isPlaying()) mp.stop();
            } catch (Exception ignored) {
            }
            try {
                mp.release();
            } catch (Exception ignored) {
            }
        }
    }

    /** Slow drift on still backdrops so they feel alive; stopped whenever video covers them. */
    private void startKenBurns() {
        stopKenBurns();
        bgFront.setScaleX(1f);
        bgFront.setScaleY(1f);
        if (!active) return;
        kenBurns = ObjectAnimator.ofPropertyValuesHolder(bgFront,
                PropertyValuesHolder.ofFloat(SCALE_X, 1f, 1.06f),
                PropertyValuesHolder.ofFloat(SCALE_Y, 1f, 1.06f));
        kenBurns.setDuration(22000);
        kenBurns.setRepeatMode(ValueAnimator.REVERSE);
        kenBurns.setRepeatCount(ValueAnimator.INFINITE);
        kenBurns.setInterpolator(new LinearInterpolator());
        kenBurns.start();
    }

    private void stopKenBurns() {
        if (kenBurns != null) {
            kenBurns.cancel();
            kenBurns = null;
        }
    }

    private void notifyPlaying(boolean playing) {
        if (playing) {
            stopKenBurns();
        } else if (active && kenBurns == null) {
            startKenBurns();
        }
        if (stateListener != null) {
            stateListener.onVideoPlayingChanged(playing);
        }
    }

    private void applyCenterCrop(int videoW, int videoH) {
        int viewW = textureView.getWidth();
        int viewH = textureView.getHeight();
        if (videoW <= 0 || videoH <= 0 || viewW <= 0 || viewH <= 0) return;

        float scaleX = (float) viewW / videoW;
        float scaleY = (float) viewH / videoH;
        float scale = Math.max(scaleX, scaleY);
        float scaledW = videoW * scale;
        float scaledH = videoH * scale;
        float dx = (viewW - scaledW) / 2f;
        float dy = (viewH - scaledH) / 2f;

        Matrix matrix = new Matrix();
        matrix.setScale(scaledW / viewW, scaledH / viewH);
        matrix.postTranslate(dx, dy);
        textureView.setTransform(matrix);
    }

    @Override
    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int width, int height) {
        surface = new Surface(st);
        if (active && pendingVideoFile != null) {
            startVideoAsync(pendingVideoFile, sceneToken);
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int width, int height) {
        MediaPlayer mp = mediaPlayer;
        if (mp != null) {
            try {
                applyCenterCrop(mp.getVideoWidth(), mp.getVideoHeight());
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
        stopVideo();
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {
        // No-op
    }
}
