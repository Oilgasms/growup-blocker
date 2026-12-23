package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * The reading list: books you want to read, are reading, and have read. Each keeps its look-up card (so the
 * synopsis reads back with no signal), the page you're on, and your own stars when you finish.
 * Fields: t title, a author, s want|reading|done, p page, n pages, at added, st started, fin finished,
 * r your stars (0 = none), c the card, who who suggested it.
 */
final class Books {
    private Books() {}

    static final String WANT = "want", READING = "reading", DONE = "done";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("books", Context.MODE_PRIVATE); }

    static synchronized JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static synchronized void put(Context c, JSONArray l) { prefs(c).edit().putString("list", l.toString()).apply(); }

    static String key(String title) { return title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); }

    static synchronized JSONObject find(Context c, String title) {
        JSONArray l = all(c);
        String k = key(title);
        for (int i = 0; i < l.length(); i++) if (k.equals(key(l.optJSONObject(i).optString("t")))) return l.optJSONObject(i);
        return null;
    }

    /** Changes one book (by title) and saves the list. */
    static synchronized void update(Context c, String title, JSONObject changes) {
        try {
            JSONArray l = all(c);
            String k = key(title);
            for (int i = 0; i < l.length(); i++) {
                JSONObject o = l.getJSONObject(i);
                if (!k.equals(key(o.optString("t")))) continue;
                java.util.Iterator<String> it = changes.keys();
                while (it.hasNext()) { String f = it.next(); o.put(f, changes.get(f)); }
            }
            put(c, l);
        } catch (Exception ignored) {}
    }

    static synchronized void remove(Context c, String title) {
        JSONArray l = all(c), out = new JSONArray();
        String k = key(title);
        for (int i = 0; i < l.length(); i++) if (!k.equals(key(l.optJSONObject(i).optString("t")))) out.put(l.opt(i));
        put(c, out);
    }

    /** Adds a book to read (or refreshes its card if it's already on the list). */
    static synchronized void add(Context c, String title, String author, int pages, Ask.Answer card) {
        try {
            JSONObject o = find(c, title);
            if (o != null) {
                JSONObject ch = new JSONObject();
                if (card != null) ch.put("c", card.encode());
                if (pages > 0 && o.optInt("n") == 0) ch.put("n", pages);
                if (!author.isEmpty() && o.optString("a").isEmpty()) ch.put("a", author);
                update(c, title, ch);
                return;
            }
            JSONArray l = all(c);
            o = new JSONObject().put("t", title).put("a", author).put("s", WANT).put("p", 0).put("n", pages)
                    .put("at", System.currentTimeMillis()).put("r", 0);
            if (card != null) o.put("c", card.encode());
            JSONArray out = new JSONArray().put(o);
            for (int i = 0; i < l.length(); i++) out.put(l.get(i));
            put(c, out);
        } catch (Exception ignored) {}
    }

    /** From a BOOK look-up card: the title, the first author and the page count. */
    static synchronized void addCard(Context c, Ask.Answer a) {
        String author = "";
        int pages = 0;
        for (String l : a.lines) {
            if (l.startsWith("=AUTHOR") && author.isEmpty()) {
                String v = l.substring(l.indexOf('|') + 1);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\{([^}|]*)").matcher(v);
                author = m.find() ? m.group(1) : v;
            }
            if (l.startsWith("=PAGES|")) try { pages = Integer.parseInt(l.substring(7).trim()); } catch (Exception ignored) {}
        }
        add(c, a.title, author, pages, a);
    }

    static boolean isBook(Ask.Answer a) { return a != null && ("BOOK".equals(a.kind) || "BOOK SERIES".equals(a.kind)); }

    /** For the TOOLS row: "The Road · p.120 of 287", else how many are waiting. */
    static String status(Context c) {
        JSONArray l = all(c);
        int want = 0;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (READING.equals(o.optString("s"))) {
                String t = o.optString("t");
                if (t.length() > 18) t = t.substring(0, 17) + "…";
                return t + (o.optInt("p") > 0 ? " · p." + o.optInt("p") : "");
            }
            if (WANT.equals(o.optString("s"))) want++;
        }
        return want > 0 ? want + " to read" : "look up a book ▸";
    }
}
