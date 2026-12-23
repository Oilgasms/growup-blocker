package com.growup.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Short texts you send a lot ("On my way"), one press away when typing with a d-pad or gloves.
 * Picking one puts it in the reply line; you still press send, so a slip doesn't send anything.
 * The list is edited on the computer page (LISTS).
 */
final class QuickReplies {
    private QuickReplies() {}

    static final int MAX = 10, LONGEST = 160;
    private static final String[] START = {"On my way", "Call you in a bit", "Sounds good", "Running late, sorry",
            "Can't talk now, I'll text you after", "Thanks!"};

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("quick_replies", Context.MODE_PRIVATE); }

    static List<String> all(Context c) {
        List<String> out = new ArrayList<>();
        String raw = p(c).getString("list", null);
        if (raw == null) { for (String s : START) out.add(s); return out; }
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) {}
        return out;
    }

    /** Null when it's saved, else why not. */
    static String set(Context c, List<String> l) {
        JSONArray a = new JSONArray();
        for (String s : l) {
            s = s.replaceAll("\\s+", " ").trim();
            if (s.isEmpty()) continue;
            if (s.length() > LONGEST) return "Keep each one under " + LONGEST + " characters.";
            a.put(s);
        }
        if (a.length() > MAX) return "Ten at most.";
        p(c).edit().putString("list", a.toString()).apply();
        return null;
    }

    interface Picked { void picked(String text); }

    /** The list as a small sheet: ▲▼ to choose, OK to put it in the reply line. */
    static void pick(Activity a, Picked then) {
        final Dialog dlg = new Dialog(a);
        Contrast.watch(dlg.getWindow());
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        float d = a.getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.WHITE);
        col.setPadding((int) (20 * d), (int) (16 * d), (int) (20 * d), (int) (16 * d));
        TextView hd = new TextView(a);
        hd.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        hd.setTypeface(Fonts.mono(a));
        hd.setLetterSpacing(0.3f);
        hd.setTextColor(Color.BLACK);
        hd.setText("QUICK REPLY  ·  OK PUTS IT IN, THEN SEND");
        col.addView(hd);
        View first = null;
        for (final String s : all(a)) {
            TextView t = new TextView(a);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setTypeface(Fonts.mono(a));
            t.setText(s);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight((int) (44 * d));
            t.setPadding((int) (8 * d), (int) (6 * d), (int) (8 * d), (int) (6 * d));
            t.setFocusable(true);
            t.setClickable(true);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(Color.BLACK));
            bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(Color.BLACK));
            bg.addState(new int[]{}, new ColorDrawable(Color.WHITE));
            t.setBackground(bg);
            t.setTextColor(new android.content.res.ColorStateList(
                    new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                    new int[]{Color.WHITE, Color.WHITE, Color.BLACK}));
            t.setOnClickListener(v -> { dlg.dismiss(); then.picked(s); });
            col.addView(t);
            if (first == null) first = t;
        }
        if (first == null) {
            TextView none = new TextView(a);
            none.setTypeface(Fonts.mono(a));
            none.setTextColor(Color.BLACK);
            none.setText("None yet: add some on the computer page, LISTS.");
            col.addView(none);
        }
        dlg.setContentView(col);
        dlg.show();
        if (first != null) first.requestFocus();
    }
}
