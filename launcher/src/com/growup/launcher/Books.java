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
                int was = o.optInt("p");
                String wasS = o.optString("s");
                java.util.Iterator<String> it = changes.keys();
                while (it.hasNext()) { String f = it.next(); o.put(f, changes.get(f)); }
                int now = o.optInt("p");
                if (changes.has("p") && now != was && !(changes.has("s") && READING.equals(changes.optString("s")) && now == 0)) {
                    if (WANT.equals(wasS) && !changes.has("s")) o.put("s", READING).put("st", System.currentTimeMillis());   // a page on a book: you've started it
                    logPages(c, o, was, now);
                }
            }
            put(c, l);
        } catch (Exception ignored) {}
    }

    // ---- the reading log: which pages you read each day, from every page update (phone or computer)
    private static final java.text.SimpleDateFormat DAY = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);

    static synchronized JSONObject reads(Context c) {
        try { return new JSONObject(prefs(c).getString("reads", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private static void logPages(Context c, JSONObject o, int from, int to) throws Exception {
        String d;
        d = Checkin.dayOf(System.currentTimeMillis());                     // reading at 1 am: still last night
        logPages(c, o, from, to, d, false);
    }

    /** Pages read on day d; `did` keeps the day even without pages ("yes, I read it"). */
    private static void logPages(Context c, JSONObject o, int from, int to, String d, boolean did) throws Exception {
        JSONObject all = reads(c), day = all.optJSONObject(d);
        if (day == null) all.put(d, day = new JSONObject());
        String k = key(o.optString("t"));
        JSONObject e = day.optJSONObject(k);
        if (e == null) {
            if (to <= from && !did) return;                                     // a correction downward on a new day: nothing read
            e = new JSONObject().put("t", o.optString("t")).put("a", o.optString("a")).put("from", Math.min(from, to));
        }
        e.put("to", Math.max(to, e.optInt("from")));
        if (did) e.put("did", true);
        if (e.optInt("to") <= e.optInt("from") && !e.optBoolean("did")) day.remove(k); else day.put(k, e);
        if (day.length() == 0) all.remove(d);
        prefs(c).edit().putString("reads", all.toString()).apply();
    }

    /** The pages read of one book: {days: [{d, pages}], total, daysRead}. */
    static JSONObject readOf(Context c, String title) {
        JSONObject all = reads(c), out = new JSONObject();
        String k = key(title);
        int total = 0, n = 0;
        try {
            JSONArray days = new JSONArray();
            JSONArray names = all.names();
            java.util.List<String> ds = new java.util.ArrayList<>();
            for (int i = 0; names != null && i < names.length(); i++) ds.add(names.getString(i));
            java.util.Collections.sort(ds);
            for (String d : ds) {
                JSONObject e = all.getJSONObject(d).optJSONObject(k);
                if (e == null) continue;
                int pg = e.optInt("to") - e.optInt("from");
                total += pg; n++;
                days.put(new JSONObject().put("d", d).put("pages", pg));
            }
            out.put("days", days).put("total", total).put("daysRead", n);
        } catch (Exception ignored) {}
        return out;
    }

    /** "32 pages today · 18 a day · done around Jan 9", or for a finished one "took 12 days · 24 pages a day". */
    static String pace(Context c, JSONObject o) {
        long st = o.optLong("st"), fin = o.optLong("fin"), now = System.currentTimeMillis();
        int p = o.optInt("p"), n = o.optInt("n");
        JSONObject r = readOf(c, o.optString("t"));
        String today;
        synchronized (DAY) { today = DAY.format(new java.util.Date()); }
        int todayPages = 0;
        JSONArray ds = r.optJSONArray("days");
        for (int i = 0; ds != null && i < ds.length(); i++) if (today.equals(ds.optJSONObject(i).optString("d"))) todayPages = ds.optJSONObject(i).optInt("pages");
        if (DONE.equals(o.optString("s"))) {
            if (st <= 0 || fin <= st) return "";
            long days = Math.max(1, Math.round((fin - st) / 86400_000.0));
            int pages = Math.max(n, p);
            int on = r.optInt("daysRead");                                      // the days you actually read it (the diary's count)
            return "took " + days + (days == 1 ? " day" : " days") + (on > 0 && on < days ? " · read on " + on : "")
                    + (pages > 0 ? " · " + Math.round(pages / (float) days) + " pages a day" : "");
        }
        if (!READING.equals(o.optString("s"))) return "";
        java.util.List<String> bits = new java.util.ArrayList<>();
        if (todayPages > 0) bits.add(todayPages + " pages today");
        if (st > 0 && p > 0) {
            double days = Math.max(1, (now - st) / 86400_000.0);
            double perDay = p / days;
            bits.add(Math.round(perDay) + " a day");
            if (n > p && perDay > 0.5) {
                long left = (long) Math.ceil((n - p) / perDay);
                bits.add("done around " + new java.text.SimpleDateFormat("MMM d", Locale.US).format(new java.util.Date(now + left * 86400_000L)));
            }
            long on = Math.round(days);
            bits.add("day " + Math.max(1, on));
        }
        return android.text.TextUtils.join(" · ", bits);
    }

    /** Did you read on day d? {title, "pages"} of the first book logged that day, else null. */
    static JSONObject readOn(Context c, String d) {
        JSONObject day = reads(c).optJSONObject(d);
        if (day == null || day.length() == 0) return null;
        JSONObject e = day.optJSONObject(day.keys().next());
        return e;
    }

    /** Every book read on day d: [{t, a, from, to, did?}], in the order they were logged. */
    static JSONArray readsOn(Context c, String d) {
        JSONArray out = new JSONArray();
        JSONObject day = reads(c).optJSONObject(d);
        for (java.util.Iterator<String> it = day == null ? null : day.keys(); it != null && it.hasNext(); ) {
            JSONObject e = day.optJSONObject(it.next());
            if (e != null) out.put(e);
        }
        return out;
    }

    /**
     * The check-in's "yes, I read this on day d", with the page you're on now if you know it (0: don't know).
     * A book you only wanted to read becomes one you're reading, started that day.
     */
    static synchronized void readOnDay(Context c, String title, String d, int pageNow) {
        try {
            JSONArray l = all(c);
            String k = key(title);
            for (int i = 0; i < l.length(); i++) {
                JSONObject o = l.getJSONObject(i);
                if (!k.equals(key(o.optString("t")))) continue;
                int was = o.optInt("p");
                if (!READING.equals(o.optString("s"))) {
                    long st;
                    synchronized (DAY) { st = DAY.parse(d).getTime() + 12 * 3600_000L; }
                    if (!DONE.equals(o.optString("s"))) o.put("s", READING).put("st", st);
                }
                if (pageNow > 0 && pageNow < was && laterDay(c, k, d)) {                       // catching up on an older day: the bookmark stays,
                    between(c, o, k, d, pageNow);                               // and the pages split between the days
                    put(c, l);
                    return;
                }
                if (pageNow > 0) o.put("p", pageNow);
                logPages(c, o, was, pageNow > 0 ? pageNow : was, d, true);
                if (o.optInt("n") > 0 && pageNow >= o.optInt("n") && !DONE.equals(o.optString("s"))) {   // the last page: finished
                    synchronized (DAY) { o.put("s", DONE).put("fin", DAY.parse(d).getTime() + 20 * 3600_000L); }
                }
                put(c, l);
                return;
            }
        } catch (Exception ignored) {}
    }

    /** Day d, filled in after a later one: from the day before's page to this one, and the next day starts here. */
    private static void between(Context c, JSONObject o, String k, String d, int page) throws Exception {
        JSONObject all = reads(c);
        String before = null, after = null;
        for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
            String x = it.next();
            JSONObject day = all.optJSONObject(x);
            if (day == null || !day.has(k) || x.equals(d)) continue;
            if (x.compareTo(d) < 0 && (before == null || x.compareTo(before) > 0)) before = x;
            if (x.compareTo(d) > 0 && (after == null || x.compareTo(after) < 0)) after = x;
        }
        int from = before != null ? all.getJSONObject(before).getJSONObject(k).optInt("to") : -1;
        JSONObject next = after == null ? null : all.getJSONObject(after).getJSONObject(k);
        if (from < 0) from = next != null ? Math.min(next.optInt("from"), page) : page;
        JSONObject day = all.optJSONObject(d);
        if (day == null) all.put(d, day = new JSONObject());
        day.put(k, new JSONObject().put("t", o.optString("t")).put("a", o.optString("a")).put("from", Math.min(from, page)).put("to", page).put("did", true));
        if (next != null && next.optInt("from") < page && next.optInt("to") >= page) next.put("from", page);
        prefs(c).edit().putString("reads", all.toString()).apply();
    }

    /** Is there a reading day after d for this book (by key)? */
    private static boolean laterDay(Context c, String k, String d) {
        JSONObject all = reads(c);
        for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
            String x = it.next();
            JSONObject day = all.optJSONObject(x);
            if (x.compareTo(d) > 0 && day != null && day.has(k)) return true;
        }
        return false;
    }

    /** The books you're reading now: the check-in's choices. */
    static java.util.List<JSONObject> reading(Context c) {
        java.util.List<JSONObject> out = new java.util.ArrayList<>();
        JSONArray l = all(c);
        for (int i = 0; i < l.length(); i++) if (READING.equals(l.optJSONObject(i).optString("s"))) out.add(l.optJSONObject(i));
        return out;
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
