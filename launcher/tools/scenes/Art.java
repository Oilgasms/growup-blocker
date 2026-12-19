import java.util.Random;

/** The sound scenes as a brightness field (1 = paper-white light, 0 = ink). Pure Java, so it ports as is. */
final class Art {
    final int N, kind;
    final float[] b;
    float t;
    private final Random r = new Random(3);
    private final float[] heat, cool;
    private final float[][] parts;

    Art(int kind, int n) {
        this.kind = kind;
        N = n;
        b = new float[N * N];
        heat = new float[N * N];
        cool = new float[N * N];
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
            case 6: library(); break;
            case 7: fireplace(); break;
            case 8: ocean(); break;
            case 9: snow(); break;
            default: fan();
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

    // ---------------------------------------------------------------- 0 fireplace
    private float archTop(float u) {
        float q = (u - 0.5f) / 0.29f;
        return 0.33f + 0.11f * (1 - (float) Math.sqrt(Math.max(0, 1 - q * q)));
    }

    private boolean opening(float u, float v) { return u > 0.21f && u < 0.79f && v > archTop(u) && v < 0.862f; }

    private void burn() {
        for (int x = 0; x < N; x++) {
            float u = (x + 0.5f) / N;
            float tongue = noise(u * 9, t * 1.7f, 7);
            float body = (float) Math.exp(-Math.pow((u - 0.5f) / 0.17f, 2));
            float s = cl(body * (0.55f + 1.0f * tongue) * (0.85f + 0.3f * r.nextFloat()));
            int y0 = (int) (0.80f * N);
            for (int y = y0; y < (int) (0.84f * N); y++) heat[y * N + x] = Math.max(heat[y * N + x] * 0.5f, s);
        }
        float sway = 0.8f * (float) Math.sin(t * 0.9f) + 0.6f * (noise(t * 0.7f, 0, 9) - 0.5f);
        for (int y = 0; y < (int) (0.80f * N); y++)
            for (int x = 0; x < N; x++) {
                float wob = sway * (1 - y / (float) N) + (r.nextFloat() - 0.5f) * 2.4f;
                int sx = Math.max(0, Math.min(N - 1, Math.round(x + wob)));
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N;
                float c = 0.004f + r.nextFloat() * 0.017f + 0.03f * Math.abs(u - 0.5f);
                heat[y * N + x] = opening(u, v) ? cl(heat[(y + 1) * N + sx] - c) : 0;
            }
    }

    /** Tongues of flame: a few bodies, licked away at the edges by rising noise, printed in three bands. */
    private float flame(float u, float v) {
        float best = 0;
        float[][] tongues = {{0.5f, 0.40f, 0}, {0.42f, 0.30f, 1.7f}, {0.585f, 0.33f, 3.1f}, {0.35f, 0.18f, 4.2f}, {0.655f, 0.2f, 5.3f}};
        for (float[] tg : tongues) {
            float hgt = tg[1] * (0.85f + 0.3f * noise(t * 1.3f + tg[2], 2, 21));
            float y = (0.79f - v) / hgt;
            if (y < -0.1f || y > 1.05f) continue;
            float sway = 0.035f * (float) Math.sin(t * 2.3f + tg[2]) + 0.03f * (noise(t * 1.1f, tg[2], 22) - 0.5f);
            float w = 0.075f * (float) Math.pow(Math.max(0, 1 - y), 0.55f) * (tg[1] / 0.4f + 0.3f);
            float off = u - tg[0] - sway * y * y;
            float core = 1 - Math.abs(off) / Math.max(w, 0.001f);
            float n = fbm(u * 9 + tg[2], v * 6 + t * 2.2f, 23);
            float I = core * (1.25f - y) - (n - 0.35f) * 1.1f * (float) Math.sqrt(Math.max(0, y + 0.1f));
            best = Math.max(best, I);
        }
        return best > 0.62f ? 1 : best > 0.36f ? 0.82f : best > 0.2f ? 0.52f : 0;
    }

    private void fireplace() {
        float flick = 0.82f + 0.18f * noise(t * 3.1f, 1, 4) + 0.05f * (r.nextFloat() - 0.5f);
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N;
                float dx = u - 0.5f, dy = (v - 0.70f) * 1.15f;
                float L = flick * (0.18f + (float) Math.exp(-(dx * dx + dy * dy) / 0.16f));
                float out;
                // brick wall
                float bh = 0.042f, bw = 0.105f;
                int row = (int) (v / bh);
                float off = (row % 2) * bw * 0.5f, bx = (u + off) % bw, by = v % bh;
                int col = (int) ((u + off) / bw);
                float tone = 0.34f + 0.16f * hash(col, row, 2) + 0.12f * (fbm(u * 40, v * 40, 5) - 0.5f);
                boolean mortar = bx < 0.007f || by < 0.0065f;
                out = (mortar ? 0.12f : tone) * (0.28f + 1.05f * L);
                // stone surround around the arch
                float at = archTop(u);
                boolean inBand = u > 0.165f && u < 0.835f && v > at - 0.05f && v < 0.862f && !(u > 0.21f && u < 0.79f && v > at);
                if (inBand) {
                    float ang = (float) Math.atan2(v - 0.47f, u - 0.5f);
                    float joint = Math.abs((float) Math.sin(ang * 9));
                    boolean side = v > 0.47f;
                    float j = side ? Math.abs((float) Math.sin(v * 70)) : joint;
                    out = (j < 0.12f ? 0.15f : 0.62f + 0.12f * (fbm(u * 25, v * 25, 6) - 0.5f)) * (0.35f + 0.85f * L);
                }
                // mantel
                if (u > 0.06f && u < 0.94f && v > 0.175f && v < 0.222f) {
                    out = v < 0.183f ? 0.92f : (0.5f + 0.15f * (fbm(u * 60, v * 8, 11) - 0.5f)) * (0.55f + 0.6f * L);
                    if (v > 0.214f) out = 0.08f;
                }
                if (u > 0.08f && u < 0.92f && v >= 0.222f && v < 0.238f) out *= 0.25f;      // its shadow
                // the picture over the mantel: mountains in a frame
                if (u > 0.38f && u < 0.62f && v > 0.035f && v < 0.165f) {
                    boolean frame = u < 0.392f || u > 0.608f || v < 0.047f || v > 0.153f;
                    if (frame) out = 0.1f;
                    else {
                        float ridge = 0.13f - 0.05f * Math.abs((float) Math.sin((u - 0.38f) * 18)) - 0.02f * noise(u * 40, 0, 3);
                        out = v > ridge ? 0.22f + (v > 0.135f ? 0.2f : 0) : 0.82f - 0.3f * (v - 0.047f) / 0.1f;
                        if (v > ridge && v < ridge + 0.008f && ridge < 0.1f) out = 0.9f;       // snow on the peaks
                    }
                    out *= 0.6f + 0.5f * L;
                }
                // candles
                for (float cx : new float[]{0.16f, 0.84f}) {
                    if (Math.abs(u - cx) < 0.011f && v > 0.105f && v < 0.175f) out = 0.88f - 0.25f * Math.abs(u - cx) / 0.011f;
                    if (Math.abs(u - cx) < 0.022f && v > 0.168f && v < 0.176f) out = 0.25f;
                    float sw = 0.004f * (float) Math.sin(t * 5 + cx * 30);
                    float fx = (u - cx - sw) / 0.0075f, fy = (v - 0.088f) / 0.017f;
                    if (fx * fx + fy * fy * (fy < 0 ? 0.6f : 1.4f) < 1) out = 1;
                    float hd = (u - cx) * (u - cx) + (v - 0.09f) * (v - 0.09f);
                    out = Math.max(out, out + 0.5f * (float) Math.exp(-hd / 0.0016f) * flick);
                }
                // inside the firebox
                if (opening(u, v)) {
                    float soot = fbm(u * 12, v * 12, 8);
                    out = 0.03f + 0.42f * L * soot + (Math.abs((float) Math.sin(v * 160)) < 0.08f ? 0 : 0.04f * L);
                    float fl = flame(u, v);
                    out = Math.max(out, fl);
                }
                // logs
                float d1 = seg(u, v, 0.29f, 0.785f, 0.71f, 0.772f), d2 = seg(u, v, 0.32f, 0.828f, 0.70f, 0.806f);
                for (int k = 0; k < 2; k++) {
                    float dd = k == 0 ? d1 : d2, rad = k == 0 ? 0.027f : 0.031f;
                    if (dd < rad) {
                        float along = k == 0 ? u : u * 0.98f, acr = dd / rad;
                        float bark = 0.05f + 0.1f * (Math.abs((float) Math.sin(along * 220 + acr * 3)) < 0.25f ? 1 : 0);
                        float rim = (1 - acr) < 0.25f && v < (k == 0 ? 0.775f : 0.815f) ? 0.55f * L : 0;
                        float crack = fbm(along * 30 + k * 7, acr * 4 + t * 0.25f, 12 + k);
                        float ember = crack > 0.6f ? cl((crack - 0.6f) * 6) * (0.7f + 0.3f * flick) : 0;
                        out = Math.max(bark + rim, ember);
                    }
                }
                // log end, rings
                float ex = (u - 0.70f) / 0.026f, ey = (v - 0.806f) / 0.031f;
                if (ex * ex + ey * ey < 1) {
                    float rr = (float) Math.sqrt(ex * ex + ey * ey);
                    out = Math.abs((float) Math.sin(rr * 14)) < 0.3f ? 0.18f : 0.5f * (0.4f + 0.8f * L);
                }
                // ember bed
                if (u > 0.26f && u < 0.74f && v > 0.838f && v < 0.862f) {
                    float e = noise(u * 70, v * 70 + t * 0.6f, 14);
                    out = e > 0.62f ? 0.95f * flick : e > 0.5f ? 0.45f : 0.08f;
                }
                // andirons
                for (float ax : new float[]{0.3f, 0.7f}) {
                    if (Math.abs(u - ax) < 0.007f && v > 0.775f && v < 0.862f) out = 0.02f;
                    float bx2 = (u - ax) / 0.013f, by2 = (v - 0.772f) / 0.013f;
                    if (bx2 * bx2 + by2 * by2 < 1) out = bx2 < -0.2f && by2 < -0.2f ? 0.7f * L + 0.1f : 0.03f;
                }
                if (u > 0.27f && u < 0.73f && v > 0.851f && v < 0.857f) out = 0.02f;
                // hearth slab and floor
                if (v >= 0.862f && v < 0.905f && u > 0.11f && u < 0.89f)
                    out = v < 0.868f ? 0.85f * (0.4f + 0.7f * L) : (0.5f + 0.12f * (fbm(u * 30, v * 30, 15) - 0.5f)) * (0.35f + 0.9f * L);
                if (v >= 0.905f) {
                    float plank = Math.abs((float) Math.sin((u - 0.5f) / (v - 0.6f) * 9)) < 0.06f ? 0.05f : 0.2f + 0.1f * fbm(u * 80, v * 6, 16);
                    out = plank * (0.4f + 1.4f * L);
                }
                b[i] = cl(out);
            }
        // sparks
        for (int k = 0; k < 40; k++) {
            float[] p = parts[k];
            p[4] += 0.035f + 0.02f * p[2];
            if (p[4] > 1 || p[1] < 0.3f) { p[0] = 0.42f + r.nextFloat() * 0.16f; p[1] = 0.75f; p[4] = r.nextFloat() * 0.3f; p[2] = r.nextFloat(); }
            p[1] -= 0.012f + 0.01f * p[2];
            p[0] += 0.004f * (float) Math.sin(t * 4 + p[3]);
            if (opening(p[0], p[1]) && p[4] < 0.85f) dot(p[0], p[1], 0.006f, 1);
        }
    }

    // ---------------------------------------------------------------- 1 rain on the window, at night
    private float[] wet;
    private float[][] beads;

    private float outside(float u, float v) {
        float sky = 0.1f + 0.14f * v;
        float ridge = 0.5f + 0.06f * fbm(u * 3, 1, 31) + 0.03f * (float) Math.sin(u * 20);
        if (v > ridge) sky = 0.05f + 0.04f * fbm(u * 20, v * 20, 32);
        float[][] lamps = {{0.18f, 0.55f, 0.05f}, {0.36f, 0.6f, 0.035f}, {0.62f, 0.52f, 0.06f}, {0.8f, 0.58f, 0.04f}, {0.7f, 0.63f, 0.025f}, {0.27f, 0.5f, 0.02f}};
        for (float[] l : lamps) {
            float d = (float) Math.hypot(u - l[0], v - l[1]) / l[2];
            if (d < 1) sky = Math.max(sky, 0.45f + 0.35f * d * d + (d > 0.85f ? 0.2f : 0));   // bokeh, brighter at the rim
        }
        int c = (int) (u * 90);
        float ph = hash(c, 0, 33);
        float fall = ((v * 1.6f + ph - t * 1.4f * (0.8f + ph)) % 1 + 1) % 1;
        if (fall < 0.05f) sky += 0.12f;
        return sky;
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
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                boolean glass = u > 0.07f && u < 0.93f && v > 0.06f && v < 0.8f;
                if (glass) {
                    out = outside(u, v) * 1.0f;
                    if (wet[i] > 0.05f) out = Math.max(out, 0.18f + 0.25f * wet[i] + outside(u + 0.01f, v) * 0.6f);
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
                for (int k = 0; k < 2; k++) {
                    float sv = (0.712f - v) / 0.2f;
                    if (sv > 0 && sv < 1) {
                        float path = 0.75f + k * 0.02f + 0.02f * sv * (float) Math.sin(sv * 9 - t * 2.2f + k * 2) + 0.01f * (noise(sv * 4 - t, k, 37) - 0.5f);
                        if (Math.abs(u - path) < 0.0035f + 0.003f * sv) out = mix(out, 0.85f, (1 - sv) * 0.8f);
                    }
                }
                // a plant
                if (v > 0.73f && v < 0.8f && Math.abs(u - 0.19f) < 0.035f - (0.8f - v) * 0.12f) out = 0.42f + (v < 0.74f ? 0.3f : 0);
                for (int k = 0; k < 7; k++) {
                    float a0 = -2.6f + k * 0.37f + 0.04f * (float) Math.sin(t * 0.6f + k);
                    float lx = 0.19f + (float) Math.cos(a0) * 0.09f, ly = 0.73f + (float) Math.sin(a0) * 0.12f;
                    if (seg(u, v, 0.19f, 0.73f, lx, ly) < 0.007f * (1 - 0.6f * cl((float) Math.hypot(u - 0.19f, v - 0.73f) / 0.13f))) out = 0.04f;
                }
                b[i] = cl(out);
            }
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

    // ---------------------------------------------------------------- 2 ocean under the moon
    private float sea(float u, float v) {
        float z = 1 / (v - 0.44f + 0.015f);
        float w = (float) Math.sin(u * z * 1.6f + v * z * 0.9f * 0 + t * 0.9f + fbm(u * 6, v * z * 0.2f + t * 0.1f, 41) * 5)
                + 0.6f * (float) Math.sin(z * 2.7f - t * 1.3f + u * 4);
        return w;
    }

    private void ocean() {
        float shore = 0.83f + 0.035f * (float) Math.sin(t * 0.45f), brk = 0.6f + ((t * 0.018f) % 0.2f);
        float beam = t * 0.9f % 6.283f;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                float md = (float) Math.hypot(u - 0.66f, v - 0.17f);
                if (v < 0.44f) {
                    out = 0.06f + 0.24f * v / 0.44f;
                    float cloud = fbm(u * 2.5f - t * 0.012f, v * 9, 42);
                    if (cloud > 0.56f) out = 0.2f + 0.35f * cl((cloud - 0.56f) * 6) * (0.6f + 0.8f * (float) Math.exp(-md * md / 0.04f));
                    else if (hash(x, y, 43) > 0.993f) out = 0.8f + 0.2f * (float) Math.sin(t * 3 + x);
                    out += 0.4f * (float) Math.exp(-md * md / 0.01f);
                    if (md < 0.05f) out = 0.92f - 0.25f * (fbm(u * 50, v * 50, 44) > 0.55f ? 1 : 0) * (md < 0.04f ? 1 : 0);
                    // a far lighthouse and its sweeping beam
                    float lx = u - 0.1f, ly = v - 0.405f;
                    if (Math.abs(lx) < 0.006f && v > 0.38f && v < 0.44f) out = 0.04f;
                    if (Math.abs(lx) < 0.006f && Math.abs(ly + 0.03f) < 0.005f) out = (float) Math.cos(beam) > 0 ? 1 : 0.3f;
                    float ba = (float) Math.atan2(ly + 0.03f, lx), dir = (float) Math.cos(beam) > 0 ? 0f : 3.14159f;
                    float da = Math.abs(((ba - dir + 9.42f) % 6.283f) - 3.1416f);
                    if (v < 0.4f && da < 0.07f * (float) Math.abs(Math.sin(beam))) out += 0.18f;
                } else if (v < shore) {
                    float w = sea(u, v), dep = (v - 0.44f) / 0.4f;
                    out = 0.1f + 0.12f * dep + (w > 1.1f ? 0.18f : 0);
                    float spread = 0.03f + 0.25f * dep;
                    float glit = Math.abs(u - 0.66f) / spread;
                    if (glit < 1 && w > 0.6f + glit * 0.9f) out = 0.95f;
                    else if (glit < 1.3f) out += 0.12f * (1 - glit / 1.3f);
                    float bd = Math.abs(v - brk - 0.01f * (float) Math.sin(u * 20 + t));
                    if (bd < 0.012f && fbm(u * 40, v * 80 - t, 45) > 0.5f) out = 0.8f;
                    if (v > shore - 0.025f && fbm(u * 40 + t * 0.2f, v * 70, 46) > 0.5f + (shore - v) * 8) out = 0.92f;
                    if (u < 0.12f && v < 0.44f + 0.02f * (0.12f - u) / 0.12f + 0.01f) out = 0.03f;
                } else {
                    float wetsand = cl((shore + 0.05f - v) / 0.05f);
                    out = 0.5f + 0.1f * (hash(x, y, 47) - 0.5f) - 0.28f * wetsand;
                    if (wetsand > 0 && Math.abs(u - 0.66f) < 0.06f) out += 0.25f * wetsand;
                    if (v < shore + 0.008f) out = 0.95f;
                }
                b[i] = cl(out);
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

    private void snow() {
        float wind = 1 + 0.7f * (float) Math.sin(t * 0.35f);
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N;
                float out = 0.3f + 0.18f * v + 0.1f * (fbm(u * 3 - t * 0.15f * wind, v * 3, 51) - 0.5f);
                float hill = 0.55f + 0.05f * (float) Math.sin(u * 5 + 1) + 0.03f * fbm(u * 8, 0, 52);
                if (v > hill) out = 0.62f;
                float[][] layers = {{0.66f, 0.1f, 0.55f, 0.07f}, {0.74f, 0.15f, 0.36f, 0.1f}, {0.86f, 0.28f, 0.1f, 0.16f}};
                for (int L = 0; L < 3; L++) {
                    float[] ly = layers[L];
                    for (int k = -1; k < 12; k++) {
                        float cx = k * ly[3] + (hash(k, L, 53) - 0.5f) * ly[3] * 0.6f;
                        if (L == 2 && cx > 0.42f && cx < 0.92f) continue;            // a clearing for the cabin
                        float hh = ly[1] * (0.6f + 0.5f * hash(k, L, 54));
                        float sp = spruce(u, v, cx, ly[0] + 0.02f * hash(k, L, 55), hh);
                        if (sp >= 0) out = sp > 0 ? Math.min(0.95f, ly[2] + 0.5f) : ly[2];
                    }
                }
                // the cabin
                if (u > 0.55f && u < 0.8f && v > 0.7f && v < 0.84f) out = 0.12f + (Math.abs((float) Math.sin(v * 210)) < 0.35f ? 0.1f : 0);
                float rx = Math.abs(u - 0.675f);
                if (v < 0.7f && v > 0.6f + rx * 0.62f && rx < 0.16f) out = v < 0.63f + rx * 0.62f ? 0.95f : 0.2f;
                if (u > 0.73f && u < 0.755f && v > 0.585f && v < 0.66f) out = v < 0.595f ? 0.95f : 0.15f;
                boolean win = u > 0.6f && u < 0.66f && v > 0.735f && v < 0.795f;
                if (win) out = Math.abs(u - 0.63f) < 0.004f || Math.abs(v - 0.765f) < 0.004f ? 0.15f : 1;
                if (u > 0.684f && u < 0.72f && v > 0.745f && v < 0.84f) out = 0.06f;
                // smoke
                float sy = (0.585f - v) / 0.35f;
                if (sy > 0 && sy < 1) {
                    float sx = 0.742f + sy * sy * 0.25f * wind + 0.02f * (fbm(sy * 3 - t * 0.5f, 0, 56) - 0.5f);
                    float wdt = 0.008f + 0.03f * sy;
                    float sd = Math.abs(u - sx) / wdt;
                    if (sd < 1 && fbm(u * 18 - t * 0.4f, v * 18, 57) > 0.38f + sy * 0.25f) out = mix(out, 0.72f, (1 - sd) * (1 - sy));
                }
                // ground
                if (v >= 0.84f) {
                    out = 0.86f + 0.08f * (float) Math.sin(u * 9 + v * 30) * (v - 0.84f) * 6;
                    float g = (float) Math.hypot((u - 0.63f) * 0.7f, v - 0.86f);
                    out = Math.max(out, 0.97f * (float) Math.exp(-g * g / 0.004f));
                    if (Math.abs(v - 0.86f - 0.03f * (float) Math.sin(u * 7)) < 0.004f) out = 0.62f;
                }
                if (v > hill && v < 0.84f && out > 0.6f) out = Math.min(out, 0.75f);
                float gx = (float) Math.hypot((u - 0.63f) * 0.8f, v - 0.765f);
                out += 0.3f * (float) Math.exp(-gx * gx / 0.003f);
                float drift = fbm(u * 6 - t * 1.2f * wind, v * 30, 58);
                if (v > 0.8f && drift > 0.6f) out = Math.max(out, 0.95f);
                b[i] = cl(out);
            }
        for (int k = 0; k < 220; k++) {
            float[] p = parts[k];
            float depth = p[2];
            p[0] += (0.006f + 0.012f * depth) * wind + 0.002f * (float) Math.sin(t * 2 + p[3]);
            p[1] += 0.004f + 0.008f * depth;
            if (p[0] > 1.03f) p[0] = -0.03f;
            if (p[1] > 1.02f) { p[1] = -0.02f; p[0] = r.nextFloat(); }
            dot(p[0], p[1], 0.002f + 0.006f * depth * depth, 1);
        }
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

    // ---------------------------------------------------------------- 6 a desk fan, and the curtain it moves
    private void fan() {
        float cx = 0.42f, cy = 0.42f, R = 0.29f, spin = t * 7;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                out = 0.82f - 0.12f * v + 0.04f * (fbm(u * 20, v * 20, 81) - 0.5f);
                float sd = (float) Math.hypot(u - cx - 0.05f, v - cy - 0.03f);
                if (sd < R * 1.02f) out -= 0.18f * (1 - sd / (R * 1.02f));                       // its shadow on the wall
                // curtain on the right, breathing in the breeze
                float breeze = 0.5f + 0.5f * (float) Math.sin(t * 1.1f);
                float edge = 0.8f - 0.06f * breeze * v * v - 0.015f * (float) Math.sin(v * 9 + t * 2);
                if (u > edge && v < 0.82f + 0.02f * (float) Math.sin(u * 30 + t * 3) * breeze) {
                    float fold = (float) Math.sin((u - edge) * 75 + 1.5f * (float) Math.sin(v * 5 + t * 1.6f) * v);
                    out = 0.6f + 0.28f * fold;
                    if (Math.abs(fold) < 0.08f) out = 0.35f;
                }
                if (u > 0.79f && v < 0.03f) out = 0.15f;                                         // the rod
                float rr = (float) Math.hypot(u - cx, v - cy), a = (float) Math.atan2(v - cy, u - cx);
                if (rr < R) {
                    float blades = 0.5f + 0.5f * (float) Math.sin(3 * (a - spin));
                    out = 0.8f - 0.55f * (float) Math.pow(blades, 2) * cl((rr - 0.05f) / 0.05f) * (0.7f + 0.3f * (float) Math.sin(a * 3 - spin * 3 + rr * 20));
                    for (float ring = 0.1f; ring < R; ring += 0.065f) if (Math.abs(rr - ring) < 0.003f) out = 0.12f;
                    if (rr > 0.06f && Math.abs((float) Math.sin(a * 8)) < 0.012f / rr) out = 0.12f;
                    if (rr < 0.05f) out = rr < 0.04f ? (rr < 0.012f ? 0.2f : 0.9f - 0.3f * (u - cx + 0.05f) * 6) : 0.1f;
                }
                if (Math.abs(rr - R) < 0.008f) out = rr < R ? 0.85f : 0.08f;
                // neck, base, desk
                if (Math.abs(u - cx) < 0.018f && v > cy + R && v < 0.86f) out = 0.3f + (u < cx - 0.008f ? 0.4f : 0);
                float bx = (u - cx) / 0.15f, by = (v - 0.87f) / 0.03f;
                if (bx * bx + by * by < 1) out = by < -0.3f ? 0.75f : 0.25f;
                if (v > 0.895f) out = v < 0.905f ? 0.9f : 0.45f + 0.08f * fbm(u * 50, v * 4, 82);
                b[i] = cl(out);
            }
        for (int k = 0; k < 30; k++) {
            float[] p = parts[k];
            p[0] += 0.004f + 0.006f * p[2] * (0.5f + 0.5f * (float) Math.sin(t * 1.1f));
            p[1] += 0.002f * (float) Math.sin(t + p[3]);
            if (p[0] > 1) { p[0] = 0.4f + r.nextFloat() * 0.2f; p[1] = 0.2f + r.nextFloat() * 0.5f; }
            if (p[0] > 0.72f) dot(p[0], p[1], 0.0035f, 0.25f);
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

    // ---------------------------------------------------------------- 2 a pipe wave, barrelling
    private float sstep(float e0, float e1, float x) { return step(e0, e1, x); }

    private void pipe() {
        float br = 0.008f * (float) Math.sin(t * 0.5f);
        float Cx = 0.52f, Cy = 0.45f + br, RO = 0.25f, Tx = 0.585f, Ty = 0.505f + br, RI = 0.135f, hz = 0.36f;
        float landX = Cx + RO * 0.62f, landY = 0.68f;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                // sky: pale at the horizon, a low sun, long soft cloud
                out = 0.62f + 0.33f * v / hz;
                float sd = (float) Math.hypot(u - 0.2f, v - 0.15f);
                out += 0.3f * (float) Math.exp(-sd * sd / 0.012f);
                if (sd < 0.042f) out = 1;
                for (int c = 0; c < 3; c++) {
                    float cy = 0.08f + c * 0.07f + 0.012f * (float) Math.sin(u * 3 + c);
                    out -= 0.13f * (float) Math.exp(-Math.pow((v - cy) / 0.011f, 2)) * noise(u * 2 - t * 0.02f + c * 5, c, 171);
                }
                // the sea behind: darker as it comes closer, swell lines in perspective
                if (v > hz) {
                    out = 0.66f - 0.3f * (v - hz) / 0.3f;
                    float kq = 0.4f / (v - hz + 0.02f) + t * 0.15f;
                    float fr = kq - (float) Math.floor(kq);
                    out += 0.1f * (1 - sstep(0, 0.12f, Math.abs(fr - 0.5f) * 2 - 0.76f));
                }
                float dx = u - Cx, dy = v - Cy, rr = (float) Math.hypot(dx, dy), ang = (float) Math.atan2(dy, dx);
                float td = (float) Math.hypot((u - Tx) / 1.12f, (v - Ty) / 0.95f);
                float back = 0.655f - (0.655f - (Cy - RO)) * sstep(0.02f, Cx, u);
                boolean gap = ang > 0.62f && ang < 1.5f && rr > 0.12f;
                boolean curl = rr < RO && !gap && td > RI;
                boolean slope = u < Cx && v > back;
                if (slope || curl) {
                    float hgt = cl((0.66f - v) / (0.66f - (Cy - RO)));
                    out = 0.26f + 0.42f * hgt;                                       // light through the thin top
                    if (curl && ang > -1.75f && ang < 0.62f) out = 0.6f + 0.25f * (1 - cl((RO - rr) / 0.08f));   // the lip, backlit
                    float flow = curl ? ang * 9 + rr * 30 : (v - back) * 60 - u * 14;
                    out += 0.07f * (float) Math.sin(flow - t * 2.6f + 2 * noise(u * 5, v * 5, 172));
                    if (slope && v < back + 0.006f) out = 0.95f;
                    if (curl && rr > RO - 0.007f && ang < 0.62f) out = 0.97f;
                }
                // in the tube: shade, and light at the far end
                if (td < RI && rr < RO) {
                    float e = (float) Math.hypot((u - Tx - 0.045f) * 1.6f, v - Ty - 0.04f);
                    out = 0.06f + 0.22f * (td / RI) * (td / RI) + 0.6f * (float) Math.exp(-e * e / 0.0012f);
                    if (td > RI - 0.006f) out = 0.55f;                                // the rim of the curl, lit
                }
                // in front: the flat water, lines of foam drifting in
                if (v > 0.665f && !(curl || slope)) {
                    out = 0.4f - 0.18f * (v - 0.665f) / 0.33f;
                    for (int k = 0; k < 4; k++) {
                        float ly = 0.72f + k * 0.08f + 0.018f * (float) Math.sin(u * 6 + t * 0.6f + k * 2) + 0.008f * (float) Math.sin(u * 23 + k);
                        float lw = 0.0025f + 0.002f * k;
                        boolean on = noise(u * 14 + k * 7 - t * 0.2f, k, 174) > 0.38f;
                        if (on && Math.abs(v - ly) < lw) out = 0.9f;
                        else if (Math.abs(v - ly) < lw * 4 && v > ly) out += 0.06f;
                    }
                }
                b[i] = cl(out);
            }
        // whitewater where the lip lands: billows, shaded like cloud
        for (int k = 0; k < 22; k++) {
            float ph = ((t * 0.1f + k / 22f) % 1f);
            float bx = landX - 0.04f + 0.2f * hash(k, 0, 173) * ph + 0.05f * (hash(k, 1, 173) - 0.5f);
            float by = landY - 0.01f - 0.09f * (float) Math.sin(ph * 3.14f) * hash(k, 2, 173);
            float brad = (0.012f + 0.022f * hash(k, 3, 173)) * (0.4f + 0.8f * (float) Math.sin(ph * 3.14f));
            billow(bx, by, brad);
        }
        for (int k = 0; k < 60; k++) {                                       // spray blown back off the lip
            float[] p = parts[k];
            p[4] += 0.025f + 0.02f * p[2];
            if (p[4] > 1) { p[0] = Cx - 0.02f + r.nextFloat() * 0.18f; p[1] = Cy - RO + 0.01f; p[4] = 0; p[2] = r.nextFloat(); }
            p[0] -= 0.005f + 0.007f * p[2];
            p[1] -= 0.006f * (1 - 1.8f * p[4]);
            if (p[4] < 0.85f) dot(p[0], p[1], 0.0025f + 0.002f * p[2], 0.98f);
        }
    }

    /** A round puff of whitewater: lit from the top left, a darker rim. */
    private void billow(float cx, float cy, float rad) {
        int x0 = (int) ((cx - rad) * N), x1 = (int) ((cx + rad) * N), y0 = (int) ((cy - rad) * N), y1 = (int) ((cy + rad) * N);
        for (int y = Math.max(0, y0); y <= Math.min(N - 1, y1); y++)
            for (int x = Math.max(0, x0); x <= Math.min(N - 1, x1); x++) {
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, d = (float) Math.hypot(u - cx, v - cy) / rad;
                d += 0.25f * (noise(u * 90, v * 90, 175) - 0.5f);
                if (d > 1) continue;
                float lit = 0.98f - 0.28f * cl(((u - cx) + (v - cy)) / rad * 0.7f + 0.3f);
                b[y * N + x] = d > 0.88f ? 0.7f : lit;
            }
    }

    // ---------------------------------------------------------------- 3 a river running through the spruce
    private float range(float u, float[][] peaks) {
        float h = 0;
        for (float[] pk : peaks) h = Math.max(h, pk[1] * (float) Math.exp(-Math.pow((u - pk[0]) / pk[2], 2)));
        return h;
    }

    private void river() {
        float hz = 0.5f;
        float[][] far = {{0.15f, 0.2f, 0.12f}, {0.42f, 0.26f, 0.1f}, {0.6f, 0.21f, 0.08f}, {0.85f, 0.24f, 0.11f}, {1.05f, 0.15f, 0.1f}};
        float[][] mid = {{0.0f, 0.1f, 0.15f}, {0.3f, 0.12f, 0.12f}, {0.7f, 0.09f, 0.14f}, {0.95f, 0.11f, 0.1f}};
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                out = 0.8f + 0.15f * v / hz;                                        // sky
                float r1 = 0.47f - range(u, far) - 0.008f * noise(u * 30, 0, 181);
                if (v > r1) {
                    float slope = range(u + 0.003f, far) - range(u - 0.003f, far);
                    out = 0.7f + (slope > 0 ? 0.08f : -0.1f);
                    if (v < r1 + 0.05f + 0.02f * (float) Math.sin(u * 60)) out = 0.93f + (slope > 0 ? 0 : -0.15f);   // snow
                }
                float r2 = 0.5f - range(u, mid) - 0.006f * noise(u * 40, 1, 182);
                if (v > r2) out = 0.52f + 0.06f * (float) Math.sin(u * 140 + v * 30) * 0;
                // the far line of spruce
                if (v > hz - 0.035f + 0.025f * hash((int) (u * 80), 0, 183) * (1 - Math.abs((float) Math.sin(u * 251))) && v < hz + 0.02f) out = 0.3f;
                float z = (v - hz) / (1 - hz);
                if (z > 0) {
                    float m = 0.56f - 0.14f * (float) Math.sin(z * 2.6f) * (1 - z * 0.6f);
                    float w = 0.012f + 0.42f * (float) Math.pow(z, 1.5f);
                    float e = Math.abs(u - m) / w;
                    if (e < 1) {
                        float across = (u - m) / w, along = 1 / (z + 0.12f);
                        out = 0.8f - 0.38f * z;                                         // sky in the water, darker close up
                        float st = noise(across * 9, along * 2.2f - t * 1.6f, 184);
                        out += 0.16f * sstep(0.55f, 0.72f, st) - 0.08f * sstep(0.6f, 0.8f, noise(across * 5 + 3, along * 1.5f - t * 1.3f, 185));
                        float rip = noise(across * 22, along * 7 - t * 3, 186);
                        if (rip > 0.86f && z > 0.35f) out = 0.95f;
                        if (e > 0.94f) out = 0.3f;                                       // the wet edge
                    } else if (e < 1.6f) {
                        out = 0.72f - 0.12f * z + 0.06f * (hash(x / 2, y / 2, 187) - 0.5f);   // gravel bar
                        if (e < 1.08f) out = 0.48f;
                        if (hash(x, y, 188) > 0.985f) out = 0.3f;
                    } else {
                        out = 0.36f - 0.1f * z + 0.05f * noise(u * 30, v * 30, 189);    // moss and grass
                    }
                    // spruce along both banks, bigger as they come closer
                    for (int k = 0; k < 14; k++) {
                        float zk = 0.05f + k * 0.07f, vk = hz + zk * (1 - hz);
                        float mk = 0.56f - 0.14f * (float) Math.sin(zk * 2.6f) * (1 - zk * 0.6f), wk = 0.012f + 0.42f * (float) Math.pow(zk, 1.5f);
                        for (int sgn = -1; sgn <= 1; sgn += 2) {
                            float cx = mk + sgn * (wk * 1.9f + 0.03f + 0.05f * hash(k, sgn, 190));
                            if (spruce(u, v, cx, vk, 0.05f + 0.35f * zk) >= 0) out = 0.14f + 0.12f * (1 - zk);
                        }
                    }
                }
                // tall spruce framing the view
                if (spruce(u, v, 0.04f, 1.04f, 0.8f) >= 0 || spruce(u, v, 0.97f, 1.04f, 0.7f) >= 0) out = 0.05f;
                b[i] = cl(out);
            }
        // rocks in the current, a white collar upstream and a wake behind
        float[][] rocks = {{0.6f, 0.62f, 0.012f}, {0.5f, 0.74f, 0.022f}, {0.62f, 0.86f, 0.03f}};
        for (float[] rk : rocks) {
            int x0 = (int) ((rk[0] - 0.12f) * N), x1 = (int) ((rk[0] + 0.12f) * N), y0 = (int) ((rk[1] - 0.05f) * N), y1 = (int) ((rk[1] + 0.2f) * N);
            for (int y = Math.max(0, y0); y <= Math.min(N - 1, y1); y++)
                for (int x = Math.max(0, x0); x <= Math.min(N - 1, x1); x++) {
                    float u = (x + 0.5f) / N, v = (y + 0.5f) / N;
                    float ex = (u - rk[0]) / rk[2], ey = (v - rk[1]) / (rk[2] * 0.55f), d = (float) Math.hypot(ex, ey);
                    int i = y * N + x;
                    float down = (v - rk[1]) / rk[2];
                    if (down > 0.5f && down < 6) {
                        float arm = Math.abs(Math.abs(ex) - (0.7f + down * 0.45f));
                        float flick = noise(u * 80, v * 30 - t * 3, 191);
                        if (arm < 0.25f && flick > 0.35f + down * 0.07f) b[i] = 0.95f;
                    }
                    if (d < 1.35f && d > 0.95f && ey < 0.3f) b[i] = 0.97f;
                    if (d < 1) b[i] = 0.2f + 0.5f * cl(-ex * 0.5f - ey * 0.7f);
                }
        }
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

    private void stream() {
        float wl = 0.535f;
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                int i = y * N + x;
                float u = (x + 0.5f) / N, v = (y + 0.5f) / N, out;
                if (v < wl) out = above(u, v);
                else {
                    float dep = (v - wl) / 0.32f;
                    float wob = 0.004f * (float) Math.sin(v * 140 + noise(u * 4 - t * 0.9f, v * 20, 214) * 6) * (0.4f + dep);
                    float mv = wl - (v - wl) * 1.15f;
                    out = above(u + wob, Math.max(0, mv)) * (0.78f - 0.15f * dep);
                    float streak = noise(u * 3.5f - t * 0.75f, v * 55, 215);
                    out += 0.1f * sstep(0.58f, 0.8f, streak) - 0.05f * sstep(0.58f, 0.8f, noise(u * 2.5f - t * 0.6f, v * 35 + 9, 216));
                    float glint = noise(u * 30 - t * 2.4f, v * 120, 217);
                    if (glint > 0.9f && dep > 0.15f) out = 0.95f;
                    if (v < wl + 0.004f) out = 0.4f;
                }
                // the near bank: moss, and grass that leans in the breeze
                float bank = 0.86f + 0.025f * (float) Math.sin(u * 5 + 1) + 0.012f * noise(u * 20, 0, 218);
                if (v > bank) out = 0.22f + 0.1f * noise(u * 40, v * 40, 219) - 0.08f * (v - bank) * 4;
                for (int k = 0; k < 70; k++) {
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
