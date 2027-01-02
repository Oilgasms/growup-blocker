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
 * READ? (no / every book you read that day, and a new one; each with the page you're on, finished it, and stars), WORKOUT? (each slot
 * planned in your sheet and not yet marked: done, rest, missed; drinks and weight), BIBLE? (the readings not yet
 * ticked in the sheet; ones read in the phone's Bible come ticked). What's in your sheets already shows as done,
 * and ALSO lists what the phone kept by itself. SAVE, and on to the next day missed, if any.
 */
public class CheckinActivity extends ToolActivity {
    private String day;
    private int left;                                       // days to catch up, this one included
    private JSONObject q = new JSONObject();
    private boolean sheetLoading = true;

    private boolean readNone, readTouched;                 // "no" · you picked something yourself
    private final java.util.LinkedHashSet<String> reads = new java.util.LinkedHashSet<>();   // titles read that day; "+" a new one
    private final Map<String, EditText> pages = new java.util.HashMap<>();   // title → the page you're on now
    private final java.util.Set<String> fin = new java.util.HashSet<>();     // finished that day
    private final Map<String, Integer> starsOf = new java.util.HashMap<>();
    private final Map<String, String> slots = new LinkedHashMap<>();   // slot → done|rest|missed
    private boolean[] bible;
    private EditText title, drinks, weight, extraWhat, bibleNote;
    private String extraSlot;                                               // a workout that wasn't planned: which cell
    private RecordFinder recFind;
    private final Map<String, EditText> podNotes = new LinkedHashMap<>();   // episode title → your comment
    private boolean newPod;                                                 // one the phone didn't catch
    private EditText podT, podShow, podNote;
    private final java.util.List<JSONObject> moreRecs = new java.util.ArrayList<>();   // new records added so far that day
    private final java.util.Set<Integer> recs = new java.util.TreeSet<>();   // shelf records put on that day
    private boolean newRec, newEssay;
    private Boolean drew;                                                   // null: not answered
    private final java.util.Set<Integer> essays = new java.util.TreeSet<>();   // saved essays read that day
    private EditText essayT;
    private final Map<Integer, EditText> essayNotes = new java.util.HashMap<>();   // a line on each essay read
    private String recFmt = "vinyl";
    private boolean saving;
    private boolean extras;                                                 // records and essays opened up

    static void open(Context c) {
        c.startActivity(new Intent(c, CheckinActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    /** From TOOLS ▸ log: missed days first, else the week to pick from (log today, or redo a day). */
    static void pick(Context c) {
        c.startActivity(new Intent(c, CheckinActivity.class).putExtra("pick", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private boolean picked;                                                 // a day chosen by hand, not one it asked about

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        title = field("the book's title", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, "title");
        drinks = field("drinks", InputType.TYPE_CLASS_NUMBER, "drinks");
        weight = field("weight", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, "weight");
        extraWhat = field("what was it? (walk w/ Jo, basketball…)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, "xw:what");
        bibleNote = field("a line on it (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, "b:note");
        recFind = new RecordFinder(this, "rf", this::render);
        podT = field("the episode", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, "podT");
        podShow = field("the show (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, "podShow");
        podNote = field("what did you think? (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE, "podNote");
        podNote.setSingleLine(false);
        podNote.setMaxLines(6);
        essayT = field("its title, or the link", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, "essayT");
        List<String> pend = Checkin.onPhone(this);
        if (pend.isEmpty()) {                                    // all caught up: the tracker instead
            JSONArray hs = Habits.board(this, 28);
            JSONObject es = Essays.stats(this);
            if (getIntent().getBooleanExtra("pick", false) || hs.length() > 0 || es.optInt("month") > 0 || es.optInt("waiting") > 0) tracker(hs); else finish();
            return;
        }
        load(pend.get(0), pend.size());
    }

    /** A day picked from the week: today, or one to redo. */
    private void pickDay(String d) {
        picked = true;
        done = false;
        load(d, 0);
    }

    /** A day to ask about: the phone's part at once, the sheets' when they come. */
    private void load(String d, int n) {
        day = d;
        left = n;
        readNone = false; readTouched = false; reads.clear(); pages.clear(); fin.clear(); starsOf.clear(); slots.clear(); bible = null; sheetLoading = true;
        recs.clear(); newRec = false; essays.clear(); essayNotes.clear(); newEssay = false; newPod = false;
        for (EditText e : new EditText[]{podT, podShow, podNote}) e.setText(""); drew = null; extras = false;
        for (EditText e : new EditText[]{title, drinks, weight, essayT, extraWhat, bibleNote}) e.setText("");
        extraSlot = null;
        recFind.clear();
        moreRecs.clear();
        podNotes.clear();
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
                if (bibleNote.getText().length() == 0) bibleNote.setText(q.optString("bibleNote"));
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
        if (day.equals(Checkin.today())) return "Today";
        String l = Checkin.label(day);
        return l.charAt(0) + l.substring(1, 3).toLowerCase(java.util.Locale.US);
    }

    /** The whole page again from the answers so far; focus back where it was. */
    private void render(Object focus) {
        top(heading(), Checkin.label(day) + (left > 1 ? " · then " + (left - 1) + " more missed"
                : Checkin.answered(this, day) ? " · logged already: change what you like" : " · a few quick ones"));

        // AS PLANNED: the usual day in one press (yes to the book you're on, planned workouts done, all the readings)
        JSONArray bks = q.optJSONArray("books"), plan = q.optJSONArray("workout"), bibs = q.optJSONArray("bible");
        boolean canFill = (bks != null && bks.length() > 0) || (plan != null && plan.length() > 0) || (bibs != null && bibs.length() > 0 && !q.optBoolean("bibleDone"));
        if (canFill) row("✓ AS PLANNED", "fills it in: check, then SAVE", true, v -> {
            if (bks != null && bks.length() > 0 && reads.isEmpty()) { readNone = false; reads.add(bks.optJSONObject(0).optString("t")); }
            for (int i = 0; plan != null && i < plan.length(); i++) slots.put(plan.optJSONObject(i).optString("slot"), "done");
            if (bibs != null && bibs.length() > 0) { bible = new boolean[bibs.length()]; java.util.Arrays.fill(bible, true); }
            render("save");
        }, "plan");

        // READ?
        JSONArray books = q.optJSONArray("books");
        label(books != null && books.length() > 1 ? "READ? · every book you read" : "READ?");
        JSONArray had = q.optJSONArray("readAll");                          // already logged for that day
        if (!readTouched && reads.isEmpty() && !readNone && had != null)
            for (int i = 0; i < had.length(); i++) reads.add(had.optJSONObject(i).optString("t"));
        choice("no", "", readNone, () -> { readTouched = true; readNone = true; reads.clear(); render("read:"); }, "read:");
        java.util.Set<String> listed = new java.util.HashSet<>();
        for (int i = 0; books != null && i < books.length(); i++) {
            final JSONObject bk = books.optJSONObject(i);
            final String t = bk.optString("t");
            listed.add(t);
            String at = bk.optInt("p") > 0 ? "p." + bk.optInt("p") + (bk.optInt("n") > 0 ? " of " + bk.optInt("n") : "") : "";
            bookChoice(t, at);
        }
        for (String t : new java.util.ArrayList<>(reads))                   // logged that day, but not on the reading list now
            if (!"+".equals(t) && !listed.contains(t)) bookChoice(t, "");
        choice("+ a new book", "", reads.contains("+"), () -> { toggleRead("+"); render("read:+"); }, "read:+");
        if (reads.contains("+")) {
            add(title);
            bookMore("+");
            choice("+ another new book", "", false, () -> {                   // this one becomes its own, and a fresh box opens
                String nt = title.getText().toString().trim();
                if (nt.isEmpty()) { toast("Type this one's title first"); title.requestFocus(); return; }
                java.util.List<String> order = new java.util.ArrayList<>(reads);
                reads.clear();
                for (String x : order) reads.add("+".equals(x) ? nt : x);
                pageOf(nt).setText(pageOf("+").getText());
                pageOf("+").setText("");
                if (fin.remove("+")) fin.add(nt);
                if (starsOf.containsKey("+")) starsOf.put(nt, starsOf.remove("+"));
                title.setText("");
                reads.add("+");
                render("read:+");
            }, "read:another");
        }

        // WORKOUT?
        JSONArray w = q.optJSONArray("workout"), logged = q.optJSONArray("logged");
        if (sheetLoading) { label("WORKOUT · BIBLE"); para("looking at your sheets…", FADE, 10); }
        else if (q.has("sheetError")) { label("WORKOUT · BIBLE"); para(q.optString("sheetError"), FADE, 10); }
        JSONArray free = q.optJSONArray("free");
        boolean anyW = (w != null && w.length() > 0) || (logged != null && logged.length() > 0) || q.has("extra") || (free != null && free.length() > 0);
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
            if (free != null && free.length() > 0) {                      // one that wasn't planned: into a free cell, green
                choice("+ a workout that wasn't planned", "", extraSlot != null, () -> { extraSlot = extraSlot == null ? free.optString(free.length() - 1) : null; render(extraSlot == null ? "xw" : "xw:what"); }, "xw");
                if (extraSlot != null) {
                    LinearLayout ps = new LinearLayout(this);
                    for (int i = 0; i < free.length(); i++) {
                        final String sl = free.optString(i);
                        ps.addView(pill(sl, sl.equals(extraSlot), () -> { extraSlot = sl; render("xw:" + sl); }, "xw:" + sl));
                    }
                    body.addView(ps);
                    add(extraWhat);
                }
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
            add(bibleNote);
        }

        // DREW? in the notebook
        JSONObject dr = q.optJSONObject("draw");
        if (dr != null) {
            label("DREW?");
            if (drew == null && dr.optBoolean("did")) drew = true;
            choice("no", "", Boolean.FALSE.equals(drew), () -> { drew = false; render("dr:no"); }, "dr:no");
            choice("yes", "", Boolean.TRUE.equals(drew), () -> { drew = true; render("dr:yes"); }, "dr:yes");
        }

        // records and essays: folded into one line, unless they're in use for this day
        JSONArray shelf = q.optJSONArray("shelf"), spun = q.optJSONArray("spun");
        JSONArray ewNow = q.optJSONArray("essays");
        boolean readerDay = ewNow != null && ewNow.length() > 0 && day.equals(ewNow.optJSONObject(0).optString("day"));   // a Friday Reader essay for this day
        boolean showExtras = extras || readerDay || (Records.LOG && spun != null && spun.length() > 0) || !recs.isEmpty() || !moreRecs.isEmpty() || newRec || !essays.isEmpty() || newEssay;
        if (!showExtras) {
            label("ALSO");
            JSONArray wait = q.optJSONArray("essays");                     // the gentle essay nudge stays in sight
            String hint = wait != null && wait.length() > 0 && q.optInt("essayWeek") == 0 ? wait.length() + (wait.length() > 1 ? " essays" : " essay") + " waiting" : "";
            choice(Records.LOG ? "+ a record, or an essay" : "+ an essay", hint, false, () -> { extras = true; render("rec:+"); }, "extras");
        } else {
        // RECORDS? vinyl, CDs, tapes: the music the phone can't hear (when logging them is on)
        if (Records.LOG) {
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
        choice(shelf != null && shelf.length() > 0 ? "+ another record" : "+ put a record on", "", newRec, () -> { newRec = !newRec; render(newRec ? "rf:q" : "rec:+"); }, "rec:+");
        for (int i = 0; i < moreRecs.size(); i++) {
            final JSONObject x = moreRecs.get(i);
            row("● " + x.optString("t") + (x.optString("a").isEmpty() ? "" : " · " + x.optString("a")),
                    Records.word(x.optString("f")).toLowerCase(java.util.Locale.US) + " ✕", true, v -> { moreRecs.remove(x); render("rec:+"); }, "more:" + i);
        }
        if (newRec) {
            recFind.show(body, d);
            LinearLayout three = new LinearLayout(this);
            for (final String f : Records.FORMATS)
                three.addView(pill(Records.word(f), f.equals(recFmt), () -> { recFmt = f; render("rf:" + f); }, "rf:" + f));
            body.addView(three);
            row("+ add it, and another", "", false, v -> {
                JSONObject ch = recFind.choice();
                if (ch == null) { toast("Search for the album first"); recFind.q.requestFocus(); return; }
                try { moreRecs.add(ch.put("f", recFmt)); } catch (Exception ignored) {}
                recFind.clear();
                render("rf:q");
            }, "rec:again");
        }
        }

        // AN ESSAY? gently: what's waiting, or one that wasn't on the list
        JSONArray ew = q.optJSONArray("essays");
        label("AN ESSAY?");
        for (int i = 0; ew != null && i < ew.length(); i++) {
            final int k = i;
            JSONObject e = ew.optJSONObject(i);
            String day = e.optString("day");
            String right = day.equals(this.day) ? "today's" : !day.isEmpty() && day.compareTo(this.day) < 0 ? "from " + Checkin.label(day).toLowerCase(java.util.Locale.US).replaceFirst(" .*", "") : "read it";
            choice(e.optString("t"), right, essays.contains(k), () -> { if (!essays.remove(k)) essays.add(k); render("es:" + k); }, "es:" + k);
            if (essays.contains(k)) {                                          // what you thought: it goes in the diary with it
                EditText n = essayNotes.get(k);
                if (n == null) essayNotes.put(k, n = field("a line on it (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE, "esn:" + k));
                n.setSingleLine(false);
                n.setMaxLines(6);
                add(n);
            }
        }
        choice((ew != null && ew.length() > 0) ? "+ a different one" : "+ I read one", "", newEssay, () -> { newEssay = !newEssay; render("es:+"); }, "es:+");
        if (newEssay) add(essayT);
        if (q.optInt("essayWeek") == 0 && ew != null && ew.length() > 0 && !newEssay && essays.isEmpty())
            para("none this week yet · no rush: “" + ew.optJSONObject(0).optString("t") + "” will keep", FADE, 9);

        }

        // PODCASTS: what you heard (70% or more), and a line on each if you like
        JSONArray pods = q.optJSONArray("pods");
        label("PODCASTS");
        if (pods != null && pods.length() > 0) {
            for (int i = 0; i < pods.length(); i++) {
                JSONObject p = pods.optJSONObject(i);
                String t = p.optString("t");
                EditText e = podNotes.get(t);
                if (e == null) {
                    e = field("what did you think? (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE, "pod:" + i);
                    e.setSingleLine(false);
                    e.setMaxLines(6);
                    e.setText(p.optString("c"));
                    podNotes.put(t, e);
                }
                para(t + (p.optString("a").isEmpty() ? "" : " · " + p.optString("a")), INK, 11);
                add(e);
            }
        }
        choice(pods != null && pods.length() > 0 ? "+ another I heard" : "+ a podcast I heard", "", newPod, () -> { newPod = !newPod; render("pod:+"); }, "pod:+");
        if (newPod) { add(podT); add(podShow); add(podNote); }

        // ALSO: what the phone kept by itself
        JSONArray also = q.optJSONArray("also");
        if (also != null && also.length() > 0) {
            label("ALSO " + (q.optBoolean("yesterday") ? "YESTERDAY" : Checkin.label(day).substring(0, 3)));
            for (int i = 0; i < also.length(); i++) para("· " + also.optString(i), FADE, 10);
        }

        syncLine();
        button(saving ? "SAVING…" : left > 1 ? "SAVE · NEXT DAY" : "SAVE", v -> save(), "save");
        row("do it on the computer", "▸", false, v -> { Checkin.toComputer(this); toast("The computer will ask"); finish(); }, "pc");
        row("skip this day", "", false, v -> skip(), "skip");
        View f = body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
        else if (body.findViewWithTag("read:") != null) body.findViewWithTag("read:").requestFocus();
    }

    private void toggleRead(String t) {
        readTouched = true;
        readNone = false;
        if (!reads.remove(t)) reads.add(t);
    }

    /** One book: a press ticks it (or unticks it); ticked, its page and finished it? come up under it. */
    private void bookChoice(final String t, String at) {
        choice(t, at, reads.contains(t), () -> { toggleRead(t); render("read:" + t); }, "read:" + t);
        if (reads.contains(t)) bookMore(t);
    }

    private EditText pageOf(String t) {
        EditText e = pages.get(t);
        if (e == null) pages.put(t, e = field("page you're on now (optional)", InputType.TYPE_CLASS_NUMBER, "page:" + t));
        return e;
    }

    /** Under a book picked: the page now, finished it?, and stars once finished. */
    private void bookMore(final String t) {
        add(pageOf(t));
        final boolean done = fin.contains(t);
        choice("finished it", "", done, () -> { if (!fin.remove(t)) fin.add(t); render("fin:" + t); }, "fin:" + t);
        under(body.getChildAt(body.getChildCount() - 1));                     // it belongs to the book above
        if (done) {
            LinearLayout five = new LinearLayout(this);
            int stars = starsOf.containsKey(t) ? starsOf.get(t) : 0;
            for (int i = 1; i <= 5; i++) {
                final int n = i;
                five.addView(pill(i <= stars ? "★" : "☆", i <= stars, () -> { starsOf.put(t, n); render("star:" + t + ":" + n); }, "star:" + t + ":" + i));
            }
            body.addView(five);
            under(five);
            if (q.optBoolean("tracker")) para("goes into your book tracker", FADE, 9);
        }
    }

    private static <T extends View> T detach(T v) {
        if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
        return v;
    }

    /** Whether your sheets have it: when they last answered, what's waiting, or the relay script needs redeploying. */
    private void syncLine() {
        String s = Log.statusLine(this);
        if (s.isEmpty()) return;
        boolean warn = s.startsWith("!");
        para(warn ? s.substring(2) : s, warn ? INK : FADE, warn ? 11 : 9);
    }

    private void under(View v) {
        if (v == null) return;
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) { ((ViewGroup.MarginLayoutParams) lp).leftMargin += (int) (18 * d); v.setLayoutParams(lp); }
    }

    private void add(EditText e) {
        detach(e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (int) (18 * d);
        body.addView(e, lp);
    }

    /** "● title ........ p.120" or "○ …": one press picks it. */
    private void choice(String left, String right, boolean on, final Runnable pick, String tag) {
        row((on ? "● " : "○ ") + left, right, on, v -> { pick.run(); Anim.press(body.findViewWithTag(tag)); }, tag);   // a key going down
    }

    private void save() {
        if (saving) return;
        try {
            JSONObject a = new JSONObject().put("d", day);
            if (picked) a.put("again", true);                                  // chosen by hand: a redo saves
            if (readNone) a.put("read", new JSONObject().put("none", true));
            else if (!reads.isEmpty()) {
                JSONArray rs = new JSONArray();
                for (String k : reads) {
                    String t = "+".equals(k) ? title.getText().toString().trim() : k;
                    if ("+".equals(k) && t.isEmpty()) { toast("Type the book's title first"); title.requestFocus(); return; }
                    int pg = 0;
                    try { pg = Integer.parseInt(pageOf(k).getText().toString().trim()); } catch (Exception ignored) {}
                    rs.put(new JSONObject().put("t", t).put("page", pg).put("finished", fin.contains(k))
                            .put("stars", starsOf.containsKey(k) ? starsOf.get(k) : 0));
                }
                a.put("reads", rs);
            }
            if (!slots.isEmpty()) a.put("workout", new JSONObject(slots));
            JSONArray rs = new JSONArray(), shelf = q.optJSONArray("shelf");
            for (int k : recs) { JSONObject s = shelf.optJSONObject(k); rs.put(new JSONObject().put("t", s.optString("t")).put("a", s.optString("a")).put("f", s.optString("f"))); }
            for (JSONObject x : moreRecs) rs.put(x);
            JSONObject found = newRec ? recFind.choice() : null;
            if (found != null) rs.put(found.put("f", recFmt));
            if (rs.length() > 0) a.put("records", rs);
            JSONArray es = new JSONArray(), ew = q.optJSONArray("essays");
            for (int k : essays) es.put(new JSONObject().put("id", ew.optJSONObject(k).optString("id"))
                    .put("c", essayNotes.containsKey(k) ? essayNotes.get(k).getText().toString().trim() : ""));
            if (newEssay && essayT.getText().toString().trim().length() > 0) es.put(new JSONObject().put("t", essayT.getText().toString().trim()));
            if (es.length() > 0) a.put("essays", es);
            JSONArray pc = new JSONArray(), pods = q.optJSONArray("pods");
            for (int i = 0; pods != null && i < pods.length(); i++) {
                JSONObject p = pods.optJSONObject(i);
                EditText e = podNotes.get(p.optString("t"));
                String now = e == null ? p.optString("c") : e.getText().toString().trim();
                if (!now.equals(p.optString("c"))) pc.put(new JSONObject().put("t", p.optString("t")).put("c", now));
            }
            if (newPod) {
                String pt = podT.getText().toString().trim();
                if (pt.isEmpty()) { toast("Type the episode's title first"); podT.requestFocus(); return; }
                pc.put(new JSONObject().put("new", true).put("t", pt).put("show", podShow.getText().toString().trim())
                        .put("c", podNote.getText().toString().trim()));
            }
            if (pc.length() > 0) a.put("pods", pc);
            if (drew != null) {
                a.put("draw", new JSONObject().put("yes", drew));
            }
            JSONObject ex = q.optJSONObject("extra");
            if (ex != null) {
                String dr = drinks.getText().toString().trim(), we = weight.getText().toString().trim();
                if (!dr.isEmpty() && !dr.equals(ex.optString("drinks"))) a.put("drinks", dr);
                if (!we.isEmpty() && !we.equals(ex.optString("weight"))) a.put("weight", we);
            }
            if (extraSlot != null && extraWhat.getText().toString().trim().length() > 0)
                a.put("extraWork", new JSONArray().put(new JSONObject().put("slot", extraSlot).put("text", extraWhat.getText().toString().trim())));
            String bn = bibleNote.getText().toString().trim();
            if (q.has("bible") && !bn.equals(q.optString("bibleNote"))) a.put("bibleNote", bn);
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
                if (r.has("error")) { saving = false; toast(r.optString("error")); render("save"); return; }
                if (r.optBoolean("already")) { toast("Already checked in for that day (on the computer)"); after(r); return; }
                String more = r.optBoolean("queued") ? " · the sheet gets it when there's signal" : "";
                if (r.has("book")) more += " · " + r.optString("book");
                toast(said + more);
                Anim.stamp(this, Checkin.label(day), () -> { if (!isFinishing()) after(r); });   // thunk: LOGGED, then on
            });
        }, "checkin-save").start();
    }

    /** After a save: the next missed day, or the tracker, or done. */
    private void after(JSONObject r) {
                saving = false;                                                   // only now: no second SAVE while the stamp is down
                final Context app = getApplicationContext();
                JSONArray pend = new JSONArray(Checkin.onPhone(app));                  // the next day missed, not handed to the computer
                if (pend != null && pend.length() > 0) { picked = false; load(pend.optString(0), pend.length()); }   // the next day missed
                else if (r.optJSONArray("habits") != null && (r.optJSONArray("habits").length() > 0
                        || r.optJSONObject("essays") != null && (r.optJSONObject("essays").optInt("month") > 0 || r.optJSONObject("essays").optInt("waiting") > 0))) { essayStats = r.optJSONObject("essays"); tracker(r.optJSONArray("habits")); }
                else finish();
    }

    /**
     * The payoff, once you're caught up: four weeks of dots per habit (● did it, ○ didn't, – rest), the run,
     * the best run, and for anything missed yesterday the two-minute version for today.
     */
    private boolean done;
    private JSONObject essayStats;

    void tracker(JSONArray hs) {
        done = true;
        top("Checked in ✓", "log today, or change a day · the last four weeks below");
        syncLine();
        label("LOG");                                                       // any day this week, by hand
        for (String d : Checkin.week()) {
            boolean has = Checkin.answered(this, d), today = d.equals(Checkin.today());
            row((today ? "TODAY · " : "") + Checkin.label(d), today && !has ? "log it ▸" : has ? "✓ change ▸" : "not logged ▸", today, v -> pickDay(d), "pick:" + d);
        }
        para("● did it  ○ didn't  – rest  · not answered", FADE, 9);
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
            if (h.optInt("best") > run && h.optInt("best") > 2) para("best run " + h.optInt("best"), FADE, 9);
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
        View g = body.findViewWithTag(getIntent().getBooleanExtra("pick", false) ? "pick:" + Checkin.today() : "go");
        if (g != null) g.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (done) { finish(); return; }
        if (picked) { picked = false; tracker(Habits.board(this, 28)); return; }   // back to the week
        Checkin.toComputer(this);                               // dismissed: the computer asks instead
        super.onBackPressed();
    }
}
