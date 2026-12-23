package com.growup.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * A progress bar printed the way a cheap newspaper prints a tint: the done part is a close grid of dots,
 * what's left is a single dotted line, and a short upright mark shows where you are. Black only,
 * so e-ink shows it crisply without grey.
 */
final class Stipple extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private float f;

    Stipple(Context c, float fraction) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        p.setColor(0xFF000000);
        p.setStyle(Paint.Style.FILL);
        set(fraction);
    }

    void set(float fraction) {
        f = Float.isNaN(fraction) ? 0 : Math.max(0, Math.min(1, fraction));
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (12 * d));
    }

    @Override protected void onDraw(Canvas c) {
        float step = 2.6f * d, r = 0.75f * d, h = getHeight();
        float top = 1.5f * d, bottom = h - 1.5f * d, mid = h / 2f;
        float end = getWidth() * f;
        int row = 0;
        for (float y = top + r; y <= bottom - r + 0.01f; y += step, row++)          // offset rows: a halftone, not a grid
            for (float x = r + (row % 2 == 1 ? step / 2 : 0); x <= end - r; x += step) c.drawCircle(x, y, r, p);
        for (float x = Math.max(end + 3 * d, r); x <= getWidth() - r; x += 3.5f * d) c.drawCircle(x, mid, r * 0.9f, p);
        if (f > 0 && f < 1) c.drawRect(end, 0, end + 1.5f * d, h, p);                 // where you are
    }
}
