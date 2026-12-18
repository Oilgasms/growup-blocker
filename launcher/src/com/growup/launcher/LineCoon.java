package com.growup.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

/**
 * The little raccoon at the start of each TODAY line, holding that line's prop: a dumbbell for the
 * workout, an open Bible, a newspaper, a red pencil for the to-do list, a hockey stick, a chequered
 * flag, popcorn for films. It sits still until the d-pad lands on its line, then acts it out for a
 * few frames (lifts, turns the page, waves the flag) and stops, so the e-ink screen isn't redrawn all
 * the time.
 */
final class LineCoon extends View implements ViewTreeObserver.OnGlobalFocusChangeListener {

    static final String TAG = "linecoon";
    private static final int FRAMES = 6;
    private static final long STEP = 380;

    private final Raccoon.Acc[] props;
    private final Paint paint = new Paint();
    private final int px, minx, miny, cols, rows;
    private int tick;                                   // 0 = resting; counts up while acting

    LineCoon(Context c, String kind) {
        super(c);
        props = props(kind);
        px = Math.max(1, Math.round(1.25f * c.getResources().getDisplayMetrics().density));
        int x0 = 0, y0 = 0, x1 = Raccoon.WALK1[0].length(), y1 = Raccoon.WALK1.length;
        if (props != null) for (Raccoon.Acc a : props) {
            int w = 0;
            for (String r : a.px) w = Math.max(w, r.length());
            x0 = Math.min(x0, a.x); y0 = Math.min(y0, a.y);
            x1 = Math.max(x1, a.x + w); y1 = Math.max(y1, a.y + a.px.length);
        }
        minx = x0; miny = y0; cols = x1 - x0; rows = y1 - y0;
        setTag(TAG);
        setFocusable(false);
        setClickable(false);
        setDuplicateParentStateEnabled(true);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension((cols + 2) * px, (rows + 2) * px);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnGlobalFocusChangeListener(this);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnGlobalFocusChangeListener(this);
        removeCallbacks(step);
        super.onDetachedFromWindow();
    }

    @Override public void onGlobalFocusChanged(View oldFocus, View newFocus) {
        if (newFocus != null && holds(newFocus)) act();
    }

    /** True when the focused view is this raccoon's line (or something it sits inside). */
    private boolean holds(View f) {
        for (ViewParent p = getParent(); p instanceof View; p = p.getParent()) if (p == f) return true;
        return false;
    }

    private final Runnable step = new Runnable() {
        public void run() {
            tick = tick + 1 >= FRAMES ? 0 : tick + 1;
            invalidate();
            if (tick != 0) postDelayed(this, STEP);
        }
    };

    void act() {
        if (!Sections.on(getContext(), "raccoon")) return;
        removeCallbacks(step);
        tick = 1;
        invalidate();
        postDelayed(step, STEP);
    }

    @Override protected void onDraw(Canvas c) {
        boolean alt = tick % 2 == 1;
        Raccoon.Acc prop = props == null ? null : props[alt ? 1 : 0];
        String[] frame = props == null && alt ? Raccoon.BLINK : Raccoon.WALK1;
        Raccoon.paint(c, paint, frame, null, prop, (1 - minx) * px, (1 - miny) * px, px, Raccoon.palette(getContext()));
    }

    // ---------------------------------------------------------------- the props, two frames each
    private static Raccoon.Acc a(int x, int y, String... rows) { return new Raccoon.Acc(x, y, rows); }

    private static final String[] BELL = {"K.........K", "KK.......KK", "KKKKKKKKKKK", "KK.......KK", "K.........K"};

    static Raccoon.Acc[] props(String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "workout": return new Raccoon.Acc[]{a(10, -4, BELL), a(10, -7, BELL)};
            case "bible": return new Raccoon.Acc[]{
                    a(16, 8, "KKKKKKKK.", "KWWWKWWWK", "KWGWKWGWK", "KWWWKWWWK", "KKKKKKKKK"),
                    a(16, 8, "KKKKKKKK.", "KWWWKKWWK", "KWGWKKGWK", "KWWWKKWWK", "KKKKKKKKK")};
            case "news": return new Raccoon.Acc[]{
                    a(15, 6, "KKKKKKKK", "KWRRRRWK", "KWWWWWWK", "KWGGWGGK", "KWGGWGGK", "KKKKKKKK"),
                    a(15, 5, "KKKKKKKK", "KWRRRRWK", "KWWWWWWK", "KWGGWGGK", "KWGGWGGK", "KKKKKKKK")};
            case "todo": return new Raccoon.Acc[]{
                    a(17, 5, "....K", "...KR", "..KW.", ".KW..", "KK..."),
                    a(18, 6, "....K", "...KR", "..KW.", ".KW..", "KK...")};
            case "hockey": return new Raccoon.Acc[]{
                    a(16, 8, "K...........", ".K..........", "..K.........", "...K........", "....K.......", ".....K......", ".....KKRRK...KK"),
                    a(16, 8, "K...........", ".K..........", "..K.........", "...K........", "....K.......", ".....K......", ".....KKRRK.KK..")};
            case "f1": return new Raccoon.Acc[]{
                    a(17, -6, "K.KWKW", "KKWKWK", "K.KWKW", "KWKWK.", "K.....", "K....."),
                    a(17, -6, "K.KWK.", "KKWKWK", "K.KWKW", "K.KWKW", "K.....", "K.....")};
            case "films": return new Raccoon.Acc[]{
                    a(16, 7, "W.W.W.", "RWRWRW", "RWRWRW", ".RWRW.", ".RWRW."),
                    a(16, 6, ".W.W.W", "RWRWRW", "RWRWRW", ".RWRW.", ".RWRW.")};
            case "mixtape": return new Raccoon.Acc[]{
                    a(15, 7, "KKKKKKK", "KWKWKWK", "KKKKKKK"), a(15, 7, "KKKKKKK", "KKWKWKK", "KKKKKKK")};
            default: return null;
        }
    }
}
