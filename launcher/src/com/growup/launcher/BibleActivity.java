package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * BIBLE: the whole World English Bible (public domain) on the phone, with M'Cheyne's plan: four readings a
 * day. Read one, press DONE at the end and it's ticked; all four and the day counts toward the streak. Works
 * with no signal at all.
 */
public class BibleActivity extends ToolActivity {
    private static List<String[]> plan;                  // 365 days × 4 refs
    private static List<String[]> books;                 // file, name, chapters

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("bible", MODE_PRIVATE); }

    static String key(Calendar d) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d.getTime()); }

    /** Day of a 365-day year (0-based); 29 Feb reads 28 Feb's. */
    static int dayIndex(Calendar d) {
        int[] start = {0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334};
        int m = d.get(Calendar.MONTH), day = Math.min(d.get(Calendar.DAY_OF_MONTH), m == 1 ? 28 : 31);
        return start[m] + day - 1;
    }

    static synchronized List<String[]> plan(Context c) {
        if (plan == null) {
            plan = new ArrayList<>();
            for (String l : asset(c, "bible/plan.txt", false)) if (!l.isEmpty()) plan.add(l.split("\\|"));
        }
        return plan;
    }

    static synchronized List<String[]> books(Context c) {
        if (books == null) {
            books = new ArrayList<>();
            for (String l : asset(c, "bible/books.txt", false)) if (!l.isEmpty()) books.add(l.split("\t"));
        }
        return books;
    }

    static List<String> asset(Context c, String name, boolean gz) {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                gz ? new GZIPInputStream(c.getAssets().open(name)) : c.getAssets().open(name), "UTF-8"))) {
            String l;
            while ((l = r.readLine()) != null) out.add(l);
        } catch (Exception ignored) {}
        return out;
    }

    // ---------------------------------------------------------------- your plan
    // Your M'Cheyne sheet decides which date is which day. The tool asks your script for the next two
    // weeks (day, readings, Carson) and keeps them; with no script, it lines the built-in plan up with
    // the TODAY line's readings; failing that, it counts from 1 January.

    /** The script's entry for that date: {date, day, lines[], carson[{title, sub, paras[]}]}, or null. */
    static JSONObject synced(Context c, Calendar d) {
        String s = prefs(c).getString("s_" + key(d), null);
        try { return s == null ? null : new JSONObject(s); } catch (Exception e) { return null; }
    }

    /** 1..365 */
    static int dayNo(Context c, Calendar d) {
        JSONObject s = synced(c, d);
        if (s != null && s.optInt("day") > 0) return s.optInt("day");
        return Math.floorMod(dayIndex(d) + prefs(c).getInt("offset", 0), 365) + 1;
    }

    static String[] readings(Context c, Calendar d) {
        JSONObject s = synced(c, d);
        JSONArray a = s == null ? null : s.optJSONArray("lines");
        if (a != null && a.length() > 0) {
            String[] out = new String[a.length()];
            for (int i = 0; i < out.length; i++) out[i] = a.optString(i);
            return out;
        }
        if (key(d).equals(key(Calendar.getInstance()))) {      // the TODAY line's, from your script
            List<String> l = Brief.lines(c, "bible");
            if (!l.isEmpty()) return l.toArray(new String[0]);
        }
        List<String[]> p = plan(c);
        return p.isEmpty() ? new String[0] : p.get(dayNo(c, d) - 1);
    }

    /** Gets the next 14 days from your script (v=days), at most once a day; else lines the plan up. */
    static void syncIfStale(final Context c, final Runnable done) {
        final String today = key(now());
        SharedPreferences p = prefs(c);
        if (today.equals(p.getString("synced", "")) || System.currentTimeMillis() - p.getLong("tried", 0) < 30 * 60000L) return;
        p.edit().putLong("tried", System.currentTimeMillis()).apply();
        new Thread(() -> {
            boolean got = false;
            String url = c.getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).getString("url_bible", "").trim();
            if (url.contains("script.google")) try {
                url = url.replaceAll("([?&])v=[^&]*&?", "$1").replaceAll("[?&]$", "");
                String body = Brief.get(url + (url.contains("?") ? "&" : "?") + "v=days&n=14&d=" + today);
                JSONArray days = body != null && body.trim().startsWith("{") ? new JSONObject(body).optJSONArray("days") : null;
                if (days != null && days.length() > 0) {
                    SharedPreferences.Editor e = prefs(c).edit();
                    for (String k : prefs(c).getAll().keySet()) if (k.startsWith("s_") && k.compareTo("s_" + today) < 0) e.remove(k);
                    for (int i = 0; i < days.length(); i++) {
                        JSONObject o = days.optJSONObject(i);
                        e.putString("s_" + o.optString("date"), o.toString());
                        if (i == 0) {
                            Calendar cal = Calendar.getInstance();
                            cal.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(o.optString("date")));
                            e.putInt("offset", o.optInt("day") - 1 - dayIndex(cal));
                        }
                    }
                    e.putString("synced", today).apply();
                    got = true;
                }
            } catch (Exception ignored) {}
            if (!got) lineUp(c);
            if (done != null) done.run();
        }).start();
    }

    /** No v=days yet: find the TODAY line's readings in the built-in plan, and keep that offset. */
    static void lineUp(Context c) {
        List<String> l = Brief.lines(c, "bible");
        if (l.isEmpty()) return;
        String want = refKey(String.join("|", l));
        List<String[]> p = plan(c);
        for (int i = 0; i < p.size(); i++)
            if (refKey(String.join("|", p.get(i))).equals(want)) {
                prefs(c).edit().putInt("offset", i - dayIndex(Calendar.getInstance())).apply();
                return;
            }
    }

    /** "Psalms 1-2|1 Thes 3" → "psa1|1th3": enough to tell days apart. */
    static String refKey(String refs) {
        StringBuilder sb = new StringBuilder();
        for (String r : refs.split("\\|")) {
            Matcher m = Pattern.compile("^\\s*((?:[1-3]\\s?)?[A-Za-z]+)[A-Za-z ]*?\\s*(\\d+)").matcher(r);
            if (!m.find()) continue;
            String b = m.group(1).replace(" ", "").toLowerCase(Locale.US);
            sb.append(b, 0, Math.min(b.length(), 4)).append(m.group(2)).append('|');
        }
        return sb.toString();
    }

    static int ticks(Context c, Calendar d) { return prefs(c).getInt(key(d), 0); }

    /** Readings ticked somewhere else (the check-in): ticked here too, so nothing read shows as missed. */
    static void markRead(Context c, Calendar d, int bits) {
        if (bits != 0) prefs(c).edit().putInt(key(d), ticks(c, d) | bits).apply();
    }

    static String status(Context c) {
        Calendar now = now();
        int n = Integer.bitCount(ticks(c, now)), of = readings(c, now).length;
        return n >= of && of > 0 ? "✓ read" : n > 0 ? n + " of " + of : "day " + dayNo(c, now);
    }

    // ---------------------------------------------------------------- pages
    private Calendar day = now();

    /** Today by the 4 am rule, like the check-in: reading at 1 am still counts for the day before. */
    static Calendar now() {
        Calendar k = Calendar.getInstance();
        if (k.get(Calendar.HOUR_OF_DAY) < 4) k.add(Calendar.DAY_OF_MONTH, -1);
        return k;
    }
    private int screen;                                   // 0 day · 1 reading · 2 books · 3 chapters
    private int reading = -1;
    private TextView done;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        today();
        syncIfStale(getApplicationContext(), () -> h.post(() -> { if (screen == 0 && !isFinishing()) today(); }));
    }

    /** Carson's page for the day: the title, his heading line, then the paragraphs. */
    private void carson(JSONObject o) {
        screen = 1;
        reading = -1;
        top("D. A. Carson", o.optString("title") + " · day " + dayNo(this, day));
        View lr = listenRow();
        if (!o.optString("sub").isEmpty()) para(o.optString("sub"), FADE, 10);
        JSONArray ps = o.optJSONArray("paras");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; ps != null && i < ps.length(); i++) sb.append(i == 0 ? "" : "\n\n").append(ps.optString(i));
        TextView t = text(16, INK, false);
        t.setTypeface(Typeface.SERIF);
        t.setLineSpacing(0, 1.3f);
        t.setText(sb);
        body.addView(t);
        readable(t, o.optString("title") + ".");
        done = button("DONE", v -> today(), "done");
        para("▼ pages down", FADE, 9);
        scroll.scrollTo(0, 0);
        lr.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (screen == 3) { bookList(); return; }
        if (screen != 0) { today(); return; }
        super.onBackPressed();
    }

    private void today() {
        screen = 0;
        String when = new SimpleDateFormat("EEE d MMM", Locale.US).format(day.getTime()).toLowerCase(Locale.US);
        top("Bible", "M'Cheyne · " + when + " · day " + dayNo(this, day) + " of 365");
        String[] r = readings(this, day);
        int t = ticks(this, day);
        label(isToday() ? "TODAY'S READINGS" : "READINGS");
        View first = null;
        for (int i = 0; i < r.length; i++) {
            final int n = i;
            boolean read = (t & (1 << i)) != 0;
            View row = row((read ? "✓ " : "□ ") + r[i], read ? "read" : "read ▸", !read, v -> open(n), "r:" + i);
            if (!read && first == null) first = row;
        }
        if (Integer.bitCount(t) >= r.length && r.length > 0) para("✓ all four read", INK, 10);
        JSONObject sy = synced(this, day);
        JSONArray cs = sy == null ? null : sy.optJSONArray("carson");
        label("D. A. CARSON");
        if (cs != null && cs.length() > 0) {
            for (int i = 0; i < cs.length(); i++) {
                final JSONObject o = cs.optJSONObject(i);
                String vol = o.optString("title").replaceFirst(".*(Vol\\. \\d).*", "$1").toLowerCase(Locale.US);
                row("For the Love of God", vol + " ▸", false, v -> carson(o), "carson:" + i);
            }
        } else para(prefs(this).getString("synced", "").isEmpty()
                ? "Carson comes from your M'Cheyne script once it has the v=days part added."
                : "No Carson for this day yet (the script sends two weeks ahead).", FADE, 9.5f);
        label("OTHER DAYS");
        row("← the day before", "", false, v -> { day.add(Calendar.DAY_OF_MONTH, -1); today(); }, "prev");
        row("the day after →", "", false, v -> { day.add(Calendar.DAY_OF_MONTH, 1); today(); }, "next");
        if (!isToday()) row("back to today", "", true, v -> { day = now(); today(); }, "now");
        label("ANYWHERE");
        row("pick a book", "66 ▸", false, v -> bookList(), "books");
        para("World English Bible · read by Winfred W. Henson (eBible.org)", FADE, 9);
        if (isToday()) {                                           // today's, and the ones you missed, saved for no signal
            final String[] behind = behind(this, 14);
            String[] all = new String[r.length + behind.length];
            System.arraycopy(r, 0, all, 0, r.length);
            System.arraycopy(behind, 0, all, r.length, behind.length);
            BibleAudio.prefetch(this, all);
            if (behind.length > 0) {                               // how many are here: looked up off the main thread
                final String head = behind.length + " missed reading" + (behind.length == 1 ? "" : "s") + " from the last two weeks";
                final TextView line = para(head, FADE, 9);
                final Context app = getApplicationContext();
                new Thread(() -> {
                    final int got = BibleAudio.saved(app, behind);
                    h.post(() -> line.setText(head + " · " + (got >= behind.length ? "all saved to listen offline" : got + " saved so far, the rest come on Wi-Fi")));
                }, "bible-saved").start();
            }
        }
        View f = first != null ? first : body.findViewWithTag("next");
        if (f != null) f.requestFocus();
    }

    /** The readings not ticked off in the last n days (not today), oldest first, at most 40 chapters' worth. */
    static String[] behind(Context c, int n) {
        List<String> out = new ArrayList<>();
        Calendar d = now();
        d.add(Calendar.DAY_OF_MONTH, -n);
        for (int i = 0; i < n && out.size() < 40; i++) {
            String[] rs = readings(c, d);
            int t = ticks(c, d);
            for (int k = 0; k < rs.length && out.size() < 40; k++) if ((t & (1 << k)) == 0 && !rs[k].trim().isEmpty()) out.add(rs[k]);
            d.add(Calendar.DAY_OF_MONTH, 1);
        }
        return out.toArray(new String[0]);
    }

    private boolean isToday() { return key(day).equals(key(now())); }

    private void open(int i) {
        String[] r = readings(this, day);
        if (i < 0 || i >= r.length) return;
        reading = i;
        show(r[i], (i + 1) + " of " + r.length + " · M'Cheyne day " + dayNo(this, day));
    }

    private void bookList() {
        screen = 2;
        top("Books", "World English Bible");
        int n = 0;
        for (final String[] b : books(this)) {
            if (n == 0) label("OLD TESTAMENT");
            if (n == 39) label("NEW TESTAMENT");
            row(b[1], b[2], false, v -> chapters(b), "b:" + b[0]);
            n++;
        }
        View f = body.findViewWithTag("b:genesis");
        if (f != null) f.requestFocus();
    }

    private void chapters(final String[] b) {
        int n = Integer.parseInt(b[2]);
        if (n == 1) { reading = -1; show(b[1] + " 1", "World English Bible"); return; }
        screen = 3;
        top(b[1], n + " chapters");
        for (int i = 1; i <= n; i++) {
            final int c = i;
            row(b[1] + " " + i, "", false, v -> { reading = -1; show(b[1] + " " + c, "World English Bible"); }, "c:" + i);
        }
        View f = body.findViewWithTag("c:1");
        if (f != null) f.requestFocus();
    }

    // ---------------------------------------------------------------- reading
    /** "Psalms", "1 Thes", "Song of Solomon", "Revelation" → the book row (file, name, chapters). */
    static String[] book(Context c, String name) {
        String k = name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        if (k.equals("songofsolomon") || k.equals("canticles")) k = "songofsongs";
        for (String[] b : books(c)) if (k.equals(b[0]) || k.equals(b[1].toLowerCase(Locale.US).replaceAll("[^a-z0-9]", ""))) return b;
        for (String[] b : books(c)) {
            String n = b[1].toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
            if (k.length() >= 3 && (n.startsWith(k) || k.startsWith(n) || b[0].startsWith(k))) return b;
        }
        return null;
    }

    private static final Pattern REF = Pattern.compile("(.+?) (\\d+)(?::(\\d+))?(?:-(\\d+)(?::(\\d+))?)?");

    private void show(String ref, String note) {
        screen = 1;
        top(ref, note);
        View lr = audioRow(ref);
        SpannableStringBuilder txt = new SpannableStringBuilder();
        String book = "";
        String[] parts = ref.split("\\s*[,;]\\s*");
        for (String part : parts) {
            if (part.matches("^\\d.*") && !book.isEmpty() && !part.matches("^[1-3] ?[A-Za-z].*")) part = book + " " + part;
            Matcher m = REF.matcher(part.trim());
            String[] b = m.matches() ? book(this, m.group(1)) : null;
            if (b == null) { para("Couldn't find " + part + ".", FADE, 11); continue; }
            book = m.group(1);
            // "Luke 1:1-38" verses of one chapter; "Psalm 1-2" whole chapters; "Psalm 78:40-72"
            int c1 = Integer.parseInt(m.group(2)), v1 = m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
            int c2 = c1, v2 = 999;
            if (m.group(4) != null) {
                if (m.group(3) != null && m.group(5) == null) v2 = Integer.parseInt(m.group(4));
                else { c2 = Integer.parseInt(m.group(4)); if (m.group(5) != null) v2 = Integer.parseInt(m.group(5)); }
            }
            if (txt.length() > 0) brk(txt, 2);
            txt.append(render(asset(this, "bible/" + b[0] + ".gz", true), c1, v1, c2, v2, c1 != c2 || parts.length > 1));
        }
        TextView t = text(16, INK, false);
        t.setTypeface(Typeface.SERIF);
        t.setLineSpacing(0, 1.3f);
        t.setText(txt);
        t.setPadding(0, (int) (4 * d), 0, (int) (8 * d));
        body.addView(t);
        final boolean plan = reading >= 0;
        done = button(plan ? "DONE · TICK IT OFF" : "DONE", v -> finishReading(plan), "done");
        para(plan ? "▼ pages down · DONE ticks this reading" : "▼ pages down", FADE, 9);
        scroll.scrollTo(0, 0);
        lr.requestFocus();
    }

    private void finishReading(boolean plan) {
        if (plan) {
            int t = ticks(this, day) | (1 << reading);
            prefs(this).edit().putInt(key(day), t).apply();
            int of = readings(this, day).length;
            if (Integer.bitCount(t) >= of && isToday()) Streaks.mark(this, "read:bible");
            for (int i = 0; i < of; i++) if ((t & (1 << i)) == 0) { open(i); return; }   // straight on to the next
        }
        today();
    }

    /** Verse numbers small and bold, paragraphs apart, poetry lines indented, headings in grey italics. */
    private CharSequence render(List<String> lines, int c1, int v1, int c2, int v2, boolean chapterHeads) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int ch = 0, lastV = -1;
        boolean poetryLine = false;
        for (String l : lines) {
            if (l.startsWith("C ")) { ch = Integer.parseInt(l.substring(2)); lastV = -1; if (ch > c2) break; continue; }
            if (ch < c1) continue;
            if (l.equals("P") || l.equals("S")) { brk(sb, 2); poetryLine = false; continue; }
            int tab = l.indexOf('\t');
            if (tab < 0) continue;
            String head = l.substring(0, tab), body = l.substring(tab + 1);
            if (head.equals("H")) {
                if (ch == c1 && v1 > 1) continue;                 // a psalm's title, mid-psalm: skip
                brk(sb, 2);
                int s = sb.length();
                sb.append(body);
                sb.setSpan(new StyleSpan(Typeface.ITALIC), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(FADE), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new AbsoluteSizeSpan(13, true), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                brk(sb, 1);
                continue;
            }
            int v;
            try { v = Integer.parseInt(head); } catch (Exception e) { continue; }
            if (!in(ch, v, c1, v1, c2, v2)) continue;
            if (chapterHeads && v == 1 && lastV == -1) {
                brk(sb, 2);
                int s = sb.length();
                sb.append("CHAPTER ").append(String.valueOf(ch));
                sb.setSpan(new TypefaceSpan("monospace"), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new AbsoluteSizeSpan(11, true), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new DoubleRule(d), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);   // thick over thin
                brk(sb, 2);
            }
            boolean poem = body.startsWith(">");
            if (poem) body = body.substring(1);
            if (poem) {
                if (poetryLine || (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n')) brk(sb, 1);
                int s = sb.length();
                if (v != lastV) num(sb, v);
                sb.append(body);
                sb.setSpan(new LeadingMarginSpan.Standard(0, (int) (18 * d)), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                poetryLine = true;
            } else {
                if (poetryLine) { brk(sb, 1); poetryLine = false; }
                boolean opens = v == 1 && lastV == -1 && (sb.length() == 0 || sb.charAt(sb.length() - 1) == '\n')
                        && body.length() > 40;                      // a chapter's first words: a drop cap, like a book
                if (opens) {
                    int cut = Character.isLetter(body.charAt(0)) ? 1 : 2;
                    int s = sb.length();
                    sb.append(body.substring(cut));
                    sb.setSpan(new DropCap(body.substring(0, cut), 16 * getResources().getDisplayMetrics().scaledDensity, d),
                            s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    lastV = v;
                    continue;
                }
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append(' ');
                if (v != lastV) num(sb, v);
                sb.append(body);
            }
            lastV = v;
        }
        while (sb.length() > 0 && sb.charAt(0) == '\n') sb.delete(0, 1);
        return sb;
    }

    /** A big serif first letter two lines tall, with the text wrapping beside it. */
    static final class DropCap implements android.text.style.LeadingMarginSpan.LeadingMarginSpan2 {
        private final String letter;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int width;

        DropCap(String letter, float textPx, float d) {
            this.letter = letter;
            p.setTypeface(Typeface.create(Typeface.SERIF, Typeface.BOLD));
            p.setTextSize(textPx * 3.1f);
            p.setColor(0xFF000000);
            width = (int) (p.measureText(letter) + 7 * d);
        }

        @Override public int getLeadingMarginLineCount() { return 2; }
        @Override public int getLeadingMargin(boolean first) { return first ? width : 0; }

        @Override public void drawLeadingMargin(android.graphics.Canvas c, android.graphics.Paint paint, int x, int dir, int top,
                                                int baseline, int bottom, CharSequence text, int start, int end, boolean first,
                                                android.text.Layout layout) {
            if (!(text instanceof Spanned) || ((Spanned) text).getSpanStart(this) != start) return;   // once, on line one
            int line = layout.getLineForOffset(start);
            int base = layout.getLineBaseline(Math.min(line + 1, layout.getLineCount() - 1));
            c.drawText(letter, x, base, p);
        }
    }

    /** A thick rule over a thin one under a chapter heading, the width of the page. */
    static final class DoubleRule implements android.text.style.LineBackgroundSpan {
        private final float d;
        DoubleRule(float d) { this.d = d; }

        @Override public void drawBackground(android.graphics.Canvas c, android.graphics.Paint p, int left, int right, int top,
                                             int baseline, int bottom, CharSequence text, int start, int end, int lnum) {
            int color = p.getColor();
            android.graphics.Paint.Style st = p.getStyle();
            p.setColor(0xFF000000);
            p.setStyle(android.graphics.Paint.Style.FILL);
            float y = baseline + 6 * d;
            c.drawRect(left, y, right, y + 2.5f * d, p);
            c.drawRect(left, y + 4.5f * d, right, y + 5.5f * d, p);
            p.setColor(color);
            p.setStyle(st);
        }
    }

    private static boolean in(int ch, int v, int c1, int v1, int c2, int v2) {
        if (ch < c1 || ch > c2) return false;
        if (ch == c1 && v < v1) return false;
        return !(ch == c2 && v > v2);
    }

    private void num(SpannableStringBuilder sb, int v) {
        int s = sb.length();
        sb.append(String.valueOf(v)).append('\u00A0');
        sb.setSpan(new TypefaceSpan("monospace"), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new AbsoluteSizeSpan(10, true), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(FADE), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void brk(SpannableStringBuilder sb, int n) {
        if (sb.length() == 0) return;
        int have = 0;
        for (int i = sb.length() - 1; i >= 0 && sb.charAt(i) == '\n'; i--) have++;
        for (int i = have; i < n; i++) sb.append('\n');
    }

    // ---------------------------------------------------------------- listen: a real person reading
    private TextView audioLeft, audioRight;
    private View audioRowView;
    private String audioRef;
    private final Runnable audioTick = new Runnable() {
        public void run() {
            if (audioLeft == null) return;
            showAudio();
            h.postDelayed(this, 500);
        }
    };

    /**
     * ▶ listen on a reading: plays the recording of it, then carries on into the day's next unread
     * readings. OK pauses and plays; ◂ ▸ go back or ahead 15 seconds.
     */
    private View audioRow(final String ref) {
        audioRef = ref;
        android.widget.LinearLayout r = row("▶ listen", "a real voice", true, v -> {
            if (BibleAudio.on(ref) && !"offline".equals(BibleAudio.state)) BibleAudio.command(this, "toggle");
            else startAudio(ref);
            h.postDelayed(this::showAudio, 150);
        }, "listen");
        audioLeft = (TextView) r.getChildAt(0);
        audioRight = (TextView) r.getChildAt(2);
        audioRowView = r;
        h.removeCallbacks(audioTick);
        h.post(audioTick);
        return r;
    }

    private void startAudio(String ref) {
        List<BibleAudio.Seg> q = new ArrayList<>(BibleAudio.segments(this, ref));
        if (q.isEmpty()) { toast("No recording of " + ref); return; }
        if (reading >= 0) {                                   // then the rest of the day's readings, unread ones
            String[] r = readings(this, day);
            int t = ticks(this, day);
            for (int i = reading + 1; i < r.length; i++) if ((t & (1 << i)) == 0) q.addAll(BibleAudio.segments(this, r[i]));
        }
        BibleAudio.play(this, q);
    }

    private void showAudio() {
        if (audioLeft == null) return;
        String st = BibleAudio.state;
        BibleAudio.Seg s = BibleAudio.current();
        if (!BibleAudio.on(audioRef)) {
            boolean other = s != null && !st.isEmpty() && !st.equals("done");
            audioLeft.setText("▶ listen");
            audioRight.setText(other ? "now: " + s.ref : "a real voice");
            return;
        }
        switch (st) {
            case "fetching": audioLeft.setText("■ pause"); audioRight.setText("getting " + s.ref + "…"); break;
            case "offline": audioLeft.setText("▶ try again"); audioRight.setText("no signal"); break;
            case "paused": audioLeft.setText("▶ carry on"); audioRight.setText(s.ref + " · " + BibleAudio.clock(BibleAudio.pos)); break;
            default:
                audioLeft.setText("■ pause");
                audioRight.setText(s.ref + " · " + BibleAudio.clock(BibleAudio.pos) + " / " + BibleAudio.clock(BibleAudio.dur));
        }
    }

    // ---------------------------------------------------------------- listen: read aloud in the phone's voice
    /** A stretch of the passage to say, and where it starts in the text on screen. */
    static final class Piece {
        final int at;
        final String say;
        Piece(int at, String say) { this.at = at; this.say = say; }
    }

    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady, listening;
    private List<Piece> chunks = new ArrayList<>();
    private int at, gen;                      // the piece being said; which go of listening this is
    private TextView listenRight, listenLeft, readText;

    /** Every page starts quiet: leaving one stops the voice, and nothing from it can carry on. */
    @Override
    protected void top(String title, String sub) {
        hush();
        at = 0;
        gen++;
        listenRight = listenLeft = readText = null;
        audioLeft = audioRight = null;
        audioRowView = null;
        h.removeCallbacks(audioTick);
        chunks = new ArrayList<>();
        super.top(title, sub);
    }

    private View listenRow() {
        android.widget.LinearLayout r = row("▶ listen", "read aloud", true, v -> { if (listening) hush(); else listen(); }, "listen");
        listenLeft = (TextView) r.getChildAt(0);
        listenRight = (TextView) r.getChildAt(2);
        return r;
    }

    private void readable(TextView t, String intro) {
        readText = t;
        chunks = speech(intro, t.getText());
    }

    /**
     * The passage as the voice should hear it: no verse numbers, "Chapter 3." for the heads. The short
     * paragraphs ("He said:") are joined and long ones split, so each piece is a sentence or two: neural
     * voices fizz on long inputs. All of them are queued at once, so there's no wait between pieces.
     */
    static List<Piece> speech(String intro, CharSequence shown) {
        List<Piece> out = new ArrayList<>();
        out.add(new Piece(0, plain(intro)));
        String s = shown.toString();
        Matcher m = Pattern.compile("\n\\s*\n").matcher(s);
        int from = 0, bufAt = -1;
        StringBuilder buf = new StringBuilder();
        while (true) {
            boolean more = m.find();
            int end = more ? m.start() : s.length();
            String p = plain(s.substring(from, end).replaceAll("\\d+\u00A0", "").replaceAll("CHAPTER (\\d+)", "Chapter $1.")
                    .replace('\n', ' '));
            if (!p.isEmpty()) {
                if (!p.matches(".*[.!?;:,”’\"')]$")) p += ".";            // a heading or a line with no stop: pause a little
                if (bufAt < 0) bufAt = from;
                buf.append(buf.length() > 0 ? " " : "").append(p);
                while (buf.length() > 320) {                              // a sentence or two at a time
                    int cut = -1;
                    for (String stop : new String[]{". ", "? ", "! ", "; ", ": ", "” "}) cut = Math.max(cut, buf.lastIndexOf(stop, 300));
                    if (cut < 60) cut = buf.lastIndexOf(", ", 300);
                    if (cut < 60) cut = buf.lastIndexOf(" ", 300);
                    if (cut < 1) cut = 300;
                    out.add(new Piece(bufAt, buf.substring(0, cut + 1).trim()));
                    buf.delete(0, cut + 1);
                }
                if (buf.length() > 180) { out.add(new Piece(bufAt, buf.toString().trim())); buf.setLength(0); bufAt = -1; }
            }
            if (!more) break;
            from = m.end();
        }
        if (buf.length() > 0) out.add(new Piece(bufAt, buf.toString().trim()));
        return out;
    }

    /**
     * Only plain letters and ordinary punctuation reach the voice: curly quotes go (an apostrophe inside
     * a word stays, as a straight one), dashes become a comma's pause, anything else odd becomes a space.
     */
    static String plain(String s) {
        return s.replaceAll("(?<=\\p{L})[’‘](?=\\p{L})", "'")
                .replaceAll("[“”„«»‘’\"]", "")
                .replaceAll("\\s*[—–―‒]+\\s*", ", ")
                .replaceAll("[^\\p{L}\\p{N}\\s.,;:!?'()-]", " ")
                .replaceAll("\\s+([.,;:!?])", "$1")
                .replaceAll(",\\s*([.,;:!?])", "$1")
                .replaceAll("\\s{2,}", " ")
                .trim();
    }

    /** Where the page is scrolled to: start reading from there (from the top, the reference first). */
    private int startPiece() {
        if (readText == null || readText.getLayout() == null) return 0;
        int y = scroll.getScrollY() - readText.getTop();
        if (y <= 0) return 0;
        android.text.Layout l = readText.getLayout();
        int off = l.getLineStart(l.getLineForVertical(y));
        int k = 1;
        for (int i = 1; i < chunks.size(); i++) if (chunks.get(i).at <= off) k = i;
        return k;
    }

    private void listen() {
        if (chunks.size() < 2) return;
        if (at <= 0 || at >= chunks.size()) at = startPiece();      // a fresh start: from what's on screen
        listening = true;
        mark();
        if (!ttsReady) { voice(); return; }
        say();
    }

    private void mark() {
        if (listenLeft == null) return;
        listenLeft.setText(listening ? "■ stop" : at > 0 && at < chunks.size() ? "▶ carry on" : "▶ listen");
        listenRight.setText(listening ? (at + 1) + " of " + chunks.size() : at >= chunks.size() ? "the end" : "read aloud");
    }

    private void voice() {
        if (tts != null) return;
        listenRight.setText("waking the voice…");
        tts = new android.speech.tts.TextToSpeech(getApplicationContext(), ok -> h.post(() -> {
            if (ok != android.speech.tts.TextToSpeech.SUCCESS || tts == null) {
                toast("No voice on this phone: install a text-to-speech app (SherpaTTS or Google's)");
                tts = null; listening = false; mark();
                return;
            }
            android.speech.tts.Voice v = tts.getDefaultVoice();             // the very voice the settings sample plays
            if (v != null && "en".equals(v.getLocale().getLanguage())) tts.setVoice(v);
            else if (tts.setLanguage(Locale.getDefault()) < 0 && tts.setLanguage(Locale.US) < 0) {
                toast("The voice has no English: add it in its settings");
                listening = false; mark();
                return;
            }
            tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {   // speed: as set for the phone
                public void onStart(String id) { h.post(() -> heard(id, false)); }
                public void onError(String id) {}
                public void onDone(String id) { h.post(() -> heard(id, true)); }
            });
            ttsReady = true;
            android.speech.tts.Voice now = tts.getVoice();
            if (now != null) toast("Voice: " + now.getName());
            if (listening) say();
        }));
    }

    /** The voice says where it's up to: keep the count, and turn the page when it reads off the bottom. */
    private void heard(String id, boolean done) {
        int c = id.indexOf(':');
        if (c < 0 || !listening || Integer.parseInt(id.substring(0, c)) != gen) return;    // from an old page: ignore
        int i = Integer.parseInt(id.substring(c + 1));
        if (done) {
            if (i == chunks.size() - 1) { at = chunks.size(); listening = false; mark(); }
            return;
        }
        at = i;
        mark();
        if (readText != null && readText.getLayout() != null && i > 0) {
            android.text.Layout l = readText.getLayout();
            int y = readText.getTop() + l.getLineTop(l.getLineForOffset(Math.min(chunks.get(i).at, readText.length())));
            if (y < scroll.getScrollY() || y > scroll.getScrollY() + scroll.getHeight() * 0.8f)
                scroll.scrollTo(0, Math.max(0, y - (int) (24 * d)));
        }
    }

    /** Hands the voice the whole rest of the passage at once, so there's no wait between pieces. */
    private void say() {
        if (tts == null || at >= chunks.size()) return;
        gen++;
        mark();
        for (int i = at; i < chunks.size(); i++)
            tts.speak(chunks.get(i).say, i == at ? android.speech.tts.TextToSpeech.QUEUE_FLUSH : android.speech.tts.TextToSpeech.QUEUE_ADD,
                    null, gen + ":" + i);
    }

    private void hush() {
        boolean was = listening;
        listening = false;
        gen++;
        if (tts != null) tts.stop();
        if (listenLeft != null) mark();
        if (!was) at = 0;
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(audioTick);                                         // no ticking off-screen
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (audioLeft != null) { h.removeCallbacks(audioTick); h.post(audioTick); }
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacks(audioTick);
        audioLeft = null;
        listening = false;
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.onDestroy();
    }

    /** Reading: ▼/▲ turn a page (no smooth scroll on e-ink); at the end ▼ lands on DONE. */
    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
        if (audioRowView != null && audioRowView.isFocused() && BibleAudio.on(audioRef)
                && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            BibleAudio.command(this, k == KeyEvent.KEYCODE_DPAD_LEFT ? "back" : "ahead");
            return true;
        }
        if (screen == 1 && (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP)) {
            int page = (int) (scroll.getHeight() * 0.85f);
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (scroll.canScrollVertically(1) && (done == null || !done.isFocused())) {
                    scroll.scrollBy(0, page);
                    if (!scroll.canScrollVertically(1) && done != null) done.requestFocus();
                    return true;
                }
                if (done != null) { done.requestFocus(); return true; }
            } else if (scroll.canScrollVertically(-1)) {
                if (done != null && done.isFocused()) scroll.requestFocus();
                scroll.scrollBy(0, -page);
                return true;
            }
        }
        return super.onKeyDown(k, e);
    }
}
