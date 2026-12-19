package com.growup.launcher;

/**
 * The SOUNDS, made as they play: no recordings, so nothing ever loops. Each scene is a few noises
 * (brown for rumble, pink for rain and air, band-passed for wind) with things scheduled on top: crackles,
 * drops, waves, the clack of the rails. Plain Java (no Android), one sample at a time, 22 kHz mono.
 */
final class Synth {
    static final int SR = 22050;
    static final String[] SCENES = {"fire", "rain", "ocean", "river", "northern lights", "night train", "library"};

    private final int scene;
    private final boolean mixRain;
    private long seed = System.nanoTime() | 1;
    private long n;                             // samples made so far
    private float gain, target = 1f, prevG;

    // noises
    private float brownY, pinkA, pinkB, hissY, prevW;
    private final Leak rainPink = new Leak();   // the rain mixed under another scene has its own
    private final Bp band = new Bp();
    // events
    private final Burst[] bursts = new Burst[48];
    private double nextEvent, nextClack, wavePeriod = 7, waveStart;

    /** The loudness of each scene at full volume, measured so they all sit at about the same level. */
    private static final float[] TRIM = {1.6f, 1.75f, 1.27f, 1.15f, 1.6f, 1.0f, 1.8f};
    private static final float RAIN_TRIM = 1.75f;

    Synth(String sceneName, boolean mixRain) {
        int s = 0;
        for (int i = 0; i < SCENES.length; i++) if (SCENES[i].equals(sceneName)) s = i;
        scene = s;
        this.mixRain = mixRain && s != 1;
        for (int i = 0; i < bursts.length; i++) bursts[i] = new Burst();
        waveStart = -2.1;
    }

    /** 0..1, eased in over about half a second so nothing clicks. */
    void volume(float v) { target = v; }

    // ---------------------------------------------------------------- randomness
    private float uni() {                       // -1..1
        seed ^= seed << 13; seed ^= seed >>> 7; seed ^= seed << 17;
        return ((seed >>> 40) / (float) (1L << 24)) * 2f - 1f;
    }
    private float rnd() { return (uni() + 1f) * 0.5f; }
    private float gauss() { return (uni() + uni() + uni() + uni()) * 0.866f; }   // roughly normal, sd 1
    private double exp(double rate) { return -Math.log(Math.max(1e-6, rnd())) / rate; }

    private float brown(float g) { brownY = brownY * 0.996f + g; return brownY * 0.026f; }
    private float pink(float g, float g2) { pinkA = pinkA * 0.97f + g; pinkB = pinkB * 0.6f + g2; return (pinkA - 0.3f * pinkB) * 0.054f; }
    private float bright(float g) { float d = g - prevW; prevW = g; return d * 0.165f; }

    static final class Leak {
        float a, b;
        float pink(float g, float g2) { a = a * 0.97f + g; b = b * 0.6f + g2; return (a - 0.3f * b) * 0.054f; }
    }

    /** A resonant band-pass (the wind's whistle). */
    static final class Bp {
        float b0, a1, a2, x1, x2, y1, y2;
        void set(double fc, double q) {
            double w = 2 * Math.PI * fc / SR, al = Math.sin(w) / (2 * q), a0 = 1 + al;
            b0 = (float) (al / a0); a1 = (float) (-2 * Math.cos(w) / a0); a2 = (float) ((1 - al) / a0);
        }
        float f(float x) {
            float y = b0 * x - b0 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = y;
            return y;
        }
    }

    /** One short sound on top: a crackle (noise), a drop (a falling chirp) or a clack (a thump). */
    static final class Burst {
        int left, len, kind;                    // kind 0 noise, 1 bright noise, 2 chirp, 3 thump
        float amp, f0, prev;
        double t;
    }

    private void start(int kind, float amp, float ms, float f0, double delay) {
        for (Burst b : bursts) if (b.left <= 0) {
            b.kind = kind; b.amp = amp; b.f0 = f0; b.len = Math.max(8, (int) (SR * ms / 1000));
            b.left = b.len + (int) (delay * SR); b.t = -delay; b.prev = 0;
            return;
        }
    }

    private float bursts() {
        float s = 0;
        for (Burst b : bursts) {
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

    // ---------------------------------------------------------------- the scenes
    /** Fills the buffer with the next stretch of sound, -1..1. */
    void fill(short[] out) {
        for (int i = 0; i < out.length; i++) {
            float v = next();
            gain += (target - gain) * 0.0002f;
            v *= gain;
            v = v / (1f + 0.25f * Math.abs(v));                      // soft ceiling, never a hard clip
            out[i] = (short) (Math.max(-1f, Math.min(1f, v)) * 32000);
        }
    }

    private float next() {
        double t = n++ / (double) SR;
        float s;
        switch (scene) {
            case 0: s = fire(t); break;
            case 1: s = rain(t, pink(gauss(), gauss())); break;
            case 2: s = ocean(t); break;
            case 3: s = river(t); break;
            case 4: s = lights(t); break;
            case 5: s = train(t); break;
            default: s = library(t); break;
        }
        s *= TRIM[scene];
        if (mixRain) s += 0.55f * RAIN_TRIM * rain(t, rainPink.pink(gauss(), gauss()));
        return s;
    }

    private float fire(double t) {
        float swell = 0.75f + 0.25f * (float) Math.sin(2 * Math.PI * t * 0.15 + 1.3);
        if (t >= nextEvent) {
            nextEvent = t + exp(7);
            float a = (float) Math.min(1, Math.exp(-2.3 + 0.8 * gauss()));
            start(rnd() < 0.7 ? 1 : 0, a, 2 + 10 * rnd(), 0, 0);
            if (rnd() < 0.25) {                                       // a run of crackles along the log
                int k = 2 + (int) (rnd() * 5);
                for (int j = 1; j <= k; j++) start(1, a * (0.3f + 0.6f * rnd()), 1 + 4 * rnd(), 0, 0.012 * j + 0.02 * rnd());
            }
            if (rnd() < 0.04) start(0, 0.9f, 30, 0, 0);               // a proper pop
        }
        hissY = hissY * 0.6f + bright(gauss());
        return brown(gauss()) * 0.32f * swell + hissY * 0.03f + bursts() * 0.9f;
    }

    private float rain(double t, float pk) {
        float drops = 0;
        if (scene == 1) {                                             // drops on the glass (the mixed-in rain is just the hiss)
            if (t >= nextEvent) {
                nextEvent = t + exp(50);
                start(2, 0.02f + 0.1f * rnd(), 30, 1500 + 2500 * rnd(), 0);
                if (rnd() < 0.06) start(2, 0.15f + 0.15f * rnd(), 30, 500 + 600 * rnd(), 0);
            }
            drops = bursts();
        }
        return pk * 0.35f + bright(gauss()) * 0.05f + drops * 0.8f;
    }

    private float ocean(double t) {
        double ph = (t - waveStart) / wavePeriod;
        if (ph >= 1) { waveStart = t; wavePeriod = 6 + 3 * rnd(); ph = 0; }   // the next wave, a bit different
        float env = (float) (ph < 0.45 ? Math.pow(ph / 0.45, 2) : Math.exp(-(ph - 0.45) * 5));
        return brown(gauss()) * 0.6f * (0.25f + env) + pink(gauss(), gauss()) * 0.25f * (0.1f + env * env)
                + bright(gauss()) * 0.05f * Math.max(0, env - 0.3f);
    }

    /** A river over stones: a steady rush, and the bubbles and gulps where it tumbles past the rocks. */
    private float river(double t) {
        if (t >= nextEvent) {
            nextEvent = t + exp(38);
            start(2, 0.015f + 0.05f * rnd() * rnd(), 25, 250 + 700 * rnd(), 0);
            if (rnd() < 0.05) start(2, 0.08f + 0.06f * rnd(), 40, 160 + 120 * rnd(), 0);   // a deeper gulp
        }
        if ((n & 63) == 0) band.set(900 + 300 * Math.sin(2 * Math.PI * t / 7.3), 0.8);
        float surge = 0.85f + 0.15f * (float) Math.sin(2 * Math.PI * t / 11 + Math.sin(2 * Math.PI * t / 3.7));
        return (pink(gauss(), gauss()) * 0.3f + band.f(gauss()) * 0.25f) * surge + brown(gauss()) * 0.22f + bursts() * 0.9f;
    }

    private float lights(double t) {
        if ((n & 63) == 0) band.set(300 + 80 * Math.sin(2 * Math.PI * t / 9), 2);
        double hum = 0;
        double[][] notes = {{110, 0.05}, {164.8, 0.035}, {220, 0.03}, {329.6, 0.015}};
        for (double[] nt : notes)
            hum += nt[1] * Math.sin(2 * Math.PI * nt[0] * t) * (0.6 + 0.4 * Math.sin(2 * Math.PI * t / (6 + nt[0] / 100)));
        return band.f(gauss()) * 1.6f * 0.12f + brown(gauss()) * 0.12f + (float) hum;
    }

    private float train(double t) {
        if (t >= nextClack) {                                         // da-dum ... da-dum
            nextClack = t + 1.05;
            start(3, 0.5f, 120, 0, 0);
            start(3, 0.4f, 120, 0, 0.13);
        }
        return brown(gauss()) * 0.45f * (1 + 0.1f * (float) Math.sin(2 * Math.PI * t * 0.7)) + pink(gauss(), gauss()) * 0.06f + bursts();
    }

    /** A library at night: the hearth low and crackling, rain soft on the glass, a clock ticking. */
    private float library(double t) {
        if (t >= nextEvent) {
            nextEvent = t + exp(2.5);
            start(rnd() < 0.7 ? 1 : 0, (float) Math.min(0.6, Math.exp(-3 + 0.7 * gauss())), 2 + 6 * rnd(), 0, 0);
        }
        if (t >= nextClack) {                                         // tick ... tock, once a second
            nextClack = Math.floor(t) + 1;
            start(1, (((long) t) & 1) == 0 ? 0.11f : 0.08f, 3, 0, 0);
        }
        hissY = hissY * 0.6f + bright(gauss());
        return brown(gauss()) * 0.22f + rainPink.pink(gauss(), gauss()) * 0.16f + hissY * 0.012f + bursts() * 0.8f;
    }

    /** Desktop check: java Synth <scene> <seconds> <file.raw> writes raw 16-bit mono, and prints how loud. */
    public static void main(String[] a) throws Exception {
        String[] which = a.length > 0 && !a[0].equals("all") ? new String[]{a[0]} : SCENES;
        int secs = a.length > 1 ? Integer.parseInt(a[1]) : 20;
        java.io.FileOutputStream f = a.length > 2 ? new java.io.FileOutputStream(a[2]) : null;
        for (String s : which) {
            Synth y = new Synth(s, a.length > 3);
            y.gain = 1;
            short[] buf = new short[SR];
            double sum = 0; int peak = 0;
            for (int k = 0; k < secs; k++) {
                y.fill(buf);
                for (short v : buf) { sum += (v / 32000.0) * (v / 32000.0); peak = Math.max(peak, Math.abs(v)); }
                if (f != null) {
                    byte[] b = new byte[buf.length * 2];
                    for (int i = 0; i < buf.length; i++) { b[2 * i] = (byte) buf[i]; b[2 * i + 1] = (byte) (buf[i] >> 8); }
                    f.write(b);
                }
            }
            System.out.printf("%-16s rms %.3f  peak %.2f%n", s, Math.sqrt(sum / (secs * (double) SR)), peak / 32000.0);
        }
        if (f != null) f.close();
    }
}
