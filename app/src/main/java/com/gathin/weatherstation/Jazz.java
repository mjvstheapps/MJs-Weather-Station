package com.gathin.weatherstation;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A jukebox of original lo-fi jazz, played live by a tiny synthesizer: soft electric-piano chords, a round sub bass,
 * lazy boom-bap drums and a sparse keys melody with an echo. Each {@link Song} is an eight-bar loop with its own
 * tempo, key, chords, swing and melody scale. It plays for {@link #SONG_BARS} bars, three to four minutes, arranged
 * like a record: an intro of keys and bass, the drums coming in, a breakdown to hats alone, a lift into a new key
 * with a busier melody, and a fade. Then the needle drops on another song picked at random, every song once before
 * any comes round again. It
 * all goes through a worn tape: slow wow and flutter, a dark low-pass, a gentle pump from the kick, vinyl crackle and
 * hiss. Nothing is recorded or sampled; every note is computed here, so no song repeats exactly. Runs on its own
 * thread while {@link #start} is in effect.
 */
final class Jazz {
    private static final int RATE = 22050;
    /** The snare sits a little behind the beat. */
    private static final int LAZY = RATE * 28 / 1000;
    /** How long each song plays before the jukebox changes the record; the key lifts at the halfway mark. */
    static final int SONG_BARS = 64;
    /** Bars of keys and bass before the drums come in, and of hats alone just before the key lift. */
    private static final int INTRO_BARS = 4, BREAK_BARS = 4;

    /** One tune: an eight-bar loop of bass roots and four-note chord voicings, and the scale its melody draws on. */
    static final class Song {
        final String title;
        final double bpm;
        /** Where the off-beat eighth lands, as a fraction of the beat: 0.5 is straight, higher swings harder. */
        final double swing;
        /** The chance, out of 5, that a bar carries a melody phrase. */
        final int melody;
        final int[] roots;
        final int[][] voicings;
        final int[] scale;

        Song(String title, double bpm, double swing, int melody, int[] roots, int[][] voicings, int[] scale) {
            this.title = title;
            this.bpm = bpm;
            this.swing = swing;
            this.melody = melody;
            this.roots = roots;
            this.voicings = voicings;
            this.scale = scale;
        }
    }

    static final Song[] SONGS = {
            // The first tune, in C: Fmaj9 Em11 Dm9 Cmaj9 | Fmaj9 Em11 Dm9 G13sus.
            new Song("Rainy Window", 72, 0.58, 2,
                    new int[]{41, 40, 38, 36, 41, 40, 38, 43},
                    new int[][]{
                            {57, 64, 67, 72}, {55, 59, 62, 69}, {53, 60, 64, 69}, {52, 59, 62, 67},
                            {57, 64, 67, 72}, {55, 59, 62, 69}, {53, 60, 64, 69}, {53, 57, 60, 64}},
                    new int[]{67, 69, 72, 74, 76, 79, 81, 84}),
            // A minor, late and slow: Am9 Dm9 G13 Cmaj9 | Fmaj7 Bm7b5 E7#9 Am9.
            new Song("Night Bus", 68, 0.6, 2,
                    new int[]{45, 38, 43, 36, 41, 47, 40, 45},
                    new int[][]{
                            {55, 60, 64, 71}, {53, 57, 60, 64}, {53, 59, 64, 69}, {52, 59, 62, 67},
                            {52, 57, 60, 64}, {53, 57, 59, 62}, {56, 62, 67, 71}, {55, 60, 64, 71}},
                    new int[]{69, 72, 74, 76, 79, 81, 84, 86}),
            // F, bright and a little quicker: Bbmaj7 Am7 Gm9 C9sus | Bbmaj7 Am7 Dm9 C13.
            new Song("Sunday Paper", 80, 0.56, 3,
                    new int[]{46, 45, 43, 36, 46, 45, 38, 36},
                    new int[][]{
                            {57, 62, 65, 69}, {55, 60, 64, 67}, {53, 58, 62, 69}, {55, 58, 62, 65},
                            {57, 62, 65, 69}, {55, 60, 64, 67}, {53, 57, 60, 64}, {52, 58, 62, 69}},
                    new int[]{65, 67, 69, 72, 74, 77, 79, 81}),
            // D minor, the slowest: Dm9 Bbmaj7 Gm9 A7b9 | Dm9 Bbmaj7 Ebmaj7 A9sus.
            new Song("Lantern", 64, 0.6, 1,
                    new int[]{38, 46, 43, 45, 38, 46, 39, 45},
                    new int[][]{
                            {53, 57, 60, 64}, {57, 62, 65, 69}, {53, 58, 62, 69}, {55, 58, 61, 64},
                            {53, 57, 60, 64}, {57, 62, 65, 69}, {55, 58, 62, 67}, {55, 57, 62, 64}},
                    new int[]{65, 67, 69, 72, 74, 77, 79, 81}),
            // E flat, warm: Abmaj9 Gm7 Fm9 Bb13 | Abmaj9 Gm7 Cm9 Bb9sus.
            new Song("Window Seat", 76, 0.57, 2,
                    new int[]{44, 43, 41, 46, 44, 43, 36, 46},
                    new int[][]{
                            {55, 58, 60, 63}, {53, 58, 62, 65}, {56, 60, 63, 67}, {56, 62, 67, 72},
                            {55, 58, 60, 63}, {53, 58, 62, 65}, {58, 62, 63, 67}, {56, 60, 63, 65}},
                    new int[]{65, 67, 70, 72, 75, 77, 79, 82}),
            // G, easy morning: Cmaj9 Bm11 Am9 D13 | Cmaj9 Bm11 Em9 D9sus.
            new Song("Coffee Steam", 74, 0.57, 2,
                    new int[]{36, 47, 45, 38, 36, 47, 40, 38},
                    new int[][]{
                            {52, 55, 59, 62}, {54, 57, 62, 64}, {55, 60, 64, 71}, {54, 60, 64, 71},
                            {52, 55, 59, 62}, {54, 57, 62, 64}, {55, 59, 62, 66}, {55, 60, 64, 69}},
                    new int[]{67, 69, 71, 74, 76, 79, 81, 83}),
            // B flat, a summer evening: Ebmaj9 Dm7 Cm9 F13 | Ebmaj9 Dm7 Gm9 F9sus.
            new Song("Porch Light", 70, 0.59, 2,
                    new int[]{39, 38, 36, 41, 39, 38, 43, 41},
                    new int[][]{
                            {55, 58, 62, 65}, {57, 60, 65, 69}, {58, 62, 63, 67}, {57, 63, 67, 74},
                            {55, 58, 62, 65}, {57, 60, 65, 69}, {53, 58, 62, 69}, {55, 58, 60, 63}},
                    new int[]{65, 67, 70, 72, 74, 77, 79, 82}),
            // E minor, hushed: Em9 Cmaj7 Am9 B7b9 | Em9 Cmaj7 F#m7b5 B7.
            new Song("Late Library", 66, 0.6, 1,
                    new int[]{40, 36, 45, 47, 40, 36, 42, 47},
                    new int[][]{
                            {55, 59, 62, 66}, {52, 55, 59, 64}, {55, 60, 64, 71}, {57, 60, 63, 66},
                            {55, 59, 62, 66}, {52, 55, 59, 64}, {52, 57, 60, 64}, {57, 63, 66, 69}},
                    new int[]{64, 67, 69, 71, 74, 76, 79, 81}),
            // D, rolling along: Gmaj9 F#m7 Em9 A13 | Gmaj9 F#m7 Bm9 A9sus.
            new Song("Slow Ferry", 78, 0.56, 3,
                    new int[]{43, 42, 40, 45, 43, 42, 47, 45},
                    new int[][]{
                            {54, 57, 59, 62}, {52, 57, 61, 64}, {55, 59, 62, 66}, {55, 61, 66, 71},
                            {54, 57, 59, 62}, {52, 57, 61, 64}, {57, 61, 62, 66}, {55, 59, 62, 64}},
                    new int[]{66, 69, 71, 74, 76, 78, 81, 83}),
            // A flat, soft and slow: Dbmaj9 Cm7 Bbm9 Eb13 | Dbmaj9 Cm7 Fm9 Eb9sus.
            new Song("Snow Day", 62, 0.6, 1,
                    new int[]{37, 36, 46, 39, 37, 36, 41, 39},
                    new int[][]{
                            {53, 56, 60, 63}, {55, 58, 63, 67}, {56, 60, 61, 65}, {55, 61, 65, 72},
                            {53, 56, 60, 63}, {55, 58, 63, 67}, {56, 60, 63, 67}, {56, 58, 61, 65}},
                    new int[]{65, 68, 70, 72, 75, 77, 80, 82}),
    };
    /** Halfway through a song it lifts into one of these keys, so the record keeps moving. */
    private static final int[] SECTION_KEYS = {2, 5, -3, 7};

    private volatile boolean running;
    private volatile boolean stingPending;
    private volatile float volume = 0.5f;
    private volatile float duckTarget = 1f;
    private volatile String nowPlaying = "";
    private volatile boolean skipPending;
    /** The songs left out, one bit each in the order of {@link #SONGS}. */
    private volatile int off;
    private volatile Thread thread;

    /** The title of the song on the turntable, or "" while nothing plays. */
    String nowPlaying() {
        return nowPlaying;
    }

    void setVolume(float v) {
        volume = Math.max(0f, Math.min(1f, v));
    }

    /** Fades the song out and puts on another. */
    void skip() {
        skipPending = true;
    }

    /** Leaves songs out of the shuffle; the one playing is skipped when it is among them. */
    void setOff(int bits) {
        off = bits;
        for (int i = 0; i < SONGS.length; i++) {
            if ((bits >> i & 1) != 0 && SONGS[i].title.equals(nowPlaying)) skip();
        }
    }

    /** The songs in the shuffle: all of them when every one is turned off. */
    static List<Song> allowed(int off) {
        List<Song> out = new ArrayList<>();
        for (int i = 0; i < SONGS.length; i++) if ((off >> i & 1) == 0) out.add(SONGS[i]);
        if (out.isEmpty()) java.util.Collections.addAll(out, SONGS);
        return out;
    }

    /** Quieter while the announcer talks. */
    void duck(boolean on) {
        duckTarget = on ? 0.28f : 1f;
    }

    /** A short rising chime, played over the music when a station ident comes on screen. */
    void sting() {
        stingPending = true;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        skipPending = false;
        thread = new Thread(this::play, "lofi");
        thread.start();
    }

    synchronized void stop() {
        running = false;
        Thread old = thread;
        thread = null;
        if (old == null) return;
        old.interrupt();
        try {
            // The band's notes are shared, so a new thread must not start before this one has packed up.
            old.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- the band ----

    private static final int KEYS = 0, BASS = 1, MELODY = 2, KICK = 3, SNARE = 4, HAT = 5;

    private static final class Note {
        final int kind;
        final double freq;
        final long start;
        final int length;
        final float vel;
        double phase, phase2, lp, lp2;

        Note(int kind, double freq, long start, int length, float vel) {
            this.kind = kind;
            this.freq = freq;
            this.start = start;
            this.length = length;
            this.vel = vel;
        }
    }

    private final Random rnd = new Random();
    private final List<Note> pending = new ArrayList<>();
    private final List<Note> playing = new ArrayList<>();
    private int melodyNote = 72;
    /** The current section's key, a transposition in semitones applied to every pitched voice. */
    private int tuneKey = 0;
    /** The song playing, its bar count, and its timing in samples. */
    private Song song = SONGS[0];
    private int songBar;
    private int beat, sixteenth, swung;
    /** Softens the last bars of a song as it fades out. */
    private float velScale = 1f;
    /** The songs not yet played in this round of the shuffle. */
    private final List<Song> bag = new ArrayList<>();
    /** Tape speed, a hair either side of 1, shared by every pitched voice for this sample. */
    private double wow = 1;

    /** Changes the record: a random song from the bag, never the one that just played. */
    private void nextSong() {
        Song last = songBar < 0 ? null : song;
        List<Song> allowed = allowed(off);
        bag.retainAll(allowed);
        if (bag.isEmpty()) bag.addAll(allowed);
        int pick;
        do {
            pick = rnd.nextInt(bag.size());
        } while (bag.get(pick) == last && bag.size() > 1);
        song = bag.remove(pick);
        nowPlaying = song.title;
        beat = (int) Math.round(RATE * 60.0 / song.bpm);
        sixteenth = beat / 4;
        swung = (int) (beat * song.swing);
        songBar = 0;
        tuneKey = 0;
        velScale = 1f;
        melodyNote = song.scale[2];
    }

    private static double hz(int midi) {
        return 440.0 * Math.pow(2, (midi - 69) / 12.0);
    }

    private void add(int kind, int midi, long at, int length, float vel) {
        pending.add(new Note(kind, kind >= KICK ? 0 : hz(midi), at, length, vel * velScale));
    }

    /**
     * Writes one bar of the song, starting at sample {@code at}, and returns the bar's length in samples. After the
     * song's last bar it leaves a beat of crackle, then puts on the next record.
     */
    private long writeBar(long at) {
        if (songBar >= SONG_BARS) {
            nextSong();
            return beat;
        }
        int bar = songBar++;
        if (bar == SONG_BARS / 2) tuneKey = SECTION_KEYS[rnd.nextInt(SECTION_KEYS.length)];
        // The last bars fade out, and the very last one holds its chord with no drums.
        velScale = bar >= SONG_BARS - 3 ? 1f - (bar - (SONG_BARS - 4)) * 0.22f : 1f;
        boolean last = bar == SONG_BARS - 1;
        final int BEAT = beat, SIXTEENTH = sixteenth, SWUNG = swung;
        int i = bar % 8;
        int key = tuneKey;
        int[] v = song.voicings[i];
        // Keys: the chord rolled gently from the bottom, held for the bar; now and then pushed again on the and of 3.
        float vel = 0.06f + rnd.nextFloat() * 0.015f;
        long roll = RATE * 22 / 1000;
        for (int k = 0; k < v.length; k++) add(KEYS, v[k] + key, at + k * roll, (last ? 8 : 4) * BEAT - 2000, vel);
        if (last) {
            add(BASS, song.roots[i] + key, at, BEAT * 3, 0.3f);
            return 4L * BEAT;
        }
        if (rnd.nextInt(3) == 0) {
            for (int k = 1; k < v.length; k++) add(KEYS, v[k] + key, at + 2L * BEAT + SWUNG + k * roll, BEAT, vel * 0.6f);
        }
        // The arrangement: keys and bass alone for the intro, hats alone in the breakdown before the key lift, and
        // a busier melody once the song has lifted.
        boolean intro = bar < INTRO_BARS;
        boolean breakdown = bar >= SONG_BARS / 2 - BREAK_BARS && bar < SONG_BARS / 2;
        // Sub bass: the root on 1, then the root or the fifth on the and of 2 or on 3.
        int root = song.roots[i];
        add(BASS, root + key, at, (int) (BEAT * 1.6), 0.34f);
        int second = rnd.nextInt(3) == 0 ? root + 7 : root;
        long when = rnd.nextBoolean() ? at + BEAT + SWUNG : at + 2L * BEAT;
        if (!breakdown) add(BASS, second + key, when, (int) (BEAT * 1.2), 0.28f);
        if (intro) return 4L * BEAT;
        // Drums: kick on 1 and the and of 3 (sometimes a ghost before 3), a lazy snare on 2 and 4, swung hats.
        if (!breakdown) {
            add(KICK, 0, at, 6000, 0.42f);
            add(KICK, 0, at + 2L * BEAT + SWUNG, 6000, 0.32f);
            if (rnd.nextInt(3) == 0) add(KICK, 0, at + BEAT + 3L * SIXTEENTH, 5000, 0.18f);
            add(SNARE, 0, at + BEAT + LAZY, 7000, 0.20f);
            add(SNARE, 0, at + 3L * BEAT + LAZY, 7000, 0.20f);
        }
        for (int b = 0; b < 4; b++) {
            add(HAT, 0, at + (long) b * BEAT, 1500, 0.045f);
            if (rnd.nextInt(6) > 0) add(HAT, 0, at + (long) b * BEAT + SWUNG, 1200, 0.028f);
        }
        // The melody plays a short phrase in a song's share of bars, one more in five once the key has lifted, and
        // leaves the rest to the chords.
        int share = song.melody + (bar >= SONG_BARS / 2 ? 1 : 0);
        if (!breakdown && rnd.nextInt(5) < share) {
            int notes = 2 + rnd.nextInt(4);
            long t = at + (rnd.nextBoolean() ? BEAT : SWUNG);
            for (int n = 0; n < notes && t < at + 4L * BEAT; n++) {
                melodyNote = step(v, song.scale);
                int len = rnd.nextInt(3) == 0 ? BEAT : SWUNG;
                add(MELODY, melodyNote + key, t, len, 0.07f);
                t += len + (rnd.nextInt(3) == 0 ? BEAT / 2 : 0);
            }
        }
        return 4L * BEAT;
    }

    /** A small step along the scale, now and then landing on a chord tone an octave up. */
    private int step(int[] voicing, int[] scale) {
        int idx = 0;
        for (int k = 0; k < scale.length; k++) {
            if (Math.abs(scale[k] - melodyNote) < Math.abs(scale[idx] - melodyNote)) idx = k;
        }
        idx = Math.max(0, Math.min(scale.length - 1, idx + rnd.nextInt(5) - 2));
        int pick = scale[idx];
        if (rnd.nextInt(4) == 0) pick = voicing[rnd.nextInt(voicing.length)] + 12;
        return Math.max(64, Math.min(86, pick));
    }

    private void play() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(min * 4, RATE * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM).build();
        } catch (RuntimeException e) {
            running = false;
            return;
        }
        track.play();
        short[] out = new short[2048];
        // A small room (two combs) for everything, and a dotted-eighth echo for the melody, sized for any song of
        // 60 BPM or more and shortened to each song's own tempo.
        songBar = -1;
        bag.clear();
        nextSong();
        float[] combA = new float[1557], combB = new float[1913];
        float[] echo = new float[RATE * 3 / 4];
        int ca = 0, cb = 0, ei = 0;
        long n = 0;
        long barStart = RATE / 2;
        float duck = 1f, fade = 0f, pump = 1f, cut = 1f;
        double lp1 = 0, lp2 = 0, hiss = 0;
        try {
            while (running && thread == Thread.currentThread()) {
                for (int s = 0; s < out.length; s++, n++) {
                    if (skipPending) {
                        // A quick fade, then the next record.
                        cut -= 1f / (RATE * 0.25f);
                        if (cut <= 0) {
                            skipPending = false;
                            pending.clear();
                            playing.clear();
                            nextSong();
                            barStart = n + RATE / 3;
                        }
                    } else if (cut < 1f) {
                        cut = Math.min(1f, Math.max(0f, cut) + 1f / (RATE * 0.25f));
                    }
                    if (n == barStart) barStart += writeBar(barStart);
                    if (stingPending) {
                        stingPending = false;
                        int[] arp = {72, 76, 79, 84, 88};
                        for (int a = 0; a < arp.length; a++) {
                            add(MELODY, arp[a] + tuneKey, n + (long) (a * sixteenth * 0.8), beat, 0.09f);
                        }
                        add(KEYS, 60 + tuneKey, n, 2 * beat, 0.05f);
                    }
                    for (int k = pending.size() - 1; k >= 0; k--) {
                        Note note = pending.get(k);
                        if (note.start <= n) {
                            playing.add(note);
                            pending.remove(k);
                            if (note.kind == KICK) pump = 0.7f;
                        }
                    }
                    double sec = n / (double) RATE;
                    wow = 1 + 0.0028 * Math.sin(2 * Math.PI * 0.31 * sec) + 0.0007 * Math.sin(2 * Math.PI * 5.7 * sec);
                    double tonal = 0, drums = 0, lead = 0;
                    for (int k = playing.size() - 1; k >= 0; k--) {
                        Note note = playing.get(k);
                        double v = voice(note, (n - note.start) / (double) RATE, n - note.start);
                        if (Double.isNaN(v)) {
                            playing.remove(k);
                        } else if (note.kind == MELODY) {
                            lead += v;
                        } else if (note.kind >= KICK) {
                            drums += v;
                        } else {
                            tonal += v;
                        }
                    }
                    pump += (1f - pump) * 0.0006f;
                    int echoLen = beat * 3 / 4;
                    if (ei >= echoLen) ei = 0;
                    float wet = echo[ei];
                    echo[ei] = (float) lead + wet * 0.38f;
                    ei = (ei + 1) % echoLen;
                    float dry = (float) (tonal * pump + lead + wet * 0.45f + drums);
                    float a = combA[ca], b = combB[cb];
                    combA[ca] = dry + a * 0.5f;
                    combB[cb] = dry + b * 0.45f;
                    ca = (ca + 1) % combA.length;
                    cb = (cb + 1) % combB.length;
                    double mix = dry + (a + b) * 0.14f;
                    // The tape: two gentle low-passes, around 3 kHz, then a little hiss and crackle on top.
                    lp1 += (mix - lp1) * 0.55;
                    lp2 += (lp1 - lp2) * 0.55;
                    hiss += ((rnd.nextDouble() * 2 - 1) - hiss) * 0.12;
                    double crackle = rnd.nextInt(RATE / 5) == 0 ? (rnd.nextDouble() - 0.5) * 0.5 : 0;
                    double y = lp2 + hiss * 0.012 + crackle * 0.35;
                    duck += (duckTarget - duck) * 0.0004f;
                    fade = Math.min(1f, fade + 1f / (RATE * 4));
                    y = Math.tanh(y * 1.3 * volume * duck * fade * Math.max(0f, cut));
                    out[s] = (short) (y * 30000);
                }
                track.write(out, 0, out.length);
            }
        } finally {
            track.pause();
            track.flush();
            track.release();
            pending.clear();
            playing.clear();
            nowPlaying = "";
        }
    }

    /** One sample of a note, or NaN once it has died away. */
    private double voice(Note v, double t, long sinceStart) {
        double heldFor = v.length / (double) RATE;
        switch (v.kind) {
            case KEYS: {
                // A mellow tine: soft attack, gentle FM that fades fast, slow tremolo.
                double rel = t > heldFor ? Math.exp(-(t - heldFor) * 6) : 1;
                if (rel < 0.001) return Double.NaN;
                double env = Math.min(1, t * 60) * (0.45 + 0.55 * Math.exp(-t * 1.1)) * rel;
                double index = 0.9 * Math.exp(-t * 6) + 0.12;
                v.phase += 2 * Math.PI * v.freq * wow / RATE;
                double tone = Math.sin(v.phase + Math.sin(v.phase) * index);
                v.lp += (tone - v.lp) * 0.3;
                return v.lp * env * v.vel * (1 + 0.12 * Math.sin(t * 2 * Math.PI * 3.6));
            }
            case BASS: {
                double rel = t > heldFor ? Math.exp(-(t - heldFor) * 20) : 1;
                if (rel < 0.001) return Double.NaN;
                double env = Math.min(1, t * 150) * (0.55 + 0.45 * Math.exp(-t * 3)) * rel;
                v.phase += 2 * Math.PI * v.freq * wow / RATE;
                return (Math.sin(v.phase) + 0.18 * Math.sin(2 * v.phase)) * env * v.vel;
            }
            case MELODY: {
                // A soft, rounded pluck, a little like a muted vibraphone.
                double rel = t > heldFor ? Math.exp(-(t - heldFor) * 10) : 1;
                if (rel < 0.001) return Double.NaN;
                double env = Math.min(1, t * 120) * Math.exp(-t * 2.4) * rel;
                v.phase += 2 * Math.PI * v.freq * wow / RATE;
                double tone = Math.sin(v.phase) + 0.25 * Math.sin(2 * v.phase) + 0.06 * Math.sin(4 * v.phase);
                return tone * env * v.vel;
            }
            case KICK: {
                if (sinceStart > v.length) return Double.NaN;
                double f = 46 + 70 * Math.exp(-t * 28);
                v.phase += 2 * Math.PI * f / RATE;
                double click = Math.exp(-t * 400) * 0.3;
                return (Math.sin(v.phase) * Math.exp(-t * 7) + click) * v.vel;
            }
            case SNARE: {
                // Dusty: a short body and band-limited noise that rings a little.
                if (sinceStart > v.length) return Double.NaN;
                v.phase += 2 * Math.PI * 185 / RATE;
                double body = Math.sin(v.phase) * Math.exp(-t * 30) * 0.6;
                double noise = rnd.nextDouble() * 2 - 1;
                v.lp += (noise - v.lp) * 0.45;
                v.lp2 += (v.lp - v.lp2) * 0.08;
                double band = (v.lp - v.lp2) * Math.exp(-t * 16);
                return (body + band * 1.4) * v.vel;
            }
            case HAT: {
                if (sinceStart > v.length) return Double.NaN;
                double noise = rnd.nextDouble() * 2 - 1;
                v.lp += (noise - v.lp) * 0.7;
                return (noise - v.lp) * Math.exp(-t * 55) * v.vel;
            }
            default:
                return Double.NaN;
        }
    }
}
