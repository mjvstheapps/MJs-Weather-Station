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
import java.util.ArrayDeque;
import java.util.Locale;

/**
 * The station announcer, spoken by the TV's own text-to-speech. Each announcement is rendered to a file first and then
 * played in one piece, so the voice cannot stutter while the engine works and the music plays. The music goes quieter
 * while it talks. Announcements wait their turn; an alert goes to the front and cuts off whatever is being read.
 */
final class Announcer {
    private final Jazz jazz;
    private final File file;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private TextToSpeech tts;
    private MediaPlayer player;
    private boolean ready, busy;
    /** The announcement being rendered or played; a late word about an earlier one is ignored. */
    private int current;

    Announcer(Context context, Jazz jazz) {
        this.jazz = jazz;
        file = new File(context.getCacheDir(), "announcer.wav");
        tts = new TextToSpeech(context.getApplicationContext(), status -> main.post(() -> {
            if (status != TextToSpeech.SUCCESS || tts == null) return;
            tts.setLanguage(Locale.US);
            pickVoice();
            tts.setPitch(1f);
            tts.setSpeechRate(0.95f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { main.post(() -> play(id)); }
                @Override public void onError(String id) {
                    main.post(() -> {
                        if (id.equals(String.valueOf(current))) finished();
                    });
                }
            });
            ready = true;
            next();
        }));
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

    /** Reads a line after those before it, or at once in their place when it is urgent. */
    void say(String line, boolean urgent) {
        if (line == null || line.isEmpty() || tts == null) return;
        if (urgent) hush();
        queue.add(line);
        next();
    }

    /** Stops talking and forgets what was waiting. */
    void hush() {
        queue.clear();
        current++;
        release();
        if (ready) tts.stop();
        busy = false;
        jazz.duck(false);
    }

    private void next() {
        if (!ready || busy || tts == null) return;
        String line = queue.poll();
        if (line == null) return;
        busy = true;
        current++;
        if (tts.synthesizeToFile(line, new Bundle(), file, String.valueOf(current)) != TextToSpeech.SUCCESS) finished();
    }

    private void finished() {
        release();
        busy = false;
        jazz.duck(false);
        next();
    }

    private void play(String id) {
        if (tts == null || !id.equals(String.valueOf(current))) return;
        release();
        try {
            MediaPlayer mine = new MediaPlayer();
            player = mine;
            mine.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            mine.setDataSource(file.getPath());
            mine.setOnCompletionListener(mp -> {
                if (player == mine) finished();
            });
            mine.prepare();
            jazz.duck(true);
            // Let the music settle down before the first word.
            main.postDelayed(() -> {
                if (player == mine) mine.start();
            }, 700);
        } catch (Exception e) {
            finished();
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
        queue.clear();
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
