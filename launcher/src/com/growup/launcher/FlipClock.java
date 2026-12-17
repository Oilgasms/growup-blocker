package com.growup.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A split-flap clock: each digit on its own black card with a hinge across the middle. When a digit
 * changes, the top half of the old card folds down over the new one, then the new bottom half drops
 * into place. On e-ink it moves in a few clean steps (all off with the "anim" setting).
 */
class FlipClock extends View {
    private final float d;
    private final float maxCard;
    private String shown = "", from = "";
    private float progress = 1f;
    private ValueAnimator anim;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), digit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final java.util.Map<Character, Bitmap> cards = new java.util.HashMap<>();
    private int cardW, cardH;

    static final int INK = 0xFF111111, PAPER = 0xFFFFFFFF;

    FlipClock(Context c, float maxCardDp) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        maxCard = maxCardDp * d;
        ink.setColor(INK);
        digit.setColor(PAPER);
        digit.setTypeface(Fonts.display(c));
        digit.setTextAlign(Paint.Align.CENTER);
    }

    /** "6:47" or "06:47:12": digits flip, colons stay put. */
    void setTime(String t) {
        if (t.equals(shown)) return;
        boolean animate = !shown.isEmpty() && shown.length() == t.length() && Sections.on(getContext(), "anim");
        from = shown.length() == t.length() ? shown : t;
        shown = t;
        if (anim != null) anim.cancel();
        if (!animate) { progress = 1f; requestLayout(); invalidate(); return; }
        progress = 0f;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(560);
        anim.setInterpolator(Anim.steps(6));                       // six clean frames: no e-ink smear
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) { progress = (float) a.getAnimatedValue(); invalidate(); }
        });
        anim.start();
    }

    private float units(String s) {                                // a card is 1, a colon 0.32, a gap 0.08
        float u = 0;
        for (int i = 0; i < s.length(); i++) u += (s.charAt(i) == ':' ? 0.32f : 1f) + (i > 0 ? 0.08f : 0);
        return u;
    }

    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        float u = Math.max(1, units(shown.isEmpty() ? "00:00" : shown));
        float cw = Math.min(w / u, maxCard * 0.66f);
        int nw = Math.round(cw), nh = Math.round(cw / 0.66f);
        if (nw != cardW || nh != cardH) { cardW = nw; cardH = nh; cards.clear(); }
        setMeasuredDimension(w, cardH);
    }

    private Bitmap card(char ch) {
        Bitmap b = cards.get(ch);
        if (b != null) return b;
        b = Bitmap.createBitmap(Math.max(1, cardW), Math.max(1, cardH), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float r = Math.min(cardW, cardH) * 0.09f;
        c.drawRoundRect(new RectF(0, 0, cardW, cardH), r, r, ink);
        digit.setTextSize(cardH * 0.80f);
        android.graphics.Rect r0 = new android.graphics.Rect();
        digit.getTextBounds("0", 0, 1, r0);                       // centre on the digit itself, not the font's line
        float base = cardH / 2f - r0.exactCenterY();
        c.drawText(String.valueOf(ch), cardW / 2f, base, digit);
        Paint cut = new Paint();
        cut.setColor(PAPER);
        float gap = Math.max(1.5f * d, cardH * 0.018f);
        c.drawRect(0, cardH / 2f - gap / 2f, cardW, cardH / 2f + gap / 2f, cut);   // the hinge
        float pin = cardW * 0.035f;                                                // the little hinge pins
        c.drawRect(0, cardH / 2f - pin, pin * 0.9f, cardH / 2f + pin, cut);
        c.drawRect(cardW - pin * 0.9f, cardH / 2f - pin, cardW, cardH / 2f + pin, cut);
        cards.put(ch, b);
        return b;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (shown.isEmpty() || cardW <= 0) return;
        float total = units(shown) * cardW;
        float x = (getWidth() - total) / 2f, mid = cardH / 2f;
        for (int i = 0; i < shown.length(); i++) {
            if (i > 0) x += 0.08f * cardW;
            char now = shown.charAt(i), was = i < from.length() ? from.charAt(i) : now;
            if (now == ':') {                                       // two printed dots
                float cx = x + 0.16f * cardW, rr = cardW * 0.075f;
                c.drawCircle(cx, cardH * 0.34f, rr, ink);
                c.drawCircle(cx, cardH * 0.66f, rr, ink);
                x += 0.32f * cardW;
                continue;
            }
            Bitmap nb = card(now);
            if (was == now || progress >= 1f) { c.drawBitmap(nb, x, 0, img); x += cardW; continue; }
            Bitmap ob = card(was);
            // top: the new top waits behind; the old top folds down to the hinge
            c.save();
            c.clipRect(x, 0, x + cardW, mid);
            c.drawBitmap(nb, x, 0, img);
            if (progress < 0.5f) {
                c.scale(1f, 1f - progress * 2f, 0, mid);
                c.drawBitmap(ob, x, 0, img);
            }
            c.restore();
            // bottom: the old bottom stays until the new one drops over it
            c.save();
            c.clipRect(x, mid, x + cardW, cardH);
            c.drawBitmap(ob, x, 0, img);
            if (progress >= 0.5f) {
                c.scale(1f, (progress - 0.5f) * 2f, 0, mid);
                c.drawBitmap(nb, x, 0, img);
            }
            c.restore();
            x += cardW;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (anim != null) anim.cancel();
    }
}
