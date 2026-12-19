package com.growup.launcher;

/**
 * One layer of a SOUNDS scene (the crackle, the rain on the roof, the far horn...), made live, one sample
 * at a time. Each has its own noise and its own events, so the mixer can turn it up, down or off without
 * touching the others. Plain Java, no Android.
 */
final class Layer {
    static final int SR = Synth.SR;

    /** The layers of each scene, in Synth.SCENES order: what the mixer lists. */
    static final String[][] NAMES = {
            {"crackle", "flames", "embers", "pops", "chimney wind", "rain on the roof"},
            {"light rain", "heavy rain", "drips", "on the roof", "far thunder", "wind"},
            {"surf", "foam on the sand", "deep swell", "wind", "gulls"},
            {"current", "rapids", "trickle", "wind in the spruce", "rain on the water"},
            {"wind", "ice on the lake", "spruce creak", "hush"},
            {"wheels", "rail joints", "the carriage", "rain on the glass", "far horn"},
            {"hearth", "rain on the glass", "wind in the eaves", "quill", "pages", "clock", "timbers", "far bells"},
    };

    /** Each layer's balance, so level 5 sounds about as present for a far horn as for a roaring fire. */
    private static final float[][] BALANCE = {
            {1f, 1f, 3f, 0.6f, 1.2f, 0.6f},
            {1.6f, 1f, 2f, 0.6f, 0.5f, 0.8f},
            {1f, 4f, 0.25f, 0.6f, 6f},
            {1f, 1.1f, 3f, 5f, 2f},
            {0.8f, 5f, 2.5f, 1.5f},
            {1f, 0.6f, 3f, 1.5f, 6f},
            {1.2f, 1.5f, 0.6f, 3f, 3f, 2f, 2.5f, 5f},
    };

    final String name;
    private final int kind;
    private final float balance;
    private long seed;
    private long n;                                    // samples made
    private double next, next2;                        // when the next event is due
    private float brownY, pa, pb, prevW, hiss, lp, lp2, env;
    private final Synth.Bp bp = new Synth.Bp(), bp2 = new Synth.Bp();
    private final Synth.Burst[] bursts = new Synth.Burst[40];
    private double waveStart = -2, wavePeriod = 7;
    // a tone that's sounding (gull, horn, bell, creak, ice): when it started, how long, its pitch
    private double toneAt = -100, toneLen = 1;
    private float toneF = 440;

    Layer(int scene, int i) {
        name = NAMES[scene][i];
        kind = scene * 10 + i;
        balance = BALANCE[scene][i];
        seed = (System.nanoTime() ^ (kind * 0x9E3779B97F4A7C15L)) | 1;
        for (int k = 0; k < bursts.length; k++) bursts[k] = new Synth.Burst();
        next = 0.5 + rnd() * 2;
        next2 = 3 + rnd() * 10;
    }

    // ---------------------------------------------------------------- noise
    private float uni() { seed ^= seed << 13; seed ^= seed >>> 7; seed ^= seed << 17; return ((seed >>> 40) / (float) (1L << 24)) * 2f - 1f; }
    private float rnd() { return (uni() + 1f) * 0.5f; }
    private float gauss() { return (uni() + uni() + uni() + uni()) * 0.866f; }
    private double exp(double rate) { return -Math.log(Math.max(1e-6, rnd())) / rate; }
    private float brown() { brownY = brownY * 0.996f + gauss(); return brownY * 0.026f; }
    private float pink() { pa = pa * 0.97f + gauss(); pb = pb * 0.6f + gauss(); return (pa - 0.3f * pb) * 0.054f; }
    private float bright() { float g = gauss(), d = g - prevW; prevW = g; return d * 0.165f; }
    private float lowpass(float x, float k) { lp += (x - lp) * k; return lp; }

    private void start(int kind, float amp, float ms, float f0, double delay) {
        for (Synth.Burst b : bursts) if (b.left <= 0) {
            b.kind = kind; b.amp = amp; b.f0 = f0; b.len = Math.max(8, (int) (SR * ms / 1000));
            b.left = b.len + (int) (delay * SR); b.t = -delay; b.prev = 0;
            return;
        }
    }

    /** The short sounds: 0 noise, 1 bright noise, 2 chirp (a drop), 3 thump. */
    private float bursts() {
        float s = 0;
        for (Synth.Burst b : bursts) {
            if (b.left <= 0) continue;
            b.left--;
            b.t += 1.0 / SR;
            if (b.t < 0) continue;
            float tt = (float) b.t;
            switch (b.kind) {
                case 0: s += b.amp * gauss() * (float) Math.exp(-7.0 * tt * SR / b.len); break;
                case 1: { float g = gauss(); s += b.amp * (g - b.prev) * 0.7f * (float) Math.exp(-7.0 * tt * SR / b.len); b.prev = g; break; }
                case 2: s += b.amp * (float) (Math.sin(2 * Math.PI * b.f0 * (1 + 8 * tt) * tt) * Math.exp(-tt * 180)); break;
                case 3: s += b.amp * (float) (Math.sin(2 * Math.PI * 70 * tt) * Math.exp(-tt * 40) + 0.4 * gauss() * Math.exp(-tt * 120)); break;
            }
        }
        return s;
    }

    private static float sin(double x) { return (float) Math.sin(x); }
    private static final double TAU = 2 * Math.PI;

    /** 0..1 over a tone's life: a quick rise and a long fall. */
    private float toneEnv(double t, double rise) {
        double a = t - toneAt;
        if (a < 0 || a > toneLen) return 0;
        return (float) (a < rise ? a / rise : Math.exp(-(a - rise) / (toneLen * 0.35)));
    }

    // ---------------------------------------------------------------- the layers
    float next() { return raw() * balance; }

    private float raw() {
        double t = n++ / (double) SR;
        switch (kind) {
            // ---- fire
            case 0: {                                                 // crackle
                if (t >= next) {
                    next = t + exp(7);
                    float a = (float) Math.min(1, Math.exp(-2.3 + 0.8 * gauss()));
                    start(rnd() < 0.7 ? 1 : 0, a, 2 + 10 * rnd(), 0, 0);
                    if (rnd() < 0.25) {
                        int k = 2 + (int) (rnd() * 5);
                        for (int j = 1; j <= k; j++) start(1, a * (0.3f + 0.6f * rnd()), 1 + 4 * rnd(), 0, 0.012 * j + 0.02 * rnd());
                    }
                }
                return bursts();
            }
            case 1: {                                                 // flames: the roar
                float swell = 0.75f + 0.25f * sin(TAU * t * 0.15 + 1.3) + 0.1f * sin(TAU * t * 0.53);
                return brown() * 0.45f * swell + lowpass(pink(), 0.3f) * 0.25f * swell;
            }
            case 2: {                                                 // embers: a soft hiss and tiny ticks
                if (t >= next) { next = t + exp(25); start(1, 0.02f + 0.04f * rnd(), 1, 0, 0); }
                hiss = hiss * 0.5f + bright();
                return hiss * 0.025f * (0.8f + 0.2f * sin(TAU * t * 0.07)) + bursts();
            }
            case 3: {                                                 // pops: a knot of resin bursting
                if (t >= next) { next = t + 2 + exp(0.15); start(0, 0.7f + 0.3f * rnd(), 25 + 20 * rnd(), 0, 0); start(1, 0.5f, 6, 0, 0.01); }
                return bursts();
            }
            case 4: {                                                 // chimney wind: a hollow, moaning draught
                float g = 0.5f + 0.5f * sin(TAU * t / 6.1) * sin(TAU * t / 2.3 + 1);
                if ((n & 63) == 0) bp.set(220 + 90 * Math.sin(TAU * t / 5.3) + 40 * Math.sin(TAU * t / 1.7), 7);
                return bp.f(gauss()) * 1.1f * (0.3f + 0.7f * g);
            }
            case 5: return roofRain(t);                               // rain on the roof
            // ---- rain
            case 10: {                                                // light rain
                if (t >= next) { next = t + exp(60); start(1, 0.01f + 0.025f * rnd(), 1.5f, 0, 0); }
                return pink() * 0.22f + bright() * 0.03f + bursts();
            }
            case 11: {                                                // heavy rain: a downpour
                float g = 0.8f + 0.2f * sin(TAU * t / 13);
                return (pink() * 0.45f + brown() * 0.18f + bright() * 0.05f) * g;
            }
            case 12: {                                                // drips off the eaves onto glass
                if (t >= next) {
                    next = t + exp(3.5);
                    start(2, 0.06f + 0.14f * rnd(), 30, 700 + 1600 * rnd(), 0);
                    if (rnd() < 0.3) start(2, 0.05f, 30, 900 + 900 * rnd(), 0.08 + 0.1 * rnd());
                }
                return bursts();
            }
            case 13: return roofRain(t);                              // on the roof
            case 14: return thunder(t);                               // far thunder
            case 15: return wind(t, 420, 3);
            // ---- ocean
            case 20: {                                                // surf: each wave a little different
                double ph = (t - waveStart) / wavePeriod;
                if (ph >= 1) { waveStart = t; wavePeriod = 6 + 3 * rnd(); ph = 0; }
                env = (float) (ph < 0.45 ? Math.pow(ph / 0.45, 2) : Math.exp(-(ph - 0.45) * 5));
                return brown() * 0.6f * (0.25f + env) + pink() * 0.25f * (0.1f + env * env);
            }
            case 21: {                                                // foam fizzing back down the sand
                double ph = ((t + 3) % 7.5) / 7.5;
                float fz = (float) (ph > 0.5 ? Math.sin(Math.PI * (ph - 0.5) / 0.5) : 0);
                if (fz > 0.05f && t >= next) { next = t + exp(400 * fz); start(1, 0.03f + 0.05f * rnd(), 1, 0, 0); }
                hiss = hiss * 0.4f + bright();
                return bursts() + hiss * 0.04f * fz;
            }
            case 22: {                                                // deep swell: felt more than heard
                float g = 0.5f + 0.5f * sin(TAU * t / 12);
                return lowpass(brown(), 0.05f) * 2.4f * (0.3f + 0.7f * g);
            }
            case 23: return wind(t, 500, 1.5);
            case 24: {                                                // gulls, far off: a "kee-ow" or two
                if (t >= next) {
                    next = t + 9 + exp(0.08);
                    toneAt = t; toneLen = 0.4 + 0.25 * rnd(); toneF = 1500 + 500 * rnd();
                    next2 = rnd() < 0.6 ? t + toneLen + 0.12 + 0.1 * rnd() : Double.MAX_VALUE;
                }
                if (t >= next2) { toneAt = t; next2 = Double.MAX_VALUE; }
                double a = t - toneAt;
                if (a < 0 || a > toneLen) return 0;
                double f = toneF * (1.15 - 0.4 * a / toneLen) * (1 + 0.03 * Math.sin(TAU * 18 * a));
                float e = (float) Math.sin(Math.PI * a / toneLen);
                lp2 += (float) (f / SR);
                return lowpass((sin(TAU * lp2) + 0.4f * sin(TAU * 2 * lp2) + 0.2f * sin(TAU * 3 * lp2)) * 0.05f * e, 0.35f);
            }
            // ---- river
            case 30: {                                                // current: a steady rush
                if ((n & 63) == 0) bp.set(900 + 300 * Math.sin(TAU * t / 7.3), 0.8);
                float surge = 0.85f + 0.15f * sin(TAU * t / 11 + Math.sin(TAU * t / 3.7));
                return (pink() * 0.3f + bp.f(gauss()) * 0.25f) * surge + brown() * 0.2f;
            }
            case 31: {                                                // rapids: white water, close
                float fl = 0.8f + 0.2f * sin(TAU * t * 3.1) * sin(TAU * t * 0.7);
                hiss = hiss * 0.3f + bright();
                return (pink() * 0.4f + hiss * 0.05f + brown() * 0.25f) * fl;
            }
            case 32: {                                                // trickle: bubbles and gulps over stones
                if (t >= next) {
                    next = t + exp(38);
                    start(2, 0.015f + 0.05f * rnd() * rnd(), 25, 250 + 700 * rnd(), 0);
                    if (rnd() < 0.05) start(2, 0.08f + 0.06f * rnd(), 40, 160 + 120 * rnd(), 0);
                }
                return bursts() * 0.9f;
            }
            case 33: {                                                // wind in the spruce: a soft high hush
                float g = 0.4f + 0.6f * (0.5f + 0.5f * sin(TAU * t / 9) * sin(TAU * t / 3.3 + 2));
                hiss = hiss * 0.7f + bright();
                return hiss * 0.06f * g;
            }
            case 34: {                                                // rain on the water: soft plinks
                if (t >= next) { next = t + exp(45); start(2, 0.01f + 0.03f * rnd(), 20, 2000 + 2500 * rnd(), 0); }
                return pink() * 0.12f + bursts();
            }
            // ---- northern lights
            case 40: return wind(t, 300, 2);
            case 41: {                                                // ice on the lake: the singing "pew" of shifting ice
                if (t >= next) { next = t + 6 + exp(0.1); toneAt = t; toneLen = 0.5 + 0.4 * rnd(); toneF = 2500 + 1500 * rnd(); }
                double a = t - toneAt;
                if (a < 0 || a > toneLen) return 0;
                double f = toneF * Math.exp(-4.5 * a / toneLen) + 180;
                lp2 += (float) (f / SR);
                float e = (float) (Math.exp(-3 * a / toneLen) * Math.min(1, a / 0.005));
                return sin(TAU * lp2) * 0.06f * e;
            }
            case 42: return creak(t, 14, 0.06f);                     // spruce creak
            case 43: {                                                // hush: the low drone of a still night
                double hum = 0;
                double[][] notes = {{110, 0.05}, {164.8, 0.035}, {220, 0.03}, {329.6, 0.015}};
                for (double[] nt : notes) hum += nt[1] * Math.sin(TAU * nt[0] * t) * (0.6 + 0.4 * Math.sin(TAU * t / (6 + nt[0] / 100)));
                return (float) hum + brown() * 0.12f;
            }
            // ---- night train
            case 50: return brown() * 0.45f * (1 + 0.1f * sin(TAU * t * 0.7)) + pink() * 0.06f;   // wheels
            case 51: {                                                // rail joints: da-dum ... da-dum
                if (t >= next) { next = t + 1.05; start(3, 0.5f, 120, 0, 0); start(3, 0.4f, 120, 0, 0.13); }
                return bursts();
            }
            case 52: {                                                // the carriage: rattles and creaks
                if (t >= next) { next = t + exp(5); start(1, 0.02f + 0.05f * rnd(), 3 + 6 * rnd(), 0, 0); }
                return bursts() + creak(t, 9, 0.025f);
            }
            case 53: return glassRain(t);
            case 54: {                                                // far horn: a two-note chord, swelling
                if (t >= next) { next = t + 40 + exp(0.02); toneAt = t; toneLen = 2.2 + rnd(); }
                float e = toneEnv(t, 0.4);
                if (e <= 0) return 0;
                double a = t - toneAt;
                float s = 0;
                for (double f : new double[]{311, 370, 466}) s += sin(TAU * f * a) + 0.35f * sin(TAU * 2 * f * a);
                return lowpass(s * 0.03f * e, 0.08f);
            }
            // ---- library
            case 60: {                                                // hearth: low, with the odd crackle
                if (t >= next) { next = t + exp(2.5); start(rnd() < 0.7 ? 1 : 0, (float) Math.min(0.6, Math.exp(-3 + 0.7 * gauss())), 2 + 6 * rnd(), 0, 0); }
                return brown() * 0.22f + bursts() * 0.8f;
            }
            case 61: return glassRain(t);
            case 62: return wind(t, 750, 8) * 0.6f;                   // wind in the eaves: a thin whistle
            case 63: {                                                // quill: runs of little scratches
                if (t >= next) {
                    next = t + 3 + exp(0.3);
                    int k = 3 + (int) (rnd() * 8);
                    for (int j = 0; j < k; j++) start(1, 0.03f + 0.03f * rnd(), 15 + 30 * rnd(), 0, j * (0.08 + 0.08 * rnd()));
                }
                return lowpass(bursts(), 0.6f) * 1.4f;
            }
            case 64: {                                                // pages: a turn now and then
                if (t >= next) { next = t + 10 + exp(0.06); toneAt = t; toneLen = 0.5 + 0.3 * rnd(); }
                double a = t - toneAt;
                if (a < 0 || a > toneLen) return 0;
                float e = (float) Math.sin(Math.PI * a / toneLen);
                hiss = hiss * 0.5f + bright();
                return (hiss * 0.08f + pink() * 0.1f) * e * e;
            }
            case 65: {                                                // clock: tick ... tock
                if (t >= next) { next = Math.floor(t) + 1; start(1, (((long) t) & 1) == 0 ? 0.11f : 0.08f, 3, 0, 0); }
                return bursts();
            }
            case 66: return creak(t, 25, 0.05f);                     // timbers
            case 67: {                                                // far bells, now and then
                if (t >= next) { next = t + 50 + exp(0.015); toneAt = t; toneLen = 6; toneF = 392 + 80 * (int) (rnd() * 3); }
                double a = t - toneAt;
                if (a < 0 || a > toneLen) return 0;
                float s = 0;
                double[] partials = {0.5, 1, 1.19, 1.5, 2, 2.51};
                for (int k = 0; k < partials.length; k++) s += sin(TAU * toneF * partials[k] * a) * (float) Math.exp(-a * (0.6 + k * 0.5)) / (1 + k);
                return lowpass(s * 0.04f * (float) Math.min(1, a / 0.003), 0.15f);
            }
        }
        return 0;
    }

    // ---------------------------------------------------------------- shared recipes
    /** Rain drumming on a roof overhead: muffled, with soft taps. */
    private float roofRain(double t) {
        if (t >= next) { next = t + exp(70); start(0, 0.02f + 0.04f * rnd(), 4, 0, 0); }
        return lowpass(pink() * 0.5f + bursts(), 0.12f) * 1.6f;
    }

    /** Rain on a window: hiss and drops. */
    private float glassRain(double t) {
        if (t >= next) {
            next = t + exp(25);
            start(2, 0.02f + 0.08f * rnd(), 30, 1500 + 2500 * rnd(), 0);
            if (rnd() < 0.06) start(2, 0.12f + 0.12f * rnd(), 30, 500 + 600 * rnd(), 0);
        }
        return pink() * 0.16f + bursts() * 0.8f;
    }

    /** Wind: band-passed noise whose pitch and strength come and go in gusts. */
    private float wind(double t, double fc, double q) {
        float g = 0.5f + 0.5f * sin(TAU * t / 5.3) * sin(TAU * t / 2.1 + 1);
        if ((n & 63) == 0) bp.set(fc + fc * 0.6 * Math.sin(TAU * t / 4.7) + fc * 0.25 * Math.sin(TAU * t / 1.3), q);
        return bp.f(gauss()) * 1.2f * (0.35f + 0.65f * g) + pink() * 0.05f * g;
    }

    /** Far thunder: a long, low roll every minute or so. */
    private float thunder(double t) {
        if (t >= next2) { next2 = t + 35 + exp(0.02); toneAt = t; toneLen = 5 + 4 * rnd(); }
        double a = t - toneAt;
        if (a < 0 || a > toneLen) return 0;
        float e = (float) (a < 0.6 ? a / 0.6 : Math.exp(-(a - 0.6) / (toneLen * 0.3))) * (0.7f + 0.3f * sin(TAU * a * 1.3));
        lp2 += (brown() - lp2) * 0.02f;
        return lp2 * 3.5f * e;
    }

    /** Wood creaking under strain: a slow, rough, sliding groan. */
    private float creak(double t, double every, float amp) {
        if (t >= next2) { next2 = t + every * (0.6 + 0.8 * rnd()); toneAt = t; toneLen = 0.5 + 0.7 * rnd(); toneF = 90 + 80 * rnd(); }
        double a = t - toneAt;
        if (a < 0 || a > toneLen) return 0;
        double f = toneF * (1 + 0.25 * a / toneLen);
        env += (float) (f / SR);
        float buzz = ((env % 1f) < 0.12f ? 1 : 0) * (0.7f + 0.3f * rnd());           // stick-slip: a train of clicks
        float e = (float) Math.sin(Math.PI * a / toneLen);
        if ((n & 63) == 0) bp2.set(f * 4, 3);
        return bp2.f(buzz) * amp * 6 * e;
    }
}
