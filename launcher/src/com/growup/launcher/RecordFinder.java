package com.growup.launcher;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;


/**
 * Finding a record to log: type a bit of the album or the artist ("blue joni"), and matches come up, your shelf
 * first, then the iTunes catalogue, with the year. Press one and it's picked, cover and all. Nothing fits? Type the
 * album and artist yourself.
 */
final class RecordFinder {
    interface Host { void redraw(Object focus); }

    final EditText q, album, artist;
    JSONArray results = new JSONArray();
    JSONObject picked;                                       // {t, a, img, f?} once chosen
    boolean manual, looking;
    private String asked = "";
    private final ToolActivity a;
    private final Host host;
    private final String tag;
    private final Runnable later = this::search;

    RecordFinder(ToolActivity a, String tag, Host host) {
        this.a = a;
        this.tag = tag;
        this.host = host;
        q = field("search: album or artist", tag + ":q");
        album = field("album", tag + ":album");
        artist = field("artist", tag + ":artist");
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            public void onTextChanged(CharSequence s, int st, int b, int c) {}
            public void afterTextChanged(Editable e) {
                a.h.removeCallbacks(later);
                a.h.postDelayed(later, 450);                 // once you pause typing
            }
        });
    }

    private EditText field(String hint, String t) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Fonts.mono(a));
        e.setTextColor(ToolActivity.INK);
        e.setHintTextColor(ToolActivity.FADE);
        e.setTag(t);
        return e;
    }

    void clear() {
        a.h.removeCallbacks(later);
        q.setText(""); album.setText(""); artist.setText("");
        results = new JSONArray(); picked = null; manual = false; looking = false; asked = "";
    }

    private void search() {
        final String s = q.getText().toString().trim();
        if (s.equals(asked)) return;
        asked = s;
        if (s.length() < 2) { results = new JSONArray(); looking = false; host.redraw(tag + ":q"); return; }
        looking = true;
        host.redraw(tag + ":q");
        final Context app = a.getApplicationContext();
        new Thread(() -> {
            final JSONArray r = Records.search(app, s);
            a.h.post(() -> {
                if (!s.equals(asked) || a.isFinishing()) return;     // typed on since
                results = r;
                looking = false;
                host.redraw(tag + ":q");
            });
        }, "record-search").start();
    }

    /** The finder, onto the page: the box, the matches, or what's picked. */
    void show(LinearLayout body, float d) {
        if (picked != null) {
            a.row("● " + picked.optString("t") + (picked.optString("a").isEmpty() ? "" : " · " + picked.optString("a")), "change", true,
                    v -> { picked = null; host.redraw(tag + ":q"); }, tag + ":picked");
            return;
        }
        if (manual) {
            add(body, album, d);
            add(body, artist, d);
            a.row("search instead", "", false, v -> { manual = false; host.redraw(tag + ":q"); }, tag + ":search");
            return;
        }
        add(body, q, d);
        if (looking) a.para("looking…", ToolActivity.FADE, 9);
        else if (asked.length() >= 2 && results.length() == 0) a.para("nothing found · type it in yourself below", ToolActivity.FADE, 9);
        for (int i = 0; i < results.length(); i++) {
            final JSONObject r = results.optJSONObject(i);
            String right = r.optBoolean("shelf") ? "on your shelf" : r.optString("y");
            a.row("○ " + r.optString("t") + " · " + r.optString("a"), right, false, v -> { picked = r; host.redraw(tag + ":picked"); }, tag + ":r" + i);
        }
        a.row("type album and artist yourself", "", false, v -> {
            manual = true;
            if (album.getText().length() == 0) album.setText(q.getText().toString().trim());
            host.redraw(tag + ":album");
        }, tag + ":manual");
    }

    private static void add(LinearLayout body, EditText e, float d) {
        if (e.getParent() != null) ((ViewGroup) e.getParent()).removeView(e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (int) (18 * d);
        body.addView(e, lp);
    }

    /** {t, a, img} to log, or null if nothing's chosen or typed. */
    JSONObject choice() {
        try {
            if (picked != null) return new JSONObject().put("t", picked.optString("t")).put("a", picked.optString("a")).put("img", picked.optString("img"))
                    .put("f", picked.optString("f"));
            String t = (manual ? album : q).getText().toString().trim();
            if (t.isEmpty()) return null;
            return new JSONObject().put("t", t).put("a", manual ? artist.getText().toString().trim() : "").put("img", "");
        } catch (Exception e) { return null; }
    }
}
