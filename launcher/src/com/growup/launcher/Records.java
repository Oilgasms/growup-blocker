package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Records you put on: vinyl, CDs, tapes, the music the phone can't hear. Each play is a day's entry {id, t (album),
 * a (artist), f (vinyl|cd|tape), img}; your shelf is every record you've logged, last played first, so the next
 * time is one press. The cover is looked up once on iTunes and kept with the record. Shown in the DIARY with the
 * songs, in the check-in, and on the phone's RECORDS page.
 */
final class Records {
    private Records() {}

    static final String[] FORMATS = {"vinyl", "cd", "tape"};

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("diary", Context.MODE_PRIVATE); }

    static synchronized JSONObject all(Context c) {
        try { return new JSONObject(p(c).getString("spins", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static JSONArray on(Context c, String d) {
        JSONArray a = all(c).optJSONArray(d);
        return a == null ? new JSONArray() : a;
    }

    static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    private static String key(String t, String a) { return (t + "|" + a).toLowerCase(Locale.US).replaceAll("\\s+", " ").trim(); }

    /** Every record you've logged, last played first: {t, a, f, img, n (plays), last}. */
    static synchronized JSONArray shelf(Context c) {
        JSONObject all = all(c);
        java.util.List<String> days = new java.util.ArrayList<>();
        for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) days.add(it.next());
        java.util.Collections.sort(days, java.util.Collections.reverseOrder());
        Map<String, JSONObject> out = new LinkedHashMap<>();
        try {
            for (String d : days) {
                JSONArray a = all.optJSONArray(d);
                for (int i = a.length() - 1; i >= 0; i--) {
                    JSONObject x = a.getJSONObject(i);
                    String k = key(x.optString("t"), x.optString("a"));
                    JSONObject s = out.get(k);
                    if (s == null) out.put(k, s = new JSONObject().put("t", x.optString("t")).put("a", x.optString("a"))
                            .put("f", x.optString("f")).put("img", x.optString("img")).put("n", 0).put("last", d));
                    s.put("n", s.optInt("n") + 1);
                }
            }
        } catch (Exception ignored) {}
        JSONArray r = new JSONArray();
        for (JSONObject s : out.values()) r.put(s);
        return r;
    }

    /** Played it on day d. The cover comes from the shelf, else iTunes (network: not the UI thread). */
    static JSONObject add(Context c, String d, String t, String a, String f) {
        t = t == null ? "" : t.trim();
        a = a == null ? "" : a.trim();
        if (t.isEmpty()) return Desk.err("Which record?");
        if (!d.matches("\\d{4}-\\d{2}-\\d{2}")) d = today();
        boolean ok = false;
        for (String x : FORMATS) ok |= x.equals(f);
        String img = "";
        JSONArray sh = shelf(c);
        for (int i = 0; i < sh.length(); i++) {
            JSONObject s = sh.optJSONObject(i);
            boolean same = a.isEmpty() ? key(s.optString("t"), "").equals(key(t, "")) : key(s.optString("t"), s.optString("a")).equals(key(t, a));
            if (same) {
                img = s.optString("img");
                if (!ok) f = s.optString("f");
                if (a.isEmpty()) a = s.optString("a");
                t = s.optString("t");                                   // as it's written on the shelf
                break;
            }
        }
        if (!ok && f.isEmpty()) f = "vinyl";
        if (img.isEmpty()) img = cover(t, a);
        try {
            JSONObject x = new JSONObject().put("id", Long.toString(System.currentTimeMillis(), 36)).put("t", t).put("a", a).put("f", f).put("img", img);
            synchronized (Records.class) {
                JSONObject all = all(c);
                JSONArray day = all.optJSONArray(d);
                if (day == null) all.put(d, day = new JSONArray());
                day.put(x);
                p(c).edit().putString("spins", all.toString()).apply();
            }
            return Desk.ok().put("spin", x).put("d", d);
        } catch (Exception e) { return Desk.err("Couldn't keep that."); }
    }

    static synchronized JSONObject remove(Context c, String d, String id) {
        try {
            JSONObject all = all(c);
            JSONArray a = all.optJSONArray(d), out = new JSONArray();
            for (int i = 0; a != null && i < a.length(); i++) if (!a.getJSONObject(i).optString("id").equals(id)) out.put(a.getJSONObject(i));
            if (out.length() == 0) all.remove(d); else all.put(d, out);
            p(c).edit().putString("spins", all.toString()).apply();
            return Desk.ok();
        } catch (Exception e) { return Desk.err("Couldn't take that off."); }
    }

    /** The album cover, big, from iTunes; "" if it won't say. */
    static String cover(String t, String a) {
        try {
            String js = Lookup.get("https://itunes.apple.com/search?entity=album&limit=5&term=" + java.net.URLEncoder.encode((a + " " + t).trim(), "UTF-8"));
            JSONArray rs = new JSONObject(js).optJSONArray("results");
            if (rs == null || rs.length() == 0) return "";
            JSONObject best = rs.getJSONObject(0);
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.getJSONObject(i);
                if (r.optString("collectionName").toLowerCase(Locale.US).startsWith(t.toLowerCase(Locale.US))) { best = r; break; }
            }
            return best.optString("artworkUrl100").replace("100x100bb", "600x600bb");
        } catch (Exception e) { return ""; }
    }

    /** "VINYL" "CD" "TAPE" */
    static String word(String f) { return "cd".equals(f) ? "CD" : "tape".equals(f) ? "TAPE" : "VINYL"; }
}
