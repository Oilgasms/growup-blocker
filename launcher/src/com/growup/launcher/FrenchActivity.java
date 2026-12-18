package com.growup.launcher;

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
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * FRENCH, from zero. One short lesson a day (five phrases: hear it first, then see it, then say it out loud),
 * an ear check at the end, and "say-it" cards: the English shows, you say the French, flip to hear it, and
 * spaced repeats bring each card back just before you'd forget it. The phone's own French voice speaks;
 * everything else is on the phone.
 */
public class FrenchActivity extends ToolActivity {
    static final int[] GAPS = {1, 3, 7, 16, 35, 80, 180};   // days until a card comes back, by level

    static final class Phrase {
        final String fr, en, sounds, pieces, id;
        Phrase(String id, String[] p) { this.id = id; fr = p[0]; en = p[1]; sounds = p[2]; pieces = p.length > 3 ? p[3] : ""; }
    }

    static final class Lesson {
        final String title, about;
        final List<Phrase> phrases = new ArrayList<>();
        Lesson(String t, String a) { title = t; about = a; }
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
                    cur = new Lesson(h[0], h.length > 1 ? h[1] : "");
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

    /** Cards you've learned whose day has come. */
    static List<Phrase> due(Context c) {
        List<Phrase> out = new ArrayList<>();
        SharedPreferences p = prefs(c);
        int done = lessonsDone(c);
        List<Lesson> ls = lessons(c);
        for (int i = 0; i < Math.min(done, ls.size()); i++)
            for (Phrase ph : ls.get(i).phrases) {
                String s = p.getString("c_" + ph.id, null);
                if (s == null) continue;
                if (Long.parseLong(s.split(",")[1]) <= today()) out.add(ph);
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

    // ---------------------------------------------------------------- voice
    private TextToSpeech tts;
    private boolean voice;
    private String voiceProblem;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        tts = new TextToSpeech(getApplicationContext(), st -> {
            if (st != TextToSpeech.SUCCESS) { voiceProblem = "no voice engine"; return; }
            int r = tts.setLanguage(Locale.FRANCE);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) r = tts.setLanguage(Locale.FRENCH);
            voice = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
            if (!voice) voiceProblem = "no French voice yet";
            tts.setSpeechRate(0.85f);                        // a touch slow for a beginner
            h.post(() -> { if (screen == 0) home(); else if (pending != null) say(pending); });
        });
        home();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tts != null) tts.shutdown();
    }

    private String pending;

    private void say(String fr) {
        pending = fr;
        if (voice) tts.speak(fr, TextToSpeech.QUEUE_FLUSH, null, "fr");
    }

    private void getVoice() {
        try { startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)); }
        catch (Exception e) { toast("Install Google's speech services, then add the French voice"); }
    }

    // ---------------------------------------------------------------- home
    private int screen;                                   // 0 home · 1 lesson · 2 ear check · 3 cards

    @Override
    public void onBackPressed() {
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
        top("Français", "day " + Math.max(1, prefs(this).getInt("days", 0)) + " · " + phrases + " phrases · 5 min a day");
        if (voiceProblem != null) {
            para("The phone has " + voiceProblem + ". French here is mostly listening, so add it first: "
                    + "Google Speech Services → Install voice data → French.", INK, 10);
            button("GET THE FRENCH VOICE", v -> getVoice(), "voice");
        }
        label("LESSONS");
        View focus = null;
        for (int i = 0; i < ls.size(); i++) {
            final int n = i;
            Lesson l = ls.get(i);
            String name = (i + 1) + "  " + l.title;
            if (i < done) row(name, "done", false, v -> lesson(n, false), "l:" + i);
            else if (i == done) {
                boolean today = prefs(this).getLong("lessonDay", -1) == today();
                View r = row(name, today ? "tomorrow · or now ▸" : l.phrases.size() + " new ▸", true, v -> lesson(n, true), "l:" + i);
                if (!today) focus = r;
            } else {
                TextView t = (TextView) ((LinearLayout) row(name, "", false, null, null)).getChildAt(0);
                t.setTextColor(FADE);
            }
        }
        label("REVIEW");
        int due = due(this).size();
        View cards = row("say-it cards", due == 0 ? (done == 0 ? "after lesson 1" : "all caught up") : due + " due ▸",
                due > 0, due > 0 ? v -> cards() : null, "cards");
        if (focus == null && due > 0) focus = cards;
        label("LISTEN");
        row("a beginner podcast", "AntennaPod ↗", false, v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("de.danoeh.antennapod");
            if (i == null) { toast("AntennaPod isn't installed"); return; }
            toast("Search: Coffee Break French");
            startActivity(i);
        }, "pod");
        para("Lots of easy listening is how it sinks in: try Coffee Break French in AntennaPod.", FADE, 9);
        if (lessonToday(this) && due == 0 && done > 0) para("✓ Done for today. À demain !", INK, 11);
        if (focus == null) focus = body.findViewWithTag("l:" + Math.min(done, ls.size() - 1));
        if (focus != null) focus.requestFocus();
    }

    // ---------------------------------------------------------------- a lesson
    private Lesson les;
    private int lesIdx, step;
    private boolean fresh;

    private void lesson(int i, boolean isNew) {
        les = lessons(this).get(i);
        lesIdx = i;
        fresh = isNew;
        step = 0;
        phrase();
    }

    /** One phrase: the voice first, then the words appear, then the pieces, then you say it. */
    private void phrase() {
        screen = 1;
        final Phrase p = les.phrases.get(step);
        top(les.title, "phrase " + (step + 1) + " of " + les.phrases.size() + (fresh ? " · new" : " · again"));
        final Speaker sp = speaker(72);
        sp.setOnClickListener(v -> say(p.fr));
        TextView hint = text(9, FADE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setText("listen first · OK plays it again");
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
        say(p.fr);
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
        sp.setOnClickListener(v -> say(p.fr));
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
        para("sound only · no text until you answer", FADE, 9);
        say(p.fr);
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
        say(p.fr);
        button("NEXT ▸", v -> { q++; ask(); }, "next").requestFocus();
    }

    private void finishLesson() {
        SharedPreferences p = prefs(this);
        SharedPreferences.Editor e = p.edit();
        if (fresh && lesIdx == lessonsDone(this)) {
            e.putInt("lessons", lesIdx + 1);
            if (p.getLong("lessonDay", -1) != today()) e.putInt("days", p.getInt("days", 0) + 1);
            e.putLong("lessonDay", today());
            for (Phrase ph : les.phrases) e.putString("c_" + ph.id, "0," + (today() + 1));   // first review tomorrow
        }
        e.apply();
        screen = 2;
        top("Leçon finie", les.title + " · " + right + " of " + quiz.size() + " by ear");
        para(fresh ? "Five new phrases. They'll come back as say-it cards from tomorrow." : "Good refresher.", INK, 11);
        para(right == quiz.size() ? "Every one by ear. Très bien !" : "The ear comes with listening: replay any phrase from the lesson list.", FADE, 10);
        button("BACK TO FRANÇAIS", v -> home(), "home").requestFocus();
        checkDay(this);
    }

    // ---------------------------------------------------------------- say-it cards
    private List<Phrase> deck;
    private int seen;

    private void cards() {
        deck = due(this);
        Collections.shuffle(deck);
        if (deck.size() > 20) deck = new ArrayList<>(deck.subList(0, 20));
        seen = 0;
        front();
    }

    /** English up: say the French out loud, then OK. */
    private void front() {
        screen = 3;
        if (deck.isEmpty()) { checkDay(this); home(); toast("Cards done"); return; }
        final Phrase p = deck.get(0);
        top("Cards", deck.size() + " to go · " + seen + " done");
        LinearLayout card = card();
        TextView k = text(9, FADE, false);
        k.setGravity(Gravity.CENTER);
        k.setLetterSpacing(0.15f);
        k.setText("SAY IT IN FRENCH");
        card.addView(k, full());
        TextView en = text(16, INK, true);
        en.setGravity(Gravity.CENTER);
        en.setText(p.en);
        en.setPadding(0, (int) (40 * d), 0, (int) (40 * d));
        card.addView(en, full());
        TextView hint = text(9.5f, FADE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setText("out loud, then OK");
        card.addView(hint, full());
        card.setOnClickListener(v -> back(p));
        para("saying it yourself is what makes it stick", FADE, 9).setGravity(Gravity.CENTER);
        card.requestFocus();
    }

    private void back(final Phrase p) {
        top("Cards", deck.size() + " to go · " + seen + " done");
        LinearLayout card = card();
        TextView k = text(9, FADE, false);
        k.setGravity(Gravity.CENTER);
        k.setText(p.en.toUpperCase(Locale.US));
        card.addView(k, full());
        TextView fr = text(19, INK, false);
        fr.setTypeface(Typeface.SERIF);
        fr.setGravity(Gravity.CENTER);
        fr.setText(p.fr);
        fr.setPadding(0, (int) (26 * d), 0, (int) (8 * d));
        card.addView(fr, full());
        TextView snd = text(9, FADE, false);
        snd.setGravity(Gravity.CENTER);
        snd.setText(p.sounds + "  ·  OK hears it again");
        card.addView(snd, full());
        card.setOnClickListener(v -> say(p.fr));
        LinearLayout two = new LinearLayout(this);
        LinearLayout keep = body;
        body = two;
        TextView again = button("◂ AGAIN", v -> grade(p, false), "again");
        TextView got = button("GOT IT ▸", v -> grade(p, true), "got");
        body = keep;
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        a.rightMargin = (int) (6 * d);
        a.topMargin = (int) (12 * d);
        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        g.leftMargin = (int) (6 * d);
        g.topMargin = (int) (12 * d);
        again.setLayoutParams(a);
        got.setLayoutParams(g);
        body.addView(two, full());
        int lvl = level(p);
        para("got it: back in " + GAPS[Math.min(lvl, GAPS.length - 1)] + (GAPS[Math.min(lvl, GAPS.length - 1)] == 1 ? " day" : " days")
                + " · again: in a few minutes", FADE, 9).setGravity(Gravity.CENTER);
        say(p.fr);
        got.requestFocus();
    }

    private int level(Phrase p) {
        String s = prefs(this).getString("c_" + p.id, "0,0");
        return Integer.parseInt(s.split(",")[0]);
    }

    private void grade(Phrase p, boolean ok) {
        deck.remove(0);
        if (ok) {
            int lvl = level(p);
            prefs(this).edit().putString("c_" + p.id, (lvl + 1) + "," + (today() + GAPS[Math.min(lvl, GAPS.length - 1)])).apply();
            seen++;
        } else {
            prefs(this).edit().putString("c_" + p.id, "0," + today()).apply();
            deck.add(Math.min(deck.size(), 3), p);         // back in a few cards
        }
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
