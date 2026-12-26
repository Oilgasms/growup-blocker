package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * The LOG tab on the computer page: a day of your workout sheet (the session, each lift, weight, drinks) and
 * that day's four M'Cheyne readings. The phone asks your relay script, which reads and writes the sheets as you.
 * The phone keeps its own copy of every day you look at or save (files/log/2026-12-24.json), and a save that
 * can't get through waits here and goes the next time the log is used, or the launcher is opened.
 */
final class Log {
    private Log() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("log", Context.MODE_PRIVATE); }

    static JSONObject ask(Context c, JSONObject req) throws Exception {
        String u = Relay.url(c);
        if (u == null) throw new IllegalStateException("norelay");
        req.put("v", "sheet").put("t", Relay.param(u, "t"));
        JSONObject r = new JSONObject(Relay.post(u.substring(0, u.indexOf('?')), req.toString(), 40_000));
        if (!r.has("error") || r.has("rv"))                                    // it answered: when, and which script version
            prefs(c).edit().putLong("okAt", System.currentTimeMillis()).putInt("rv", r.optInt("rv", 1)).apply();
        return r;
    }

    /** The relay script this phone needs (relay.gs RELAY_VERSION): drinks, weight, finished books, notes. */
    static final int RELAY_NEEDS = 2;

    /** How the sheets stand: {okAt, waiting (days), books (unsent), old (script needs redeploying)}; null without a relay. */
    static JSONObject status(Context c) {
        if (Relay.url(c) == null) return null;
        try {
            int days = new JSONObject(prefs(c).getString("pending", "{}")).length();
            int rv = prefs(c).getInt("rv", 0);
            return new JSONObject().put("okAt", prefs(c).getLong("okAt", 0)).put("waiting", days)
                    .put("books", unsentBooks(c).size()).put("old", rv > 0 && rv < RELAY_NEEDS);
        } catch (Exception e) { return null; }
    }

    /** One line for the check-in: "✓ in your sheets 4 min ago", "2 days waiting for signal", or the redeploy warning. */
    static String statusLine(Context c) {
        JSONObject s = status(c);
        if (s == null) return "";
        String failed = prefs(c).getString("failed", "");
        if (!failed.isEmpty()) return "! Your sheets didn't take " + failed + " · log that day again (TOOLS ▸ log) once it's fixed.";
        if (s.optBoolean("old")) return "! Your relay script is out of date: drinks, weight and finished books won't reach the sheets. Redeploy relay.gs (Deploy ▸ Manage deployments ▸ edit ▸ New version).";
        int w = s.optInt("waiting"), b = s.optInt("books");
        if (w > 0 || b > 0) return (w > 0 ? w + (w > 1 ? " days" : " day") : "") + (w > 0 && b > 0 ? " and " : "")
                + (b > 0 ? b + (b > 1 ? " finished books" : " finished book") : "") + " waiting for signal · they go when the phone can reach your sheets";
        long at = s.optLong("okAt");
        if (at == 0) return "";
        long min = (System.currentTimeMillis() - at) / 60_000L;
        return "✓ your sheets answered " + (min < 1 ? "just now" : min < 60 ? min + " min ago" : min < 1440 ? (min / 60) + " h ago" : (min / 1440) + (min < 2880 ? " day ago" : " days ago"));
    }

    private static boolean day(String d) { return d != null && d.matches("\\d{4}-\\d{2}-\\d{2}"); }

    /** GET /api/log/day?d=2026-12-24 */
    static JSONObject get(Context c, String d) { return get(c, d, true); }

    /** `lifts` false: without the lift history (the check-in doesn't show it, and it's the slow part). */
    static JSONObject get(Context c, String d, boolean lifts) {
        if (!day(d)) return Desk.err("Which day?");
        flush(c);
        try {
            JSONObject r = ask(c, new JSONObject().put("op", "day").put("d", d).put("nolifts", !lifts));
            if (r.has("error")) return Desk.err(r.optString("error"));
            keep(c, d, r);
            return mark(c, r, d);
        } catch (IllegalStateException e) {
            return Desk.err("Put your relay link on the phone first: APPS > texts on computer > add a relay link.");
        } catch (Exception e) {
            JSONObject had = kept(c, d);                                       // offline: what the phone last saw
            if (had != null) { try { return mark(c, had, d).put("offline", true); } catch (Exception ignored) {} }
            return Desk.err("Couldn't reach your relay script just now. Try again in a minute.");
        }
    }

    /** GET /api/log/week?d=2026-12-21 (a Monday): the sheet's seven rows, every column. */
    static JSONObject week(Context c, String d) {
        if (!day(d)) return Desk.err("Which week?");
        flush(c);
        try {
            JSONObject r = ask(c, new JSONObject().put("op", "week").put("d", d));
            if (r.has("error")) return Desk.err(r.optString("error"));
            keep(c, "week-" + d, r);
            return r;
        } catch (IllegalStateException e) {
            return Desk.err("Put your relay link on the phone first: APPS > texts on computer > add a relay link.");
        } catch (Exception e) {
            JSONObject had = kept(c, "week-" + d);
            if (had != null) { try { return had.put("offline", true); } catch (Exception ignored) {} }
            return Desk.err("Couldn't reach your relay script just now. Try again in a minute.");
        }
    }

    /** POST /api/log/save {d, workout:{field:value…}, colours:{slot:done|rest|missed|""}, bible:{done:[…], notes}} — only what changed. */
    static JSONObject save(Context c, JSONObject in) {
        String d = in.optString("d");
        if (!day(d)) return Desk.err("Which day?");
        try {
            JSONObject req = new JSONObject().put("op", "save").put("d", d);
            if (in.has("workout")) req.put("workout", in.getJSONObject("workout"));
            if (in.has("bible")) req.put("bible", in.getJSONObject("bible"));
            if (in.has("colours")) req.put("colours", in.getJSONObject("colours"));
            if (in.has("cells")) req.put("cells", in.getJSONObject("cells"));
            if (in.has("fills")) req.put("fills", in.getJSONObject("fills"));
            if (in.has("only")) req.put("only", in.optString("only"));
            if (in.optBoolean("nolifts")) req.put("nolifts", true);
            streaks(c, d, req);                                                // what you logged is what counts
            try {
                JSONObject r = ask(c, req);
                if (r.has("error")) return Desk.err(r.optString("error"));
                drop(c, d);
                if (d.equals(prefs(c).getString("failedD", ""))) prefs(c).edit().remove("failed").remove("failedD").apply();   // that day went in after all
                if (!r.has("day")) keep(c, d, r);
                return r.put("saved", true);
            } catch (IllegalStateException e) {
                return Desk.err("Put your relay link on the phone first: APPS > texts on computer > add a relay link.");
            } catch (Exception e) {
                queue(c, d, req);                                              // keep it; it goes later
                return new JSONObject().put("queued", true).put("d", d);
            }
        } catch (Exception e) {
            return Desk.err("The phone couldn't read that.");
        }
    }

    /** A workout marked done, or every reading ticked: the day counts for that streak. */
    private static void streaks(Context c, String d, JSONObject req) {
        JSONObject col = req.optJSONObject("colours"), fills = req.optJSONObject("fills");
        boolean did = false;
        for (JSONObject o : new JSONObject[]{col, fills})
            for (java.util.Iterator<String> it = o == null ? null : o.keys(); it != null && it.hasNext(); )
                did |= "done".equals(o.optString(it.next()));
        if (did) Streaks.markOn(c, "read:workout", d);
        JSONObject b = req.optJSONObject("bible");
        org.json.JSONArray done = b == null ? null : b.optJSONArray("done");
        if (done != null && done.length() > 0) {
            boolean all = true;
            for (int i = 0; i < done.length(); i++) all &= done.optBoolean(i);
            if (all) Streaks.markOn(c, "read:bible", d);
        }
    }

    // ---- saves waiting for the relay (newer edits to the same day fold into the waiting one)
    private static synchronized void queue(Context c, String d, JSONObject req) throws Exception {
        JSONObject all = new JSONObject(prefs(c).getString("pending", "{}"));
        JSONObject had = all.optJSONObject(d);
        if (had != null) {
            for (String part : new String[] { "workout", "bible", "colours", "cells", "fills" }) {
                JSONObject now = req.optJSONObject(part), old = had.optJSONObject(part);
                if (now == null) { if (old != null) req.put(part, old); continue; }
                if (old == null) continue;
                for (Iterator<String> it = old.keys(); it.hasNext(); ) { String k = it.next(); if (!now.has(k)) now.put(k, old.get(k)); }
            }
        }
        all.put(d, req);
        prefs(c).edit().putString("pending", all.toString()).apply();
    }

    private static synchronized void drop(Context c, String d) {
        try {
            JSONObject all = new JSONObject(prefs(c).getString("pending", "{}"));
            all.remove(d);
            prefs(c).edit().putString("pending", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    /** Send any saves that are waiting. Safe from any thread (it does network: not the UI thread). */
    static void flush(Context c) {
        JSONObject all;
        try { all = new JSONObject(prefs(c).getString("pending", "{}")); } catch (Exception e) { return; }
        for (Iterator<String> it = all.keys(); it.hasNext(); ) {
            String d = it.next();
            try {
                JSONObject r = ask(c, all.getJSONObject(d));
                if (!r.has("error")) { drop(c, d); if (!r.has("day")) keep(c, d, r); }
                else { drop(c, d); prefs(c).edit().putString("failed", Checkin.label(d) + ": " + r.optString("error")).putString("failedD", d).apply(); }   // refused, not offline: say so, don't retry forever
            } catch (Exception e) { return; }                                  // still can't: try next time
        }
    }

    private static long lastBookTry;

    static void flushSoon(final Context c) {
        boolean any;
        try { any = new JSONObject(prefs(c).getString("pending", "{}")).length() > 0; } catch (Exception e) { any = false; }
        final boolean saves = any;
        long now = System.currentTimeMillis();
        final java.util.List<String> books = now - lastBookTry > 15 * 60_000L ? unsentBooks(c) : new java.util.ArrayList<>();
        if (!books.isEmpty()) lastBookTry = now;
        if (!saves && books.isEmpty()) return;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            if (saves) flush(app);
            for (String t : books) if (BookTracker.send(app, t) != null) break;   // still can't: try next time
        }, "log-flush").start();
    }

    /** Books finished in the last month that never reached your book tracker (sent while offline, say). */
    static java.util.List<String> unsentBooks(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!BookTracker.setUp(c)) return out;
        JSONArray all = Books.all(c);
        long since = System.currentTimeMillis() - 30L * 86400_000L;
        for (int i = 0; i < all.length(); i++) {
            JSONObject b = all.optJSONObject(i);
            if (b != null && Books.DONE.equals(b.optString("s")) && b.optLong("sheet") == 0 && b.optLong("fin") > since) out.add(b.optString("t"));
        }
        return out;
    }

    private static JSONObject mark(Context c, JSONObject r, String d) throws Exception {
        JSONObject all = new JSONObject(prefs(c).getString("pending", "{}"));
        if (all.has(d)) r.put("pending", all.getJSONObject(d));
        return r;
    }

    // ---- the phone's own copy
    private static File file(Context c, String d) { return new File(new File(c.getFilesDir(), "log"), d + ".json"); }

    private static void keep(Context c, String d, JSONObject r) {
        try {
            org.json.JSONArray lifts = r.optJSONArray("lifts");
            if (lifts == null || lifts.length() == 0) {                         // asked without lifts: keep the ones we had
                JSONObject had = kept(c, d);
                if (had != null && had.optJSONArray("lifts") != null && had.optJSONArray("lifts").length() > 0) r.put("lifts", had.optJSONArray("lifts"));
            }
            File f = file(c, d);
            f.getParentFile().mkdirs();
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(r.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {}
    }

    private static JSONObject kept(Context c, String d) {
        try {
            File f = file(c, d);
            if (!f.exists()) return null;
            return new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) { return null; }
    }
}
