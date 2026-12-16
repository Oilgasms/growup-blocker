package com.growup.launcher;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The camera roll as a strip of film at the bottom of the desk: your latest photos and videos, printed
 * in the same dots as the album covers, with sprocket holes and an edge print (frame number, date,
 * and a video's length). Reads the phone's media library only; nothing leaves the phone.
 */
final class Roll {
    private Roll() {}

    static final int MAX = 24;

    static final class Item {
        long id;
        boolean video;
        long when;          // ms
        long dur;           // ms, videos only
        Uri uri;
    }

    static String[] permissions() {
        return Build.VERSION.SDK_INT >= 33
                ? new String[]{"android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO"}
                : new String[]{"android.permission.READ_EXTERNAL_STORAGE"};
    }

    static boolean allowed(Context c) {
        if (Build.VERSION.SDK_INT >= 34
                && c.checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED)
            return true;
        for (String p : permissions())
            if (c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) return true;
        return false;
    }

    /** The newest photos and videos, newest first. */
    static List<Item> recent(Context c) {
        List<Item> out = new ArrayList<Item>();
        read(c, false, out);
        read(c, true, out);
        Collections.sort(out, new Comparator<Item>() {
            public int compare(Item a, Item b) { return Long.compare(b.when, a.when); }
        });
        return out.size() > MAX ? new ArrayList<Item>(out.subList(0, MAX)) : out;
    }

    private static void read(Context c, boolean video, List<Item> out) {
        Uri base = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] cols = video
                ? new String[]{"_id", "datetaken", "date_added", "duration"}
                : new String[]{"_id", "datetaken", "date_added"};
        Cursor q = null;
        try {
            q = c.getContentResolver().query(base, cols, null, null, "date_added DESC");
            if (q == null) return;
            int n = 0;
            while (q.moveToNext() && n++ < MAX) {
                Item it = new Item();
                it.id = q.getLong(0);
                it.video = video;
                long taken = q.isNull(1) ? 0 : q.getLong(1), added = q.isNull(2) ? 0 : q.getLong(2) * 1000;
                it.when = taken > 0 ? taken : added;
                it.dur = video && !q.isNull(3) ? q.getLong(3) : 0;
                it.uri = ContentUris.withAppendedId(base, it.id);
                out.add(it);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
    }

    /** A photo from the last few hundred, a different one each day (the same all that day). */
    static Item ofTheDay(Context c) {
        List<Item> all = new ArrayList<Item>();
        Cursor q = null;
        try {
            Uri base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            q = c.getContentResolver().query(base, new String[]{"_id", "datetaken", "date_added"}, null, null, "date_added DESC");
            while (q != null && q.moveToNext() && all.size() < 400) {
                Item it = new Item();
                it.id = q.getLong(0);
                long taken = q.isNull(1) ? 0 : q.getLong(1), added = q.isNull(2) ? 0 : q.getLong(2) * 1000;
                it.when = taken > 0 ? taken : added;
                it.uri = ContentUris.withAppendedId(base, it.id);
                all.add(it);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        if (all.isEmpty()) return null;
        java.util.Calendar k = java.util.Calendar.getInstance();
        long day = k.get(java.util.Calendar.YEAR) * 400L + k.get(java.util.Calendar.DAY_OF_YEAR);
        return all.get((int) ((day * 7919L) % all.size()));
    }

    /** That photo, printed big (dots or colour, as the roll is set), kept on file for the day. */
    static Bitmap bigPrint(Context c, Item it, int cellsAcross) {
        boolean colour = Sections.on(c, "rollcolour");
        java.io.File f = new java.io.File(c.getCacheDir(), "dream-" + it.id + (colour ? "c" : "") + "-" + cellsAcross + ".png");
        if (f.exists()) {
            Bitmap b = android.graphics.BitmapFactory.decodeFile(f.getPath());
            if (b != null) return b;
        }
        java.io.File[] old = c.getCacheDir().listFiles();
        if (old != null) for (java.io.File o : old) if (o.getName().startsWith("dream-")) o.delete();
        Bitmap src = null;
        try {
            ContentResolver cr = c.getContentResolver();
            src = Build.VERSION.SDK_INT >= 29 ? cr.loadThumbnail(it.uri, new android.util.Size(1024, 1024), null)
                    : MediaStore.Images.Thumbnails.getThumbnail(cr, it.id, MediaStore.Images.Thumbnails.MINI_KIND, null);
        } catch (Exception ignored) {}
        if (src == null) return null;
        Bitmap b = colour ? autochrome(src, cellsAcross, 3) : NowPlaying.print(src, null, cellsAcross, 3, 0.6f, 0.9f);
        try {
            java.io.FileOutputStream o = new java.io.FileOutputStream(f);
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
            o.close();
        } catch (Exception ignored) {}
        return b;
    }

    private static final Map<String, Bitmap> prints = new LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > MAX + 6; }
    };

    /** The frame printed in dots (cached; run it off the main thread). */
    static Bitmap print(Context c, Item it) {
        String key = (it.video ? "v" : "i") + it.id + (Sections.on(c, "rollcolour") ? "c" : "");
        synchronized (prints) {
            Bitmap b = prints.get(key);
            if (b != null) return b;
        }
        Bitmap src = null;
        try {
            ContentResolver cr = c.getContentResolver();
            if (Build.VERSION.SDK_INT >= 29) {
                src = cr.loadThumbnail(it.uri, new android.util.Size(512, 512), null);
            } else if (it.video) {
                src = MediaStore.Video.Thumbnails.getThumbnail(cr, it.id, MediaStore.Video.Thumbnails.MINI_KIND, null);
            } else {
                src = MediaStore.Images.Thumbnails.getThumbnail(cr, it.id, MediaStore.Images.Thumbnails.MINI_KIND, null);
            }
        } catch (Exception ignored) {
        }
        if (src == null) return null;
        float ratio = src.getWidth() / (float) Math.max(1, src.getHeight());
        int cells = Math.max(70, Math.min(260, Math.round(140 * ratio)));   // ~140 dots tall, however it's turned
        Bitmap b = Sections.on(c, "rollcolour") ? autochrome(src, cells, 3) : NowPlaying.print(src, null, cells, 3, 0.6f, 0.9f);
        if (b != null) b = b.copy(Bitmap.Config.RGB_565, false);          // half the memory: it's only black on white
        synchronized (prints) { prints.put(key, b); }
        return b;
    }

    /**
     * Thermo-Autochrome, Fujifilm's 90s colour heat paper: three layers - yellow, magenta, cyan - each
     * printed by heat, on cream paper, with no black (the darks are all three, a soft brown-black).
     * Each layer is dithered on its own and printed as dots, a hair out of register with the others.
     */
    static Bitmap autochrome(Bitmap src, int cells, int px) {
        int w = cells, h = Math.max(8, Math.round(src.getHeight() * (cells / (float) src.getWidth())));
        Bitmap s = Bitmap.createScaledBitmap(src.copy(Bitmap.Config.ARGB_8888, false), w, h, true);
        int[] p = new int[w * h];
        s.getPixels(p, 0, w, 0, 0, w, h);
        float[][] ch = new float[3][w * h];                       // r, g, b
        float[] lum = new float[w * h];
        for (int i = 0; i < p.length; i++) {
            ch[0][i] = (p[i] >> 16) & 255;
            ch[1][i] = (p[i] >> 8) & 255;
            ch[2][i] = p[i] & 255;
            lum[i] = 0.299f * ch[0][i] + 0.587f * ch[1][i] + 0.114f * ch[2][i];
        }
        float[] sorted = lum.clone();
        java.util.Arrays.sort(sorted);
        float lo = sorted[(int) (sorted.length * 0.01f)], hi = sorted[Math.max(0, (int) (sorted.length * 0.99f) - 1)];
        float span = Math.max(48, hi - lo);
        for (int k = 0; k < 3; k++) {
            float[] g = ch[k];
            for (int i = 0; i < g.length; i++) {
                float v = Math.max(0, Math.min(255, (g[i] - lo) * 255 / span));
                v = 255f * (float) Math.pow(v / 255f, 0.65f);             // lift the shadows
                g[i] = v;
            }
            sharpen(g, w, h, 0.7f);
        }
        Bitmap out = Bitmap.createBitmap(w * px, h * px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(0xFFFBF6EA);                                  // the paper: a little cream
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY));
        int[] ink = {0xFF16A6C9, 0xFFD6388E, 0xFFF4D21E};         // cyan (from red), magenta (from green), yellow (from blue)
        float[][] off = {{0, 0}, {0.35f, 0.2f}, {-0.2f, 0.35f}};  // a hair out of register
        float r = px * 0.56f;
        for (int k = 0; k < 3; k++) {
            float[] g = ch[k];
            dot.setColor(ink[k]);
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                // dye laid down = how much of this primary is missing; faded a touch, like the real paper
                float want = (255 - g[i]) * 0.82f, got = want < 128 ? 0 : 255, e = want - got;
                if (got > 0) c.drawCircle((x + 0.5f + off[k][0]) * px, (y + 0.5f + off[k][1]) * px, r, dot);
                if (x + 1 < w) g[i + 1] -= e * 7 / 16;
                if (y + 1 < h) {
                    if (x > 0) g[i + w - 1] -= e * 3 / 16;
                    g[i + w] -= e * 5 / 16;
                    if (x + 1 < w) g[i + w + 1] -= e / 16;
                }
            }
        }
        return out;
    }

    private static void sharpen(float[] g, int w, int h, float amount) {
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
        for (int i = 0; i < g.length; i++) g[i] = Math.max(0, Math.min(255, g[i] + amount * (g[i] - b[i])));
    }

    /** How many videos in the strip move, and how many frames each (memory on a small phone). */
    static final int MOVING = 6, FRAMES = 6;

    private static final Map<String, Bitmap[]> anims = new LinkedHashMap<String, Bitmap[]>(8, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap[]> e) { return size() > MOVING; }
    };

    /**
     * A video as a little flip-book: up to six frames spread through it, each printed like the roll
     * (dots, or Thermo-Autochrome). Off the main thread; cached.
     */
    static Bitmap[] frames(Context c, Item it) {
        if (!it.video) return null;
        boolean colour = Sections.on(c, "rollcolour");
        String key = it.id + (colour ? "c" : "");
        synchronized (anims) {
            Bitmap[] got = anims.get(key);
            if (got != null) return got;
        }
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        List<Bitmap> out = new ArrayList<Bitmap>();
        try {
            r.setDataSource(c, it.uri);
            long dur = it.dur;
            if (dur <= 0) {
                String ds = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                dur = ds == null ? 0 : Long.parseLong(ds);
            }
            int n = (int) Math.max(2, Math.min(FRAMES, dur / 1000));
            for (int k = 0; k < n; k++) {
                long us = (long) ((dur * 1000L) * (k + 0.5) / n);
                Bitmap f = Build.VERSION.SDK_INT >= 27
                        ? r.getScaledFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 384, 384)
                        : r.getFrameAtTime(us, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (f == null) continue;
                float ratio = f.getWidth() / (float) Math.max(1, f.getHeight());
                int cells = Math.max(70, Math.min(260, Math.round(140 * ratio)));
                Bitmap b = colour ? autochrome(f, cells, 3) : NowPlaying.print(f, null, cells, 3, 0.6f, 0.9f);
                f.recycle();
                if (b != null) out.add(b.copy(Bitmap.Config.RGB_565, false));
            }
        } catch (Exception ignored) {
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
        if (out.size() < 2) return null;
        Bitmap[] got = out.toArray(new Bitmap[0]);
        synchronized (anims) { anims.put(key, got); }
        return got;
    }

    static String stamp(Item it) {
        if (it.when <= 0) return "";
        return new SimpleDateFormat("d MMM", Locale.US).format(new Date(it.when)).toUpperCase(Locale.US);
    }

    static String length(long ms) {
        long s = Math.round(ms / 1000.0);
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /**
     * One frame of film: sprocket holes along the top and bottom, the dot print between, and the edge
     * print underneath ("07  14 DEC" and "▶ 0:12" on a video). A heavy frame around it when selected.
     */
    static final class Frame extends View {
        private final float d;
        private final Bitmap print;
        private Bitmap[] anim;
        private int shown;
        private final Runnable flip = new Runnable() {
            public void run() {
                if (anim == null) return;
                android.graphics.Rect vis = new android.graphics.Rect();
                if (isShown() && getGlobalVisibleRect(vis)) {               // only while it's on screen (e-ink)
                    shown = (shown + 1) % anim.length;
                    invalidate();
                }
                postDelayed(this, 1000);
            }
        };

        /** A video's frames, played one a second while the frame is on screen. */
        void animate(Bitmap[] frames) {
            if (frames == null || frames.length < 2) return;
            anim = frames;
            shown = 0;
            removeCallbacks(flip);
            postDelayed(flip, 1000);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (anim != null) { removeCallbacks(flip); postDelayed(flip, 1000); }
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(flip);
            super.onDetachedFromWindow();
        }
        private final String num, date, len;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), bold = new Paint(Paint.ANTI_ALIAS_FLAG), pic = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final float picH, maxW, holes, edge;

        Frame(Context c, float d, Bitmap print, int n, Item it) {
            super(c);
            this.d = d;
            this.print = print;
            num = String.format(Locale.US, "%02d", n);
            date = stamp(it);
            len = it.video ? "▶ " + length(it.dur) : "";
            float sp = c.getResources().getDisplayMetrics().scaledDensity;
            line.setColor(0xFF111111);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1f, d));
            fill.setColor(0xFF111111);
            text.setColor(0xFF7A7A7A);
            text.setTypeface(Fonts.mono(c));
            text.setTextSize(8.5f * sp);
            bold.setColor(0xFF111111);
            bold.setTypeface(Fonts.monoBold(c));
            bold.setTextSize(8.5f * sp);
            float screen = c.getResources().getDisplayMetrics().widthPixels;
            picH = Math.min(184 * d, screen * 0.56f);                           // big: a tall photo is still a good size
            maxW = screen - 40 * d;
            holes = 9 * d;
            edge = 14 * d;
            setFocusable(true);
            setClickable(true);
        }

        private float picW() {
            if (print == null) return picH;
            return Math.max(picH * 0.5f, Math.min(maxW, picH * print.getWidth() / (float) print.getHeight()));
        }

        @Override
        protected void onMeasure(int ws, int hs) {
            setMeasuredDimension((int) Math.ceil(picW() + 8 * d), (int) Math.ceil(holes * 2 + picH + 8 * d + edge));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), x0 = 4 * d, pw = picW(), top = holes + 4 * d;
            // sprocket holes, top and bottom: little rounded squares, evenly along the frame
            float hw = 4.5f * d, hh = 5 * d, gap = 9 * d;
            int n = Math.max(1, (int) ((w - gap / 2) / gap));
            float start = (w - n * gap) / 2 + (gap - hw) / 2;
            for (int i = 0; i < n; i++) {
                float hx = start + i * gap;
                c.drawRoundRect(new RectF(hx, 2 * d, hx + hw, 2 * d + hh), 1.2f * d, 1.2f * d, line);
                float by = top + picH + 4 * d;
                c.drawRoundRect(new RectF(hx, by, hx + hw, by + hh), 1.2f * d, 1.2f * d, line);
            }
            // the picture
            RectF r = new RectF(x0, top, x0 + pw, top + picH);
            Bitmap print = anim != null ? anim[shown % anim.length] : this.print;   // a video: its frame for this second
            if (print != null) {                                             // a panorama or a sliver: crop, never squash
                int bw = print.getWidth(), bh = print.getHeight();
                float want = pw / picH;
                android.graphics.Rect src = bw / (float) bh > want
                        ? new android.graphics.Rect((int) ((bw - bh * want) / 2), 0, (int) ((bw + bh * want) / 2), bh)
                        : new android.graphics.Rect(0, (int) ((bh - bw / want) / 2), bw, (int) ((bh + bw / want) / 2));
                c.drawBitmap(print, src, r, pic);
            }
            else c.drawText("· · ·", r.centerX() - text.measureText("· · ·") / 2, r.centerY(), text);
            c.drawRect(r, line);
            // edge print: frame number and date; a video's length on the right
            float base = top + picH + 4 * d + hh + edge - 3 * d;
            c.drawText(num, x0, base, bold);
            c.drawText(date, x0 + bold.measureText(num) + 6 * d, base, text);
            if (!len.isEmpty()) c.drawText(len, x0 + pw - bold.measureText(len), base, bold);
            if (isFocused() || isPressed()) {
                Paint f = new Paint(line);
                f.setStrokeWidth(3 * d);
                c.drawRect(r.left - 2 * d, r.top - 2 * d, r.right + 2 * d, r.bottom + 2 * d, f);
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
