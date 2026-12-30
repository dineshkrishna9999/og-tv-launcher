package com.dinesh.oglauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;

import androidx.annotation.NonNull;

import java.io.File;

/**
 * Handles zero-latency UI sound effects (SoundPool) and optional ambient OG BGM
 * loaded from /sdcard/OGLauncher/bgm.mp3. Automatically pauses when leaving Home.
 */
public class OgAudioEngine {

    private static final String PREFS = "og_launcher_prefs";
    private static final String KEY_MUTED = "audio_muted";
    private static final float BGM_VOLUME = 0.28f;

    private final Context context;
    private final SharedPreferences prefs;
    private final SoundPool soundPool;
    private final int sfxFocus;
    private final int sfxSelect;
    private final int sfxIntro;
    private boolean introLoaded;
    private boolean introWaiting;

    private MediaPlayer bgmPlayer;
    private boolean muted;
    private boolean resumed = false;

    public OgAudioEngine(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.muted = prefs.getBoolean(KEY_MUTED, false);

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        soundPool = new SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(attrs)
                .build();
        // The intro starts right after a cold boot, often before its sound has finished loading.
        soundPool.setOnLoadCompleteListener((pool, id, status) -> onSoundLoaded(id, status));
        sfxFocus = soundPool.load(this.context, R.raw.sfx_focus, 1);
        sfxSelect = soundPool.load(this.context, R.raw.sfx_select, 1);
        sfxIntro = soundPool.load(this.context, R.raw.sfx_intro, 1);
    }

    private void onSoundLoaded(int id, int status) {
        if (id != sfxIntro || status != 0) return;
        introLoaded = true;
        if (introWaiting) playIntro();
    }

    public void playIntro() {
        introWaiting = !introLoaded;
        if (introLoaded && !muted) {
            soundPool.play(sfxIntro, 0.6f, 0.6f, 1, 0, 1.0f);
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public boolean toggleMute() {
        muted = !muted;
        prefs.edit().putBoolean(KEY_MUTED, muted).apply();
        if (muted) {
            stopBgm();
        } else if (resumed) {
            startBgmIfAvailable();
        }
        return muted;
    }

    public void playFocus() {
        if (!muted) {
            soundPool.play(sfxFocus, 0.35f, 0.35f, 1, 0, 1.0f);
        }
    }

    public void playSelect() {
        if (!muted) {
            soundPool.play(sfxSelect, 0.55f, 0.55f, 1, 0, 1.0f);
        }
    }

    public void onResume() {
        resumed = true;
        if (!muted) {
            startBgmIfAvailable();
        }
    }

    public void onPause() {
        resumed = false;
        stopBgm();
    }

    public void release() {
        stopBgm();
        soundPool.release();
    }

    private void startBgmIfAvailable() {
        if (bgmPlayer != null) {
            try {
                if (!bgmPlayer.isPlaying()) bgmPlayer.start();
                return;
            } catch (Exception ignored) {
                stopBgm();
            }
        }
        File bgmFile = findBgmFile();
        if (bgmFile == null) return;

        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(bgmFile.getAbsolutePath());
            mp.setLooping(true);
            mp.setVolume(BGM_VOLUME, BGM_VOLUME);
            mp.setOnPreparedListener(player -> {
                if (resumed && !muted) {
                    player.start();
                } else {
                    stopBgm();
                }
            });
            mp.setOnErrorListener((player, what, extra) -> {
                stopBgm();
                return true;
            });
            mp.prepareAsync();
            bgmPlayer = mp;
        } catch (Exception ignored) {
            stopBgm();
        }
    }

    private File findBgmFile() {
        File[] dirs = {context.getExternalFilesDir(null), new File("/sdcard/OGLauncher")};
        String[] candidates = {"bgm.mp3", "bgm.ogg", "bgm.m4a", "bgm.wav", "og.mp3"};
        for (File dir : dirs) {
            if (dir == null || !dir.exists() || !dir.isDirectory()) continue;
            for (String name : candidates) {
                File f = new File(dir, name);
                if (f.exists() && f.canRead() && f.length() > 1024) return f;
            }
        }
        return null;
    }

    private void stopBgm() {
        if (bgmPlayer != null) {
            try {
                if (bgmPlayer.isPlaying()) bgmPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                bgmPlayer.release();
            } catch (Exception ignored) {
            }
            bgmPlayer = null;
        }
    }
}
