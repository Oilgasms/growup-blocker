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
    private RecordFinder find;
    private String fmt = "vinyl";
    private boolean adding, busy;

    static String status(android.content.Context c) {
        int n = Records.on(c, Records.today()).length();
        return n > 0 ? n + " today" : Records.shelf(c).length() + " on the shelf";
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        find = new RecordFinder(this, "rec", this::render);
        render("new");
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
        row(adding ? "− never mind" : "+ a new record", "", adding, v -> { adding = !adding; find.clear(); render(adding ? "rec:q" : "new"); }, "new");
        if (adding) {
            find.show(body, d);
            LinearLayout three = new LinearLayout(this);
            for (final String f : Records.FORMATS)
                three.addView(pill(Records.word(f), f.equals(fmt), () -> { fmt = f; render("f:" + f); }, "f:" + f));
            body.addView(three);
            button(busy ? "PUTTING IT ON…" : "PUT IT ON ▸", v -> {
                JSONObject ch = find.choice();
                if (ch == null) { toast("Search for the album first"); find.q.requestFocus(); return; }
                spin(ch.optString("t"), ch.optString("a"), fmt, ch.optString("img"));
            }, "put");
        }
        if (shelf.length() > 0) {
            label("THE SHELF · PRESS TO PUT ON AGAIN");
            for (int i = 0; i < shelf.length(); i++) {
                final JSONObject s = shelf.optJSONObject(i);
                row(s.optString("t") + (s.optString("a").isEmpty() ? "" : " · " + s.optString("a")),
                        s.optInt("n") + "× · " + Records.word(s.optString("f")).toLowerCase(Locale.US), false,
                        v -> spin(s.optString("t"), s.optString("a"), s.optString("f"), s.optString("img")), "s:" + i);
            }
        }
        View f = body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
    }

    private void spin(final String t, final String a, final String f, final String img) {
        if (busy) return;
        if (t.trim().isEmpty()) { toast("Which album?"); return; }
        busy = true;
        render("put");
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final JSONObject r = Records.add(app, Records.today(), t, a, f, img);
            h.post(() -> {
                busy = false;
                if (r.has("error")) { toast(r.optString("error")); render("put"); return; }
                find.clear();                                        // stays open: put on another
                toast("◉ " + t.trim() + " · in the diary");
                render(adding ? "rec:q" : "new");
            });
        }, "record").start();
    }
}
