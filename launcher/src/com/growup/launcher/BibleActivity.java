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

    static String[] readings(Context c, Calendar d) {
        List<String[]> p = plan(c);
        return p.isEmpty() ? new String[0] : p.get(dayIndex(d) % p.size());
    }

    static int ticks(Context c, Calendar d) { return prefs(c).getInt(key(d), 0); }

    static String status(Context c) {
        Calendar now = Calendar.getInstance();
        int n = Integer.bitCount(ticks(c, now)), of = readings(c, now).length;
        return n >= of && of > 0 ? "✓ read" : n > 0 ? n + " of " + of : "day " + (dayIndex(now) + 1);
    }

    // ---------------------------------------------------------------- pages
    private Calendar day = Calendar.getInstance();
    private int screen;                                   // 0 day · 1 reading · 2 books · 3 chapters
    private int reading = -1;
    private TextView done;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        today();
    }

    @Override
    public void onBackPressed() {
        if (screen == 3) { bookList(); return; }
        if (screen != 0) { today(); return; }
        super.onBackPressed();
    }

    private void today() {
        screen = 0;
        int idx = dayIndex(day);
        String when = new SimpleDateFormat("EEE d MMM", Locale.US).format(day.getTime()).toLowerCase(Locale.US);
        top("Bible", "M'Cheyne · " + when + " · day " + (idx + 1) + " of 365");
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
        if (Integer.bitCount(t) >= r.length && r.length > 0) para("All four read. Well done.", INK, 10);
        label("OTHER DAYS");
        row("← the day before", "", false, v -> { day.add(Calendar.DAY_OF_MONTH, -1); today(); }, "prev");
        row("the day after →", "", false, v -> { day.add(Calendar.DAY_OF_MONTH, 1); today(); }, "next");
        if (!isToday()) row("back to today", "", true, v -> { day = Calendar.getInstance(); today(); }, "now");
        label("ANYWHERE");
        row("pick a book", "66 ▸", false, v -> bookList(), "books");
        para("World English Bible · public domain · on this phone", FADE, 9);
        View f = first != null ? first : body.findViewWithTag("next");
        if (f != null) f.requestFocus();
    }

    private boolean isToday() { return key(day).equals(key(Calendar.getInstance())); }

    private void open(int i) {
        String[] r = readings(this, day);
        if (i < 0 || i >= r.length) return;
        reading = i;
        show(r[i], (i + 1) + " of " + r.length + " · M'Cheyne day " + (dayIndex(day) + 1));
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
    private static final Pattern REF = Pattern.compile("(.+?) (\\d+)(?::(\\d+))?(?:-(\\d+)(?::(\\d+))?)?");

    private void show(String ref, String note) {
        int back = screen;
        screen = 1;
        top(ref, note);
        Matcher m = REF.matcher(ref);
        String file = null;
        if (m.matches()) for (String[] b : books(this)) if (b[1].equals(m.group(1))) file = b[0];
        if (file == null) { para("Couldn't find " + ref + ".", FADE, 11); return; }
        // "Luke 1:1-38" verses of one chapter; "Psalm 1-2" whole chapters; "Psalm 78:40-72"
        int c1 = Integer.parseInt(m.group(2)), v1 = m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
        int c2 = c1, v2 = 999;
        if (m.group(4) != null) {
            if (m.group(3) != null && m.group(5) == null) v2 = Integer.parseInt(m.group(4));
            else { c2 = Integer.parseInt(m.group(4)); if (m.group(5) != null) v2 = Integer.parseInt(m.group(5)); }
        }
        CharSequence txt = render(asset(this, "bible/" + file + ".gz", true), c1, v1, c2, v2, c1 != c2);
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
        View bk = body.findViewWithTag("back");
        if (bk != null) bk.requestFocus();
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
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append(' ');
                if (v != lastV) num(sb, v);
                sb.append(body);
            }
            lastV = v;
        }
        while (sb.length() > 0 && sb.charAt(0) == '\n') sb.delete(0, 1);
        return sb;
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

    /** Reading: ▼/▲ turn a page (no smooth scroll on e-ink); at the end ▼ lands on DONE. */
    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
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
