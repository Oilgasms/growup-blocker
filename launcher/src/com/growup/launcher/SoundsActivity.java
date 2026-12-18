package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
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
 * SOUNDS to fall asleep to: fireplace, rain, ocean, snowstorm, northern lights, night train, fan. Each has
 * its scene printed in dots, moving; the sound is made live (Synth) and keeps playing in the background
 * (SoundsService) until the sleep timer fades it out. Rain can be mixed in under any of them.
 */
public class SoundsActivity extends ToolActivity {
    static final String[] ABOUT = {"crackle", "on the window", "waves", "yukon wind", "quiet night", "clickety-clack", "plain hum"};
    static final String[] SUBS = {"crackling", "rain on the window", "waves on the beach", "yukon wind", "a quiet night", "clickety-clack", "plain hum"};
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
        return p != null ? "▶ " + p : "to sleep to";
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
        if (p == null) return "to fall asleep to · sleep " + sleepName(sleepMin());
        int i = index(p);
        return (screen == 1 ? SUBS[i] : "▶ " + p) + (mix() && i != 1 ? " + rain" : "") + " · " + SoundsService.left();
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
        row("+ rain under it", mix() ? "on" : "off", false, v -> {
            prefs(this).edit().putBoolean("mix", !mix()).apply();
            if (SoundsService.playing != null) restart(SoundsService.playing);
            list();
            focus("mix");
        }, "mix");
        label("SLEEP");
        row("sleep timer", sleepName(sleepMin()) + " ▸", false, v -> { nextSleep(); list(); focus("sleep"); }, "sleep");
        para("It fades out over the last minute. It keeps playing with the screen off; stop it here or from the notification.", FADE, 10);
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
        top(title, SUBS[i] + (mix() && i != 1 ? " + rain" : "") + " · " + sleepName(sleepMin()));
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
     * The scene: a 70 x 70 field of brightness, worked out a few times a second and printed as dots
     * (Floyd-Steinberg, like the photos). Black dots on white paper, nothing else.
     */
    static final class Scene extends View {
        static final int N = 70;
        private final int kind;
        private final float[] f = new float[N * N], e = new float[N * N];
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random r = new Random();
        private float t;
        // fire
        private final float[] heat = new float[N * N];
        // rain / snow
        private final float[][] drops = new float[140][3];
        private final float[][] glass = new float[9][3];
        private boolean[] trees, stars;
        private final Runnable tick = new Runnable() {
            public void run() { step(); invalidate(); postDelayed(this, 160); }
        };

        Scene(Context c, int kind) {
            super(c);
            this.kind = kind;
            p.setColor(INK);
            for (float[] d : drops) { d[0] = r.nextFloat(); d[1] = r.nextFloat(); d[2] = 0.5f + r.nextFloat(); }
            for (float[] g : glass) { g[0] = r.nextFloat(); g[1] = r.nextFloat() * 0.8f; g[2] = 0.012f + r.nextFloat() * 0.013f; }
            if (kind == 3) trees = trees(0.93f, 4, 0.9f);
            if (kind == 4) {
                trees = trees(0.97f, 11, 1.1f);
                stars = new boolean[N * N];
                Random s = new Random(9);
                for (int i = 0; i < stars.length; i++) stars[i] = s.nextFloat() > 0.985f;
            }
            if (kind == 0) for (int i = 0; i < 120; i++) fire();
            step();
        }

        @Override protected void onMeasure(int w, int hh) {
            int s = MeasureSpec.getSize(w);
            setMeasuredDimension(s, s);
        }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }

        private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
        private static float x(int i) { return (i % N) / (float) N; }
        private static float y(int i) { return (i / N) / (float) N; }

        private boolean[] trees(float base, long seed, float scale) {
            boolean[] m = new boolean[N * N];
            Random s = new Random(seed);
            for (float cx0 = -0.03f; cx0 < 1.05f; cx0 += 0.11f) {
                float cx = cx0 + (s.nextFloat() - 0.5f) * 0.04f, ht = (0.18f + s.nextFloat() * 0.14f) * scale;
                for (int i = 0; i < N * N; i++) {
                    float xx = x(i), yy = y(i);
                    if (yy > base - ht && yy < base && Math.abs(xx - cx) < (yy - (base - ht)) * 0.16f + 0.004f) m[i] = true;
                }
            }
            return m;
        }

        private void fire() {
            for (int x = 0; x < N; x++) {
                float b = (float) Math.exp(-Math.pow((x - N / 2f) / (N * 0.30f), 2));
                heat[(N - 1) * N + x] = clamp(b * (0.75f + 0.35f * r.nextFloat()));
            }
            for (int y = N - 2; y >= 0; y--)
                for (int x = 0; x < N; x++) {
                    int sx = Math.max(0, Math.min(N - 1, x + r.nextInt(3) - 1));
                    heat[y * N + x] = clamp(heat[(y + 1) * N + sx] - r.nextFloat() * 0.03f - 0.002f);
                }
        }

        private void step() {
            t += 0.48f;
            java.util.Arrays.fill(f, 0);
            switch (kind) {
                case 0: {                                                   // fireplace
                    fire(); fire();
                    for (int i = 0; i < N * N; i++) f[i] = (float) Math.pow(heat[i], 0.55);
                    for (int x = 8; x < 62; x++) { f[(N - 4) * N + x] = 1; f[(N - 3) * N + x] = 1; }
                    for (int x = 14; x < 56; x++) f[(N - 1) * N + x] = 1;
                    break;
                }
                case 1: {                                                   // rain on the window
                    for (int k = 0; k < 70; k++) {
                        float[] d = drops[k];
                        d[1] += 0.06f; d[0] += 0.012f;
                        if (d[1] > 1.05f) { d[1] = -0.1f; d[0] = r.nextFloat(); }
                        float len = 0.04f + 0.06f * (d[2] - 0.5f);
                        for (int j = 0; j < 8; j++) {
                            int yy = (int) ((d[1] - j * len / 8) * N), xx = (int) ((d[0] - j * 0.0016f) * N);
                            if (yy >= 0 && yy < N && xx >= 0 && xx < N) f[yy * N + xx] = 0.9f;
                        }
                    }
                    for (float[] g : glass) {
                        if (r.nextBoolean()) g[1] += g[2] * 0.4f;
                        if (g[1] > 1) { g[1] = 0; g[0] = r.nextFloat(); }
                        for (int i = 0; i < N * N; i++) {
                            float dx = x(i) - g[0], dy = (y(i) - g[1]) * 1.3f;
                            if (dx * dx + dy * dy < 0.0006f) f[i] += 0.95f;
                            else if (Math.abs(dx) < 0.008f && y(i) < g[1] && y(i) > g[1] - 0.15f) f[i] += 0.5f;
                        }
                    }
                    for (int i = 0; i < N * N; i++) {
                        int xx = i % N, yy = i / N;
                        if (xx < 2 || yy < 2 || xx >= N - 2 || yy >= N - 2 || Math.abs(xx - N / 2) < 1 || xx == N / 2 - 1
                                || Math.abs(yy - N / 2) < 1 || yy == N / 2 - 1) f[i] = 1;
                    }
                    break;
                }
                case 2: {                                                   // ocean
                    float hz = 0.32f, ph = (t * 0.048f) % 1f, fy = 0.55f + ph * 0.4f;
                    for (int i = 0; i < N * N; i++) {
                        float xx = x(i), yy = y(i), v;
                        if (yy < hz) v = 0.04f;
                        else {
                            float dep = (yy - hz) / (1 - hz);
                            float w = 0.5f + 0.5f * (float) Math.sin(xx * 30 * (1 + dep * 0.2f) / (0.2f + dep) + t * 0.5f + Math.sin(yy * 90) * 0.6f);
                            v = (0.08f + 0.25f * dep) * w;
                            if (Math.abs(xx - 0.72f) < 0.05f * (1 - dep) && Math.sin(yy * 160 + t * 2) > 0) v += 0.6f;
                            if (Math.abs(yy - fy - 0.02f * Math.sin(xx * 12 + t)) < 0.025f) v = 0.6f;
                            else if (yy > fy + 0.03f) v *= 0.25f + 0.4f * (1 - ph);
                        }
                        float mx = xx - 0.72f, my = yy - 0.14f;
                        if (mx * mx + my * my < 0.004f) v += 0.9f;
                        f[i] = v;
                    }
                    break;
                }
                case 3: {                                                   // snowstorm
                    for (int i = 0; i < N * N; i++) f[i] = trees[i] ? 1 : y(i) > 0.93f ? 0.05f : 0.03f;
                    for (float[] s : drops) {
                        s[0] += 0.03f * s[2] + 0.01f * (float) Math.sin(t * 0.7f + s[1] * 9);
                        s[1] += 0.012f * s[2];
                        if (s[0] > 1.02f) { s[0] = -0.02f; s[1] = r.nextFloat(); }
                        if (s[1] > 1) s[1] = 0;
                        int xx = (int) (s[0] * N), yy = (int) (s[1] * N);
                        int rad = s[2] > 1.2f ? 1 : 0;
                        for (int a = -rad; a <= rad; a++) for (int b = -rad; b <= rad; b++) {
                            int px = xx + a, py = yy + b;
                            if (px < 0 || py < 0 || px >= N || py >= N || (rad == 1 && a != 0 && b != 0)) continue;
                            int k = py * N + px;
                            f[k] = trees[k] ? 0 : 1;                       // white flakes against the dark trees
                        }
                    }
                    break;
                }
                case 4: {                                                   // northern lights
                    for (int i = 0; i < N * N; i++) {
                        float xx = x(i), yy = y(i);
                        float band = 0.32f + 0.08f * (float) Math.sin(xx * 5 + t * 0.25f) + 0.04f * (float) Math.sin(xx * 13 - t * 0.4f);
                        float cur = yy < band + 0.05f ? clamp(1 - Math.abs(yy - band) / 0.22f) : 0;
                        float rays = 0.55f + 0.45f * (float) Math.sin(xx * 70 + Math.sin(xx * 9 + t * 0.3f) * 4 + t * 0.6f);
                        float v = (float) Math.pow(cur, 1.2) * rays;
                        if (stars[i] && cur < 0.1f) v = 1;
                        if (trees[i]) v = 1;
                        f[i] = v;
                    }
                    break;
                }
                case 5: {                                                   // night train
                    float run = t * 0.3f;
                    for (int i = 0; i < N * N; i++) {
                        float xx = x(i), yy = y(i), v = 0;
                        float hills = 0.55f + 0.08f * (float) Math.sin(xx * 6 + t * 0.15f) + 0.05f * (float) Math.sin(xx * 15 + t * 0.3f);
                        if (yy > hills) v = 0.18f;
                        if (yy > 0.8f) v = 0.32f;
                        for (int k = 0; k < 3; k++) {
                            float px = (((k * 0.4f - run) % 1.2f) + 1.2f) % 1.2f - 0.1f;
                            if (Math.abs(xx - px) < 0.012f && yy > 0.18f) v = 1;
                        }
                        float q = (((xx + run) % 0.4f) + 0.4f) % 0.4f / 0.4f - 0.5f;
                        if (Math.abs(yy - (0.27f - 0.05f * q * q * 4)) < 0.007f) v = 1;
                        int ix = i % N, iy = i / N;
                        if (ix < 3 || iy < 3 || ix >= N - 3 || iy >= N - 3) v = 1;
                        f[i] = v;
                    }
                    break;
                }
                default: {                                                  // fan
                    for (int i = 0; i < N * N; i++) {
                        float xx = x(i) - 0.5f, yy = y(i) - 0.5f, rr = (float) Math.hypot(xx, yy), a = (float) Math.atan2(yy, xx), v = 0;
                        for (float ring : new float[]{0.18f, 0.28f, 0.38f, 0.46f}) if (Math.abs(rr - ring) < 0.008f) v = 0.9f;
                        if (rr < 0.42f && rr > 0.06f && Math.sin(3 * (a - t * 0.9f)) > 0.55f) v = Math.max(v, 0.55f);
                        if (rr < 0.06f) v = 1;
                        if (Math.abs(xx) < 0.03f && rr > 0.46f && yy > 0) v = 1;
                        if (yy > 0.44f && Math.abs(xx) < 0.2f) v = 1;
                        f[i] = v;
                    }
                }
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            for (int i = 0; i < f.length; i++) e[i] = clamp(f[i]);
            float cell = getWidth() / (float) N, rad = cell * 0.42f;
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
    }
}
