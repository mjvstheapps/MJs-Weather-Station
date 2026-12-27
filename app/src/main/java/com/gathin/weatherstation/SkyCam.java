package com.gathin.weatherstation;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * The "sky cam": a live-drawn view out of the station's window that matches the weather outside, with the look of a
 * 1994 camcorder (scan lines, a rolling tracking band, a blinking REC light, a date stamp). Three ridges of mountains
 * fade into the haze behind downtown Roanoke: the Wells Fargo Tower standing over the blocks, the gables of the Hotel
 * Roanoke, and Mill Mountain with its star (lit at night) and the broadcast mast beside it, with a lake in the
 * foreground that mirrors the sky. Given the place, the sun crosses the sky on its real path from sunrise to sunset and the moon shows its
 * real phase. Everything is drawn from shapes, no video.
 */
final class SkyCam {
    private static final int RIDGES = 3;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stamp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Path[] ridge = new Path[RIDGES];
    private final Path town = new Path(), mill = new Path(), star = new Path();
    private final float[] starX = new float[90], starY = new float[90], starP = new float[90];
    private final float[] dropX = new float[170], dropS = new float[170];
    private final float[] cloudY = new float[9], cloudS = new float[9], cloudSpeed = new float[9], cloudX = new float[9];
    private final float[] buildX = new float[22], buildW = new float[22], buildH = new float[22];
    private final int[] buildRoof = new int[22];
    private final boolean[][] windows = new boolean[22][40];
    private final SimpleDateFormat stampFormat = new SimpleDateFormat("a h:mm\nMMM. d yyyy", Locale.US);
    private final Calendar cal = Calendar.getInstance();
    private float pathW = -1, pathH = -1;
    private float nextBolt = 4f, boltAt = -10f;
    private long boltSeed;
    private double lat = Double.NaN, lon = Double.NaN;
    private String label = "", reading = "";
    private TimeZone zone = TimeZone.getDefault();
    private boolean fireworks;

    SkyCam() {
        Random r = new Random(1994);
        for (int i = 0; i < starX.length; i++) {
            starX[i] = r.nextFloat();
            starY[i] = r.nextFloat() * 0.55f;
            starP[i] = r.nextFloat() * 6.28f;
        }
        for (int i = 0; i < dropX.length; i++) {
            dropX[i] = r.nextFloat();
            dropS[i] = r.nextFloat();
        }
        for (int i = 0; i < cloudY.length; i++) {
            cloudY[i] = 0.07f + r.nextFloat() * 0.33f;
            cloudS[i] = 0.7f + r.nextFloat() * 0.7f;
            cloudSpeed[i] = 0.006f + r.nextFloat() * 0.012f;
            cloudX[i] = r.nextFloat();
        }
        // Downtown Roanoke in the valley: the long gabled Hotel Roanoke to the left, low blocks, then the Wells Fargo
        // Tower standing a head above the rest near the middle, and lower blocks under Mill Mountain to the right.
        float x = 0.02f;
        boolean hotel = false, tower = false;
        for (int i = 0; i < buildX.length; i++) {
            buildX[i] = x;
            float a = r.nextFloat(), b = r.nextFloat(), cc = r.nextFloat();
            float mid = 1f - Math.abs(x - 0.42f) * 2.2f;
            if (!hotel && x >= 0.13f) {
                hotel = true;
                buildW[i] = 0.085f;
                buildH[i] = 0.06f;
                buildRoof[i] = 4;
            } else if (!tower && x >= 0.40f) {
                tower = true;
                buildW[i] = 0.036f;
                buildH[i] = 0.2f;
                buildRoof[i] = 3;
            } else {
                buildW[i] = 0.026f + a * 0.03f;
                buildH[i] = 0.03f + b * 0.04f + Math.max(0, mid) * cc * 0.09f;
                buildRoof[i] = r.nextInt(3);
            }
            x += buildW[i] + 0.004f + r.nextFloat() * 0.012f;
            for (int w = 0; w < windows[i].length; w++) windows[i][w] = r.nextInt(5) < 2;
        }
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStyle(Paint.Style.STROKE);
        stamp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
    }

    /** The mountain outlines, built once for the box size: sums of sines, rougher in front. */
    private void buildPaths(float w, float h) {
        if (w == pathW && h == pathH) return;
        pathW = w;
        pathH = h;
        float[] base = {0.56f, 0.62f, 0.69f};
        float[] amp = {0.09f, 0.075f, 0.05f};
        for (int k = 0; k < RIDGES; k++) {
            Path p = new Path();
            p.moveTo(0, h);
            for (int i = 0; i <= 96; i++) {
                float u = i / 96f;
                // The Blue Ridge is old and worn: long, even crests, with only a little roughness up close.
                double y = Math.sin(u * 3.4 + k * 1.7) * 0.6 + Math.sin(u * 7.9 + k * 2.9) * 0.28
                        + Math.sin(u * 19.0 + k) * 0.06 * (k + 1) / RIDGES;
                p.lineTo(u * w, h * (base[k] - amp[k] * (float) y));
            }
            p.lineTo(w, h);
            p.close();
            ridge[k] = p;
        }
        // Mill Mountain, a rounded hill in front of the ridges, right of downtown.
        mill.reset();
        mill.moveTo(w * 0.5f, h * 0.8f);
        for (int i = 0; i <= 60; i++) {
            float u = 0.5f + 0.5f * i / 60f;
            mill.lineTo(u * w, millY(u) * h);
        }
        mill.lineTo(w, h * 0.8f);
        mill.close();
        // The star: five points, 8.8 % of the frame tall.
        star.reset();
        float sr = h * 0.042f, sx = STAR_U * w, sy = millY(STAR_U) * h - sr * 1.05f;
        for (int k = 0; k < 10; k++) {
            double a = -Math.PI / 2 + k * Math.PI / 5;
            float rr = k % 2 == 0 ? sr : sr * 0.42f;
            float px = sx + rr * (float) Math.cos(a), py = sy + rr * (float) Math.sin(a);
            if (k == 0) star.moveTo(px, py);
            else star.lineTo(px, py);
        }
        star.close();
        town.reset();
        float ground = h * 0.78f;
        for (int i = 0; i < buildX.length; i++) {
            float l = buildX[i] * w, r = l + buildW[i] * w, top = ground - buildH[i] * h;
            if (l > w) break;
            switch (buildRoof[i]) {
                case 1: // a pitched roof
                    town.moveTo(l, ground);
                    town.lineTo(l, top);
                    town.lineTo((l + r) / 2, top - (r - l) * 0.4f);
                    town.lineTo(r, top);
                    town.lineTo(r, ground);
                    town.close();
                    break;
                case 2: // a stepped top
                    town.addRect(l, top, r, ground, Path.Direction.CW);
                    town.addRect(l + (r - l) * 0.25f, top - h * 0.018f, r - (r - l) * 0.25f, top + 1,
                            Path.Direction.CW);
                    break;
                case 3: // the Wells Fargo Tower: two setbacks and a short spire
                    town.addRect(l, top, r, ground, Path.Direction.CW);
                    town.addRect(l + (r - l) * 0.15f, top - h * 0.02f, r - (r - l) * 0.15f, top + 1,
                            Path.Direction.CW);
                    town.addRect(l + (r - l) * 0.32f, top - h * 0.034f, r - (r - l) * 0.32f, top - h * 0.02f + 1,
                            Path.Direction.CW);
                    town.addRect((l + r) / 2 - Math.max(1f, h * 0.002f), top - h * 0.06f,
                            (l + r) / 2 + Math.max(1f, h * 0.002f), top - h * 0.034f + 1, Path.Direction.CW);
                    break;
                case 4: // the Hotel Roanoke: a long Tudor front under steep gables, the middle one tallest
                    town.addRect(l, top, r, ground, Path.Direction.CW);
                    for (int g = 0; g < 4; g++) {
                        float gl = l + (r - l) * g / 4f, gr = gl + (r - l) / 4f;
                        float peak = top - (gr - gl) * (g == 1 || g == 2 ? 0.9f : 0.6f);
                        town.moveTo(gl, top + 1);
                        town.lineTo((gl + gr) / 2, peak);
                        town.lineTo(gr, top + 1);
                        town.close();
                    }
                    break;
                default:
                    town.addRect(l, top, r, ground, Path.Direction.CW);
            }
        }
    }

    /** Where the star stands and the mast beside it, across the frame. */
    private static final float STAR_U = 0.74f, MAST_U = 0.82f;

    /** Mill Mountain's outline, as a fraction of the frame's height, at u across it. */
    private static float millY(float u) {
        double d = (u - 0.76) / 0.085;
        return 0.79f - 0.17f * (float) Math.exp(-d * d);
    }

    /** The place's time zone, and whether tonight calls for fireworks. */
    void show(TimeZone zone, boolean fireworks) {
        this.zone = zone;
        this.fireworks = fireworks;
        if (!cal.getTimeZone().equals(zone)) cal.setTimeZone(zone);
    }

    /** The place, for the sun's path and the moon, and the name and temperature for the camcorder stamp. */
    void place(double lat, double lon, String label, String reading) {
        this.lat = lat;
        this.lon = lon;
        this.label = label.length() > 20 ? label.substring(0, 20) : label;
        this.reading = reading;
    }

    /**
     * How far the sun is through the day, 0 at sunrise to 1 at sunset, and its height in degrees, or null when the
     * place is not known or the sun does not rise and set today.
     */
    static double[] sunPath(double lat, double lon, long now, TimeZone zone) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) return null;
        long[] rs = Almanac.sun(lat, lon, now, zone);
        if (rs == null || rs[1] <= rs[0]) return null;
        double f = Math.max(0, Math.min(1, (now - rs[0]) / (double) (rs[1] - rs[0])));
        return new double[] {f, Almanac.solarElevation(lat, lon, now, zone)};
    }

    void draw(Canvas c, RectF box, Report.Sky sky, boolean day, float t) {
        draw(c, box, sky, day, t, 5);
    }

    /** {@code wind} in mph sways the trees: still below 5, bending by 25. */
    void draw(Canvas c, RectF box, Report.Sky sky, boolean day, float t, float wind) {
        c.save();
        c.clipRect(box);
        float w = box.width(), h = box.height(), x0 = box.left, y0 = box.top;
        buildPaths(w, h);
        cal.setTimeInMillis(System.currentTimeMillis());
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int month = cal.get(Calendar.MONTH);
        boolean clearish = sky == Report.Sky.CLEAR || sky == Report.Sky.PARTLY;
        long now = cal.getTimeInMillis();
        double[] sp = sunPath(lat, lon, now, zone);
        // Golden hour while the sun is low (by the clock when the place is not known), a blue-violet dusk after dark.
        boolean golden = day && clearish && (sp != null ? sp[1] < 12 : hour < 9 || hour >= 16);
        boolean dusk = !day && clearish && (hour >= 17 && hour < 20 || hour >= 5 && hour < 7);

        // Sky, three stops so the horizon glows.
        int[] g = skyColors(sky, day);
        int glow = golden ? 0xFFFFC27A : dusk ? 0xFF7A4E8C : g[2];
        fill.setColor(0xFF000000);
        fill.setShader(new LinearGradient(0, y0, 0, y0 + h * 0.7f, new int[] {g[0], g[1], glow},
                new float[] {0, 0.6f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(x0, y0, x0 + w, y0 + h, fill);
        fill.setShader(null);

        if (!day && clearish) {
            fill.setColor(0xFFFFFFFF);
            for (int i = 0; i < starX.length; i++) {
                float a = 0.45f + 0.55f * (float) Math.sin(t * 1.7f + starP[i]);
                fill.setAlpha((int) (Math.max(0, a) * 220));
                c.drawCircle(x0 + starX[i] * w, y0 + starY[i] * h, 1.4f + (i % 3) * 0.7f, fill);
            }
            fill.setAlpha(255);
            // The aurora over cold clear nights (November through February), and the odd meteor any clear night.
            if (month >= 10 || month <= 1) aurora(c, x0, y0, w, h, t);
            shootingStar(c, x0, y0, w, h, t);
        }
        // The sun rises at the left and sets at the right, highest at noon; without a place it keeps to the right.
        float sunX = x0 + w * 0.74f, sunY = y0 + h * (golden ? 0.36f : 0.2f), sr = h * 0.075f;
        if (day && sp != null) {
            sunX = x0 + w * (0.08f + 0.84f * (float) sp[0]);
            sunY = y0 + h * (0.5f - 0.36f * (float) Math.max(0, Math.min(1, sp[1] / 45)));
        }
        if (clearish) {
            if (day) sun(c, sunX, sunY, sr, t, golden);
            else moon(c, sunX, sunY, sr, Almanac.moonAge(now));
        }

        // Clouds, lit from above.
        int clouds = sky == Report.Sky.CLEAR ? 1 : sky == Report.Sky.PARTLY || sky == Report.Sky.FOG ? 4 : 9;
        int[] cc = cloudColors(sky, day, golden);
        for (int i = 0; i < clouds; i++) {
            float span = w * 1.5f;
            float cx = x0 - w * 0.25f + ((cloudX[i] * span + t * cloudSpeed[i] * w) % span);
            float cy = y0 + cloudY[i] * h * (sky == Report.Sky.CLEAR ? 0.6f : 1f);
            float s = h * 0.1f * cloudS[i] * (clouds > 4 ? 1.3f : 1f);
            cloud(c, cx, cy, s, cc[0], cc[1]);
        }

        boolean wet = sky == Report.Sky.RAIN || sky == Report.Sky.STORM || sky == Report.Sky.SNOW;
        if (day && !wet && sky != Report.Sky.FOG) birds(c, x0, y0, w, h, t);
        if (!wet) plane(c, x0, y0, w, h, t, day, clearish);

        if (fireworks && !day && !wet && sky != Report.Sky.FOG) fireworks(c, x0, y0, w, h, t);

        // Mountains: each ridge further back is paler and bluer, as in haze.
        boolean snowy = sky == Report.Sky.SNOW;
        int[] ridgeColors = ridgeColors(sky, day, golden || dusk);
        c.save();
        c.translate(x0, y0);
        for (int k = 0; k < RIDGES; k++) {
            fill.setColor(ridgeColors[k]);
            c.drawPath(ridge[k], fill);
            if (snowy && k < 2) {
                // Snow on the far peaks: the same ridge, clipped to its top band.
                c.save();
                c.clipRect(0, 0, w, h * (0.5f + k * 0.06f));
                fill.setColor(day ? 0xCCF4F7FB : 0x88AAB4C8);
                c.drawPath(ridge[k], fill);
                c.restore();
            }
        }
        // Mill Mountain, a little darker than the nearest ridge, with its star: steel by day, lit white at night.
        fill.setColor(ridgeColors[2]);
        c.drawPath(mill, fill);
        fill.setColor(day ? 0x1A000000 : 0x33000000);
        c.drawPath(mill, fill);
        float glowR = h * 0.042f, glowX = STAR_U * w, glowY = millY(STAR_U) * h - glowR * 1.05f;
        if (!day) {
            fill.setShader(new RadialGradient(glowX, glowY, glowR * 3f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(glowX, glowY, glowR * 3f, fill);
            fill.setShader(null);
        }
        line.setStrokeWidth(Math.max(2f, h * 0.0045f));
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(day ? 0xFFC9CED6 : 0xFFFFFFFF);
        c.drawPath(star, line);
        line.setStrokeWidth(Math.max(1f, h * 0.002f));
        line.setColor(day ? 0xFF7D8590 : 0xFF2A3040);
        c.drawLine(glowX, glowY + glowR * 0.4f, glowX, millY(STAR_U) * h, line);
        // The valley floor and the town.
        float ground = h * 0.78f;
        fill.setColor(day ? (snowy ? 0xFFE6ECF2 : golden ? 0xFF3E5A2A : 0xFF2C5530)
                : (snowy ? 0xFF4A5468 : 0xFF0A1210));
        c.drawRect(0, ground, w, h, fill);
        fill.setColor(day ? (golden ? 0xFF4A3E48 : 0xFF3C4556) : 0xFF080B14);
        c.drawPath(town, fill);
        if (!day || sky == Report.Sky.STORM) {
            fill.setColor(0xFFFFD27A);
            for (int i = 0; i < buildX.length; i++) {
                float l = buildX[i] * w, bw = buildW[i] * w, top = ground - buildH[i] * h;
                if (l > w) break;
                int rows = (int) ((ground - top) / (h * 0.022f));
                int cols = Math.max(1, (int) (bw / (h * 0.016f)));
                for (int rI = 0; rI < rows - 1; rI++) {
                    for (int col = 0; col < cols; col++) {
                        if (!windows[i][(rI * cols + col) % windows[i].length]) continue;
                        float wx = l + bw * (col + 0.3f) / cols, wy = top + h * 0.012f + rI * h * 0.022f;
                        c.drawRect(wx, wy, wx + h * 0.007f, wy + h * 0.009f, fill);
                    }
                }
            }
        }
        // The broadcast mast on Mill Mountain beside the star, its red light blinking.
        float mx = w * MAST_U, mBase = millY(MAST_U) * h + h * 0.005f, mTop = mBase - h * 0.22f;
        line.setColor(day ? 0xFF55606E : 0xFF1A202C);
        line.setStrokeWidth(Math.max(2f, h * 0.005f));
        c.drawLine(mx - h * 0.025f, mBase, mx, mTop, line);
        c.drawLine(mx + h * 0.025f, mBase, mx, mTop, line);
        line.setStrokeWidth(Math.max(1f, h * 0.0025f));
        for (int k = 1; k < 6; k++) {
            float y = mBase - (mBase - mTop) * k / 6f, half = h * 0.025f * (1 - k / 6f);
            c.drawLine(mx - half, y, mx + half, y, line);
        }
        if (((int) (t * 1.2f)) % 2 == 0) {
            fill.setShader(new RadialGradient(mx, mTop, h * 0.03f, 0xAAFF3030, 0x00FF3030, Shader.TileMode.CLAMP));
            c.drawCircle(mx, mTop, h * 0.03f, fill);
            fill.setShader(null);
            fill.setColor(0xFFFF4040);
            c.drawCircle(mx, mTop, h * 0.007f, fill);
        }
        lake(c, w, h, t, g, day, snowy, clearish ? sunX - x0 : -1, golden);
        road(c, w, h, t, day, snowy);
        trees(c, w, h, t, day, snowy, wind);
        c.restore();

        // Autumn leaves blowing through on a fall day.
        if (day && month >= 8 && month <= 10 && sky != Report.Sky.SNOW) leaves(c, x0, y0, w, h, t);

        // Weather in front of everything.
        if (day && sky == Report.Sky.RAIN) rainbow(c, x0, y0, w, h, t);
        if (sky == Report.Sky.RAIN || sky == Report.Sky.STORM) rain(c, x0, y0, w, h, t, day, ground);
        if (snowy) {
            fill.setColor(0xEEFFFFFF);
            for (int i = 0; i < 130; i++) {
                float y = ((dropS[i] * h + t * h * (0.08f + dropS[i] * 0.07f)) % h) + y0;
                float x = x0 + ((dropX[i] * w + (float) Math.sin(t * 0.9f + i) * h * 0.02f) % w + w) % w;
                c.drawCircle(x, y, h * (0.003f + dropS[i] * 0.005f), fill);
            }
        }
        if (sky == Report.Sky.STORM) lightning(c, box, x0, y0, w, h, t);
        if (sky == Report.Sky.FOG) {
            for (int k = 0; k < 5; k++) {
                float y = y0 + h * (0.4f + k * 0.12f);
                float shift = (float) Math.sin(t * 0.12f + k) * w * 0.08f;
                fill.setColor(0xFF000000);
                fill.setShader(new LinearGradient(x0 + shift, 0, x0 + w * 0.7f + shift, 0,
                        new int[] {0x00E6E9EE, 0xB0E6E9EE, 0x00E6E9EE}, null, Shader.TileMode.MIRROR));
                c.drawRect(x0, y - h * 0.07f, x0 + w, y + h * 0.07f, fill);
            }
            fill.setShader(null);
        }

        camcorder(c, x0, y0, w, h, t);
        c.restore();
    }

    /** The northern lights on a cold clear night: a few green-teal curtains that ripple slowly in the upper sky. */
    private static final int[] SPARKS = {0xFFFF5A5A, 0xFFFFE27A, 0xFF7ACBFF, 0xFFFF8AE0, 0xFF8CFFB0, 0xFFFFFFFF};

    /** Holiday fireworks: three shells on their own clocks, each climbing, bursting and drooping as it fades. */
    private void fireworks(Canvas c, float x0, float y0, float w, float h, float t) {
        for (int s = 0; s < 3; s++) {
            float period = 3.1f + s * 0.7f, at = (t + s * 1.3f) % period;
            Random r = new Random((long) ((t + s * 1.3f) / period) * 7919 + s * 131);
            float bx = x0 + w * (0.12f + r.nextFloat() * 0.76f), by = y0 + h * (0.12f + r.nextFloat() * 0.24f);
            int col = SPARKS[r.nextInt(SPARKS.length)];
            line.setShader(null);
            if (at < 0.7f) {
                float k = at / 0.7f, y = y0 + h * 0.75f + (by - y0 - h * 0.75f) * k;
                line.setColor(0xB0FFE8C0);
                line.setStrokeWidth(h * 0.006f);
                c.drawLine(bx, y, bx, y + h * 0.05f * (1 - k * 0.6f), line);
                continue;
            }
            float k = (at - 0.7f) / 1.6f;
            if (k > 1) continue;
            float reach = h * (0.16f + r.nextFloat() * 0.07f) * (1 - (1 - k) * (1 - k) * (1 - k));
            int alpha = (int) (255 * (1 - k * k));
            line.setColor((alpha << 24) | (col & 0xFFFFFF));
            line.setStrokeWidth(h * 0.008f * (1 - k * 0.5f));
            for (int i = 0; i < 22; i++) {
                double a = i * Math.PI * 2 / 22 + s;
                float ring = i % 2 == 0 ? 1 : 0.62f, dx = (float) Math.cos(a) * ring, dy = (float) Math.sin(a) * ring;
                float drop = h * 0.07f * k * k;
                c.drawLine(bx + dx * reach * 0.78f, by + dy * reach * 0.78f + drop * 0.7f, bx + dx * reach,
                        by + dy * reach + drop, line);
            }
        }
    }

    private void aurora(Canvas c, float x0, float y0, float w, float h, float t) {
        for (int b = 0; b < 3; b++) {
            float baseY = y0 + h * (0.08f + b * 0.05f);
            float drop = h * (0.20f - b * 0.03f);
            float amp = h * (0.05f - b * 0.008f);
            float breathe = 0.45f + 0.35f * (float) Math.sin(t * 0.25 + b * 1.3);
            path.reset();
            path.moveTo(x0, baseY);
            for (int i = 0; i <= 28; i++) {
                float u = i / 28f;
                float yy = baseY + (float) Math.sin(u * 6.5 + t * 0.6 + b * 1.7) * amp;
                path.lineTo(x0 + u * w, yy);
            }
            for (int i = 28; i >= 0; i--) {
                float u = i / 28f;
                float yy = baseY + drop + (float) Math.sin(u * 6.5 + t * 0.6 + b * 1.7) * amp * 0.6f;
                path.lineTo(x0 + u * w, yy);
            }
            path.close();
            int tint = b == 1 ? 0xFF48E0FF : 0xFF4CFFA6;
            fill.setColor(0xFF000000);
            fill.setShader(new LinearGradient(0, baseY - amp, 0, baseY + drop, tint, tint & 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
            fill.setAlpha((int) (breathe * 90));
            c.drawPath(path, fill);
        }
        fill.setShader(null);
        fill.setAlpha(255);
    }

    /** A meteor every 12 seconds: a bright head with a fading tail, on a slant across the stars. */
    private void shootingStar(Canvas c, float x0, float y0, float w, float h, float t) {
        float period = 12f, cyc = t % period;
        if (cyc > 0.7f) return;
        float u = cyc / 0.7f;
        Random r = new Random((long) (t / period) * 9173 + 11);
        float sx = x0 + (0.18f + r.nextFloat() * 0.5f) * w, sy = y0 + (0.04f + r.nextFloat() * 0.18f) * h;
        float dx = w * 0.24f, dy = h * 0.17f;
        float hx = sx + dx * u, hy = sy + dy * u;
        float env = (float) Math.sin(u * Math.PI);
        line.setShader(new LinearGradient(hx, hy, hx - dx * 0.55f, hy - dy * 0.55f, 0xFFFFFFFF, 0x00FFFFFF,
                Shader.TileMode.CLAMP));
        line.setColor(0xFFFFFFFF);
        line.setAlpha((int) (env * 255));
        line.setStrokeWidth(Math.max(1.5f, h * 0.004f));
        c.drawLine(hx, hy, hx - dx * 0.55f, hy - dy * 0.55f, line);
        line.setShader(null);
        line.setAlpha(255);
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha((int) (env * 255));
        c.drawCircle(hx, hy, h * 0.004f, fill);
        fill.setAlpha(255);
    }

    /** A rainbow over the valley during a daytime shower: a double band, faint, fading in and out. */
    private void rainbow(Canvas c, float x0, float y0, float w, float h, float t) {
        float period = 70f, on = 24f, cyc = t % period;
        if (cyc > on) return;
        float env = (float) Math.sin(Math.PI * cyc / on);
        float cx = x0 + w * 0.42f, cy = y0 + h * 0.98f, outer = h * 0.66f;
        int[] cols = {0xFFE0473E, 0xFFE09A3A, 0xFFE4E04A, 0xFF4EC256, 0xFF4A82E0, 0xFF8E5AD6};
        line.setStyle(Paint.Style.STROKE);
        float band = h * 0.019f;
        for (int pass = 0; pass < 2; pass++) {
            float base = outer - pass * h * 0.14f;
            int alpha = (int) (env * (pass == 0 ? 120 : 55));
            for (int i = 0; i < cols.length; i++) {
                line.setColor(cols[pass == 0 ? i : cols.length - 1 - i]);
                line.setAlpha(alpha);
                line.setStrokeWidth(band);
                float rr = base - i * band;
                c.drawArc(cx - rr, cy - rr, cx + rr, cy + rr, 180, 180, false, line);
            }
        }
        line.setAlpha(255);
    }

    /** Autumn leaves tumbling down the foreground on a fall day. */
    private void leaves(Canvas c, float x0, float y0, float w, float h, float t) {
        int[] cols = {0xFFC65B2A, 0xFFD98A2B, 0xFFB0392A, 0xFFC2A23A, 0xFF9C6B2E};
        for (int i = 0; i < 14; i++) {
            float speed = 0.03f + dropS[i] * 0.035f;
            float yy = ((dropS[i] * h * 1.1f + t * h * speed) % (h * 1.12f)) + y0 - h * 0.06f;
            float sway = (float) Math.sin(t * (0.8 + dropS[i]) + i * 1.3) * w * 0.05f;
            float xx = x0 + ((dropX[i] * w + sway) % w + w) % w;
            float s = h * (0.012f + dropS[i] * 0.011f);
            fill.setColor(cols[i % cols.length]);
            c.save();
            c.translate(xx, yy);
            c.rotate((t * (90 + dropS[i] * 120) + i * 60) % 360);
            c.drawOval(-s, -s * 0.45f, s, s * 0.45f, fill);
            line.setStyle(Paint.Style.STROKE);
            line.setColor(0x66000000);
            line.setStrokeWidth(Math.max(1f, s * 0.12f));
            c.drawLine(-s, 0, s, 0, line);
            c.restore();
        }
    }

    /** A small flock crossing the sky for 22 seconds in every 45, wings beating out of step. */
    private void birds(Canvas c, float x0, float y0, float w, float h, float t) {
        float cycle = t % 45f;
        if (cycle > 22f) return;
        float u = cycle / 22f;
        line.setColor(0xCC1E2430);
        line.setStrokeWidth(Math.max(1.5f, h * 0.005f));
        float[][] flock = {{0, 0}, {-0.05f, 0.025f}, {-0.09f, -0.02f}, {-0.13f, 0.035f}, {-0.16f, 0.0f}};
        for (int i = 0; i < flock.length; i++) {
            float bx = x0 + (u * 1.3f - 0.1f + flock[i][0]) * w;
            float by = y0 + h * (0.3f - u * 0.08f + flock[i][1] + (float) Math.sin(t * 0.7 + i) * 0.006f);
            float span = h * 0.022f, flap = (float) Math.sin(t * 9 + i * 1.7f) * span * 0.6f;
            path.reset();
            path.moveTo(bx - span, by - flap);
            path.quadTo(bx - span * 0.4f, by - flap * 0.2f - span * 0.25f, bx, by);
            path.quadTo(bx + span * 0.4f, by - flap * 0.2f - span * 0.25f, bx + span, by - flap);
            c.drawPath(path, line);
        }
    }

    /** A jet crossing high up for 30 seconds in every 70: navigation lights by night, a contrail on a clear day. */
    private void plane(Canvas c, float x0, float y0, float w, float h, float t, boolean day, boolean clearish) {
        float cycle = (t + 30) % 70f;
        if (cycle > 30f) return;
        float u = cycle / 30f;
        float px = x0 + w * (1.08f - u * 1.16f), py = y0 + h * (0.13f + u * 0.03f);
        if (day) {
            if (clearish) {
                fill.setColor(0xFF000000);
                fill.setShader(new LinearGradient(px, 0, px + w * 0.35f, 0, 0x99FFFFFF, 0x00FFFFFF,
                        Shader.TileMode.CLAMP));
                c.drawRect(px, py - h * 0.003f, px + w * 0.35f, py + h * 0.003f, fill);
                fill.setShader(null);
            }
            fill.setColor(0xFFE8ECF2);
            c.drawRoundRect(px - h * 0.014f, py - h * 0.0035f, px + h * 0.014f, py + h * 0.0035f, h * 0.003f,
                    h * 0.003f, fill);
            c.drawRect(px - h * 0.002f, py - h * 0.012f, px + h * 0.004f, py + h * 0.012f, fill);
        } else {
            boolean strobe = (t % 1.2f) < 0.08f;
            fill.setColor(0xFFFF3030);
            c.drawCircle(px - h * 0.008f, py, h * 0.004f, fill);
            fill.setColor(0xFF30FF60);
            c.drawCircle(px + h * 0.008f, py, h * 0.004f, fill);
            if (strobe) {
                fill.setColor(0xFFFFFFFF);
                c.drawCircle(px, py, h * 0.006f, fill);
            }
        }
    }

    /**
     * A lake below the road that mirrors the sky: the sky's colours upside down, slow ripples, and a column of
     * glitter under the sun or moon. Frozen and pale in snow.
     */
    private void lake(Canvas c, float w, float h, float t, int[] g, boolean day, boolean snowy, float lightX,
            boolean golden) {
        float l = w * 0.17f, r = w * 0.6f, top = h * 0.855f, bottom = h * 0.96f;
        rect.set(l, top, r, bottom);
        if (snowy) {
            fill.setColor(day ? 0xFFD4DEE8 : 0xFF3A4458);
            c.drawOval(rect, fill);
            line.setColor(day ? 0x66FFFFFF : 0x33FFFFFF);
            line.setStrokeWidth(Math.max(1f, h * 0.002f));
            c.drawLine(l + w * 0.08f, top + h * 0.03f, l + w * 0.2f, top + h * 0.05f, line);
            c.drawLine(l + w * 0.22f, top + h * 0.07f, l + w * 0.33f, top + h * 0.06f, line);
            return;
        }
        fill.setColor(0xFF000000);
        fill.setShader(new LinearGradient(0, top, 0, bottom, new int[] {g[2], g[1], g[0]}, null,
                Shader.TileMode.CLAMP));
        c.drawOval(rect, fill);
        fill.setShader(null);
        // A darker skin of water over the reflection, so it reads as a lake and not a hole in the ground.
        fill.setColor(day ? 0x33102030 : 0x55000000);
        c.drawOval(rect, fill);
        c.save();
        c.clipRect(l, top, r, bottom);
        line.setStrokeWidth(Math.max(1f, h * 0.0025f));
        for (int k = 0; k < 7; k++) {
            float y = top + (bottom - top) * (0.18f + k * 0.11f);
            float dx = (float) Math.sin(t * 0.5f + k * 1.3f) * w * 0.04f;
            float span = (r - l) * (0.12f + (k % 3) * 0.05f);
            float x = l + (r - l) * ((k * 0.37f) % 1f) + dx;
            line.setColor(day ? 0x55FFFFFF : 0x22FFFFFF);
            c.drawLine(x, y, x + span, y, line);
        }
        // Glitter under the sun or moon when it is over the water.
        if (lightX > l && lightX < r) {
            int glint = day ? (golden ? 0xCCFFC070 : 0xCCFFF6D0) : 0x99E0E8FF;
            for (int k = 0; k < 9; k++) {
                float y = top + (bottom - top) * (0.1f + k * 0.1f);
                float half = w * (0.008f + k * 0.003f) * (0.6f + 0.4f * (float) Math.sin(t * 2.3f + k * 1.7f));
                line.setColor(glint);
                c.drawLine(lightX - half, y, lightX + half, y, line);
            }
        }
        c.restore();
        line.setColor(day ? 0x33000000 : 0x22FFFFFF);
        line.setStrokeWidth(Math.max(1f, h * 0.002f));
        c.drawOval(rect, line);
    }

    /** A road along the valley: cars in daylight, headlights one way and tail lights the other at night. */
    private void road(Canvas c, float w, float h, float t, boolean day, boolean snowy) {
        float top = h * 0.8f, bottom = h * 0.83f;
        fill.setColor(day ? (snowy ? 0xFF9AA2AE : 0xFF3A3E44) : 0xFF0E1014);
        c.drawRect(0, top, w, bottom, fill);
        line.setStrokeWidth(Math.max(1f, h * 0.002f));
        line.setColor(day ? 0xAAE8D27A : 0x55E8D27A);
        float dash = w * 0.03f;
        for (float x = -dash + (t * w * 0.02f) % (dash * 2); x < w; x += dash * 2) {
            c.drawLine(x, (top + bottom) / 2, x + dash, (top + bottom) / 2, line);
        }
        if (!day) {
            // Street lamps, a soft pool of light under each.
            for (int k = 0; k < 6; k++) {
                float lx = w * (0.08f + k * 0.17f);
                fill.setColor(0xFF000000);
                fill.setShader(new RadialGradient(lx, top, h * 0.05f, 0x55FFC870, 0x00FFC870, Shader.TileMode.CLAMP));
                c.drawCircle(lx, top, h * 0.05f, fill);
                fill.setShader(null);
                fill.setColor(0xFFFFE0A0);
                c.drawCircle(lx, top - h * 0.03f, h * 0.004f, fill);
            }
        }
        int[] colours = {0xFFC0392B, 0xFF2E6FB0, 0xFFE8E8E8, 0xFF2E8B57};
        for (int k = 0; k < 4; k++) {
            boolean east = k % 2 == 0;
            float speed = 0.05f + k * 0.012f;
            float u = ((t * speed + k * 0.37f) % 1.3f) - 0.15f;
            float cx = east ? u * w : w - u * w;
            float cy = east ? bottom - h * 0.009f : top + h * 0.009f;
            float len = h * 0.026f;
            if (day) {
                fill.setColor(colours[k]);
                c.drawRoundRect(cx - len / 2, cy - h * 0.006f, cx + len / 2, cy + h * 0.004f, h * 0.003f,
                        h * 0.003f, fill);
            } else {
                float front = east ? cx + len / 2 : cx - len / 2, back = east ? cx - len / 2 : cx + len / 2;
                fill.setColor(0xFF000000);
                fill.setShader(new RadialGradient(front, cy, h * 0.03f, 0x88FFF2C0, 0x00FFF2C0,
                        Shader.TileMode.CLAMP));
                c.drawCircle(front, cy, h * 0.03f, fill);
                fill.setShader(null);
                fill.setColor(0xFFFFF6D0);
                c.drawCircle(front, cy, h * 0.0045f, fill);
                fill.setColor(0xFFFF2A2A);
                c.drawCircle(back, cy, h * 0.0035f, fill);
            }
        }
    }

    /** A row of pines in the foreground, their tops leaning with the wind. */
    private void trees(Canvas c, float w, float h, float t, boolean day, boolean snowy, float wind) {
        float strength = Math.max(0, Math.min(1, (wind - 5) / 20f));
        int body = day ? 0xFF1E3B22 : 0xFF050A08;
        float[] at = {0.02f, 0.09f, 0.15f, 0.62f, 0.7f, 0.95f, 0.99f};
        float[] tall = {0.2f, 0.15f, 0.12f, 0.1f, 0.14f, 0.19f, 0.13f};
        for (int i = 0; i < at.length; i++) {
            float bx = at[i] * w, base = h, top = h - tall[i] * h - h * 0.04f;
            float half = tall[i] * h * 0.32f;
            float lean = (float) (Math.sin(t * (1.1 + i * 0.13)) * 0.5 + 0.8) * strength * half * 0.6f
                    + (float) Math.sin(t * 0.9 + i) * half * 0.04f;
            fill.setColor(body);
            for (int tier = 0; tier < 3; tier++) {
                float ty = top + (base - top) * tier * 0.26f;
                float by = ty + (base - top) * 0.45f;
                float hw = half * (0.55f + tier * 0.25f);
                float sway = lean * (1 - tier * 0.35f);
                path.reset();
                path.moveTo(bx + sway, ty);
                path.lineTo(bx + hw, by);
                path.lineTo(bx - hw, by);
                path.close();
                c.drawPath(path, fill);
                if (snowy) {
                    fill.setColor(day ? 0xDDF4F7FB : 0x88AAB4C8);
                    path.reset();
                    path.moveTo(bx + sway, ty);
                    path.lineTo(bx + sway * 0.7f + hw * 0.35f, ty + (by - ty) * 0.35f);
                    path.lineTo(bx + sway * 0.7f - hw * 0.35f, ty + (by - ty) * 0.35f);
                    path.close();
                    c.drawPath(path, fill);
                    fill.setColor(body);
                }
            }
            c.drawRect(bx - half * 0.08f, base - (base - top) * 0.1f, bx + half * 0.08f, base, fill);
        }
    }

    private void sun(Canvas c, float cx, float cy, float r, float t, boolean golden) {
        int core = golden ? 0xFFFFB347 : 0xFFFFE066;
        fill.setColor(0xFF000000);
        fill.setShader(new RadialGradient(cx, cy, r * 4f, golden ? 0x99FFB060 : 0x88FFF2B0, 0x00FFF2B0,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 4f, fill);
        line.setColor(golden ? 0x88FFC070 : 0x99FFE680);
        line.setStrokeWidth(r * 0.11f);
        for (int k = 0; k < 12; k++) {
            double a = t * 0.12 + k * Math.PI / 6;
            float len = k % 2 == 0 ? 2.0f : 1.7f;
            c.drawLine(cx + (float) Math.cos(a) * r * 1.35f, cy + (float) Math.sin(a) * r * 1.35f,
                    cx + (float) Math.cos(a) * r * len, cy + (float) Math.sin(a) * r * len, line);
        }
        fill.setShader(new RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.3f, 0xFFFFFBE0, core,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, fill);
        fill.setShader(null);
        // A camcorder lens flare: three soft rings on the line through the middle of the frame.
        for (int k = 1; k <= 3; k++) {
            float fx = cx - (cx - (cx - r * 9)) * k * 0.28f, fy = cy + r * 2.2f * k;
            fill.setColor(k == 2 ? 0x2266CCFF : 0x22FFE080);
            c.drawCircle(fx, fy, r * (0.35f + k * 0.18f), fill);
        }
    }

    /** Tonight's moon for its age in days: the lit part is a half circle and a half ellipse, the rest earthshine. */
    private void moon(Canvas c, float cx, float cy, float r, double age) {
        double f = ((age / 29.530588853) % 1 + 1) % 1;
        float lit = (float) (1 - Math.cos(2 * Math.PI * f)) / 2;
        fill.setColor(0xFF000000);
        fill.setShader(new RadialGradient(cx, cy, r * 3f, (int) (0x10 + 0x45 * lit) << 24 | 0xC8D8FF, 0x00C8D8FF,
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 3f, fill);
        fill.setShader(null);
        fill.setColor(0xFF20283C);
        c.drawCircle(cx, cy, r, fill);
        boolean waxing = f < 0.5;
        float k = (float) Math.cos(2 * Math.PI * f);
        path.reset();
        rect.set(cx - r, cy - r, cx + r, cy + r);
        path.addArc(rect, waxing ? -90 : 90, 180);
        rect.set(cx - Math.abs(k) * r, cy - r, cx + Math.abs(k) * r, cy + r);
        path.arcTo(rect, waxing ? 90 : -90, k > 0 ? -180 : 180);
        path.close();
        fill.setShader(new RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.4f, 0xFFFFFFFF, 0xFFCDD3E3,
                Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        c.save();
        c.clipPath(path);
        fill.setColor(0x33707A90);
        c.drawCircle(cx - r * 0.35f, cy + r * 0.1f, r * 0.2f, fill);
        c.drawCircle(cx + r * 0.1f, cy - r * 0.4f, r * 0.13f, fill);
        c.drawCircle(cx - r * 0.05f, cy + r * 0.5f, r * 0.11f, fill);
        c.restore();
    }

    /** A cloud with a dark underside and a lit top: the same puffs twice, the second set nudged up. */
    private void cloud(Canvas c, float cx, float cy, float s, int shadow, int light) {
        puffs(c, cx, cy, s, shadow);
        puffs(c, cx - s * 0.08f, cy - s * 0.16f, s * 0.92f, light);
    }

    private void puffs(Canvas c, float cx, float cy, float s, int color) {
        fill.setColor(color);
        c.drawCircle(cx, cy, s, fill);
        c.drawCircle(cx - s * 1.0f, cy + s * 0.3f, s * 0.75f, fill);
        c.drawCircle(cx + s * 1.05f, cy + s * 0.25f, s * 0.8f, fill);
        c.drawCircle(cx + s * 0.45f, cy - s * 0.45f, s * 0.75f, fill);
        c.drawRoundRect(cx - s * 1.7f, cy + s * 0.1f, cx + s * 1.8f, cy + s * 0.95f, s * 0.45f, s * 0.45f, fill);
    }

    private void rain(Canvas c, float x0, float y0, float w, float h, float t, boolean day, float ground) {
        line.setColor(day ? 0x99D6E4F5 : 0x7790A8C8);
        line.setStrokeWidth(Math.max(1.5f, h * 0.004f));
        float fallH = h * 1.1f;
        for (int i = 0; i < dropX.length; i++) {
            float y = ((dropS[i] * fallH + t * h * (1.1f + dropS[i] * 0.5f)) % fallH) + y0 - h * 0.05f;
            float x = x0 + ((dropX[i] * w - (y - y0) * 0.18f) % w + w) % w;
            c.drawLine(x, y, x - h * 0.012f, y + h * 0.05f, line);
        }
        // Splashes on the valley floor.
        line.setStrokeWidth(Math.max(1f, h * 0.003f));
        for (int i = 0; i < 24; i++) {
            float phase = (t * 2.2f + dropS[i] * 7f) % 1f;
            float sx = x0 + dropX[i] * w, sy = y0 + ground + (h - ground) * (0.2f + dropS[i] * 0.7f);
            float rr = h * 0.012f * phase;
            line.setAlpha((int) ((1 - phase) * 150));
            c.drawOval(sx - rr * 1.8f, sy - rr * 0.5f, sx + rr * 1.8f, sy + rr * 0.5f, line);
        }
        line.setAlpha(255);
    }

    private void lightning(Canvas c, RectF box, float x0, float y0, float w, float h, float t) {
        if (t > nextBolt) {
            boltAt = t;
            boltSeed = (long) (t * 1000);
            nextBolt = t + 5f + (float) (Math.random() * 6);
        }
        float since = t - boltAt;
        if (since >= 0.45f) return;
        float flash = since < 0.08f ? 1f : since < 0.16f ? 0.2f : since < 0.24f ? 0.8f : (0.45f - since) / 0.21f * 0.3f;
        fill.setColor(0xFFFFFFFF);
        fill.setAlpha((int) (flash * 150));
        c.drawRect(box, fill);
        fill.setAlpha(255);
        Random r = new Random(boltSeed);
        float bx = x0 + w * (0.2f + r.nextFloat() * 0.6f), by = y0 + h * 0.12f;
        path.reset();
        path.moveTo(bx, by);
        while (by < y0 + h * 0.62f) {
            bx += (r.nextFloat() - 0.5f) * w * 0.08f;
            by += h * (0.04f + r.nextFloat() * 0.06f);
            path.lineTo(bx, by);
        }
        line.setStyle(Paint.Style.STROKE);
        line.setColor(0x66B8C8FF);
        line.setStrokeWidth(h * 0.025f);
        c.drawPath(path, line);
        line.setColor(0xFFFFFFF0);
        line.setStrokeWidth(h * 0.007f);
        c.drawPath(path, line);
    }

    /** Scan lines, a soft vignette, a tracking band that rolls up now and then, REC and the date stamp. */
    private void camcorder(Canvas c, float x0, float y0, float w, float h, float t) {
        line.setStrokeWidth(1f);
        line.setColor(0x22000000);
        for (float y = y0; y < y0 + h; y += 4) c.drawLine(x0, y, x0 + w, y, line);
        fill.setColor(0xFF000000);
        fill.setShader(new RadialGradient(x0 + w / 2, y0 + h / 2, Math.max(w, h) * 0.75f,
                new int[] {0x00000000, 0x00000000, 0x77000000}, new float[] {0, 0.6f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(x0, y0, x0 + w, y0 + h, fill);
        fill.setShader(null);
        // Every 23 seconds a faint band of tape noise drifts up the picture for two seconds.
        float roll = t % 23f;
        if (roll < 2f) {
            float by = y0 + h * (1.1f - roll / 2f * 1.3f);
            fill.setColor(0x26FFFFFF);
            c.drawRect(x0, by, x0 + w, by + h * 0.035f, fill);
            Random r = new Random((long) (t * 30));
            fill.setColor(0x55FFFFFF);
            for (int k = 0; k < 30; k++) {
                float nx = x0 + r.nextFloat() * w, ny = by + r.nextFloat() * h * 0.035f;
                c.drawRect(nx, ny, nx + w * 0.02f * r.nextFloat(), ny + 2, fill);
            }
        }
        stamp.setTextSize(h * 0.055f);
        stamp.setColor(0xFFFFFFFF);
        stamp.setShadowLayer(3, 2, 2, 0xFF000000);
        c.drawText(label.isEmpty() ? "SKY CAM" : "CAM 1  " + label, x0 + w * 0.04f, y0 + h * 0.1f, stamp);
        if (((int) (t * 1.4f)) % 2 == 0) {
            fill.setColor(0xFFFF2A2A);
            c.drawCircle(x0 + w * 0.83f, y0 + h * 0.08f, h * 0.018f, fill);
        }
        c.drawText("REC", x0 + w * 0.86f, y0 + h * 0.1f, stamp);
        stamp.setColor(0xFFFFE15A);
        String[] lines = stampFormat.format(new Date()).toUpperCase(Locale.US).split("\n");
        c.drawText(lines[0], x0 + w * 0.04f, y0 + h * 0.86f, stamp);
        c.drawText(lines[1], x0 + w * 0.04f, y0 + h * 0.94f, stamp);
        if (!reading.isEmpty()) {
            stamp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(reading, x0 + w * 0.96f, y0 + h * 0.94f, stamp);
            stamp.setTextAlign(Paint.Align.LEFT);
        }
        stamp.clearShadowLayer();
    }

    /** Top, middle and horizon colours of the sky. */
    static int[] skyColors(Report.Sky sky, boolean day) {
        if (!day) {
            switch (sky) {
                case CLEAR: case PARTLY: return new int[] {0xFF040920, 0xFF13224E, 0xFF2A3D74};
                case STORM: return new int[] {0xFF07080C, 0xFF151922, 0xFF262B36};
                case SNOW: return new int[] {0xFF1A2032, 0xFF2C3448, 0xFF4A5470};
                default: return new int[] {0xFF0D1018, 0xFF1C212C, 0xFF2E3442};
            }
        }
        switch (sky) {
            case CLEAR: return new int[] {0xFF1F6FD0, 0xFF5FA4EA, 0xFFC4E4FF};
            case PARTLY: return new int[] {0xFF2B78D0, 0xFF6AA8E6, 0xFFC8E2F8};
            case RAIN: return new int[] {0xFF434E5C, 0xFF68727F, 0xFF98A2AE};
            case STORM: return new int[] {0xFF1C2029, 0xFF363C49, 0xFF5A6070};
            case SNOW: return new int[] {0xFF8794A6, 0xFFB4BFCC, 0xFFE4E9F0};
            case FOG: return new int[] {0xFF9AA0A8, 0xFFB8BDC3, 0xFFD8DBE0};
            default: return new int[] {0xFF6E7A8A, 0xFF9AA4B2, 0xFFCBD2DB};
        }
    }

    /** Far, middle and near ridges. */
    private static int[] ridgeColors(Report.Sky sky, boolean day, boolean warm) {
        if (!day) return new int[] {0xFF1E2840, 0xFF141B2E, 0xFF0B111D};
        if (warm) return new int[] {0xFF9A8AA6, 0xFF6E6A86, 0xFF465060};
        switch (sky) {
            case CLEAR: case PARTLY: return new int[] {0xFF8FB0D6, 0xFF5E86AE, 0xFF35587A};
            case SNOW: return new int[] {0xFFB6C2D2, 0xFF8E9DB2, 0xFF66788E};
            case FOG: return new int[] {0xFFC2C7CE, 0xFFA8AFB8, 0xFF8A939E};
            default: return new int[] {0xFF8C96A4, 0xFF68727F, 0xFF46505C};
        }
    }

    /** The underside and the lit top of a cloud. */
    private static int[] cloudColors(Report.Sky sky, boolean day, boolean golden) {
        if (!day) return sky == Report.Sky.STORM ? new int[] {0xFF101318, 0xFF1C2028}
                : new int[] {0xFF262C3A, 0xFF3C4456};
        if (golden) return new int[] {0xFFD9A08A, 0xFFFFE6C8};
        switch (sky) {
            case RAIN: return new int[] {0xFF5A6370, 0xFF7C8592};
            case STORM: return new int[] {0xFF2C313B, 0xFF454B57};
            case CLOUDY: case FOG: return new int[] {0xFFB4BBC6, 0xFFE4E8EE};
            default: return new int[] {0xFFC9D6E6, 0xFFFFFFFF};
        }
    }
}
