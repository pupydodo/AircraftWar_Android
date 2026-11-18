package edu.hitsz.application;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.SoundPool;

import edu.hitsz.aircraftwar.R;

import java.util.HashSet;
import java.util.Set;

final class GameAudio {
    private final AudioManager audioManager;
    private final AudioFocusRequest focusRequest;
    private final MediaPlayer background;
    private final MediaPlayer boss;
    private final MediaPlayer gameOver;
    private final SoundPool effects;
    private final Set<Integer> loadedEffects = new HashSet<>();
    private final int hitEffect;
    private final int supplyEffect;
    private final int bombEffect;

    private boolean active;
    private boolean bossActive;
    private boolean ended;
    private boolean gameOverPending;
    private boolean focusRequested;
    private boolean hasFocus;
    private boolean released;

    GameAudio(Context context, boolean enabled) {
        if (!enabled) {
            audioManager = null;
            focusRequest = null;
            background = null;
            boss = null;
            gameOver = null;
            effects = null;
            hitEffect = 0;
            supplyEffect = 0;
            bombEffect = 0;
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
                .setOnAudioFocusChangeListener(this::onAudioFocusChanged)
                .build();

        background = createTrack(context, R.raw.bgm, musicAttributes, true);
        boss = createTrack(context, R.raw.bgm_boss, musicAttributes, true);
        gameOver = createTrack(context, R.raw.game_over, effectAttributes, false);
        if (gameOver != null) {
            gameOver.setOnCompletionListener(player -> {
                gameOverPending = false;
                abandonFocus();
            });
        }

        effects = new SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(effectAttributes)
                .build();
        effects.setOnLoadCompleteListener((pool, sampleId, status) -> {
            if (status == 0) {
                loadedEffects.add(sampleId);
            }
        });
        hitEffect = effects.load(context, R.raw.bullet_hit, 1);
        supplyEffect = effects.load(context, R.raw.get_supply, 1);
        bombEffect = effects.load(context, R.raw.bomb_explosion, 1);
    }

    void setActive(boolean active) {
        if (released || this.active == active) {
            return;
        }
        this.active = active;
        if (!active) {
            gameOverPending = false;
            abandonFocus();
        } else if (!ended && audioManager != null) {
            int result = audioManager.requestAudioFocus(focusRequest);
            hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            focusRequested = hasFocus || result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED;
        }
        updatePlayback();
    }

    void setBossActive(boolean active) {
        if (released || ended || bossActive == active) {
            return;
        }
        MediaPlayer previous = bossActive ? boss : background;
        bossActive = active;
        updatePlayback();
        if (previous != null) {
            previous.seekTo(0);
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
        gameOverPending = active && focusRequested && gameOver != null;
        if (!gameOverPending) {
            abandonFocus();
        }
        updatePlayback();
    }

    void release() {
        if (released) {
            return;
        }
        released = true;
        abandonFocus();
        releaseTrack(background);
        releaseTrack(boss);
        releaseTrack(gameOver);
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
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            gameOverPending = false;
            abandonFocus();
        }
        updatePlayback();
    }

    private void abandonFocus() {
        if (focusRequested) {
            focusRequested = false;
            hasFocus = false;
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    private void updatePlayback() {
        boolean canPlay = active && hasFocus;
        boolean playingGame = canPlay && !ended;
        setPlaying(background, playingGame && !bossActive);
        setPlaying(boss, playingGame && bossActive);
        setPlaying(gameOver, canPlay && gameOverPending);
        if (effects != null) {
            if (playingGame) {
                effects.autoResume();
            } else {
                effects.autoPause();
            }
        }
    }

    private static MediaPlayer createTrack(Context context, int resource,
                                           AudioAttributes attributes, boolean looping) {
        MediaPlayer player = MediaPlayer.create(context, resource, attributes,
                AudioManager.AUDIO_SESSION_ID_GENERATE);
        if (player != null) {
            player.setLooping(looping);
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
