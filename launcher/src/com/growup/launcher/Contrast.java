package com.growup.launcher;

import android.app.Activity;
import android.app.Application;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the selected line readable everywhere. When the d-pad lands on a line it turns black (or grey, red,
 * blue...); any words in it that would then be too close to that colour to read (black on black, grey on
 * black) are switched to white or black until the selection moves on. One safety net for every screen and
 * sheet, however each one colours its own lines.
 */
final class Contrast {
    private Contrast() {}

    private static boolean registered;

    /** For this activity now, and every one after it. */
    static void install(Activity a) {
        if (!registered) {
            registered = true;
            a.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                public void onActivityCreated(Activity x, Bundle b) { watch(x.getWindow()); }
                public void onActivityStarted(Activity x) {}
                public void onActivityResumed(Activity x) {}
                public void onActivityPaused(Activity x) {}
                public void onActivityStopped(Activity x) {}
                public void onActivitySaveInstanceState(Activity x, Bundle b) {}
                public void onActivityDestroyed(Activity x) {}
            });
        }
        watch(a.getWindow());
    }

    /** Any window: an activity's, or a sheet's (a dialog has its own). */
    static void watch(Window w) {
        if (w == null) return;
        final View root = w.getDecorView();
        if (root.getTag(R_KEY) != null) return;
        root.setTag(R_KEY, Boolean.TRUE);
        Keys.wrap(w);                                              // and the keypad's side keys, in every window too
        final Fixed fixed = new Fixed();
        root.getViewTreeObserver().addOnGlobalFocusChangeListener(new ViewTreeObserver.OnGlobalFocusChangeListener() {
            public void onGlobalFocusChanged(View was, final View now) {
                fixed.restore();
                if (now == null) return;
                // after the line has taken on its focused colours
                now.post(new Runnable() { public void run() { if (now.isFocused()) fixed.fix(now); } });
            }
        });
    }

    /** A tag key of our own (any id that's in no layout: the launcher has no XML layouts). */
    private static final int R_KEY = 0x7f0f_c0de;

    /** The words changed for the line that's selected, so they go back when it isn't. */
    private static final class Fixed {
        final List<TextView> views = new ArrayList<>();
        final List<ColorStateList> was = new ArrayList<>();

        void fix(View line) {
            restore();
            int bg = background(line);
            if (bg == 0) return;                                   // no fill: nothing to clash with
            float b = lum(bg);
            int good = b < 0.5f ? Color.WHITE : 0xFF111111;
            fix(line, b, good);
        }

        private void fix(View v, float b, int good) {
            if (v instanceof TextView && v.getVisibility() == View.VISIBLE) {
                TextView t = (TextView) v;
                if (Math.abs(lum(t.getCurrentTextColor()) - b) < 0.45f) {
                    views.add(t);
                    was.add(t.getTextColors());
                    t.setTextColor(good);
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) fix(g.getChildAt(i), b, good);
            }
        }

        void restore() {
            for (int i = 0; i < views.size(); i++) views.get(i).setTextColor(was.get(i));
            views.clear();
            was.clear();
        }
    }

    /** The solid colour a selected line is showing, or 0. */
    private static int background(View v) {
        Drawable d = v.getBackground();
        if (d == null) return 0;
        Drawable cur = d.getCurrent();
        if (cur instanceof ColorDrawable) {
            int c = ((ColorDrawable) cur).getColor();
            return Color.alpha(c) < 200 ? 0 : c;
        }
        if (cur instanceof GradientDrawable && android.os.Build.VERSION.SDK_INT >= 24) {
            ColorStateList cl = ((GradientDrawable) cur).getColor();
            if (cl == null) return 0;
            int c = cl.getColorForState(v.getDrawableState(), cl.getDefaultColor());
            return Color.alpha(c) < 200 ? 0 : c;
        }
        return 0;
    }

    private static float lum(int c) {
        return (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f;
    }
}
