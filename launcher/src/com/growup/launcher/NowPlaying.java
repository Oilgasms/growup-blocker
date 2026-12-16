package com.growup.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.view.View;

/**
 * The now-playing sheet's pieces: the cover printed like a receipt camera would (1-bit, in round
 * thermal dots), and the dotted progress bar.
 */
final class NowPlaying {
    private NowPlaying() {}

    private static String lastKey;
    private static Bitmap lastPrint;

    /** The cover art from the session, or null. */
    static Bitmap cover(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        if (md == null) return null;
        String[] keys = {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON};
        for (String k : keys) {
            try {
                Bitmap b = md.getBitmap(k);
                if (b != null && b.getWidth() > 8) return b;
            } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * The cover as a dot print: scaled to `cells` dots across, Floyd–Steinberg dithered to black and white,
     * each black cell drawn as a round dot `px` wide. Cached per track.
     */
    static Bitmap print(Bitmap src, String key, int cells, int px) {
        if (src == null) return null;
        if (key != null && key.equals(lastKey) && lastPrint != null) return lastPrint;
        int w = cells, h = Math.max(8, Math.round(src.getHeight() * (cells / (float) src.getWidth())));
        Bitmap s = Bitmap.createScaledBitmap(src.copy(Bitmap.Config.ARGB_8888, false), w, h, true);
        int[] p = new int[w * h];
        s.getPixels(p, 0, w, 0, 0, w, h);
        float[] g = new float[w * h];
        float lo = 255, hi = 0;
        for (int i = 0; i < p.length; i++) {
            float l = 0.299f * Color.red(p[i]) + 0.587f * Color.green(p[i]) + 0.114f * Color.blue(p[i]);
            g[i] = l;
            lo = Math.min(lo, l);
            hi = Math.max(hi, l);
        }
        float span = Math.max(48, hi - lo);                       // stretch the contrast, like a thermal head
        for (int i = 0; i < g.length; i++) g[i] = Math.max(0, Math.min(255, (g[i] - lo) * 255 / span * 1.05f));

        Bitmap out = Bitmap.createBitmap(w * px, h * px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFFFFFF);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(0xFF111111);
        float r = px * 0.62f;                                     // a touch over half: neighbours just touch
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float old = g[i], nw = old < 128 ? 0 : 255, e = old - nw;
            if (nw == 0) c.drawCircle(x * px + px / 2f, y * px + px / 2f, r, dot);
            if (x + 1 < w) g[i + 1] += e * 7 / 16;
            if (y + 1 < h) {
                if (x > 0) g[i + w - 1] += e * 3 / 16;
                g[i + w] += e * 5 / 16;
                if (x + 1 < w) g[i + w + 1] += e / 16;
            }
        }
        lastKey = key;
        lastPrint = out;
        return out;
    }

    /** With no cover: a printed square of fine dots with a note in the middle. */
    static Bitmap blank(int cells, int px) {
        int w = cells;
        Bitmap out = Bitmap.createBitmap(w * px, w * px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFFFFFF);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(0xFF111111);
        float mid = w / 2f;
        for (int y = 0; y < w; y++) for (int x = 0; x < w; x++) {
            boolean edge = x < 2 || y < 2 || x >= w - 2 || y >= w - 2;
            double dx = x - mid, dy = y - mid;
            boolean note = Math.hypot(dx + w * 0.08, dy - w * 0.16) < w * 0.11           // the note's head
                    || (x > mid + w * 0.01 && x < mid + w * 0.05 && y > mid - w * 0.3 && y < mid + w * 0.16) // stem
                    || (x > mid + w * 0.01 && x < mid + w * 0.2 && y > mid - w * 0.3 && y < mid - w * 0.22); // flag
            boolean screen = (x + y) % 4 == 0 && (x % 2 == 0);
            if (edge || note || screen) c.drawCircle(x * px + px / 2f, y * px + px / 2f, px * (note || edge ? 0.62f : 0.35f), dot);
        }
        return out;
    }

    /** Where the track is now, in ms (counting on from the last update while playing). */
    static long position(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        if (s == null) return 0;
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0)
            pos += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        return Math.max(0, pos);
    }

    static long duration(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        return md == null ? 0 : Math.max(0, md.getLong(MediaMetadata.METADATA_KEY_DURATION));
    }

    static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** ●●●●●●●○○○○○: a row of printed dots, filled up to how far through the track. */
    static final class DotBar extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private float done;

        DotBar(Context c, float d) {
            super(c);
            this.d = d;
            ink.setColor(0xFF111111);
            ring.setColor(0xFF111111);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Math.max(1, 0.8f * d));
        }

        void set(float f) {
            f = Math.max(0, Math.min(1, f));
            if (Math.abs(f - done) < 0.001f) return;
            done = f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float gap = 6.5f * d, r = 1.9f * d, cy = getHeight() / 2f;
            int n = Math.max(2, (int) ((getWidth() - 2 * r) / gap) + 1);
            float step = (getWidth() - 2 * r) / (n - 1);
            int filled = Math.round(done * (n - 1));
            for (int i = 0; i < n; i++) {
                float cx = r + i * step;
                if (i == filled) c.drawCircle(cx, cy, r * 1.7f, ink);          // the play head
                else if (i < filled) c.drawCircle(cx, cy, r, ink);
                else c.drawCircle(cx, cy, r * 0.8f, ring);
            }
        }
    }

    /** The cover at the largest size that fits its box, keeping its shape (padding and border included). */
    static final class FitArt extends android.widget.ImageView {
        FitArt(Context c) { super(c); }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws), h = MeasureSpec.getSize(hs);
            int padW = getPaddingLeft() + getPaddingRight(), padH = getPaddingTop() + getPaddingBottom();
            android.graphics.drawable.Drawable dr = getDrawable();
            float ratio = dr == null || dr.getIntrinsicWidth() <= 0 ? 1f : dr.getIntrinsicHeight() / (float) dr.getIntrinsicWidth();
            int iw = Math.max(0, w - padW), ih = Math.round(iw * ratio);
            if (h > 0 && ih > h - padH) { ih = Math.max(0, h - padH); iw = Math.round(ih / ratio); }
            setMeasuredDimension(iw + padW, ih + padH);
        }
    }

    /**
     * Lyrics printed sideways in the paper either side of the cover (reading bottom to top): on the right,
     * the line being sung in reverse print and the next one after it; on the left, the two just gone, in
     * grey. Outward from the cover is further in time. Up to two lines a side, as many as fit. A line too
     * long for the cover's height prints smaller, and if it still doesn't fit it's cut short with "…",
     * so it never spills past the cover. Tap either side (or select it with the D-pad) for the full lyrics.
     * Touches on the cover itself fall through to it.
     */
    static final class SideLyrics extends View {
        private final View art;
        private final float d, big, small;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint text = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Typeface regular, bold;
        private Lyrics.Song song;
        private int index = -2;

        SideLyrics(Context c, View art, float d) {
            super(c);
            this.art = art;
            this.d = d;
            float sp = c.getResources().getDisplayMetrics().scaledDensity;
            big = 11.5f * sp;
            small = 9.5f * sp;
            regular = Fonts.mono(c);
            bold = Fonts.monoBold(c);
            ink.setColor(0xFF111111);
            frame.setColor(0xFF111111);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(2.2f * d);
            setFocusable(true);
            setClickable(true);
        }

        private float col() { return big * 1.5f; }

        /** How many lines fit on the right of the cover (0 until laid out). */
        int fits() {
            if (art.getWidth() == 0) return 0;
            return (int) Math.min(2, Math.floor((getWidth() - art.getRight() - 6 * d) / col()));
        }

        void set(Lyrics.Song s, int i) {
            if (s == song && i == index) return;
            song = s;
            index = i;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    && e.getX() >= art.getLeft() && e.getX() <= art.getRight()) return false;
            return super.onTouchEvent(e);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (song == null || song.lines.isEmpty() || art.getWidth() == 0) return;
            float w = col(), top = art.getTop(), bottom = art.getBottom();
            int right = fits(), left = (int) Math.min(2, Math.floor((art.getLeft() - 6 * d) / w));
            // right: the line being sung, then the next (before the first line: the first two)
            int now = Math.max(0, index);
            for (int k = 0; k < right && now + k < song.lines.size(); k++)
                line(c, art.getRight() + 6 * d + k * w, top, bottom, song.lines.get(now + k).text, k == 0 && index >= 0, k > 0);
            // left: the ones gone by, the latest nearest the cover
            for (int k = 0; k < left && index - 1 - k >= 0; k++)
                line(c, art.getLeft() - 6 * d - (k + 1) * w, top, bottom, song.lines.get(index - 1 - k).text, false, true);
            if (isFocused() || isPressed()) {
                float g = 3 * d;
                if (right > 0) c.drawRect(art.getRight() + 6 * d - g, top - g, art.getRight() + 6 * d + right * w + g, bottom + g, frame);
                if (left > 0) c.drawRect(art.getLeft() - 6 * d - left * w - g, top - g, art.getLeft() - 6 * d + g, bottom + g, frame);
            }
        }

        /** One line, sideways, in the column starting at x: shrunk to fit if long, then cut short. */
        private void line(Canvas c, float x, float top, float bottom, String t, boolean current, boolean grey) {
            float w = col(), room = bottom - top - 12 * d;
            text.setTypeface(current ? bold : regular);
            text.setTextSize(big);
            if (text.measureText(t) > room) text.setTextSize(small);
            CharSequence fit = android.text.TextUtils.ellipsize(t, text, room, android.text.TextUtils.TruncateAt.END);
            if (current) {
                c.drawRect(x, top, x + w - 2 * d, bottom, ink);
                text.setColor(0xFFFFFFFF);
            } else {
                text.setColor(grey ? 0xFF8A8A8A : 0xFF111111);
            }
            c.save();
            c.clipRect(x, top, x + w, bottom);                          // the rule: nothing spills past the cover
            c.translate(x, bottom);
            c.rotate(-90);
            // after the turn, x runs up the page and y runs right across the column
            float base = (w - 2 * d) / 2 - (text.descent() + text.ascent()) / 2;
            c.drawText(fit.toString(), 6 * d, base, text);
            c.restore();
        }

        @Override
        protected void onFocusChanged(boolean f, int dir, android.graphics.Rect prev) {
            super.onFocusChanged(f, dir, prev);
            invalidate();
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }
}
