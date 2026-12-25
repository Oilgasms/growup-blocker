package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Essays to read, and a gentle push toward them. Save one for later (a link or a title, from the computer or
 * the check-in); when you've read it, it goes in the diary that day. The nudge is soft on purpose: only on the
 * weekend (Sunday it's a Sabbath read), only if something's waiting, and only if you haven't read one that week.
 */
final class Essays {
    private Essays() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("essays", Context.MODE_PRIVATE); }

    static synchronized JSONArray queue(Context c) {
        try { return new JSONArray(p(c).getString("queue", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void put(Context c, JSONArray q) { p(c).edit().putString("queue", q.toString()).apply(); }

    /** Save for later: a link, or just a title (and who wrote it). */
    static synchronized JSONObject save(Context c, String t, String url, String a) {
        t = t == null ? "" : t.trim(); url = url == null ? "" : url.trim(); a = a == null ? "" : a.trim();
        if (t.matches("https?://\\S+") && url.isEmpty()) { url = t; t = ""; }
        if (t.isEmpty() && url.isEmpty()) return Desk.err("A link or a title?");
        try {
            JSONArray q = queue(c);
            for (int i = 0; i < q.length(); i++) {
                JSONObject o = q.getJSONObject(i);
                if (!url.isEmpty() && url.equals(o.optString("url")) || url.isEmpty() && !t.isEmpty() && t.equalsIgnoreCase(o.optString("t"))) return Desk.ok().put("had", true);
            }
            if (t.isEmpty()) t = pretty(url);
            q.put(new JSONObject().put("id", Long.toString(System.currentTimeMillis(), 36)).put("t", t).put("url", url).put("a", a).put("at", System.currentTimeMillis()));
            put(c, q);
            return Desk.ok();
        } catch (Exception e) { return Desk.err("Couldn't keep that."); }
    }

    /** "the-case-for-boredom" from a link, until the page says better. */
    static String pretty(String url) {
        String s = url.replaceFirst("^https?://(www\\.)?", "").replaceFirst("[?#].*$", "").replaceFirst("/+$", "");
        String host = s.contains("/") ? s.substring(0, s.indexOf('/')) : s, last = s.substring(s.lastIndexOf('/') + 1);
        last = last.replaceAll("\\.html?$", "").replaceAll("[-_]+", " ").trim();
        return last.isEmpty() || last.equals(host) ? host : last.substring(0, 1).toUpperCase(Locale.US) + last.substring(1) + " · " + host;
    }

    static synchronized JSONObject remove(Context c, String id) {
        try {
            JSONArray q = queue(c), out = new JSONArray();
            for (int i = 0; i < q.length(); i++) if (!q.getJSONObject(i).optString("id").equals(id)) out.put(q.getJSONObject(i));
            put(c, out);
            return Desk.ok();
        } catch (Exception e) { return Desk.err("Couldn't take that off."); }
    }

    /** Read it on day d: into the diary (an essay), off the list. Network (the page's picture): not the UI thread. */
    static JSONObject read(Context c, String id, String d) {
        JSONObject o = null;
        JSONArray q = queue(c);
        for (int i = 0; i < q.length(); i++) if (q.optJSONObject(i).optString("id").equals(id)) o = q.optJSONObject(i);
        if (o == null) return Desk.err("Couldn't find that one.");
        JSONObject r = readNew(c, o.optString("t"), o.optString("url"), o.optString("a"), d);
        if (!r.has("error")) remove(c, id);
        return r;
    }

    /** An essay read on day d that wasn't on the list. */
    static JSONObject readNew(Context c, String t, String url, String a, String d) {
        try {
            if (t != null && t.trim().matches("https?://\\S+") && (url == null || url.isEmpty())) { url = t.trim(); t = ""; }
            JSONObject in = new JSONObject().put("d", d).put("op", "add").put("k", "essay").put("t", t == null ? "" : t.trim())
                    .put("url", url == null ? "" : url.trim()).put("a", a == null ? "" : a.trim()).put("text", "");
            if (in.optString("t").isEmpty() && in.optString("url").isEmpty()) return Desk.err("Which essay?");
            JSONObject r = Diary.entry(c, in);
            return r.has("error") ? r : Desk.ok();
        } catch (Exception e) { return Desk.err("Couldn't put that in the diary."); }
    }

    private static String iso(Calendar k) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(k.getTime()); }

    /** Essays read in the last `days` days (today included), from the diary. */
    static int readSince(Context c, int days) {
        Calendar k = Calendar.getInstance();
        k.add(Calendar.DAY_OF_YEAR, -(days - 1));
        return Diary.countSince(c, "essay", iso(k));
    }

    /** {week, month, waiting}: for the tracker and the computer. */
    static JSONObject stats(Context c) {
        try { return new JSONObject().put("week", readSince(c, 7)).put("month", readSince(c, 30)).put("waiting", queue(c).length()); }
        catch (Exception e) { return new JSONObject(); }
    }

    /** The weekend nudge, or null: {line, url}. Saturday and Sunday, something waiting, none read in a week. */
    static JSONObject nudge(Context c) {
        Calendar k = Calendar.getInstance();
        int dow = k.get(Calendar.DAY_OF_WEEK), h = k.get(Calendar.HOUR_OF_DAY);
        if (dow != Calendar.SATURDAY && dow != Calendar.SUNDAY || h < 8) return null;
        JSONArray q = queue(c);
        if (q.length() == 0 || readSince(c, 7) > 0) return null;
        JSONObject pick = q.optJSONObject(0);                       // the one waiting longest
        try {
            String w = dow == Calendar.SUNDAY ? "A SABBATH READ" : "AN ESSAY FOR THE WEEKEND";
            return new JSONObject().put("line", w + " · " + pick.optString("t").toUpperCase(Locale.US) + " ▸").put("url", pick.optString("url"));
        } catch (Exception e) { return null; }
    }
}
