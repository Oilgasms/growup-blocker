package com.growup.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * FRENCH, from zero toward A2. One short lesson a day (five phrases: hear it first, then see it, then say it
 * out loud, then how it's really said), an ear check, and a "do this" for practice off the phone. Every phrase
 * becomes two cards: a say-it card (English up, say the French) and a hear-it card (the voice at natural
 * speed, the spoken form; what does it mean?), brought back by spaced repeats. Your own phrases join them.
 * French podcasts play right here, and every minute (lessons, cards, listening, French elsewhere) adds up
 * to the hours a level takes.
 */
public class FrenchActivity extends ToolActivity {
    static final int[] GAPS = {1, 3, 7, 16, 35, 80, 180};   // days until a card comes back, by level
    static final int NEW_EAR = 8;                            // hear-it cards brought in per day for phrases learned before
    static final float SLOW = 0.8f, NATURAL = 1.0f;
    /** Rough classroom hours to each level for an English speaker. */
    static final Object[][] LEVELS = {{"A1", 100}, {"A2", 225}, {"B1", 400}, {"B2", 700}, {"C1", 1100}};

    static final class Phrase {
        final String fr, en, sounds, pieces, said, id;
        Phrase(String id, String[] p) {
            this.id = id;
            fr = p[0];
            en = p[1];
            sounds = p.length > 2 ? p[2] : "";
            pieces = p.length > 3 ? p[3] : "";
            said = p.length > 4 ? p[4].trim() : "";
        }
        String saidText() { int i = said.indexOf(" · "); return i < 0 ? said : said.substring(0, i); }
        String saidSound() { int i = said.indexOf(" · "); return i < 0 ? "" : said.substring(i + 3); }
        /** What you'd actually hear someone say. */
        String heard() { return said.isEmpty() ? fr : saidText(); }
        boolean mine() { return id.startsWith("m"); }
    }

    static final class Lesson {
        final String title, about, practice;
        final List<Phrase> phrases = new ArrayList<>();
        Lesson(String t, String a, String p) { title = t; about = a; practice = p; }
    }

    /** A card: say-it (English up) or hear-it (sound only). */
    static final class Card {
        final Phrase p;
        final boolean ear;
        Card(Phrase p, boolean ear) { this.p = p; this.ear = ear; }
        String key() { return (ear ? "l_" : "c_") + p.id; }
    }

    private static List<Lesson> lessons;

    static synchronized List<Lesson> lessons(Context c) {
        if (lessons == null) {
            lessons = new ArrayList<>();
            Lesson cur = null;
            for (String l : BibleActivity.asset(c, "french/lessons.txt", false)) {
                if (l.startsWith("##") || l.trim().isEmpty()) continue;
                if (l.startsWith("# ")) {
                    String[] h = l.substring(2).split("\\|");
                    cur = new Lesson(h[0], h.length > 1 ? h[1] : "", h.length > 2 ? h[2] : "");
                    lessons.add(cur);
                } else if (cur != null) {
                    String[] p = l.split("\\|");
                    if (p.length >= 3) cur.phrases.add(new Phrase(lessons.size() + "." + (cur.phrases.size() + 1), p));
                }
            }
        }
        return lessons;
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("french", MODE_PRIVATE); }

    static long today() { return (System.currentTimeMillis() + java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())) / 86400000L; }

    static int lessonsDone(Context c) { return prefs(c).getInt("lessons", 0); }

    // ---------------------------------------------------------------- your own phrases
    static List<Phrase> mine(Context c) {
        List<Phrase> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("mine", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Phrase(o.getString("id"), new String[]{o.optString("fr"), o.optString("en"), "", "", o.optString("said")}));
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** A phrase of your own: both its cards are due today. */
    static synchronized void addMine(Context c, String fr, String en) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("mine", "[]"));
            String id = "m" + Long.toString(System.currentTimeMillis(), 36);
            a.put(new JSONObject().put("id", id).put("fr", fr).put("en", en).put("at", System.currentTimeMillis()));
            prefs(c).edit().putString("mine", a.toString())
                    .putString("c_" + id, "0," + today()).putString("l_" + id, "0," + today()).apply();
        } catch (Exception ignored) {}
    }

    static synchronized void removeMine(Context c, String id) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("mine", "[]")), out = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).optString("id").equals(id)) out.put(a.get(i));
            prefs(c).edit().putString("mine", out.toString()).remove("c_" + id).remove("l_" + id).apply();
        } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- cards
    /** Every phrase you've met: the lessons done, then your own. */
    static List<Phrase> learned(Context c) {
        List<Phrase> out = new ArrayList<>();
        List<Lesson> ls = lessons(c);
        for (int i = 0; i < Math.min(lessonsDone(c), ls.size()); i++) out.addAll(ls.get(i).phrases);
        out.addAll(mine(c));
        return out;
    }

    private static int earQuota(Context c) {
        SharedPreferences p = prefs(c);
        return p.getLong("earDay", -1) == today() ? Math.max(0, NEW_EAR - p.getInt("earN", 0)) : NEW_EAR;
    }

    private static long dueDay(String s) {
        try { return Long.parseLong(s.split(",")[1]); } catch (Exception e) { return 0; }
    }

    /** Cards whose day has come (and a few new hear-it cards for phrases learned before those existed). */
    static List<Card> due(Context c) {
        List<Card> out = new ArrayList<>();
        SharedPreferences p = prefs(c);
        int quota = earQuota(c);
        long t = today();
        for (Phrase ph : learned(c)) {
            String s = p.getString("c_" + ph.id, null);
            if (s != null && dueDay(s) <= t) out.add(new Card(ph, false));
            String l = p.getString("l_" + ph.id, null);
            if (l == null) { if (s != null && quota > 0) { out.add(new Card(ph, true)); quota--; } }
            else if (dueDay(l) <= t) out.add(new Card(ph, true));
        }
        return out;
    }

    static boolean lessonToday(Context c) {
        return prefs(c).getLong("lessonDay", -1) == today() || lessonsDone(c) >= lessons(c).size();
    }

    static String status(Context c) {
        int n = due(c).size();
        boolean les = lessonToday(c);
        if (les && n == 0) return "✓ done";
        String l = les ? "" : "leçon " + (lessonsDone(c) + 1);
        return l + (n > 0 ? (l.isEmpty() ? "" : " · ") + n + (n == 1 ? " card" : " cards") : "");
    }

    /** Lesson and cards both done today: the French streak ticks. */
    static void checkDay(Context c) {
        if (lessonToday(c) && due(c).isEmpty()) Streaks.mark(c, "french");
    }

    // ---------------------------------------------------------------- hours
    static long secs(Context c, String k) { return prefs(c).getLong(k, 0); }

    static synchronized void addSeconds(Context c, String k, long s) {
        if (s > 0) prefs(c).edit().putLong(k, secs(c, k) + s).apply();
    }

    static float hours(Context c) { return (secs(c, "s_study") + secs(c, "s_listen") + secs(c, "s_other")) / 3600f; }

    static String h1(float h) { return h < 10 ? String.format(Locale.US, "%.1f", h) : String.valueOf(Math.round(h)); }

    /** {name, hours} of the next level, and of the one before it (or "", 0). */
    static Object[][] around(float h) {
        Object[] prev = {"", 0};
        for (Object[] l : LEVELS) {
            if (h < (Integer) l[1]) return new Object[][]{prev, l};
            prev = l;
        }
        return new Object[][]{prev, null};
    }

    static String hoursLine(Context c) {
        float h = hours(c);
        Object[] next = around(h)[1];
        return h1(h) + " h" + (next == null ? "" : " · " + next[0] + " at about " + next[1] + " h");
    }

    /** What the hours call for now. */
    static String stage(float h) {
        if (h < 20) return "Early days: a lesson and the cards every day, each new phrase written out by hand once. Coffee Break French on walks.";
        if (h < 50) return "Keep the daily lesson and cards, and start shadowing: play a phrase and say it with the voice, at the same time.";
        if (h < 150) return "Time for real French in your ears: 15 minutes a day of Easy French or the RFI news, even if you only catch bits. It counts.";
        if (h < 400) return "Most of your hours should now be listening and speaking: InnerFrench or Français Authentique, and tell your day out loud in French each night.";
        return "Native speed now: Transfert, films without English subtitles, and real conversations whenever you can find them.";
    }

    // ---------------------------------------------------------------- voice
    private TextToSpeech tts;
    private boolean voice;
    private String voiceProblem;
    private long lastTouch;
    private boolean awake;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        tts = new TextToSpeech(getApplicationContext(), st -> {
            if (st != TextToSpeech.SUCCESS) { voiceProblem = "no voice engine"; return; }
            int r = tts.setLanguage(Locale.FRANCE);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) r = tts.setLanguage(Locale.FRENCH);
            voice = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
            if (!voice) voiceProblem = "no French voice yet";
            h.post(() -> { if (screen == 0) home(); else if (pending != null) say(pending, SLOW); });
        });
        home();
    }

    @Override
    protected void onResume() {
        super.onResume();
        awake = true;
        lastTouch = System.currentTimeMillis();
        h.removeCallbacks(study);
        h.postDelayed(study, 10000);
        h.removeCallbacks(playerTick);
        h.post(playerTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        awake = false;
        h.removeCallbacks(study);
        h.removeCallbacks(playerTick);
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        lastTouch = System.currentTimeMillis();
    }

    /** Ten seconds of time on the French screens, while you're actually using them. */
    private final Runnable study = new Runnable() {
        public void run() {
            if (!awake) return;
            if (System.currentTimeMillis() - lastTouch < 90_000 && !FrenchAudio.playing()) addSeconds(FrenchActivity.this, "s_study", 10);
            h.postDelayed(this, 10000);
        }
    };

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tts != null) tts.shutdown();
    }

    private String pending;

    private void say(String fr, float rate) {
        pending = fr;
        lastTouch = System.currentTimeMillis();
        if (!voice) return;
        tts.setSpeechRate(rate);
        tts.speak(fr, TextToSpeech.QUEUE_FLUSH, null, "fr");
    }

    private void getVoice() {
        try { startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)); }
        catch (Exception e) { toast("Install Google's speech services, then add the French voice"); }
    }

    // ---------------------------------------------------------------- home
    private int screen;               // 0 home · 1 lesson · 2 ear check · 3 cards · 4 your phrases · 5 a show · 6 find a show

    @Override
    public void onBackPressed() {
        if (screen == 5 && showFrom == 6) { findShow(lastSearch); return; }
        if (screen != 0) { home(); return; }
        super.onBackPressed();
    }

    private void home() {
        screen = 0;
        pending = null;
        checkDay(this);
        List<Lesson> ls = lessons(this);
        int done = lessonsDone(this), phrases = 0;
        for (int i = 0; i < Math.min(done, ls.size()); i++) phrases += ls.get(i).phrases.size();
        int own = mine(this).size();
        top("Français", "day " + Math.max(1, prefs(this).getInt("days", 0)) + " · " + (phrases + own) + " phrases");
        if (voiceProblem != null) {
            para("No French voice: Google Speech Services → Install voice data → French.", INK, 10);
            button("GET THE FRENCH VOICE", v -> getVoice(), "voice");
        }

        // the hours
        float hrs = hours(this);
        Object[][] ar = around(hrs);
        label("YOUR HOURS");
        TextView big = text(22, INK, true);
        big.setText(h1(hrs) + " h");
        big.setTypeface(Typeface.SERIF, Typeface.BOLD);
        body.addView(big, full());
        if (ar[1] != null) {
            int lo = (Integer) ar[0][1], hi = (Integer) ar[1][1];
            LinearLayout.LayoutParams sp = full();
            sp.topMargin = (int) (6 * d);
            body.addView(new Stipple(this, (hrs - lo) / (float) (hi - lo)), sp);
            para(ar[1][0] + " at about " + hi + " h", INK, 10);
        } else para("past C1: keep going", INK, 10);
        para("lessons & cards " + h1(secs(this, "s_study") / 3600f) + " h · listening " + h1(secs(this, "s_listen") / 3600f)
                + " h · elsewhere " + h1(secs(this, "s_other") / 3600f) + " h"
                + (hrs < 400 ? "\nroughly a five-year-old's French at about 400 h" : ""), FADE, 9);
        row("+ French you did off the phone", "log it ▸", false, v -> logTime(), "log");

        // today
        label("TODAY");
        View focus = null;
        if (done < ls.size()) {
            boolean today = prefs(this).getLong("lessonDay", -1) == today();
            final int n = done;
            View r = row((done + 1) + "  " + ls.get(done).title, today ? "tomorrow · or now ▸" : ls.get(done).phrases.size() + " new ▸",
                    !today, v -> lesson(n, true), "next");
            if (!today) focus = r;
        } else row("all 60 lessons done", "✓", false, null, null);
        int due = due(this).size();
        View cards = row("cards · say it + hear it", due == 0 ? (done == 0 && own == 0 ? "after lesson 1" : "all caught up") : due + " due ▸",
                due > 0, due > 0 ? v -> cards() : null, "cards");
        if (focus == null && due > 0) focus = cards;
        if (lessonToday(this) && due == 0 && done > 0) para("✓ done on the phone for today", INK, 11);
        Lesson last = done > 0 ? ls.get(Math.min(done, ls.size()) - 1) : null;
        if (last != null && !last.practice.isEmpty()) {
            label("DO THIS (" + last.title.toUpperCase(Locale.FRENCH) + ")");
            para(last.practice, INK, 11);
        }
        para(stage(hrs), FADE, 9.5f);

        // listening
        label("LISTEN");
        playerBlock();
        for (final FrenchShows.Show s : FrenchShows.all(this)) {
            boolean open = s.mine || hrs >= s.from;
            row(s.name, open ? "▸" : "from " + s.from + " h ▸", false, v -> show(s.name, 0), "show:" + s.name);
        }
        row("+ find another show", "search ▸", false, v -> askSearch(), "find");

        // yours
        label("YOUR PHRASES");
        row(own == 0 ? "add your own" : own + (own == 1 ? " phrase" : " phrases"), "▸", false, v -> mineScreen(), "mine");

        // every lesson
        label("ALL LESSONS");
        for (int i = 0; i < ls.size(); i++) {
            final int n = i;
            Lesson l = ls.get(i);
            String name = (i + 1) + "  " + l.title;
            if (i < done) row(name, "done", false, v -> lesson(n, false), "l:" + i);
            else if (i == done) row(name, "next", true, v -> lesson(n, true), "l:" + i);
            else {
                TextView t = (TextView) ((LinearLayout) row(name, l.about, false, null, null)).getChildAt(0);
                t.setTextColor(FADE);
            }
        }
        if (focus == null) focus = body.findViewWithTag("cards");
        View back = restore != null ? body.findViewWithTag(restore) : null;
        restore = null;
        if (back != null) focus = back;
        if (focus != null) focus.requestFocus();
    }

    private Object restore;

    /** ■■■■□□□□ */
    static String bar(float f, int cells) {
        int n = Math.max(0, Math.min(cells, Math.round(f * cells)));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cells; i++) b.append(i < n ? '■' : '□');
        return b.toString();
    }

    private void logTime() {
        final int[] mins = {15, 30, 60, 90};
        String[] names = {"15 minutes", "30 minutes", "an hour", "an hour and a half"};
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("French off the phone: talking, a film, a book, class")
                .setItems(names, (dl, w) -> {
                    addSeconds(this, "s_other", mins[w] * 60L);
                    prefs(this).edit().putInt("lastLog", mins[w]).apply();
                    toast("+" + names[w] + " · " + hoursLine(this));
                    restore = "log";
                    home();
                })
                .setNegativeButton(prefs(this).getInt("lastLog", 0) > 0 ? "Undo last" : "Cancel", (dl, w) -> {
                    int last = prefs(this).getInt("lastLog", 0);
                    if (last <= 0) return;
                    addSeconds(this, "s_other", -Math.min(secs(this, "s_other"), last * 60L));
                    prefs(this).edit().putInt("lastLog", 0).apply();
                    toast("Taken back off");
                    restore = "log";
                    home();
                }).create();
        dlg.show();
        Contrast.watch(dlg.getWindow());
    }

    // ---------------------------------------------------------------- a lesson
    private Lesson les;
    private int lesIdx, step, plays;
    private boolean fresh;

    private void lesson(int i, boolean isNew) {
        les = lessons(this).get(i);
        lesIdx = i;
        fresh = isNew;
        step = 0;
        phrase();
    }

    /** One phrase: the voice first, then the words appear, then the pieces, how it's said, then you say it. */
    private void phrase() {
        screen = 1;
        final Phrase p = les.phrases.get(step);
        top(les.title, "phrase " + (step + 1) + " of " + les.phrases.size() + (fresh ? " · new" : " · again"));
        final Speaker sp = speaker(72);
        plays = 0;
        sp.setOnClickListener(v -> say(p.fr, ++plays % 2 == 1 ? NATURAL : SLOW));
        TextView hint = text(9, FADE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setText("listen first · OK: again at natural speed, then slow");
        body.addView(hint, full());
        final LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setVisibility(View.INVISIBLE);
        rule(words);
        TextView fr = text(20, INK, false);
        fr.setTypeface(Typeface.SERIF);
        fr.setGravity(Gravity.CENTER);
        fr.setText(p.fr);
        fr.setPadding(0, (int) (6 * d), 0, (int) (4 * d));
        words.addView(fr, full());
        TextView en = text(12.5f, INK, true);
        en.setGravity(Gravity.CENTER);
        en.setText(p.en);
        words.addView(en, full());
        TextView snd = text(9, FADE, false);
        snd.setGravity(Gravity.CENTER);
        snd.setText("sounds like: " + p.sounds);
        snd.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        words.addView(snd, full());
        body.addView(words, full());
        LinearLayout pieces = new LinearLayout(this);
        pieces.setOrientation(LinearLayout.VERTICAL);
        pieces.setVisibility(View.INVISIBLE);
        LinearLayout keep = body;
        body = pieces;
        if (!p.said.isEmpty()) {
            label("HOW IT'S REALLY SAID");
            LinearLayout r = row(p.saidText(), "▶", false, v -> say(p.saidText(), NATURAL), "said");
            ((TextView) r.getChildAt(0)).setTypeface(Typeface.SERIF);
            if (!p.saidSound().isEmpty()) para(p.saidSound() + " · out loud, most people say it this way", FADE, 9);
        }
        if (!p.pieces.isEmpty()) {
            label("THE PIECES");
            for (String pc : p.pieces.split(";")) {
                String[] kv = pc.split("=", 2);
                TextView l = (TextView) ((LinearLayout) row(kv[0].trim(), kv.length > 1 ? kv[1].trim() : "", false, null, null)).getChildAt(0);
                l.setTypeface(Typeface.SERIF);
            }
        }
        final TextView next = button(step + 1 < les.phrases.size() ? "SAY IT OUT LOUD · NEXT ▸" : "SAY IT OUT LOUD · EAR CHECK ▸",
                v -> { step++; if (step < les.phrases.size()) phrase(); else earCheck(); }, "next");
        body = keep;
        body.addView(pieces, full());
        say(p.fr, SLOW);
        sp.requestFocus();
        h.postDelayed(() -> {                             // the words come after you've heard it
            words.setVisibility(View.VISIBLE);
            pieces.setVisibility(View.VISIBLE);
            if (sp.isFocused()) next.requestFocus();
        }, voice ? 1800 : 300);
    }

    // ---------------------------------------------------------------- ear check
    private List<Phrase> quiz;
    private int q, right;

    private void earCheck() {
        quiz = new ArrayList<>(les.phrases);
        Collections.shuffle(quiz);
        q = 0;
        right = 0;
        ask();
    }

    /** Sound only: which one did you hear? */
    private void ask() {
        screen = 2;
        if (q >= quiz.size()) { finishLesson(); return; }
        final Phrase p = quiz.get(q);
        top("Écoute", "what did you hear? · " + (q + 1) + " of " + quiz.size());
        Speaker sp = speaker(64);
        sp.setOnClickListener(v -> say(p.fr, SLOW));
        List<Phrase> opts = new ArrayList<>(les.phrases);
        opts.remove(p);
        Collections.shuffle(opts);
        opts = new ArrayList<>(opts.subList(0, Math.min(2, opts.size())));
        opts.add(p);
        Collections.shuffle(opts);
        TextView first = null;
        for (final Phrase o : opts) {
            TextView b = choice(o.en, v -> {
                boolean ok = o == p;
                if (ok) right++;
                showAnswer(p, ok);
            });
            if (first == null) first = b;
        }
        if (!voice) para("(no French voice: here it is written) " + p.fr, FADE, 10);
        say(p.fr, fresh ? SLOW : NATURAL);
        first.requestFocus();
    }

    private void showAnswer(Phrase p, boolean ok) {
        top("Écoute", (ok ? "✓ yes" : "✗ not quite") + " · " + (q + 1) + " of " + quiz.size());
        TextView fr = text(20, INK, false);
        fr.setTypeface(Typeface.SERIF);
        fr.setGravity(Gravity.CENTER);
        fr.setText(p.fr);
        fr.setPadding(0, (int) (24 * d), 0, (int) (6 * d));
        body.addView(fr, full());
        TextView en = text(12.5f, INK, true);
        en.setGravity(Gravity.CENTER);
        en.setText(p.en);
        body.addView(en, full());
        say(p.fr, SLOW);
        button("NEXT ▸", v -> { q++; ask(); }, "next").requestFocus();
    }

    private void finishLesson() {
        SharedPreferences p = prefs(this);
        SharedPreferences.Editor e = p.edit();
        if (fresh && lesIdx == lessonsDone(this)) {
            e.putInt("lessons", lesIdx + 1);
            if (p.getLong("lessonDay", -1) != today()) e.putInt("days", p.getInt("days", 0) + 1);
            e.putLong("lessonDay", today());
            for (Phrase ph : les.phrases) {
                e.putString("c_" + ph.id, "0," + (today() + 1));    // first review tomorrow: say it
                e.putString("l_" + ph.id, "0," + (today() + 1));    // and hear it
            }
        }
        e.apply();
        screen = 2;
        top("Leçon finie", les.title + " · " + right + " of " + quiz.size() + " by ear");
        para(fresh ? "Five new phrases. From tomorrow they come back as cards: say them, and hear them at full speed." : "Good refresher.", INK, 11);
        para(right == quiz.size() ? "Every one by ear. Très bien !" : "The ear comes with listening: replay any phrase from the lesson list.", FADE, 10);
        if (!les.practice.isEmpty()) {
            label("NOW DO THIS, OFF THE PHONE");
            para(les.practice, INK, 12);
        }
        button("BACK TO FRANÇAIS", v -> home(), "home").requestFocus();
        checkDay(this);
    }

    // ---------------------------------------------------------------- cards
    private List<Card> deck;
    private int seen;

    private void cards() {
        deck = due(this);
        Collections.shuffle(deck);
        if (deck.size() > 25) deck = new ArrayList<>(deck.subList(0, 25));
        seen = 0;
        front();
    }

    private void front() {
        screen = 3;
        if (deck.isEmpty()) { checkDay(this); home(); toast("Cards done"); return; }
        Card c = deck.get(0);
        if (c.ear) earFront(c); else sayFront(c);
    }

    /** English up: say the French out loud, then OK. */
    private void sayFront(final Card c) {
        top("Cards", deck.size() + " to go · " + seen + " done");
        LinearLayout card = card();
        TextView k = text(9, FADE, false);
        k.setGravity(Gravity.CENTER);
        k.setLetterSpacing(0.15f);
        k.setText("SAY IT IN FRENCH");
        card.addView(k, full());
        TextView en = text(16, INK, true);
        en.setGravity(Gravity.CENTER);
        en.setText(c.p.en);
        en.setPadding(0, (int) (40 * d), 0, (int) (40 * d));
        card.addView(en, full());
        TextView hint = text(9.5f, FADE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setText("out loud, the whole sentence, then OK");
        card.addView(hint, full());
        card.setOnClickListener(v -> back(c));
        card.requestFocus();
    }

    /** Sound only, at natural speed: what does it mean? */
    private void earFront(final Card c) {
        top("Cards", deck.size() + " to go · " + seen + " done");
        TextView k = text(9, FADE, false);
        k.setGravity(Gravity.CENTER);
        k.setLetterSpacing(0.15f);
        k.setText("HEAR IT");
        k.setPadding(0, (int) (10 * d), 0, 0);
        body.addView(k, full());
        final Speaker sp = speaker(72);
        plays = 0;
        sp.setOnClickListener(v -> say(c.p.heard(), ++plays % 2 == 1 ? SLOW : NATURAL));
        LinearLayout card = card();
        TextView q = text(13, INK, true);
        q.setGravity(Gravity.CENTER);
        q.setText("What does it mean?");
        q.setPadding(0, (int) (18 * d), 0, (int) (6 * d));
        card.addView(q, full());
        TextView hint = text(9.5f, FADE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setText("say it in English, then OK to see\n▲ the speaker plays it again, slower");
        hint.setPadding(0, 0, 0, (int) (14 * d));
        card.addView(hint, full());
        card.setOnClickListener(v -> back(c));
        if (!voice) para("(no French voice yet, so here it is written) " + c.p.heard(), FADE, 10);
        say(c.p.heard(), NATURAL);
        card.requestFocus();
    }

    private void back(final Card c) {
        final Phrase p = c.p;
        top("Cards", deck.size() + " to go · " + seen + " done");
        LinearLayout card = card();
        TextView k = text(9, FADE, false);
        k.setGravity(Gravity.CENTER);
        k.setText((c.ear ? "YOU HEARD" : p.en).toUpperCase(Locale.US));
        card.addView(k, full());
        TextView fr = text(19, INK, false);
        fr.setTypeface(Typeface.SERIF);
        fr.setGravity(Gravity.CENTER);
        fr.setText(c.ear ? p.heard() : p.fr);
        fr.setPadding(0, (int) (22 * d), 0, (int) (6 * d));
        card.addView(fr, full());
        if (c.ear) {
            TextView en = text(13, INK, true);
            en.setGravity(Gravity.CENTER);
            en.setText(p.en);
            card.addView(en, full());
        }
        TextView other = text(9.5f, FADE, false);
        other.setGravity(Gravity.CENTER);
        String alt = p.said.isEmpty() ? "" : c.ear ? "written: " + p.fr : "said: " + p.saidText();
        other.setText((alt.isEmpty() ? "" : alt + "\n") + (p.sounds.isEmpty() ? "" : p.sounds + "  ·  ") + "OK hears it again");
        other.setPadding(0, (int) (6 * d), 0, 0);
        card.addView(other, full());
        plays = 0;
        card.setOnClickListener(v -> say(c.ear ? p.heard() : p.fr, ++plays % 2 == 1 ? SLOW : NATURAL));
        TextView got = pair("◂ AGAIN", v -> grade(c, false), "again", "GOT IT ▸", v -> grade(c, true), "got")[1];
        int lvl = level(c);
        int gap = GAPS[Math.min(lvl, GAPS.length - 1)];
        para("got it: back in " + gap + (gap == 1 ? " day" : " days"), FADE, 9).setGravity(Gravity.CENTER);
        say(c.ear ? p.heard() : p.fr, NATURAL);
        got.requestFocus();
    }

    private int level(Card c) {
        String s = prefs(this).getString(c.key(), "0,0");
        try { return Integer.parseInt(s.split(",")[0]); } catch (Exception e) { return 0; }
    }

    private void grade(Card c, boolean ok) {
        deck.remove(0);
        SharedPreferences p = prefs(this);
        SharedPreferences.Editor e = p.edit();
        if (c.ear && p.getString(c.key(), null) == null) {               // one of the day's new hear-it cards
            int n = p.getLong("earDay", -1) == today() ? p.getInt("earN", 0) : 0;
            e.putLong("earDay", today()).putInt("earN", n + 1);
        }
        if (ok) {
            int lvl = level(c);
            e.putString(c.key(), (lvl + 1) + "," + (today() + GAPS[Math.min(lvl, GAPS.length - 1)]));
            seen++;
        } else {
            e.putString(c.key(), "0," + today());
            deck.add(Math.min(deck.size(), 3), c);         // back in a few cards
        }
        e.apply();
        front();
    }

    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
        if (screen == 3) {
            View again = body.findViewWithTag("again"), got = body.findViewWithTag("got");
            if (again != null && k == KeyEvent.KEYCODE_DPAD_LEFT) { again.performClick(); return true; }
            if (got != null && k == KeyEvent.KEYCODE_DPAD_RIGHT) { got.performClick(); return true; }
        }
        return super.onKeyDown(k, e);
    }

    // ---------------------------------------------------------------- your phrases
    private void mineScreen() {
        screen = 4;
        List<Phrase> m = mine(this);
        top("Your phrases", m.isEmpty() ? "nothing yet" : m.size() + " · each is a say-it and a hear-it card");
        para("Things you actually want to say: about your work, skiing, hockey, books, the people around you. "
                + "Easiest to type on the computer page (FRANÇAIS tab), accents and all.", FADE, 10);
        View first = button("+ ADD A PHRASE", v -> addDialog(), "add");
        for (int i = m.size() - 1; i >= 0; i--) {
            final Phrase p = m.get(i);
            LinearLayout r = row(p.fr, p.en, false, v -> phraseMenu(p), "m:" + p.id);
            ((TextView) r.getChildAt(0)).setTypeface(Typeface.SERIF);
        }
        View back = restore != null ? body.findViewWithTag(restore) : null;
        restore = null;
        (back != null ? back : first).requestFocus();
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setTextColor(INK);
        e.setHintTextColor(FADE);
        return e;
    }

    private void addDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * d);
        box.setPadding(pad, (int) (8 * d), pad, 0);
        final EditText fr = field("in French");
        final EditText en = field("what it means");
        box.addView(fr);
        box.addView(en);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("A phrase of your own").setView(box)
                .setPositiveButton("Add", (dl, w) -> {
                    String f = fr.getText().toString().trim(), e = en.getText().toString().trim();
                    if (f.isEmpty() || e.isEmpty()) { toast("Both, please: the French and what it means"); return; }
                    addMine(this, f, e);
                    say(f, SLOW);
                    toast("Added: it's in today's cards");
                    mineScreen();
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        fr.requestFocus();
    }

    private void phraseMenu(final Phrase p) {
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle(p.fr)
                .setItems(new String[]{"Hear it", "Hear it slowly", "Remove it"}, (dl, w) -> {
                    if (w == 0) say(p.fr, NATURAL);
                    else if (w == 1) say(p.fr, SLOW);
                    else { removeMine(this, p.id); toast("Removed"); mineScreen(); return; }
                    restore = "m:" + p.id;
                }).create();
        dlg.show();
        Contrast.watch(dlg.getWindow());
    }

    // ---------------------------------------------------------------- listening
    private TextView playerLine, playerToggle, playerSpeed;
    private int showFrom;
    private String lastSearch = "";

    /** What's playing, with its buttons, if anything is. */
    private void playerBlock() {
        playerLine = playerToggle = playerSpeed = null;
        if (!FrenchAudio.active()) return;
        playerLine = para("", INK, 10.5f);
        TextView[] a = pair("« 5 AGAIN", v -> FrenchAudio.command(this, "back5"), "p:back5",
                "‖ PAUSE", v -> { FrenchAudio.command(this, "toggle"); h.postDelayed(this::updatePlayer, 300); }, "p:toggle");
        playerToggle = a[1];
        pair("« 15", v -> FrenchAudio.command(this, "back"), "p:back",
                "★ MARK", v -> {
                    FrenchAudio.command(this, "mark");
                    toast("Marked at " + BibleAudio.clock(FrenchAudio.pos) + " · it's on the computer page, FRANÇAIS");
                }, "p:mark");
        TextView[] b = pair("SPEED", v -> { FrenchAudio.command(this, "speed"); h.postDelayed(this::updatePlayer, 300); }, "p:speed",
                "■ STOP", v -> { FrenchAudio.command(this, "stop"); h.postDelayed(() -> { if (screen == 0) { restore = "find"; home(); } else if (screen == 5) show(curShow, showFrom); }, 400); }, "p:stop");
        playerSpeed = b[0];
        updatePlayer();
    }

    private void updatePlayer() {
        if (playerLine == null) return;
        String st = FrenchAudio.state;
        playerLine.setText(FrenchAudio.title + "\n" + FrenchAudio.show + " · "
                + (st.equals("loading") ? "loading…" : st.equals("offline") ? "couldn't load it: OK on ▶ tries again"
                : BibleAudio.clock(FrenchAudio.pos) + (FrenchAudio.dur > 0 ? " of " + BibleAudio.clock(FrenchAudio.dur) : "")));
        if (playerToggle != null) playerToggle.setText(FrenchAudio.playing() || st.equals("loading") ? "‖ PAUSE" : "▶ PLAY");
        if (playerSpeed != null) playerSpeed.setText(String.format(Locale.US, "%.2f", FrenchAudio.speed).replaceAll("0$", "") + "×");
    }

    private final Runnable playerTick = new Runnable() {
        public void run() {
            if (!awake) return;
            if (playerLine != null && playerLine.isAttachedToWindow()) updatePlayer();
            h.postDelayed(this, 1000);
        }
    };

    private String curShow;

    /** A show's latest episodes; OK plays one here. */
    private void show(final String name, int from) {
        screen = 5;
        showFrom = from;
        curShow = name;
        final FrenchShows.Show s = FrenchShows.find(this, name);
        if (s == null) { home(); return; }
        top(name, s.about == null ? "" : s.about);
        if (!s.mine && hours(this) < s.from)
            para("Suggested from about " + s.from + " hours: before that it's mostly too fast to follow. Try it anyway if you like.", FADE, 9.5f);
        playerBlock();
        label("EPISODES");
        final TextView wait = para("loading…", FADE, 10);
        View now = body.findViewWithTag("p:toggle");
        if (now != null) now.requestFocus();
        final int g = ++showGen;
        FrenchShows.episodes(this, s, (eps, problem) -> {
            if (g != showGen || screen != 5) return;
            if (problem != null) { wait.setText(problem + " · BACK and try again"); return; }
            body.removeView(wait);
            View first = null;
            for (final FrenchShows.Ep e : eps) {
                int at = FrenchAudio.savedAt(this, e.key());
                boolean heard = prefs(this).getBoolean("heard_" + e.key(), false);
                boolean on = FrenchAudio.active() && e.key().equals(FrenchAudio.key);
                String right = on ? "playing" : at > 0 ? "▸ from " + BibleAudio.clock(at) : heard ? "✓ heard"
                        : (e.when == null ? "" : e.when) + (e.length == null || e.length.isEmpty() ? "" : " · " + e.length);
                if (!on && FrenchShows.isSaved(this, e.key())) right += " · saved";
                View r = row(e.title, right, at > 0 && !on, v -> {
                    FrenchAudio.play(this, e);
                    toast("Playing · it counts toward your hours");
                    h.postDelayed(() -> { if (screen == 5) show(name, showFrom); }, 500);
                }, "ep:" + e.key());
                if (first == null) first = r;
            }
            for (FrenchShows.Ep e : eps)                                  // on Wi-Fi: the newest one you haven't heard, for later
                if (!prefs(this).getBoolean("heard_" + e.key(), false)) { FrenchShows.save(this, e.url, e.key()); break; }
            para("On Wi-Fi the episode you play, and the newest you haven't heard, are saved for listening with no signal.", FADE, 9);
            if (s.mine) row("remove this show", "", false, v -> { FrenchShows.drop(this, name); home(); }, "drop");
            if (body.findFocus() == null || body.findViewWithTag("p:toggle") == null) { if (first != null) first.requestFocus(); }
        });
    }

    private int showGen;

    private void askSearch() {
        final EditText e = field("a show's name, or a topic: e.g. français facile");
        e.setText(lastSearch);
        LinearLayout box = new LinearLayout(this);
        int pad = (int) (20 * d);
        box.setPadding(pad, (int) (8 * d), pad, 0);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Find a French podcast").setView(box)
                .setPositiveButton("Search", (dl, w) -> { String q = e.getText().toString().trim(); if (!q.isEmpty()) findShow(q); })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }

    private void findShow(final String q) {
        screen = 6;
        lastSearch = q;
        top("Find a show", "“" + q + "”");
        final TextView wait = para("searching…", FADE, 10);
        button("SEARCH AGAIN", v -> askSearch(), "again");
        final int g = ++showGen;
        FrenchShows.search(q, (res, problem) -> {
            if (g != showGen || screen != 6) return;
            wait.setText(problem != null ? problem : res.isEmpty() ? "nothing found" : "OK keeps the show on your list");
            View first = null;
            for (final String[] r : res) {
                View v = row(r[0], r[2], false, x -> {
                    FrenchShows.keep(this, r[0], r[1], r[2]);
                    show(r[0], 6);
                }, null);
                if (first == null) first = v;
            }
            if (first != null) first.requestFocus();
        });
    }

    /** Two buttons side by side. */
    private TextView[] pair(String a, View.OnClickListener ca, String ta, String b, View.OnClickListener cb, String tb) {
        LinearLayout two = new LinearLayout(this);
        LinearLayout keep = body;
        body = two;
        TextView x = button(a, ca, ta);
        TextView y = button(b, cb, tb);
        body = keep;
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l.rightMargin = (int) (6 * d);
        l.topMargin = (int) (10 * d);
        LinearLayout.LayoutParams r = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        r.leftMargin = (int) (6 * d);
        r.topMargin = (int) (10 * d);
        x.setLayoutParams(l);
        y.setLayoutParams(r);
        body.addView(two, full());
        return new TextView[]{x, y};
    }

    // ---------------------------------------------------------------- bits
    private LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void rule(LinearLayout into) {
        View r = new View(this);
        r.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) d));
        lp.setMargins(0, (int) (12 * d), 0, (int) (8 * d));
        into.addView(r, lp);
    }

    /** The bordered card; a thicker border while it has the d-pad. */
    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (14 * d);
        c.setPadding(p, p, p, p);
        c.setFocusable(true);
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        GradientDrawable thick = new GradientDrawable();
        thick.setStroke((int) (3.5f * d), INK);
        GradientDrawable thin = new GradientDrawable();
        thin.setStroke((int) (2 * d), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, thick);
        bg.addState(new int[]{}, thin);
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = full();
        lp.topMargin = (int) (6 * d);
        body.addView(c, lp);
        return c;
    }

    /** A full-width outlined answer; filled while it has the d-pad. */
    private TextView choice(String s, View.OnClickListener click) {
        TextView t = text(12, INK, false);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setPadding((int) (8 * d), (int) (11 * d), (int) (8 * d), (int) (11 * d));
        t.setFocusable(true);
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(INK);
        GradientDrawable off = new GradientDrawable();
        off.setStroke((int) (2 * d), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{}, off);
        t.setBackground(bg);
        t.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{PAPER, PAPER, INK}));
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = full();
        lp.topMargin = (int) (10 * d);
        body.addView(t, lp);
        return t;
    }

    private Speaker speaker(int dp) {
        Speaker s = new Speaker(this, d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (dp * d), (int) (dp * d));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, (int) (18 * d), 0, (int) (10 * d));
        body.addView(s, lp);
        return s;
    }

    /** A round speaker button: filled black, ringed when it has the d-pad. */
    static final class Speaker extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Speaker(Context c, float d) { super(c); this.d = d; setFocusable(true); }

        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override
        protected void onDraw(Canvas c) {
            float r = Math.min(getWidth(), getHeight()) / 2f, cx = getWidth() / 2f, cy = getHeight() / 2f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(INK);
            c.drawCircle(cx, cy, isFocused() ? r - 4 * d : r, p);
            if (isFocused()) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * d);
                c.drawCircle(cx, cy, r - d, p);
            }
            float u = r / 34f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(PAPER);
            Path s = new Path();
            s.moveTo(cx - 12 * u, cy - 7 * u);
            s.lineTo(cx - 5 * u, cy - 7 * u);
            s.lineTo(cx + 5 * u, cy - 15 * u);
            s.lineTo(cx + 5 * u, cy + 15 * u);
            s.lineTo(cx - 5 * u, cy + 7 * u);
            s.lineTo(cx - 12 * u, cy + 7 * u);
            s.close();
            c.drawPath(s, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * u);
            for (float rr : new float[]{9 * u, 15 * u})
                c.drawArc(cx + 5 * u - rr, cy - rr, cx + 5 * u + rr, cy + rr, -45, 90, false, p);
        }
    }
}
