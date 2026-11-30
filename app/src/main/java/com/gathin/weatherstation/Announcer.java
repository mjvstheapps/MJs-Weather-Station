package com.gathin.weatherstation;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.io.File;
import java.util.Locale;

/**
 * The station announcer, spoken by the TV's own text-to-speech. The whole announcement is rendered to a file first
 * and then played in one piece, so the voice cannot stutter while the engine works and the music plays. The music
 * goes quieter while it talks.
 */
final class Announcer {
    private final Jazz jazz;
    private final File file;
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private MediaPlayer player;
    private boolean ready;
    private String waiting;

    Announcer(Context context, Jazz jazz) {
        this.jazz = jazz;
        file = new File(context.getCacheDir(), "announcer.wav");
        tts = new TextToSpeech(context.getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS || tts == null) return;
            tts.setLanguage(Locale.US);
            pickVoice();
            tts.setPitch(1f);
            tts.setSpeechRate(0.95f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { main.post(Announcer.this::play); }
                @Override public void onError(String id) { }
            });
            ready = true;
            if (waiting != null) say(waiting);
        });
    }

    /** A US English voice that runs on the TV itself, best quality first; the engine's default otherwise. */
    private void pickVoice() {
        try {
            Voice best = null;
            for (Voice v : tts.getVoices()) {
                if (v.isNetworkConnectionRequired() || !Locale.US.equals(v.getLocale())) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                    continue;
                }
                if (best == null || v.getQuality() > best.getQuality()) best = v;
            }
            if (best != null) tts.setVoice(best);
        } catch (RuntimeException ignored) {
            // Some engines list no voices; the default is fine.
        }
    }

    void say(String line) {
        if (line == null || line.isEmpty() || tts == null) return;
        if (!ready) {
            waiting = line;
            return;
        }
        waiting = null;
        tts.synthesizeToFile(line, new Bundle(), file, "announcement");
    }

    private void play() {
        if (tts == null || !file.isFile()) return;
        release();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setDataSource(file.getPath());
            player.setOnCompletionListener(mp -> {
                jazz.duck(false);
                release();
            });
            player.prepare();
            jazz.duck(true);
            // Let the music settle down before the first word.
            main.postDelayed(() -> {
                if (player != null) player.start();
            }, 700);
        } catch (Exception e) {
            jazz.duck(false);
            release();
        }
    }

    private void release() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    void shutdown() {
        main.removeCallbacksAndMessages(null);
        release();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        tts = null;
        ready = false;
        jazz.duck(false);
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
