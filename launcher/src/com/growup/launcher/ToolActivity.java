package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The shared receipt look for the TOOLS (Bible, Passes, Memo, Chess, Tuner): ← BACK, a big title, a
 * small line under it, a heavy rule, then rows with dotted leaders. Everything works with the d-pad.
 */
abstract class ToolActivity extends Activity {
    static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF, LINE = 0xFFC8C8C8;
    static final int RED = INK;                          // the launcher prints black and white (DESIGN.md §2)

    protected final Handler h = new Handler(Looper.getMainLooper());
    protected LinearLayout body;
    protected ScrollView scroll;
    protected float d;
    private TextView subView;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setVerticalScrollBarEnabled(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        body.setPadding(p, (int) (12 * d), p, (int) (28 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_ESCAPE) { onBackPressed(); return true; }
        return super.onKeyUp(code, e);
    }

    /** Clears the page and prints ← BACK, the title and the line under it. */
    protected void top(String title, String sub) {
        body.removeAllViews();
        TextView back = text(9.5f, FADE, false);
        back.setLetterSpacing(0.2f);
        back.setText("← BACK");
        back.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onBackPressed(); } });
        body.addView(dpad(back, "back"), wrap());
        TextView t = text(26, INK, false);
        t.setTypeface(Fonts.display(this));
        t.setText(title);
        body.addView(t);
        subView = text(9.5f, FADE, false);
        subView.setText(sub);
        subView.setPadding(0, (int) (2 * d), 0, 0);
        body.addView(subView);
        View rule = new View(this);
        rule.setBackgroundColor(INK);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, (int) (2 * d)));
        rl.setMargins(0, (int) (6 * d), 0, (int) (8 * d));
        body.addView(rule, rl);
    }

    protected void sub(String s) { if (subView != null) subView.setText(s); }

    /** "MEMOS - - - - -" */
    protected void label(String s) {
        TextView t = text(9, INK, true);
        t.setLetterSpacing(0.15f);
        t.setText(s);
        t.setPadding(0, (int) (14 * d), 0, (int) (2 * d));
        body.addView(t);
        body.addView(new Dashes(this, d), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (5 * d)));
    }

    /** "label ......... right", one press. */
    protected LinearLayout row(String left, String right, boolean bold, View.OnClickListener click, Object tag) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int v = (int) (7 * d);
        r.setPadding(0, v, 0, v);
        TextView l = text(12.5f, INK, bold);
        l.setText(left);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(l, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, (int) (4 * d), 1f);
        lead.setMargins((int) (6 * d), (int) (4 * d), (int) (6 * d), 0);
        r.addView(new Dots(this, d), lead);
        TextView rt = text(9.5f, FADE, false);
        rt.setText(right == null ? "" : right);
        r.addView(rt);
        if (click != null) {
            r.setOnClickListener(click);
            dpad(r, tag);
        }
        body.addView(r);
        return r;
    }

    protected TextView para(String s, int colour, float sp) {
        TextView t = text(sp, colour, false);
        t.setText(s);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        body.addView(t);
        return t;
    }

    /** A black full-width button. */
    protected TextView button(String s, View.OnClickListener click, Object tag) {
        TextView go = text(13, PAPER, true);
        go.setGravity(Gravity.CENTER);
        go.setText(s);
        go.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        go.setFocusable(true);
        go.setTag(tag);
        StateListDrawable bg = new StateListDrawable();
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setColor(PAPER);
        ring.setStroke(Math.max(2, (int) (2 * d)), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, ring);
        bg.addState(new int[]{android.R.attr.state_pressed}, ring);
        bg.addState(new int[]{}, new ColorDrawable(INK));
        go.setBackground(bg);
        go.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{INK, INK, PAPER}));
        go.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (12 * d);
        body.addView(go, lp);
        return go;
    }

    /** A small box button, in a row of equals; filled when it's the answer. */
    protected TextView pill(String s, boolean on, final Runnable pick, String tag) {
        TextView t = text(11, on ? PAPER : INK, on);
        t.setText(s);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setColor(on ? INK : PAPER);
        ring.setStroke(Math.max(1, (int) (1.5f * d)), INK);
        android.graphics.drawable.GradientDrawable sel = new android.graphics.drawable.GradientDrawable();
        sel.setColor(on ? PAPER : INK);
        sel.setStroke(Math.max(2, (int) (3 * d)), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, sel);
        bg.addState(new int[]{android.R.attr.state_pressed}, sel);
        bg.addState(new int[]{}, ring);
        t.setBackground(bg);
        t.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{on ? INK : PAPER, on ? INK : PAPER, on ? PAPER : INK}));
        t.setFocusable(true);
        t.setTag(tag);
        t.setOnClickListener(v -> pick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins((int) (3 * d), (int) (2 * d), (int) (3 * d), (int) (6 * d));
        t.setLayoutParams(lp);
        return t;
    }

    protected TextView text(float sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(bold ? Fonts.monoBold(this) : Fonts.mono(this));
        return t;
    }

    protected LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    protected void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show(); }

    /** Selected = filled black, text turns white. */
    <T extends View> T dpadPublic(T v, Object tag) { return dpad(v, tag); }

    protected <T extends View> T dpad(T v, Object tag) {
        v.setFocusable(true);
        if (tag != null) v.setTag(tag);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(INK));
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(INK));
        bg.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(bg);
        int p = (int) (6 * d);
        v.setPadding(Math.max(p, v.getPaddingLeft()), v.getPaddingTop(), Math.max(p, v.getPaddingRight()), v.getPaddingBottom());
        recolor(v);
        return v;
    }

    private void recolor(View v) {
        if (v instanceof TextView) {
            int c = ((TextView) v).getCurrentTextColor();
            ((TextView) v).setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                    new int[]{PAPER, PAPER, c}));
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                g.getChildAt(i).setDuplicateParentStateEnabled(true);
                recolor(g.getChildAt(i));
            }
        }
    }

    static final class Dots extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        Dots(Context c, float d) { super(c); this.d = d; p.setColor(FADE); setDuplicateParentStateEnabled(true); }
        @Override protected void onDraw(Canvas c) {
            p.setColor(isFocused() || isPressed() || (getParent() instanceof View && ((View) getParent()).isFocused()) ? PAPER : FADE);
            for (float x = 0; x < getWidth(); x += 4 * d) c.drawCircle(x + d, getHeight() - d, 0.8f * d, p);
        }
        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
    }

    static final class Dashes extends View {
        private final Paint p = new Paint();
        private final float d;
        Dashes(Context c, float d) { super(c); this.d = d; p.setColor(INK); }
        @Override protected void onDraw(Canvas c) {
            for (float x = 0; x < getWidth(); x += 6 * d) c.drawRect(x, getHeight() / 2f, Math.min(x + 3 * d, getWidth()), getHeight() / 2f + d, p);
        }
    }
}
