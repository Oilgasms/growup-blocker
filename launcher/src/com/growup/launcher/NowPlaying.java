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
        return print(src, key, cells, px, 1f, 0f);
    }

    /**
     * The same, with a tone curve (gamma under 1 lifts the shadows) and a touch of sharpening
     * (0 = none) so photos keep their detail in dots.
     */
    static Bitmap print(Bitmap src, String key, int cells, int px, float gamma, float sharpen) {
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
        boolean photo = sharpen > 0;
        if (photo) {                                              // photos: ignore the odd glint or deep shadow
            float[] sorted = g.clone();
            java.util.Arrays.sort(sorted);
            lo = sorted[(int) (sorted.length * 0.01f)];
            hi = sorted[Math.max(0, (int) (sorted.length * 0.99f) - 1)];
        }
        float span = Math.max(48, hi - lo);                       // stretch the contrast, like a thermal head
        for (int i = 0; i < g.length; i++) g[i] = Math.max(0, Math.min(255, (g[i] - lo) * 255 / span * (photo ? 1f : 1.05f)));
        if (gamma != 1f)
            for (int i = 0; i < g.length; i++) g[i] = 255f * (float) Math.pow(g[i] / 255f, gamma);
        if (sharpen > 0) {                                        // unsharp mask: edges and faces stay legible
            float[] b = new float[g.length];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                float sum = 0;
                int n = 0;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    sum += g[yy * w + xx];
                    n++;
                }
                b[y * w + x] = sum / n;
            }
            for (int i = 0; i < g.length; i++) g[i] = Math.max(0, Math.min(255, g[i] + sharpen * (g[i] - b[i])));
        }

        Bitmap out = Bitmap.createBitmap(w * px, h * px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFFFFFF);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(0xFF111111);
        float r = px * (photo ? 0.52f : 0.62f);                   // a touch over half: neighbours just touch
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
        if (key != null) {                                        // only the cover is remembered here
            lastKey = key;
            lastPrint = out;
        }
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
     * the line being sung in bold, marked ▸, and the next one after it; on the left, the two just gone, in
     * grey. Outward from the cover is further in time. Up to two lines a side, as many as fit. A line too
     * long for one column wraps onto the second (and the other line on that side waits its turn); too long
     * even for two, it prints smaller, then is cut short with "…". Nothing ever spills past the cover.
     * When the song moves on a line, everything slides along a column. Tap either side (or select it with
     * the D-pad) for the full lyrics.
     * Touches on the cover itself fall through to it.
     */
    static final class SideLyrics extends View {
        private final View art;
        private final float d, big, small;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), frame = new Paint(Paint.ANTI_ALIAS_FLAG),
                dash = new Paint(Paint.ANTI_ALIAS_FLAG);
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
            dash.setColor(0xFF8A8A8A);
            dash.setStrokeWidth(Math.max(1f, d));
            setFocusable(true);
            setClickable(true);
        }

        private float col() { return big * 1.5f; }

        /** The room to keep clear each side of the cover so the lyrics always have their two columns. */
        static int gutter(Context c) {
            float sp = c.getResources().getDisplayMetrics().scaledDensity, d = c.getResources().getDisplayMetrics().density;
            return (int) Math.ceil(2 * 11.5f * sp * 1.5f + 8 * d);
        }

        /** How many lines fit on the right of the cover (0 until laid out). */
        int fits() {
            if (art.getWidth() == 0) return 0;
            return (int) Math.min(2, Math.floor((getWidth() - art.getRight() - 6 * d) / col()));
        }

        private android.animation.ValueAnimator slide;
        private float slid = 1f;                                   // 0 → 1 as the lines move along

        void set(Lyrics.Song s, int i) {
            if (s == song && i == index) return;
            boolean next = s == song && i == index + 1 && index >= -1 && isShown();
            song = s;
            index = i;
            if (slide != null) slide.cancel();
            if (next) {                                            // one line on: slide everything along
                slide = android.animation.ValueAnimator.ofFloat(0f, 1f);
                slide.setDuration(320);
                slide.setInterpolator(new android.view.animation.DecelerateInterpolator());
                slide.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    public void onAnimationUpdate(android.animation.ValueAnimator va) {
                        slid = (Float) va.getAnimatedValue();
                        invalidate();
                    }
                });
                slid = 0f;
                slide.start();
            } else {
                slid = 1f;
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (slide != null) slide.cancel();
        }

        @Override
        public boolean onTouchEvent(android.view.MotionEvent e) {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                    && e.getX() >= art.getLeft() && e.getX() <= art.getRight()) return false;
            return super.onTouchEvent(e);
        }

        /** A lyric line laid out sideways: one column, or two when it's too long for one. */
        private final class Block {
            String[] parts;
            float size;
            boolean current, grey;
        }

        /**
         * Lay the line out in up to `cols` columns of `room` length: whole in one at full size if it fits;
         * else (with two columns to spare) wrapped onto two; else smaller; and at the last, cut short with "…".
         */
        private Block block(String t, int cols, float room, boolean current, boolean grey) {
            Block b = new Block();
            if (current) t = "\u25B8 " + t;                          // ▸ the line being sung, like a receipt's item marker
            b.current = current;
            b.grey = grey;
            text.setTypeface(current ? bold : regular);
            for (float size : new float[]{big, small}) {
                text.setTextSize(size);
                b.size = size;
                if (text.measureText(t) <= room) { b.parts = new String[]{t}; return b; }
                if (cols >= 2) {
                    String[] two = wrap(t, room);
                    if (two != null) { b.parts = two; return b; }
                }
            }
            text.setTextSize(small);                                // still too long: cut it short
            if (cols >= 2) {
                String[] w = wrapLoose(t, room);
                w[1] = android.text.TextUtils.ellipsize(w[1], text, room, android.text.TextUtils.TruncateAt.END).toString();
                b.parts = w;
            } else {
                b.parts = new String[]{android.text.TextUtils.ellipsize(t, text, room, android.text.TextUtils.TruncateAt.END).toString()};
            }
            return b;
        }

        /** Split at a space so both halves fit `room` (at the text paint's size), or null. */
        private String[] wrap(String t, float room) {
            String[] w = wrapLoose(t, room);
            return w[1].isEmpty() || text.measureText(w[1]) > room ? null : w;
        }

        private String[] wrapLoose(String t, float room) {
            int cut = -1;
            for (int i = t.indexOf(' '); i > 0; i = t.indexOf(' ', i + 1)) {
                if (text.measureText(t, 0, i) <= room) cut = i; else break;
            }
            if (cut < 0) {                                          // one long word: break it where it fills up
                int n = text.breakText(t, true, room, null);
                return new String[]{t.substring(0, Math.max(1, n)), t.substring(Math.max(1, n)).trim()};
            }
            return new String[]{t.substring(0, cut), t.substring(cut + 1).trim()};
        }

        /** The inner line takes both columns if it needs them (and the other line waits); else one each. */
        private java.util.List<Block> side(int cols, float room, int inner, int step, boolean currentFirst, boolean grey) {
            java.util.List<Block> out = new java.util.ArrayList<Block>();
            if (cols <= 0 || inner < 0 || inner >= song.lines.size()) return out;
            Block first = block(song.lines.get(inner).text, cols, room, currentFirst, grey);
            out.add(first);
            int other = inner + step;
            if (cols - first.parts.length >= 1 && other >= 0 && other < song.lines.size())
                out.add(block(song.lines.get(other).text, 1, room, false, true));
            return out;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (song == null || song.lines.isEmpty() || art.getWidth() == 0) return;
            float w = col(), top = art.getTop(), bottom = art.getBottom(), room = bottom - top - 12 * d;
            int right = fits(), left = (int) Math.min(2, Math.floor((art.getLeft() - 6 * d) / w));
            float rx = art.getRight() + 6 * d, lx = art.getLeft() - 6 * d;
            float shift = (1 - slid) * w;                             // mid-slide: everything still a column to the right
            // right: the line being sung (or, before the first, the first), then the next
            java.util.List<Block> rb = side(right, room, Math.max(0, index), 1, index >= 0, false);
            c.save();
            c.clipRect(rx, top, rx + right * w, bottom);
            float x = rx + shift;
            for (Block b : rb) { draw(c, b, x, top, bottom); x += b.parts.length * w; }
            c.restore();
            // left: the ones gone by, the latest nearest the cover
            java.util.List<Block> lb = side(left, room, index - 1, -1, false, true);
            c.save();
            c.clipRect(lx - left * w, top, lx, bottom);
            x = lx + shift;
            for (Block b : lb) { x -= b.parts.length * w; draw(c, b, x, top, bottom); }
            c.restore();
            float y = top;                                           // perforations: the lyrics are torn off the cover
            while (y < bottom) {
                float e = Math.min(bottom, y + 3 * d);
                if (right > 0) c.drawLine(rx - 3 * d, y, rx - 3 * d, e, dash);
                if (left > 0) c.drawLine(lx + 3 * d, y, lx + 3 * d, e, dash);
                y += 7 * d;
            }
            if (isFocused() || isPressed()) {
                float g = 3 * d;
                if (right > 0) c.drawRect(rx - g, top - g, rx + right * w + g, bottom + g, frame);
                if (left > 0) c.drawRect(lx - left * w - g, top - g, lx + g, bottom + g, frame);
            }
        }

        /** One line, sideways, from x: its columns left to right, read bottom to top. */
        private void draw(Canvas c, Block b, float x, float top, float bottom) {
            float w = col();
            text.setTypeface(b.current ? bold : regular);
            text.setTextSize(b.size);
            text.setColor(b.grey ? 0xFF8A8A8A : 0xFF111111);
            float base = (w - 2 * d) / 2 - (text.descent() + text.ascent()) / 2;
            for (int k = 0; k < b.parts.length; k++) {
                c.save();
                c.clipRect(x + k * w, top, x + (k + 1) * w, bottom);       // the rule: nothing spills past the cover
                c.translate(x + k * w, bottom);
                c.rotate(-90);
                c.drawText(b.parts[k], 6 * d, base, text);
                c.restore();
            }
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
