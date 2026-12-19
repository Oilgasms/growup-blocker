package com.growup.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * One NatureBoy picture, full screen, to look closer. OK or a double tap zooms in (1x, 2x, 3x, 4x, and
 * back); the d-pad or a finger moves around; two fingers pinch. Whatever is on screen is printed again
 * (Guide) at the screen's own pixels, so zooming in shows more of the photo's detail, not bigger dots.
 */
final class Zoom extends View {
    private static final float MAX = 4;
    private final Bitmap src;
    private final boolean drawing;                      // decided once, from the whole picture
    private final int paper;
    private final Paint plain = new Paint();               // no filtering: the dots stay crisp
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ScaleGestureDetector pinch;
    private final GestureDetector touch;
    private float z = 1, cx, cy;                           // zoom, and the photo point at the middle of the screen

    // the last print: the photo rect it shows, and when it was asked for
    private Bitmap printed;
    private RectF printedRect;
    private volatile int wanted;
    private final Object lock = new Object();
    /** One print at a time, so moving quickly never piles up big prints in memory. */
    private static final java.util.concurrent.ExecutorService PRINTER = java.util.concurrent.Executors.newSingleThreadExecutor();

    Zoom(Context c, Bitmap src, boolean diagram, int paper, int ink, android.graphics.Typeface font) {
        super(c);
        this.src = src;
        Bitmap small = Bitmap.createScaledBitmap(src, Math.max(1, src.getWidth() / 2), Math.max(1, src.getHeight() / 2), true);
        int[] all = new int[small.getWidth() * small.getHeight()];
        small.getPixels(all, 0, small.getWidth(), 0, 0, small.getWidth(), small.getHeight());
        drawing = Guide.isDrawing(all, diagram);
        this.paper = paper;
        cx = src.getWidth() / 2f;
        cy = src.getHeight() / 2f;
        setFocusable(true);
        setFocusableInTouchMode(true);
        hint.setColor(ink);
        hint.setTypeface(font);
        hint.setTextSize(11 * c.getResources().getDisplayMetrics().scaledDensity);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { zoomTo(z * d.getScaleFactor()); return true; }
        });
        touch = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                float s = scale();
                move(dx / s, dy / s);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) { step(); return true; }
        });
    }

    /** Screen pixels per photo pixel. */
    private float scale() {
        if (getWidth() == 0) return 1;
        return Math.min(getWidth() / (float) src.getWidth(), getHeight() / (float) src.getHeight()) * z;
    }

    private RectF view() {
        float s = scale(), hw = getWidth() / 2f / s, hh = getHeight() / 2f / s;
        return new RectF(cx - hw, cy - hh, cx + hw, cy + hh);
    }

    void step() { zoomTo(z >= MAX - 0.01f ? 1 : (float) Math.floor(z + 1)); }

    private void zoomTo(float nz) {
        z = Math.max(1, Math.min(MAX, nz));
        move(0, 0);
    }

    private void move(float dx, float dy) {
        cx += dx;
        cy += dy;
        RectF v = view();                                  // keep the photo on screen
        float hw = v.width() / 2, hh = v.height() / 2;
        cx = hw * 2 >= src.getWidth() ? src.getWidth() / 2f : Math.max(hw, Math.min(src.getWidth() - hw, cx));
        cy = hh * 2 >= src.getHeight() ? src.getHeight() / 2f : Math.max(hh, Math.min(src.getHeight() - hh, cy));
        invalidate();
        reprint();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { move(0, 0); }

    /** Prints what's on screen, on its own thread; a newer request makes an older one give up. */
    private void reprint() {
        if (getWidth() == 0) return;
        final int id = ++wanted;
        final RectF v = view();
        final int vw = getWidth(), vh = getHeight();
        postDelayed(() -> {
            if (id != wanted) return;                      // still moving: wait for it to settle
            PRINTER.execute(() -> {
                if (id != wanted) return;                  // moved again since: skip this one
                RectF r = new RectF(Math.max(0, v.left), Math.max(0, v.top), Math.min(src.getWidth(), v.right), Math.min(src.getHeight(), v.bottom));
                float s = vw / v.width();
                int w = Math.round(r.width() * s), h = Math.round(r.height() * s);
                // big screens print at a lower resolution, to keep memory in hand, and are shown scaled up
                float k = (float) Math.min(1, Math.sqrt(1_300_000.0 / Math.max(1, (long) w * h)));
                w = Math.max(1, Math.round(w * k));
                h = Math.max(1, Math.round(h * k));
                Bitmap crop = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(crop);
                Paint f = new Paint(Paint.FILTER_BITMAP_FLAG);
                c.drawBitmap(src, new Rect(Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom)), new Rect(0, 0, w, h), f);
                int[] px = new int[w * h];
                crop.getPixels(px, 0, w, 0, 0, w, h);
                if (id != wanted) return;
                float cell = Math.max(3.2f, Math.min(5f, vw * k / 190f));
                int[] out = Guide.print(px, w, h, drawing, cell);
                Bitmap b = Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888);
                post(() -> {
                    if (id < wanted) return;
                    synchronized (lock) { printed = b; printedRect = r; }
                    invalidate();
                });
            });
        }, 180);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(paper);
        Bitmap b;
        RectF r;
        synchronized (lock) { b = printed; r = printedRect; }
        if (b == null) return;
        RectF v = view();
        float s = scale();
        RectF dst = new RectF((r.left - v.left) * s, (r.top - v.top) * s, (r.right - v.left) * s, (r.bottom - v.top) * s);
        c.drawBitmap(b, null, dst, plain);
        String t = Math.round(z) + "×  ·  OK zooms  ·  ◂ ▴ ▾ ▸ move  ·  ▴ at the top: back";
        c.drawText(t, 8 * getResources().getDisplayMetrics().density, getHeight() - 8 * getResources().getDisplayMetrics().density, hint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        pinch.onTouchEvent(e);
        if (!pinch.isInProgress()) touch.onTouchEvent(e);
        return true;
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        float s = scale(), stepX = getWidth() / 4f / s, stepY = getHeight() / 4f / s;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: move(-stepX, 0); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: move(stepX, 0); return true;
            case KeyEvent.KEYCODE_DPAD_UP: {
                float was = cy;
                move(0, -stepY);
                if (cy != was) return true;
                return false;                              // already at the top: ▴ goes on to the back button
            }
            case KeyEvent.KEYCODE_DPAD_DOWN: move(0, stepY); return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: step(); return true;
        }
        return super.onKeyDown(code, e);
    }
}
