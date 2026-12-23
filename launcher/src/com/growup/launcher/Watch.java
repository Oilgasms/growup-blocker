package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * The watchlist: films, shows and podcasts people tell you about. Each remembers who told you, a note, where
 * you're up to (for shows and podcasts), your stars when you're done, and its look-up card when there is one.
 * Fields: t title, k film|tv|podcast|other, who, note, s want|on|done, at added, st started, fin finished,
 * up where you're up to ("S2 E4", "ep 112"), r your stars, c the card.
 */
final class Watch {
    private Watch() {}

    static final String WANT = "want", ON = "on", DONE = "done";
    static final String[] KINDS = {"film", "tv", "podcast", "other"};

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("watch", Context.MODE_PRIVATE); }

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

    /** Adds something to watch (or fills in what's missing if it's already there). */
    static synchronized void add(Context c, String title, String kind, String who, String note, Ask.Answer card) {
        try {
            JSONObject o = find(c, title);
            if (o != null) {
                JSONObject ch = new JSONObject();
                if (card != null) ch.put("c", card.encode());
                if (!who.isEmpty()) ch.put("who", o.optString("who").isEmpty() || o.optString("who").contains(who) ? who
                        : o.optString("who") + ", " + who);
                if (!note.isEmpty()) ch.put("note", note);
                update(c, title, ch);
                return;
            }
            JSONArray l = all(c);
            o = new JSONObject().put("t", title).put("k", kind).put("who", who).put("note", note).put("s", WANT)
                    .put("at", System.currentTimeMillis()).put("r", 0);
            if (card != null) o.put("c", card.encode());
            JSONArray out = new JSONArray().put(o);
            for (int i = 0; i < l.length(); i++) out.put(l.get(i));
            put(c, out);
        } catch (Exception ignored) {}
    }

    static boolean isWatchable(Ask.Answer a) { return a != null && ("FILM".equals(a.kind) || "TV".equals(a.kind)); }

    static String kindOf(Ask.Answer a) { return a != null && "TV".equals(a.kind) ? "tv" : "film"; }

    static boolean listens(JSONObject o) { return "podcast".equals(o.optString("k")); }

    static String word(String kind) {
        switch (kind) {
            case "tv": return "show";
            case "podcast": return "podcast";
            case "film": return "film";
            default: return "something";
        }
    }

    /** For the TOOLS row: what you're in the middle of, else how many are waiting. */
    static String status(Context c) {
        JSONArray l = all(c);
        int want = 0;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (ON.equals(o.optString("s"))) {
                String t = o.optString("t");
                if (t.length() > 18) t = t.substring(0, 17) + "…";
                return t + (o.optString("up").isEmpty() ? "" : " · " + o.optString("up"));
            }
            if (WANT.equals(o.optString("s"))) want++;
        }
        return want > 0 ? want + " waiting" : "add a film or show ▸";
    }
}
