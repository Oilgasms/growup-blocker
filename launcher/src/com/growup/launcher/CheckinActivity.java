package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CHECK IN, on the phone: everything you track by hand, about yesterday (then any day you missed, up to a week).
 * READ? (no / a book you're reading / a new one; the page you're on; finished it, and stars), WORKOUT? (each slot
 * planned in your sheet and not yet marked: done, rest, missed; drinks and weight), BIBLE? (the readings not yet
 * ticked in the sheet; ones read in the phone's Bible come ticked). What's in your sheets already shows as done,
 * and ALSO lists what the phone kept by itself. SAVE, and on to the next day missed, if any.
 */
public class CheckinActivity extends ToolActivity {
    private String day;
    private int left;                                       // days to catch up, this one included
    private JSONObject q = new JSONObject();
    private boolean sheetLoading = true;

    private String read;                                   // null: not answered · "" no · a title · "+" a new one
    private boolean finished;
    private int stars;
    private final Map<String, String> slots = new LinkedHashMap<>();   // slot → done|rest|missed
    private boolean[] bible;
    private EditText page, title, drinks, weight, recAlbum, recArtist;
    private final java.util.Set<Integer> recs = new java.util.TreeSet<>();   // shelf records put on that day
    private boolean newRec, newEssay;
    private Boolean drew;                                                   // null: not answered
    private final java.util.Set<Long> sketchPick = new java.util.HashSet<>();
    private final java.util.Map<Long, android.graphics.Bitmap> thumbs = new java.util.HashMap<>();
    private final java.util.Set<Integer> essays = new java.util.TreeSet<>();   // saved essays read that day
    private EditText essayT;
    private String recFmt = "vinyl";
    private boolean saving;

    static void open(Context c) {
        c.startActivity(new Intent(c, CheckinActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        page = field("page you're on now (optional)", InputType.TYPE_CLASS_NUMBER, "page");
        title = field("the book's title", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, "title");
        drinks = field("drinks", InputType.TYPE_CLASS_NUMBER, "drinks");
        weight = field("weight", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, "weight");
        recAlbum = field("album", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, "recAlbum");
        recArtist = field("artist", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, "recArtist");
        essayT = field("its title, or the link", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, "essayT");
        List<String> pend = Checkin.pending(this);
        if (pend.isEmpty()) {                                    // all caught up: the tracker instead
            JSONArray hs = Habits.board(this, 28);
            if (hs.length() > 0) tracker(hs); else finish();
            return;
        }
        load(pend.get(0), pend.size());
    }

    /** A day to ask about: the phone's part at once, the sheets' when they come. */
    private void load(String d, int n) {
        day = d;
        left = n;
        read = null; finished = false; stars = 0; slots.clear(); bible = null; sheetLoading = true;
        recs.clear(); newRec = false; essays.clear(); newEssay = false; drew = null; sketchPick.clear();
        for (EditText e : new EditText[]{page, title, drinks, weight, recAlbum, recArtist, essayT}) e.setText("");
        q = Checkin.questions(this, day, false);
        render("read:");
        final String asked = d;
        new Thread(() -> {
            final JSONObject full = Checkin.questions(getApplicationContext(), asked, true);
            h.post(() -> {
                if (isFinishing() || !asked.equals(day)) return;
                q = full;
                sheetLoading = false;
                JSONObject ex = q.optJSONObject("extra");
                if (ex != null) {
                    if (drinks.getText().length() == 0) drinks.setText(ex.optString("drinks"));
                    if (weight.getText().length() == 0) weight.setText(ex.optString("weight"));
                }
                Object at = focusedTag();
                render(at == null ? "read:" : at);
            });
        }, "checkin").start();
    }

    private EditText field(String hint, int type, String tag) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        e.setHintTextColor(FADE);
        e.setTag(tag);
        return e;
    }

    private Object focusedTag() {
        View f = getCurrentFocus();
        return f == null ? null : f.getTag();
    }

    /** "Yesterday", or "Tue" for a day further back. */
    private String heading() {
        if (q.optBoolean("yesterday")) return "Yesterday";
        String l = Checkin.label(day);
        return l.charAt(0) + l.substring(1, 3).toLowerCase(java.util.Locale.US);
    }

    /** The whole page again from the answers so far; focus back where it was. */
    private void render(Object focus) {
        top(heading(), Checkin.label(day) + (left > 1 ? " · then " + (left - 1) + " more missed" : " · a few quick ones"));

        // READ?
        label("READ?");
        JSONObject had = q.optJSONObject("read");
        if (had != null && read == null) read = had.optString("t");
        choice("no", "", "".equals(read), () -> { read = ""; render("read:"); }, "read:");
        JSONArray books = q.optJSONArray("books");
        for (int i = 0; books != null && i < books.length(); i++) {
            final JSONObject bk = books.optJSONObject(i);
            final String t = bk.optString("t");
            String at = bk.optInt("p") > 0 ? "p." + bk.optInt("p") + (bk.optInt("n") > 0 ? " of " + bk.optInt("n") : "") : "";
            choice(t, at, t.equals(read), () -> { read = t; render("read:" + t); }, "read:" + t);
            if (t.equals(read)) bookMore();
        }
        choice("+ a new book", "", "+".equals(read), () -> { read = "+"; render("read:+"); }, "read:+");
        if ("+".equals(read)) { add(title); bookMore(); }

        // WORKOUT?
        JSONArray w = q.optJSONArray("workout"), logged = q.optJSONArray("logged");
        if (sheetLoading) { label("WORKOUT · BIBLE"); para("looking at your sheets…", FADE, 10); }
        else if (q.has("sheetError")) { label("WORKOUT · BIBLE"); para(q.optString("sheetError"), FADE, 10); }
        boolean anyW = (w != null && w.length() > 0) || (logged != null && logged.length() > 0) || q.has("extra");
        if (anyW) {
            label("WORKOUT?");
            for (int i = 0; logged != null && i < logged.length(); i++) para("✓ " + logged.optString(i) + " · in your sheet", FADE, 10);
            for (int i = 0; w != null && i < w.length(); i++) {
                final JSONObject s = w.optJSONObject(i);
                final String slot = s.optString("slot");
                para(slot + (s.optString("plan").isEmpty() ? "" : " · " + s.optString("plan")), INK, 11);
                LinearLayout three = new LinearLayout(this);
                for (final String v : new String[]{"done", "rest", "missed"})
                    three.addView(pill(v, v.equals(slots.get(slot)), () -> { slots.put(slot, v); render("w:" + slot + ":" + v); },
                            "w:" + slot + ":" + v));
                body.addView(three);
            }
            JSONObject ex = q.optJSONObject("extra");
            if (ex != null) {
                para((ex.has("drinks") ? "drinks" : "") + (ex.has("drinks") && ex.has("weight") ? "  ·  " : "") + (ex.has("weight") ? "weight" : ""), FADE, 9);
                LinearLayout two = new LinearLayout(this);
                if (ex.has("drinks")) two.addView(detach(drinks), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (ex.has("weight")) two.addView(detach(weight), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                body.addView(two);
            }
        }

        // BIBLE?
        JSONArray bs = q.optJSONArray("bible");
        if (bs != null && bs.length() > 0) {
            label("BIBLE?");
            if (q.optBoolean("bibleDone")) para("✓ all " + bs.length() + " readings · in your sheet", FADE, 10);
            else {
                if (bible == null) {
                    bible = new boolean[bs.length()];
                    for (int i = 0; i < bs.length(); i++) bible[i] = bs.optJSONObject(i).optBoolean("done") || bs.optJSONObject(i).optBoolean("ticked");
                }
                boolean all = true;
                for (boolean x : bible) all &= x;
                final boolean allNow = all;
                choice("all " + bs.length() + " read", "", all, () -> { for (int i = 0; i < bible.length; i++) bible[i] = !allNow; render("b:all"); }, "b:all");
                for (int i = 0; i < bs.length(); i++) {
                    final int k = i;
                    JSONObject r = bs.optJSONObject(i);
                    String note = r.optBoolean("done") ? "in sheet" : r.optBoolean("ticked") ? "read on the phone" : r.optString("label").toLowerCase(java.util.Locale.US);
                    choice(r.optString("ref").isEmpty() ? r.optString("label") : r.optString("ref"), note,
                            bible[i], () -> { bible[k] = !bible[k]; render("b:" + k); }, "b:" + k);
                }
            }
        }

        // RECORDS? vinyl, CDs, tapes: the music the phone can't hear
        JSONArray shelf = q.optJSONArray("shelf"), spun = q.optJSONArray("spun");
        label("RECORDS?");
        for (int i = 0; spun != null && i < spun.length(); i++) {
            JSONObject x = spun.optJSONObject(i);
            para("✓ " + x.optString("t") + (x.optString("a").isEmpty() ? "" : " · " + x.optString("a")) + " · " + Records.word(x.optString("f")).toLowerCase(java.util.Locale.US), FADE, 10);
        }
        for (int i = 0; shelf != null && i < shelf.length(); i++) {
            final int k = i;
            JSONObject s = shelf.optJSONObject(i);
            choice(s.optString("t") + (s.optString("a").isEmpty() ? "" : " · " + s.optString("a")), Records.word(s.optString("f")).toLowerCase(java.util.Locale.US),
                    recs.contains(k), () -> { if (!recs.remove(k)) recs.add(k); render("rec:" + k); }, "rec:" + k);
        }
        choice(shelf != null && shelf.length() > 0 ? "+ another record" : "+ put a record on", "", newRec, () -> { newRec = !newRec; render("rec:+"); }, "rec:+");
        if (newRec) {
            add(recAlbum);
            add(recArtist);
            LinearLayout three = new LinearLayout(this);
            for (final String f : Records.FORMATS)
                three.addView(pill(Records.word(f), f.equals(recFmt), () -> { recFmt = f; render("rf:" + f); }, "rf:" + f));
            body.addView(three);
        }

        // DREW? a sketch in the notebook; the photo of it, if there is one, into the diary
        JSONObject dr = q.optJSONObject("draw");
        if (dr != null) {
            label("DREW?");
            JSONArray kept = dr.optJSONArray("kept");
            for (int i = 0; kept != null && i < kept.length(); i++) para("✓ sketch kept · " + kept.optJSONObject(i).optString("prompt"), FADE, 10);
            if (drew == null && dr.optBoolean("did")) drew = true;
            choice("no", "", Boolean.FALSE.equals(drew), () -> { drew = false; render("dr:no"); }, "dr:no");
            choice("yes", "the prompt was: " + dr.optString("prompt"), Boolean.TRUE.equals(drew), () -> { drew = true; render("dr:yes"); }, "dr:yes");
            JSONArray ph = dr.optJSONArray("photos");
            if (Boolean.TRUE.equals(drew) && ph != null && ph.length() > 0) {
                para("a photo of it? press it to keep it in the diary", FADE, 9);
                java.util.List<Long> ids = new java.util.ArrayList<>();
                for (int i = 0; i < ph.length(); i++) ids.add(ph.optLong(i));
                body.addView(SketchActivity.strip(this, ids, sketchPick, thumbs,
                        id -> { if (!sketchPick.remove(id)) sketchPick.add(id); render("sk:" + id); },
                        () -> h.post(() -> { Object at = focusedTag(); render(at == null ? "dr:yes" : at); })));
            }
            if (Boolean.FALSE.equals(drew)) {
                Calendar nx = Calendar.getInstance();
                para("no matter · today's, if you've two minutes: " + Sketches.prompt(nx), FADE, 9);
            }
        }

        // AN ESSAY? gently: what's waiting, or one that wasn't on the list
        JSONArray ew = q.optJSONArray("essays");
        label("AN ESSAY?");
        for (int i = 0; ew != null && i < ew.length(); i++) {
            final int k = i;
            choice(ew.optJSONObject(i).optString("t"), "read it", essays.contains(k), () -> { if (!essays.remove(k)) essays.add(k); render("es:" + k); }, "es:" + k);
        }
        choice((ew != null && ew.length() > 0) ? "+ a different one" : "+ I read one", "", newEssay, () -> { newEssay = !newEssay; render("es:+"); }, "es:+");
        if (newEssay) add(essayT);
        if (q.optInt("essayWeek") == 0 && ew != null && ew.length() > 0 && !newEssay && essays.isEmpty())
            para("none this week yet · no rush: “" + ew.optJSONObject(0).optString("t") + "” will keep", FADE, 9);

        // ALSO: what the phone kept by itself
        JSONArray also = q.optJSONArray("also");
        if (also != null && also.length() > 0) {
            label("ALSO " + (q.optBoolean("yesterday") ? "YESTERDAY" : Checkin.label(day).substring(0, 3)));
            for (int i = 0; i < also.length(); i++) para("· " + also.optString(i), FADE, 10);
        }

        button(saving ? "SAVING…" : left > 1 ? "SAVE · NEXT DAY" : "SAVE", v -> save(), "save");
        row("skip this day", "", false, v -> skip(), "skip");
        View f = body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
        else if (body.findViewWithTag("read:") != null) body.findViewWithTag("read:").requestFocus();
    }

    /** Under the book picked: the page now, finished it?, and stars once finished. */
    private void bookMore() {
        add(page);
        choice("finished it", "", finished, () -> { finished = !finished; render("fin"); }, "fin");
        if (finished) {
            LinearLayout five = new LinearLayout(this);
            for (int i = 1; i <= 5; i++) {
                final int n = i;
                five.addView(pill(i <= stars ? "★" : "☆", i <= stars, () -> { stars = n; render("star:" + n); }, "star:" + i));
            }
            body.addView(five);
            if (q.optBoolean("tracker")) para("goes into your book tracker", FADE, 9);
        }
    }

    private static <T extends View> T detach(T v) {
        if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
        return v;
    }

    private void add(EditText e) {
        detach(e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (int) (18 * d);
        body.addView(e, lp);
    }

    /** "● title ........ p.120" or "○ …": one press picks it. */
    private void choice(String left, String right, boolean on, final Runnable pick, String tag) {
        row((on ? "● " : "○ ") + left, right, on, v -> pick.run(), tag);
    }

    private void save() {
        if (saving) return;
        try {
            JSONObject a = new JSONObject().put("d", day);
            if (read != null) {
                if (read.isEmpty()) a.put("read", new JSONObject().put("none", true));
                else {
                    String t = "+".equals(read) ? title.getText().toString().trim() : read;
                    if ("+".equals(read) && t.isEmpty()) { toast("Type the book's title first"); title.requestFocus(); return; }
                    int pg = 0;
                    try { pg = Integer.parseInt(page.getText().toString().trim()); } catch (Exception ignored) {}
                    a.put("read", new JSONObject().put("t", t).put("page", pg).put("finished", finished).put("stars", stars));
                }
            }
            if (!slots.isEmpty()) a.put("workout", new JSONObject(slots));
            JSONArray rs = new JSONArray(), shelf = q.optJSONArray("shelf");
            for (int k : recs) { JSONObject s = shelf.optJSONObject(k); rs.put(new JSONObject().put("t", s.optString("t")).put("a", s.optString("a")).put("f", s.optString("f"))); }
            if (newRec && recAlbum.getText().toString().trim().length() > 0)
                rs.put(new JSONObject().put("t", recAlbum.getText().toString().trim()).put("a", recArtist.getText().toString().trim()).put("f", recFmt));
            if (rs.length() > 0) a.put("records", rs);
            JSONArray es = new JSONArray(), ew = q.optJSONArray("essays");
            for (int k : essays) es.put(new JSONObject().put("id", ew.optJSONObject(k).optString("id")));
            if (newEssay && essayT.getText().toString().trim().length() > 0) es.put(new JSONObject().put("t", essayT.getText().toString().trim()));
            if (es.length() > 0) a.put("essays", es);
            if (drew != null) {
                JSONArray pk = new JSONArray();
                for (long id : sketchPick) pk.put(id);
                a.put("draw", new JSONObject().put("yes", drew).put("photos", pk));
            }
            JSONObject ex = q.optJSONObject("extra");
            if (ex != null) {
                String dr = drinks.getText().toString().trim(), we = weight.getText().toString().trim();
                if (!dr.isEmpty() && !dr.equals(ex.optString("drinks"))) a.put("drinks", dr);
                if (!we.isEmpty() && !we.equals(ex.optString("weight"))) a.put("weight", we);
            }
            JSONArray bs = q.optJSONArray("bible");
            if (bible != null && bs != null) {
                boolean changed = false;
                JSONArray b = new JSONArray();
                for (int i = 0; i < bible.length; i++) { b.put(bible[i]); changed |= bible[i] != bs.optJSONObject(i).optBoolean("done"); }
                if (changed) a.put("bible", b);
            }
            send(a, "Saved");
        } catch (Exception e) { toast("Couldn't save that"); }
    }

    private void skip() {
        try { send(new JSONObject().put("d", day).put("skip", true), "Skipped"); } catch (Exception ignored) {}
    }

    private void send(final JSONObject a, final String said) {
        saving = true;
        render("save");
        final Context app = getApplicationContext();
        new Thread(() -> {
            final JSONObject r = Checkin.answer(app, a);
            h.post(() -> {
                saving = false;
                if (r.has("error")) { toast(r.optString("error")); render("save"); return; }
                String more = r.optBoolean("queued") ? " · the sheet gets it when there's signal" : "";
                if (r.has("book")) more += " · " + r.optString("book");
                toast(said + more);
                JSONArray pend = r.optJSONArray("pending");
                if (pend != null && pend.length() > 0) load(pend.optString(0), pend.length());   // the next day missed
                else if (r.optJSONArray("habits") != null && (r.optJSONArray("habits").length() > 0
                        || r.optJSONObject("essays") != null && (r.optJSONObject("essays").optInt("month") > 0 || r.optJSONObject("essays").optInt("waiting") > 0))) { essayStats = r.optJSONObject("essays"); tracker(r.optJSONArray("habits")); }
                else finish();
            });
        }, "checkin-save").start();
    }

    /**
     * The payoff, once you're caught up: four weeks of dots per habit (● did it, ○ didn't, – rest), the run,
     * the month's votes for who you're becoming, and for anything missed yesterday the two-minute version for today.
     */
    private boolean done;
    private JSONObject essayStats;

    void tracker(JSONArray hs) {
        done = true;
        top("Checked in ✓", "the last four weeks · ● did it  ○ didn't  – rest");
        java.util.List<String> nudge = new java.util.ArrayList<>();
        for (int i = 0; i < hs.length(); i++) {
            JSONObject h = hs.optJSONObject(i);
            int run = h.optInt("run");
            label(h.optString("name") + (run > 1 ? " · " + run + " DAYS" : ""));
            TextView dots = text(15, INK, false);
            dots.setText(Habits.dots(h.optString("cells"), h.optString("from")));
            dots.setLetterSpacing(0.05f);
            dots.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
            body.addView(dots);
            int m = h.optInt("month");
            para(m + (m == 1 ? " vote" : " votes") + " this month for: I'm " + h.optString("who")
                    + (h.optInt("best") > run && h.optInt("best") > 2 ? " · best run " + h.optInt("best") : ""), FADE, 9);
            if (h.optBoolean("missed")) nudge.add((h.optBoolean("twice") ? "twice now · " : "") + h.optString("name").toLowerCase(java.util.Locale.US)
                    + ": just " + h.optString("easy") + " today");
        }
        JSONObject es = essayStats != null ? essayStats : Essays.stats(this);
        if (es.optInt("month") > 0 || es.optInt("waiting") > 0) {
            label("ESSAYS");
            int w = es.optInt("week"), m = es.optInt("month"), waiting = es.optInt("waiting");
            para((w > 0 ? w + " this week · " : "") + m + " in the last month" + (waiting > 0 ? " · " + waiting + " waiting for you" : ""), FADE, 9);
            if (w == 0 && waiting > 0) para("One a week is plenty. Something slow for the weekend?", INK, 10);
        }
        if (!nudge.isEmpty()) {
            label("NEVER MISS TWICE");
            for (String n : nudge) para("· " + n, INK, 11);
            para("Missing once is an accident. Missing twice is the start of a new habit.", FADE, 9);
        }
        button("START THE DAY", v -> finish(), "go");
        View g = body.findViewWithTag("go");
        if (g != null) g.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (done) { finish(); return; }
        Checkin.later(this);                                    // asks again next time (three times a day at most)
        super.onBackPressed();
    }
}
