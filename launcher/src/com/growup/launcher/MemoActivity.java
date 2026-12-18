package com.growup.launcher;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * MEMO: a switch for TASK or SONG IDEA. A task: hold OK (or hold the tape) to record, let go to stop, and
 * it goes on TO DO. A song idea: press OK once to start and once to stop; it stays on the tape only. The cassette's reels turn while it records
 * or plays. Each memo also lands on TO DO as "▶ memo 0:07 · thu 4:12pm", and pressing that plays it.
 */
public class MemoActivity extends ToolActivity {
    static final String TODO_PREFIX = "▶ memo ";
    private static final int ASK = 11;

    private Cassette tape;
    private MediaRecorder rec;
    private MediaPlayer player;
    private File recFile, playing;
    private long recStart;
    private boolean okDown;
    private String fromTodo;
    private boolean song;                                 // the switch: false = task, true = song idea
    private LinearLayout modeSwitch;
    private TextView taskSide, songSide;                              // opened from a TO DO line: offer to tick it

    static File dir(Context c) {
        File d = new File(c.getFilesDir(), "memos");
        d.mkdirs();
        return d;
    }

    static List<File> memos(Context c) {
        File[] f = dir(c).listFiles((x, n) -> n.endsWith(".m4a") && !n.startsWith("rec.tmp"));
        List<File> out = new ArrayList<>(f == null ? new ArrayList<File>() : Arrays.asList(f));
        out.sort(Comparator.comparingLong(MemoActivity::when).reversed());
        return out;
    }

    static boolean isSong(File f) { return f.getName().startsWith("song_"); }

    /** memo_<millis>_<seconds>.m4a, or song_… for a song idea */
    static long when(File f) {
        try { return Long.parseLong(f.getName().split("_")[1]); } catch (Exception e) { return f.lastModified(); }
    }

    static int secs(File f) {
        try { return Integer.parseInt(f.getName().split("_")[2].replace(".m4a", "")); } catch (Exception e) { return 0; }
    }

    static String len(int s) { return s / 60 + ":" + String.format(Locale.US, "%02d", s % 60); }

    static String stamp(long t) {
        return new SimpleDateFormat("EEE h:mma", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }

    /** "▶ memo 0:07 · thu 4:12pm" */
    static String todoText(File f) { return TODO_PREFIX + len(secs(f)) + " · " + stamp(when(f)); }

    static File fromTodo(Context c, String text) {
        for (File f : memos(c)) if (todoText(f).equals(text)) return f;
        return null;
    }

    static String status(Context c) {
        int n = memos(c).size();
        return n == 0 ? "hold ok" : n + (n == 1 ? " tape" : " tapes");
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        page();
        String play = getIntent().getStringExtra("play");
        if (play != null) {
            fromTodo = play;
            File f = fromTodo(this, play);
            if (f != null) play(f);
            else toast("That memo is gone");
        }
    }

    private void page() {
        top("Memo", "");
        song = getSharedPreferences("memo", MODE_PRIVATE).getBoolean("song", false);
        modeSwitch = new LinearLayout(this);
        int pad = (int) (3 * d);
        modeSwitch.setPadding(pad, pad, pad, pad);
        taskSide = side("TASK");
        songSide = side("♪ SONG IDEA");
        modeSwitch.addView(taskSide, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modeSwitch.addView(songSide, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        taskSide.setOnClickListener(v -> setSong(false));
        songSide.setOnClickListener(v -> setSong(true));
        modeSwitch.setFocusable(true);
        modeSwitch.setTag("switch");
        modeSwitch.setOnClickListener(v -> setSong(!song));
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setStroke(Math.max(2, (int) (2.5f * d)), INK);
        android.graphics.drawable.GradientDrawable thin = new android.graphics.drawable.GradientDrawable();
        thin.setStroke(Math.max(1, (int) d), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, ring);
        bg.addState(new int[]{}, thin);
        modeSwitch.setBackground(bg);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.bottomMargin = (int) (4 * d);
        body.addView(modeSwitch, sp);
        tape = new Cassette(this, d);
        tape.setFocusable(true);
        tape.setFocusableInTouchMode(false);
        tape.setTag("tape");
        tape.setOnTouchListener((v, e) -> {
            if (song) {                                   // one tap starts, one tap stops
                if (e.getAction() == MotionEvent.ACTION_UP) { if (rec == null) startRec(); else stopRec(); }
                return true;
            }
            if (e.getAction() == MotionEvent.ACTION_DOWN) { startRec(); return true; }
            if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) { stopRec(); return true; }
            return true;
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (170 * d));
        tp.topMargin = (int) (6 * d);
        body.addView(tape, tp);
        setSong(song);
        tape.requestFocus();
    }

    private TextView side(String s) {
        TextView t = text(11, INK, true);
        t.setGravity(android.view.Gravity.CENTER);
        t.setLetterSpacing(0.12f);
        t.setText(s);
        t.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        return t;
    }

    /** The switch: TASK (hold to record, goes on TO DO) or SONG IDEA (press to start and stop, tape only). */
    private void setSong(boolean s) {
        if (rec != null) return;                          // not mid-recording
        song = s;
        getSharedPreferences("memo", MODE_PRIVATE).edit().putBoolean("song", s).apply();
        taskSide.setBackgroundColor(s ? 0 : INK);
        taskSide.setTextColor(s ? INK : PAPER);
        songSide.setBackgroundColor(s ? INK : 0);
        songSide.setTextColor(s ? PAPER : INK);
        tape.song = s;
        tape.invalidate();
        sub(idle());
        list();
    }

    private String idle() {
        return song ? "press OK to record · OK again to stop" : "hold OK to record · let go to stop · goes on TO DO";
    }

    private void list() {
        while (body.getChildCount() > 0 && body.getChildAt(body.getChildCount() - 1) != tape)
            body.removeViewAt(body.getChildCount() - 1);
        List<File> m = memos(this);
        if (fromTodo != null) {
            button("DONE · TICK IT OFF THE LIST", v -> {
                List<Todos.Item> items = Todos.load(this);
                for (int i = 0; i < items.size(); i++)
                    if (items.get(i).text.equals(fromTodo) && !items.get(i).done) { Todos.toggle(this, i); break; }
                finish();
            }, "tick");
        }
        List<File> mine = new java.util.ArrayList<>();
        for (File f : m) if (isSong(f) == song) mine.add(f);
        label(song ? "SONG IDEAS" : "TASKS");
        if (mine.isEmpty()) para(song ? "Nothing yet. Press OK, play or hum it, press OK again."
                : "Nothing yet. Hold OK and talk; it goes on your TO DO too.", FADE, 10);
        for (final File f : mine) {
            LinearLayout r = row((isSong(f) ? "♪ " : "") + stamp(when(f)), (f.equals(playing) ? "▶ " : "") + len(secs(f)), f.equals(playing),
                    v -> { if (f.equals(playing)) stopPlay(); else play(f); }, "memo:" + f.getName());
            r.setOnLongClickListener(v -> { ask(f); return true; });
        }
        if (!mine.isEmpty()) para("OK plays · hold one to delete it", FADE, 9);
    }

    private void ask(final File f) {
        new AlertDialog.Builder(this).setMessage("Delete the " + stamp(when(f)) + " memo?")
                .setPositiveButton("Delete", (dl, w) -> {
                    if (f.equals(playing)) stopPlay();
                    dropTodo(f);
                    f.delete();
                    list();
                })
                .setNegativeButton("Keep", null).show();
    }

    private void dropTodo(File f) {
        String t = todoText(f);
        List<Todos.Item> items = Todos.load(this);
        for (int i = 0; i < items.size(); i++) if (items.get(i).text.equals(t)) { Todos.remove(this, i); return; }
    }

    // ---------------------------------------------------------------- record
    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (modeSwitch != null && modeSwitch.isFocused()) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) { setSong(false); return true; }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { setSong(true); return true; }
        }
        if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && tape != null && tape.isFocused()) {
            if (song) {
                if (e.getRepeatCount() == 0) { if (rec == null) startRec(); else stopRec(); }
                return true;
            }
            if (e.getRepeatCount() == 0 && !okDown) { okDown = true; startRec(); }
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if ((code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) && okDown) {
            okDown = false;
            stopRec();
            return true;
        }
        return super.onKeyUp(code, e);
    }

    private void startRec() {
        if (rec != null) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK);
            okDown = false;
            return;
        }
        stopPlay();
        recStart = System.currentTimeMillis();
        recFile = new File(dir(this), "rec.tmp.m4a");
        try {
            rec = new MediaRecorder();
            rec.setAudioSource(MediaRecorder.AudioSource.MIC);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setAudioEncodingBitRate(64000);
            rec.setAudioSamplingRate(44100);
            rec.setOutputFile(recFile.getAbsolutePath());
            rec.prepare();
            rec.start();
            tape.go(Cassette.REC, recStart);
            sub(song ? "recording · press OK to stop" : "recording · let go to stop");
        } catch (Exception ex) {
            if (rec != null) rec.release();
            rec = null;
            toast("Couldn't use the microphone");
        }
    }

    private void stopRec() {
        if (rec == null) return;
        long ms = System.currentTimeMillis() - recStart;
        try { rec.stop(); } catch (Exception ignored) { ms = 0; }
        rec.release();
        rec = null;
        tape.go(Cassette.STOP, 0);
        sub(idle());
        if (ms < 1000) {
            recFile.delete();
            toast(song ? "Too short to keep" : "Hold it down while you talk");
            return;
        }
        int s = (int) Math.max(1, Math.round(ms / 1000.0));
        File f = new File(dir(this), (song ? "song_" : "memo_") + recStart + "_" + s + ".m4a");
        recFile.renameTo(f);
        if (!song) Todos.add(this, todoText(f));          // song ideas stay on the tape
        list();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req == ASK && r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) toast(song ? "Ready: press OK to record" : "Ready: hold OK to record");
        else if (req == ASK) toast("Memo needs the microphone");
    }

    // ---------------------------------------------------------------- play
    private void play(File f) {
        stopPlay();
        try {
            player = new MediaPlayer();
            player.setDataSource(f.getAbsolutePath());
            player.prepare();
            player.setOnCompletionListener(mp -> stopPlay());
            player.start();
            playing = f;
            tape.go(Cassette.PLAY, System.currentTimeMillis());
            sub("playing " + stamp(when(f)));
            list();
        } catch (Exception e) {
            stopPlay();
            toast("Couldn't play that one");
        }
    }

    private void stopPlay() {
        if (player != null) { try { player.stop(); } catch (Exception ignored) {} player.release(); player = null; }
        if (playing != null) {
            playing = null;
            if (tape != null) tape.go(Cassette.STOP, 0);
            sub(idle());
            list();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        okDown = false;
        stopRec();
        stopPlay();
    }

    // ---------------------------------------------------------------- the cassette
    /** A cassette drawn in ink: label, window, two reels whose spokes turn, REC and a counter. */
    static final class Cassette extends View {
        static final int STOP = 0, REC = 1, PLAY = 2;
        static final int REC_RED = 0xFFD7262E;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private int mode;
        boolean song;
        private long since;
        private float angle;
        private final Runnable tick = new Runnable() {
            public void run() {
                if (mode == STOP) return;
                angle += 30;                                  // a few frames a second: kind to e-ink
                invalidate();
                postDelayed(this, 250);
            }
        };

        Cassette(Context c, float d) {
            super(c);
            this.d = d;
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(2 * d);
            ink.setColor(INK);
            fill.setColor(INK);
            txt.setColor(INK);
            txt.setTypeface(Fonts.monoBold(c));
        }

        void go(int m, long t) {
            mode = m;
            since = t;
            removeCallbacks(tick);
            if (m != STOP) post(tick);
            invalidate();
        }

        @Override
        protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = 2 * d;
            float bw = Math.min(w - 4 * d, h * 1.6f), bh = bw / 1.6f;
            float x = (w - bw) / 2, y = (h - bh) / 2;
            ink.setStrokeWidth(isFocused() ? 3.5f * d : 2 * d);
            RectF body = new RectF(x, y, x + bw, y + bh);
            c.drawRoundRect(body, 8 * d, 8 * d, ink);
            // screws
            float sr = 2.2f * d;
            for (float[] p : new float[][]{{x + 9 * d, y + 9 * d}, {x + bw - 9 * d, y + 9 * d}, {x + 9 * d, y + bh - 9 * d}, {x + bw - 9 * d, y + bh - 9 * d}})
                c.drawCircle(p[0], p[1], sr, fill);
            // label
            RectF lab = new RectF(x + bw * 0.1f, y + bh * 0.1f, x + bw * 0.9f, y + bh * 0.66f);
            ink.setStrokeWidth(s * 0.75f);
            c.drawRect(lab, ink);
            txt.setTextSize(10 * d);
            txt.setTextAlign(Paint.Align.LEFT);
            txt.setColor(INK);
            String title = mode == REC ? "REC" : mode == PLAY ? "▶ PLAY" : (song ? "SONG IDEAS  C-90" : "TASKS  C-60");
            if (mode == REC) {                                // the one red thing: the recording light
                txt.setColor(REC_RED);
                fill.setColor(REC_RED);
                c.drawCircle(lab.left + 11 * d, lab.top + 9.5f * d, 4.5f * d, fill);
                fill.setColor(INK);
            }
            c.drawText(title, lab.left + (mode == REC ? 20 : 6) * d, lab.top + 13 * d, txt);
            txt.setColor(INK);
            String ctr = mode == STOP ? "000" : String.format(Locale.US, "%03d", (System.currentTimeMillis() - since) / 1000);
            txt.setTextAlign(Paint.Align.RIGHT);
            c.drawText(ctr, lab.right - 6 * d, lab.top + 13 * d, txt);
            // window with tape
            RectF win = new RectF(x + bw * 0.24f, y + bh * 0.3f, x + bw * 0.76f, y + bh * 0.58f);
            ink.setStrokeWidth(s * 0.75f);
            c.drawRoundRect(win, win.height() / 2, win.height() / 2, ink);
            float r = win.height() * 0.36f, cy = win.centerY();
            float lx = win.left + win.height() / 2, rx = win.right - win.height() / 2;
            reel(c, lx, cy, r, angle);
            reel(c, rx, cy, r, angle + 20);
            // the trapezoid at the bottom with the tape path
            Path p = new Path();
            p.moveTo(x + bw * 0.2f, y + bh);
            p.lineTo(x + bw * 0.26f, y + bh * 0.78f);
            p.lineTo(x + bw * 0.74f, y + bh * 0.78f);
            p.lineTo(x + bw * 0.8f, y + bh);
            c.drawPath(p, ink);
            for (float hx : new float[]{0.34f, 0.5f, 0.66f}) c.drawCircle(x + bw * hx, y + bh * 0.89f, 2.5f * d, ink);
            // hint under the label
            txt.setTextSize(8 * d);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTypeface(Fonts.mono(getContext()));
            c.drawText(mode == STOP ? (song ? (isFocused() ? "press OK" : "tap to record") : (isFocused() ? "hold OK" : "hold to record")) : "", body.centerX(), y + bh * 0.73f, txt);
            txt.setTypeface(Fonts.monoBold(getContext()));
        }

        private void reel(Canvas c, float cx, float cy, float r, float a) {
            c.drawCircle(cx, cy, r, ink);
            c.drawCircle(cx, cy, r * 0.35f, ink);
            for (int i = 0; i < 6; i++) {
                double t = Math.toRadians(a + i * 60);
                c.drawLine(cx + (float) Math.cos(t) * r * 0.35f, cy + (float) Math.sin(t) * r * 0.35f,
                        cx + (float) Math.cos(t) * r * 0.62f, cy + (float) Math.sin(t) * r * 0.62f, ink);
            }
        }
    }
}
