package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * ALMANAC: the charts from the Yukon town, printed like a receipt. Lifts (every one done five times
 * or more), runs, rides, the commute and its temperature, sports, weight, the Bible, books, films and
 * active days come from the town's data/almanac.json (a link set in Settings); screen time is read
 * on the phone and never leaves it. The last copy is kept, so it works offline.
 */
public class AlmanacActivity extends ToolActivity {
    static final String PREF_URL = "url_almanac", PREF_HEAD = "almanac_head";
    private static final String[] DOW = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
    private static final String[] MON = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};

    private JSONObject A;                                // the almanac, or null
    private ScreenTime.History st;                       // null until read
    private String page = "index", note = "", error = null;
    private int liftIx = 0;
    private final Map<String, Integer> cursors = new HashMap<String, Integer>();
    private LocalDate today;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        today = LocalDate.now();
        A = load(cache(this));
        render();
        final String url = url(this);
        File f = cache(this);
        if (url != null && (A == null || System.currentTimeMillis() - f.lastModified() > 20 * 60000L)) {
            note = "fetching…";
            sub(subLine());
            new Thread(new Runnable() { public void run() { fetch(url); } }).start();
        }
        new Thread(new Runnable() {
            public void run() {
                final ScreenTime.History hh = ScreenTime.history(AlmanacActivity.this, 14);
                h.post(new Runnable() { public void run() { st = hh; if (page.equals("index") || page.equals("screen")) render(); } });
            }
        }).start();
    }

    private void refetch() {
        final String url = url(this);
        if (url == null) return;
        error = null;
        note = "fetching…";
        if (page.equals("index")) render();
        new Thread(new Runnable() { public void run() { fetch(url); } }).start();
    }

    @Override
    protected void onRestart() {                         // back from Settings with a new link
        super.onRestart();
        if (A == null && url(this) != null) refetch();
        else if (page.equals("index") || page.equals("screen")) {
            new Thread(new Runnable() {
                public void run() {
                    final ScreenTime.History hh = ScreenTime.history(AlmanacActivity.this, 14);
                    h.post(new Runnable() { public void run() { st = hh; if (page.equals("index") || page.equals("screen")) render(); } });
                }
            }).start();
        }
    }

    // ------------------------------------------------------------------ data in

    static String url(Context c) {
        String u = c.getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).getString(PREF_URL, "").trim();
        u = u.replaceAll("\\s+", "");
        if (u.isEmpty()) return null;
        if (u.endsWith(".json")) return u.startsWith("http") ? u : "https://" + u;
        // Any way of writing the repo: name/yukon, github.com/name/yukon (any link into it), name.github.io/yukon.
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("github\\.com/([\\w.-]+)/([\\w-]+)").matcher(u);
        if (!m.find()) {
            m = java.util.regex.Pattern.compile("([\\w-]+)\\.github\\.io/([\\w-]+)").matcher(u);
            if (!m.find()) {
                m = java.util.regex.Pattern.compile("^(?:https?://)?([\\w.-]+)/([\\w-]+)/?$").matcher(u);
                if (!m.find()) return u.startsWith("http") ? u : "https://" + u;
            }
        }
        return "https://raw.githubusercontent.com/" + m.group(1) + "/" + m.group(2) + "/main/data/almanac.json";
    }

    static File cache(Context c) { return new File(c.getFilesDir(), "almanac.json"); }

    private static JSONObject load(File f) {
        if (!f.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] buf = new byte[(int) f.length()];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            in.close();
            return new JSONObject(new String(buf, 0, n, "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    private void fetch(String url) {
        String body = null, why = null;
        try {
            java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(20000);
            con.setRequestProperty("User-Agent", "GrowUpLauncher (Android)");
            int code = con.getResponseCode();
            if (code != 200) why = "the link answered " + code + (code == 404 ? " (not found: check the repo name)" : "");
            else {
                java.io.InputStream in = con.getInputStream();
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                in.close();
                body = bos.toString("UTF-8");
            }
        } catch (Exception e) {
            why = "no connection (" + e.getClass().getSimpleName() + ")";
        }
        JSONObject o = null;
        if (body != null) try { o = new JSONObject(body); } catch (Exception e) { why = "that link isn’t an almanac file"; }
        final String reason = why;
        final JSONObject got = o;
        if (got != null) {
            try {
                FileOutputStream out = new FileOutputStream(cache(this));
                out.write(body.getBytes("UTF-8"));
                out.close();
            } catch (Exception ignored) {}
            getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).edit()
                    .putString(PREF_HEAD, got.optJSONArray("lifts") == null ? "open ▸" : got.optJSONArray("lifts").length() + " lifts").apply();
        }
        h.post(new Runnable() {
            public void run() {
                if (got != null) { A = got; note = ""; render(); }
                else if (A == null) { note = ""; error = reason; if (page.equals("index")) render(); }
                else { note = "offline · last copy"; sub(subLine()); }
            }
        });
    }

    /** For the TOOLS row. */
    static String status(Context c) {
        if (url(c) == null) return "set up ▸";
        return c.getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).getString(PREF_HEAD, "open ▸");
    }

    private JSONArray arr(String k) {
        JSONArray a = A == null ? null : A.optJSONArray(k);
        return a == null ? new JSONArray() : a;
    }

    private static JSONArray at(JSONArray a, int i) { JSONArray r = a.optJSONArray(i); return r == null ? new JSONArray() : r; }

    private static LocalDate date(String s) {
        try { return LocalDate.parse(s.substring(0, 10)); } catch (Exception e) { return null; }
    }

    private static String day(LocalDate d) {
        return d == null ? "" : DOW[d.getDayOfWeek().getValue() - 1] + " " + d.getDayOfMonth() + " " + MON[d.getMonthValue() - 1];
    }

    private static String shortDay(LocalDate d) { return d == null ? "" : MON[d.getMonthValue() - 1] + " " + d.getDayOfMonth(); }

    private static String num(double v) {
        if (Math.abs(v - Math.round(v)) < 0.05) return String.valueOf(Math.round(v));
        return String.format(Locale.US, "%.1f", v);
    }

    private static String stars(double s) {
        if (Double.isNaN(s)) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < (int) s; i++) b.append('★');
        if (s - (int) s >= 0.5) b.append('½');
        return b.toString();
    }

    private LocalDate monday(LocalDate d) { return d.minusDays(d.getDayOfWeek().getValue() - 1); }

    /** Sums (or counts, when vi < 0) by week, the last n weeks, this week last. */
    private float[] weeks(JSONArray rows, int di, int vi, int n) {
        float[] out = new float[n];
        LocalDate now = monday(today);
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = at(rows, i);
            LocalDate d = date(r.optString(di));
            if (d == null) continue;
            long w = ChronoUnit.WEEKS.between(monday(d), now);
            if (w < 0 || w >= n) continue;
            out[(int) (n - 1 - w)] += vi < 0 ? 1 : (float) r.optDouble(vi, 0);
        }
        return out;
    }

    private String[] weekLabels(int n) {
        String[] l = new String[n];
        LocalDate now = monday(today);
        for (int i = 0; i < n; i += 4) l[i] = shortDay(now.minusWeeks(n - 1 - i));
        return l;
    }

    private float[] months(JSONArray rows, int di, int vi, int n) {
        float[] out = new float[n];
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = at(rows, i);
            LocalDate d = date(r.optString(di));
            if (d == null) continue;
            long m = (today.getYear() - d.getYear()) * 12L + today.getMonthValue() - d.getMonthValue();
            if (m < 0 || m >= n) continue;
            out[(int) (n - 1 - m)] += vi < 0 ? 1 : (float) r.optDouble(vi, 0);
        }
        return out;
    }

    private String[] monthLabels(int n) {
        String[] l = new String[n];
        for (int i = 0; i < n; i++) l[i] = MON[today.minusMonths(n - 1 - i).getMonthValue() - 1];
        return l;
    }

    private static float sum(float[] v) { float s = 0; for (float x : v) s += x; return s; }

    private static String liftTitle(String n) {
        StringBuilder b = new StringBuilder();
        for (String w : n.split(" ")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            if (w.equals("db") || w.equals("ohp") || w.equals("rdl")) b.append(w.toUpperCase(Locale.US));
            else b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ pages

    private String subLine() {
        String up = "";
        if (A != null) {
            LocalDate u = date(A.optString("updated"));
            up = u == null ? "" : "updated " + shortDay(u);
        }
        String s = up + (note.isEmpty() ? "" : (up.isEmpty() ? "" : " · ") + note);
        return s;
    }

    private void render() {
        View f = getCurrentFocus();
        Object keep = f == null ? null : f.getTag();
        switch (page) {
            case "lifts": lifts(); break;
            case "lift": lift(); break;
            case "runs": activities("runs", "Runs", true); break;
            case "rides": activities("rides", "Rides", false); break;
            case "commute": commute(); break;
            case "sports": sports(); break;
            case "weight": weight(); break;
            case "screen": screen(); break;
            case "bible": bible(); break;
            case "books": books(); break;
            case "films": films(); break;
            case "active": active(); break;
            default: index();
        }
        focus(keep);
    }

    private void focus(Object tag) {
        View v = tag == null ? null : body.findViewWithTag(tag);
        if (v == null) {
            for (int i = 0; i < body.getChildCount() && v == null; i++) {
                View c = body.getChildAt(i);
                if (c.isFocusable() && c.getTag() != null && !"back".equals(c.getTag())) v = c;
            }
        }
        if (v != null) v.requestFocus();
        scroll.scrollTo(0, 0);
        if (v != null && v.getTop() > scroll.getHeight() / 2) {
            final View vv = v;
            scroll.post(new Runnable() { public void run() { scroll.scrollTo(0, Math.max(0, vv.getTop() - scroll.getHeight() / 3)); } });
        }
    }

    private void go(String p, String from) {
        page = p;
        render();
    }

    @Override
    public void onBackPressed() {
        if (page.equals("index")) { super.onBackPressed(); return; }
        String from = page;
        page = page.equals("lift") ? "lifts" : "index";
        render();
        View v = body.findViewWithTag(from.equals("lift") ? "lift:" + liftIx : "page:" + from);
        if (v != null) focus(v.getTag());
    }

    private View.OnClickListener open(final String p) {
        return new View.OnClickListener() { public void onClick(View v) { go(p, null); } };
    }

    private void index() {
        top("Almanac", subLine());
        if (A == null) {
            para(url(this) == null
                    ? "Add the Yukon repo in Settings."
                    : error == null ? "Fetching…"
                    : "Couldn’t fetch: " + error + "\n" + url(this), FADE, 10.5f);
            if (url(this) != null && error != null) button("TRY AGAIN", new View.OnClickListener() {
                public void onClick(View v) { refetch(); }
            }, "again");
            button("SETTINGS ▸", new View.OnClickListener() {
                public void onClick(View v) { startActivity(new Intent(AlmanacActivity.this, SettingsActivity.class)); }
            }, "settings");
        } else {
            label("BODY");
            JSONArray lifts = arr("lifts"), runs = arr("runs"), rides = arr("rides"), com = arr("commute"), sp = arr("sports"), wt = arr("weight");
            sparkRow("lifts", spark(weeks(arr("sessions"), 0, 1, 12), true), lifts.length() + " lifts ▸", open("lifts"), "page:lifts");
            float km = 0;
            for (int i = 0; i < runs.length(); i++) km += at(runs, i).optDouble(1, 0);
            sparkRow("runs", spark(weeks(runs, 0, 1, 12), true), Math.round(km) + " km ▸", open("runs"), "page:runs");
            sparkRow("rides", spark(weeks(rides, 0, 1, 12), true), rides.length() + " rides ▸", open("rides"), "page:rides");
            sparkRow("commute", spark(weeks(com, 0, -1, 12), true), com.length() + " days ▸", open("commute"), "page:commute");
            sparkRow("sports", spark(weeks(sp, 0, -1, 12), true), sp.length() + " games ▸", open("sports"), "page:sports");
            if (wt.length() > 0) {
                float[] w = new float[wt.length()];
                for (int i = 0; i < w.length; i++) w[i] = (float) at(wt, i).optDouble(1, 0);
                sparkRow("weight", spark(w, false), num(w[w.length - 1]) + " lb ▸", open("weight"), "page:weight");
            }
        }
        label("MIND");
        if (!ScreenTime.allowed(this)) {
            sparkRow("screen time", null, "allow ▸", new View.OnClickListener() {
                public void onClick(View v) { startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
            }, "page:screen");
        } else {
            float[] m = minutes();
            sparkRow("screen time", m == null ? null : spark(m, true),
                    st == null ? "… ▸" : ScreenTime.format(st.days[st.days.length - 1]) + " ▸", open("screen"), "page:screen");
        }
        if (A != null) {
            JSONArray bi = arr("bible"), bo = arr("books"), fi = arr("films");
            float[] bw = weeks(bi, 0, 1, 12);
            sparkRow("bible", spark(bw, true), Math.round(bw[11]) + " this wk ▸", open("bible"), "page:bible");
            sparkRow("books", spark(months(bo, 0, 2, 6), true), bo.length() + " read ▸", open("books"), "page:books");
            sparkRow("films", spark(months(fi, 0, -1, 6), true), fi.length() + " films ▸", open("films"), "page:films");
            label("WEEK");
            float[] act = activeDays(14);
            sparkRow("active days", spark(act, true), Math.round(sum(act)) + " of 14 ▸", open("active"), "page:active");
        }
    }

    private float[] minutes() {
        if (st == null) return null;
        float[] m = new float[st.days.length];
        for (int i = 0; i < m.length; i++) m[i] = st.days[i] / 60000f;
        return m;
    }

    private Set<LocalDate> activeSet() {
        Set<LocalDate> s = new HashSet<LocalDate>();
        JSONArray a = arr("active");
        for (int i = 0; i < a.length(); i++) { LocalDate d = date(a.optString(i)); if (d != null) s.add(d); }
        return s;
    }

    private float[] activeDays(int n) {
        Set<LocalDate> s = activeSet();
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = s.contains(today.minusDays(n - 1 - i)) ? 1 : 0;
        return out;
    }

    // --- lifts

    private void lifts() {
        JSONArray L = arr("lifts");
        top("Lifts", L.length() + " lifts");
        for (int i = 0; i < L.length(); i++) {
            JSONObject o = L.optJSONObject(i);
            JSONArray s = o.optJSONArray("sets");
            if (s == null || s.length() == 0) continue;
            int from = Math.max(0, s.length() - 20);
            float[] w = new float[s.length() - from];
            for (int k = from; k < s.length(); k++) w[k - from] = (float) at(s, k).optDouble(1, 0);
            JSONArray last = at(s, s.length() - 1);
            final int ix = i;
            sparkRow(liftTitle(o.optString("name")), spark(w, false), num(last.optDouble(1, 0)) + "×" + last.optInt(2),
                    new View.OnClickListener() { public void onClick(View v) { liftIx = ix; go("lift", null); } }, "lift:" + i);
        }
    }

    private void lift() {
        JSONObject o = arr("lifts").optJSONObject(liftIx);
        if (o == null) { page = "lifts"; lifts(); return; }
        final JSONArray s = o.optJSONArray("sets");
        if (s == null || s.length() == 0) { page = "lifts"; lifts(); return; }
        double best = 0;
        for (int i = 0; i < s.length(); i++) best = Math.max(best, at(s, i).optDouble(1, 0));
        top(liftTitle(o.optString("name")), s.length() + " sessions · best " + num(best) + " lb");
        line("lift:" + liftIx, s, 0, 1, new Caption() {
            public String at(int i) {
                JSONArray r = AlmanacActivity.at(s, i);
                return day(date(r.optString(0))) + " · " + num(r.optDouble(1, 0)) + " lb × " + r.optInt(2);
            }
        });
        label("SESSIONS");
        for (int i = s.length() - 1; i >= 0; i--) {
            JSONArray r = at(s, i);
            row(day(date(r.optString(0))), num(r.optDouble(1, 0)) + " lb × " + r.optInt(2), r.optDouble(1, 0) >= best, null, null);
        }
    }

    // --- runs and rides

    private void activities(String key, String title, final boolean pace) {
        JSONArray a = arr(key);
        double km = 0, longest = 0, month = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONArray r = at(a, i);
            double k = r.optDouble(1, 0);
            km += k;
            longest = Math.max(longest, k);
            LocalDate d = date(r.optString(0));
            if (d != null && d.getYear() == today.getYear() && d.getMonthValue() == today.getMonthValue()) month += k;
        }
        top(title, a.length() + " " + key + " · " + Math.round(km) + " km");
        stats(Math.round(km) + "", "km", a.length() + "", key, num(longest), "longest", num(month), "this month");
        label("KM BY WEEK");
        float[] wk16 = weeks(a, 0, 1, 16);
        bars(key, wk16, weekLabels(16), weekly(wk16, "km"));
        label(key.toUpperCase(Locale.US));
        for (int i = a.length() - 1; i >= 0; i--) {
            JSONArray r = at(a, i);
            double k = r.optDouble(1, 0);
            int secs = r.optInt(2), up = r.optInt(3);
            String t = secs >= 3600 ? (secs / 3600) + "h " + (secs % 3600 / 60) + "m" : (secs / 60) + " min";
            String extra = pace && k > 0 ? " · " + (int) (secs / k / 60) + ":" + String.format(Locale.US, "%02d", (int) (secs / k % 60)) + "/km" : " · " + t;
            row(day(date(r.optString(0))), num(k) + " km" + extra + (up > 0 ? " · " + up + " m up" : ""), false, null, null);
        }
    }

    // --- commute

    private void commute() {
        final JSONArray c = arr("commute");
        double km = 0, coldest = 99;
        String coldDay = "";
        LocalDate mon = monday(today);
        int wk = 0;
        JSONArray temps = new JSONArray();
        final List<Integer> idx = new ArrayList<Integer>();
        for (int i = 0; i < c.length(); i++) {
            JSONArray r = at(c, i);
            km += r.optDouble(1, 0);
            LocalDate d = date(r.optString(0));
            if (d != null && !d.isBefore(mon)) wk++;
            if (!r.isNull(2)) {
                double t = r.optDouble(2, 99);
                if (t < coldest) { coldest = t; coldDay = day(d); }
                try { temps.put(new JSONArray().put(r.optString(0)).put(t)); } catch (Exception ignored) {}
                idx.add(i);
            }
        }
        top("Commute", c.length() + " days · " + Math.round(km) + " km");
        stats(Math.round(km) + "", "km", c.length() + "", "days", coldest < 99 ? Math.round(coldest) + "°" : "–", "coldest", wk + "", "this wk");
        label("DAYS BY WEEK");
        float[] cw = weeks(c, 0, -1, 16);
        bars("commute", cw, weekLabels(16), weekly(cw, "days"));
        if (temps.length() > 1) {
            label("MORNING TEMP");
            line("commute", temps, 0, 1, new Caption() {
                public String at(int i) {
                    JSONArray r = AlmanacActivity.at(c, idx.get(i));
                    return day(date(r.optString(0))) + " · " + deg(r, 2) + " in, " + deg(r, 3) + " home";
                }
            });
        }
        label("DAYS");
        for (int i = c.length() - 1; i >= 0; i--) {
            JSONArray r = at(c, i);
            row(day(date(r.optString(0))), num(r.optDouble(1, 0)) + " km" + (r.isNull(2) ? "" : " · " + deg(r, 2) + " / " + deg(r, 3)), false, null, null);
        }
    }

    private static String deg(JSONArray r, int i) { return r.isNull(i) ? "–" : Math.round(r.optDouble(i, 0)) + "°"; }

    // --- sports

    private void sports() {
        JSONArray s = arr("sports");
        Map<String, Integer> by = new HashMap<String, Integer>();
        int month = 0;
        for (int i = 0; i < s.length(); i++) {
            JSONArray r = at(s, i);
            String k = r.optString(1);
            by.put(k, (by.containsKey(k) ? by.get(k) : 0) + 1);
            LocalDate d = date(r.optString(0));
            if (d != null && d.getYear() == today.getYear() && d.getMonthValue() == today.getMonthValue()) month++;
        }
        top("Sports", s.length() + " games · " + by.size() + " kinds");
        stats(s.length() + "", "games", by.size() + "", "kinds", month + "", "this month", "", "");
        label("GAMES BY WEEK");
        float[] sw = weeks(s, 0, -1, 16);
        bars("sports", sw, weekLabels(16), weekly(sw, "games"));
        label("BY SPORT");
        List<Map.Entry<String, Integer>> e = new ArrayList<Map.Entry<String, Integer>>(by.entrySet());
        Collections.sort(e, new java.util.Comparator<Map.Entry<String, Integer>>() {
            public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); }
        });
        for (Map.Entry<String, Integer> x : e) row(x.getKey(), x.getValue() + "", false, null, null);
        label("GAMES");
        for (int i = s.length() - 1; i >= 0; i--) row(day(date(at(s, i).optString(0))), at(s, i).optString(1), false, null, null);
    }

    // --- weight

    private void weight() {
        final JSONArray w = arr("weight");
        if (w.length() == 0) { top("Weight", "no weigh-ins yet"); return; }
        double lo = 999, hi = 0;
        for (int i = 0; i < w.length(); i++) { double v = at(w, i).optDouble(1, 0); lo = Math.min(lo, v); hi = Math.max(hi, v); }
        double now = at(w, w.length() - 1).optDouble(1, 0), first = at(w, 0).optDouble(1, 0);
        top("Weight", w.length() + " weigh-ins · now " + num(now) + " lb");
        stats(num(now), "now", num(lo), "low", num(hi), "high", (now >= first ? "+" : "−") + num(Math.abs(now - first)), "since " + shortDay(date(at(w, 0).optString(0))));
        label("POUNDS");
        line("weight", w, 0, 1, new Caption() {
            public String at(int i) { JSONArray r = AlmanacActivity.at(w, i); return day(date(r.optString(0))) + " · " + num(r.optDouble(1, 0)) + " lb"; }
        });
        label("WEIGH-INS");
        for (int i = w.length() - 1; i >= 0; i--) row(day(date(at(w, i).optString(0))), num(at(w, i).optDouble(1, 0)) + " lb", false, null, null);
    }

    // --- screen time

    private void screen() {
        top("Screen time", "14 days");
        if (!ScreenTime.allowed(this)) {
            para("Needs Usage access.", FADE, 10.5f);
            button("ALLOW ▸", new View.OnClickListener() {
                public void onClick(View v) { startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
            }, "allow");
            return;
        }
        if (st == null) { para("reading…", FADE, 10.5f); return; }
        final long[] dd = st.days;
        final int n = dd.length;
        Integer ci = cursors.get("screen");
        final int sel = ci == null || ci >= n ? n - 1 : ci;
        long wk = 0, prev = 0;
        int seen = 0;
        for (int i = n - 7; i < n; i++) wk += dd[i];
        for (int i = n - 14; i < n - 7; i++) prev += dd[i];
        for (int i = n - 8; i < n - 1; i++) if (dd[i] > 0) seen++;
        long avg = seen == 0 ? 0 : (wk - dd[n - 1]) / seen;
        String vs = prev == 0 ? "–" : (wk >= prev ? "+" : "−") + Math.round(Math.abs(wk - prev) * 100.0 / prev) + "%";
        int pk = st.pickups == null ? -1 : st.pickups[sel];
        stats(ScreenTime.format(dd[sel]).replace(" ", ""), sel == n - 1 ? "today" : DOW[today.minusDays(n - 1 - sel).getDayOfWeek().getValue() - 1],
                ScreenTime.format(avg).replace(" ", ""), "a day", vs, "vs last wk", pk < 0 ? "–" : pk + "", "unlocks");
        label("MINUTES A DAY");
        String[] l = new String[n];
        for (int i = 0; i < n; i++) l[i] = DOW[today.minusDays(n - 1 - i).getDayOfWeek().getValue() - 1].substring(0, 1);
        final Chart c = bars("screen", minutes(), l, new Caption() {
            public String at(int i) { return day(today.minusDays(n - 1 - i)) + " · " + ScreenTime.format(dd[i]); }
        });
        c.onMove = new Runnable() { public void run() { cursors.put("screen", c.cur); render(); } };
        label("APPS · " + (sel == n - 1 ? "TODAY" : day(today.minusDays(n - 1 - sel)).toUpperCase(Locale.US)));
        List<Map.Entry<String, long[]>> apps = new ArrayList<Map.Entry<String, long[]>>(st.apps.entrySet());
        Collections.sort(apps, new java.util.Comparator<Map.Entry<String, long[]>>() {
            public int compare(Map.Entry<String, long[]> a, Map.Entry<String, long[]> b) { return Long.compare(b.getValue()[sel], a.getValue()[sel]); }
        });
        int shown = 0;
        for (Map.Entry<String, long[]> e : apps) {
            long t = e.getValue()[sel];
            if (shown >= 12 || t < 60000) break;
            float[] v = new float[n];
            for (int i = 0; i < n; i++) v[i] = e.getValue()[i];
            String name = st.labels.containsKey(e.getKey()) ? st.labels.get(e.getKey()) : e.getKey();
            sparkRow(name, spark(v, true), ScreenTime.format(t), null, null);
            shown++;
        }
        if (shown == 0) para("nothing", FADE, 10f);
    }

    // --- the mind

    private void bible() {
        JSONArray b = arr("bible");
        int total = 0;
        for (int i = 0; i < b.length(); i++) total += at(b, i).optInt(1);
        float[] w = weeks(b, 0, 1, 12), last14 = new float[14];
        for (int i = 0; i < b.length(); i++) {
            LocalDate d = date(at(b, i).optString(0));
            long ago = d == null ? -1 : ChronoUnit.DAYS.between(d, today);
            if (ago >= 0 && ago < 14) last14[(int) (13 - ago)] += at(b, i).optInt(1);
        }
        top("Bible", total + " chapters");
        stats(total + "", "chapters", Math.round(w[11]) + "", "this wk", num(sum(last14) / 14f), "a day", b.length() + "", "days read");
        label("CHAPTERS BY WEEK");
        bars("bible", w, weekLabels(12), weekly(w, "chapters"));
        label("DAYS");
        for (int i = b.length() - 1; i >= 0; i--) {
            int c = at(b, i).optInt(1);
            row(day(date(at(b, i).optString(0))), c + (c == 1 ? " chapter" : " chapters"), false, null, null);
        }
    }

    private void books() {
        JSONArray b = arr("books");
        int pages = 0, rated = 0, year = 0;
        double st = 0;
        for (int i = 0; i < b.length(); i++) {
            JSONArray r = at(b, i);
            pages += r.optInt(2);
            if (!r.isNull(3)) { st += r.optDouble(3, 0); rated++; }
            LocalDate d = date(r.optString(0));
            if (d != null && d.getYear() == today.getYear()) year++;
        }
        top("Books", b.length() + " read · " + pages + " pages");
        stats(b.length() + "", "read", pages + "", "pages", rated == 0 ? "–" : num(st / rated), "stars", year + "", "this year");
        label("PAGES BY MONTH");
        float[] bm = months(b, 0, 2, 6);
        bars("books", bm, monthLabels(6), monthly(bm, "pages"));
        label("BOOKS");
        for (int i = b.length() - 1; i >= 0; i--) {
            JSONArray r = at(b, i);
            String right = shortDay(date(r.optString(0))) + (r.optInt(2) > 0 ? " · " + r.optInt(2) + " p" : "") + (r.isNull(3) ? "" : " · " + stars(r.optDouble(3, 0)));
            row(r.optString(1), right, false, null, null);
        }
    }

    private void films() {
        JSONArray f = arr("films");
        int rated = 0, re = 0, month = 0;
        double st = 0;
        for (int i = 0; i < f.length(); i++) {
            JSONArray r = at(f, i);
            if (!r.isNull(3)) { st += r.optDouble(3, 0); rated++; }
            if (r.optInt(4) == 1) re++;
            LocalDate d = date(r.optString(0));
            if (d != null && d.getYear() == today.getYear() && d.getMonthValue() == today.getMonthValue()) month++;
        }
        top("Films", f.length() + " films");
        stats(f.length() + "", "films", month + "", "this month", rated == 0 ? "–" : num(st / rated), "stars", re + "", "rewatches");
        label("FILMS BY MONTH");
        float[] fm = months(f, 0, -1, 6);
        bars("films", fm, monthLabels(6), monthly(fm, "films"));
        label("FILMS");
        for (int i = f.length() - 1; i >= 0; i--) {
            JSONArray r = at(f, i);
            row(r.optString(1) + (r.optInt(2) > 0 ? " (" + r.optInt(2) + ")" : ""),
                    shortDay(date(r.optString(0))) + (r.isNull(3) ? "" : " · " + stars(r.optDouble(3, 0))), false, null, null);
        }
    }

    private void active() {
        Set<LocalDate> s = activeSet();
        int weeks = 16;
        LocalDate start = monday(today).minusWeeks(weeks - 1);
        float[] g = new float[weeks * 7];
        for (int i = 0; i < g.length; i++) {
            LocalDate d = start.plusDays(i);
            g[i] = d.isAfter(today) ? -1 : s.contains(d) ? 1 : 0;
        }
        int streak = 0, best = 0, run = 0;
        for (int i = 0; i < g.length; i++) { if (g[i] == 1) { run++; best = Math.max(best, run); } else if (g[i] == 0) run = 0; }
        for (LocalDate d = today; s.contains(d); d = d.minusDays(1)) streak++;
        if (streak == 0) for (LocalDate d = today.minusDays(1); s.contains(d); d = d.minusDays(1)) streak++;
        float[] f14 = activeDays(14);
        int wk = 0;
        for (LocalDate d = monday(today); !d.isAfter(today); d = d.plusDays(1)) if (s.contains(d)) wk++;
        top("Active days", "16 weeks");
        stats(wk + "", "this wk", Math.round(sum(f14)) + "", "of 14", streak + "", "in a row", best + "", "best run");
        label("16 WEEKS");
        Chart c = new Chart(this, d, Chart.GRID);
        c.v = g;
        body.addView(c, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (7 * 13 * d + 4 * d)));
    }

    // ------------------------------------------------------------------ printing helpers

    interface Caption { String at(int i); }

    private Spark spark(float[] v, boolean bars) {
        Spark s = new Spark(this, d);
        s.v = v;
        s.bars = bars;
        return s;
    }

    /** "name    ▁▃▅▇    right" — one press opens it. */
    private LinearLayout sparkRow(String left, Spark sp, String right, View.OnClickListener click, Object tag) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int v = (int) (7 * d);
        r.setPadding(0, v, 0, v);
        TextView l = text(12.5f, INK, false);
        l.setText(left);
        l.setSingleLine(true);
        l.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams((int) (84 * d), (int) (16 * d));
        sl.setMargins((int) (8 * d), 0, (int) (8 * d), 0);
        if (sp != null) r.addView(sp, sl);
        TextView rt = text(10.5f, INK, true);
        rt.setText(right);
        rt.setGravity(Gravity.END);
        rt.setMinWidth((int) (78 * d));
        r.addView(rt);
        if (click != null) { r.setOnClickListener(click); dpad(r, tag); }
        body.addView(r);
        return r;
    }

    /** Four big numbers with a small word under each. */
    private void stats(String... pairs) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            TextView big = text(21, INK, false);
            big.setTypeface(Fonts.display(this));
            big.setText(pairs[i]);
            big.setSingleLine(true);
            TextView small = text(8.5f, FADE, false);
            small.setText(pairs[i + 1]);
            small.setSingleLine(true);
            c.addView(big);
            c.addView(small);
            r.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        body.addView(r);
    }

    /** Bars; ◂ ▸ (or a finger) pick one and the caption under it says what it is. */
    private Chart bars(final String key, float[] v, String[] labels, final Caption cap) {
        if (v == null) return null;
        final Chart c = new Chart(this, d, Chart.BARS);
        c.v = v;
        c.labels = labels;
        Integer cur = cursors.get(key);
        c.cur = cur == null || cur >= v.length ? v.length - 1 : cur;
        c.setFocusable(true);
        c.setTag("chart:" + key);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (96 * d));
        lp.topMargin = (int) (8 * d);
        body.addView(c, lp);
        final TextView t = text(9.5f, INK, true);
        t.setGravity(Gravity.END);
        t.setPadding(0, (int) (3 * d), 0, 0);
        t.setText(cap.at(c.cur));
        c.onMove = new Runnable() { public void run() { cursors.put(key, c.cur); t.setText(cap.at(c.cur)); } };
        body.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return c;
    }

    private Caption weekly(final float[] v, final String unit) {
        return new Caption() {
            public String at(int i) {
                LocalDate m = monday(today).minusWeeks(v.length - 1 - i);
                return "week of " + shortDay(m) + " · " + num(v[i]) + " " + unit;
            }
        };
    }

    private Caption monthly(final float[] v, final String unit) {
        return new Caption() {
            public String at(int i) {
                LocalDate m = today.minusMonths(v.length - 1 - i);
                return MON[m.getMonthValue() - 1] + " " + m.getYear() + " · " + num(v[i]) + " " + unit;
            }
        };
    }

    /** A line through rows[i][di] (a date) and rows[i][vi]; ◂ ▸ walk a cursor along it, the caption says where. */
    private void line(final String key, JSONArray rows, int di, int vi, final Caption cap) {
        int n = rows.length();
        if (n == 0) return;
        final Chart c = new Chart(this, d, Chart.LINE);
        c.xs = new float[n];
        c.v = new float[n];
        for (int i = 0; i < n; i++) {
            JSONArray r = at(rows, i);
            LocalDate dt = date(r.optString(di));
            c.xs[i] = dt == null ? i : dt.toEpochDay();
            c.v[i] = (float) r.optDouble(vi, 0);
        }
        Integer cur = cursors.get(key);
        c.cur = cur == null || cur >= n ? n - 1 : cur;
        c.setFocusable(true);
        c.setTag("chart:" + key);
        final TextView t = text(9.5f, INK, true);
        t.setGravity(Gravity.END);
        t.setText(cap.at(c.cur));
        c.onMove = new Runnable() {
            public void run() { cursors.put(key, c.cur); t.setText(cap.at(c.cur)); }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (170 * d));
        lp.topMargin = (int) (8 * d);
        body.addView(c, lp);
        body.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    // ------------------------------------------------------------------ the little and big charts

    /** A sparkline or tiny bars, ink on paper (paper on ink when its row is picked). */
    static final class Spark extends View {
        float[] v;
        boolean bars;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Spark(Context c, float d) { super(c); this.d = d; setDuplicateParentStateEnabled(true); }

        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (v == null || v.length == 0) return;
            View par = getParent() instanceof View ? (View) getParent() : null;
            p.setColor(isPressed() || isFocused() || (par != null && (par.isFocused() || par.isPressed())) ? PAPER : INK);
            float w = getWidth(), hgt = getHeight(), max = 0, min = Float.MAX_VALUE;
            for (float x : v) { max = Math.max(max, x); min = Math.min(min, x); }
            int n = v.length;
            if (bars) {
                float slot = w / n, bw = Math.max(d, slot * 0.62f);
                p.setStyle(Paint.Style.FILL);
                for (int i = 0; i < n; i++) {
                    float x = i * slot + (slot - bw) / 2;
                    if (v[i] <= 0 || max <= 0) c.drawRect(x, hgt - d, x + bw, hgt, p);
                    else c.drawRect(x, hgt - Math.max(2 * d, v[i] / max * hgt), x + bw, hgt, p);
                }
            } else {
                float span = max - min;
                if (span <= 0) span = 1;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f * d);
                float r = 2.2f * d, px = 0, py = 0;
                for (int i = 0; i < n; i++) {
                    float x = n == 1 ? w - r : r + i * (w - 2 * r) / (n - 1);
                    float y = r + (1 - (v[i] - min) / span) * (hgt - 2 * r);
                    if (i > 0) c.drawLine(px, py, x, y, p);
                    px = x;
                    py = y;
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(px, py, r, p);
            }
        }
    }

    /** The big ones: dotted bars (this one solid), a line with a cursor, or a grid of days. */
    static final class Chart extends View {
        static final int BARS = 0, LINE = 1, GRID = 2;
        final int mode;
        float[] v, xs;
        String[] labels;
        int cur = -1;
        Runnable onMove;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Chart(Context c, float d, int mode) {
            super(c);
            this.d = d;
            this.mode = mode;
            p.setTypeface(Fonts.mono(c));
            p.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 7.5f, c.getResources().getDisplayMetrics()));
        }

        @Override public boolean onKeyDown(int code, KeyEvent e) {
            if (mode != GRID && v != null && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                move(cur + (code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1));
                return true;
            }
            return super.onKeyDown(code, e);
        }

        private void move(int to) {
            to = Math.max(0, Math.min(v.length - 1, to));
            if (to != cur) { cur = to; invalidate(); if (onMove != null) onMove.run(); }
        }

        /** A finger on the chart picks the nearest bar or point; dragging walks along it. */
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (mode == GRID || v == null || v.length == 0) return super.onTouchEvent(e);
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            float x = e.getX();
            int best = 0;
            if (mode == BARS) best = (int) (x / (getWidth() / (float) v.length));
            else {
                float left = 28 * d, right = getWidth() - 6 * d, x0 = xs[0], x1 = Math.max(xs[v.length - 1], x0 + 1), bd = Float.MAX_VALUE;
                for (int i = 0; i < v.length; i++) {
                    float dx = Math.abs(left + (xs[i] - x0) / (x1 - x0) * (right - left) - x);
                    if (dx < bd) { bd = dx; best = i; }
                }
            }
            move(best);
            return true;
        }

        @Override protected void onFocusChanged(boolean f, int dir, android.graphics.Rect r) { super.onFocusChanged(f, dir, r); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            if (v == null || v.length == 0) return;
            if (mode == BARS) bars(c);
            else if (mode == LINE) line(c);
            else grid(c);
        }

        private void bars(Canvas c) {
            int n = v.length;
            float w = getWidth(), lab = labels == null ? 0 : 13 * d, base = getHeight() - lab - d, top = 2 * d, max = 0;
            for (float x : v) max = Math.max(max, x);
            float slot = w / n, bw = slot * 0.72f;
            for (int i = 0; i < n; i++) {
                float x = i * slot + (slot - bw) / 2;
                p.setColor(INK);
                if (v[i] <= 0 || max <= 0) {
                    p.setStyle(Paint.Style.FILL);
                    c.drawRect(x, base - d, x + bw, base, p);
                } else {
                    float y = base - Math.max(3 * d, v[i] / max * (base - top));
                    if (i == (cur >= 0 ? cur : n - 1)) {
                        p.setStyle(Paint.Style.FILL);
                        c.drawRect(x, y, x + bw, base, p);
                    } else {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(0.8f * d);
                        c.drawRect(x, y, x + bw, base, p);
                        p.setStyle(Paint.Style.FILL);
                        float step = 2.6f * d;
                        for (float yy = y + step / 2; yy < base; yy += step)
                            for (float xx = x + step / 2; xx < x + bw; xx += step) c.drawCircle(xx, yy, 0.65f * d, p);
                    }
                }
                if (labels != null && i < labels.length && labels[i] != null) {
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(FADE);
                    float tw = p.measureText(labels[i]);
                    float tx = Math.max(0, Math.min(w - tw, x + bw / 2 - tw / 2));
                    c.drawText(labels[i], tx, getHeight() - 2 * d, p);
                }
            }
            p.setColor(INK);
            p.setStyle(Paint.Style.FILL);
            c.drawRect(0, base, w, base + d, p);
            if (cur >= 0) {                                  // a tick under the picked bar
                float cx = cur * slot + slot / 2;
                c.drawRect(cx - bw / 2, base + 2 * d, cx + bw / 2, base + 3.5f * d, p);
            }
            if (isFocused()) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f * d);
                c.drawRect(new RectF(d, d, getWidth() - d, getHeight() - d), p);
                p.setStyle(Paint.Style.FILL);
            }
        }

        private void line(Canvas c) {
            int n = v.length;
            float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
            for (float x : v) { min = Math.min(min, x); max = Math.max(max, x); }
            float pad = (max - min) * 0.08f + 0.5f;
            float lo = min - pad, hi = max + pad;
            float left = 28 * d, right = getWidth() - 6 * d, top = 8 * d, bot = getHeight() - 8 * d;
            float x0 = xs[0], x1 = xs[n - 1];
            if (x1 <= x0) x1 = x0 + 1;
            p.setStyle(Paint.Style.FILL);
            p.setColor(FADE);
            c.drawText(num(max), 0, top + 4 * d, p);
            c.drawText(num(min), 0, bot, p);
            for (float gy : new float[]{top + (hi - max) / (hi - lo) * (bot - top), top + (hi - min) / (hi - lo) * (bot - top)})
                for (float gx = left; gx < right; gx += 5 * d) c.drawCircle(gx, gy, 0.5f * d, p);
            p.setColor(INK);
            p.setStrokeWidth(1.2f * d);
            float px = 0, py = 0, cx = 0, cy = 0;
            for (int i = 0; i < n; i++) {
                float x = left + (xs[i] - x0) / (x1 - x0) * (right - left);
                float y = top + (hi - v[i]) / (hi - lo) * (bot - top);
                if (i > 0) c.drawLine(px, py, x, y, p);
                if (n <= 60) c.drawCircle(x, y, 2.2f * d, p);
                if (i == cur) { cx = x; cy = y; }
                px = x;
                py = y;
            }
            for (float yy = top - 6 * d; yy < getHeight(); yy += 5 * d) c.drawRect(cx - 0.5f * d, yy, cx + 0.5f * d, yy + 2.5f * d, p);
            c.drawCircle(cx, cy, 4.5f * d, p);
            if (isFocused()) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f * d);
                c.drawRect(new RectF(d, d, getWidth() - d, getHeight() - d), p);
                p.setStyle(Paint.Style.FILL);
            }
        }

        private void grid(Canvas c) {
            int cols = v.length / 7;
            float lab = 14 * d, cell = Math.min((getWidth() - lab) / cols, (getHeight() - 4 * d) / 7);
            String[] dl = {"m", "t", "w", "t", "f", "s", "s"};
            p.setStyle(Paint.Style.FILL);
            for (int r = 0; r < 7; r++) {
                p.setColor(FADE);
                c.drawText(dl[r], 0, r * cell + cell * 0.75f, p);
                for (int k = 0; k < cols; k++) {
                    float val = v[k * 7 + r], x = lab + k * cell, y = r * cell;
                    p.setColor(INK);
                    if (val > 0) c.drawRect(x + cell * 0.12f, y + cell * 0.12f, x + cell * 0.88f, y + cell * 0.88f, p);
                    else if (val == 0) c.drawCircle(x + cell / 2, y + cell / 2, 0.9f * d, p);
                }
            }
        }
    }
}
