package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * The morning check-in: the things you have to put in yourself, asked once, about yesterday. Did you read (which
 * book, what page now), did the workouts planned in your sheet happen (done, rest or missed), did you do the
 * Bible readings. Asked the first time you open the phone or the computer page each day; answered on one, it's
 * gone from the other. The answers go where they always went: the book's reading log, the workout and Bible
 * sheets (through the relay, waiting offline if need be), and the streaks.
 */
final class Checkin {
    private Checkin() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("checkin", Context.MODE_PRIVATE); }

    static String yesterday() {
        Calendar k = Calendar.getInstance();
        k.add(Calendar.DAY_OF_YEAR, -1);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(k.getTime());
    }

    /** "WED 24 DEC" */
    static String label(String d) {
        try {
            Date t = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d);
            return new SimpleDateFormat("EEE d MMM", Locale.US).format(t).toUpperCase(Locale.US);
        } catch (Exception e) { return d; }
    }

    static boolean answered(Context c, String d) { return p(c).contains("a_" + d); }

    /** Still to answer for yesterday (from 4 in the morning: before that, "yesterday" is still today). */
    static boolean open(Context c) {
        if (!Sections.on(c, "checkin")) return false;
        if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 4) return false;
        String d = yesterday();
        if (answered(c, d)) return false;
        long first = p(c).getLong("since", 0);                  // nothing to ask about before it was turned on
        if (first == 0) { p(c).edit().putLong("since", System.currentTimeMillis()).apply(); first = System.currentTimeMillis(); }
        return d.compareTo(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(first - 86400_000L))) >= 0;
    }

    /** Pops up by itself: open, and not put off three times already. */
    static boolean popUp(Context c) { return open(c) && p(c).getInt("later_" + yesterday(), 0) < 3; }

    static void later(Context c) {
        String k = "later_" + yesterday();
        p(c).edit().putInt(k, p(c).getInt(k, 0) + 1).apply();
    }

    /** What to ask about day d. With `sheet`, also the day's workout slots and readings (network: not the UI thread). */
    static JSONObject questions(Context c, String d, boolean sheet) {
        JSONObject out = new JSONObject();
        try {
            out.put("d", d).put("label", label(d)).put("open", !answered(c, d) && d.equals(yesterday()) && Sections.on(c, "checkin"));
            JSONArray books = new JSONArray();
            for (JSONObject b : Books.reading(c))
                books.put(new JSONObject().put("t", b.optString("t")).put("a", b.optString("a")).put("p", b.optInt("p")).put("n", b.optInt("n")));
            out.put("books", books);
            JSONObject read = Books.readOn(c, d);
            if (read != null) out.put("read", read);
            if (sheet && Relay.url(c) != null) {
                JSONObject day = Log.get(c, d);
                if (!day.has("error")) {
                    JSONObject w = day.optJSONObject("workout"), f = w == null ? null : w.optJSONObject("fields"),
                            col = w == null ? null : w.optJSONObject("colours");
                    JSONArray slots = new JSONArray();
                    if (f != null) for (String s : new String[]{"bike", "morning", "lunch", "evening"}) {
                        String plan = f.optString(s).trim();
                        if (plan.isEmpty() && (col == null || col.optString(s).isEmpty())) continue;   // nothing planned
                        slots.put(new JSONObject().put("slot", s).put("plan", firstLine(plan)).put("was", col == null ? "" : col.optString(s)));
                    }
                    out.put("workout", slots);
                    JSONObject b = day.optJSONObject("bible");
                    JSONArray rs = b == null ? null : b.optJSONArray("readings");
                    if (rs != null && rs.length() > 0) {
                        JSONArray bible = new JSONArray();
                        for (int i = 0; i < rs.length(); i++) {
                            JSONObject r = rs.getJSONObject(i);
                            bible.put(new JSONObject().put("ref", r.optString("ref")).put("label", r.optString("label")).put("done", r.optBoolean("done")));
                        }
                        out.put("bible", bible);
                    }
                    if (day.optBoolean("offline")) out.put("offline", true);
                } else out.put("sheetError", day.optString("error"));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String firstLine(String s) {
        String l = s.split("\n")[0].trim();
        return l.length() > 48 ? l.substring(0, 47) + "…" : l;
    }

    /**
     * The answers: {d, skip?, read: {none} | {t, a?, page?, isNew?}, workout: {slot: done|rest|missed},
     * bible: [true,false,…]}. Reading is kept on the phone; the sheet parts go through the relay (queued offline).
     */
    static JSONObject answer(Context c, JSONObject in) {
        String d = in.optString("d");
        if (!d.matches("\\d{4}-\\d{2}-\\d{2}")) return Desk.err("Which day?");
        try {
            if (in.optBoolean("skip")) { done(c, d, "skip"); return Desk.ok(); }
            JSONObject read = in.optJSONObject("read");
            if (read != null && !read.optBoolean("none")) {
                String t = read.optString("t").trim();
                if (!t.isEmpty()) {
                    if (Books.find(c, t) == null) Books.add(c, t, read.optString("a").trim(), 0, null);
                    Books.readOnDay(c, t, d, read.optInt("page", 0));
                    Streaks.markOn(c, "book", d);
                }
            }
            JSONObject save = new JSONObject().put("d", d);
            boolean any = false;
            JSONObject w = in.optJSONObject("workout");
            if (w != null && w.length() > 0) {
                JSONObject colours = new JSONObject();
                boolean did = false;
                for (java.util.Iterator<String> it = w.keys(); it.hasNext(); ) {
                    String s = it.next(), v = w.optString(s);
                    if (!v.matches("done|rest|missed")) continue;
                    colours.put(s, v);
                    did |= v.equals("done");
                }
                if (colours.length() > 0) { save.put("colours", colours); any = true; }
                if (did) Streaks.markOn(c, "read:workout", d);
            }
            JSONArray b = in.optJSONArray("bible");
            if (b != null && b.length() > 0) {
                JSONArray done = new JSONArray();
                boolean all = true;
                for (int i = 0; i < b.length(); i++) { done.put(b.optBoolean(i)); all &= b.optBoolean(i); }
                save.put("bible", new JSONObject().put("done", done));
                any = true;
                if (all) Streaks.markOn(c, "read:bible", d);
            }
            JSONObject r = any ? Log.save(c, save) : Desk.ok();
            if (r.has("error")) return r;
            done(c, d, "yes");
            return Desk.ok().put("queued", r.optBoolean("queued"));
        } catch (Exception e) {
            return Desk.err("The phone couldn't save that.");
        }
    }

    private static void done(Context c, String d, String how) {
        SharedPreferences.Editor e = p(c).edit().putString("a_" + d, how);
        for (String k : p(c).getAll().keySet())                     // forget days over a month old
            if ((k.startsWith("a_") || k.startsWith("later_")) && k.substring(k.indexOf('_') + 1).compareTo(yesterdayMinus(30)) < 0) e.remove(k);
        e.apply();
    }

    private static String yesterdayMinus(int days) {
        Calendar k = Calendar.getInstance();
        k.add(Calendar.DAY_OF_YEAR, -1 - days);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(k.getTime());
    }
}
