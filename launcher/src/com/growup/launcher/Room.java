package com.growup.launcher;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One room of the overworld: fixed coordinates, fixed neighbours, one job. A room prints itself onto one
 * screen of paper (no scrolling) from what's already on the phone, so walking the map is checking your world.
 * OK on a line goes deeper; holding OK on the room refreshes it (or deletes the thing you made, on lines that say so).
 */
abstract class Room {
    final String name, shortName, job;
    final int x, y;                      // (0,0) is HOME; x east, y south

    Room(String name, String shortName, String job, int x, int y) {
        this.name = name;
        this.shortName = shortName;
        this.job = job;
        this.x = x;
        this.y = y;
    }

    /** Print the room. Everything comes from the phone or the last saved copy: never wait on the network here. */
    abstract void draw(Ink k);

    /** A few characters for the atlas square: "-18°", "2", "▶". Empty for none. */
    String badge(Context c) { return ""; }

    /** The same, for rooms that need the launcher's counts. */
    String badge(World w) { return badge(w.getContext()); }

    /** Reprint every minute (it prints the time itself). */
    boolean ticks() { return false; }

    /** You stepped in: fetch what's stale (then w.redraw()), or do nothing. */
    void enter(World w) {}

    /** OK held on the room: refresh its live readout. False: nothing to refresh here. */
    boolean refresh(World w) { return false; }

    // ================================================================ the print kit
    static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF, LINE = 0xFFC8C8C8;
    static final int RED = MiniMap.ROUTE_RED, BLUE = MiniMap.PIN_BLUE;

    /** What a room prints with: receipt type, rules, leader lines, little charts. */
    static final class Ink {
        final Context c;
        final World w;
        final World.Host host;
        final LinearLayout body;
        final float d;

        Ink(World w, LinearLayout body) {
            this.w = w;
            this.c = w.getContext();
            this.host = w.host;
            this.body = body;
            this.d = c.getResources().getDisplayMetrics().density;
        }

        TextView text(CharSequence s, float sp, int color, boolean bold) {
            TextView t = make(s, sp, color, bold);
            body.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return t;
        }

        TextView make(CharSequence s, float sp, int color, boolean bold) {
            TextView t = new TextView(c);
            t.setTypeface(bold ? Fonts.monoBold(c) : Fonts.mono(c));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setTextColor(color);
            t.setText(s);
            t.setIncludeFontPadding(false);
            return t;
        }

        /** Small print, grey. */
        TextView small(CharSequence s) {
            TextView t = text(s, 9, FADE, false);
            t.setLineSpacing(0, 1.15f);
            t.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
            return t;
        }

        /** "WEATHER ─ ─ ─ ─": a section label and a dashed rule to the edge. */
        void label(String s) {
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, (int) (9 * d), 0, (int) (4 * d));
            TextView t = make(s, 8.5f, INK, true);
            t.setLetterSpacing(0.25f);
            r.addView(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (4 * d), 1f);
            lp.leftMargin = (int) (8 * d);
            r.addView(new Rule(c, true), lp);
            body.addView(r);
        }

        /** "left ......... right": a line you can pick; OK runs ok, holding OK runs hold (if any). */
        LinearLayout line(CharSequence left, CharSequence right, Runnable ok, Runnable hold, String tag) {
            return line(left, right, ok, hold, tag, INK, 11.5f);
        }

        LinearLayout line(CharSequence left, CharSequence right, final Runnable ok, final Runnable hold, String tag, int rightColor, float sp) {
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.BOTTOM);
            r.setPadding((int) (4 * d), (int) (5 * d), (int) (4 * d), (int) (5 * d));
            TextView a = make(left, sp, INK, false);
            a.setSingleLine(true);
            a.setEllipsize(TextUtils.TruncateAt.END);
            TextView b = make(right == null ? "" : right, sp, rightColor, false);
            b.setSingleLine(true);
            r.addView(a, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (2 * d), 1f);
            lp.leftMargin = (int) (6 * d);
            lp.rightMargin = (int) (6 * d);
            lp.bottomMargin = (int) (3 * d);
            r.addView(new Rule(c, false), lp);
            r.addView(b);
            // a long label gives way before the right-hand readout does
            ((LinearLayout.LayoutParams) a.getLayoutParams()).weight = 0;
            a.setMaxWidth((int) (c.getResources().getDisplayMetrics().widthPixels * 0.62f));
            pickable(r, ok, hold, tag, a, b);
            body.addView(r);
            return r;
        }

        /** Make any view a line you can pick: black when picked, its words white. */
        <T extends View> T pickable(T v, final Runnable ok, final Runnable hold, String tag, TextView... words) {
            if (ok == null && hold == null) return v;
            v.setFocusable(true);
            v.setClickable(true);
            v.setTag(tag);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(INK));
            bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(INK));
            bg.addState(new int[]{}, new ColorDrawable(0));
            v.setBackground(bg);
            for (TextView t : words) {
                int was = t.getCurrentTextColor();
                t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                        new int[]{PAPER, PAPER, was}));
                t.setDuplicateParentStateEnabled(true);
            }
            if (ok != null) v.setOnClickListener(x -> ok.run());
            final Runnable held = hold != null ? hold : w::refresh;      // hold OK: reprint the room
            v.setOnLongClickListener(x -> { held.run(); return true; });
            return v;
        }

        void add(View v) { body.addView(v); }

        /** Put one of the launcher's own live sections here. False if it has none. */
        boolean borrow(String what) {
            View v = host.borrow(what);
            if (v == null) return false;
            body.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return true;
        }

        void add(View v, int heightDp) {
            body.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (heightDp * d)));
        }

        void gap(int dp) { body.addView(new View(c), new LinearLayout.LayoutParams(1, (int) (dp * d))); }

        /** Push what follows to the bottom of the room. */
        void spring() { body.addView(new View(c), new LinearLayout.LayoutParams(1, 0, 1f)); }

        /** A rubber stamp: a red box of capitals, set a little crooked. */
        TextView stamp(String s) {
            TextView t = make(s, 8.5f, RED, true);
            t.setLetterSpacing(0.15f);
            GradientDrawable g = new GradientDrawable();
            g.setStroke((int) (1.5f * d), RED);
            g.setCornerRadius(2 * d);
            t.setBackground(g);
            t.setPadding((int) (5 * d), (int) (2 * d), (int) (5 * d), (int) (2 * d));
            t.setRotation(-6);
            return t;
        }

        /** A row of things side by side, equal widths. */
        LinearLayout across() {
            LinearLayout r = new LinearLayout(c);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setBaselineAligned(false);
            body.addView(r, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return r;
        }

        static void cell(LinearLayout row, View v) {
            row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    // ================================================================ small printed things
    /** A rule: dashed (section) or dotted (leader). */
    static final class Rule extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean dashed;

        Rule(Context c, boolean dashed) {
            super(c);
            this.dashed = dashed;
            float d = c.getResources().getDisplayMetrics().density;
            p.setColor(dashed ? INK : FADE);
            p.setStrokeWidth(dashed ? 1.2f * d : 1.2f * d);
            p.setPathEffect(new DashPathEffect(dashed ? new float[]{5 * d, 3 * d} : new float[]{1.2f * d, 2.8f * d}, 0));
        }

        @Override protected void onDraw(Canvas c) {
            float y = getHeight() / 2f;
            c.drawLine(0, y, getWidth(), y, p);
        }
    }

    /** Bars, oldest left; the last one solid, the rest stippled, so "now" stands out. */
    static final class Bars extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] v;
        private final float d;
        private final String[] under;

        Bars(Context c, float[] values, String[] under) {
            super(c);
            v = values == null ? new float[0] : values;
            this.under = under;
            d = c.getResources().getDisplayMetrics().density;
        }

        @Override protected void onDraw(Canvas c) {
            if (v.length == 0) return;
            float max = 0;
            for (float x : v) max = Math.max(max, x);
            float labelH = under == null ? 0 : 10 * d;
            float h = getHeight() - labelH - 1, w = getWidth() / (float) v.length, gap = Math.max(1, w * 0.18f);
            p.setColor(INK);
            p.setStrokeWidth(1);
            c.drawLine(0, h, getWidth(), h, p);
            for (int i = 0; i < v.length; i++) {
                float top = max <= 0 ? h : h - (h - 2 * d) * v[i] / max;
                float l = i * w + gap / 2, r = (i + 1) * w - gap / 2;
                if (v[i] <= 0) continue;
                if (i == v.length - 1) { p.setStyle(Paint.Style.FILL); c.drawRect(l, top, r, h, p); continue; }
                for (float y = h - 1.5f * d; y > top; y -= 2.6f * d)               // stipple: rows of dots
                    for (float x = l + 1.2f * d; x < r; x += 2.6f * d) c.drawCircle(x, y, 0.75f * d, p);
                p.setStyle(Paint.Style.STROKE);
                c.drawRect(l, top, r, h, p);
                p.setStyle(Paint.Style.FILL);
            }
            if (under != null) {
                p.setTextSize(7.5f * d);
                p.setColor(FADE);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Fonts.mono(getContext()));
                for (int i = 0; i < under.length && i < v.length; i++)
                    if (under[i] != null) c.drawText(under[i], (i + 0.5f) * w, getHeight() - 1, p);
            }
        }
    }

    /** A line through points: a sparkline, last point marked. */
    static final class Spark extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] v;
        private final float d;

        Spark(Context c, float[] values) {
            super(c);
            v = values == null ? new float[0] : values;
            d = c.getResources().getDisplayMetrics().density;
            p.setColor(INK);
            p.setStrokeWidth(1.4f * d);
            p.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onDraw(Canvas c) {
            if (v.length < 2) return;
            float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (float x : v) { lo = Math.min(lo, x); hi = Math.max(hi, x); }
            float span = hi - lo <= 0 ? 1 : hi - lo, pad = 3 * d, h = getHeight() - 2 * pad, w = getWidth() - 2 * pad;
            android.graphics.Path path = new android.graphics.Path();
            float lx = 0, ly = 0;
            for (int i = 0; i < v.length; i++) {
                lx = pad + w * i / (v.length - 1);
                ly = pad + h - h * (v[i] - lo) / span;
                if (i == 0) path.moveTo(lx, ly); else path.lineTo(lx, ly);
            }
            p.setStyle(Paint.Style.STROKE);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(lx, ly, 2.4f * d, p);
        }
    }
}
