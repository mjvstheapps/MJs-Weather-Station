package com.gathin.weatherstation;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Movie;

/**
 * The radar loop, repainted the 1994 way: the base map turns into dark land with glowing county lines and labels,
 * while the coloured precipitation stays as the radar drew it. Frames are made once, off the UI thread, and kept as
 * small RGB_565 bitmaps, each with the time it shows.
 */
final class Radar {
    /** Frames in the NWS loop, about 5 minutes apart. */
    static final int FRAMES = 12;
    /** The source of a single radar's loop; any other source is a composite of many radars. */
    static final String NWS = "NATIONAL WEATHER SERVICE";
    /** Share of the NWS image height the title bar and the colour bar take, cut from top and bottom. */
    private static final float CUT_TOP = 0.06f, CUT_BOTTOM = 0.055f;

    final Bitmap[] frames;
    /** The time each frame shows, oldest first. */
    final long[] times;
    /** What made the loop, for the page: "NATIONAL WEATHER SERVICE", or the NEXRAD composite. */
    final String source;
    /** The radar's name under DOPPLER RADAR: the station ("KDIX") or the range ("REGIONAL"). */
    final String label;

    Radar(Bitmap[] frames, long[] times, String source, String label) {
        this.frames = frames;
        this.times = times;
        this.source = source;
        this.label = label;
    }

    /** The NWS loop of one radar, read now; its frames are taken to be 5 minutes apart up to now. */
    @SuppressWarnings("deprecation")
    static Radar from(byte[] gif, String station, long now) {
        Movie movie = Movie.decodeByteArray(gif, 0, gif.length);
        if (movie == null || movie.width() <= 0 || movie.height() <= 0) return null;
        int w = movie.width(), h = movie.height();
        int top = Math.round(h * CUT_TOP), bottom = h - Math.round(h * CUT_BOTTOM);
        int duration = Math.max(1, movie.duration());
        int count = movie.duration() <= 0 ? 1 : FRAMES;
        Bitmap scratch = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(scratch);
        int[] px = new int[w * (bottom - top)];
        Bitmap[] out = new Bitmap[count];
        long[] times = new long[count];
        for (int i = 0; i < count; i++) {
            // Sample just before the end of each slice, so the last (held) frame is the newest scan.
            movie.setTime(Math.min(duration - 1, (int) ((i + 1L) * duration / count) - 1));
            scratch.eraseColor(Color.WHITE);
            movie.draw(canvas, 0, 0);
            scratch.getPixels(px, 0, w, 0, top, w, bottom - top);
            for (int k = 0; k < px.length; k++) px[k] = vintage(px[k]);
            Bitmap frame = Bitmap.createBitmap(w, bottom - top, Bitmap.Config.RGB_565);
            frame.setPixels(px, 0, w, 0, 0, w, bottom - top);
            out[i] = frame;
            times[i] = now - (count - 1L - i) * 5 * 60_000L;
        }
        scratch.recycle();
        return new Radar(out, times, NWS, station);
    }

    /** One composite frame from {@link Mesonet}: the title bar and the logo cut off, the map repainted. */
    static Bitmap mesonetFrame(byte[] png) {
        Bitmap full = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (full == null) return null;
        int w = Mesonet.WIDTH, h = Mesonet.HEIGHT;
        if (full.getWidth() < w + 2 * Mesonet.CUT_SIDE || full.getHeight() < h + Mesonet.CUT_TOP) {
            full.recycle();
            return null;
        }
        int[] px = new int[w * h];
        full.getPixels(px, 0, w, Mesonet.CUT_SIDE, Mesonet.CUT_TOP, w, h);
        full.recycle();
        for (int k = 0; k < px.length; k++) px[k] = Mesonet.vintage(px[k]);
        Bitmap frame = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        frame.setPixels(px, 0, w, 0, 0, w, h);
        return frame;
    }

    /** Greys (the map) run from dark land for white to bright lines for black; colours (rain, roads) stay. */
    static int vintage(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max - min > 48) return c | 0xFF000000;
        float t = (r + g + b) / 765f;
        return Mesonet.lerp(Mesonet.LINE, Mesonet.LAND, t);
    }

    /** The frame to show at {@code ms} into the loop: a quarter second each, the newest held for two seconds. */
    Bitmap frameAt(long ms) {
        return frames[frameIndexAt(ms)];
    }

    /** The index of the frame on screen at {@code ms} into the loop, 0 (oldest) to {@code frames.length - 1}. */
    int frameIndexAt(long ms) {
        int n = frames.length;
        long cycle = (n - 1) * 250L + 2000;
        long at = ((ms % cycle) + cycle) % cycle;
        return (int) Math.min(n - 1, at / 250);
    }

    int count() {
        return frames.length;
    }

    /** The newest frame's time. */
    long newest() {
        return times[times.length - 1];
    }
}
