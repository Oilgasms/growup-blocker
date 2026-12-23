package com.growup.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.Calendar;

/**
 * The almanac's horizon: midnight to midnight across the width, a solid horizon, today's sun as a dotted arc
 * (flat and low in December, tall in June at this latitude), a dot where the sun is now, and tonight's moon.
 * Worked out on the phone; black and white only.
 */
final class SunArc extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), dots = new Paint(Paint.ANTI_ALIAS_FLAG),
            txt = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    SunArc(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(1.6f * d);
        ink.setColor(0xFF000000);
        dots.set(ink);
        dots.setStrokeWidth(1.4f * d);
        dots.setPathEffect(new DashPathEffect(new float[]{1.2f * d, 3f * d}, 0));
        dots.setStrokeCap(Paint.Cap.ROUND);
        txt.setColor(0xFF000000);
        txt.setTextSize(8 * d);
        txt.setTypeface(Typeface.MONOSPACE);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF000000);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (64 * d));
    }

    /** Hours after local midnight. */
    private static double hourOf(Calendar c) {
        return c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0;
    }

    @Override protected void onDraw(Canvas c) {
        Calendar now = Calendar.getInstance();
        double lat = Config.LATITUDE, lon = Config.LONGITUDE;
        double len = Daylight.seconds(now, lat) / 3600.0;                          // hours of daylight
        double offset = now.getTimeZone().getOffset(now.getTimeInMillis()) / 3600000.0;
        double noon = 12 - lon / 15 + offset;                                       // local solar noon, near enough
        double rise = noon - len / 2, set = noon + len / 2;
        // the sun's height at noon: 90° − latitude + declination; declination from the day of the year
        double dec = 23.44 * Math.sin(Math.toRadians(360.0 / 365 * (now.get(Calendar.DAY_OF_YEAR) - 81)));
        double top = Math.max(1, 90 - lat + dec);                                   // degrees

        float moonW = 34 * d, padX = 6 * d;
        float w = getWidth() - moonW - 2 * padX, x0 = padX;
        float horizon = 42 * d, room = 34 * d;                                       // 60° fills the room
        float peak = (float) Math.min(room, room * top / 60.0);

        c.drawLine(x0, horizon, x0 + w, horizon, ink);
        for (int hr = 0; hr <= 24; hr += 6) {                                        // ticks at 0 6 12 18 24
            float tx = x0 + w * hr / 24f;
            c.drawLine(tx, horizon, tx, horizon + 3 * d, ink);
        }
        if (len > 0.05 && len < 23.95) {
            Path p = new Path();
            for (int i = 0; i <= 60; i++) {
                double t = rise + (set - rise) * i / 60.0;
                float x = x0 + (float) (w * t / 24), y = horizon - peak * (float) Math.sin(Math.PI * i / 60.0);
                if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
            }
            c.drawPath(p, dots);
            txt.setTextAlign(Paint.Align.CENTER);
            c.drawText(clock(rise), x0 + (float) (w * rise / 24), horizon + 13 * d, txt);
            c.drawText(clock(set), x0 + (float) (w * set / 24), horizon + 13 * d, txt);
        }
        double h = hourOf(now);
        float sx = x0 + (float) (w * h / 24);
        if (h > rise && h < set) {                                                   // up: a solid sun on the arc
            float sy = horizon - peak * (float) Math.sin(Math.PI * (h - rise) / (set - rise));
            c.drawCircle(sx, sy, 4.2f * d, fill);
        } else {                                                                     // down: an open circle below
            c.drawCircle(sx, horizon + 6 * d, 3.2f * d, ink);
        }
        drawMoon(c, getWidth() - padX - moonW / 2, horizon - 14 * d, 11 * d);
    }

    /** The moon as tonight: outline, dark part filled. */
    private void drawMoon(Canvas c, float cx, float cy, float r) {
        double phase = Moon.age() / 29.530588853;                                    // 0 new · 0.5 full
        c.drawCircle(cx, cy, r, ink);
        RectF box = new RectF(cx - r, cy - r, cx + r, cy + r);
        float k = (float) Math.cos(2 * Math.PI * phase);                             // 1 new … −1 full
        RectF ell = new RectF(cx - r * Math.abs(k), cy - r, cx + r * Math.abs(k), cy + r);
        Path dark = new Path();
        boolean waxing = phase < 0.5;
        // the dark half-disc on the unlit side, then the terminator back across
        dark.arcTo(box, 90, waxing ? 180 : -180);                                    // waxing: dark on the left
        dark.arcTo(ell, 270, (waxing ? 1 : -1) * (k > 0 ? 180 : -180));
        dark.close();
        c.drawPath(dark, fill);
    }

    private static String clock(double h) {
        h = ((h % 24) + 24) % 24;
        int m = (int) Math.round(h * 60);
        return String.format(java.util.Locale.US, "%d:%02d", (m / 60) % 24, m % 60);
    }
}
