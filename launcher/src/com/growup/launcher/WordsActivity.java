package com.growup.launcher;

import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** SAVED WORDS: what you kept from look ups. OK on one reads it back; from there it can be let go. */
public class WordsActivity extends ToolActivity {
    private String open;                     // the word being read, or null for the list

    @Override protected void onCreate(Bundle b) { super.onCreate(b); list(null); }

    @Override public void onBackPressed() {
        if (open != null) { String w = open; open = null; list("w:" + w); }
        else super.onBackPressed();
    }

    private void list(String focus) {
        JSONArray l = Words.all(this);
        top("Saved words", l.length() == 0 ? "none yet" : l.length() + (l.length() == 1 ? " word" : " words"));
        if (l.length() == 0) {
            para("Look a word up (the ? line on the apps page), then pick ☆ save word on the answer.", FADE, 11);
            return;
        }
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            final String w = o.optString("w");
            row(w, day(o.optLong("at")) + " ▸", false, v -> read(w), "w:" + w);
            Ask.Answer a = Ask.Answer.decode(o.optString("a"));
            String g = a == null ? "" : Words.gist(a);
            if (!g.isEmpty()) para(g.length() > 90 ? g.substring(0, 88) + "…" : g, FADE, 10).setPadding(0, 0, 0, (int) (6 * d));
        }
        if (focus != null && body.findViewWithTag(focus) != null) body.findViewWithTag(focus).requestFocus();
    }

    private void read(String w) {
        JSONArray l = Words.all(this);
        Ask.Answer a = null;
        long at = 0;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (o.optString("w").equalsIgnoreCase(w)) { a = Ask.Answer.decode(o.optString("a")); at = o.optLong("at"); }
        }
        if (a == null) { list(null); return; }
        open = w;
        top(w, "saved " + day(at));
        String ph = a.title.length() > w.length() ? a.title.substring(w.length()).trim() : "";
        if (!ph.isEmpty()) para(ph, FADE, 11);
        for (String line : a.lines) {
            if (line.isEmpty() || line.equals("@") || line.startsWith("%")) continue;
            String t = line.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
            if (t.startsWith("#")) label(t.substring(1));
            else if (t.startsWith("~")) para(t.substring(1), FADE, 10);
            else if (t.startsWith("+")) continue;
            else if (t.startsWith("=")) {
                int bar = t.indexOf('|');
                row(bar > 1 ? t.substring(1, bar).toLowerCase(Locale.US) : "", bar >= 0 ? t.substring(bar + 1) : t.substring(1), false, null, null);
            } else if (t.startsWith(">")) para("· " + t.substring(1), INK, 11.5f);
            else para(t, INK, 12);
        }
        // the full opening of the article, when it was folded behind "more"
        for (String line : a.lines) if (line.startsWith("+")) { label("MORE"); para(line.substring(1), INK, 11.5f); break; }
        label("");
        row("let it go", "remove ▸", false, v -> {
            Words.remove(this, w);
            open = null;
            toast("Removed " + w);
            list(null);
        }, "remove");
        row("back to the list", "◂", false, v -> onBackPressed(), "list");
        if (body.findViewWithTag("list") != null) body.findViewWithTag("list").requestFocus();
    }

    private static String day(long t) {
        return t == 0 ? "" : new SimpleDateFormat("d MMM", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }
}
