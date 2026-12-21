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
 * WATCHLIST: films, shows and podcasts people tell you about, with who told you. Add them here, from a film or
 * show's look-up card (☆ add to watchlist), or from the computer page.
 */
public class WatchActivity extends ToolActivity {
    private String open;                     // the one being looked at, or null for the list
    private boolean looking;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        list(null);
    }

    @Override protected void onResume() {
        super.onResume();
        if (open == null && !lb) list(getCurrentFocus() == null ? null : String.valueOf(getCurrentFocus().getTag()));
    }

    @Override public void onBackPressed() {
        if (lb) { lb = false; list("lb"); return; }
        if (open != null) { String t = open; open = null; list("w:" + t); }
        else super.onBackPressed();
    }

    // ---- the list ----

    private void list(String focus) {
        JSONArray l = Watch.all(this);
        int on = 0, watch = 0, listen = 0, done = 0;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            String s = o.optString("s");
            if (Watch.ON.equals(s)) on++;
            else if (Watch.DONE.equals(s)) done++;
            else if (Watch.listens(o)) listen++;
            else watch++;
        }
        top("Read & watch", "books · films · shows · podcasts");

        // books: what you're reading, and the way into the reading list
        JSONArray bl = Books.all(this);
        int toRead = 0, read = 0;
        label("READING");
        for (int i = 0; i < bl.length(); i++) {
            JSONObject o = bl.optJSONObject(i);
            String s = o.optString("s");
            if (Books.WANT.equals(s)) toRead++;
            if (Books.DONE.equals(s)) read++;
            if (!Books.READING.equals(s)) continue;
            final String t = o.optString("t");
            row(t, (o.optInt("p") > 0 ? "p." + o.optInt("p") + " " : "") + "▸", true, v -> go(t), "b:" + t);
        }
        row("your reading list", (toRead > 0 ? toRead + " to read" : "") + (read > 0 ? (toRead > 0 ? " · " : "") + read + " read" : "") + " ▸",
                false, v -> go(null), "books");

        if (on > 0) {
            label("ON THE GO");
            section(l, o -> Watch.ON.equals(o.optString("s")), true);
        }
        label("TO WATCH" + (watch > 0 ? "  ·  " + watch : ""));
        section(l, o -> Watch.WANT.equals(o.optString("s")) && !Watch.listens(o), false);
        if (watch == 0) para("When someone tells you about a film or show, add it here, or look it up (the ? line) and pick ☆ add to watchlist.", FADE, 10.5f);
        if (listen > 0) {
            label("TO LISTEN  ·  " + listen);
            section(l, o -> Watch.WANT.equals(o.optString("s")) && Watch.listens(o), false);
        }
        row("+ add one", "", false, v -> addDialog(), "add");

        label("LETTERBOXD");
        if (Letterboxd.user(this).isEmpty()) row("see your Letterboxd watchlist", "▸", false, v -> lbUserDialog(), "lb");
        else row("your Letterboxd watchlist", (Letterboxd.films(this).length() > 0 ? Letterboxd.total(this) + " films " : "") + "▸", false, v -> letterboxd(null), "lb");

        if (done > 0) {
            label("DONE  ·  " + done);
            section(l, o -> Watch.DONE.equals(o.optString("s")), false);
        }
        if (focus != null && body.findViewWithTag(focus) != null) focus(focus);
        else {
            for (int i = 0; i < body.getChildCount(); i++)
                if (body.getChildAt(i).isFocusable() && !"back".equals(body.getChildAt(i).getTag())) { body.getChildAt(i).requestFocus(); break; }
        }
    }

    private void go(String book) {
        android.content.Intent i = new android.content.Intent(this, ReadingActivity.class);
        if (book != null) i.putExtra("book", book);
        startActivity(i);
    }

    // ---- your Letterboxd watchlist ----

    private boolean lb, lbBusy;

    private void letterboxd(String focus) {
        lb = true;
        open = null;
        JSONArray f = Letterboxd.films(this);
        long at = Letterboxd.fetched(this);
        top("Letterboxd", Letterboxd.user(this) + (f.length() > 0 ? " · " + Letterboxd.total(this) + " to watch" : ""));
        row(lbBusy ? "bringing it up to date…" : "bring it up to date", at > 0 ? "updated " + ago(at) : "↻", f.length() == 0, v -> lbRefresh(), "lb:refresh");
        if (f.length() == 0 && !lbBusy) small("Press above to bring in your watchlist. It has to be public on Letterboxd.");
        if (f.length() > 0) {
            small("OK puts a film on your list here (with what it's about), or opens it if it's there already. Newest added first.");
            label("TO WATCH ON LETTERBOXD");
        }
        for (int i = 0; i < f.length(); i++) {
            JSONObject o = f.optJSONObject(i);
            final String n = o.optString("n"), t = Letterboxd.title(n);
            boolean mine = Watch.find(this, t) != null;
            row((mine ? "★ " : "") + t, Letterboxd.year(n), false, v -> {
                if (Watch.find(this, t) == null) {
                    Watch.add(this, t, "film", "", "on your Letterboxd watchlist", null);
                    lookUpQuietly(t);
                    toast("On your list: " + t);
                }
                lb = false;
                item(t);
            }, "lbf:" + o.optString("s"));
        }
        if (f.length() > Letterboxd.MAX_PAGES * 28 - 1) small("Showing the newest " + f.length() + ".");
        label("");
        row("change your Letterboxd name", Letterboxd.user(this), false, v -> lbUserDialog(), "lb:user");
        if (focus != null && body.findViewWithTag(focus) != null) focus(focus);
        else focus(f.length() > 0 ? "lbf:" + f.optJSONObject(0).optString("s") : "lb:refresh");
        if (!lbBusy && (at == 0 || System.currentTimeMillis() - at > 12 * 3600000L)) lbRefresh();
    }

    private void lbRefresh() {
        if (lbBusy) return;
        lbBusy = true;
        if (lb) letterboxd("lb:refresh");
        new Thread(() -> {
            String why = Letterboxd.refresh(getApplicationContext());
            h.post(() -> {
                lbBusy = false;
                if (why != null) toast(why);
                if (lb && !isFinishing()) letterboxd(String.valueOf(getCurrentFocus() == null ? "" : getCurrentFocus().getTag()));
            });
        }).start();
    }

    private void lbUserDialog() {
        final EditText e = field("your Letterboxd name (or profile link)", 0);
        e.setText(Letterboxd.user(this));
        e.setSelection(e.length());
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Letterboxd").setView(e)
                .setPositiveButton("Save", (dl, w) -> {
                    String u = e.getText().toString().trim();
                    if (u.isEmpty()) return;
                    Letterboxd.setUser(this, u);
                    letterboxd(null);
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }

    private static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        return m < 1 ? "just now" : m < 60 ? m + " min ago" : m < 1440 ? m / 60 + " h ago" : m / 1440 + " d ago";
    }

    private interface Pick { boolean take(JSONObject o); }

    private void section(JSONArray l, Pick pick, boolean bold) {
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (!pick.take(o)) continue;
            final String t = o.optString("t");
            String right = Watch.DONE.equals(o.optString("s")) && o.optDouble("r", 0) > 0 ? ReadingActivity.stars(o.optDouble("r", 0))
                    : !o.optString("up").isEmpty() ? o.optString("up") : Watch.word(o.optString("k"));
            row(t, right + " ▸", bold, v -> item(t), "w:" + t);
            String under = from(o);
            if (!o.optString("note").isEmpty()) under += (under.isEmpty() ? "" : " · ") + o.optString("note");
            if (!under.isEmpty()) small(under);
        }
    }

    // ---- one ----

    private void item(String title) {
        JSONObject o = Watch.find(this, title);
        if (o == null) { open = null; list(null); return; }
        open = o.optString("t");
        lb = false;
        final String t = open;
        String s = o.optString("s"), k = o.optString("k");
        boolean ear = Watch.listens(o), episodes = ear || "tv".equals(k);
        top(t, Watch.word(k) + (from(o).isEmpty() ? "" : " · " + from(o)));

        if (Watch.ON.equals(s)) {
            if (episodes) {
                label("WHERE YOU'RE UP TO");
                row(o.optString("up").isEmpty() ? "say where you're up to" : o.optString("up"), "✎", true, v -> upDialog(t), "up");
                small("OK to change it · ◂ ▸ a step at a time when it ends in a number");
            }
            if (o.optLong("st") > 0) small("started " + day(o.optLong("st")));
            row(ear ? "done with it" : "watched it", "✓", !episodes, v -> {
                Watch.update(this, t, obj("s", Watch.DONE, "fin", System.currentTimeMillis()));
                toast("Done! Give it some stars.");
                item(t);
                focus("stars");
            }, "finish");
            row("back to the list", "", false, v -> { Watch.update(this, t, obj("s", Watch.WANT)); item(t); }, "unstart");
        } else if (Watch.DONE.equals(s)) {
            label("YOUR STARS");
            row(ReadingActivity.stars(o.optDouble("r", 0)), "◂ ▸", true, v -> {}, "stars");
            if (o.optLong("fin") > 0) small((ear ? "finished " : "watched ") + day(o.optLong("fin")));
            row(ear ? "listen again" : "watch again", "", false, v -> { Watch.update(this, t, obj("s", Watch.ON, "st", System.currentTimeMillis())); item(t); }, "again");
        } else {
            row(ear ? "start listening" : "start watching", "▸", true, v -> {
                if (episodes) {
                    Watch.update(this, t, obj("s", Watch.ON, "st", System.currentTimeMillis()));
                    item(t);
                    focus("up");
                } else {                                              // a film: on, or straight to done
                    Watch.update(this, t, obj("s", Watch.ON, "st", System.currentTimeMillis()));
                    item(t);
                    focus("finish");
                }
            }, "start");
            if (o.optLong("at") > 0) small("on your list since " + day(o.optLong("at")));
        }

        label("WHO TOLD YOU");
        row(o.optString("who").isEmpty() ? "add who told you" : o.optString("who"), "✎", false, v -> whoDialog(t), "who");
        if (!o.optString("note").isEmpty()) para(o.optString("note"), INK, 11.5f);

        Ask.Answer a = o.has("c") ? Ask.Answer.decode(o.optString("c")) : null;
        if (a != null) {
            label("ABOUT IT");
            for (String line : a.lines) {
                if (line.isEmpty() || line.equals("@") || line.startsWith("%") || line.startsWith("+") || line.startsWith(">")) continue;
                String x = line.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
                if (x.startsWith("#")) label(x.substring(1));
                else if (x.startsWith("~")) small(x.substring(1));
                else if (x.startsWith("=")) {
                    int bar = x.indexOf('|');
                    row(bar > 1 ? x.substring(1, bar).toLowerCase(Locale.US) : "", bar >= 0 ? x.substring(bar + 1) : x.substring(1), false, null, null);
                } else para(x, INK, 11.5f);
            }
            row(looking ? "looking it up…" : "look it up again", "↻", false, v -> lookUp(t), "look");
        } else row(looking ? "looking it up…" : "look it up", "?", false, v -> lookUp(t), "look");

        label("");
        row("change what it is (" + Watch.word(k) + ")", "", false, v -> kindDialog(t), "kind");
        row("take it off the list", "", false, v -> new AlertDialog.Builder(this)
                .setMessage("Take “" + t + "” off your list?")
                .setPositiveButton("Take it off", (dl, w) -> { Watch.remove(this, t); open = null; list("add"); })
                .setNegativeButton("Keep", null).show(), "remove");
        if (getCurrentFocus() == null || !getCurrentFocus().isShown()) {
            for (String f : new String[]{"up", "stars", "start", "finish"}) if (body.findViewWithTag(f) != null) { focus(f); break; }
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        View f = getCurrentFocus();
        int k = e.getKeyCode();
        if (open != null && f != null && e.getAction() == KeyEvent.ACTION_DOWN
                && (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int dir = k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            JSONObject o = Watch.find(this, open);
            if (o != null && "stars".equals(f.getTag())) {
                Watch.update(this, open, obj("r", Math.max(0, Math.min(5, o.optDouble("r", 0) + dir * 0.5))));
                item(open);
                focus("stars");
                return true;
            }
            if (o != null && "up".equals(f.getTag())) {             // "S2 E4" → "S2 E5"; "ep 112" → "ep 113"
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*?)(\\d+)(\\D*)$").matcher(o.optString("up"));
                if (m.find()) {
                    int n = Math.max(0, Integer.parseInt(m.group(2)) + dir);
                    Watch.update(this, open, obj("up", m.group(1) + n + m.group(3)));
                    item(open);
                    focus("up");
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---- looking up ----

    private void lookUp(final String t) {
        if (looking) return;
        JSONObject o = Watch.find(this, t);
        if (o == null) return;
        String k = o.optString("k");
        final String q = t + ("tv".equals(k) ? " tv series" : "film".equals(k) ? " film" : "podcast".equals(k) ? " podcast" : "");
        looking = true;
        item(t);
        focus("look");
        new Thread(() -> {
            Ask.Answer a = null;
            try { a = Ask.answer(getApplicationContext(), q); } catch (Exception ignored) {}
            if (a == null || a.lines.isEmpty()) try { a = Ask.answer(getApplicationContext(), t); } catch (Exception ignored) {}
            final Ask.Answer got = a;
            h.post(() -> {
                looking = false;
                if (got != null && !got.lines.isEmpty()) Watch.update(this, t, obj("c", got.encode()));
                else toast("Couldn't find it. Is there signal?");
                if (t.equals(open)) { item(t); focus("kind"); }
            });
        }).start();
    }

    // ---- typing ----

    private void addDialog() {
        final String[] labels = {"a film", "a show", "a podcast", "a book", "something else"};
        AlertDialog pick = new AlertDialog.Builder(this).setTitle("What did they tell you about?")
                .setItems(labels, (dl, w) -> addDialog(w == 3 ? "book" : Watch.KINDS[w < 3 ? w : 3])).create();
        pick.show();
        Contrast.watch(pick.getWindow());
    }

    private void addDialog(final String kind) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final EditText title = field("title", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final EditText who = field("who told you (if you like)", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        final boolean book = "book".equals(kind);
        final EditText note = field(book ? "author (if you like)" : "a note (where to find it…)",
                book ? InputType.TYPE_TEXT_FLAG_CAP_WORDS : InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(title);
        if (book) { box.addView(note); box.addView(who); } else { box.addView(who); box.addView(note); }
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Add " + ("other".equals(kind) ? "something" : book ? "a book" : "a " + Watch.word(kind))).setView(box)
                .setPositiveButton("Add", (dl, w) -> {
                    String t = title.getText().toString().trim();
                    if (t.isEmpty()) return;
                    if (book) {
                        Books.add(this, t, note.getText().toString().trim(), 0, null);
                        if (!who.getText().toString().trim().isEmpty()) Books.update(this, t, obj("who", who.getText().toString().trim()));
                        toast("On your reading list: " + t);
                        list("books");
                        return;
                    }
                    Watch.add(this, t, kind, who.getText().toString().trim(), note.getText().toString().trim(), null);
                    String at = Watch.find(this, t).optString("t");
                    if (!"other".equals(kind)) lookUpQuietly(at);
                    list("w:" + at);
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        title.requestFocus();
    }

    /** Fetches a film or show's card in the background after it's added, so it's there to read later with no signal. */
    private void lookUpQuietly(final String t) {
        JSONObject o = Watch.find(this, t);
        if (o == null || Watch.listens(o)) return;
        final String q = t + ("tv".equals(o.optString("k")) ? " tv series" : " film");
        new Thread(() -> {
            try {
                Ask.Answer a = Ask.answer(getApplicationContext(), q);
                if (Watch.isWatchable(a)) Watch.update(getApplicationContext(), t, obj("c", a.encode()));
            } catch (Exception ignored) {}
        }).start();
    }

    private void whoDialog(final String t) {
        JSONObject o = Watch.find(this, t);
        if (o == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final EditText who = field("who told you", InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        who.setText(o.optString("who"));
        final EditText note = field("a note", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        note.setText(o.optString("note"));
        box.addView(who);
        box.addView(note);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(t).setView(box)
                .setPositiveButton("Save", (dl, w) -> {
                    Watch.update(this, t, obj("who", who.getText().toString().trim(), "note", note.getText().toString().trim()));
                    item(t);
                    focus("who");
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        who.requestFocus();
        who.setSelection(who.length());
    }

    private void upDialog(final String t) {
        JSONObject o = Watch.find(this, t);
        if (o == null) return;
        final EditText e = field(Watch.listens(o) ? "episode (e.g. ep 112)" : "where you're up to (e.g. S2 E4)", 0);
        e.setText(o.optString("up").isEmpty() ? (Watch.listens(o) ? "ep 1" : "S1 E1") : o.optString("up"));
        e.selectAll();
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(t).setView(e)
                .setPositiveButton("Save", (dl, w) -> {
                    Watch.update(this, t, obj("up", e.getText().toString().trim()));
                    item(t);
                    focus("up");
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }

    private void kindDialog(final String t) {
        final String[] labels = {"a film", "a show", "a podcast", "something else"};
        AlertDialog pick = new AlertDialog.Builder(this).setTitle(t)
                .setItems(labels, (dl, w) -> { Watch.update(this, t, obj("k", Watch.KINDS[w])); item(t); focus("kind"); }).create();
        pick.show();
        Contrast.watch(pick.getWindow());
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

    private static String from(JSONObject o) { return o.optString("who").isEmpty() ? "" : "from " + o.optString("who"); }

    private static String day(long t) {
        return new SimpleDateFormat("d MMM yyyy", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }

    private static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) {}
        return o;
    }
}
