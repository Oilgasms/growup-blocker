package com.growup.launcher;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NATUREBOY: a pocket field guide for the Yukon, with no signal needed. Animal TRACKS (photos, or drawn to
 * scale), how to tell ANIMALS, BIRDS (and their calls), FISH and TREES, quick KNOTS, and animal SAFETY.
 * Photos are black and white from Wikimedia Commons (tools/nature/fetch.py). Everything is in assets/nature as plain text. On a page, ◂ ▸ flips to the next one.
 */
public class NatureActivity extends ToolActivity {
    static final String[] PARTS = {"tracks", "animals", "birds", "fish", "trees", "berries", "knots", "safety"};
    private static final String[] ABOUT = {"prints in snow and mud", "how to tell them", "looks and calls", "how to tell them",
            "needles, leaves, bark", "eat or leave", "quick knots", "bears, moose, bison"};

    /** One entry: "# id|name|third" and its key=value lines (or plain lines, for knots and safety). */
    static final class Entry {
        String id, name, third = "";
        final Map<String, String> kv = new LinkedHashMap<>();
        final List<String> lines = new ArrayList<>();
        String get(String k) { String v = kv.get(k); return v == null ? "" : v; }
    }

    private final Map<String, List<Entry>> book = new LinkedHashMap<>();
    private int screen;                          // 0 the parts, 1 a list, 2 one entry, 3 a picture up close
    private String part;
    private int at;
    private MediaPlayer player;
    private TextView playLine;

    static String status(Context c) { return "tracks · birds · knots"; }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        for (String p : PARTS) book.put(p, load(this, p));
        home();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopPlaying();
    }

    @Override
    public void onBackPressed() {
        stopPlaying();
        if (screen == 3) { setContentView(scroll); open(part, at); return; }
        if (screen == 2) { list(part, at); return; }
        if (screen == 1) { home(); focus("part:" + part); return; }
        super.onBackPressed();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (screen == 2 && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            int n = book.get(part).size();
            open(part, (at + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : n - 1)) % n);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    private void focus(String tag) {
        View v = body.findViewWithTag(tag);
        if (v != null) v.requestFocus();
    }

    // ---------------------------------------------------------------- reading the book
    static List<Entry> load(Context c, String part) {
        List<Entry> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("nature/" + part + ".txt"), "UTF-8"))) {
            Entry e = null;
            for (String l; (l = r.readLine()) != null; ) {
                if (l.startsWith("##") || l.trim().isEmpty()) continue;
                if (l.startsWith("# ")) {
                    String[] p = l.substring(2).split("\\|");
                    e = new Entry();
                    e.id = p[0].trim();
                    e.name = p.length > 1 ? p[1].trim() : e.id;
                    if (p.length > 2) e.third = p[2].trim();
                    if (part.equals("knots") || part.equals("safety")) { e.third = e.name; e.name = e.id; }
                    out.add(e);
                } else if (e != null) {
                    int eq = l.indexOf('=');
                    if (!part.equals("knots") && !part.equals("safety") && eq > 0 && eq < 12) e.kv.put(l.substring(0, eq), l.substring(eq + 1));
                    else e.lines.add(l);
                }
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static String cap(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase() + s.substring(1); }

    // ---------------------------------------------------------------- pages
    private void home() {
        screen = 0;
        top("NatureBoy", "a Yukon field guide · works with no signal");
        View first = null;
        for (int i = 0; i < PARTS.length; i++) {
            final String p = PARTS[i];
            View r = row(p, ABOUT[i] + " · " + book.get(p).size(), false, v -> list(p, 0), "part:" + p);
            if (first == null) first = r;
        }
        if (first != null) first.requestFocus();
    }

    private void list(String p, int focus) {
        screen = 1;
        part = p;
        List<Entry> es = book.get(p);
        top(cap(p), es.size() + (p.equals("tracks") ? " animals" : p.equals("knots") ? " knots" : p.equals("safety") ? " topics" : " kinds"));
        if (p.equals("berries")) para("Never eat a berry you can't name for certain. White berries: never. Berry patches are bear food: make noise.", INK, 11);
        View want = null;
        for (int i = 0; i < es.size(); i++) {
            final int k = i;
            Entry e = es.get(i);
            String right;
            switch (p) {
                case "tracks": right = e.get("front").replace("x", " × ") + " cm"; break;
                case "birds": right = (audio(e) != null ? "♪ " : "") + e.third; break;
                case "animals": case "fish": case "trees": case "berries": right = e.third; break;
                default: right = "";
            }
            View r = row(e.name, right, false, v -> open(p, k), "e:" + i);
            if (i == focus) want = r;
        }
        if (want != null) want.requestFocus();
        scrollTo(want);
    }

    private void scrollTo(final View v) {
        if (v == null) return;
        scroll.post(() -> scroll.scrollTo(0, Math.max(0, v.getTop() - scroll.getHeight() / 3)));
    }

    private void open(String p, int i) {
        stopPlaying();
        zoomHint = false;
        pageNo++;
        screen = 2;
        part = p;
        at = i;
        Entry e = book.get(p).get(i);
        String pos = (i + 1) + " of " + book.get(p).size() + " · ◂ ▸";
        switch (p) {
            case "tracks": track(e, pos); break;
            case "birds": bird(e, pos); break;
            case "animals": case "fish": case "trees": case "berries": kind(p, e, pos); break;
            case "knots": knot(e, pos); break;
            default: safety(e, pos);
        }
        scroll.scrollTo(0, 0);
        View back = body.findViewWithTag("back");
        View play = body.findViewWithTag("play");
        (play != null ? play : back).requestFocus();
    }

    private void section(String label, String text) {
        if (text == null || text.isEmpty()) return;
        label(label);
        para(text, INK, 12);
    }

    private void track(Entry e, String pos) {
        top(e.name, pos);
        android.graphics.Bitmap photo = photo("tracks", e.id);
        if (photo != null) {                                        // a real track, printed like an old field guide
            picture(photo, false);
            para(credit("tracks", e.id + ".jpg", "Photo") + "  Typical size: front " + e.get("front").replace("x", " × ")
                    + " cm, hind " + e.get("hind").replace("x", " × ") + " cm.", FADE, 9);
        } else {                                                   // no photo yet: a drawing, to scale
            Track t = new Track(this, e);
            body.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        section("LOOK FOR", e.get("look"));
        section("GRIZZLY OR BLACK BEAR?", e.get("test"));
        section("THE TRAIL", e.get("trail"));
        section("WHERE", e.get("where"));
        section("SIGNS", e.get("sign"));
    }

    /** A mammal, a fish or a tree: its photo (and a close-up of a tree's needles or leaves), then how to tell it. */
    private void kind(String folder, Entry e, String pos) {
        top(e.name, e.third + " · " + pos);
        String credits = picture(folder, e.id, "Photo");
        section("HOW TO TELL", e.get("id"));
        if (folder.equals("berries")) section("EATING", e.get("eat"));
        if (folder.equals("trees") || folder.equals("berries")) {
            String c = picture(folder, e.id + "-leaf", "Close-up");
            if (!c.isEmpty()) credits += (credits.isEmpty() ? "" : "  ") + c;
        }
        section("DON'T MIX IT UP WITH", e.get("alike"));
        section("WHERE", e.get("where"));
        if (!credits.isEmpty()) para(credits, FADE, 9);
    }

    /** Puts a photo on the page if the guide has one; gives back its credit line, or "". */
    private String picture(String folder, String id, String what) {
        android.graphics.Bitmap b = photo(folder, id);
        if (b == null) return "";
        picture(b, folder.equals("knots"));
        return credit(folder, id + ".jpg", what);
    }

    /** A photo printed like a 1970s field guide (Guide): colour halftone dots on yellowed paper; drawings in one ink. */
    private android.graphics.Bitmap guide(android.graphics.Bitmap b, boolean diagram) {
        // printed at the screen's own pixels, as wide as the page, so the dots are as fine as the screen allows
        int w = Math.min(1200, getResources().getDisplayMetrics().widthPixels - body.getPaddingLeft() - body.getPaddingRight());
        if (w < 100) w = b.getWidth();
        int h = Math.max(1, Math.round(b.getHeight() * (float) w / b.getWidth()));
        b = android.graphics.Bitmap.createScaledBitmap(b, w, h, true);
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        float cell = Math.max(3.2f, Math.min(5f, w / 190f));       // about 190 dots across
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(Guide.print(px, w, h, Guide.isDrawing(px, diagram), cell),
                w, h, android.graphics.Bitmap.Config.ARGB_8888);
        out.setDensity(getResources().getDisplayMetrics().densityDpi);
        return out;
    }

    private boolean zoomHint;
    private volatile int pageNo;

    /** A picture full screen, to zoom into and move around (Zoom). Back returns to the page. */
    private void zoom(android.graphics.Bitmap src, boolean diagram) {
        stopPlaying();
        screen = 3;
        Zoom z = new Zoom(this, src, diagram, 0xFFF3E8CF, INK, Fonts.mono(this));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(PAPER);
        // a back button on top: a tap, or ▴ from the top of the picture then OK
        TextView back = new TextView(this);
        back.setText("◂ BACK");
        back.setTypeface(Fonts.monoBold(this));
        back.setTextSize(14);
        back.setTextColor(INK);
        int p = (int) (14 * d);
        back.setPadding(p, (int) (12 * d), p, (int) (12 * d));
        back.setFocusable(true);
        back.setClickable(true);
        back.setOnFocusChangeListener((v, has) -> {
            back.setBackgroundColor(has ? INK : PAPER);
            back.setTextColor(has ? PAPER : INK);
        });
        back.setOnClickListener(v -> onBackPressed());
        page.addView(back, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        View rule = new View(this);
        rule.setBackgroundColor(INK);
        page.addView(rule, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, (int) d)));
        page.addView(z, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(page);
        z.requestFocus();
    }

    private static final java.util.concurrent.ExecutorService PRINTER = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Puts a photo on the page: its space now, the print (guide) a moment later, worked out off the main thread. */
    private void picture(final android.graphics.Bitmap src, final boolean diagram) {
        final android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        // OK or a tap opens it full screen to zoom; a frame shows when the d-pad is on it
        int pad = (int) (2 * d);
        iv.setPadding(pad, pad, pad, pad);
        iv.setFocusable(true);
        iv.setClickable(true);
        iv.setOnFocusChangeListener((v, has) -> v.setBackgroundColor(has ? INK : 0));
        iv.setOnClickListener(v -> zoom(src, diagram));
        int w = getResources().getDisplayMetrics().widthPixels - body.getPaddingLeft() - body.getPaddingRight() - 2 * pad;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, Math.round(src.getHeight() * (float) w / src.getWidth())) + 2 * pad);
        lp.topMargin = (int) (6 * d);
        body.addView(iv, lp);
        if (!zoomHint) {
            zoomHint = true;
            para("OK or tap a picture to look closer.", FADE, 9);
        }
        final int page = pageNo;
        PRINTER.execute(() -> {
            if (page != pageNo) return;                             // flipped on already: don't print for a page that's gone
            final android.graphics.Bitmap p = guide(src, diagram);
            iv.post(() -> {
                android.graphics.drawable.BitmapDrawable dr = new android.graphics.drawable.BitmapDrawable(getResources(), p);
                dr.setFilterBitmap(false);                          // keep the dots crisp
                iv.setImageDrawable(dr);
            });
        });
    }

    private void bird(final Entry e, String pos) {
        top(e.name, e.third + " · " + pos);
        String photoCredit = picture("birds", e.id, "Photo");
        final String clip = audio(e);
        if (clip != null) {
            LinearLayout r = row("▶ play the call", "", true, v -> toggle(clip), "play");
            playLine = (TextView) r.getChildAt(0);
        }
        section("THE CALL", e.get("call"));
        section("LOOK FOR", e.get("look"));
        String credits = photoCredit;
        if (clip == null) para("No recording in the guide yet: read the call aloud and listen for it.", FADE, 9.5f);
        else credits += (credits.isEmpty() ? "" : "  ") + credit("birds", e.get("audio") + ".ogg", "Recording");
        if (!credits.isEmpty()) para(credits, FADE, 9);
    }

    private void knot(Entry e, String pos) {
        top(cap(e.name), e.third + " · " + pos);
        String credit = picture("knots", e.id.replace(" ", "-").replace("'", ""), "Diagram");
        for (int i = 0; i < e.lines.size(); i++) {
            TextView t = para((i + 1) + "  " + e.lines.get(i), INK, 12.5f);
            t.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        }
        if (!credit.isEmpty()) para(credit, FADE, 9);
    }

    private void safety(Entry e, String pos) {
        top(cap(e.name), e.third + " · " + pos);
        for (String l : e.lines) {
            boolean key = l.startsWith("! ");
            TextView t = para(key ? l.substring(2) : "·  " + l, INK, 12);
            if (key) {
                t.setTypeface(Fonts.monoBold(this));
                t.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
                t.setBackground(box());
            }
        }
    }

    /** A black ruled box round the line to remember. */
    private android.graphics.drawable.Drawable box() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(PAPER);
        g.setStroke(Math.max(2, (int) (2 * d)), INK);
        return g;
    }

    // ---------------------------------------------------------------- bird calls
    private String audio(Entry e) {
        String a = e.get("audio");
        if (a.isEmpty()) return null;
        for (String ext : new String[]{".ogg"}) {
            String path = "nature/birds/" + a + ext;
            try { getAssets().openFd(path).close(); return path; } catch (Exception ignored) { }
        }
        return null;
    }

    private android.graphics.Bitmap photo(String folder, String id) {
        try (java.io.InputStream in = getAssets().open("nature/" + folder + "/" + id + ".jpg")) {
            return android.graphics.BitmapFactory.decodeStream(in);
        } catch (Exception ignored) { return null; }
    }

    /** "Recording: author, CC BY-SA 4.0. Wikimedia Commons." from the folder's CREDITS.txt, by file name. */
    private String credit(String folder, String file, String what) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open("nature/" + folder + "/CREDITS.txt"), "UTF-8"))) {
            for (String l; (l = r.readLine()) != null; )
                if (l.startsWith(file + "|")) {
                    String[] p = l.split("\\|");
                    return what + ": " + (p.length > 2 ? p[2] : "") + (p.length > 3 ? ", " + p[3] : "") + ". Wikimedia Commons.";
                }
        } catch (Exception ignored) { }
        return "";
    }

    private void toggle(String path) {
        if (player != null) { stopPlaying(); return; }
        try {
            AssetFileDescriptor fd = getAssets().openFd(path);
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            fd.close();
            player.setOnCompletionListener(mp -> stopPlaying());
            player.prepare();
            player.start();
            if (playLine != null) playLine.setText("■ stop");
        } catch (Exception ex) {
            stopPlaying();
            toast("Couldn't play that recording.");
        }
    }

    private void stopPlaying() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            player.release();
            player = null;
        }
        if (playLine != null) playLine.setText("▶ play the call");
    }

    // ---------------------------------------------------------------- the print, drawn
    /**
     * Front and hind print side by side with a centimetre ruler under them. Life size when both fit
     * the screen (the phone knows its own dots per inch), otherwise scaled down, and it says so.
     */
    static final class Track extends View {
        private final Entry e;
        private final float fw, fl, hw, hl;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), paper = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dp, pxPerCm;
        private float scale = 1;

        Track(Context c, Entry e) {
            super(c);
            this.e = e;
            float[] f = wh(e.get("front")), h = wh(e.get("hind"));
            fw = f[0]; fl = f[1]; hw = h[0]; hl = h[1];
            ink.setColor(INK);
            paper.setColor(PAPER);
            DisplayMetrics m = c.getResources().getDisplayMetrics();
            dp = m.density;
            float xdpi = m.xdpi > 60 ? m.xdpi : m.densityDpi;           // some phones report nonsense
            pxPerCm = xdpi / 2.54f;
            txt.setColor(FADE);
            txt.setTextSize(9.5f * m.scaledDensity);
            txt.setTypeface(Fonts.mono(c));
        }

        private static float[] wh(String s) {
            try {
                String[] p = s.split("x");
                return new float[]{Float.parseFloat(p[0].trim()), Float.parseFloat(p[1].trim())};
            } catch (Exception ex) { return new float[]{5, 5}; }
        }

        /** Room the claws and dewclaws need beyond the print's own box, as a fraction of its length. */
        private float reach() { return e.get("print").startsWith("bear:grizzly") ? 0.45f : e.get("print").startsWith("hoof") ? 0.3f : 0.2f; }

        @Override
        protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            float gap = 1.2f, maxH = getResources().getDisplayMetrics().heightPixels * 0.5f;
            float s = pxPerCm;
            float needW = (fw + hw + gap) * s * 1.15f, needH = Math.max(fl, hl) * (1 + 2 * reach()) * s;
            scale = Math.min(1, Math.min(w / needW, maxH / needH));
            float boxH = Math.max(fl, hl) * (1 + 2 * reach()) * s * scale;
            setMeasuredDimension(w, (int) (boxH + 46 * dp));
        }

        @Override
        protected void onDraw(Canvas c) {
            final float s = pxPerCm * scale;
            float w = getWidth(), boxH = getHeight() - 46 * dp;
            float total = (fw + hw) * s, gap = (w - total) / 3;
            float fx = gap + fw * s / 2, hx = 2 * gap + fw * s + hw * s / 2, cy = boxH / 2;
            final Paint[] cur = {ink};
            Prints pr = new Prints(new Prints.Pen() {
                public void ink(boolean i) { cur[0] = i ? ink : paper; }
                public void ellipse(float x, float y, float rx, float ry, float deg) {
                    c.save();
                    c.rotate(deg, x, y);
                    c.drawOval(new RectF(x - rx, y - ry, x + rx, y + ry), cur[0]);
                    c.restore();
                }
                public void poly(float[] q) {
                    Path p = new Path();
                    p.moveTo(q[0], q[1]);
                    for (int i = 2; i < q.length; i += 2) p.lineTo(q[i], q[i + 1]);
                    p.close();
                    c.drawPath(p, cur[0]);
                }
                public void line(float x1, float y1, float x2, float y2, float wd) {
                    Paint pp = new Paint(cur[0]);
                    pp.setStyle(Paint.Style.STROKE);
                    pp.setStrokeCap(Paint.Cap.ROUND);
                    pp.setStrokeWidth(Math.max(1, wd));
                    c.drawLine(x1, y1, x2, y2, pp);
                }
            });
            pr.draw(e.get("print"), false, fx, cy, s, fw, fl);
            pr.draw(e.get("print"), true, hx, cy, s, hw, hl);
            float ly = boxH + 14 * dp;
            txt.setTextAlign(Paint.Align.CENTER);
            c.drawText("FRONT", fx, ly, txt);
            c.drawText("HIND", hx, ly, txt);
            // the ruler: whole centimetres, a longer tick every 5
            int cm = (int) Math.min(30, Math.floor((w - 8 * dp) / s));
            cm = cm >= 10 ? cm - cm % 5 : cm;
            float rx = (w - cm * s) / 2, ry = boxH + 26 * dp;
            Paint rule = new Paint(ink);
            rule.setStrokeWidth(Math.max(1, dp));
            c.drawLine(rx, ry, rx + cm * s, ry, rule);
            for (int i = 0; i <= cm; i++) c.drawLine(rx + i * s, ry, rx + i * s, ry - (i % 5 == 0 ? 6 : 3) * dp, rule);
            txt.setTextAlign(Paint.Align.LEFT);
            String note = scale >= 0.999f ? cm + " cm · life size" : cm + " cm · " + Math.round(scale * 100) + "% of life size";
            c.drawText(note, rx, ry + 14 * dp, txt);
        }
    }
}
