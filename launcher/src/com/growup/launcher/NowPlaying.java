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
     * Lyrics printed sideways in the strip of paper beside the cover (reading bottom to top): the line
     * being sung in reverse print nearest the cover, the next ones fading out to the edge. Tap it (or
     * select it with the D-pad) for the full lyrics. Drawn over the cover's box; touches on the cover
     * itself fall through to it.
     */
    static final class SideLyrics extends View {
        private final View art;
        private final float d;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
                frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Lyrics.Song song;
        private int index = -2;

        SideLyrics(Context c, View art, float d) {
            super(c);
            this.art = art;
            this.d = d;
            ink.setColor(0xFF111111);
            text.setTypeface(Fonts.mono(c));
            text.setTextSize(11.5f * c.getResources().getDisplayMetrics().scaledDensity);
            frame.setColor(0xFF111111);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(2.2f * d);
            setFocusable(true);
            setClickable(true);
        }

        /** How wide the paper beside the cover is, in px (0 until laid out). */
        int gutter() {
            return art.getWidth() == 0 ? 0 : getWidth() - art.getRight() - (int) (6 * d);
        }

        void set(Lyrics.Song s, int i) {
            if (s == song && i == index) return;
            song = s;
            index = i;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && e.getX() < art.getRight()) return false;
            return super.onTouchEvent(e);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (song == null || song.lines.isEmpty() || art.getWidth() == 0) return;
            float x0 = art.getRight() + 6 * d, x1 = getWidth(), top = art.getTop(), bottom = art.getBottom();
            float lineW = text.getTextSize() * 1.5f;
            int cols = (int) Math.min(4, Math.floor((x1 - x0) / lineW));
            if (cols < 1) return;
            float room = bottom - top - 12 * d;
            int first = Math.max(0, index);
            for (int k = 0; k < cols && first + k < song.lines.size(); k++) {
                float xl = x0 + k * lineW;
                boolean cur = k == 0 && index >= 0;
                String t = song.lines.get(first + k).text;
                CharSequence fit = android.text.TextUtils.ellipsize(t, new android.text.TextPaint(text), room,
                        android.text.TextUtils.TruncateAt.END);
                if (cur) {
                    c.drawRect(xl, top, xl + lineW - 2 * d, bottom, ink);
                    text.setColor(0xFFFFFFFF);
                    text.setFakeBoldText(true);
                } else {
                    text.setColor(k <= 1 ? 0xFF111111 : 0xFF8A8A8A);
                    text.setFakeBoldText(false);
                }
                c.save();
                c.translate(xl, bottom);
                c.rotate(-90);
                // after the turn, x runs up the page and y runs right across the column
                float base = (lineW - 2 * d) / 2 - (text.descent() + text.ascent()) / 2;
                c.drawText(fit.toString(), 6 * d, base, text);
                c.restore();
            }
            if (isFocused() || isPressed())
                c.drawRect(x0 - 3 * d, top - 3 * d, Math.min(x1 - d, x0 + cols * lineW + 1 * d), bottom + 3 * d, frame);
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
