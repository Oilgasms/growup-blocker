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

    // ---- the Friday Reader (the Morning Paper script): the week's 7 essays, one for each day

    /** Once a day: this week's printed essays from the paper's link (&v=essays) onto the list, each with its day. Network. */
    static void syncReader(Context c, String paperUrl) {
        if (paperUrl == null || paperUrl.trim().isEmpty()) return;
        String today = iso(Calendar.getInstance());
        if (today.equals(p(c).getString("readerDay", ""))) return;
        try {
            String url = paperUrl.trim();
            String body = Brief.get(url + (url.contains("?") ? "&" : "?") + "v=essays");
            if (body == null) return;
            JSONArray week = new JSONObject(body).optJSONArray("week");
            if (week != null) addWeek(c, week);
            p(c).edit().putString("readerDay", today).apply();
        } catch (Exception ignored) {}                                       // offline, or the script isn't updated yet
    }

    /** The week's essays onto the list (skips ones already there, and ones already read). */
    static synchronized void addWeek(Context c, JSONArray week) throws Exception {
        JSONArray q = queue(c);
        JSONArray done = new JSONArray(p(c).getString("readerSeen", "[]"));
        java.util.Set<String> had = new java.util.HashSet<>();
        for (int i = 0; i < q.length(); i++) had.add(q.getJSONObject(i).optString("url") + "|" + q.getJSONObject(i).optString("t"));
        for (int i = 0; i < done.length(); i++) had.add(done.optString(i));
        for (int i = 0; i < week.length(); i++) {
            JSONObject w = week.getJSONObject(i);
            String k = w.optString("url") + "|" + w.optString("t");
            if (had.contains(k) || w.optString("t").isEmpty()) continue;
            q.put(new JSONObject().put("id", Long.toString(System.currentTimeMillis(), 36) + i).put("t", w.optString("t"))
                    .put("url", w.optString("url")).put("a", w.optString("a")).put("day", w.optString("d"))
                    .put("at", System.currentTimeMillis()));
            done.put(k);
            had.add(k);
        }
        while (done.length() > 60) done.remove(0);                           // remembered a while, so a read one doesn't come back
        put(c, q);
        p(c).edit().putString("readerSeen", done.toString()).apply();
    }

    /** The list for day d: that day's essay first (and any from earlier days not read yet), then the rest. */
    static JSONArray forDay(Context c, String d) {
        JSONArray q = queue(c), out = new JSONArray();
        java.util.List<JSONObject> first = new java.util.ArrayList<>(), rest = new java.util.ArrayList<>();
        for (int i = 0; i < q.length(); i++) {
            JSONObject o = q.optJSONObject(i);
            String day = o.optString("day");
            if (!day.isEmpty() && day.compareTo(d) <= 0) first.add(o); else if (day.isEmpty()) rest.add(o);
        }
        java.util.Collections.sort(first, (x, y) -> y.optString("day").compareTo(x.optString("day")));   // the day's own on top
        for (JSONObject o : first) out.put(o);
        for (JSONObject o : rest) out.put(o);
        return out;
    }

    /** Today's essay from the Friday Reader, or null. */
    static JSONObject today(Context c) {
        String d = iso(Calendar.getInstance());
        JSONArray q = queue(c);
        for (int i = 0; i < q.length(); i++) if (d.equals(q.optJSONObject(i).optString("day"))) return q.optJSONObject(i);
        return null;
    }

    /** Read it on day d: into the diary (an essay), off the list. Network (the page's picture): not the UI thread. */
    static JSONObject read(Context c, String id, String d) { return read(c, id, d, ""); }

    /** …with a few words on it, which go in the diary with it. */
    static JSONObject read(Context c, String id, String d, String note) {
        JSONObject o = null;
        JSONArray q = queue(c);
        for (int i = 0; i < q.length(); i++) if (q.optJSONObject(i).optString("id").equals(id)) o = q.optJSONObject(i);
        if (o == null) return Desk.err("Couldn't find that one.");
        JSONObject r = readNew(c, o.optString("t"), o.optString("url"), o.optString("a"), d, note);
        if (!r.has("error")) remove(c, id);
        return r;
    }

    /** An essay read on day d that wasn't on the list. */
    static JSONObject readNew(Context c, String t, String url, String a, String d) { return readNew(c, t, url, a, d, ""); }

    static JSONObject readNew(Context c, String t, String url, String a, String d, String note) {
        try {
            if (t != null && t.trim().matches("https?://\\S+") && (url == null || url.isEmpty())) { url = t.trim(); t = ""; }
            JSONObject in = new JSONObject().put("d", d).put("op", "add").put("k", "essay").put("t", t == null ? "" : t.trim())
                    .put("url", url == null ? "" : url.trim()).put("a", a == null ? "" : a.trim()).put("text", note == null ? "" : note.trim());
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

    /** HOME's essay line, or null: {line, url}. Today's Friday Reader essay; else the weekend nudge. */
    static JSONObject nudge(Context c) {
        JSONObject t = today(c);
        if (t != null && Calendar.getInstance().get(Calendar.HOUR_OF_DAY) >= 6) {
            try { return new JSONObject().put("line", "TODAY'S ESSAY · " + t.optString("t").toUpperCase(Locale.US) + " ▸").put("url", t.optString("url")); }
            catch (Exception ignored) {}
        }
        return weekendNudge(c);
    }

    /** Saturday and Sunday, something waiting, none read in a week. */
    private static JSONObject weekendNudge(Context c) {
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
