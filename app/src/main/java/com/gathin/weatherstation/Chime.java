package com.gathin.weatherstation;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * The bulletin tone before an alert: three bell notes, played twice. It is the station's own tune, on purpose nothing
 * like the emergency alert tones of real broadcasts. It plays whether the music is on or off.
 */
final class Chime {
    /** How long it lasts, so the voice can wait for it. */
    static final long MS = 2600;
    private static final int RATE = 22050;

    private Chime() { }

    /** The samples: E5, C6, G5, twice, ringing over each other. */
    static short[] samples() {
        double[] hz = {659.26, 1046.5, 783.99};
        double[] mix = new double[(int) (RATE * MS / 1000)];
        for (int k = 0; k < 6; k++) {
            int from = (int) (RATE * ((k % 3) * 0.24 + (k / 3) * 1.05));
            double f = hz[k % 3];
            for (int i = from; i < mix.length; i++) {
                double t = (i - from) / (double) RATE;
                double env = Math.min(1, t * 200) * Math.exp(-t * 3.6);
                mix[i] += env * (Math.sin(2 * Math.PI * f * t) + 0.35 * Math.sin(2 * Math.PI * f * 2.76 * t)
                        * Math.exp(-t * 5));
            }
        }
        short[] out = new short[mix.length];
        for (int i = 0; i < out.length; i++) {
            double tail = Math.min(1, (out.length - i) / (RATE * 0.1));
            out[i] = (short) (Math.tanh(mix[i] * 0.55 * tail) * 26000);
        }
        return out;
    }

    /** Plays it once, on a thread of its own. */
    static void play() {
        Thread th = new Thread(() -> {
            AudioTrack track = null;
            try {
                short[] s = samples();
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(s.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC).build();
                track.write(s, 0, s.length);
                track.play();
                Thread.sleep(MS + 200);
            } catch (RuntimeException | InterruptedException ignored) {
                // No sound: the picture still says it.
            } finally {
                if (track != null) track.release();
            }
        }, "chime");
        th.setDaemon(true);
        th.start();
    }
}
