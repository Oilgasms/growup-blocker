package com.growup.launcher;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * READING: what you're reading (and how far in), what you want to read, and what you've read with your own
 * stars. Books come from look ups (☆ want to read on a book's card) or are typed in here.
 */
public class ReadingActivity extends ToolActivity {
    private String open;                     // the book being looked at, or null for the list

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String want = getIntent().getStringExtra("book");
        if (want != null && Books.find(this, want) != null) book(want); else list(null);
        String u = BookTracker.url(this);                       // a new link: bring the sheet's books in once
        if (u != null && !u.equals(getSharedPreferences("books", MODE_PRIVATE).getString("pulled", ""))) pullSheet(true);
    }

    @Override public void onBackPressed() {
        if (open != null) { String t = open; open = null; list("b:" + t); }
        else super.onBackPressed();
    }

    // ---- the list ----

    private void list(String focus) {
        JSONArray l = Books.all(this);
        int reading = 0, want = 0, done = 0;
        for (int i = 0; i < l.length(); i++) {
            String s = l.optJSONObject(i).optString("s");
            if (Books.READING.equals(s)) reading++; else if (Books.DONE.equals(s)) done++; else want++;
        }
        top("Reading", done > 0 ? done + " read" + (done >= 1 ? " · " + readThisYear(l) + " this year" : "") : "your list");

        if (reading > 0) {
            label("READING NOW");
            for (int i = 0; i < l.length(); i++) {
                JSONObject o = l.optJSONObject(i);
                if (!Books.READING.equals(o.optString("s"))) continue;
                final String t = o.optString("t");
                row(t, o.optInt("p") > 0 ? "p." + o.optInt("p") + " ▸" : "▸", true, v -> book(t), "b:" + t);
                String under = byFrom(o);
                if (o.optInt("n") > 0) under += (under.isEmpty() ? "" : "  ") + bar(o.optInt("p"), o.optInt("n"));
                if (!under.isEmpty()) small(under);
            }
        }
        label("WANT TO READ" + (want > 0 ? "  ·  " + want : ""));
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            String s = o.optString("s");
            if (Books.READING.equals(s) || Books.DONE.equals(s)) continue;
            final String t = o.optString("t");
            row(t, "▸", false, v -> book(t), "b:" + t);
            if (!byFrom(o).isEmpty()) small(byFrom(o));
        }
        if (want == 0) para("Look a book up (the ? line on the apps page) and pick ☆ want to read, or add one here.", FADE, 10.5f);
        row("+ add a book", "", false, v -> addDialog(), "add");
        if (BookTracker.setUp(this)) row("bring in your book tracker", "↻", false, v -> pullSheet(false), "pull");

        if (done > 0) {
            label("READ  ·  " + done);
            for (int i = 0; i < l.length(); i++) {
                JSONObject o = l.optJSONObject(i);
                if (!Books.DONE.equals(o.optString("s"))) continue;
                final String t = o.optString("t");
                row(t, stars(o.optDouble("r", 0)) + (BookTracker.setUp(this) && o.optLong("sheet") == 0 ? " ·" : "") + " ▸", false, v -> book(t), "b:" + t);
                String under = by(o);
                if (o.optLong("fin") > 0) under += (under.isEmpty() ? "" : " · ") + "finished " + day(o.optLong("fin"));
                if (!under.isEmpty()) small(under);
            }
        }
        if (focus != null && body.findViewWithTag(focus) != null) focus(focus);
        else {
            for (int i = 0; i < body.getChildCount(); i++)
                if (body.getChildAt(i).isFocusable() && !"back".equals(body.getChildAt(i).getTag())) { body.getChildAt(i).requestFocus(); break; }
        }
    }

    // ---- one book ----

    private void book(String title) {
        JSONObject o = Books.find(this, title);
        if (o == null) { open = null; list(null); return; }
        open = o.optString("t");
        final String t = open;
        String s = o.optString("s");
        top(t, by(o).isEmpty() ? (Books.READING.equals(s) ? "reading" : Books.DONE.equals(s) ? "read" : "want to read") : by(o));

        if (Books.READING.equals(s)) {
            label("WHERE YOU ARE");
            int p = o.optInt("p"), n = o.optInt("n");
            row("page " + p + (n > 0 ? " of " + n : ""), "◂ ▸", true, v -> pageDialog(t), "page");
            if (n > 0) {
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                sp.topMargin = (int) (6 * d);
                body.addView(new Stipple(this, Math.min(p, n) / (float) n), sp);
                small(Math.round(100f * Math.min(p, n) / n) + "% through");
            }
            small("◂ ▸ a page at a time (hold to go faster) · OK to type it");
            if (o.optLong("st") > 0) small("started " + day(o.optLong("st")));
            String pace = Books.pace(this, o);
            if (!pace.isEmpty()) small(pace);
            row("finished it", "✓", false, v -> {
                Books.update(this, t, obj("s", Books.DONE, "fin", System.currentTimeMillis(), "p", Math.max(o.optInt("n"), o.optInt("p"))));
                toast("Finished! Give it stars and a few words" + (BookTracker.setUp(this) ? ", then add it to your book tracker." : "."));
                book(t);
                focus("stars");
            }, "finish");
            row("back to want to read", "", false, v -> { Books.update(this, t, obj("s", Books.WANT)); book(t); }, "unstart");
        } else if (Books.DONE.equals(s)) {
            label("YOUR STARS");
            row(stars(o.optDouble("r", 0)), "◂ ▸", true, v -> {}, "stars");
            if (o.optLong("fin") > 0) small("finished " + day(o.optLong("fin")) + (o.optLong("st") > 0 ? " · " + days(o.optLong("st"), o.optLong("fin")) : ""));
            label("YOUR REVIEW");
            String rv = o.optString("review");
            row(rv.isEmpty() ? "write a few words" : "change it", "✎", rv.isEmpty(), v -> reviewDialog(t), "review");
            if (!rv.isEmpty()) para(rv, INK, 11.5f);
            label("BOOK TRACKER");
            if (!BookTracker.setUp(this)) small("Paste your book tracker link in setup (APPS ▸ setup) and finished books go into the sheet.");
            else if (o.optLong("sheet") > 0) {
                small("In your book tracker ✓");
                row("send it again", "▸", false, v -> sendToSheet(t), "sheet");
            } else row(sending ? "sending…" : "add it to your book tracker", "▸", true, v -> sendToSheet(t), "sheet");
            row("read it again", "", false, v -> { Books.update(this, t, obj("s", Books.READING, "p", 0, "st", System.currentTimeMillis())); book(t); focus("page"); }, "again");
        } else {
            row("start reading", "▸", true, v -> {
                Books.update(this, t, obj("s", Books.READING, "st", System.currentTimeMillis()));
                book(t);
                focus("page");
            }, "start");
            if (o.optLong("at") > 0) small("on your list since " + day(o.optLong("at")));
        }

        label("WHO SUGGESTED IT");
        row(o.optString("who").isEmpty() ? "add who suggested it" : o.optString("who"), "✎", false, v -> whoDialog(t), "who");

        // the look-up card, kept: facts, synopsis, what critics said
        Ask.Answer a = o.has("c") ? Ask.Answer.decode(o.optString("c")) : null;
        if (a != null) {
            boolean more = false;
            label("ABOUT IT");
            for (String line : a.lines) {
                if (line.isEmpty() || line.equals("@") || line.startsWith("%")) continue;
                String x = line.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
                if (x.startsWith("#")) label(x.substring(1));
                else if (x.startsWith("~")) small(x.substring(1));
                else if (x.startsWith("+")) { if (!more) { more = true; } }
                else if (x.startsWith("=")) {
                    int bar = x.indexOf('|');
                    row(bar > 1 ? x.substring(1, bar).toLowerCase(Locale.US) : "", bar >= 0 ? x.substring(bar + 1) : x.substring(1), false, null, null);
                } else para(x, INK, 11.5f);
            }
        } else small("Look it up (the ? line) to keep its synopsis here.");

        label("");
        row("take it off the list", "", false, v -> new AlertDialog.Builder(this)
                .setMessage("Take “" + t + "” off your list?")
                .setPositiveButton("Take it off", (dl, w) -> { Books.remove(this, t); open = null; list("add"); })
                .setNegativeButton("Keep", null).show(), "remove");
        if (getCurrentFocus() == null || !getCurrentFocus().isShown()) {
            for (String f : new String[]{"page", "stars", "start"}) if (body.findViewWithTag(f) != null) { focus(f); break; }
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        View f = getCurrentFocus();
        int k = e.getKeyCode();
        if (open != null && f != null && e.getAction() == KeyEvent.ACTION_DOWN
                && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int dir = k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            JSONObject o = Books.find(this, open);
            if (o != null && "page".equals(f.getTag())) {
                int step = e.getRepeatCount() > 20 ? 10 : e.getRepeatCount() > 5 ? 5 : 1;
                int n = o.optInt("n"), p = Math.max(0, o.optInt("p") + dir * step);
                if (n > 0) p = Math.min(n, p);
                Books.update(this, open, obj("p", p));
                book(open);
                focus("page");
                return true;
            }
            if (o != null && "stars".equals(f.getTag())) {
                Books.update(this, open, obj("r", Math.max(0, Math.min(5, o.optDouble("r", 0) + dir * 0.5))));
                book(open);
                focus("stars");
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---- typing ----

    private void addDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final EditText title = field("title", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText author = field("author (if you like)", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText who = field("who suggested it (if you like)", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        box.addView(title);
        box.addView(author);
        box.addView(who);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Add a book").setView(box)
                .setPositiveButton("Add", (dl, w) -> {
                    String t = title.getText().toString().trim();
                    if (t.isEmpty()) return;
                    Books.add(this, t, author.getText().toString().trim(), 0, null);
                    String w2 = who.getText().toString().trim();
                    if (!w2.isEmpty()) Books.update(this, t, obj("who", w2));
                    list("b:" + Books.find(this, t).optString("t"));
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        title.requestFocus();
    }

    private void whoDialog(final String t) {
        JSONObject o = Books.find(this, t);
        if (o == null) return;
        final EditText e = field("who suggested it", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(o.optString("who"));
        e.setSelection(e.length());
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(t).setView(e)
                .setPositiveButton("Save", (dl, w) -> { Books.update(this, t, obj("who", e.getText().toString().trim())); book(t); focus("who"); })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }

    private void pageDialog(final String t) {
        JSONObject o = Books.find(this, t);
        if (o == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final EditText page = field("page you're on", InputType.TYPE_CLASS_NUMBER);
        page.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (o.optInt("p") > 0) page.setText(String.valueOf(o.optInt("p")));
        final EditText pages = field("pages in the book", InputType.TYPE_CLASS_NUMBER);
        pages.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (o.optInt("n") > 0) pages.setText(String.valueOf(o.optInt("n")));
        box.addView(page);
        box.addView(pages);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(t).setView(box)
                .setPositiveButton("Save", (dl, w) -> {
                    int n = num(pages), pg = num(page);
                    if (n > 0) pg = Math.min(pg, n);
                    Books.update(this, t, obj("p", Math.max(0, pg), "n", Math.max(0, n)));
                    book(t);
                    focus("page");
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        page.requestFocus();
        page.selectAll();
    }

    private EditText field(String hint, int extra) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | extra);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        return e;
    }

    private static int num(EditText e) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { return 0; }
    }

    // ---- bits ----

    private TextView small(String s) {
        TextView t = para(s, FADE, 9.5f);
        t.setPadding(0, 0, 0, (int) (6 * d));
        return t;
    }

    private void focus(String tag) {
        View v = tag == null ? null : body.findViewWithTag(tag);
        if (v != null) v.requestFocus();
    }

    private static String by(JSONObject o) { return o.optString("a").isEmpty() ? "" : "by " + o.optString("a"); }

    /** "by Cormac McCarthy · from Sam" */
    private static String byFrom(JSONObject o) {
        String b = by(o), w = o.optString("who");
        return w.isEmpty() ? b : b + (b.isEmpty() ? "" : " · ") + "from " + w;
    }

    /** ▰▰▰▰▱▱▱▱▱▱ */
    private static String bar(int p, int n) {
        int full = n <= 0 ? 0 : Math.round(12f * Math.min(p, n) / n);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i++) b.append(i < full ? '▰' : '▱');
        return b.toString();
    }

    /** ★★★½☆ 3.5 */
    static String stars(double r) {
        if (r <= 0) return "no stars yet";
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 5; i++) b.append(i <= r ? "★" : i - 0.5 <= r ? "½" : "☆");
        return b + " " + (r == Math.floor(r) ? String.valueOf((int) r) : String.valueOf(r));
    }

    private boolean sending;

    private void sendToSheet(final String t) {
        if (sending) return;
        sending = true;
        book(t);
        focus("sheet");
        new Thread(() -> {
            String why = BookTracker.send(getApplicationContext(), t);
            h.post(() -> {
                sending = false;
                toast(why == null ? "In your book tracker: " + t : why);
                if (t.equals(open)) { book(t); focus(why == null ? "again" : "sheet"); }
            });
        }).start();
    }

    private void reviewDialog(final String t) {
        JSONObject o = Books.find(this, t);
        if (o == null) return;
        final EditText e = field("what you thought", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setSingleLine(false);
        e.setMinLines(4);
        e.setText(o.optString("review"));
        e.setSelection(e.length());
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(t).setView(e)
                .setPositiveButton("Save", (dl, w) -> {
                    Books.update(this, t, obj("review", e.getText().toString().trim()));
                    book(t);
                    focus(BookTracker.setUp(this) ? "sheet" : "review");
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }

    /** Your book tracker's rows into READ: once by itself when the link is new, and on "bring in" after that. */
    private void pullSheet(boolean quiet) {
        new Thread(() -> {
            int n = BookTracker.pull(getApplicationContext());
            getSharedPreferences("books", MODE_PRIVATE).edit().putString("pulled", BookTracker.url(this)).apply();
            h.post(() -> {
                if (!quiet || n > 0) toast(n < 0 ? "Couldn't reach your book tracker" : n == 0 ? "Nothing new in your book tracker" : n + (n == 1 ? " book" : " books") + " from your book tracker");
                if (open == null && !isFinishing()) list(null);
            });
        }).start();
    }

    private static int readThisYear(JSONArray l) {
        int y = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR), n = 0;
        java.util.Calendar c = java.util.Calendar.getInstance();
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (!Books.DONE.equals(o.optString("s")) || o.optLong("fin") == 0) continue;
            c.setTimeInMillis(o.optLong("fin"));
            if (c.get(java.util.Calendar.YEAR) == y) n++;
        }
        return n;
    }

    private static String day(long t) {
        return new SimpleDateFormat("d MMM yyyy", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }

    private static String days(long a, long b) {
        long n = Math.max(1, Math.round((b - a) / 86400000.0));
        return n == 1 ? "read in a day" : "read in " + n + " days";
    }

    private static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) {}
        return o;
    }
}
