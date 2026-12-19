package com.growup.launcher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;

/**
 * TUNER: standard guitar tuning or one of the usual alternates (◂ ▸ on the tuning line). Play a string: it finds the nearest one, the needle shows how far off you
 * are, and the drawn string is wavy when you're out and goes straight when you're in tune. A few updates a
 * second, which is all e-ink wants.
 */
public class TunerActivity extends ToolActivity {
    /** name, then the six strings low to high as MIDI notes (E2 = 40). */
    static final Object[][] TUNINGS = {
            {"standard", new int[]{40, 45, 50, 55, 59, 64}},
            {"drop D", new int[]{38, 45, 50, 55, 59, 64}},
            {"half step down", new int[]{39, 44, 49, 54, 58, 63}},
            {"whole step down", new int[]{38, 43, 48, 53, 57, 62}},
            {"drop C", new int[]{36, 43, 48, 53, 57, 62}},
            {"DADGAD", new int[]{38, 45, 50, 55, 57, 62}},
            {"open G", new int[]{38, 43, 50, 55, 59, 62}},
            {"open D", new int[]{38, 45, 50, 54, 57, 62}},
            {"open E", new int[]{40, 47, 52, 56, 59, 64}},
            {"open C", new int[]{36, 43, 48, 55, 60, 64}},
    };
    private static final String[] NOTE = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
    static String[] NAMES = new String[6];
    static double[] HZ = new double[6];
    private int tuning;
    private TextView tuningRow, hearRow;

    private void showHear() {
        if (hearRow == null) return;
        StringBuilder b = new StringBuilder("◂  ");
        for (int i = 0; i < 6; i++) b.append(i == hear ? "[" + NAMES[i] + "]" : " " + NAMES[i] + " ");
        hearRow.setText(b.append("  ▸").toString());
    }

    /** Plays string i, plucked (Karplus-Strong), so you can tune by ear too. */
    private void pluck(final int i) {
        hear = i;
        showHear();
        if (gauge != null) gauge.plucked(i);
        quietUntil = System.currentTimeMillis() + 2300;
        new Thread(() -> {
            int sr = 22050, len = (int) (sr * 2.0);
            short[] out = new short[len];
            int period = Math.max(2, (int) Math.round(sr / HZ[i]));
            float[] ring = new float[period];
            java.util.Random r = new java.util.Random();
            for (int k = 0; k < period; k++) ring[k] = r.nextFloat() * 2 - 1;
            int at = 0;
            for (int n = 0; n < len; n++) {
                int nx = (at + 1) % period;
                float v = ring[at];
                ring[at] = 0.4985f * (ring[at] + ring[nx]);
                at = nx;
                float fade = n > len - 2000 ? (len - n) / 2000f : 1;
                out[n] = (short) (v * 0.6f * fade * 32000);
            }
            try {
                android.media.AudioTrack t = new android.media.AudioTrack.Builder()
                        .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(sr)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(len * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build();
                t.write(out, 0, len);
                t.play();
                Thread.sleep(2100);
                t.release();
            } catch (Exception ignored) {}
        }, "pluck").start();
    }

    /** Loads tuning i: string names (the top string lower case when it matches the bottom) and pitches. */
    private void use(int i) {
        tuning = (i + TUNINGS.length) % TUNINGS.length;
        getSharedPreferences("tuner", MODE_PRIVATE).edit().putInt("tuning", tuning).apply();
        int[] m = (int[]) TUNINGS[tuning][1];
        for (int k = 0; k < 6; k++) {
            NAMES[k] = NOTE[m[k] % 12];
            HZ[k] = 440 * Math.pow(2, (m[k] - 69) / 12.0);
        }
        if (NAMES[5].equals(NAMES[0])) NAMES[5] = NAMES[5].toLowerCase(java.util.Locale.US);
        StringBuilder sb = new StringBuilder();
        for (String n : NAMES) sb.append(sb.length() == 0 ? "" : " ").append(n.toUpperCase(java.util.Locale.US));
        sub(TUNINGS[tuning][0] + " · " + sb + " · play one string");
        if (tuningRow != null) tuningRow.setText("◂  " + TUNINGS[tuning][0] + "  ▸");
        if (gauge != null) gauge.set(-1, 0);
    }
    private static final int ASK = 12, SR = 44100, N = 4096, TAU_MAX = 900;   // ~49 Hz floor: drop-D fits

    private Gauge gauge;
    private volatile long quietUntil;                          // don't tune to our own reference pluck
    private int hear;                                          // the string "hear a string" plays
    private volatile boolean run;
    private Thread worker;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        top("Tuner", "");
        gauge = new Gauge(this, d);
        body.addView(gauge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (330 * d)));
        label("TUNING");
        tuningRow = text(13, INK, true);
        tuningRow.setGravity(android.view.Gravity.CENTER);
        tuningRow.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        tuningRow.setOnClickListener(v -> use(tuning + 1));
        body.addView(dpad(tuningRow, "tuning"), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        use(getSharedPreferences("tuner", MODE_PRIVATE).getInt("tuning", 0));
        label("HEAR A STRING");
        hearRow = text(13, INK, true);
        hearRow.setGravity(android.view.Gravity.CENTER);
        hearRow.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        hearRow.setOnClickListener(v -> pluck(hear));
        body.addView(dpad(hearRow, "hear"), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        showHear();
        gauge.onString = this::pluck;
        para("◂ ▸ tuning · ◂ ▸ string, OK plays it · or tap a string box up top", FADE, 9.5f);
        tuningRow.requestFocus();
    }

    @Override
    public boolean onKeyDown(int k, android.view.KeyEvent e) {
        if (tuningRow != null && tuningRow.isFocused()) {
            if (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT) { use(tuning - 1); showHear(); return true; }
            if (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) { use(tuning + 1); showHear(); return true; }
        }
        if (hearRow != null && hearRow.isFocused()) {
            if (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT) { hear = (hear + 5) % 6; showHear(); return true; }
            if (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) { hear = (hear + 1) % 6; showHear(); return true; }
        }
        return super.onKeyDown(k, e);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK);
        else start();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req != ASK) return;
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) start();
        else toast("The tuner needs the microphone");
    }

    @Override
    protected void onPause() {
        super.onPause();
        run = false;
        if (worker != null) try { worker.join(500); } catch (InterruptedException ignored) {}
        worker = null;
    }

    private void start() {
        if (worker != null) return;
        run = true;
        worker = new Thread(this::listen);
        worker.start();
    }

    private void listen() {
        int min = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord ar;
        try {
            ar = new AudioRecord(MediaRecorder.AudioSource.MIC, SR, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, N * 4));
            ar.startRecording();
        } catch (Exception e) {
            h.post(() -> toast("Couldn't open the microphone"));
            return;
        }
        final int HOP = N / 2;                                 // a fresh look every half window: ~20 a second
        short[] pcm = new short[N];
        float[] x = new float[N];
        double[] recent = new double[3];
        int nr = 0, have = 0;
        long lastHeard = 0;
        while (run) {
            if (have == N) { System.arraycopy(pcm, HOP, pcm, 0, N - HOP); have = N - HOP; }
            while (have < N && run) {
                int n = ar.read(pcm, have, N - have);
                if (n <= 0) break;
                have += n;
            }
            if (have < N) continue;
            if (System.currentTimeMillis() < quietUntil) { h.post(() -> gauge.set(-1, 0)); continue; }   // our own pluck
            double rms = 0;
            for (int i = 0; i < N; i++) { x[i] = pcm[i] / 32768f; rms += x[i] * x[i]; }
            rms = Math.sqrt(rms / N);
            double f = rms > 0.006 ? yin(x) : -1;
            long now = System.currentTimeMillis();
            if (f > 0) {
                recent[nr++ % 3] = f;
                lastHeard = now;
            }
            final double show;
            if (now - lastHeard > 1200) { show = -1; nr = 0; }
            else {
                double[] r = Arrays.copyOf(recent, Math.min(nr, 3));
                Arrays.sort(r);
                show = r[r.length / 2];
            }
            final float loud = (float) Math.min(1, rms * 25);
            h.post(() -> gauge.set(show, loud));
        }
        try { ar.stop(); } catch (Exception ignored) {}
        ar.release();
    }

    /** YIN pitch estimate in Hz, or -1. */
    static double yin(float[] x) {
        int w = x.length - TAU_MAX;
        double[] dd = new double[TAU_MAX];
        for (int tau = 1; tau < TAU_MAX; tau++) {
            double s = 0;
            for (int j = 0; j < w; j++) { double q = x[j] - x[j + tau]; s += q * q; }
            dd[tau] = s;
        }
        dd[0] = 1;
        double run = 0;
        for (int tau = 1; tau < TAU_MAX; tau++) {
            run += dd[tau];
            dd[tau] = run == 0 ? 1 : dd[tau] * tau / run;
        }
        int lo = SR / 1000;                                   // nothing above 1 kHz
        for (int tau = lo; tau < TAU_MAX - 1; tau++) {
            if (dd[tau] < 0.15) {
                while (tau + 1 < TAU_MAX - 1 && dd[tau + 1] < dd[tau]) tau++;
                double a = dd[tau - 1], b = dd[tau], c = dd[tau + 1];
                double den = a - 2 * b + c;
                double t = tau + (den == 0 ? 0 : (a - c) / (2 * den));
                return SR / t;
            }
        }
        return -1;
    }

    /**
     * Big note, a needle on a spring from -50 to +50 cents, and a string that really vibrates: the further out
     * of tune, the faster its wobble (like the beating of two notes), slowing as you come in and going still
     * when you're there, with a ring around the note as it locks in. Six string boxes on top: tap one to hear it.
     */
    static final class Gauge extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private double hz = -1;
        private int string = -1, lastString = -1;
        private float target;                                  // cents heard
        private float needle, speed;                           // the needle, on a spring
        private float amp, loud, phase;                        // the string's wobble
        private long last, inTuneSince, lockAt = -1, pluckAt = -1;
        private int pluckString = -1;
        java.util.function.IntConsumer onString;
        private final Path p = new Path();
        private float chip, y0;

        Gauge(Context c, float d) {
            super(c);
            this.d = d;
            ink.setColor(INK);
            ink.setStrokeCap(Paint.Cap.ROUND);
            ink.setStrokeJoin(Paint.Join.ROUND);
            t.setColor(INK);
            t.setTextAlign(Paint.Align.CENTER);
        }

        void set(double f, float level) {
            hz = f;
            if (f > 0) {
                double best = 1e9;
                int s = -1;
                for (int i = 0; i < HZ.length; i++) {
                    double c = 1200 * Math.log(f / HZ[i]) / Math.log(2);
                    if (Math.abs(c) < Math.abs(best)) { best = c; s = i; }
                }
                string = Math.abs(best) > 300 ? -1 : s;       // nowhere near a string
                if (string != lastString) { inTuneSince = 0; lockAt = -1; lastString = string; }
                target = (float) Math.max(-50, Math.min(50, best));
                loud = Math.max(loud, level);
            }
            kick();
        }

        void plucked(int i) { pluckString = i; pluckAt = System.currentTimeMillis(); kick(); }

        private void kick() { if (last == 0) last = System.currentTimeMillis(); invalidate(); }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP && e.getY() < y0 + chip && onString != null) {
                int i = Math.round((e.getX() - getWidth() / 2f) / chip + 2.5f);
                if (i >= 0 && i < 6) onString.accept(i);
            }
            return true;
        }

        @Override
        protected void onDraw(Canvas c) {
            long now = System.currentTimeMillis();
            float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1000f);
            last = now;
            boolean live = hz > 0 && string >= 0;
            // the needle: a spring toward what's heard (back to the middle, greyed, when nothing is)
            float goal = live ? target : 0;
            speed += ((goal - needle) * 120f - speed * 16f) * dt;
            needle += speed * dt;
            boolean inTune = live && Math.abs(needle) <= 3 && Math.abs(target) <= 3;
            if (inTune) { if (inTuneSince == 0) inTuneSince = now; if (lockAt < 0 && now - inTuneSince > 250) lockAt = now; }
            else { inTuneSince = 0; if (!live || Math.abs(target) > 6) lockAt = -1; }
            // the string: its wobble beats faster the further out, and dies away with the note
            float wantAmp = live ? Math.min(1f, 0.12f + Math.abs(needle) / 40f) * (0.35f + 0.65f * loud) : 0;
            if (inTune) wantAmp = 0;
            amp += (wantAmp - amp) * Math.min(1, dt * 8);
            loud *= (float) Math.pow(0.35, dt);
            phase += dt * (float) (2 * Math.PI) * (0.6f + Math.abs(needle) / 5f);

            float w = getWidth(), cx = w / 2;
            // the six strings
            chip = Math.min(w / 6.5f, 44 * d);
            y0 = 8 * d;
            t.setTypeface(Fonts.monoBold(getContext()));
            t.setTextSize(15 * d);
            boolean ringing = pluckAt > 0 && now - pluckAt < 2000;
            for (int i = 0; i < 6; i++) {
                float x = cx + (i - 2.5f) * chip;
                boolean on = live && i == string, heard = ringing && i == pluckString;
                ink.setStyle(on ? Paint.Style.FILL : Paint.Style.STROKE);
                ink.setStrokeWidth((heard ? 3f : 1.5f) * d);
                ink.setColor(INK);
                c.drawRect(x - chip * 0.4f, y0, x + chip * 0.4f, y0 + chip * 0.8f, ink);
                t.setColor(on ? PAPER : INK);
                c.drawText(NAMES[i], x, y0 + chip * 0.55f, t);
            }
            t.setColor(INK);
            // the note, and a ring that opens around it as it locks in
            float ny = y0 + chip + 74 * d;
            t.setTypeface(Fonts.display(getContext()));
            t.setTextSize(78 * d);
            c.drawText(live ? NAMES[string] : ringing ? NAMES[pluckString] : "–", cx, ny, t);
            if (lockAt > 0) {
                float k = Math.min(1, (now - lockAt) / 450f);
                ink.setStyle(Paint.Style.STROKE);
                ink.setColor(INK);
                ink.setStrokeWidth((1 - k) * 5 * d + 1.5f * d);
                c.drawCircle(cx, ny - 27 * d, 46 * d + k * 10 * d, ink);
            }
            t.setTypeface(Fonts.mono(getContext()));
            t.setTextSize(11 * d);
            t.setColor(inTune ? INK : FADE);
            int cents = Math.round(needle);
            String line = ringing && !live ? "listen: " + NAMES[pluckString] + " · " + String.format(java.util.Locale.US, "%.1f Hz", HZ[pluckString])
                    : !live ? "play a string" : inTune ? "✓ in tune"
                    : String.format(java.util.Locale.US, "%.1f Hz · %+d cents · %s", hz, cents, needle < 0 ? "tighten ↑" : "loosen ↓");
            c.drawText(line, cx, ny + 22 * d, t);
            t.setColor(INK);
            // the dial
            float gy = ny + 100 * d, r = Math.min(w * 0.42f, 120 * d);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.5f * d);
            ink.setColor(INK);
            for (int k = -50; k <= 50; k += 5) {
                double a = Math.toRadians(-90 + k * 1.2);
                float in = k == 0 ? 0.76f : k % 10 == 0 ? 0.86f : 0.92f;
                c.drawLine(cx + (float) Math.cos(a) * r * in, gy + (float) Math.sin(a) * r * in,
                        cx + (float) Math.cos(a) * r, gy + (float) Math.sin(a) * r, ink);
            }
            ink.setStrokeWidth(4 * d);                            // the in-tune zone, ±3 cents, drawn heavy
            c.drawArc(cx - r * 1.04f, gy - r * 1.04f, cx + r * 1.04f, gy + r * 1.04f, -90 - 3.6f, 7.2f, false, ink);
            t.setTextSize(9 * d);
            t.setColor(FADE);
            c.drawText("♭", cx - r * 0.95f, gy - r * 0.45f, t);
            c.drawText("♯", cx + r * 0.95f, gy - r * 0.45f, t);
            t.setColor(INK);
            double a = Math.toRadians(-90 + Math.max(-52, Math.min(52, needle)) * 1.2);
            ink.setStrokeWidth((inTune ? 4.5f : 3f) * d);
            ink.setColor(live ? (inTune ? INK : RED) : LINE);
            c.drawLine(cx, gy, cx + (float) Math.cos(a) * r * 0.92f, gy + (float) Math.sin(a) * r * 0.92f, ink);
            ink.setColor(INK);
            ink.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, gy, (inTune ? 6 : 4) * d, ink);
            // the string, vibrating: a standing wave whose swing beats with how far out you are
            float sy = gy + 34 * d, x0 = 16 * d, x1 = w - 16 * d;
            float swing = amp * 11 * d * (float) Math.sin(phase * 6);
            float beat = 0.55f + 0.45f * (float) Math.cos(phase);
            p.reset();
            p.moveTo(x0, sy);
            int loops = 1 + (live ? string % 3 : 0);
            for (float x = x0; x <= x1; x += 2 * d) {
                float u = (x - x0) / (x1 - x0);
                float y = (float) (Math.sin(u * Math.PI * loops) * swing * beat
                        + Math.sin(u * Math.PI * 9 + phase * 3) * Math.sin(u * Math.PI) * amp * 2 * d);
                p.lineTo(x, sy + y);
            }
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(inTune ? 3f * d : 1.6f * d);
            c.drawPath(p, ink);
            ink.setStyle(Paint.Style.FILL);
            c.drawRect(x0 - 4 * d, sy - 6 * d, x0, sy + 6 * d, ink);
            c.drawRect(x1, sy - 6 * d, x1 + 4 * d, sy + 6 * d, ink);
            // keep moving while anything is: about 30 frames a second, then rest
            boolean moving = Math.abs(speed) > 0.2f || Math.abs(goal - needle) > 0.2f || amp > 0.01f
                    || (lockAt > 0 && now - lockAt < 500) || ringing;
            if (moving) postInvalidateDelayed(33); else last = 0;
        }
    }
}
