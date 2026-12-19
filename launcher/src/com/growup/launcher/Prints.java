package com.growup.launcher;

import java.util.Random;

/**
 * Animal tracks, drawn: one print at a time, as a right foot, toes up. Plain Java with no Android, so
 * the same drawings print on the phone (NatureActivity.Track) and on a desktop for checking.
 *
 * A print is laid out in a box W wide and L long (the print's size in cm times the scale); x runs -0.5
 * to 0.5 across it, y -0.5 (toes) to 0.5 (heel). Claws and dewclaws may reach outside the box.
 */
final class Prints {
    /** What the drawings are made with. */
    interface Pen {
        void ink(boolean ink);                                       // false: paper, to cut shapes back out
        void ellipse(float cx, float cy, float rx, float ry, float deg);
        void poly(float[] xy);
        void line(float x1, float y1, float x2, float y2, float w);
    }

    private final Pen p;
    private float cx, cy, W, L;

    Prints(Pen p) { this.p = p; }

    /** Draws one print centred on (x, y), at pxPerCm, for a print w x l cm. */
    void draw(String spec, boolean hind, float x, float y, float pxPerCm, float w, float l) {
        cx = x; cy = y; W = w * pxPerCm; L = l * pxPerCm;
        String fam = spec, opt = "";
        int c = spec.indexOf(':');
        if (c >= 0) { fam = spec.substring(0, c); opt = spec.substring(c + 1); }
        p.ink(true);
        switch (fam) {
            case "hoof": hoof(opt, hind); break;
            case "canid": canid(opt, hind); break;
            case "felid": felid(hind); break;
            case "bear": bear(opt.equals("grizzly"), hind); break;
            case "mustelid": mustelid(opt, hind); break;
            case "hare": hare(hind); break;
            case "squirrel": squirrel(hind); break;
            case "beaver": beaver(hind); break;
            case "porcupine": porcupine(); break;
        }
        p.ink(true);
    }

    // ---------------------------------------------------------------- helpers, in the box's units
    private float X(float x) { return cx + x * W; }
    private float Y(float y) { return cy + y * L; }

    /** An ellipse; its radii are fractions of W and L. */
    private void e(float x, float y, float rx, float ry) { p.ellipse(X(x), Y(y), rx * W, ry * L, 0); }
    private void e(float x, float y, float rx, float ry, float deg) { p.ellipse(X(x), Y(y), rx * W, ry * L, deg); }
    /** A round pad, radius a fraction of the box's mean size. */
    private void o(float x, float y, float r) { float m = (W + L) / 2; p.ellipse(X(x), Y(y), r * m, r * m, 0); }
    private void ln(float x1, float y1, float x2, float y2, float w) { p.line(X(x1), Y(y1), X(x2), Y(y2), w * W); }

    private void poly(float... xy) {
        float[] q = new float[xy.length];
        for (int i = 0; i < xy.length; i += 2) { q[i] = X(xy[i]); q[i + 1] = Y(xy[i + 1]); }
        p.poly(q);
    }

    /** A claw mark, from just beyond a toe outward along the line from (fx, fy) through the toe. */
    private void claw(float tx, float ty, float fx, float fy, float start, float len, float w) {
        float dx = (tx - fx) * W, dy = (ty - fy) * L, n = (float) Math.hypot(dx, dy);
        dx /= n; dy /= n;
        float sx = X(tx) + dx * start * L, sy = Y(ty) + dy * start * L;
        p.line(sx, sy, sx + dx * len * L, sy + dy * len * L, w * W);
    }

    /** Dots of fur scattered over an ellipse: fuzzy edges in snow. */
    private void fur(float x, float y, float rx, float ry, int n, long seed, float dot) {
        Random r = new Random(seed);
        for (int i = 0; i < n; i++) {
            float a = r.nextFloat() * 6.2832f, d = (float) Math.sqrt(r.nextFloat());
            d = 0.55f + 0.45f * d;                                   // mostly round the rim
            o(x + (float) Math.cos(a) * rx * d, y + (float) Math.sin(a) * ry * d, dot * (0.6f + 0.8f * r.nextFloat()));
        }
    }

    // ---------------------------------------------------------------- hooves: moose, caribou, sheep
    private void hoof(String kind, boolean hind) {
        int n = 28;
        for (int s = -1; s <= 1; s += 2) {
            float[] xy = new float[4 * (n + 1)];
            float splay = kind.equals("caribou") ? 0.05f : kind.equals("sheep") ? 0.03f : 0;
            for (int i = 0; i <= n; i++) {
                float u = i / (float) n, in, out;
                switch (kind) {
                    case "caribou": {                                // crescents, curved in, round tips
                        float sn = (float) Math.sin(Math.PI * u);
                        in = 0.05f + 0.13f * sn;
                        out = in + 0.33f * (float) Math.pow(sn, 0.45);
                        break;
                    }
                    case "sheep": {                                  // blocky, straight sides, blunt tips
                        in = 0.035f;
                        out = in + 0.42f * (float) Math.pow(Math.min(1, 5 * u), 0.5) * (float) Math.pow(Math.min(1, 6 * (1 - u)), 0.4);
                        break;
                    }
                    default: {                                       // moose: long and pointed, round at the heel
                        in = 0.03f;
                        out = in + 0.43f * (float) Math.pow(Math.sin(Math.PI * Math.pow(u, 1.35)), 0.75);
                    }
                }
                float yy = -0.5f + u, tilt = splay * (0.5f - u);          // the tips spread apart
                xy[2 * i] = s * (out + tilt); xy[2 * i + 1] = yy;
                int j = 2 * (2 * n + 1 - i);
                xy[j] = s * (in + tilt); xy[j + 1] = yy;
            }
            poly(xy);
        }
        if (kind.equals("moose")) { e(-0.27f, 0.7f, 0.08f, 0.06f); e(0.27f, 0.7f, 0.08f, 0.06f); }
        if (kind.equals("caribou")) { e(-0.4f, 0.66f, 0.1f, 0.08f, 20); e(0.4f, 0.66f, 0.1f, 0.08f, -20); }
    }

    // ---------------------------------------------------------------- wolf, coyote, fox
    private void canid(String kind, boolean hind) {
        float k = kind.equals("fox") ? 0.68f : 1f;                   // a fox's fur hides most of its pads
        float tuck = kind.equals("coyote") ? 0.05f : 0;                  // a coyote's outer toes sit back
        float[][] toes = {{-0.13f, -0.27f}, {0.13f, -0.27f}, {-0.33f, -0.01f + tuck}, {0.33f, -0.01f + tuck}};
        for (int i = 0; i < 4; i++) {
            float rx = (i < 2 ? 0.13f : 0.115f - tuck * 0.4f) * k, ry = (i < 2 ? 0.17f : 0.15f - tuck * 0.5f) * k;
            e(toes[i][0], toes[i][1], rx, ry, i == 2 ? 12 : i == 3 ? -12 : 0);
            claw(toes[i][0], toes[i][1], 0, 0.3f, ry + 0.025f, 0.05f, 0.04f * (0.6f + 0.4f * k));
        }
        float hk = (hind ? 0.8f : 1f) * k;
        e(0, 0.33f, 0.26f * hk, 0.14f * hk);
        e(0, 0.33f - 0.11f * hk, 0.14f * hk, 0.1f * hk);
        if (kind.equals("fox")) {                                     // the bar across the heel pad
            p.ink(false);
            ln(-0.13f, 0.36f, 0, 0.29f, 0.035f);
            ln(0, 0.29f, 0.13f, 0.36f, 0.035f);
            p.ink(true);
            fur(0, 0, 0.5f, 0.5f, 70, 3, 0.012f);
        }
    }

    // ---------------------------------------------------------------- lynx
    private void felid(boolean hind) {
        float k = 0.72f;                                              // furred: the pads print small
        float[][] toes = {{-0.36f, -0.05f}, {-0.12f, -0.31f}, {0.15f, -0.28f}, {0.37f, -0.02f}};
        for (float[] t : toes) o(t[0], t[1], 0.115f * k);
        float hk = (hind ? 0.85f : 1f) * k;
        e(0, 0.24f, 0.3f * hk, 0.14f * hk);
        for (int i = -1; i <= 1; i++) o(i * 0.17f * hk / k * 0.8f, 0.24f + 0.13f * hk, 0.08f * hk);
        fur(0, 0, 0.52f, 0.52f, 150, 5, 0.012f);
    }

    // ---------------------------------------------------------------- grizzly and black bear
    private void bear(boolean grizzly, boolean hind) {
        float[] xs = {-0.36f, -0.18f, 0, 0.18f, 0.36f};
        float[] yg = {-0.25f, -0.28f, -0.29f, -0.29f, -0.28f};      // nearly in a row
        float[] yb = {-0.08f, -0.24f, -0.3f, -0.29f, -0.22f};       // an arc, the small toe low
        float[] rs = {0.07f, 0.08f, 0.085f, 0.09f, 0.095f};
        float sq = grizzly ? 0.92f : 1.05f;                         // a grizzly's toes sit closer together
        float ty0 = hind ? -0.4f : 0;
        for (int i = 0; i < 5; i++) {
            float tx = xs[i] * sq, ty = hind ? ty0 + ((grizzly ? yg : yb)[i] + 0.29f) * 0.45f : (grizzly ? yg : yb)[i];
            if (hind) e(tx, ty, rs[i], rs[i] * 0.55f);
            else e(tx, ty, rs[i], rs[i] * 1.1f);
            float len = grizzly ? (hind ? 0.07f : 0.3f) : (hind ? 0.02f : 0.06f);
            claw(tx, ty, 0, hind ? 0.1f : 0.6f, (hind ? 0.05f : 0.1f) + 0.01f, len, grizzly ? 0.045f : 0.04f);
        }
        if (!hind) {
            poly(-0.44f, 0.0f, -0.2f, -0.12f, 0.2f, -0.12f, 0.46f, -0.02f, 0.44f, 0.16f, 0.2f, 0.24f, -0.15f, 0.22f, -0.42f, 0.13f);
            o(0.28f, 0.43f, 0.065f);                                    // the little carpal pad behind
        } else {
            poly(-0.42f, -0.26f, -0.1f, -0.33f, 0.2f, -0.33f, 0.45f, -0.25f, 0.4f, 0.05f, 0.3f, 0.35f, 0.18f, 0.48f,
                    -0.12f, 0.48f, -0.24f, 0.36f, -0.26f, 0.05f, -0.36f, -0.12f);
        }
    }

    // ---------------------------------------------------------------- wolverine, marten, otter
    private void mustelid(String kind, boolean hind) {
        float k = kind.equals("marten") ? 0.6f : 1f;
        float[][] toes = new float[5][];
        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(-160 + i * 35);
            toes[i] = new float[]{(float) Math.cos(a) * 0.4f, 0.08f + (float) Math.sin(a) * 0.42f};
        }
        if (kind.equals("otter")) {                                     // webbing between the toes
            for (int i = 0; i < 4; i++) {
                float mx = (toes[i][0] + toes[i + 1][0]) / 2, my = (toes[i][1] + toes[i + 1][1]) / 2;
                ln(toes[i][0], toes[i][1], mx * 0.75f, my * 0.75f + 0.02f, 0.02f);
                ln(toes[i + 1][0], toes[i + 1][1], mx * 0.75f, my * 0.75f + 0.02f, 0.02f);
            }
        }
        for (int i = 0; i < 5; i++) {
            float r = (i == 0 ? 0.07f : 0.09f) * k;
            e(toes[i][0], toes[i][1], r, r * 1.15f);
            if (!kind.equals("otter")) claw(toes[i][0], toes[i][1], 0, 0.15f, r + 0.02f, kind.equals("wolverine") ? 0.1f : 0.04f, 0.035f);
        }
        float pk = kind.equals("marten") ? 0.65f : 1f;
        poly(-0.36f * pk, 0.12f, 0, -0.02f, 0.36f * pk, 0.12f, 0.3f * pk, 0.3f, 0, 0.18f + 0.04f * pk, -0.3f * pk, 0.3f);
        if (kind.equals("otter") && hind) e(0, 0.4f, 0.12f, 0.1f);
        if (kind.equals("wolverine") && !hind) o(0, 0.45f, 0.06f);
        if (kind.equals("marten")) fur(0, 0.02f, 0.5f, 0.52f, 110, 7, 0.013f);
    }

    // ---------------------------------------------------------------- snowshoe hare
    private void hare(boolean hind) {
        fur(0, 0, 0.5f, 0.5f, hind ? 420 : 160, hind ? 11 : 12, 0.013f);
        float s = hind ? 1 : 1.2f;
        o(-0.22f, -0.3f, 0.09f * s); o(-0.07f, -0.38f, 0.1f * s); o(0.09f, -0.38f, 0.1f * s); o(0.23f, -0.29f, 0.09f * s);
        if (hind) e(0, 0.12f, 0.16f, 0.22f);
        else o(0, 0.12f, 0.13f);
    }

    // ---------------------------------------------------------------- red squirrel
    private void squirrel(boolean hind) {
        int n = hind ? 5 : 4;
        float base = hind ? -0.05f : 0.05f;
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(hind ? -150 + i * 30 : -135 + i * 30);
            float len = hind ? (i == 0 || i == 4 ? 0.3f : 0.42f) : 0.38f;
            float ex = (float) Math.cos(a) * len, ey = base + (float) Math.sin(a) * len;
            ln((float) Math.cos(a) * 0.12f, base + (float) Math.sin(a) * 0.12f, ex, ey, 0.07f);
            o(ex, ey, 0.05f);
            claw(ex, ey, 0, base, 0.05f, 0.05f, 0.03f);
        }
        if (hind) { e(-0.12f, 0.05f, 0.1f, 0.08f); e(0.12f, 0.05f, 0.1f, 0.08f); e(0, 0.12f, 0.1f, 0.07f); e(0, 0.38f, 0.08f, 0.1f); }
        else { e(-0.14f, 0.14f, 0.11f, 0.1f); e(0.14f, 0.14f, 0.11f, 0.1f); e(0, 0.2f, 0.1f, 0.09f); e(0, 0.42f, 0.1f, 0.07f); }
    }

    // ---------------------------------------------------------------- beaver
    private void beaver(boolean hind) {
        float base = hind ? 0.02f : 0.1f;
        float[][] tips = new float[5][];
        for (int i = 0; i < 5; i++) {
            double a = Math.toRadians(hind ? -145 + i * 27.5 : -155 + i * 32);
            float len = hind ? 0.5f : 0.42f;
            tips[i] = new float[]{(float) Math.cos(a) * len, base + (float) Math.sin(a) * len};
        }
        if (hind) {                                                    // the web, hatched in
            for (int i = 0; i < 4; i++)
                for (float f = 0.3f; f < 0.85f; f += 0.09f)
                    ln(tips[i][0] * f, base + (tips[i][1] - base) * f, tips[i + 1][0] * f, base + (tips[i + 1][1] - base) * f, 0.012f);
        }
        for (int i = 0; i < 5; i++) {
            ln(tips[i][0] * 0.2f, base + (tips[i][1] - base) * 0.2f, tips[i][0], tips[i][1], hind ? 0.075f : 0.09f);
            o(tips[i][0], tips[i][1], hind ? 0.035f : 0.05f);
        }
        if (hind) e(0, 0.24f, 0.17f, 0.25f);
        else e(0, 0.27f, 0.2f, 0.18f);
    }

    // ---------------------------------------------------------------- porcupine
    private void porcupine() {
        e(0, 0.06f, 0.42f, 0.42f);
        p.ink(false);                                                  // the pebbled sole
        Random r = new Random(13);
        for (float y = -0.3f; y < 0.44f; y += 0.075f)
            for (float x = -0.36f; x < 0.38f; x += 0.08f) {
                float jx = x + (r.nextFloat() - 0.5f) * 0.04f + ((int) (y * 40) % 2) * 0.03f, jy = y + (r.nextFloat() - 0.5f) * 0.03f;
                if ((jx * jx) / 0.13f + ((jy - 0.06f) * (jy - 0.06f)) / 0.13f < 1) o(jx, jy, 0.014f);
            }
        p.ink(true);
        for (int i = 0; i < 4; i++) {
            float tx = -0.27f + i * 0.18f;
            ln(tx, -0.33f, tx * 1.15f, -0.52f, 0.035f);
        }
    }
}
