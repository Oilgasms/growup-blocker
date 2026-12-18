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

import java.util.Arrays;

/**
 * TUNER: standard guitar tuning. Play a string: it finds the nearest one, the needle shows how far off you
 * are, and the drawn string is wavy when you're out and goes straight when you're in tune. A few updates a
 * second, which is all e-ink wants.
 */
public class TunerActivity extends ToolActivity {
    static final String[] NAMES = {"E", "A", "D", "G", "B", "e"};
    static final double[] HZ = {82.41, 110.00, 146.83, 196.00, 246.94, 329.63};
    private static final int ASK = 12, SR = 44100, N = 4096, TAU_MAX = 900;   // ~49 Hz floor: drop-D fits

    private Gauge gauge;
    private volatile boolean run;
    private Thread worker;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        top("Tuner", "standard · E A D G B E · play one string");
        gauge = new Gauge(this, d);
        gauge.setFocusable(true);
        body.addView(gauge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (330 * d)));
        para("Hold the phone near the guitar. Within ±3 cents the string goes straight: that's in tune.", FADE, 9.5f);
        gauge.requestFocus();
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
        short[] pcm = new short[N];
        float[] x = new float[N];
        double[] recent = new double[3];
        int nr = 0;
        long lastDraw = 0, lastHeard = 0;
        while (run) {
            int got = 0;
            while (got < N && run) {
                int n = ar.read(pcm, got, N - got);
                if (n <= 0) break;
                got += n;
            }
            if (got < N) continue;
            double rms = 0;
            for (int i = 0; i < N; i++) { x[i] = pcm[i] / 32768f; rms += x[i] * x[i]; }
            rms = Math.sqrt(rms / N);
            double f = rms > 0.006 ? yin(x) : -1;
            long now = System.currentTimeMillis();
            if (f > 0) {
                recent[nr++ % 3] = f;
                lastHeard = now;
            }
            if (now - lastDraw < 180) continue;               // ~5 updates a second
            lastDraw = now;
            final double show;
            if (now - lastHeard > 1200) { show = -1; nr = 0; }
            else {
                double[] r = Arrays.copyOf(recent, Math.min(nr, 3));
                Arrays.sort(r);
                show = r[r.length / 2];
            }
            h.post(() -> gauge.set(show));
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

    /** Big note, a needle from -50 to +50 cents, the string, and the six strings with the live one boxed. */
    static final class Gauge extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private double hz = -1;
        private int string = -1;
        private double cents;

        Gauge(Context c, float d) {
            super(c);
            this.d = d;
            ink.setColor(INK);
            ink.setStrokeCap(Paint.Cap.ROUND);
            t.setColor(INK);
            t.setTextAlign(Paint.Align.CENTER);
        }

        void set(double f) {
            hz = f;
            if (f > 0) {
                double best = 1e9;
                for (int i = 0; i < HZ.length; i++) {
                    double c = 1200 * Math.log(f / HZ[i]) / Math.log(2);
                    if (Math.abs(c) < Math.abs(best)) { best = c; string = i; }
                }
                cents = Math.max(-50, Math.min(50, best));
                if (Math.abs(best) > 300) string = -1;        // nowhere near a string
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), cx = w / 2;
            boolean live = hz > 0 && string >= 0;
            boolean inTune = live && Math.abs(cents) <= 3;
            // the six strings
            float chip = Math.min(w / 6.5f, 44 * d), y0 = 8 * d;
            t.setTypeface(Fonts.monoBold(getContext()));
            t.setTextSize(15 * d);
            for (int i = 0; i < 6; i++) {
                float x = cx + (i - 2.5f) * chip;
                boolean on = live && i == string;
                ink.setStyle(on ? Paint.Style.FILL : Paint.Style.STROKE);
                ink.setStrokeWidth(1.5f * d);
                c.drawRect(x - chip * 0.4f, y0, x + chip * 0.4f, y0 + chip * 0.8f, ink);
                t.setColor(on ? PAPER : INK);
                c.drawText(NAMES[i], x, y0 + chip * 0.55f, t);
            }
            t.setColor(INK);
            // the note
            float ny = y0 + chip + 74 * d;
            t.setTypeface(Fonts.display(getContext()));
            t.setTextSize(78 * d);
            c.drawText(live ? NAMES[string] : "–", cx, ny, t);
            t.setTypeface(Fonts.mono(getContext()));
            t.setTextSize(11 * d);
            t.setColor(inTune ? INK : FADE);
            String line = !live ? "play a string" : inTune ? "✓ in tune" :
                    String.format(java.util.Locale.US, "%.1f Hz · %+d cents · %s", hz, (int) Math.round(cents), cents < 0 ? "tighten ↑" : "loosen ↓");
            c.drawText(line, cx, ny + 22 * d, t);
            t.setColor(INK);
            // the needle
            float gy = ny + 100 * d, r = Math.min(w * 0.42f, 120 * d);
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(1.5f * d);
            for (int k = -50; k <= 50; k += 10) {
                double a = Math.toRadians(-90 + k * 1.2);
                float in = k == 0 ? 0.78f : 0.86f;
                c.drawLine(cx + (float) Math.cos(a) * r * in, gy + (float) Math.sin(a) * r * in,
                        cx + (float) Math.cos(a) * r, gy + (float) Math.sin(a) * r, ink);
            }
            t.setTextSize(8 * d);
            t.setColor(FADE);
            c.drawText("♭", cx - r * 0.95f, gy - r * 0.45f, t);
            c.drawText("♯", cx + r * 0.95f, gy - r * 0.45f, t);
            t.setColor(INK);
            double a = Math.toRadians(-90 + (live ? cents : 0) * 1.2);
            ink.setStrokeWidth(3 * d);
            ink.setColor(live ? (inTune ? INK : RED) : LINE);
            c.drawLine(cx, gy, cx + (float) Math.cos(a) * r * 0.92f, gy + (float) Math.sin(a) * r * 0.92f, ink);
            ink.setColor(INK);
            ink.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, gy, 4 * d, ink);
            // the string: wavy when off, straight when in tune
            float sy = gy + 34 * d, x0 = 16 * d, x1 = w - 16 * d;
            float amp = live ? (float) Math.min(10 * d, Math.abs(cents) / 50 * 10 * d + (inTune ? 0 : 1.5f * d)) : 0;
            Path p = new Path();
            p.moveTo(x0, sy);
            for (float x = x0; x <= x1; x += 2 * d) {
                float u = (x - x0) / (x1 - x0);
                p.lineTo(x, sy + (float) (Math.sin(u * Math.PI * 9) * Math.sin(u * Math.PI) * amp));
            }
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(live && inTune ? 2.5f * d : 1.5f * d);
            c.drawPath(p, ink);
            ink.setStyle(Paint.Style.FILL);
            c.drawRect(x0 - 4 * d, sy - 6 * d, x0, sy + 6 * d, ink);
            c.drawRect(x1, sy - 6 * d, x1 + 4 * d, sy + 6 * d, ink);
        }
    }
}
