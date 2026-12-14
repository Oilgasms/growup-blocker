package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewTreeObserver;

/**
 * A tiny 8-bit raccoon that walks to whatever the d-pad has selected and sits beside it.
 * It walks (two frames, a little hop) only while moving, then sits still and blinks now and
 * then, so an e-ink screen isn't redrawing all the time. Hidden while you use touch.
 */
final class Raccoon extends View implements ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalFocusChangeListener, ViewTreeObserver.OnTouchModeChangeListener {

    // K ink, G grey fur, L light fur, W white (mask brows, muzzle).
    private static final String[] WALK1 = {
            "............K...K....",
            "...........KGK.KGK...",
            "..........KGGGGGGGK..",
            "..........KWWGGGWWK..",
            "..........KKWKKKWKKK.",
            "..........KGKKGKKWWWK",
            "...........KGGGGWWWK.",
            "..KK.......KKGGGGKK..",
            ".KGGK.....KGGGGGGK...",
            "KKKKKK..KKGGGGGGGGK..",
            "KGGGGKKKGGGGGGGGGGK..",
            "KKKKKKGGGGGGGGGGGLK..",
            ".KGGKGGGGGGGGGGGLLK..",
            "..KKKKGGGGGGGGGGKK...",
            ".....KGK....KGK......",
            ".....KK.....KK.......",
    };
    private static final String[] WALK2 = {
            "............K...K....",
            "...........KGK.KGK...",
            "..........KGGGGGGGK..",
            "..........KWWGGGWWK..",
            "..........KKWKKKWKKK.",
            "..........KGKKGKKWWWK",
            "...........KGGGGWWWK.",
            "..KK.......KKGGGGKK..",
            ".KGGK.....KGGGGGGK...",
            "KKKKKK..KKGGGGGGGGK..",
            "KGGGGKKKGGGGGGGGGGK..",
            "KKKKKKGGGGGGGGGGGLK..",
            ".KGGKGGGGGGGGGGGLLK..",
            "..KKKKGGGGGGGGGGKK...",
            "......KGK..KGK.......",
            "......KK...KK........",
    };
    private static final String[] BLINK = {
            "............K...K....",
            "...........KGK.KGK...",
            "..........KGGGGGGGK..",
            "..........KWWGGGWWK..",
            "..........KKKKKKKKKK.",
            "..........KGKKGKKWWWK",
            "...........KGGGGWWWK.",
            "..KK.......KKGGGGKK..",
            ".KGGK.....KGGGGGGK...",
            "KKKKKK..KKGGGGGGGGK..",
            "KGGGGKKKGGGGGGGGGGK..",
            "KKKKKKGGGGGGGGGGGLK..",
            ".KGGKGGGGGGGGGGGLLK..",
            "..KKKKGGGGGGGGGGKK...",
            ".....KGK....KGK......",
            ".....KK.....KK.......",
    };

    private final Activity act;
    private final Paint paint = new Paint();
    private final int px, w, h;
    private final float density;
    private float x = Float.NaN, y;
    private int step;
    private long lastStep;
    private boolean blinking, shown;
    private final int[] tmp = new int[2], me = new int[2];

    Raccoon(Activity a) {
        super(a);
        act = a;
        density = a.getResources().getDisplayMetrics().density;
        px = Math.max(1, Math.round(1.15f * density));
        w = WALK1[0].length() * px;
        h = WALK1.length * px;
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
        scheduleBlink();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ViewTreeObserver o = getViewTreeObserver();
        o.addOnPreDrawListener(this);
        o.addOnGlobalFocusChangeListener(this);
        o.addOnTouchModeChangeListener(this);
    }

    @Override protected void onDetachedFromWindow() {
        ViewTreeObserver o = getViewTreeObserver();
        o.removeOnPreDrawListener(this);
        o.removeOnGlobalFocusChangeListener(this);
        o.removeOnTouchModeChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override public void onGlobalFocusChanged(View oldFocus, View newFocus) { invalidate(); }
    @Override public void onTouchModeChanged(boolean touch) { invalidate(); }

    /** Where it should sit: just left of the selected thing, vertically centred on it. */
    private boolean target(float[] out) {
        if (isInTouchMode() || !Sections.on(getContext(), "raccoon")) return false;
        View f = act.getCurrentFocus();
        if (f == null || f == this || !f.isShown()) return false;
        f.getLocationInWindow(tmp);
        getLocationInWindow(me);
        float tx = tmp[0] - me[0] - w + 4 * density,      // tucks 4dp into the highlight
                ty = tmp[1] - me[1] + (f.getHeight() - h) / 2f;
        if (tx < 0) tx = 0;
        if (ty < -h || ty > getHeight()) return false;     // scrolled out of sight
        out[0] = tx;
        out[1] = ty;
        return true;
    }

    private final float[] t = new float[2];

    @Override public boolean onPreDraw() {
        boolean want = target(t);
        if (want != shown) { shown = want; invalidate(); }
        if (shown && (Float.isNaN(x) || Math.abs(t[0] - x) > 0.5f || Math.abs(t[1] - y) > 0.5f)) invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (!shown || !target(t)) { x = Float.NaN; return; }
        if (Float.isNaN(x)) { x = -w; y = t[1]; }           // first time: walk in from the edge
        float dx = t[0] - x, dy = t[1] - y;
        boolean moving = Math.abs(dx) > 0.5f || Math.abs(dy) > 0.5f;
        String[] frame = WALK1;
        float hop = 0;
        if (moving) {
            x += dx * 0.22f + Math.signum(dx) * Math.min(Math.abs(dx), px * 0.6f);
            y += dy * 0.22f + Math.signum(dy) * Math.min(Math.abs(dy), px * 0.6f);
            long now = System.currentTimeMillis();
            if (now - lastStep > 110) { step++; lastStep = now; }
            if (step % 2 == 1) { frame = WALK2; hop = -px; }
            postInvalidateOnAnimation();
        } else {
            x = t[0];
            y = t[1];
            if (blinking) frame = BLINK;
        }
        draw(c, frame, Math.round(x), Math.round(y + hop));
    }

    private void draw(Canvas c, String[] f, int ox, int oy) {
        // white outline first, so it reads on the black selection too
        paint.setColor(0xFFFFFFFF);
        for (int r = -1; r <= f.length; r++) {
            for (int col = -1; col <= f[0].length(); col++) {
                if (solid(f, r, col)) continue;
                if (solid(f, r - 1, col) || solid(f, r + 1, col) || solid(f, r, col - 1) || solid(f, r, col + 1))
                    c.drawRect(ox + col * px, oy + r * px, ox + (col + 1) * px, oy + (r + 1) * px, paint);
            }
        }
        for (int r = 0; r < f.length; r++) {
            String row = f[r];
            for (int col = 0; col < row.length(); col++) {
                int color;
                switch (row.charAt(col)) {
                    case 'K': color = 0xFF111111; break;
                    case 'G': color = 0xFF8A8A8A; break;
                    case 'L': color = 0xFFD2D2D2; break;
                    case 'W': color = 0xFFFFFFFF; break;
                    default: continue;
                }
                paint.setColor(color);
                c.drawRect(ox + col * px, oy + r * px, ox + (col + 1) * px, oy + (r + 1) * px, paint);
            }
        }
    }

    private static boolean solid(String[] f, int r, int col) {
        return r >= 0 && r < f.length && col >= 0 && col < f[r].length() && f[r].charAt(col) != '.';
    }

    /** Blink for a moment every few seconds (only redraws itself, and only while shown). */
    private void scheduleBlink() {
        postDelayed(new Runnable() {
            public void run() {
                if (shown) {
                    blinking = true;
                    invalidate();
                    postDelayed(new Runnable() {
                        public void run() { blinking = false; invalidate(); }
                    }, 160);
                }
                scheduleBlink();
            }
        }, 3500 + (long) (Math.random() * 3000));
    }
}
