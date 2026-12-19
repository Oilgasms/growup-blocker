package com.growup.launcher;

import java.util.Random;

/**
 * The SOUNDS scenes as a brightness field (1 = paper-white light, 0 = ink), one frame every 160 ms.
 * Plain Java, no Android: the drawings were made in tools/scenes and are printed by SoundsActivity.Scene.
 * Kinds: 0 fire, 1 rain, 2 ocean (a beach at dusk), 3 river, 4 northern lights, 5 night train, 6 library.
 */
final class SceneArt {
    final int N, kind;
    final float[] b;
    float t;
    private final Random r = new Random(3);
    private final float[][] parts;

    SceneArt(int kind, int n) {
        this.kind = kind;
        N = n;
        b = new float[N * N];
        parts = new float[260][5];
        for (float[] p : parts) reset(p, true);

    }

    // ---------------------------------------------------------------- noise
    private static float hash(int x, int y, int s) {
        int h = x * 374761393 + y * 668265263 + s * 2147483647;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xFFFFFF) / (float) 0x1000000;
    }

    private static float sm(float a) { return a * a * (3 - 2 * a); }

    static float noise(float x, float y, int s) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        float fx = sm(x - xi), fy = sm(y - yi);
        float a = hash(xi, yi, s), bb = hash(xi + 1, yi, s), c = hash(xi, yi + 1, s), d = hash(xi + 1, yi + 1, s);
        return a + (bb - a) * fx + (c - a) * fy + (a - bb - c + d) * fx * fy;
    }

    static float fbm(float x, float y, int s) {
        return 0.5f * noise(x, y, s) + 0.27f * noise(x * 2.1f, y * 2.1f, s + 1) + 0.15f * noise(x * 4.3f, y * 4.3f, s + 2)
                + 0.08f * noise(x * 8.7f, y * 8.7f, s + 3);
    }

    static float cl(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    static float mix(float a, float c, float k) { return a + (c - a) * k; }
    static float step(float e0, float e1, float x) { return sm(cl((x - e0) / (e1 - e0))); }

    /** Distance from (x,y) to the segment a-b. */
    static float seg(float x, float y, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay, k = cl(((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy));
        return (float) Math.hypot(x - ax - k * dx, y - ay - k * dy);
    }

    private void reset(float[] p, boolean anywhere) {
        p[0] = r.nextFloat();
        p[1] = anywhere ? r.nextFloat() : -0.05f;
        p[2] = 0.3f + r.nextFloat() * 0.7f;               // depth / size
        p[3] = r.nextFloat() * 6.28f;                     // phase
        p[4] = r.nextFloat();                             // life
    }

    void step() {
        t += 0.16f;                                       // seconds per frame
        switch (kind) {
            case 0: fireClose(); break;
            case 1: rain(); break;
            case 2: beach(); break;
            case 3: stream(); break;
            case 4: aurora(); break;
            case 5: train(); break;
            default: library();
        }
    }

    private void dot(float x, float y, float rad, float v) {
        int cx = (int) (x * N), cy = (int) (y * N), rr = (int) Math.ceil(rad * N);
        for (int yy = cy - rr; yy <= cy + rr; yy++)
            for (int xx = cx - rr; xx <= cx + rr; xx++) {
                if (xx < 0 || yy < 0 || xx >= N || yy >= N) continue;
                float dx = (xx + 0.5f) / N - x, dy = (yy + 0.5f) / N - y, d = (float) Math.sqrt(dx * dx + dy * dy);
                float k = 1 - step(rad * 0.6f, rad, d);
                int i = yy * N + xx;
                b[i] = mix(b[i], v, k);
            }
    }

    // ---------------------------------------------------------------- 1 rain on the window, at night
    private float[] wet;
    private float[][] beads;

    private float outside(float u, float v) { return outsideStill(u, v) + streak(u, v); }

    /** The rain falling outside, in streaks: the only part of the view that moves. */
    private float streak(float u, float v) {
        int c = (int) (u * 90);
        float ph = hash(c, 0, 33);
        float fall = ((v * 1.6f + ph - t * 1.4f * (0.8f + ph)) % 1 + 1) % 1;
        return fall < 0.05f ? 0.12f : 0;
    }

    private float outsideStill(float u, float v) {
        float sky = 0.1f + 0.14f * v;
        float ridge = 0.5f + 0.06f * fbm(u * 3, 1, 31) + 0.03f * (float) Math.sin(u * 20);
        if (v > ridge) sky = 0.05f + 0.04f * fbm(u * 20, v * 20, 32);
        float[][] lamps = {{0.18f, 0.55f, 0.05f}, {0.36f, 0.6f, 0.035f}, {0.62f, 0.52f, 0.06f}, {0.8f, 0.58f, 0.04f}, {0.7f, 0.63f, 0.025f}, {0.27f, 0.5f, 0.02f}};
        for (float[] l : lamps) {
            float d = (float) Math.hypot(u - l[0], v - l[1]) / l[2];
            if (d < 1) sky = Math.max(sky, 0.45f + 0.35f * d * d + (d > 0.85f ? 0.2f : 0));   // bokeh, brighter at the rim
        }
        return sky;
    }

    private float[] still, sky;
    private boolean[] pane;

    /** Redraws the moving steam and leaves inside one box of the rain scene. */
    private void box(float u0, float u1, float v0, float v1) {
        for (int y = (int) (v0 * N); y < Math.min(N, (int) (v1 * N) + 1); y++)
            for (int x = (int) (u0 * N); x < Math.min(N, (int) (u1 * N) + 1); x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out = b[i];
                for (int k = 0; k < 2; k++) {
                    float sv = (0.712f - v) / 0.2f;
                    if (sv > 0 && sv < 1) {
                        float path = 0.75f + k * 0.02f + 0.02f * sv * (float) Math.sin(sv * 9 - t * 2.2f + k * 2) + 0.01f * (noise(sv * 4 - t, k, 37) - 0.5f);
                        if (Math.abs(u - path) < 0.0035f + 0.003f * sv) out = mix(out, 0.85f, (1 - sv) * 0.8f);
                    }
                }
                for (int k = 0; k < 7; k++) {
                    float a0 = -2.6f + k * 0.37f + 0.04f * (float) Math.sin(t * 0.6f + k);
                    float lx = 0.19f + (float) Math.cos(a0) * 0.09f, ly = 0.73f + (float) Math.sin(a0) * 0.12f;
                    if (seg(u, v, 0.19f, 0.73f, lx, ly) < 0.007f * (1 - 0.6f * cl((float) Math.hypot(u - 0.19f, v - 0.73f) / 0.13f))) out = 0.04f;
                }
                b[i] = cl(out);
            }
    }

    private void rain() {
        if (wet == null) wet = new float[N * N];
        if (beads == null) {
            beads = new float[150][4];
            for (float[] q : beads) { q[0] = 0.08f + r.nextFloat() * 0.84f; q[1] = 0.07f + r.nextFloat() * 0.7f; q[2] = 0.005f + r.nextFloat() * r.nextFloat() * 0.014f; q[3] = r.nextFloat() < 0.12f ? 1 : 0; }
        }
        for (int i = 0; i < wet.length; i++) wet[i] *= 0.985f;
        for (float[] q : beads) {
            if (q[3] > 0 && r.nextFloat() < 0.55f) {
                q[1] += 0.004f + r.nextFloat() * 0.01f;
                q[0] += (r.nextFloat() - 0.5f) * 0.004f;
                int x = (int) (q[0] * N), y = (int) (q[1] * N);
                for (int k = -1; k <= 1; k++) if (x + k >= 0 && x + k < N && y >= 0 && y < N) wet[y * N + x + k] = 1;
                if (q[1] > 0.79f) { q[1] = 0.07f + r.nextFloat() * 0.2f; q[0] = 0.08f + r.nextFloat() * 0.84f; }
            } else if (r.nextFloat() < 0.01f) { q[0] = 0.08f + r.nextFloat() * 0.84f; q[1] = 0.07f + r.nextFloat() * 0.7f; }
        }
        if (still == null) {                               // the room and the view, worked out once
            still = new float[N * N]; sky = new float[N * N]; pane = new boolean[N * N];
            for (int y = 0; y < N; y++)
                for (int x = 0; x < N; x++) {
                    int i = y * N + x;
                    float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                    boolean glass = u > 0.07f && u < 0.93f && v > 0.06f && v < 0.8f;
                    if (glass) {
                        out = outsideStill(u, v);
                        sky[i] = out;
                    } else {
                        out = 0.26f + 0.08f * (Math.abs((float) Math.sin(v * 140 + fbm(u * 10, v * 2, 34) * 6)) < 0.3f ? 1 : 0);
                    }
                    if ((Math.abs(u - 0.5f) < 0.012f || Math.abs(v - 0.43f) < 0.011f) && glass) out = 0.24f + (u > 0.5f && u < 0.505f || v < 0.425f && v > 0.42f ? 0.3f : 0);
                    if ((Math.abs(u - 0.07f) < 0.006f || Math.abs(u - 0.93f) < 0.006f) && v < 0.8f) out = 0.08f;
                    // sill
                    if (v >= 0.8f && v < 0.85f) out = v < 0.808f ? 0.85f : 0.52f + 0.1f * fbm(u * 50, v * 10, 35);
                    if (v >= 0.85f) out = v < 0.862f ? 0.05f : 0.16f + 0.05f * fbm(u * 6, v * 6, 36);
                    // the mug on the sill, and its steam
                    if (u > 0.71f && u < 0.79f && v > 0.715f && v < 0.8f) out = 0.82f - 0.35f * Math.abs(u - 0.74f) / 0.05f;
                    float hx = (u - 0.8f) / 0.018f, hy = (v - 0.75f) / 0.024f, hr = hx * hx + hy * hy;
                    if (hr < 1 && hr > 0.35f && u > 0.79f) out = 0.7f;
                    if (u > 0.71f && u < 0.79f && v > 0.712f && v < 0.722f) out = 0.3f;
                    // a plant
                    if (v > 0.73f && v < 0.8f && Math.abs(u - 0.19f) < 0.035f - (0.8f - v) * 0.12f) out = 0.42f + (v < 0.74f ? 0.3f : 0);
                    still[i] = out;
                    pane[i] = glass && out == sky[i];             // bare glass: the rain outside shows through
                }
        }
        int sh = Math.max(1, Math.round(0.01f * N));
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                if (!pane[i]) { b[i] = cl(still[i]); continue; }
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N;
                float out = sky[i] + streak(u, v);
                if (wet[i] > 0.05f) {
                    int j = Math.min(i + sh, y * N + N - 1);
                    out = Math.max(out, 0.18f + 0.25f * wet[i] + (sky[j] + streak(u + 0.01f, v)) * 0.6f);
                }
                b[i] = cl(out);
            }
        // the steam off the mug and the plant's leaves move: only their corners are worked out again
        box(0.70f, 0.82f, 0.5f, 0.72f);
        box(0.08f, 0.30f, 0.58f, 0.80f);
        for (float[] q : beads) {
            int cx = (int) (q[0] * N), cy = (int) (q[1] * N), rr = (int) Math.ceil(q[2] * N) + 1;
            for (int y = cy - rr; y <= cy + rr; y++)
                for (int x = cx - rr; x <= cx + rr; x++) {
                    if (x < 0 || y < 0 || x >= N || y >= N) continue;
                    float u = (x + 0.5f) / N, v = (y + 0.5f) / N, dd = (float) Math.hypot(u - q[0], v - q[1]) / q[2];
                    if (dd > 1) continue;
                    float hl = (float) Math.hypot(u - q[0] + q[2] * 0.35f, v - q[1] + q[2] * 0.35f) / q[2];
                    b[y * N + x] = hl < 0.3f ? 1 : dd > 0.7f ? 0.03f : 0.4f;
                }
        }
    }

    // ---------------------------------------------------------------- 3 snowstorm, a cabin in the spruce
    private float spruce(float u, float v, float cx, float base, float h) {
        float y = (base - v) / h;
        if (y < 0 || y > 1) return -1;
        float tier = Math.abs((float) Math.sin(y * 7 * 3.1416f));
        float hw = h * 0.2f * (1 - y) * (0.62f + 0.38f * tier) + 0.003f;
        float d = Math.abs(u - cx);
        if (d > hw) return -1;
        return tier > 0.82f && d < hw * 0.9f ? 1 : 0;            // 1: snow on a bough
    }

    // ---------------------------------------------------------------- 4 northern lights over a lake
    private float aur(float u, float v) {
        float val = 0;
        for (int c = 0; c < 2; c++) {
            float yb = (c == 0 ? 0.42f : 0.3f) + 0.07f * (float) Math.sin(u * 3.6f + t * 0.12f + c * 2) + 0.04f * (float) Math.sin(u * 9.5f - t * 0.2f + c) + 0.025f * (fbm(u * 7, t * 0.1f + c, 69) - 0.5f);
            float ch = (c == 0 ? 0.26f : 0.16f) * (0.8f + 0.4f * noise(u * 3, t * 0.1f + c * 5, 61));
            if (v > yb + 0.004f || v < yb - ch) continue;
            float k = (yb - v) / ch;
            float rays = 0.3f + 0.7f * (float) Math.pow(fbm(u * 38 + 4 * fbm(u * 3, t * 0.05f + c, 62), t * 0.25f + c * 3, 68), 1.6f) * 1.5f;
            float edge = k < 0.06f ? 1.25f : 1;
            float fold = 1 + 1.6f * Math.abs((float) Math.cos(u * 3.6f + t * 0.12f + c * 2)) * 0;
            val = Math.max(val, (float) Math.pow(1 - k, 1.6f) * rays * edge * fold * (c == 0 ? 1 : 0.6f));
        }
        return val;
    }

    private float ridge(float u) { return 0.6f - 0.07f * (float) Math.exp(-Math.pow((u - 0.35f) / 0.16f, 2)) - 0.05f * (float) Math.exp(-Math.pow((u - 0.72f) / 0.1f, 2)) - 0.015f * fbm(u * 14, 0, 63); }

    private void aurora() {
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                float rg = ridge(u), lake = 0.7f;
                if (v < rg) {
                    out = 0.02f + 0.1f * v;
                    float hs = hash(x, y, 64);
                    if (hs > 0.991f) out = 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.sin(t * 2.5f + hs * 90));
                    out = Math.max(out, aur(u, v) * 0.98f);
                } else if (v < lake) {
                    out = 0.03f;
                    if (v - rg < 0.02f && fbm(u * 40, v * 40, 65) > 0.55f && v < 0.56f) out = 0.4f;   // snow on the summits
                } else {
                    float mv = lake - (v - lake) * 1.6f + 0.004f * (float) Math.sin(v * 400 + t * 2);
                    float mu = u + 0.006f * (float) Math.sin(v * 160 - t * 1.5f);
                    out = mv < ridge(mu) ? Math.max(0.02f, aur(mu, mv) * 0.55f) : 0.02f;
                    if (Math.abs((float) Math.sin(v * 520 + noise(u * 8, t, 66) * 3)) < 0.12f) out *= 0.4f;
                }
                // shoreline spruce, and their reflections
                for (int k = 0; k < 9; k++) {
                    float cx = k < 4 ? 0.02f + k * 0.07f : 0.66f + (k - 4) * 0.075f;
                    float hh = 0.08f + 0.07f * hash(k, 0, 67);
                    if (spruce(u, v, cx, lake, hh) >= 0) out = 0.0f;
                    if (spruce(u, lake - (v - lake), cx, lake, hh) >= 0 && v > lake) out = 0.0f;
                }
                b[i] = cl(out);
            }
    }

    // ---------------------------------------------------------------- 5 night train, out of the window
    private void train() {
        float run = t;
        float bob = (float) Math.sin(t * 9) > 0.93f ? 0.004f : 0;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                float wx = Math.max(Math.max(0.1f - u, u - 0.9f), 0), wy = Math.max(Math.max(0.1f - v, v - 0.66f), 0);
                float cr = 0.05f;
                float ex = Math.max(Math.abs(u - 0.5f) - (0.4f - cr), 0), ey = Math.max(Math.abs(v - 0.38f) - (0.28f - cr), 0);
                boolean win = (float) Math.hypot(ex, ey) < cr;
                if (win) {
                    float vv = v + bob;
                    out = 0.12f + 0.12f * vv;
                    float md = (float) Math.hypot(u - 0.27f, vv - 0.2f);
                    out += 0.3f * (float) Math.exp(-md * md / 0.006f);
                    if (md < 0.035f) out = 0.95f;
                    float far = 0.47f - 0.1f * fbm((u + run * 0.006f) * 3, 1, 71) - 0.06f * Math.abs((float) Math.sin((u + run * 0.006f) * 7));
                    if (vv > far) out = 0.3f + (vv < far + 0.015f && fbm((u + run * 0.006f) * 30, vv * 30, 72) > 0.5f ? 0.35f : 0);
                    float mid = 0.53f - 0.05f * fbm((u + run * 0.03f) * 4, 2, 73);
                    if (vv > mid) out = 0.14f;
                    float hx = ((u + run * 0.03f) % 0.9f + 0.9f) % 0.9f;
                    if (vv > mid - 0.025f && vv < mid + 0.005f && Math.abs(hx - 0.5f) < 0.025f) out = vv < mid - 0.012f + Math.abs(hx - 0.5f) * 0.5f ? 0.14f : (Math.abs(hx - 0.5f) < 0.008f && vv > mid - 0.01f ? 0.98f : 0.1f);
                    if (vv > 0.6f) out = 0.05f;
                    float px = ((u + run * 0.18f) % 0.45f + 0.45f) % 0.45f;
                    if (px < 0.006f && vv > 0.2f) out = 0.02f;
                    if (px < 0.035f && Math.abs(vv - 0.23f) < 0.003f) out = 0.02f;
                    float q = px / 0.45f, sag = 0.235f + 0.05f * 4 * q * (1 - q);
                    if (Math.abs(vv - sag) < 0.0025f || Math.abs(vv - sag - 0.03f) < 0.0025f) out = 0.02f;
                    out += 0.06f * (float) Math.exp(-((u - 0.78f) * (u - 0.78f) + (v - 0.55f) * (v - 0.55f)) / 0.01f);    // the lamp, faint in the glass
                } else {
                    out = 0.3f + 0.08f * fbm(u * 4, v * 30, 74);
                    float rim = (float) Math.hypot(ex, ey) - cr;
                    if (rim < 0.012f) out = 0.55f;
                    if (rim < 0.004f) out = 0.08f;
                    float lg = (float) Math.hypot(u - 0.9f, v - 0.72f);
                    out += 0.55f * (float) Math.exp(-lg * lg / 0.02f);
                }
                // the table, a cup and a book
                if (v > 0.76f) out = v < 0.775f ? 0.85f : v < 0.81f ? 0.45f + 0.08f * fbm(u * 60, v * 5, 75) : 0.1f;
                if (u > 0.22f && u < 0.29f && v > 0.7f && v < 0.765f) out = 0.88f - 0.4f * Math.abs(u - 0.245f) / 0.05f;
                if (u > 0.19f && u < 0.32f && v > 0.758f && v < 0.768f) out = 0.75f;
                float cx2 = (u - 0.3f) / 0.016f, cy2 = (v - 0.725f) / 0.018f, cc = cx2 * cx2 + cy2 * cy2;
                if (cc < 1 && cc > 0.35f && u > 0.29f) out = 0.75f;
                if (u > 0.45f && u < 0.68f && v > 0.735f && v < 0.765f) out = v < 0.742f ? 0.9f : Math.abs((float) Math.sin(v * 900)) < 0.4f ? 0.95f : 0.6f;
                if (u > 0.45f && u < 0.68f && v > 0.758f && v < 0.765f) out = 0.2f;
                // the reading lamp
                if (Math.abs(u - 0.9f) < 0.004f && v > 0.62f && v < 0.76f) out = 0.1f;
                float sh = (v - 0.6f) / 0.06f;
                if (sh > 0 && sh < 1 && Math.abs(u - 0.9f) < 0.02f + 0.02f * sh) out = sh > 0.85f ? 1 : 0.25f;
                b[i] = cl(out);
            }
    }

    // ================================================================ round two

    /** Distance to the nearest edge between cells: small along cracks. */
    static float cracks(float x, float y, int sd) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y);
        float d1 = 9, d2 = 9;
        for (int j = -1; j <= 1; j++)
            for (int k = -1; k <= 1; k++) {
                float px = xi + k + hash(xi + k, yi + j, sd), py = yi + j + hash(xi + k, yi + j, sd + 1);
                float d = (px - x) * (px - x) + (py - y) * (py - y);
                if (d < d1) { d2 = d1; d1 = d; } else if (d < d2) d2 = d;
            }
        return (float) (Math.sqrt(d2) - Math.sqrt(d1));
    }

    // ---------------------------------------------------------------- 0 the fire, close up
    private void fireClose() {
        float flick = 0.85f + 0.15f * noise(t * 3.3f, 0, 101);
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                // the back of the firebox, lit
                float gl = flick * (float) Math.exp(-((u - 0.5f) * (u - 0.5f) * 1.4f + (v - 0.62f) * (v - 0.62f)) / 0.12f);
                out = 0.02f + 0.3f * gl * fbm(u * 10, v * 10, 102);
                if (Math.abs((float) Math.sin(v * 48)) < 0.06f || Math.abs((float) Math.sin(u * 24 + ((int) (v * 15.3f) % 2) * 1.57f)) < 0.05f) out *= 0.4f;
                // flame: turbulent, rising, in bands
                float yb = 0.72f, y01 = (yb - v) / 0.66f;
                if (y01 > -0.05f) {
                    float warp = fbm(u * 3 + 11, v * 3 - t * 1.1f, 103);
                    float n = fbm(u * 6.5f + warp * 1.4f, v * 2.6f - t * 2.6f, 104);
                    float n2 = fbm(u * 15 + warp, v * 6 - t * 4.2f, 105);
                    float spread = 0.5f + 0.5f * fbm(u * 2.2f, t * 0.35f, 106);
                    float body = (float) Math.exp(-Math.pow((u - 0.5f) / (0.3f + 0.04f * (float) Math.sin(t * 0.7f)), 2));
                    float tongues = fbm(u * 11 + warp * 0.8f, v * 1.4f - t * 2.4f, 107);
                    float I = body * (0.7f + 0.5f * spread) * (1.2f - 1.0f * y01) - (tongues - 0.42f) * (1.1f + 2.2f * y01) - (n - 0.45f) * 0.5f - (n2 - 0.5f) * 0.25f;
                    I = Math.min(I, body * body * 2.4f) * flick;
                    float f = I > 1.05f ? 1 : I > 0.85f ? 0.88f : I > 0.62f ? 0.7f : I > 0.42f ? 0.5f : I > 0.26f ? 0.3f : 0;
                    out = Math.max(out, f);
                }
                // the logs: charred, cracked, glowing in the cracks
                float d1 = seg(u, v, 0.08f, 0.83f, 0.78f, 0.74f), d2 = seg(u, v, 0.25f, 0.76f, 0.95f, 0.84f), d3 = seg(u, v, 0.1f, 0.92f, 0.9f, 0.9f);
                float[] ds = {d1, d2, d3};
                float[] rs = {0.045f, 0.045f, 0.05f};
                float[][] lg = {{0.08f, 0.83f, 0.78f, 0.74f}, {0.25f, 0.76f, 0.95f, 0.84f}, {0.1f, 0.92f, 0.9f, 0.9f}};
                for (int k = 0; k < 3; k++) {
                    if (ds[k] < rs[k]) {
                        float a = ds[k] / rs[k];
                        float[] q = lg[k];
                        boolean above = (q[2] - q[0]) * (v - q[1]) - (q[3] - q[1]) * (u - q[0]) < 0;
                        float along = (u - q[0]) / (q[2] - q[0]);
                        float bark = Math.abs((float) Math.sin(along * 60 + a * 2 + k)) < 0.3f ? 0.06f : 0.16f;
                        out = bark + (above ? 0.18f * (1 - a) * flick : 0);
                        float cr = cracks(along * 14 + k * 5, a * 3 + (above ? 0 : 7), 110 + k);
                        float hot = 0.5f + 0.5f * noise(along * 6 + k, t * 0.8f, 113 + k);
                        if (above && cr < 0.06f && hot > 0.4f) out = cr < 0.03f ? 0.95f * hot * flick : 0.5f * hot;
                        if (above && a > 0.78f) out = 0.82f * flick * (0.7f + 0.3f * hot);       // the glowing top edge
                        if (!above && a > 0.88f) out = 0.02f;
                    }
                }
                // the coal bed
                if (v > 0.945f) {
                    float c = cracks(u * 16, v * 16 + t * 0.05f, 120);
                    float hot = noise(u * 9, t * 0.9f, 121);
                    out = c < 0.06f ? 0.9f * hot * flick : 0.06f + 0.3f * hot * (1 - c * 2);
                }
                b[i] = cl(out);
            }
        for (int k = 0; k < 70; k++) {
            float[] p = parts[k];
            p[4] += 0.02f + 0.02f * p[2];
            if (p[4] > 1) { p[0] = 0.25f + r.nextFloat() * 0.5f; p[1] = 0.7f; p[4] = 0; p[2] = r.nextFloat(); }
            p[1] -= 0.008f + 0.014f * p[2];
            p[0] += 0.006f * (float) Math.sin(t * 3 + p[3]) + 0.003f * (noise(p[0] * 5, p[1] * 5 - t, 122) - 0.5f);
            if (p[4] < 0.9f) dot(p[0], p[1], 0.004f + 0.003f * (1 - p[4]), 1);
        }
    }

    private float sstep(float e0, float e1, float x) { return step(e0, e1, x); }

    private float range(float u, float[][] peaks) {
        float h = 0;
        for (float[] pk : peaks) h = Math.max(h, pk[1] * (float) Math.exp(-Math.pow((u - pk[0]) / pk[2], 2)));
        return h;
    }


    // ---------------------------------------------------------------- 6 the library: rain on leaded glass, a candle, books
    private void library() {
        float flick = 0.85f + 0.15f * noise(t * 4, 0, 161);
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                float ld = (float) Math.hypot(u - 0.66f, (v - 0.66f) * 1.2f);
                float L = flick * (0.25f + (float) Math.exp(-ld * ld / 0.1f));
                // stone wall
                float bh = 0.06f; int row = (int) (v / bh); float off = (row % 2) * 0.07f;
                boolean joint = ((u + off) % 0.14f) < 0.006f || v % bh < 0.005f;
                out = (joint ? 0.1f : 0.3f + 0.12f * hash((int) ((u + off) / 0.14f), row, 162) + 0.08f * (fbm(u * 30, v * 30, 169) - 0.5f)) * (0.4f + 1.3f * L);
                // the arched window: diamond leading, rain running, night outside
                float wx = (u - 0.3f) / 0.16f, top = 0.08f + 0.12f * (1 - (float) Math.sqrt(Math.max(0, 1 - wx * wx)));
                boolean win = Math.abs(wx) < 1 && v > top && v < 0.55f;
                if (win) {
                    out = 0.5f + 0.2f * fbm(u * 4, v * 4 + t * 0.05f, 163);
                    int col = (int) (u * 90);
                    float fall = ((v * 2 + hash(col, 0, 164) - t * 1.1f) % 1 + 1) % 1;
                    if (fall < 0.06f) out += 0.25f;
                    float a1 = (u - 0.3f) * 18 + v * 12, a2 = (u - 0.3f) * 18 - v * 12;
                    if (Math.abs(a1 - Math.round(a1)) < 0.07f || Math.abs(a2 - Math.round(a2)) < 0.07f) out = 0.06f;
                }
                if (!win && Math.abs(wx) < 1.15f && v > top - 0.02f && v < 0.58f) out = 0.08f + 0.25f * (wx < 0 ? 0.3f : 0.1f);
                // the sill under it
                if (Math.abs(wx) < 1.2f && v >= 0.55f && v < 0.58f) out = 0.45f + (v < 0.56f ? 0.3f : 0);
                // shelves of books on the right
                if (u > 0.55f && v < 0.6f) {
                    float sh = v % 0.12f;
                    if (sh > 0.105f) out = 0.4f * (0.4f + 1.2f * L);
                    else {
                        int bk = (int) (u * 70);
                        float hgt = 0.06f + 0.035f * hash(bk, (int) (v / 0.12f), 165);
                        if (sh > 0.105f - hgt) {
                            float tone = 0.2f + 0.4f * hash(bk, (int) (v / 0.12f), 166);
                            out = tone * (0.5f + 1.3f * L);
                            if (((u * 70) % 1) < 0.12f) out *= 0.3f;
                            if (Math.abs(sh - (0.105f - hgt * 0.7f)) < 0.003f) out += 0.25f * (0.5f + L);
                        } else out = 0.03f;
                    }
                }
                // the desk, an open book, a quill and the candle
                if (v > 0.72f) out = v < 0.735f ? 0.55f * (0.5f + L) : (0.12f + 0.08f * fbm(u * 50, v * 5, 167)) * (0.5f + 1.5f * L);
                float bx = u - 0.5f, by = v - 0.71f;
                if (Math.abs(bx) < 0.13f && by > -0.03f + Math.abs(bx) * 0.12f && by < 0.02f) {
                    out = 0.88f * (0.6f + 0.5f * L);
                    if (Math.abs(bx) < 0.006f) out = 0.4f;
                    float ln = (by + 0.02f) * 220;
                    if (Math.abs(bx) > 0.02f && Math.abs(bx) < 0.115f && Math.abs(ln - Math.round(ln)) < 0.15f && hash((int) (u * 40), Math.round(ln), 168) > 0.15f && by < 0.0f) out = 0.45f;
                }
                if (seg(u, v, 0.57f, 0.705f, 0.64f, 0.6f) < 0.004f) out = 0.2f;
                if (seg(u, v, 0.62f, 0.63f, 0.66f, 0.58f) < 0.012f * cl((u - 0.6f) / 0.05f)) out = 0.85f;     // the feather
                if (Math.abs(u - 0.74f) < 0.014f && v > 0.62f && v < 0.72f) out = 0.9f - 0.4f * Math.abs(u - 0.74f) / 0.014f;
                float fx = (u - 0.74f - 0.003f * (float) Math.sin(t * 6)) / 0.009f, fy = (v - 0.598f) / 0.02f;
                if (fx * fx + fy * fy * (fy < 0 ? 0.55f : 1.3f) < 1) out = 1;
                out += 0.35f * flick * (float) Math.exp(-((u - 0.74f) * (u - 0.74f) + (v - 0.6f) * (v - 0.6f)) / 0.0025f);
                // a beam of window light across the floor, dust in it
                if (v > 0.58f && v < 0.72f && Math.abs(u - (0.3f + (v - 0.58f) * 0.8f)) < 0.12f) out += 0.05f;
                b[i] = cl(out);
            }
        for (int k = 0; k < 25; k++) {
            float[] p = parts[k];
            p[1] += 0.0015f; p[0] += 0.001f * (float) Math.sin(t + p[3]);
            if (p[1] > 0.72f) { p[1] = 0.2f; p[0] = 0.2f + r.nextFloat() * 0.6f; }
            dot(p[0], p[1], 0.003f, 0.85f);
        }
    }

    // ================================================================ round three

    // ---------------------------------------------------------------- 2 a beach at dusk
    private void beach() {
        float hz = 0.4f;
        float swash = 0.5f + 0.5f * (float) Math.sin(t * 0.55f);               // the sheet of foam runs up and back
        float edgeBase = 0.69f + 0.075f * swash;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                float sd = (float) Math.hypot(u - 0.64f, v - 0.335f);
                out = 0.55f + 0.3f * v / hz + 0.3f * (float) Math.exp(-sd * sd / 0.006f);
                for (int c = 0; c < 4; c++) {
                    float cy = 0.07f + c * 0.075f + 0.01f * (float) Math.sin(u * 2.5f + c * 2);
                    out -= 0.14f * (float) Math.exp(-Math.pow((v - cy) / 0.012f, 2)) * sstep(0.3f, 0.7f, noise(u * 1.8f - t * 0.015f + c * 3, c, 201));
                }
                if (sd < 0.04f && v < hz) out = 1;
                float edge = edgeBase + 0.012f * (float) Math.sin(u * 7 + t * 0.4f) + 0.008f * (noise(u * 18, t * 0.3f, 202) - 0.5f);
                if (v > hz && v < edge) {
                    float d = (v - hz) / (0.72f - hz);
                    out = 0.62f - 0.3f * d;
                    float gl = Math.abs(u - 0.64f) / (0.02f + 0.16f * d);                // the sun's path on the water
                    if (gl < 1) {
                        float dash = noise(u * 60, v * 260 / (0.3f + d) + t * 0.8f, 203);
                        if (dash > 0.72f - 0.2f * (1 - gl)) out = 0.97f;
                        else out += 0.12f * (1 - gl);
                    }
                    for (int k = 0; k < 3; k++) {                                    // breakers rolling in
                        float ph = ((t * 0.045f + k / 3f) % 1f);
                        float cv = hz + (0.72f - hz) * (float) Math.pow(ph, 1.5f) + 0.006f * (float) Math.sin(u * 9 + k * 3);
                        float th = 0.003f + 0.016f * ph;
                        if (v > cv - th * 2.2f && v < cv) out -= 0.12f * (1 - (cv - v) / (th * 2.2f));   // the darker face
                        if (Math.abs(v - cv) < th * 0.35f && noise(u * 25 + k * 9, t * 0.5f, 209) > 0.3f) out = 0.97f;   // the breaking crest
                        if (v > cv && v < cv + th * 2.5f && cracks(u * 40 / (0.3f + ph), v * 90 / (0.3f + ph), 204 + k) > 0.08f) out = Math.max(out, 0.85f - 0.4f * (v - cv) / (th * 2.5f));
                    }
                }
                if (v >= edge) {
                    float high = 0.775f;
                    if (v < high) {                                                   // wet sand, the sky in it
                        out = 0.52f + 0.2f * (1 - (v - edge) / (high - edge + 0.001f));
                        if (Math.abs(u - 0.64f) < 0.05f) out += 0.25f;
                    } else {
                        out = 0.78f - 0.1f * (v - high) * 3 + 0.05f * (hash(x / 2, y / 2, 205) - 0.5f);
                        out -= 0.06f * sstep(0.4f, 0.7f, noise(u * 5 + v * 9, v * 30, 206));  // ripples in the sand
                    }
                    if (v < edge + 0.012f) {                                          // the lacy edge of the foam
                        float lace = cracks(u * 55, v * 120, 207);
                        out = lace > 0.07f ? 0.97f : 0.6f;
                    }
                }
                // driftwood
                float dw = seg(u, v, 0.06f, 0.9f, 0.4f, 0.86f);
                if (dw < 0.022f) out = 0.18f + 0.35f * cl((0.022f - dw) / 0.022f) * (v < 0.88f - u * 0.12f ? 1 : 0.3f) + (Math.abs((float) Math.sin(u * 160)) < 0.15f ? -0.08f : 0);
                if (seg(u, v, 0.33f, 0.865f, 0.38f, 0.8f) < 0.006f) out = 0.2f;
                b[i] = cl(out);
            }
        for (int k = 0; k < 12; k++) {                                              // gulls, far off
            float gx = ((0.1f + k * 0.37f + t * 0.01f * (1 + k % 3)) % 1.2f) - 0.1f, gy = 0.18f + 0.06f * hash(k, 0, 208) + 0.01f * (float) Math.sin(t + k);
            if (k > 3) continue;
            float flap = (float) Math.sin(t * 5 + k) * 0.004f;
            for (int s2 = -1; s2 <= 1; s2 += 2)
                for (int q = 0; q < 6; q++) {
                    float px = gx + s2 * q * 0.003f, py = gy - flap * q / 6 - (q < 3 ? q : 6 - q) * 0.0012f;
                    int xx = (int) (px * N), yy = (int) (py * N);
                    if (xx >= 0 && yy >= 0 && xx < N && yy < N) b[yy * N + xx] = 0.15f;
                }
        }
    }

    // ---------------------------------------------------------------- 3 a river, side on, under the spruce
    private float above(float u, float v) {
        float out = 0.82f + 0.12f * v / 0.5f;
        float[][] far = {{0.1f, 0.17f, 0.12f}, {0.36f, 0.22f, 0.1f}, {0.62f, 0.18f, 0.09f}, {0.9f, 0.23f, 0.12f}};
        float r1 = 0.44f - range(u, far) - 0.006f * noise(u * 30, 0, 211);
        if (v > r1) {
            float sl = range(u + 0.003f, far) - range(u - 0.003f, far);
            out = 0.68f + (sl > 0 ? 0.1f : -0.08f);
            if (v < r1 + 0.04f + 0.015f * (float) Math.sin(u * 70)) out = sl > 0 ? 0.95f : 0.8f;
        }
        for (int k = -1; k < 34; k++) {
            float cx = k * 0.031f + 0.012f * hash(k, 0, 212);
            float hh = 0.07f + 0.13f * hash(k, 1, 212);
            float sp = spruce(u, v, cx, 0.525f, hh);
            if (sp >= 0) out = 0.16f + 0.1f * hash(k, 2, 212);
        }
        if (v > 0.515f) out = 0.55f + 0.1f * hash((int) (u * 160), 0, 213);   // the far bank's gravel
        return out;
    }

    private float[] bank;

    /** above(), worked out once per cell (it never moves); the reflection reads the nearest cell. */
    private float aboveAt(float u, float v) {
        int x = Math.max(0, Math.min(N - 1, (int) (u * N))), y = Math.max(0, Math.min(N - 1, (int) (v * N)));
        return bank[y * N + x];
    }

    private void stream() {
        float wl = 0.535f;
        if (bank == null) {
            bank = new float[N * N];
            for (int i = 0; i < N * N; i++) bank[i] = above((i % N + 0.5f) / N, (i / N + 0.5f) / N);
        }
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                if (v < wl) out = bank[i];
                else {
                    float dep = (v - wl) / 0.32f;
                    float wob = 0.004f * (float) Math.sin(v * 140 + noise(u * 4 - t * 0.9f, v * 20, 214) * 6) * (0.4f + dep);
                    float mv = wl - (v - wl) * 1.15f;
                    out = aboveAt(u + wob, Math.max(0, mv)) * (0.78f - 0.15f * dep);
                    float streak = noise(u * 3.5f - t * 0.75f, v * 55, 215);
                    out += 0.1f * sstep(0.58f, 0.8f, streak) - 0.05f * sstep(0.58f, 0.8f, noise(u * 2.5f - t * 0.6f, v * 35 + 9, 216));
                    float glint = noise(u * 30 - t * 2.4f, v * 120, 217);
                    if (glint > 0.9f && dep > 0.15f) out = 0.95f;
                    if (v < wl + 0.004f) out = 0.4f;
                }
                // the near bank: moss, and grass that leans in the breeze
                float bank = 0.86f + 0.025f * (float) Math.sin(u * 5 + 1) + 0.012f * noise(u * 20, 0, 218);
                if (v > bank) out = 0.22f + 0.1f * noise(u * 40, v * 40, 219) - 0.08f * (v - bank) * 4;
                if (v > 0.72f) for (int k = 0; k < 70; k++) {
                    float gx = k / 70f + 0.008f * hash(k, 0, 220), gh = 0.04f + 0.07f * hash(k, 1, 220);
                    float gb = 0.86f + 0.025f * (float) Math.sin(gx * 5 + 1) + 0.01f;
                    float lean = 0.02f * (float) Math.sin(t * 1.3f + k * 0.7f) + 0.015f;
                    float q = (gb - v) / gh;
                    if (q > 0 && q < 1 && Math.abs(u - gx - lean * q * q) < 0.0022f * (1 - q) + 0.0006f) out = 0.08f + 0.5f * q * hash(k, 2, 220);
                }
                b[i] = cl(out);
            }
        // boulders: the water heaps up against them and tumbles white past
        float[][] rocks = {{0.3f, 0.66f, 0.06f}, {0.66f, 0.74f, 0.08f}, {0.86f, 0.62f, 0.04f}};
        for (float[] rk : rocks) {
            int x0 = (int) ((rk[0] - rk[2] * 1.6f) * N), x1 = (int) ((rk[0] + rk[2] * 4.5f) * N), y0 = (int) ((rk[1] - rk[2]) * N), y1 = (int) ((rk[1] + rk[2] * 0.6f) * N);
            for (int y = Math.max(0, y0); y <= Math.min(N - 1, y1); y++)
                for (int x = Math.max(0, x0); x <= Math.min(N - 1, x1); x++) {
                    float u = (x + 0.5f) / N, v = (y + 0.5f) / N, ex = (u - rk[0]) / rk[2], ey = (v - rk[1]) / (rk[2] * 0.6f);
                    int i = y * N + x;
                    float waterline = rk[1] + rk[2] * 0.15f;
                    if (ex > 0.6f && ex < 4.5f && Math.abs(v - waterline) < rk[2] * 0.25f * (1 - ex / 5)) {
                        float f = noise(u * 70 - t * 4, v * 40, 221);
                        if (f > 0.42f + ex * 0.06f) b[i] = 0.96f;
                    }
                    if (ex > -1.45f && ex < -0.6f && Math.abs(v - waterline) < rk[2] * 0.12f) b[i] = 0.95f;   // the pillow upstream
                    if (ex * ex + ey * ey < 1 && v < waterline) {
                        float lit = cl(-ex * 0.45f - ey * 0.8f);
                        b[i] = 0.1f + 0.55f * lit + 0.06f * (noise(u * 60, v * 60, 222) - 0.5f);
                        if (ex * ex + ey * ey > 0.82f && ey < 0) b[i] = 0.85f;                              // a lit rim
                    }
                }
        }
    }
}
