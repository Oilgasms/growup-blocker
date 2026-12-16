package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The APPS page's "?" box. Answers right on the phone so you don't open a browser:
 *   250*1.05          math          = 262.5
 *   15% of 80         math          = 12
 *   40 usd cad        currency      = 54.72 cad   (rates cached, work offline from the last fetch)
 *   10 km mi / -30 c  units         = 6.21 mi / -22 °f
 *   define ephemeral  dictionary
 *   anything else     Wikipedia's summary (single words also get the dictionary)
 */
final class Ask {
    private Ask() {}

    static final class Answer {
        String kind = "", title = "";
        final List<String> lines = new ArrayList<String>();
        Answer(String kind, String title) { this.kind = kind; this.title = title; }

        String encode() {
            StringBuilder b = new StringBuilder(kind).append('\t').append(title);
            for (String l : lines) b.append('\n').append(l.replace('\n', ' '));
            return b.toString();
        }

        static Answer decode(String s) {
            if (s == null || s.isEmpty()) return null;
            String[] parts = s.split("\n");
            int tab = parts[0].indexOf('\t');
            if (tab < 0) return null;
            Answer a = new Answer(parts[0].substring(0, tab), parts[0].substring(tab + 1));
            for (int i = 1; i < parts.length; i++) a.lines.add(parts[i]);
            return a;
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("ask", Context.MODE_PRIVATE);
    }

    static Answer last(Context c) { return Answer.decode(prefs(c).getString("last", "")); }
    static void save(Context c, Answer a) { prefs(c).edit().putString("last", a == null ? "" : a.encode()).apply(); }

    // ------------------------------------------------------------------ instant (no network)
    /** What the box can say while you type: math, units, or currency from cached rates. Null if nothing. */
    static String preview(Context c, String q) {
        Tape.Entry t = Tape.next(c, q);
        boolean onTape = !Tape.entries(c).isEmpty();
        if (t != null && !t.what.matches("^\\s*[0-9(.].*")) return "tape → " + fmt(t.after);  // "*1.15": on the total
        Answer a = local(c, q, false);
        if (a != null && t != null && onTape) return a.title + "   · tape " + fmt(t.after);
        return a == null ? null : a.title;
    }

    /** Math or a conversion; currency uses cached rates (and fetches them when allowed). */
    static Answer local(Context c, String q, boolean network) {
        q = q.trim();
        if (q.isEmpty()) return null;
        Double m = math(q);
        if (m != null) return new Answer("MATH", "= " + fmt(m));
        return convert(c, q, network);
    }

    /** The whole answer for Enter: may use the network, so call it off the main thread. */
    static Answer answer(Context c, String q) {
        q = q.trim();
        if (q.isEmpty()) return null;
        Answer tape = Tape.enter(c, q);                              // math runs onto the adding-machine tape
        if (tape != null) return tape;
        try {
            if (q.startsWith("place:")) {                            // one place from the directory
                Answer pl = Directory.place(c, q.substring(6));
                if (pl != null) return pl;
            }
            String near = Directory.match(q);
            if (near != null) return Directory.answer(c, near);
        } catch (Exception e) {
            return none(q, "offline? couldn't look up what's near");
        }
        Answer a = local(c, q, true);
        if (a != null) { a.lines.add(0, q); return a; }
        String lower = q.toLowerCase(Locale.US);
        try {
            if (lower.startsWith("define ")) {
                Answer d = define(q.substring(7).trim());
                return d != null ? d : none(q, "no definition found");
            }
            boolean wikiOnly = lower.startsWith("wiki ");
            if (wikiOnly) q = q.substring(5).trim();
            Lookup.Hit hit = null;
            try { hit = Lookup.wikipedia(q); } catch (Exception ignored) {}
            if (hit == null || hit.qid == null) {                // Wikipedia busy: Wikidata can still find it
                String qid = null;
                try { qid = Lookup.searchQid(q); } catch (Exception ignored) {}
                if (qid != null) {
                    if (hit == null) { hit = new Lookup.Hit(); hit.title = q; }
                    hit.qid = qid;
                }
            }
            if (hit != null && hit.qid != null) {                 // a person, film or show: the full card
                try {
                    Answer card = Lookup.card(c, hit);
                    if (card != null) return card;
                } catch (Exception ignored) {}
            }
            java.util.regex.Matcher work = java.util.regex.Pattern.compile("^(.+?)\\s+(\\d{4})\\s+(film|tv series|book|album)$").matcher(q);
            if (work.find()) {                                    // a title from a card's link: find exactly that one
                try {
                    String qid = Lookup.findWork(work.group(1), Integer.parseInt(work.group(2)), work.group(3));
                    if (qid != null) {
                        Lookup.Hit h = new Lookup.Hit();
                        h.title = work.group(1);
                        h.qid = qid;
                        if (hit != null && qid.equals(hit.qid)) h = hit;
                        Answer card = Lookup.card(c, h);
                        if (card != null) return card;
                    }
                } catch (Exception ignored) {}
            }
            Answer w = null;
            if (hit != null && !hit.extract.isEmpty()) {
                w = new Answer("WIKIPEDIA", hit.title);
                if (hit.extract.endsWith("may refer to:")) w.lines.add("several meanings — add a word or two");
                else Lookup.prose(w.lines, hit.extract, 3, 420);
            }
            Answer d = null;
            if (!wikiOnly && !q.contains(" ")) try { d = define(q); } catch (Exception ignored) {}
            if (d != null && w != null) {                     // a word: definition, then the article's opening
                d.lines.add("");
                d.lines.add("#WIKIPEDIA · " + w.title.toUpperCase(Locale.US));
                Lookup.prose(d.lines, hit.extract, 2, 300);
                if (hit.thumb != null && Lookup.picture(c, hit.thumb)) d.lines.add(0, "@");
                return d;
            }
            if (d != null) return d;
            if (w != null) {                                  // anything else: the article's top picture too
                if (hit.thumb != null && Lookup.picture(c, hit.thumb)) w.lines.add(0, "@");
                return w;
            }
            return none(q, "nothing found");
        } catch (Exception e) {
            return none(q, "offline? couldn't look that up");
        }
    }

    private static Answer none(String q, String why) {
        Answer a = new Answer("ASK", q);
        a.lines.add(why);
        return a;
    }

    // ------------------------------------------------------------------ math
    /** Null unless q is arithmetic with at least one operator or function. */
    static Double math(String q) {
        String s = q.toLowerCase(Locale.US).replace("×", "*").replace("÷", "/").replace("−", "-")
                .replaceAll("(\\d),(\\d{3})", "$1$2").replaceAll("\\s+of\\s+", "*")
                .replaceAll("(?<=[\\d)\\s])x(?=[\\s\\d(])", "*").replace("=", "").trim();
        if (!s.matches("[0-9.+\\-*/^%() a-z]+")) return null;
        if (!s.matches(".*([+*/^%]|\\d\\s*-|\\)\\s*-|sqrt|pi).*")) return null;
        try {
            Parser p = new Parser(s);
            double v = p.expr();
            p.skip();
            if (p.i != s.length() || Double.isNaN(v) || Double.isInfinite(v)) return null;
            return v;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static final class Parser {
        final String s;
        int i;
        Parser(String s) { this.s = s; }

        void skip() { while (i < s.length() && s.charAt(i) == ' ') i++; }
        boolean eat(char ch) { skip(); if (i < s.length() && s.charAt(i) == ch) { i++; return true; } return false; }
        boolean eat(String w) { skip(); if (s.startsWith(w, i)) { i += w.length(); return true; } return false; }

        double expr() {
            double v = term();
            while (true) {
                if (eat('+')) v += term();
                else if (eat('-')) v -= term();
                else return v;
            }
        }

        double term() {
            double v = power();
            while (true) {
                if (eat('*')) v *= power();
                else if (eat('/')) v /= power();
                else return v;
            }
        }

        double power() {
            double v = unary();
            if (eat('^')) v = Math.pow(v, power());
            return v;
        }

        double unary() {
            if (eat('-')) return -unary();
            if (eat('+')) return unary();
            double v = primary();
            while (eat('%')) v /= 100;
            return v;
        }

        double primary() {
            if (eat('(')) { double v = expr(); if (!eat(')')) throw new RuntimeException(); return v; }
            if (eat("sqrt")) return Math.sqrt(primary());
            if (eat("pi")) return Math.PI;
            skip();
            int st = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (st == i) throw new RuntimeException();
            return Double.parseDouble(s.substring(st, i));
        }
    }

    static String fmt(double v) {
        if (Math.abs(v) >= 1e15) return String.format(Locale.US, "%.4g", v);
        DecimalFormat f = new DecimalFormat(Math.abs(v) < 1 ? "#,##0.######" : "#,##0.####");
        String out = f.format(v);
        return out.equals("-0") ? "0" : out;
    }

    // ------------------------------------------------------------------ units + currency
    private static final Map<String, Object[]> UNITS = new HashMap<String, Object[]>();   // name -> {dim, toBase}
    private static final Map<String, String> PAIR = new HashMap<String, String>();        // default "to"
    private static void unit(String dim, double f, String... names) {
        for (String n : names) UNITS.put(n, new Object[]{dim, f, names[0]});
    }
    private static void pair(String a, String b) { PAIR.put(a, b); PAIR.put(b, a); }
    static {
        unit("len", 0.001, "mm"); unit("len", 0.01, "cm"); unit("len", 1, "m", "meter", "meters", "metre", "metres");
        unit("len", 1000, "km", "kms"); unit("len", 0.0254, "in", "inch", "inches"); unit("len", 0.3048, "ft", "foot", "feet");
        unit("len", 0.9144, "yd", "yard", "yards"); unit("len", 1609.344, "mi", "mile", "miles");
        unit("mass", 1, "g", "gram", "grams"); unit("mass", 1000, "kg", "kgs", "kilo", "kilos");
        unit("mass", 453.59237, "lb", "lbs", "pound", "pounds"); unit("mass", 28.349523, "oz", "ounce", "ounces");
        unit("vol", 1, "ml"); unit("vol", 1000, "l", "liter", "liters", "litre", "litres");
        unit("vol", 3785.4118, "gal", "gallon", "gallons"); unit("vol", 236.588, "cup", "cups");
        unit("vol", 14.786765, "tbsp"); unit("vol", 4.928922, "tsp"); unit("vol", 29.57353, "floz");
        unit("speed", 1, "kmh", "km/h", "kph"); unit("speed", 1.609344, "mph");
        unit("temp", 0, "c", "°c", "celsius"); unit("temp", 0, "f", "°f", "fahrenheit"); unit("temp", 0, "k", "kelvin");
        pair("km", "mi"); pair("kg", "lb"); pair("c", "f"); pair("l", "gal"); pair("cm", "in"); pair("m", "ft");
        pair("kmh", "mph"); pair("g", "oz"); pair("ml", "floz"); pair("mm", "in");
    }

    private static final String CURRENCIES = " usd cad eur gbp jpy aud nzd chf cny mxn inr krw sek nok dkk hkd sgd thb php isk "
            + "brl zar pln czk huf try ils twd idr myr vnd ";
    private static final Pattern CONV = Pattern.compile(
            "^(-?[\\d.,]+)\\s*([a-z°$€£/]+)(?:\\s*(?:to|in|into|->|=|>)?\\s*([a-z°$€£/]+))?$");

    private static String canon(String u) {
        u = u.toLowerCase(Locale.US);
        if (u.equals("$") || u.equals("dollars") || u.equals("bucks")) return "cad";
        if (u.equals("€") || u.equals("euro") || u.equals("euros")) return "eur";
        if (u.equals("£") || u.equals("pounds sterling")) return "gbp";
        if (u.equals("yen")) return "jpy";
        if (u.equals("us$")) return "usd";
        Object[] x = UNITS.get(u);
        if (x != null) return (String) x[2];                 // "miles" -> "mi"
        return u;
    }

    private static boolean isCur(String u) { return CURRENCIES.contains(" " + u + " "); }

    static Answer convert(Context c, String q, boolean network) {
        Matcher m = CONV.matcher(q.toLowerCase(Locale.US).trim());
        if (!m.find()) return null;
        double v;
        try { v = Double.parseDouble(m.group(1).replace(",", "")); } catch (Exception e) { return null; }
        String from = canon(m.group(2));
        String to = m.group(3) != null ? canon(m.group(3)) : null;
        if (isCur(from) || (to != null && isCur(to))) {
            if (to == null) to = from.equals("cad") ? "usd" : "cad";
            if (!isCur(from) || !isCur(to)) return null;
            JSONObject rates = rates(c, network);
            if (rates == null) {
                if (!network) return null;
                Answer a = new Answer("CONVERT", "no rates yet — go online once");
                return a;
            }
            double rf = rates.optDouble(from.toUpperCase(Locale.US), Double.NaN), rt = rates.optDouble(to.toUpperCase(Locale.US), Double.NaN);
            if (Double.isNaN(rf) || Double.isNaN(rt) || rf == 0) return null;
            Answer a = new Answer("CONVERT", "= " + money(v * rt / rf) + " " + to);
            a.lines.add("1 " + from + " = " + fmt(rt / rf) + " " + to + " · rates " + ratesDay(c));
            return a;
        }
        Object[] uf = UNITS.get(from);
        if (uf == null) return null;
        if (to == null) to = PAIR.get(from);
        Object[] ut = to == null ? null : UNITS.get(to);
        if (ut == null || !uf[0].equals(ut[0])) return null;
        double out;
        if (uf[0].equals("temp")) {
            double k = from.equals("c") ? v + 273.15 : from.equals("f") ? (v - 32) * 5 / 9 + 273.15 : v;
            out = to.equals("c") ? k - 273.15 : to.equals("f") ? (k - 273.15) * 9 / 5 + 32 : k;
            return new Answer("CONVERT", "= " + fmt(Math.round(out * 10) / 10.0) + (to.equals("k") ? " k" : " °" + to));
        }
        out = v * (Double) uf[1] / (Double) ut[1];
        return new Answer("CONVERT", "= " + fmt(Math.abs(out) >= 100 ? Math.round(out * 10) / 10.0 : Math.round(out * 100) / 100.0) + " " + to);
    }

    private static String money(double v) {
        return new DecimalFormat("#,##0.00").format(v);
    }

    /** USD-based rates, cached; refreshed when network is allowed and they're over 6 hours old. */
    private static JSONObject rates(Context c, boolean network) {
        SharedPreferences p = prefs(c);
        String cached = p.getString("fx", "");
        long at = p.getLong("fx_at", 0);
        if (network && System.currentTimeMillis() - at > 6 * 3600_000L) {
            try {
                String body = get("https://open.er-api.com/v6/latest/USD");
                JSONObject r = body == null ? null : new JSONObject(body).optJSONObject("rates");
                if (r == null) {
                    body = get("https://api.frankfurter.app/latest?from=USD");
                    r = body == null ? null : new JSONObject(body).optJSONObject("rates");
                    if (r != null) r.put("USD", 1.0);
                }
                if (r != null) {
                    p.edit().putString("fx", r.toString()).putLong("fx_at", System.currentTimeMillis()).apply();
                    return r;
                }
            } catch (Exception ignored) {
            }
        }
        try { return cached.isEmpty() ? null : new JSONObject(cached); } catch (Exception e) { return null; }
    }

    private static String ratesDay(Context c) {
        long at = prefs(c).getLong("fx_at", 0);
        return new SimpleDateFormat("d MMM", Locale.US).format(new Date(at)).toLowerCase(Locale.US);
    }

    // ------------------------------------------------------------------ look ups
    static Answer define(String word) throws Exception {
        if (word.isEmpty() || word.contains(" ")) return null;
        String body = get("https://api.dictionaryapi.dev/api/v2/entries/en/" + URLEncoder.encode(word.toLowerCase(Locale.US), "UTF-8"));
        if (body == null || !body.trim().startsWith("[")) return null;
        JSONArray arr = new JSONArray(body);
        if (arr.length() == 0) return null;
        JSONObject e = arr.getJSONObject(0);
        String title = e.optString("word", word);
        String ph = e.optString("phonetic", "");
        Answer a = new Answer("DEFINE", title + (ph.isEmpty() ? "" : "  " + ph));
        int n = 0;
        for (int i = 0; i < arr.length() && n < 3; i++) {
            JSONArray ms = arr.getJSONObject(i).optJSONArray("meanings");
            for (int j = 0; ms != null && j < ms.length() && n < 3; j++) {
                JSONObject mm = ms.getJSONObject(j);
                JSONArray ds = mm.optJSONArray("definitions");
                if (ds == null || ds.length() == 0) continue;
                a.lines.add(mm.optString("partOfSpeech", "") + " · " + ds.getJSONObject(0).optString("definition", ""));
                n++;
            }
        }
        return a.lines.isEmpty() ? null : a;
    }

    static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(15000);
        con.setRequestProperty("User-Agent", Lookup.UA);
        if (con.getResponseCode() != 200) return null;
        InputStream in = con.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString("UTF-8");
    }
}
