package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Random;

/**
 * SOUNDS to fall asleep to: fire, rain, ocean, river, northern lights, night train, library. Each has
 * its scene printed like a receipt, moving (SceneArt); the sound is made live (Synth) and keeps playing in the background
 * (SoundsService) until the sleep timer fades it out. Rain can be mixed in under any of them.
 */
public class SoundsActivity extends ToolActivity {
    static final String[] ABOUT = {"", "", "", "", "", "", ""};
    static final int[] SLEEPS = {15, 30, 45, 60, 0};
    private int screen;                       // 0 the list, 1 a scene
    private String scene;
    private TextView levelRight, sleepRight;
    private final Runnable clock = new Runnable() {
        public void run() {
            if (SoundsService.playing != null) sub(subLine());
            else if (screen == 1) sub("stopped");
            h.postDelayed(this, 20_000);
        }
    };

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sounds", MODE_PRIVATE); }

    static String status(Context c) {
        String p = SoundsService.playing;
        return p != null ? "▶ " + p : "off";
    }

    private int sleepMin() { return prefs(this).getInt("sleep", 45); }
    private int level(String s) { return prefs(this).getInt("vol_" + s, 3); }
    private boolean mix() { return prefs(this).getBoolean("mix", false); }

    private static String dots(int lvl) {
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 4; i++) b.append(i <= lvl ? '●' : '○');
        return b.toString();
    }

    private static String sleepName(int m) { return m <= 0 ? "all night" : m + "m"; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33 && prefs(this).getBoolean("askNotif", true)) {
            prefs(this).edit().putBoolean("askNotif", false).apply();       // once: so the stop button shows up
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 5);
        }
        list();
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.postDelayed(clock, 20_000);
        if (screen == 0) list();
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(clock);
    }

    @Override
    public void onBackPressed() {
        if (screen == 1) { list(); return; }
        super.onBackPressed();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (screen == 1 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            setLevel(level(scene) + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1));
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private String subLine() {
        String p = SoundsService.playing;
        if (p == null) return "sleep " + sleepName(sleepMin());
        int i = index(p);
        return (screen == 1 ? "▶" : "▶ " + p) + (mix() && i != 1 ? " + rain" : "") + " · " + SoundsService.left();
    }

    private static int index(String s) {
        for (int i = 0; i < Synth.SCENES.length; i++) if (Synth.SCENES[i].equals(s)) return i;
        return 0;
    }

    // ---------------------------------------------------------------- the list
    private void list() {
        screen = 0;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        top("Sounds", subLine());
        View first = null;
        if (SoundsService.playing != null)
            first = row("■ stop", SoundsService.left(), true, v -> { SoundsService.stop(this); list(); }, "stop");
        for (int i = 0; i < Synth.SCENES.length; i++) {
            final String s = Synth.SCENES[i];
            boolean on = s.equals(SoundsService.playing);
            View r = row(s, on ? "▶ playing" : ABOUT[i], on, v -> open(s), "scene:" + s);
            if (first == null) first = r;
        }
        label("MIX IN");
        row("+ rain", mix() ? "on" : "off", false, v -> {
            prefs(this).edit().putBoolean("mix", !mix()).apply();
            if (SoundsService.playing != null) restart(SoundsService.playing);
            list();
            focus("mix");
        }, "mix");
        label("SLEEP");
        row("sleep timer", sleepName(sleepMin()) + " ▸", false, v -> { nextSleep(); list(); focus("sleep"); }, "sleep");
        if (first != null) first.requestFocus();
    }

    private void focus(String tag) {
        View v = body.findViewWithTag(tag);
        if (v != null) v.requestFocus();
    }

    private void nextSleep() {
        int m = sleepMin(), k = 0;
        for (int i = 0; i < SLEEPS.length; i++) if (SLEEPS[i] == m) k = i;
        int n = SLEEPS[(k + 1) % SLEEPS.length];
        prefs(this).edit().putInt("sleep", n).apply();
        if (SoundsService.playing != null) SoundsService.sleep(n);
    }

    private void restart(String s) {
        SoundsService.play(this, s, mix(), level(s), sleepMin());
    }

    private void setLevel(int l) {
        l = Math.max(1, Math.min(4, l));
        prefs(this).edit().putInt("vol_" + scene, l).apply();
        SoundsService.level(l);
        if (levelRight != null) levelRight.setText(dots(l) + "  ◂ ▸");
    }

    // ---------------------------------------------------------------- one scene, playing
    private void open(String s) {
        screen = 1;
        scene = s;
        if (!s.equals(SoundsService.playing)) restart(s);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int i = index(s);
        String title = s.substring(0, 1).toUpperCase() + s.substring(1);
        top(title, (mix() && i != 1 ? "+ rain · " : "") + "sleep " + sleepName(sleepMin()));
        Scene v = new Scene(this, i);
        body.addView(v, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout lr = row("loudness", dots(level(s)) + "  ◂ ▸", false, x -> setLevel(level(scene) % 4 + 1), "level");
        levelRight = (TextView) lr.getChildAt(2);
        LinearLayout sr = row("sleep", sleepName(sleepMin()) + " ▸", false, x -> {
            nextSleep();
            sleepRight.setText(sleepName(sleepMin()) + " ▸");
            sub(subLine());
        }, "sleep");
        sleepRight = (TextView) sr.getChildAt(2);
        button("■ STOP", x -> { SoundsService.stop(this); list(); }, "stop");
        lr.requestFocus();
    }

    /**
     * The scene, printed like a thermal receipt: a 160 x 160 field of brightness (SceneArt) turned into
     * dots that grow with the dark, each line nudged a little sideways the way a print head wobbles.
     * The frames are worked out on their own thread, so a slow frame never holds up a key press; on a
     * slow phone the picture just moves a little less often. It stops when the page is out of sight.
     */
    static final class Scene extends View {
        static final int N = 160;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] jit = new float[N];
        private final Object lock = new Object();
        private Bitmap shown, spare;                 // the worker draws into spare, then swaps
        private Thread worker;
        private volatile boolean run;

        Scene(Context c, int kind) {
            super(c);
            this.kind = kind;
            p.setColor(INK);
            Random jr = new Random(7);
            for (int y = 0; y < N; y++) jit[y] = jr.nextFloat() - 0.5f;
        }

        @Override protected void onMeasure(int w, int hh) {
            int s = MeasureSpec.getSize(w);
            setMeasuredDimension(s, s);
        }

        @Override protected void onSizeChanged(int w, int hh, int ow, int oh) { restart(); }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); restart(); }
        @Override protected void onDetachedFromWindow() { halt(); super.onDetachedFromWindow(); }
        @Override protected void onWindowVisibilityChanged(int v) {
            super.onWindowVisibilityChanged(v);
            if (v == VISIBLE) restart(); else halt();
        }

        private void halt() {
            run = false;
            if (worker != null) worker.interrupt();
            worker = null;
        }

        private void restart() {
            halt();
            final int size = getWidth();
            if (size <= 0 || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
            run = true;
            final Thread me = new Thread(() -> loop(size), "scene");
            worker = me;
            me.setPriority(Thread.MIN_PRIORITY);
            me.start();
        }

        private void loop(int size) {
            SceneArt a = new SceneArt(kind, N);
            for (int k = 0; k < 6 && run; k++) a.step();              // let the drops and sparks spread out
            Bitmap back = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(back);
            while (run) {
                long t0 = android.os.SystemClock.uptimeMillis();
                a.step();
                print(c, a.b, size);
                synchronized (lock) {
                    spare = shown;
                    shown = back;
                }
                postInvalidate();
                back = spare != null && spare.getWidth() == size ? spare : Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                c.setBitmap(back);
                long rest = 160 - (android.os.SystemClock.uptimeMillis() - t0);
                try { Thread.sleep(Math.max(15, rest)); } catch (InterruptedException e) { return; }
            }
        }

        /** The receipt print: lighter than a laser print, with a slight wobble per line. */
        private void print(Canvas c, float[] b, int size) {
            c.drawColor(PAPER);
            float cell = size / (float) N, w = cell * 0.35f;
            for (int y = 0; y < N; y++) {
                float cy = (y + 0.5f) * cell, ox = jit[y] * w;
                for (int x = 0; x < N; x++) {
                    float v = 1 - b[y * N + x];
                    if (v <= 0) continue;
                    if (v > 1) v = 1;
                    v = 0.04f + 0.82f * (float) Math.pow(v, 1.25f);
                    if (v < 0.06f) continue;
                    c.drawCircle((x + 0.5f) * cell + ox, cy, cell * 0.66f * (float) Math.sqrt(v), p);
                }
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            synchronized (lock) {
                if (shown != null) c.drawBitmap(shown, 0, 0, null);
            }
        }
    }
}
