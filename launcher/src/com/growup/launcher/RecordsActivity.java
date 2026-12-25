package com.growup.launcher;

import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.view.ViewGroup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * RECORDS: log the music the phone can't hear. Today's spins at the top; your shelf below, last played first,
 * one press to say you put it on again; "+ a new record" for one you haven't logged (album, artist, vinyl/CD/tape).
 */
public class RecordsActivity extends ToolActivity {
    private EditText album, artist;
    private String fmt = "vinyl";
    private boolean adding, busy;

    static String status(android.content.Context c) {
        int n = Records.on(c, Records.today()).length();
        return n > 0 ? n + " today" : Records.shelf(c).length() + " on the shelf";
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        album = field("album", "album");
        artist = field("artist", "artist");
        render("new");
    }

    private EditText field(String hint, String tag) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        e.setHintTextColor(FADE);
        e.setTag(tag);
        return e;
    }

    private void render(Object focus) {
        JSONArray today = Records.on(this, Records.today()), shelf = Records.shelf(this);
        top("Records", "vinyl, CDs, tapes · into the diary with your music");
        label("TODAY");
        if (today.length() == 0) para("nothing on yet", FADE, 10);
        for (int i = 0; i < today.length(); i++) {
            final JSONObject x = today.optJSONObject(i);
            row("◉ " + x.optString("t") + (x.optString("a").isEmpty() ? "" : " · " + x.optString("a")),
                    Records.word(x.optString("f")).toLowerCase(Locale.US) + " ✕", false, v -> {
                        Records.remove(this, Records.today(), x.optString("id"));
                        toast("Taken off today");
                        render("new");
                    }, "t:" + x.optString("id"));
        }
        row(adding ? "− never mind" : "+ a new record", "", adding, v -> { adding = !adding; render(adding ? "album" : "new"); }, "new");
        if (adding) {
            add(album);
            add(artist);
            LinearLayout three = new LinearLayout(this);
            for (final String f : Records.FORMATS)
                three.addView(pill(Records.word(f), f.equals(fmt), () -> { fmt = f; render("f:" + f); }, "f:" + f));
            body.addView(three);
            button(busy ? "LOOKING FOR THE COVER…" : "PUT IT ON ▸", v -> spin(album.getText().toString(), artist.getText().toString(), fmt), "put");
        }
        if (shelf.length() > 0) {
            label("THE SHELF · PRESS TO PUT ON AGAIN");
            for (int i = 0; i < shelf.length(); i++) {
                final JSONObject s = shelf.optJSONObject(i);
                row(s.optString("t") + (s.optString("a").isEmpty() ? "" : " · " + s.optString("a")),
                        s.optInt("n") + "× · " + Records.word(s.optString("f")).toLowerCase(Locale.US), false,
                        v -> spin(s.optString("t"), s.optString("a"), s.optString("f")), "s:" + i);
            }
        }
        View f = body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
    }

    private void add(EditText e) {
        if (e.getParent() != null) ((ViewGroup) e.getParent()).removeView(e);
        body.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void spin(final String t, final String a, final String f) {
        if (busy) return;
        if (t.trim().isEmpty()) { toast("Which album?"); album.requestFocus(); return; }
        busy = true;
        render("put");
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final JSONObject r = Records.add(app, Records.today(), t, a, f);
            h.post(() -> {
                busy = false;
                if (r.has("error")) { toast(r.optString("error")); render("put"); return; }
                adding = false;
                album.setText(""); artist.setText("");
                toast("◉ " + t.trim() + " · in the diary");
                render("new");
            });
        }, "record").start();
    }
}
