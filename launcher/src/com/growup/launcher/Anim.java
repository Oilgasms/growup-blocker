package com.growup.launcher;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

/**
 * Little printer animations, made for e-ink: a few clean steps rather than a smooth slide, so
 * nothing smears. Pictures print in top to bottom like the head passing over the paper, lines of
 * a card come out one after another, and sheets feed up like paper. All off with the "anim" setting.
 */
final class Anim {
    private Anim() {}

    private static boolean on(View v) {
        return Sections.on(v.getContext(), "anim");
    }

    /** t → t rounded up to the next of n steps: movement in a few jumps. */
    static TimeInterpolator steps(final int n) {
        return new TimeInterpolator() {
            public float getInterpolation(float t) { return (float) Math.ceil(t * n) / n; }
        };
    }

    /** Run once the view has a size. */
    private static void sized(final View v, final Runnable r) {
        if (v.getWidth() > 0 && v.getHeight() > 0) { r.run(); return; }
        v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View x, int l, int t, int rr, int b, int ol, int ot, int or, int ob) {
                if (x.getWidth() <= 0 || x.getHeight() <= 0) return;
                x.removeOnLayoutChangeListener(this);
                r.run();
            }
        });
    }

    /** A picture printing: revealed top to bottom in bands, like the print head going down the page. */
    static void printIn(final View v) {
        if (v == null || !on(v)) return;
        v.setClipBounds(new Rect(0, 0, 0, 0));
        sized(v, new Runnable() {
            public void run() {
                final int w = v.getWidth(), h = v.getHeight();
                final int bands = 8;
                ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
                a.setDuration(480);
                a.setInterpolator(steps(bands));
                a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(ValueAnimator x) {
                        float f = (Float) x.getAnimatedValue();
                        v.setClipBounds(f >= 1f ? null : new Rect(0, 0, w, Math.round(h * f)));
                    }
                });
                a.addListener(new android.animation.AnimatorListenerAdapter() {
                    public void onAnimationEnd(android.animation.Animator x) { v.setClipBounds(null); }
                    public void onAnimationCancel(android.animation.Animator x) { v.setClipBounds(null); }
                });
                a.start();
            }
        });
    }

    /** A card coming out of the printer: its lines appear one after another; pictures print in. */
    static void lines(ViewGroup box, int from) {
        if (box == null || !on(box)) return;
        int k = 0;
        for (int i = from; i < box.getChildCount(); i++) {
            final View c = box.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;
            if (c instanceof ImageView) {
                final View pic = c;
                c.setClipBounds(new Rect(0, 0, 0, 0));
                c.postDelayed(new Runnable() { public void run() { printIn(pic); } }, k * 45L);
            } else {
                c.setAlpha(0f);
                c.animate().alpha(1f).setStartDelay(k * 45L).setDuration(1).start();   // a line at a time, no fade
            }
            k++;
            if (k > 40) break;                                         // a long card: the rest at once
        }
    }

    /** A sheet feeding up from the bottom, like paper out of the slot: a short rise in four steps. */
    static void feedIn(final View v) {
        if (v == null || !on(v)) return;
        sized(v, new Runnable() {
            public void run() {
                v.setTranslationY(v.getHeight() * 0.18f);
                v.animate().translationY(0f).setDuration(220).setInterpolator(steps(4)).start();
            }
        });
    }

    /** A key pressed on an old typewriter: down a touch, back up, in three steps. */
    static void press(View v) {
        if (v == null || !on(v)) return;
        v.setScaleX(0.93f); v.setScaleY(0.93f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(steps(3)).start();
    }

    /**
     * A rubber stamp: "LOGGED" and the day, inked at a tilt across the page with a thunk, held a moment, then
     * lifted; `then` runs after. With animations off, `then` runs at once and there's no stamp.
     */
    static void stamp(android.app.Activity a, String day, final Runnable then) {
        View root = a.getWindow().getDecorView();
        if (!on(root) || !(root instanceof android.widget.FrameLayout)) { then.run(); return; }
        final android.widget.FrameLayout frame = (android.widget.FrameLayout) root;
        float d = a.getResources().getDisplayMetrics().density;
        android.widget.TextView t = new android.widget.TextView(a);
        android.text.SpannableString s = new android.text.SpannableString("LOGGED\n" + day);
        s.setSpan(new android.text.style.RelativeSizeSpan(0.36f), 7, s.length(), 0);
        t.setText(s);
        t.setGravity(android.view.Gravity.CENTER);
        t.setTextColor(0xE0111111);
        t.setTextSize(34);
        t.setLetterSpacing(0.22f);
        t.setTypeface(Fonts.monoBold(a));
        android.graphics.drawable.GradientDrawable outer = new android.graphics.drawable.GradientDrawable(), inner = new android.graphics.drawable.GradientDrawable();
        outer.setStroke((int) (2.5f * d), 0xE0111111); outer.setColor(0xF2FFFFFF);   // paper under the ink: legible on a small screen
        inner.setStroke((int) (1.2f * d), 0xE0111111); inner.setColor(0x00000000);
        android.graphics.drawable.LayerDrawable ring = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{outer, inner});
        int g = (int) (4 * d);
        ring.setLayerInset(1, g, g, g, g);
        t.setBackground(ring);
        t.setPadding((int) (22 * d), (int) (10 * d), (int) (22 * d), (int) (8 * d));
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER);
        frame.addView(t, lp);
        t.setRotation(-16f); t.setScaleX(2.2f); t.setScaleY(2.2f); t.setAlpha(0f);
        final android.widget.TextView st = t;
        t.animate().rotation(-9f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).setInterpolator(steps(4))
                .withEndAction(new Runnable() {
                    public void run() {
                        st.postDelayed(new Runnable() {
                            public void run() { frame.removeView(st); then.run(); }
                        }, 620);
                    }
                }).start();
    }
}
