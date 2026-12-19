package com.growup.launcher;

/**
 * The SOUNDS, made as they play: no recordings, so nothing ever loops. Each scene is a mix of layers
 * (Layer: the crackle, the rain on the roof, the far horn...), each with a level 0..7 set in the mixer,
 * and "drift" slowly swells and fades them on their own. Plain Java (no Android), 22 kHz mono.
 */
final class Synth {
    static final int SR = 22050;
    static final String[] SCENES = {"fire", "rain", "ocean", "river", "northern lights", "night train", "library"};

    /** Named mixes for each scene: a level 0..7 per layer, in Layer.NAMES order. */
    static final String[][][] PRESETS = {
            {{"hearth", "654220"}, {"storm outside", "543256"}, {"embers", "226110"}},
            {{"steady", "523312"}, {"downpour", "374534"}, {"drizzle", "404201"}},
            {{"calm", "53421"}, {"rough", "74652"}, {"gulls", "43325"}},
            {{"creek", "31630"}, {"big water", "66230"}, {"rainy", "42325"}},
            {{"still", "3325"}, {"cold wind", "6242"}, {"ice", "2623"}},
            {{"sleeper", "54301"}, {"storm", "54362"}, {"far off", "32103"}},
            {{"reading", "54222311"}, {"storm", "46511331"}, {"writing", "42153310"}},
    };

    /** What the mixer has set, read by the sound thread: levels 0..7, muted layers, and drift. */
    static volatile int[] levels;
    static volatile boolean[] muted;
    static volatile boolean drift;

    /** The loudness of each scene at its first preset, measured so they all sit at about the same level. */
    private static final float[] TRIM = {1.2f, 1.4f, 0.95f, 2.1f, 1.6f, 1.05f, 1.55f};
    private static final float RAIN_TRIM = 1.75f;

    private final int scene;
    private final Layer[] layers;
    private final Layer rainUnder;                 // the "+ rain" mixed under another scene
    private final float[] g, phase, period;        // each layer's smoothed gain, and its drift
    private long n;
    private float gain, target = 1f, env;

    static int index(String sceneName) {
        for (int i = 0; i < SCENES.length; i++) if (SCENES[i].equals(sceneName)) return i;
        return 0;
    }

    /** "654220" as levels. */
    static int[] parse(String s) {
        int[] l = new int[s.length()];
        for (int i = 0; i < l.length; i++) l[i] = Math.max(0, Math.min(7, s.charAt(i) - '0'));
        return l;
    }

    /** A level 0..7 as a gain: 0 is off, 5 is about where the presets sit. */
    static float level(int l) { return l <= 0 ? 0 : (float) Math.pow(l / 5f, 1.6); }

    Synth(String sceneName, boolean mixRain) {
        scene = index(sceneName);
        int k = Layer.NAMES[scene].length;
        layers = new Layer[k];
        for (int i = 0; i < k; i++) layers[i] = new Layer(scene, i);
        rainUnder = mixRain && scene != 1 ? new Layer(1, 0) : null;
        g = new float[k];
        phase = new float[k];
        period = new float[k];
        java.util.Random r = new java.util.Random();
        for (int i = 0; i < k; i++) { phase[i] = r.nextFloat() * 6.28f; period[i] = 40 + r.nextFloat() * 80; }
        if (levels == null || levels.length != k) { levels = parse(PRESETS[scene][0][1]); muted = new boolean[k]; }
    }

    /** 0..1, eased in over about half a second so nothing clicks. */
    void volume(float v) { target = v; }

    /** Fills the buffer with the next stretch of sound, -1..1. */
    void fill(short[] out) {
        int[] lv = levels;
        boolean[] mu = muted;
        boolean dr = drift;
        for (int i = 0; i < out.length; i++) {
            double t = n++ / (double) SR;
            boolean tick = (n & 255) == 0;                            // gains glide; worked out now and then
            float v = 0;
            for (int k = 0; k < layers.length; k++) {
                if (tick) {
                    boolean off = lv == null || k >= lv.length || (mu != null && k < mu.length && mu[k]);
                    float want = off ? 0 : level(lv[k]);
                    if (dr && want > 0) want *= (float) Math.pow(2, 0.7 * Math.sin(6.2832 * t / period[k] + phase[k]));
                    g[k] += (want - g[k]) * 0.03f;
                }
                float s = layers[k].next();                           // always run, so events stay spread out
                if (g[k] > 0.001f) v += g[k] * s;
            }
            v *= TRIM[scene];
            if (rainUnder != null) v += 0.55f * RAIN_TRIM * rainUnder.next();
            gain += (target - gain) * 0.0002f;
            v *= gain;
            // a limiter: when a loud mix (every layer up) goes over, it is turned down smoothly, then lets go
            float a = Math.abs(v);
            env = a > env ? env + (a - env) * 0.05f : env * 0.99995f;
            if (env > 0.7f) v *= 0.7f / env;
            v = (float) Math.tanh(v);                                // and a soft ceiling, never a hard clip
            out[i] = (short) (Math.max(-1f, Math.min(1f, v)) * 32000);
        }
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

    /** One short sound on top: a crackle (noise), a drop (a chirp) or a clack (a thump). Used by Layer. */
    static final class Burst {
        int left, len, kind;                    // kind 0 noise, 1 bright noise, 2 chirp, 3 thump
        float amp, f0, prev;
        double t;
    }

    /**
     * Desktop check: java Synth [scene|all] [seconds] [file.raw|-] [layer] plays the first preset (or one
     * layer alone at level 5), writes raw 16-bit mono, and prints how loud.
     */
    public static void main(String[] a) throws Exception {
        String[] which = a.length > 0 && !a[0].equals("all") ? new String[]{a[0]} : SCENES;
        int secs = a.length > 1 ? Integer.parseInt(a[1]) : 20;
        java.io.FileOutputStream f = a.length > 2 && !a[2].equals("-") ? new java.io.FileOutputStream(a[2]) : null;
        for (String s : which) {
            int sc = index(s);
            levels = parse(PRESETS[sc][0][1]);
            if (a.length > 3) { int only = Integer.parseInt(a[3]); for (int k = 0; k < levels.length; k++) levels[k] = k == only ? 5 : 0; }
            muted = new boolean[levels.length];
            Synth y = new Synth(s, false);
            y.gain = 1;
            for (int k = 0; k < y.g.length; k++) y.g[k] = level(levels[k]);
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
            System.out.printf("%-16s rms %.3f  peak %.2f%n", s + (a.length > 3 ? ":" + Layer.NAMES[sc][Integer.parseInt(a[3])] : ""),
                    Math.sqrt(sum / (secs * (double) SR)), peak / 32000.0);
        }
        if (f != null) f.close();
    }
}
