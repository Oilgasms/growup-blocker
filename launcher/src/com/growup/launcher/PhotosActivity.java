package com.growup.launcher;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * PHOTOS: the camera roll printed in dots, three across, newest first. OK prints one big; ◂ ▸ step
 * through. Videos are marked ▶ and open in the phone's player.
 */
public class PhotosActivity extends ToolActivity {
    private static final int ASK = 41, PAGE = 30;
    private final List<Roll.Item> items = new ArrayList<>();
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private int shown = PAGE, at = -1, gen;
    private ImageView big;

    static String status(Context c) {
        if (!Roll.allowed(c)) return "allow ▸";
        List<Roll.Item> r = Roll.recent(c);
        if (r.isEmpty()) return "empty";
        return "last " + ago(r.get(0).when);
    }

    static String ago(long t) {
        long days = (System.currentTimeMillis() - t) / 86400000L;
        if (days <= 0) return "today";
        if (days == 1) return "yesterday";
        if (days < 14) return days + " days ago";
        return new SimpleDateFormat("d MMM", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Roll.allowed(this)) requestPermissions(Roll.permissions(), ASK);
        else load();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        work.shutdownNow();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (Roll.allowed(this)) load();
        else {
            top("Photos", "needs permission");
            para("Photos needs to see the pictures on the phone. Allow it in the phone's settings for this launcher.", INK, 11);
        }
    }

    @Override
    public void onBackPressed() {
        if (at >= 0) { int was = at; at = -1; grid(was); return; }
        super.onBackPressed();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (at >= 0 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int n = at + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            if (n >= 0 && n < items.size()) one(n);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    /** Every photo and video on the phone, newest first (just the ids and dates: cheap). */
    private void load() {
        items.clear();
        read(false);
        read(true);
        Collections.sort(items, (a, b) -> Long.compare(b.when, a.when));
        grid(0);
    }

    private void read(boolean video) {
        Uri base = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] cols = video ? new String[]{"_id", "datetaken", "date_added", "duration"} : new String[]{"_id", "datetaken", "date_added"};
        try (Cursor q = getContentResolver().query(base, cols, null, null, "date_added DESC")) {
            while (q != null && q.moveToNext() && items.size() < 5000) {
                Roll.Item it = new Roll.Item();
                it.id = q.getLong(0);
                it.video = video;
                long taken = q.isNull(1) ? 0 : q.getLong(1), added = q.isNull(2) ? 0 : q.getLong(2) * 1000;
                it.when = taken > 0 ? taken : added;
                it.dur = video && !q.isNull(3) ? q.getLong(3) : 0;
                it.uri = ContentUris.withAppendedId(base, it.id);
                items.add(it);
            }
        } catch (Exception ignored) {}
    }

    /** The contact sheet: three across, a date rule whenever the month changes. */
    private void grid(int focus) {
        at = -1;
        big = null;
        final int g = ++gen;
        top("Photos", items.size() + " on the phone · newest first");
        if (items.isEmpty()) { para("No photos yet.", FADE, 11); return; }
        if (focus >= shown) shown = (focus / PAGE + 1) * PAGE;
        int end = Math.min(shown, items.size());
        SimpleDateFormat month = new SimpleDateFormat("MMMM yyyy", Locale.US);
        String lastMonth = "";
        LinearLayout line = null;
        int inLine = 0, side = (int) ((getResources().getDisplayMetrics().widthPixels - 40 * d - 8 * d) / 3);
        View toFocus = null;
        for (int i = 0; i < end; i++) {
            final Roll.Item it = items.get(i);
            String m = month.format(new Date(it.when)).toUpperCase(Locale.US);
            if (!m.equals(lastMonth)) { lastMonth = m; label(m); line = null; }
            if (line == null || inLine == 3) {
                line = new LinearLayout(this);
                body.addView(line);
                inLine = 0;
            }
            final ImageView cell = new ImageView(this);
            cell.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int pad = (int) (3 * d);
            cell.setPadding(pad, pad, pad, pad);
            cell.setBackgroundColor(LINE);
            final int idx = i;
            cell.setOnClickListener(v -> one(idx));
            dpad(cell, "ph:" + i);
            cell.setContentDescription(it.video ? "video" : "photo");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(side, side);
            lp.setMargins(inLine == 0 ? 0 : (int) (4 * d), (int) (4 * d), 0, 0);
            if (it.video) {                         // a ▶ in the corner over the print
                android.widget.FrameLayout f = new android.widget.FrameLayout(this);
                f.addView(cell, new android.widget.FrameLayout.LayoutParams(side, side));
                android.widget.TextView play = text(10, PAPER, true);
                play.setText(" ▶ " + clock(it.dur) + " ");
                play.setBackgroundColor(INK);
                android.widget.FrameLayout.LayoutParams pl = new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM | android.view.Gravity.START);
                pl.setMargins(pad, 0, 0, pad);
                f.addView(play, pl);
                line.addView(f, lp);
            } else line.addView(cell, lp);
            inLine++;
            if (i == focus) toFocus = cell;
            work.execute(() -> {
                if (g != gen) return;
                Bitmap b = Roll.print(this, it);
                h.post(() -> { if (g == gen && b != null) cell.setImageBitmap(b); });
            });
        }
        if (end < items.size()) {
            label(" ");
            row("show more", (items.size() - end) + " older ▸", true, v -> { shown += PAGE; grid(end); }, "more");
        }
        if (toFocus != null) {
            final View f = toFocus;
            f.requestFocus();
            if (focus > 2) scroll.post(() -> scroll.scrollTo(0, Math.max(0, ((View) f.getParent()).getTop() - (int) (60 * d))));
        }
    }

    private static String clock(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + String.format(Locale.US, "%02d", s % 60);
    }

    /** One, printed big, with the date under it. ◂ ▸ for the next. */
    private void one(final int i) {
        at = i;
        final int g = ++gen;
        final Roll.Item it = items.get(i);
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM yyyy · h:mma", Locale.US);
        top(it.video ? "Video" : "Photo", (i + 1) + " of " + items.size() + " · ◂ ▸");
        big = new ImageView(this);
        big.setAdjustViewBounds(true);
        big.setScaleType(ImageView.ScaleType.FIT_CENTER);
        big.setMinimumHeight((int) (240 * d));
        body.addView(big, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        para(f.format(new Date(it.when)).toLowerCase(Locale.US) + (it.video ? " · " + clock(it.dur) : ""), FADE, 10);
        final View btn = button(it.video ? "▶ PLAY IT" : "SEE IT IN COLOUR ↗", v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(it.uri, it.video ? "video/*" : "image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch (Exception e) { toast("Nothing on the phone opens that"); }
        }, "open");
        LinearLayout nav = new LinearLayout(this);
        LinearLayout keep = body;
        body = nav;
        View prev = button("◂", v -> { if (at > 0) one(at - 1); }, "prev");
        View next = button("▸", v -> { if (at < items.size() - 1) one(at + 1); }, "next");
        body = keep;
        for (View v : new View[]{prev, next}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(v == prev ? 0 : (int) (6 * d), (int) (8 * d), 0, 0);
            v.setLayoutParams(lp);
        }
        body.addView(nav);
        btn.requestFocus();
        final int across = 300;
        work.execute(() -> {
            if (g != gen) return;
            Bitmap b = printBig(this, it, across);
            h.post(() -> { if (g == gen && big != null && b != null) big.setImageBitmap(b); });
        });
    }

    /** A bigger dot print than the thumbnail (not cached: it's only ever the one on screen). */
    static Bitmap printBig(Context c, Roll.Item it, int cellsAcross) {
        Bitmap src = null;
        try {
            ContentResolver cr = c.getContentResolver();
            if (Build.VERSION.SDK_INT >= 29) src = cr.loadThumbnail(it.uri, new android.util.Size(1024, 1024), null);
            else if (it.video) src = MediaStore.Video.Thumbnails.getThumbnail(cr, it.id, MediaStore.Video.Thumbnails.MINI_KIND, null);
            else src = MediaStore.Images.Thumbnails.getThumbnail(cr, it.id, MediaStore.Images.Thumbnails.MINI_KIND, null);
        } catch (Exception ignored) {}
        if (src == null) return null;
        int cells = src.getHeight() > src.getWidth() ? cellsAcross * 3 / 4 : cellsAcross;   // tall ones a bit narrower
        return Sections.on(c, "rollcolour") ? Roll.autochrome(src, cells, 3) : NowPlaying.print(src, null, cells, 3, 0.6f, 0.9f);
    }
}
