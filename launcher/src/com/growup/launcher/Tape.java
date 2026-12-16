package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The adding-machine tape: math you do in search runs onto a tape with a total at the bottom.
 *   12.50 + 3      adds 15.50 to the tape
 *   +4.25          adds 4.25
 *   *1.15  /3  -2  works on the total (tip, split three ways, take off)
 *   clear          tears it off (it also starts fresh after 3 hours left alone)
 */
final class Tape {
    private Tape() {}

    private static final long FRESH = 3 * 3600_000L;
    private static final Pattern ON_TOTAL = Pattern.compile("^\\s*([+\\-*/x×÷])\\s*(.+)$");

    static final class Entry {
        String what, op;   // op: "+" adds; "*", "/", "-" work on the total
        double value, after;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("tape", Context.MODE_PRIVATE);
    }

    static List<Entry> entries(Context c) {
        List<Entry> out = new ArrayList<Entry>();
        SharedPreferences p = prefs(c);
        if (System.currentTimeMillis() - p.getLong("at", 0) > FRESH) return out;
        for (String line : p.getString("tape", "").split("\n")) {
            String[] f = line.split("\t");
            if (f.length < 4) continue;
            Entry e = new Entry();
            e.what = f[0];
            e.op = f[1];
            try { e.value = Double.parseDouble(f[2]); e.after = Double.parseDouble(f[3]); } catch (NumberFormatException x) { continue; }
            out.add(e);
        }
        return out;
    }

    private static void save(Context c, List<Entry> es) {
        StringBuilder b = new StringBuilder();
        for (Entry e : es) b.append(e.what.replace('\t', ' ')).append('\t').append(e.op).append('\t')
                .append(e.value).append('\t').append(e.after).append('\n');
        prefs(c).edit().putString("tape", b.toString()).putLong("at", System.currentTimeMillis()).apply();
    }

    static double total(List<Entry> es) { return es.isEmpty() ? 0 : es.get(es.size() - 1).after; }

    /** What it would come to (for the box while you type), or null if q isn't for the tape. */
    static Entry next(Context c, String q) {
        q = q.trim();
        if (q.isEmpty()) return null;
        List<Entry> es = entries(c);
        Matcher m = ON_TOTAL.matcher(q);
        if (m.find()) {
            String op = m.group(1);
            Double v = num(m.group(2));
            if (v == null) return null;
            Entry e = new Entry();
            e.what = q;
            double t = total(es);
            if (op.equals("+")) { e.op = "+"; e.value = v; e.after = t + v; }
            else if (es.isEmpty()) return null;                          // nothing to work on yet
            else if (op.equals("-")) { e.op = "-"; e.value = v; e.after = t - v; }
            else if (op.equals("/") || op.equals("÷")) { if (v == 0) return null; e.op = "/"; e.value = v; e.after = t / v; }
            else { e.op = "*"; e.value = v; e.after = t * v; }
            return e;
        }
        Double v = Ask.math(q);                                          // "12.50 + 3": a sum of its own, added on
        if (v == null || v.isNaN() || v.isInfinite()) return null;
        Entry e = new Entry();
        e.what = q;
        e.op = "+";
        e.value = v;
        e.after = total(es) + v;
        return e;
    }

    private static Double num(String s) {
        s = s.trim().replace(",", "").replace("$", "");
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return Ask.math(s); }
    }

    /** Enter in search: run it onto the tape (or tear it off). Null if q isn't for the tape. */
    static Ask.Answer enter(Context c, String q) {
        String s = q.trim().toLowerCase(Locale.US);
        if (s.equals("clear") || s.equals("tape clear") || s.equals("ac") || s.equals("tear off")) {
            if (entries(c).isEmpty() && !s.equals("tape clear")) return null;
            prefs(c).edit().clear().apply();
            Ask.Answer a = new Ask.Answer("TAPE", "= 0");
            a.lines.add(q.trim());
            a.lines.add("~torn off · start a new one");
            return a;
        }
        if (s.equals("tape")) return show(c, "tape");
        Entry e = next(c, q);
        if (e == null) return null;
        List<Entry> es = entries(c);
        es.add(e);
        while (es.size() > 40) es.remove(0);
        save(c, es);
        return show(c, q.trim());
    }

    static Ask.Answer show(Context c, String asked) {
        List<Entry> es = entries(c);
        Ask.Answer a = new Ask.Answer("TAPE", "= " + Ask.fmt(total(es)));
        a.lines.add(asked);
        if (es.isEmpty()) { a.lines.add("~nothing on the tape"); return a; }
        a.lines.add("#TAPE · " + es.size() + (es.size() == 1 ? " LINE" : " LINES"));
        int from = Math.max(0, es.size() - 12);
        if (from > 0) a.lines.add("~… " + from + " more above");
        for (int i = from; i < es.size(); i++) {
            Entry e = es.get(i);
            String mark = e.op.equals("+") ? "+" : e.op.equals("-") ? "−" : e.op.equals("*") ? "×" : "÷";
            String label = e.op.equals("+") && !e.what.replaceAll("^\\+\\s*", "").equals(Ask.fmt(e.value))
                    ? e.what.replaceAll("^\\+\\s*", "").toUpperCase(Locale.US) : "";
            String val = e.op.equals("+") ? Ask.fmt(e.value) + "  +" : mark + " " + Ask.fmt(e.value) + "  → " + Ask.fmt(e.after);
            a.lines.add("=" + (label.length() > 18 ? label.substring(0, 17) + "…" : label) + "|" + val);
        }
        a.lines.add("=TOTAL|" + Ask.fmt(total(es)) + "  T");
        a.lines.add(">{tear off the tape|tape clear}");
        return a;
    }
}
