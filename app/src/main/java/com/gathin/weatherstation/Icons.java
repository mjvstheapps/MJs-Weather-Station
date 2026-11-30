package com.gathin.weatherstation;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** The little forecast pictures: a sun, a moon, clouds, rain, snow, a bolt, fog, drawn in bright 1994 colours. */
final class Icons {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    Icons() {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Draws an icon filling a square of side {@code s} centred on (cx, cy). */
    void draw(Canvas c, Report.Sky sky, boolean day, float cx, float cy, float s, float t) {
        float u = s / 100f;
        switch (sky) {
            case CLEAR:
                if (day) sun(c, cx, cy, 30 * u, t); else moon(c, cx, cy, 28 * u);
                break;
            case PARTLY:
                if (day) sun(c, cx - 14 * u, cy - 14 * u, 22 * u, t); else moon(c, cx - 14 * u, cy - 14 * u, 20 * u);
                cloud(c, cx + 8 * u, cy + 12 * u, 22 * u, 0xFFFFFFFF);
                break;
            case CLOUDY:
                cloud(c, cx - 10 * u, cy - 6 * u, 18 * u, 0xFFB8C2D0);
                cloud(c, cx + 6 * u, cy + 8 * u, 24 * u, 0xFFFFFFFF);
                break;
            case RAIN:
                cloud(c, cx, cy - 12 * u, 24 * u, 0xFFC9D1DC);
                drops(c, cx, cy + 22 * u, u, 0xFF4FB3FF, t);
                break;
            case STORM:
                cloud(c, cx, cy - 14 * u, 24 * u, 0xFF8B95A5);
                bolt(c, cx, cy + 8 * u, u);
                break;
            case SNOW:
                cloud(c, cx, cy - 12 * u, 24 * u, 0xFFE8EDF3);
                flakes(c, cx, cy + 24 * u, u);
                break;
            case FOG:
                stroke.setColor(0xFFE0E4EA);
                stroke.setStrokeWidth(7 * u);
                for (int k = 0; k < 4; k++) {
                    float y = cy - 24 * u + k * 16 * u;
                    float off = (k % 2 == 0 ? 1 : -1) * 6 * u;
                    c.drawLine(cx - 34 * u + off, y, cx + 34 * u + off, y, stroke);
                }
                break;
        }
    }

    private void sun(Canvas c, float cx, float cy, float r, float t) {
        stroke.setColor(0xFFFFC233);
        stroke.setStrokeWidth(r * 0.22f);
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + t * 0.3;
            c.drawLine(cx + (float) Math.cos(a) * r * 1.3f, cy + (float) Math.sin(a) * r * 1.3f,
                    cx + (float) Math.cos(a) * r * 1.75f, cy + (float) Math.sin(a) * r * 1.75f, stroke);
        }
        fill.setColor(0xFFFFD633);
        c.drawCircle(cx, cy, r, fill);
        fill.setColor(0xFFFFB000);
        c.drawCircle(cx + r * 0.15f, cy + r * 0.15f, r * 0.7f, fill);
    }

    private void moon(Canvas c, float cx, float cy, float r) {
        fill.setColor(0xFFF2F0D8);
        path.reset();
        path.addCircle(cx, cy, r, Path.Direction.CW);
        Path cut = new Path();
        cut.addCircle(cx + r * 0.55f, cy - r * 0.3f, r * 0.85f, Path.Direction.CW);
        path.op(cut, Path.Op.DIFFERENCE);
        c.drawPath(path, fill);
    }

    private void cloud(Canvas c, float cx, float cy, float s, int color) {
        fill.setColor(0x55000000);
        cloudShape(c, cx + s * 0.12f, cy + s * 0.12f, s);
        fill.setColor(color);
        cloudShape(c, cx, cy, s);
    }

    private void cloudShape(Canvas c, float cx, float cy, float s) {
        c.drawCircle(cx - s * 0.7f, cy + s * 0.15f, s * 0.6f, fill);
        c.drawCircle(cx, cy - s * 0.2f, s * 0.85f, fill);
        c.drawCircle(cx + s * 0.8f, cy + s * 0.2f, s * 0.6f, fill);
        c.drawRoundRect(cx - s * 1.3f, cy + s * 0.05f, cx + s * 1.4f, cy + s * 0.8f, s * 0.4f, s * 0.4f, fill);
    }

    private void drops(Canvas c, float cx, float cy, float u, int color, float t) {
        stroke.setColor(color);
        stroke.setStrokeWidth(5 * u);
        for (int k = -1; k <= 1; k++) {
            float fall = ((t * 30 + k * 7) % 12) * u;
            float x = cx + k * 16 * u;
            c.drawLine(x, cy - 6 * u + fall, x - 4 * u, cy + 6 * u + fall, stroke);
        }
    }

    private void flakes(Canvas c, float cx, float cy, float u) {
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeWidth(3.5f * u);
        for (int k = -1; k <= 1; k++) {
            float x = cx + k * 18 * u, y = cy + (k == 0 ? 6 : 0) * u, r = 7 * u;
            for (int a = 0; a < 3; a++) {
                double ang = a * Math.PI / 3;
                float dx = (float) Math.cos(ang) * r, dy = (float) Math.sin(ang) * r;
                c.drawLine(x - dx, y - dy, x + dx, y + dy, stroke);
            }
        }
    }

    private void bolt(Canvas c, float cx, float cy, float u) {
        fill.setColor(0xFFFFE14D);
        path.reset();
        path.moveTo(cx + 4 * u, cy - 14 * u);
        path.lineTo(cx - 12 * u, cy + 8 * u);
        path.lineTo(cx - 1 * u, cy + 8 * u);
        path.lineTo(cx - 6 * u, cy + 30 * u);
        path.lineTo(cx + 14 * u, cy + 2 * u);
        path.lineTo(cx + 2 * u, cy + 2 * u);
        path.lineTo(cx + 9 * u, cy - 14 * u);
        path.close();
        c.drawPath(path, fill);
    }
}
