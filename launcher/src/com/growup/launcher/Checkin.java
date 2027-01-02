package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The check-in: one place for everything you track by hand, asked about the day before, and any day you missed
 * (up to a week back). Did you read (which book, the page, finished it and how many stars), did the workouts
 * planned in your sheet happen, drinks and weight, the M'Cheyne readings. What's already in your sheets isn't
 * asked again; what the phone tracked by itself that day (podcasts, films, French, songs) is shown alongside.
 * Asked the first time you open the phone or the computer page each day; answered on one, gone from both.
 * Answers go to the sheets you keep: the workout sheet and the M'Cheyne plan through the relay (waiting offline
 * if need be), a finished book into your book tracker, and the reading log and streaks on the phone.
 */
final class Checkin {
    private Checkin() {}

    static final int BACK = 7;                               // days it will catch up on

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("checkin", Context.MODE_PRIVATE); }

    private static String day(int offset) {
        Calendar k = Calendar.getInstance();
        if (k.get(Calendar.HOUR_OF_DAY) < 4) offset--;       // before 4 am it's still the night before
        k.add(Calendar.DAY_OF_YEAR, offset);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(k.getTime());
    }

    static String yesterday() { return day(-1); }

    static String today() { return day(0); }

    /** Today and the six days before it, newest first: the days you can log or redo by hand. */
    static List<String> week() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 7; i++) out.add(day(-i));
        return out;
    }

    /** The day a moment belongs to: before 4 am it's still the night before (an album at 11:30 pm is one evening). */
    static String dayOf(long at) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(at);
        if (k.get(Calendar.HOUR_OF_DAY) < 4) k.add(Calendar.DAY_OF_YEAR, -1);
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

    /** Days still to answer, newest first: yesterday, then back up to a week, never before it was turned on. */
    static List<String> pending(Context c) {
        List<String> out = new ArrayList<>();
        if (!Sections.on(c, "checkin")) return out;
        long first = p(c).getLong("since", 0);
        if (first == 0) { first = System.currentTimeMillis(); p(c).edit().putLong("since", first).apply(); }
        String from = dayOf(first - 86400_000L);                              // the day before it was turned on, by the same 4 am rule
        for (int i = 1; i <= BACK; i++) {
            String d = day(-i);
            if (d.compareTo(from) < 0) break;
            if (!answered(c, d)) out.add(d);
        }
        return out;
    }

    static boolean open(Context c) { return !pending(c).isEmpty(); }

    /** The days the phone asks about: pending, less the ones you handed to the computer. */
    static List<String> onPhone(Context c) {
        List<String> out = new ArrayList<>();
        for (String d : pending(c)) if (!p(c).contains("pc_" + d)) out.add(d);
        return out;
    }

    /** Pops up by itself on the phone: something to answer that wasn't handed to the computer. */
    static boolean popUp(Context c) { return !onPhone(c).isEmpty(); }

    /** Dismissed on the phone: these days are the computer's to ask about now. */
    static void toComputer(Context c) {
        SharedPreferences.Editor e = p(c).edit();
        for (String d : pending(c)) e.putBoolean("pc_" + d, true);
        e.apply();
    }

    /** What to ask about day d. With `sheet`, also what your sheets hold for it (network: not the UI thread). */
    static JSONObject questions(Context c, String d, boolean sheet) {
        JSONObject out = new JSONObject();
        try {
            List<String> pend = pending(c);
            JSONArray wk = new JSONArray();                                  // this week: which days are logged (for ✓ LOG)
            for (String w : week()) if (answered(c, w)) wk.put(w);
            out.put("logged", wk).put("sync", Log.statusLine(c));
            out.put("d", d).put("label", label(d)).put("open", pend.contains(d)).put("yesterday", d.equals(yesterday()))
                    .put("pending", new JSONArray(pend));
            JSONArray books = new JSONArray();
            for (JSONObject b : Books.reading(c))
                books.put(new JSONObject().put("t", b.optString("t")).put("a", b.optString("a")).put("p", b.optInt("p")).put("n", b.optInt("n")));
            out.put("books", books);
            JSONObject read = Books.readOn(c, d);
            if (read != null) out.put("read", read);
            out.put("readAll", Books.readsOn(c, d));                          // every book logged that day
            PodRecent.sweep(c);                                                // any that slipped by, before they're shown
            out.put("also", also(c, d)).put("pods", Diary.podsOn(c, d));
            JSONArray shelf = Records.shelf(c), few = new JSONArray(), spun = Records.on(c, d);
            for (int i = 0; i < shelf.length() && few.length() < 4; i++) few.put(shelf.getJSONObject(i));
            out.put("shelf", few).put("spun", spun);
            JSONArray q = Essays.forDay(c, d), wait = new JSONArray();         // that day's Friday Reader essay first
            for (int i = 0; i < q.length() && wait.length() < 3; i++) wait.put(q.getJSONObject(i));
            out.put("essays", wait).put("essayWeek", Essays.readSince(c, 7));
            if (Sections.on(c, "drawing")) {
                out.put("draw", new JSONObject().put("did", Habits.state(c, "draw", d) == 'y'));
            }
            out.put("tracker", BookTracker.setUp(c));
            int local = BibleActivity.ticks(c, cal(d));          // readings ticked in the phone's Bible that day
            if (sheet && Relay.url(c) != null) {
                JSONObject day = Log.get(c, d, false);                          // no lift history: quicker
                if (!day.has("error")) sheetPart(c, d, day, local, out);
                else out.put("sheetError", day.optString("error"));
            } else if (Relay.url(c) == null) out.put("sheetError", "Put your relay link on the phone (APPS ▸ texts on computer) and the workout and Bible sheets are asked about here too.");
        } catch (Exception ignored) {}
        return out;
    }

    private static void sheetPart(Context c, String d, JSONObject day, int local, JSONObject out) throws Exception {
        JSONObject w = day.optJSONObject("workout");
        JSONObject f = w == null ? null : w.optJSONObject("fields"), col = w == null ? null : w.optJSONObject("colours");
        JSONArray slots = new JSONArray(), logged = new JSONArray(), free = new JSONArray();
        boolean didWork = false;
        if (w != null && !w.has("error") && w.optInt("row") == 0 && !out.has("sheetError"))   // no row: say so, rather than quietly not asking
            out.put("sheetError", "No row for " + label(d) + " in " + (w.optString("tab").isEmpty() ? "your workout sheet" : w.optString("tab"))
                    + " yet, so no workout question. Add the rows, then open this again.");
        if (f != null) {
            for (String s : new String[]{"bike", "morning", "lunch", "evening"}) {
                String plan = f.optString(s).trim(), was = col == null ? "" : col.optString(s);
                if (plan.isEmpty() && was.isEmpty()) { if (f.has(s)) free.put(s); continue; }   // nothing planned: room for one that wasn't
                if (!was.isEmpty()) { logged.put(s + " " + was); didWork |= was.equals("done"); continue; }   // in the sheet already
                slots.put(new JSONObject().put("slot", s).put("plan", firstLine(plan)));
            }
            JSONObject extra = new JSONObject();                                    // drinks, weight: if the sheet has the column
            for (String k : new String[]{"drinks", "weight"}) if (f.has(k)) extra.put(k, f.optString(k).trim());
            if (extra.length() > 0) out.put("extra", extra);
        }
        out.put("workout", slots).put("logged", logged).put("free", free);
        if (didWork) Streaks.markOn(c, "read:workout", d);                          // the sheet is the record
        JSONObject b = day.optJSONObject("bible");
        JSONArray rs = b == null ? null : b.optJSONArray("readings");
        if (rs != null && rs.length() > 0) {
            JSONArray bible = new JSONArray();
            boolean all = true;
            for (int i = 0; i < rs.length(); i++) {
                JSONObject r = rs.getJSONObject(i);
                boolean done = r.optBoolean("done");
                all &= done;
                bible.put(new JSONObject().put("ref", r.optString("ref")).put("label", r.optString("label")).put("done", done)
                        .put("ticked", !done && (local & (1 << i)) != 0));          // read on the phone, not in the sheet yet
            }
            out.put("bible", bible).put("bibleDone", all).put("bibleNote", b.optString("notes"));
            if (all) Streaks.markOn(c, "read:bible", d);
        }
        if (day.optBoolean("offline")) out.put("offline", true);
    }

    /** What the phone kept by itself that day: films, podcasts (70%), French, songs, your notes. */
    static JSONArray also(Context c, String d) {
        JSONArray out = new JSONArray();
        try {
            if (Streaks.doneOn(c, "french", d)) out.put("french lesson");
            if (Streaks.doneOn(c, "read:bible", d)) out.put("bible readings");
            JSONObject m = Diary.month(c, d.substring(0, 7));
            JSONArray a = m.optJSONObject("days") == null ? null : m.optJSONObject("days").optJSONArray(d);
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                String k = x.optString("k"), t = x.optString("t");
                switch (k) {
                    case "film": out.put("watched " + t); break;
                    case "song": out.put("on repeat: " + t + (x.optString("a").isEmpty() ? "" : " · " + x.optString("a"))); break;
                    case "book": out.put("finished " + t); break;
                    case "album": out.put("whole album: " + t + (x.optString("a").isEmpty() ? "" : " · " + x.optString("a"))); break;
                    case "note": out.put("note: " + (t.isEmpty() ? x.optString("text") : t)); break;
                    case "essay": out.put("read " + t); break;
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static Calendar cal(String d) {
        Calendar k = Calendar.getInstance();
        try { k.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d)); } catch (Exception ignored) {}
        return k;
    }

    private static String firstLine(String s) {
        String l = s.split("\n")[0].trim();
        return l.length() > 48 ? l.substring(0, 47) + "…" : l;
    }

    /**
     * The answers: {d, skip?, read: {none} | {t, a?, page?, finished?, stars?}, workout: {slot: done|rest|missed},
     * drinks?, weight?, bible: [true,false,…]}. Network (the sheets): not the UI thread.
     */
    static JSONObject answer(Context c, JSONObject in) {
        String d = in.optString("d");
        if (!d.matches("\\d{4}-\\d{2}-\\d{2}")) return Desk.err("Which day?");
        try {
            JSONObject out = Desk.ok();
            if (answered(c, d) && !in.optBoolean("again")) {                    // done already, on the other screen (redoing it on purpose is fine)
                out.put("already", true).put("pending", new JSONArray(pending(c)));
                if (out.optJSONArray("pending").length() == 0) out.put("habits", Habits.board(c, 28)).put("essays", Essays.stats(c));
                return out;
            }
            if (in.optBoolean("skip")) {
                done(c, d, "skip");
                out.put("pending", new JSONArray(pending(c)));
                if (out.optJSONArray("pending").length() == 0) out.put("habits", Habits.board(c, 28));
                return out;
            }
            // the sheets first: if that fails nothing is kept, so SAVE again doesn't log records or essays twice
            JSONObject save = new JSONObject().put("d", d);
            boolean any = false;
            JSONObject w = in.optJSONObject("workout");
            JSONObject colours = new JSONObject(), fields = new JSONObject();
            JSONArray extra = in.optJSONArray("extraWork");                      // a workout that wasn't planned: its cell, in green
            for (int i = 0; extra != null && i < extra.length(); i++) {
                JSONObject x = extra.optJSONObject(i);
                String slot = x == null ? "" : x.optString("slot"), what = x == null ? "" : x.optString("text").trim();
                if (!slot.matches("bike|morning|lunch|evening") || what.isEmpty()) continue;
                fields.put(slot, what);
                colours.put(slot, "done");
                Habits.said(c, d, "workout", "y");
            }
            if (colours.length() > 0) { save.put("colours", colours); any = true; }
            if (w != null && w.length() > 0) {
                for (java.util.Iterator<String> it = w.keys(); it.hasNext(); ) {
                    String s = it.next(), v = w.optString(s);
                    if (v.matches("done|rest|missed")) colours.put(s, v);
                }
                if (colours.length() > 0) { save.put("colours", colours); any = true; }
                String all = colours.toString();                                   // any done: y; else a miss: n; all rest: r
                if (all.contains("\"done\"")) Habits.said(c, d, "workout", "y");
                else if (all.contains("\"missed\"")) Habits.said(c, d, "workout", "n");
                else if (all.contains("\"rest\"")) Habits.said(c, d, "workout", "r");
            }
            for (String k : new String[]{"drinks", "weight"}) {
                String v = in.optString(k, "").trim();
                if (!v.isEmpty()) fields.put(k, v);
            }
            if (fields.length() > 0) { save.put("workout", fields); any = true; }
            JSONArray b = in.optJSONArray("bible");
            JSONObject bib = new JSONObject();
            if (b != null && b.length() > 0) {
                JSONArray done = new JSONArray();
                int yes = 0;
                int bits = 0;
                for (int i = 0; i < b.length(); i++) { done.put(b.optBoolean(i)); if (b.optBoolean(i)) { yes++; bits |= 1 << i; } }
                BibleActivity.markRead(c, cal(d), bits);                         // the Bible tool knows too: no catch-up audio for these
                Habits.said(c, d, "bible", yes == b.length() ? "y" : yes > 0 ? "p" : "n");
                bib.put("done", done);
            }
            if (in.has("bibleNote")) bib.put("notes", in.optString("bibleNote").trim());   // a line on the reading: the Notes column
            if (bib.length() > 0) { save.put("bible", bib); any = true; }
            save.put("nolifts", true);
            JSONObject r = any ? Log.save(c, save) : Desk.ok();                   // marks the streaks too
            if (r.has("error")) return r;
            JSONObject read = in.optJSONObject("read");                       // one book, or {none}
            JSONArray reads = in.optJSONArray("reads");                       // or several: a chapter of each
            if (reads == null && read != null && !read.optBoolean("none")) reads = new JSONArray().put(read);
            if (read != null && read.optBoolean("none")) Habits.said(c, d, "read", "n");
            else if (reads != null && reads.length() > 0) Habits.said(c, d, "read", "y");
            JSONArray sent = new JSONArray();
            for (int i = 0; reads != null && i < reads.length(); i++) {
                JSONObject r1 = reads.optJSONObject(i);
                String t = r1 == null ? "" : r1.optString("t").trim();
                if (t.isEmpty()) continue;
                if (Books.find(c, t) == null) Books.add(c, t, r1.optString("a").trim(), 0, null);
                Books.readOnDay(c, t, d, r1.optInt("page", 0));
                Streaks.markOn(c, "book", d);
                if (r1.optBoolean("finished")) {
                    JSONObject ch = new JSONObject().put("s", Books.DONE).put("fin", cal(d).getTimeInMillis() + 20 * 3600_000L);
                    if (r1.optDouble("stars", 0) > 0) ch.put("r", r1.optDouble("stars"));
                    Books.update(c, t, ch);
                }
                JSONObject bk = Books.find(c, t);
                if (bk != null && Books.DONE.equals(bk.optString("s")) && bk.optLong("sheet") == 0 && BookTracker.setUp(c)) {
                    String why = BookTracker.send(c, t);                     // into your book tracker
                    sent.put(why == null ? t + ": in your book tracker" : why);
                }
            }
            if (sent.length() == 1) out.put("book", sent.optString(0).replaceFirst("^.*: (in your book tracker)$", "$1"));
            else if (sent.length() > 1) out.put("book", android.text.TextUtils.join(" · ", toList(sent)));
            JSONArray recs = in.optJSONArray("records");                     // vinyl, CDs, tapes put on that day
            for (int i = 0; recs != null && i < recs.length(); i++) {
                JSONObject x = recs.optJSONObject(i);
                if (x != null) Records.add(c, d, x.optString("t"), x.optString("a"), x.optString("f"), x.optString("img"));
            }
            JSONObject dr = in.optJSONObject("draw");                          // drew? in the notebook
            if (dr != null) {
                Habits.said(c, d, "draw", dr.optBoolean("yes") ? "y" : "n");
                if (dr.optBoolean("yes")) Streaks.markOn(c, "draw", d);
            }
            JSONArray pc = in.optJSONArray("pods");                            // what you thought of an episode
            for (int i = 0; pc != null && i < pc.length(); i++) {
                JSONObject x = pc.optJSONObject(i);
                if (x == null) continue;
                if (x.optBoolean("new")) Diary.heardPodcast(c, x.optString("t"), x.optString("show"), d);   // one the phone missed
                Diary.podComment(c, d, x.optString("t"), x.optString("c"));
            }
            JSONArray es = in.optJSONArray("essays");                          // essays read that day: off the list, into the diary
            for (int i = 0; es != null && i < es.length(); i++) {
                JSONObject x = es.optJSONObject(i);
                if (x == null) continue;
                if (!x.optString("id").isEmpty()) Essays.read(c, x.optString("id"), d, x.optString("c"));
                else Essays.readNew(c, x.optString("t"), x.optString("url"), "", d, x.optString("c"));
            }
            done(c, d, "yes");
            out.put("queued", r.optBoolean("queued")).put("pending", new JSONArray(pending(c)));
            if (out.optJSONArray("pending").length() == 0) out.put("habits", Habits.board(c, 28)).put("essays", Essays.stats(c));   // the payoff
            return out;
        } catch (Exception e) {
            return Desk.err("The phone couldn't save that.");
        }
    }

    private static void done(Context c, String d, String how) {
        SharedPreferences.Editor e = p(c).edit().putString("a_" + d, how);
        String old = day(-40);
        for (String k : p(c).getAll().keySet())                     // forget days over a month old
            if ((k.startsWith("a_") || k.startsWith("later_") || k.startsWith("pc_")) && k.substring(k.indexOf('_') + 1).compareTo(old) < 0) e.remove(k);
        e.apply();
    }

    private static java.util.List<String> toList(JSONArray a) {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(a.optString(i));
        return l;
    }
}
