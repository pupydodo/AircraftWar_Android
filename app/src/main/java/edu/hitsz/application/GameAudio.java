package edu.hitsz.application;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;

import edu.hitsz.aircraftwar.R;

import java.util.HashSet;
import java.util.Set;

final class GameAudio {
    private static final long GAME_OVER_START_TIMEOUT_MILLIS = 1_500;
    // game_over.wav lasts 2,090 ms. Leave time for the audio output buffer.
    private static final long GAME_OVER_PLAYBACK_MILLIS = 2_200;

    private final Handler callbacks = new Handler(Looper.getMainLooper());
    private final Runnable gameOverTimeout = this::finishGameOver;
    private final AudioManager audioManager;
    private final AudioFocusRequest focusRequest;
    private final MediaPlayer background;
    private final MediaPlayer boss;
    private final SoundPool effects;
    private final Set<Integer> loadedEffects = new HashSet<>();
    private final int hitEffect;
    private final int supplyEffect;
    private final int bombEffect;
    private final int gameOverEffect;

    private boolean active;
    private boolean bossActive;
    private boolean ended;
    private boolean gameOverPending;
    private boolean gameOverLoadFailed;
    private int gameOverStream;
    private boolean focusRequested;
    private boolean hasFocus;
    private boolean released;

    GameAudio(Context context, boolean enabled) {
        if (!enabled) {
            audioManager = null;
            focusRequest = null;
            background = null;
            boss = null;
            effects = null;
            hitEffect = 0;
            supplyEffect = 0;
            bombEffect = 0;
            gameOverEffect = 0;
            return;
        }

        AudioAttributes musicAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        AudioAttributes effectAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        audioManager = context.getSystemService(AudioManager.class);
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(musicAttributes)
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this::onAudioFocusChanged, callbacks)
                .build();

        background = createLoop(context, R.raw.bgm, musicAttributes);
        boss = createLoop(context, R.raw.bgm_boss, musicAttributes);

        effects = new SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(effectAttributes)
                .build();
        effects.setOnLoadCompleteListener(this::onSoundLoaded);
        hitEffect = effects.load(context, R.raw.bullet_hit, 1);
        supplyEffect = effects.load(context, R.raw.get_supply, 1);
        bombEffect = effects.load(context, R.raw.bomb_explosion, 1);
        gameOverEffect = effects.load(context, R.raw.game_over, 1);
    }

    void setActive(boolean active) {
        if (released || this.active == active) {
            return;
        }
        this.active = active;
        if (!active) {
            finishGameOver();
        } else if (!ended && audioManager != null) {
            int result = audioManager.requestAudioFocus(focusRequest);
            hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            focusRequested = hasFocus || result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED;
        }
        if (!ended) {
            updateGameplayPlayback();
        }
    }

    void setBossActive(boolean active) {
        if (released || ended || bossActive == active) {
            return;
        }
        bossActive = active;
        updateGameplayPlayback();
        if (!active && boss != null) {
            boss.seekTo(0);
        }
    }

    void play(Game.Sound sound) {
        if (released || !active || !hasFocus || ended || effects == null) {
            return;
        }
        int effect = switch (sound) {
            case HIT -> hitEffect;
            case SUPPLY -> supplyEffect;
            case BOMB -> bombEffect;
        };
        if (loadedEffects.contains(effect)) {
            effects.play(effect, 1f, 1f, 1, 0, 1f);
        }
    }

    void gameOver() {
        if (released || ended) {
            return;
        }
        ended = true;
        updateGameplayPlayback();
        if (!active || !focusRequested || gameOverEffect == 0 || gameOverLoadFailed) {
            abandonFocus();
            return;
        }
        gameOverPending = true;
        callbacks.postDelayed(gameOverTimeout, GAME_OVER_START_TIMEOUT_MILLIS);
        playGameOverWhenReady();
    }

    void release() {
        if (released) {
            return;
        }
        released = true;
        finishGameOver();
        releaseTrack(background);
        releaseTrack(boss);
        if (effects != null) {
            effects.setOnLoadCompleteListener(null);
            effects.release();
        }
    }

    private void onAudioFocusChanged(int change) {
        if (!focusRequested) {
            return;
        }
        hasFocus = change == AudioManager.AUDIOFOCUS_GAIN;
        if (change == AudioManager.AUDIOFOCUS_LOSS || (!hasFocus && gameOverStream != 0)) {
            finishGameOver();
        }
        if (ended) {
            playGameOverWhenReady();
        } else {
            updateGameplayPlayback();
        }
    }

    private void onSoundLoaded(SoundPool pool, int sampleId, int status) {
        if (released) {
            return;
        }
        if (status == 0) {
            loadedEffects.add(sampleId);
            playGameOverWhenReady();
        } else if (sampleId == gameOverEffect) {
            gameOverLoadFailed = true;
            if (gameOverPending) {
                finishGameOver();
            }
        }
    }

    private void playGameOverWhenReady() {
        if (!gameOverPending || !active || !hasFocus || !loadedEffects.contains(gameOverEffect)) {
            return;
        }
        gameOverPending = false;
        callbacks.removeCallbacks(gameOverTimeout);
        gameOverStream = effects.play(gameOverEffect, 1f, 1f, 2, 0, 1f);
        if (gameOverStream != 0) {
            callbacks.postDelayed(gameOverTimeout, GAME_OVER_PLAYBACK_MILLIS);
        } else {
            finishGameOver();
        }
    }

    private void finishGameOver() {
        callbacks.removeCallbacks(gameOverTimeout);
        gameOverPending = false;
        if (gameOverStream != 0) {
            effects.stop(gameOverStream);
            gameOverStream = 0;
        }
        abandonFocus();
    }

    private void abandonFocus() {
        if (focusRequested) {
            focusRequested = false;
            hasFocus = false;
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    private void updateGameplayPlayback() {
        boolean playingGame = active && hasFocus && !ended;
        setPlaying(bossActive ? background : boss, false);
        setPlaying(bossActive ? boss : background, playingGame);
        if (effects != null) {
            if (playingGame) {
                effects.autoResume();
            } else {
                effects.autoPause();
            }
        }
    }

    private static MediaPlayer createLoop(Context context, int resource, AudioAttributes attributes) {
        MediaPlayer player = MediaPlayer.create(context, resource, attributes,
                AudioManager.AUDIO_SESSION_ID_GENERATE);
        if (player != null) {
            player.setLooping(true);
        }
        return player;
    }

    private static void setPlaying(MediaPlayer player, boolean playing) {
        if (player != null && player.isPlaying() != playing) {
            if (playing) {
                player.start();
            } else {
                player.pause();
            }
        }
    }

    private static void releaseTrack(MediaPlayer player) {
        if (player != null) {
            player.release();
        }
    }
}
