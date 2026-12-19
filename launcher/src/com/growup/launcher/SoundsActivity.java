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


/**
 * SOUNDS to fall asleep to: fire, rain, ocean, river, northern lights, night train, library. Each has
 * its scene printed in dots, moving (SceneArt); the sound is made live (Synth) and keeps playing in the background
 * (SoundsService) until the sleep timer fades it out. Rain can be mixed in under any of them.
 */
public class SoundsActivity extends ToolActivity {
    static final String[] ABOUT = {"", "", "", "", "", "", ""};
    static final int[] SLEEPS = {15, 30, 45, 60, 0};
    private int screen;                       // 0 the list, 1 a scene
    private String scene;
    private TextView levelRight, sleepRight, presetRight;
    private TextView[] layerRight;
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

    // ---------------------------------------------------------------- the mixer, kept per scene
    /** Puts the scene's saved mix where the sound thread reads it (Synth.levels, muted, drift). */
    static void loadMix(Context c, String s) {
        SharedPreferences p = prefs(c);
        int i = Synth.index(s), k = Layer.NAMES[i].length;
        String lv = p.getString("mix_" + s, Synth.PRESETS[i][0][1]);
        String mu = p.getString("mute_" + s, "");
        if (lv.length() != k) lv = Synth.PRESETS[i][0][1];
        boolean[] m = new boolean[k];
        for (int j = 0; j < k && j < mu.length(); j++) m[j] = mu.charAt(j) == '1';
        Synth.muted = m;
        Synth.levels = Synth.parse(lv);
        Synth.drift = p.getBoolean("drift", true);
    }

    private void saveMix() {
        StringBuilder l = new StringBuilder(), m = new StringBuilder();
        for (int v : Synth.levels) l.append(v);
        for (boolean v : Synth.muted) m.append(v ? '1' : '0');
        prefs(this).edit().putString("mix_" + scene, l.toString()).putString("mute_" + scene, m.toString()).apply();
    }

    private static String bar(int lvl, boolean muted) {
        if (muted) return "muted";
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 7; i++) b.append(i <= lvl ? '●' : '○');
        return b.toString();
    }

    /** The preset the levels match, or "your mix". */
    private String presetName() {
        String[][] ps = Synth.PRESETS[index(scene)];
        StringBuilder l = new StringBuilder();
        for (int v : Synth.levels) l.append(v);
        for (String[] p : ps) if (p[1].equals(l.toString())) return p[0];
        return "your mix";
    }

    private void showMix() {
        for (int k = 0; k < layerRight.length; k++) layerRight[k].setText(bar(Synth.levels[k], Synth.muted[k]) + "  ◂ ▸");
        presetRight.setText(presetName() + " ▸");
    }

    private void nudge(int k, int d) {
        int[] l = Synth.levels.clone();
        l[k] = Math.max(0, Math.min(7, l[k] + d));
        Synth.levels = l;
        if (Synth.muted[k] && d > 0) { boolean[] m = Synth.muted.clone(); m[k] = false; Synth.muted = m; }
        saveMix();
        showMix();
    }

    private void nextPreset(int d) {
        String[][] ps = Synth.PRESETS[index(scene)];
        String now = presetName();
        int at = -1;
        for (int j = 0; j < ps.length; j++) if (ps[j][0].equals(now)) at = j;
        int n = at < 0 ? (d > 0 ? 0 : ps.length - 1) : (at + d + ps.length) % ps.length;
        Synth.muted = new boolean[Synth.levels.length];
        Synth.levels = Synth.parse(ps[n][1]);
        saveMix();
        showMix();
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
            int d = code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
            View f = getCurrentFocus();
            Object t = f == null ? null : f.getTag();
            if (t instanceof String && ((String) t).startsWith("layer:")) { nudge(Integer.parseInt(((String) t).substring(6)), d); return true; }
            if ("preset".equals(t)) { nextPreset(d); return true; }
            if ("drift".equals(t) || "sleep".equals(t)) { f.performClick(); return true; }   // ◂ ▸ changes the row you're on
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
        loadMix(this, s);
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

        loadMix(this, s);
        label("MIX  ·  ◂ ▸ quieter, louder  ·  OK mutes");
        presetRight = (TextView) row("preset", "", false, x -> nextPreset(1), "preset").getChildAt(2);
        String[] names = Layer.NAMES[i];
        layerRight = new TextView[names.length];
        for (int k = 0; k < names.length; k++) {
            final int j = k;
            layerRight[k] = (TextView) row(names[k], "", false, x -> {
                boolean[] m = Synth.muted.clone();
                m[j] = !m[j];
                Synth.muted = m;
                saveMix();
                showMix();
            }, "layer:" + k).getChildAt(2);
        }
        row("drift", Synth.drift ? "on" : "off", false, x -> {
            Synth.drift = !Synth.drift;
            prefs(this).edit().putBoolean("drift", Synth.drift).apply();
            ((TextView) ((LinearLayout) x).getChildAt(2)).setText(Synth.drift ? "on" : "off");
        }, "drift");
        para("drift lets each sound swell and fade on its own, slowly, so the mix never sits still.", FADE, 13);
        showMix();
        lr.requestFocus();
    }

    /**
     * The scene: a 70 x 70 field of brightness (SceneArt), printed as dots wherever it's lit
     * (Floyd-Steinberg, like the photos), black on white paper. The frames are worked out on their own
     * thread, so a slow frame never holds up a key press. It stops when the page is out of sight.
     */
    static final class Scene extends View {
        static final int N = 70;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] e = new float[N * N];
        private final Object lock = new Object();
        private Bitmap shown, spare;                 // the worker draws into spare, then swaps
        private Thread worker;
        private volatile boolean run;

        Scene(Context c, int kind) {
            super(c);
            this.kind = kind;
            p.setColor(INK);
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

        /** Dots where it's lit, the error passed on to the neighbours (Floyd-Steinberg). */
        private void print(Canvas c, float[] b, int size) {
            c.drawColor(PAPER);
            for (int i = 0; i < e.length; i++) e[i] = b[i] < 0 ? 0 : b[i] > 1 ? 1 : b[i];
            float cell = size / (float) N, rad = cell * 0.42f;
            for (int y = 0; y < N; y++)
                for (int x = 0; x < N; x++) {
                    int i = y * N + x;
                    float n = e[i] > 0.5f ? 1 : 0, err = e[i] - n;
                    if (n > 0) c.drawCircle((x + 0.5f) * cell, (y + 0.5f) * cell, rad, p);
                    if (x + 1 < N) e[i + 1] += err * 7 / 16;
                    if (y + 1 < N) {
                        if (x > 0) e[i + N - 1] += err * 3 / 16;
                        e[i + N] += err * 5 / 16;
                        if (x + 1 < N) e[i + N + 1] += err / 16;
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
