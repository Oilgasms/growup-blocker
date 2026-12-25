package com.growup.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SKETCHBOOK: today's prompt (or another), "I drew today", today's photos to keep one as the sketch, and every
 * sketch you've kept, newest first; OK on one shows it big.
 */
public class SketchActivity extends ToolActivity {
    private String other;                                         // a different prompt, if asked for
    private final Map<Long, Bitmap> thumbs = new HashMap<>();
    private final Map<String, Bitmap> kept = new HashMap<>();
    private boolean loading;

    static String status(Context c) {
        return Habits.state(c, "draw", Sketches.iso(Calendar.getInstance())) == 'y' ? "drawn today ✓" : Sketches.prompt();
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        render("drew");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        render("drew");
    }

    private void render(Object focus) {
        final String today = Sketches.iso(Calendar.getInstance());
        boolean drawn = Habits.state(this, "draw", today) == 'y';
        top("Sketchbook", "a little drawing, most days");
        label("TODAY'S PROMPT");
        para(other != null ? other : Sketches.prompt(), INK, 15);
        row("another prompt", "shuffle ▸", false, v -> {
            String n;
            do n = Sketches.PROMPTS[(int) (Math.random() * Sketches.PROMPTS.length)]; while (n.equals(other) || n.equals(Sketches.prompt()));
            other = n;
            render("other");
        }, "other");
        label("TODAY");
        if (drawn) para("✓ drawn today · a vote for someone who draws", FADE, 10);
        else row("I drew today", "✓", true, v -> { Sketches.drew(this, today, true); toast("Drawn · a vote for someone who draws"); render("drew"); }, "drew");
        if (!Roll.allowed(this)) row("show today's photos, to keep one", "allow ▸", false, v -> requestPermissions(Roll.permissions(), 7), "allow");
        else {
            List<Long> ph = Sketches.photosOn(this, today);
            JSONArray k = Sketches.on(this, today);
            java.util.Set<Long> had = new java.util.HashSet<>();
            for (int i = 0; i < k.length(); i++) had.add(k.optJSONObject(i).optLong("m"));
            if (!ph.isEmpty()) {
                para("a photo of it? press one to keep it in your diary", FADE, 9);
                body.addView(strip(this, ph, had, thumbs, id -> {
                    new Thread(() -> {
                        JSONObject r = Sketches.keep(getApplicationContext(), today, id);
                        h.post(() -> { toast(r.has("error") ? r.optString("error") : "Kept · in the diary"); render("sk:" + id); });
                    }, "sketch").start();
                }, () -> h.post(() -> render(focusTag()))));
            }
        }
        JSONArray book = Sketches.book(this);
        if (book.length() > 0) {
            label("KEPT · " + book.length());
            LinearLayout rowL = null;
            for (int i = 0; i < book.length(); i++) {
                final JSONObject s = book.optJSONObject(i);
                if (i % 3 == 0) { rowL = new LinearLayout(this); body.addView(rowL); }
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bm = keptThumb(s.optString("id"));
                if (bm != null) iv.setImageBitmap(bm); else iv.setBackgroundColor(0xFFEEEEEE);
                iv.setFocusable(true);
                iv.setOnClickListener(v -> show(s));
                dpad(iv, "k:" + s.optString("id"));
                int w = (int) (104 * d);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, w, 1f);
                lp.setMargins((int) (3 * d), (int) (3 * d), (int) (3 * d), (int) (3 * d));
                rowL.addView(iv, lp);
            }
            for (int i = book.length() % 3; i > 0 && i < 3; i++) rowL.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        View f = body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
    }

    private Object focusTag() { View f = getCurrentFocus(); return f == null ? "drew" : f.getTag(); }

    private Bitmap keptThumb(String id) {
        if (kept.containsKey(id)) return kept.get(id);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 4;
        Bitmap b = BitmapFactory.decodeFile(Sketches.file(this, id).getPath(), o);
        kept.put(id, b);
        return b;
    }

    /** One kept sketch, big, with its day and prompt. */
    private void show(JSONObject s) {
        top(Checkin.label(s.optString("d")), "sketch: " + s.optString("prompt"));
        ImageView iv = new ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setImageBitmap(BitmapFactory.decodeFile(Sketches.file(this, s.optString("id")).getPath()));
        body.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        button("BACK TO THE BOOK", v -> render("k:" + s.optString("id")), "back-book");
        row("take it out of the book", "", false, v -> { Sketches.remove(this, s.optString("d"), s.optString("id")); kept.remove(s.optString("id")); render("drew"); }, "rm");
    }

    @Override
    public void onBackPressed() {
        if (body.findViewWithTag("back-book") != null) { render("drew"); return; }
        super.onBackPressed();
    }

    interface Pick { void pick(long id); }

    /**
     * A row of photo thumbnails, scrolling sideways; `on` ones framed. Thumbnails load in the background into
     * `cache`, then `loaded` runs (to draw the row again).
     */
    static View strip(final ToolActivity a, final List<Long> ids, Set<Long> on, final Map<Long, Bitmap> cache, final Pick pick, final Runnable loaded) {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(a);
        hs.addView(row);
        boolean missing = false;
        float d = a.getResources().getDisplayMetrics().density;
        for (final long id : ids) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap b = cache.get(id);
            if (b != null) iv.setImageBitmap(b); else { missing |= !cache.containsKey(id); iv.setBackgroundColor(0xFFEEEEEE); }
            boolean sel = on.contains(id);
            int pad = (int) ((sel ? 5 : 1) * d);
            iv.setPadding(pad, pad, pad, pad);
            iv.setBackgroundColor(sel ? INK : 0xFFDDDDDD);
            iv.setFocusable(true);
            iv.setTag("sk:" + id);
            iv.setOnClickListener(v -> pick.pick(id));
            int w = (int) (92 * d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, w);
            lp.setMargins(0, (int) (4 * d), (int) (6 * d), (int) (8 * d));
            row.addView(a.dpadPublic(iv, "sk:" + id), lp);
        }
        if (missing) {
            final Context app = a.getApplicationContext();
            new Thread(() -> {
                for (long id : ids) if (!cache.containsKey(id)) cache.put(id, Sketches.load(app, Sketches.uri(id), 240));
                loaded.run();
            }, "thumbs").start();
        }
        return hs;
    }
}
