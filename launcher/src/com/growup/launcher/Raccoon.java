package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.session.MediaController;
import android.view.View;
import android.view.ViewTreeObserver;

import java.util.Calendar;

/**
 * A tiny 8-bit raccoon that walks to whatever the d-pad has selected and sits beside it.
 *   - wears a red toque when it's below zero, a nightcap after bedtime
 *   - curls up asleep (zZ) when you leave the d-pad alone for a while
 *   - holds up a letter in the inbox when there's something new
 *   - music notes on the NOW PLAYING buttons, a hockey stick on the NHL scores
 *   - a happy hop with sparkles on a TODAY item you've already done
 * It only animates while moving or for a moment on arriving, so an e-ink screen isn't
 * redrawing all the time. Hidden while you use touch.
 */
final class Raccoon extends View implements ViewTreeObserver.OnPreDrawListener,
        ViewTreeObserver.OnGlobalFocusChangeListener, ViewTreeObserver.OnTouchModeChangeListener {

    /** Tag of the empty spot at the start of a TODAY line where the raccoon sits. */
    static final String SEAT = "coonseat";
    private static final long ACT = 2400, BEAT = 340;

    // K ink, G grey fur, L light fur, W white, R red.
    static final String[] WALK1 = {
            "............K...K....",
            "...........KGK.KGK...",
            "..........KGGGGGGGK..",
            "..........KWWGGGWWK..",
            "..........KKWKKKWKKK.",
            "..........KGKKGKKWWWK",
            "...........KGGGGWWWK.",
            "..KK.......KKGGGGKK..",
            ".KGGK.....KGGGGGGK...",
            "KKKKKK..KKGGGGGGGGK..",
            "KGGGGKKKGGGGGGGGGGK..",
            "KKKKKKGGGGGGGGGGGLK..",
            ".KGGKGGGGGGGGGGGLLK..",
            "..KKKKGGGGGGGGGGKK...",
            ".....KGK....KGK......",
            ".....KK.....KK.......",
    };
    static final String[] WALK2 = {
            "............K...K....",
            "...........KGK.KGK...",
            "..........KGGGGGGGK..",
            "..........KWWGGGWWK..",
            "..........KKWKKKWKKK.",
            "..........KGKKGKKWWWK",
            "...........KGGGGWWWK.",
            "..KK.......KKGGGGKK..",
            ".KGGK.....KGGGGGGK...",
            "KKKKKK..KKGGGGGGGGK..",
            "KGGGGKKKGGGGGGGGGGK..",
            "KKKKKKGGGGGGGGGGGLK..",
            ".KGGKGGGGGGGGGGGLLK..",
            "..KKKKGGGGGGGGGGKK...",
            "......KGK..KGK.......",
            "......KK...KK........",
    };
    static final String[] BLINK = {
            "............K...K....",
            "...........KGK.KGK...",
            "..........KGGGGGGGK..",
            "..........KWWGGGWWK..",
            "..........KKKKKKKKKK.",
            "..........KGKKGKKWWWK",
            "...........KGGGGWWWK.",
            "..KK.......KKGGGGKK..",
            ".KGGK.....KGGGGGGK...",
            "KKKKKK..KKGGGGGGGGK..",
            "KGGGGKKKGGGGGGGGGGK..",
            "KKKKKKGGGGGGGGGGGLK..",
            ".KGGKGGGGGGGGGGGLLK..",
            "..KKKKGGGGGGGGGGKK...",
            ".....KGK....KGK......",
            ".....KK.....KK.......",
    };

    /** An accessory: pixels drawn at (x, y) in sprite pixels from the raccoon's top-left. */
    static final class Acc {
        final int x, y;
        final String[] px;
        Acc(int x, int y, String[] px) { this.x = x; this.y = y; this.px = px; }
    }

    static final Acc TOQUE = new Acc(10, -4, new String[]{"....W....", "...RRR...", "..RRRRR..", ".RRRRRRR.", "WWWWWWWWW"});
    static final Acc NIGHTCAP = new Acc(8, -4, new String[]{"W..........", "KG.........", ".KGGL......", "..LGGGLG...", "...LLLLLLL."});
    static final Acc LETTER = new Acc(18, 5, new String[]{"KKKKKKK", "KKWWWKK", "KWKWKWK", "KWWRWWK", "KKKKKKK"});
    static final Acc NOTE1 = new Acc(3, -5, new String[]{"..K.", "..KK", "..K.", "KKK.", "KK.."});
    static final Acc NOTE2 = new Acc(7, -3, new String[]{"..K.", "..KK", "..K.", "KKK.", "KK.."});
    static final Acc STICK = new Acc(16, 8, new String[]{"K...........", ".K..........", "..K.........", "...K........", "....K.......", ".....K......", ".....KKRRK...KK"});
    static final Acc STAR1 = new Acc(-3, 1, new String[]{".R.", "RRR", ".R."});
    static final Acc STAR2 = new Acc(21, -2, new String[]{".R.", "RRR", ".R."});
    static final Acc SNOW1 = new Acc(-2, -6, new String[]{"G......G.....G......", ".......GG.........G.", "...G.........G......", "..........G.......G."});
    static final Acc SNOW2 = new Acc(-2, -5, new String[]{"....G.......G......G", ".G.........G........", ".......G........G...", "..G.........G......."});
    static final Acc SHADES = new Acc(10, 3, new String[]{".KKKK.KKKKK", "KKKKKKKKKK.", ".KKK..KKK.."});
    static final Acc Z1 = new Acc(16, -5, new String[]{"KKK", ".K.", "KKK"});
    static final Acc Z2 = new Acc(19, -9, new String[]{"KKKK", "..K.", ".K..", "KKKK"});

    // The fox (O = orange): shows up instead while a text / chat from Jo is waiting.
    static final String[] FOX_WALK1 = {
            "...........K....K....",
            "..........KOK..KOK...",
            "..........KOOKKOOOK..",
            "..........KOOOOOOOK..",
            "..........KOKOOOKOKK.",
            "..........KWOOOOOWWWK",
            "...........KWWWWWWWK.",
            "..KK.......KKOOOOKK..",
            ".KWWK.....KOOOOOOK...",
            "KWWWOKK.KKOOOOOOOOK..",
            "KWWOOOOKOOOOOOOOOOK..",
            "KWOOOOOOOOOOOOOOOWK..",
            ".KKOOOOOOOOOOOOOWWK..",
            "...KKKOOOOOOOOOOKK...",
            ".....KKK....KKK......",
            ".....KK.....KK.......",
    };
    static final String[] FOX_WALK2 = {
            "...........K....K....",
            "..........KOK..KOK...",
            "..........KOOKKOOOK..",
            "..........KOOOOOOOK..",
            "..........KOKOOOKOKK.",
            "..........KWOOOOOWWWK",
            "...........KWWWWWWWK.",
            "..KK.......KKOOOOKK..",
            ".KWWK.....KOOOOOOK...",
            "KWWWOKK.KKOOOOOOOOK..",
            "KWWOOOOKOOOOOOOOOOK..",
            "KWOOOOOOOOOOOOOOOWK..",
            ".KKOOOOOOOOOOOOOWWK..",
            "...KKKOOOOOOOOOOKK...",
            "......KKK..KKK.......",
            "......KK...KK........",
    };
    static final String[] FOX_BLINK = {
            "...........K....K....",
            "..........KOK..KOK...",
            "..........KOOKKOOOK..",
            "..........KOKOOOKOK..",
            "..........KOOOOOOOKK.",
            "..........KWOOOOOWWWK",
            "...........KWWWWWWWK.",
            "..KK.......KKOOOOKK..",
            ".KWWK.....KOOOOOOK...",
            "KWWWOKK.KKOOOOOOOOK..",
            "KWWOOOOKOOOOOOOOOOK..",
            "KWOOOOOOOOOOOOOOOWK..",
            ".KKOOOOOOOOOOOOOWWK..",
            "...KKKOOOOOOOOOOKK...",
            ".....KKK....KKK......",
            ".....KK.....KK.......",
    };

    /** Lying down: the blink frame without legs, drawn 2 pixels lower. */
    static final String[] SLEEP = java.util.Arrays.copyOf(BLINK, BLINK.length - 2);
    static final String[] BIKE = java.util.Arrays.copyOf(WALK1, WALK1.length - 2);       // legs tucked onto the pedals
    static final String[] FOX_SLEEP = java.util.Arrays.copyOf(FOX_BLINK, FOX_BLINK.length - 2);

    /** In ReaderActivity.PREFS: comma-separated names; a waiting message from one turns it into a fox. */
    static final String PREF_FOX = "fox_names";

    /** Is there a text / chat (not email) from one of the fox names still in the notifications? */
    static boolean foxTime(Context c) {
        String names = c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getString(PREF_FOX, "Jo");
        for (NotifService.Convo cv : NotifService.convos()) {
            if (!cv.live || "email".equals(cv.app)) continue;
            if (isFoxName(cv.title, names)) return true;
            for (NotifService.Msg m : cv.msgs) if (!m.me && isFoxName(m.sender, names)) return true;
        }
        return false;
    }

    static boolean isFoxName(String who, String names) {
        if (who == null) return false;
        String w = who.trim().toLowerCase(java.util.Locale.US);
        String first = w.split("[^\\p{L}]+", 2)[0];
        for (String n : names.split(",")) {
            n = n.trim().toLowerCase(java.util.Locale.US);
            if (n.isEmpty()) continue;
            if (w.equals(n) || first.equals(n) || (n.contains(" ") && w.startsWith(n))) return true;
        }
        return false;
    }

    private static final long SLEEP_AFTER = 45000, SLEEP_AFTER_BEDTIME = 15000;

    private final Activity act;
    private final Paint paint = new Paint();
    private final int px, w, h;
    private final float density;
    private float x = Float.NaN, y;
    private int step;
    private long lastStep, lastPoke = System.currentTimeMillis(), arrived;
    private boolean blinking, shown, wasMoving, zTick;
    private final int[] tmp = new int[2], me = new int[2];

    // mood, worked out when the selection changes (not every frame)
    private Acc hat, prop;
    private Acc[] acting;                      // a TODAY line's prop, two frames: acted out on arriving
    private String actKind = "";
    private boolean celebrate, bedtime, fox;

    Raccoon(Activity a) {
        super(a);
        act = a;
        density = a.getResources().getDisplayMetrics().density;
        px = Math.max(1, Math.round(1.15f * density));
        w = WALK1[0].length() * px;
        h = WALK1.length * px;
        setClickable(false);
        setFocusable(false);
        setWillNotDraw(false);
        tick();
    }

    /** Any key press: wake up. */
    void poke() {
        boolean wasAsleep = asleep();
        lastPoke = System.currentTimeMillis();
        if (wasAsleep) invalidate();
    }

    private boolean asleep() {
        return System.currentTimeMillis() - lastPoke > (bedtime ? SLEEP_AFTER_BEDTIME : SLEEP_AFTER);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ViewTreeObserver o = getViewTreeObserver();
        o.addOnPreDrawListener(this);
        o.addOnGlobalFocusChangeListener(this);
        o.addOnTouchModeChangeListener(this);
    }

    @Override protected void onDetachedFromWindow() {
        ViewTreeObserver o = getViewTreeObserver();
        o.removeOnPreDrawListener(this);
        o.removeOnGlobalFocusChangeListener(this);
        o.removeOnTouchModeChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override public void onGlobalFocusChanged(View oldFocus, View newFocus) {
        lastPoke = System.currentTimeMillis();
        mood(newFocus);
        invalidate();
    }

    @Override public void onTouchModeChanged(boolean touch) { invalidate(); }

    // ---------------------------------------------------------------- mood
    private void mood(View f) {
        Context c = getContext();
        bedtime = pastBedtime();
        android.content.SharedPreferences wx = Weather.prefs(c);
        boolean cold = wx.getLong("at", 0) != 0 && wx.getInt("temp", 1) <= 0;
        hat = bedtime ? NIGHTCAP : cold ? TOQUE : null;
        fox = foxTime(c);

        String tag = tagOf(f);
        prop = null;
        celebrate = false;
        actKind = lineKind(c, tag);
        acting = lineProps(actKind);
        if (tag.startsWith("media:")) {
            MediaController mc = Media.current(c);
            if (mc != null && Media.isPlaying(mc)) prop = NOTE1;
        } else if (tag.startsWith("nhl:")) {
            prop = STICK;
        } else if (tag.startsWith("weather:") || tag.equals("glance")) {
            int code = wx.getInt("code", -1);
            if ((code >= 71 && code <= 77) || code == 85 || code == 86) prop = SNOW1;
            else if ((code == 0 || code == 1) && !bedtime) prop = SHADES;
        } else if (tag.startsWith("home:")) {
            if (NotifService.count(tag.substring("home:".length())) > 0) prop = LETTER;
        } else if (tag.startsWith("inbox:")) {
            for (NotifService.Convo cv : NotifService.convos()) if (cv.live) { prop = LETTER; break; }
        } else if (tag.startsWith("today:")) {
            celebrate = Streaks.doneToday(c, tag.substring("today:".length()));
        }
    }

    /** Which prop a TODAY line hands the raccoon: dumbbell, Bible, pencil, stick, flags, popcorn, shoes or bike. */
    private static String lineKind(Context c, String tag) {
        if (tag.equals("today:read:workout")) return "workout";
        if (tag.equals("today:read:bible")) return "bible";
        if (tag.equals("today:read:news")) return "news";
        if (tag.equals("today:mixtape")) return "mixtape";
        if (tag.equals("todo:fold")) return "todo";
        if (tag.equals("nhl:fold")) return "hockey";
        if (tag.equals("f1:fold")) return "f1";
        if (tag.equals("films:fold")) return "films";
        if (tag.equals("french:fold")) return "french";
        if (tag.equals("chess:fold")) return "chess";
        if (tag.startsWith("tool:")) {                    // TOOLS on the APPS page: each brings its own prop
            switch (tag.substring(5)) {
                case "f1": return "f1";
                case "hockey": return "hockey";
                case "to do": return "todo";
                case "films": return "films";
                case "tuner": return "guitar";
                case "memo": return "mixtape";
                case "passes": return "pass";
                case "strava": return Math.random() < 0.5 ? "bike" : "run";
                case "wealthsimple": return "coin";
                case "signal": return "chat";
                case "camera": return "camera";
                case "contacts": return "book";
                case "calculator": return "calc";
                case "calendar": return "cal";
                case "notes": return "todo";
                case "reading": case "read & watch": return "book";
                case "groceries": return "todo";
                case "from computer": return "chat";
                case "photos": return "camera";
                case "sounds": return "sleep";
                case "almanac": return "chart";
                case "natureboy": return "tracks";
                case "mount sima": return "skis";
                case "texts on computer": return "chat";
                case "spotify": return "mixtape";
                case "podcasts": return "mixtape";
                case "folder:listen": return "mixtape";
                case "folder:follow": return "hockey";
                case "folder:plan": return "todo";
                case "folder:people": return "book";
                case "folder:outside": return "tracks";
            }
        }
        if (tag.equals("strava:fold")) return Math.random() < 0.5 ? "bike" : "run";   // a runner or a cyclist, at random
        return "";
    }

    private static String tagOf(View v) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null)
            if (x.getTag() instanceof String) return (String) x.getTag();
        return "";
    }

    static boolean pastBedtime() {
        Calendar c = Calendar.getInstance();
        int m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int bed = Config.BEDTIME_HOUR * 60 + Config.BEDTIME_MIN, wake = Config.WAKE_HOUR * 60;
        return bed > wake ? (m >= bed || m < wake) : (m >= bed && m < wake);
    }

    // ---------------------------------------------------------------- position
    /** Where it should sit: just left of the selected thing, vertically centred on it. */
    private boolean target(float[] out) {
        if (isInTouchMode() || !Sections.on(getContext(), "raccoon")) return false;
        View f = act.getCurrentFocus();
        if (f == null || f == this || !f.isShown()) return false;
        View seat = f instanceof android.view.ViewGroup ? f.findViewWithTag(SEAT) : null;
        getLocationInWindow(me);
        float tx, ty;
        if (seat != null) {                                // a TODAY line keeps a seat for it, inside the line
            seat.getLocationInWindow(tmp);
            tx = tmp[0] - me[0] + (seat.getWidth() - w) / 2f;
            ty = tmp[1] - me[1] + (seat.getHeight() - h) / 2f;
        } else {
            f.getLocationInWindow(tmp);
            tx = tmp[0] - me[0] - w + 4 * density;         // tucks 4dp into the highlight
            ty = tmp[1] - me[1] + (f.getHeight() - h) / 2f;
        }
        if (tx < 0) tx = 0;
        if (ty < -h || ty > getHeight()) return false;     // scrolled out of sight
        out[0] = tx;
        out[1] = ty;
        return true;
    }

    private final float[] t = new float[2];

    @Override public boolean onPreDraw() {
        boolean want = target(t);
        if (want != shown) {
            shown = want;
            if (shown) mood(act.getCurrentFocus());
            invalidate();
        }
        if (shown && (Float.isNaN(x) || Math.abs(t[0] - x) > 0.5f || Math.abs(t[1] - y) > 0.5f)) invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        if (!shown || !target(t)) { x = Float.NaN; return; }
        if (Float.isNaN(x)) { x = -w; y = t[1]; }           // first time: walk in from the edge
        float dx = t[0] - x, dy = t[1] - y;
        boolean moving = Math.abs(dx) > 0.5f || Math.abs(dy) > 0.5f;
        long now = System.currentTimeMillis();
        String[] frame = WALK1;
        int hop = 0;
        if (moving) {
            x += dx * 0.22f + Math.signum(dx) * Math.min(Math.abs(dx), px * 0.6f);
            y += dy * 0.22f + Math.signum(dy) * Math.min(Math.abs(dy), px * 0.6f);
            if (now - lastStep > 110) { step++; lastStep = now; }
            if (step % 2 == 1) { frame = WALK2; hop = -px; }
            postInvalidateOnAnimation();
        } else {
            x = t[0];
            y = t[1];
            if (wasMoving) arrived = now;
            if (blinking) frame = BLINK;
            if (celebrate && now - arrived < 900) {          // two little hops
                if (((now - arrived) / 150) % 2 == 0) hop = -2 * px;
                postInvalidateOnAnimation();
            }
        }
        wasMoving = moving;
        int ox = Math.round(x), oy = Math.round(y);

        if (!moving && asleep()) {
            Acc cap = bedtime ? NIGHTCAP : hat;
            paint(c, paint, fox ? FOX_SLEEP : SLEEP, cap, zTick ? Z1 : Z2, ox, oy + 2 * px, px, palette(getContext()));
            return;
        }
        if (acting != null) {                              // a TODAY line: hold its prop, and act it out on arriving
            boolean act = !moving && now - arrived < ACT;
            int beat = act ? (int) (((now - arrived) / BEAT) % 2) : 0;
            if (act) postInvalidateDelayed(BEAT / 2);
            String[] fr = actKind.equals("bike") ? BIKE : actKind.equals("run") && beat == 1 ? WALK2
                    : moving ? frame : (blinking ? BLINK : WALK1);
            if (moving && !actKind.equals("bike")) {
                paint(c, paint, frame, hat, null, ox, oy + hop, px, palette(getContext()));
                return;
            }
            paint(c, paint, fr, hat, acting[beat], ox, oy + hop, px, palette(getContext()));
            return;
        }
        Acc extra = prop;
        if (prop == NOTE1 && ((now / 600) % 2 == 1)) extra = NOTE2;
        if (prop == SNOW1 && ((now / 700) % 2 == 1)) extra = SNOW2;
        if (celebrate && !moving) extra = ((now / 300) % 2 == 0) ? STAR1 : STAR2;
        if (fox) frame = frame == WALK2 ? FOX_WALK2 : frame == BLINK ? FOX_BLINK : FOX_WALK1;
        paint(c, paint, frame, hat, moving && prop != LETTER ? null : extra, ox, oy + hop, px, palette(getContext()));
    }

    // ---------------------------------------------------------------- drawing (shared with the wallpaper)
    /** Colours for K, G, L, W, R, O. */
    static final int[] LIGHT = {0xFF111111, 0xFF8A8A8A, 0xFFD2D2D2, 0xFFFFFFFF, 0xFF111111, 0xFF555555};   // black and white: the fox is dark grey

    /**
     * Thermo-Autochrome, like the roll: no true black (the darks are all three dyes, a brown-black),
     * slate fur from cyan and a touch of magenta, cream paper, a magenta-red toque, and a fox in
     * yellow-and-magenta orange.
     */
    static final int[] AUTOCHROME = {0xFF2B2420, 0xFF6E8A96, 0xFFCFC6B2, 0xFFFBF6EA, 0xFFD6384E, 0xFFE07A2E};

    /** The colours to draw in: Thermo-Autochrome when the colour setting is on, else black and white. */
    static int[] palette(Context c) {
        return Sections.on(c, "rollcolour") ? AUTOCHROME : LIGHT;
    }

    /**
     * Draws a frame plus up to two accessories, with a 1-pixel outline in the W colour.
     */
    static void paint(Canvas c, Paint p, String[] frame, Acc a1, Acc a2, int ox, int oy, int px, int[] col) {
        if (lum(col[3]) >= 128) {                                      // on paper: printed in dots, like everything else
            Printed pr = printed(frame, a1, a2, px, col);
            c.drawBitmap(pr.bmp, ox + pr.left * px, oy + pr.top * px, null);
            return;
        }
        flat(c, p, frame, a1, a2, ox, oy, px, col);                    // dark wallpaper: plain pixels
    }

    private static int lum(int c) {
        return (int) (0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255));
    }

    /** A pose, printed once: where its top-left sits (in sprite pixels) and the dots. */
    private static final class Printed {
        int left, top;
        android.graphics.Bitmap bmp;
    }

    private static final java.util.Map<String, Printed> PRINTS = new java.util.LinkedHashMap<String, Printed>(32, 0.75f, true) {
        protected boolean removeEldestEntry(java.util.Map.Entry<String, Printed> e) { return size() > 48; }
    };

    private static Printed printed(String[] frame, Acc a1, Acc a2, int px, int[] col) {
        String key = System.identityHashCode(frame) + ":" + System.identityHashCode(a1) + ":" + System.identityHashCode(a2)
                + ":" + px + ":" + java.util.Arrays.hashCode(col);
        Printed pr = PRINTS.get(key);
        if (pr == null) { pr = print(frame, a1, a2, px, col); PRINTS.put(key, pr); }
        return pr;
    }

    /**
     * The sprite as a thermal print: each of its pixels split into a few cells, then dithered into round
     * dots - in colour, three dye layers (cyan, magenta, yellow) a hair out of register on cream, the way
     * the roll is printed; in black and white, black dots on white. The flat colours turn to speckle.
     */
    private static Printed print(String[] frame, Acc a1, Acc a2, int px, int[] col) {
        String[][] layers = {frame, a1 == null ? null : a1.px, a2 == null ? null : a2.px};
        int[][] at = {{0, 0}, a1 == null ? null : new int[]{a1.x, a1.y}, a2 == null ? null : new int[]{a2.x, a2.y}};
        int minR = 0, minK = 0, maxR = 0, maxK = 0;
        for (int l = 0; l < 3; l++) {
            if (layers[l] == null) continue;
            int len = 0;
            for (String row : layers[l]) len = Math.max(len, row.length());
            minK = Math.min(minK, at[l][0] - 1);
            minR = Math.min(minR, at[l][1] - 1);
            maxK = Math.max(maxK, at[l][0] + len + 1);
            maxR = Math.max(maxR, at[l][1] + layers[l].length + 1);
        }
        int w = maxK - minK, h = maxR - minR;
        int[] grid = new int[w * h];                                       // 0 = nothing there
        for (int pass = 0; pass < 2; pass++) {                             // outlines first, then fills on top
            for (int l = 0; l < 3; l++) {
                String[] f = layers[l];
                if (f == null) continue;
                int len = 0;
                for (String row : f) len = Math.max(len, row.length());
                for (int r = -1; r <= f.length; r++) for (int k = -1; k <= len; k++) {
                    char ch = at(f, r, k);
                    int color;
                    if (pass == 0) {
                        if (ch != '.') continue;
                        if (at(f, r - 1, k) == '.' && at(f, r + 1, k) == '.' && at(f, r, k - 1) == '.' && at(f, r, k + 1) == '.') continue;
                        color = col[3];
                    } else {
                        switch (ch) {
                            case 'K': color = col[0]; break;
                            case 'G': color = col[1]; break;
                            case 'L': color = col[2]; break;
                            case 'W': color = col[3]; break;
                            case 'R': color = col[4]; break;
                            case 'O': color = col.length > 5 ? col[5] : col[4]; break;
                            default: continue;
                        }
                    }
                    int gx = at[l][0] + k - minK, gy = at[l][1] + r - minR;
                    if (gx < 0 || gy < 0 || gx >= w || gy >= h) continue;
                    if (pass == 0 && grid[gy * w + gx] != 0) continue;
                    grid[gy * w + gx] = color;
                }
            }
        }

        int s = 2;                                                         // each sprite pixel: 2 x 2 dots
        float cell = px / (float) s;
        int cw = w * s, ch = h * s;
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(w * px, h * px, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint paper = new Paint();
        boolean colour = (col[3] & 0xFFFFFF) != 0xFFFFFF;                  // cream paper: the colour print
        paper.setColor(colour ? col[3] : 0xFFFFFFFF);
        for (int i = 0; i < grid.length; i++)
            if (grid[i] != 0) c.drawRect((i % w) * px, (i / w) * px, (i % w + 1) * px, (i / w + 1) * px, paper);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        float rad = cell * 0.6f;
        if (colour) {
            dot.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.MULTIPLY));
            int[] ink = {0xFF16A6C9, 0xFFD6388E, 0xFFF4D21E};
            float[][] off = {{0, 0}, {0.3f, 0.15f}, {-0.15f, 0.3f}};
            int[] shift = {16, 8, 0};
            for (int k = 0; k < 3; k++) {
                float[] g = new float[cw * ch];                              // how much of this dye each cell wants
                for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
                    int v = grid[(y / s) * w + x / s];
                    // the dye it takes, over what the cream paper already gives
                    g[y * cw + x] = v == 0 ? -1 : Math.max(0, ((col[3] >> shift[k]) & 255) - ((v >> shift[k]) & 255));
                }
                dot.setColor(ink[k]);
                dither(c, dot, g, cw, ch, cell, rad, off[k]);
            }
        } else {
            dot.setColor(0xFF111111);
            float[] g = new float[cw * ch];
            for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
                int v = grid[(y / s) * w + x / s];
                g[y * cw + x] = v == 0 ? -1 : 255 - lum(v);
            }
            dither(c, dot, g, cw, ch, cell, rad, new float[]{0, 0});
        }
        Printed pr = new Printed();
        pr.left = minK;
        pr.top = minR;
        pr.bmp = out;
        return pr;
    }

    /** Floyd-Steinberg over the cells (-1 = outside the sprite): a dot wherever the ink adds up. */
    private static void dither(Canvas c, Paint dot, float[] g, int cw, int ch, float cell, float rad, float[] off) {
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            int i = y * cw + x;
            if (g[i] < -0.5f) continue;
            float want = g[i], got = want >= 128 ? 255 : 0, e = want - got;
            if (got > 0) c.drawCircle((x + 0.5f + off[0]) * cell, (y + 0.5f + off[1]) * cell, rad, dot);
            if (x + 1 < cw && g[i + 1] >= 0) g[i + 1] = Math.max(0, g[i + 1] + e * 7 / 16);
            if (y + 1 < ch) {
                if (x > 0 && g[i + cw - 1] >= 0) g[i + cw - 1] = Math.max(0, g[i + cw - 1] + e * 3 / 16);
                if (g[i + cw] >= 0) g[i + cw] = Math.max(0, g[i + cw] + e * 5 / 16);
                if (x + 1 < cw && g[i + cw + 1] >= 0) g[i + cw + 1] = Math.max(0, g[i + cw + 1] + e / 16);
            }
        }
    }

    private static void flat(Canvas c, Paint p, String[] frame, Acc a1, Acc a2, int ox, int oy, int px, int[] col) {
        // outline pass, then fill pass
        for (int pass = 0; pass < 2; pass++) {
            draw(c, p, frame, 0, 0, ox, oy, px, col, pass == 0);
            if (a1 != null) draw(c, p, a1.px, a1.x, a1.y, ox, oy, px, col, pass == 0);
            if (a2 != null) draw(c, p, a2.px, a2.x, a2.y, ox, oy, px, col, pass == 0);
        }
    }

    private static void draw(Canvas c, Paint p, String[] f, int ax, int ay, int ox, int oy, int px, int[] col, boolean outline) {
        for (int r = -1; r <= f.length; r++) {
            int len = 0;
            for (String row : f) len = Math.max(len, row.length());
            for (int k = -1; k <= len; k++) {
                char ch = at(f, r, k);
                int color;
                if (outline) {
                    if (ch != '.') continue;
                    if (at(f, r - 1, k) == '.' && at(f, r + 1, k) == '.' && at(f, r, k - 1) == '.' && at(f, r, k + 1) == '.') continue;
                    color = col[3];
                } else {
                    switch (ch) {
                        case 'K': color = col[0]; break;
                        case 'G': color = col[1]; break;
                        case 'L': color = col[2]; break;
                        case 'W': color = col[3]; break;
                        case 'R': color = col[4]; break;
                        case 'O': color = col.length > 5 ? col[5] : col[4]; break;
                        default: continue;
                    }
                }
                p.setColor(color);
                int x0 = ox + (ax + k) * px, y0 = oy + (ay + r) * px;
                c.drawRect(x0, y0, x0 + px, y0 + px, p);
            }
        }
    }

    private static char at(String[] f, int r, int k) {
        return r >= 0 && r < f.length && k >= 0 && k < f[r].length() ? f[r].charAt(k) : '.';
    }

    // ---------------------------------------------------------------- slow timer: blinks, snores
    private void tick() {
        postDelayed(new Runnable() {
            public void run() {
                if (shown) {
                    boolean f = foxTime(getContext());
                    if (f != fox) { fox = f; invalidate(); }
                    if (asleep()) {
                        zTick = !zTick;                       // zZ drift, once every 1.5 s
                        invalidate();
                    } else if (prop == SNOW1 || prop == NOTE1) {
                        invalidate();                         // flakes fall / notes bob, gently
                    } else if (Math.random() < 0.4) {
                        blinking = true;
                        invalidate();
                        postDelayed(new Runnable() {
                            public void run() { blinking = false; invalidate(); }
                        }, 160);
                    }
                }
                tick();
            }
        }, 1500);
    }

    // ---------------------------------------------------------------- the props, two frames each
    private static Acc a(int x, int y, String... rows) { return new Acc(x, y, rows); }

    private static final String[] BELL = {"K.........K", "KK.......KK", "KKKKKKKKKKK", "KK.......KK", "K.........K"};

    static Acc[] lineProps(String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "workout": return new Acc[]{a(10, -4, BELL), a(10, -7, BELL)};
            case "bible": return new Acc[]{
                    a(16, 8, "KKKKKKKK.", "KWWWKWWWK", "KWGWKWGWK", "KWWWKWWWK", "KKKKKKKKK"),
                    a(16, 8, "KKKKKKKK.", "KWWWKKWWK", "KWGWKKGWK", "KWWWKKWWK", "KKKKKKKKK")};
            case "news": return new Acc[]{
                    a(15, 6, "KKKKKKKK", "KWRRRRWK", "KWWWWWWK", "KWGGWGGK", "KWGGWGGK", "KKKKKKKK"),
                    a(15, 5, "KKKKKKKK", "KWRRRRWK", "KWWWWWWK", "KWGGWGGK", "KWGGWGGK", "KKKKKKKK")};
            case "todo": return new Acc[]{
                    a(17, 5, "....K", "...KR", "..KW.", ".KW..", "KK..."),
                    a(18, 6, "....K", "...KR", "..KW.", ".KW..", "KK...")};
            case "hockey": return new Acc[]{
                    a(16, 8, "K...........", ".K..........", "..K.........", "...K........", "....K.......", ".....K......", ".....KKRRK...KK"),
                    a(16, 8, "K...........", ".K..........", "..K.........", "...K........", "....K.......", ".....K......", ".....KKRRK.KK..")};
            case "f1": return new Acc[]{
                    a(17, -6, "K.KWKW", "KKWKWK", "K.KWKW", "KWKWK.", "K.....", "K....."),
                    a(17, -6, "K.KWK.", "KKWKWK", "K.KWKW", "K.KWKW", "K.....", "K.....")};
            case "films": return new Acc[]{
                    a(16, 7, "W.W.W.", "RWRWRW", "RWRWRW", ".RWRW.", ".RWRW."),
                    a(16, 6, ".W.W.W", "RWRWRW", "RWRWRW", ".RWRW.", ".RWRW.")};
            case "french": return new Acc[]{                  // the fleurdelisé, waving: cross and four fleurs
                    a(17, -9, "KKKKKWKKKK", "KKWKKWKKWK", "KKKKKWKKKK", "KWWWWWWWWW", "KKKKKWKKKK", "KKWKKWKKWK", "KKKKKWKKKK", "K", "K"),
                    a(17, -9, "KKKKKW....", "KKWKKWKKKK", "KKKKKWKKWK", "KWWWWWKKKK", "KKKKKWWWWW", "KKWKKWKKKK", "KKKKKWKKWK", "K.....KKKK", "K")};
            case "chess": return new Acc[]{                   // a pawn, hopped forward
                    a(16, 4, "..K..", ".KWK.", "..K..", ".KWK.", ".KWK.", "KKKKK"),
                    a(16, 2, "..K..", ".KWK.", "..K..", ".KWK.", ".KWK.", "KKKKK")};
            case "guitar": return new Acc[]{                  // a little guitar, strummed (a note pops up)
                    a(11, 5, "........KK", ".......K..", "......K...", ".KKK.K....", "KWWWK.....", "KWKWK.....", "KWWWK.....", ".KKK......"),
                    a(11, 5, "........KK", "..K....K..", "..KK..K...", ".KKK.K....", "KWWWK.....", "KWKWK.....", "KWWWK.....", ".KKK......")};
            case "pass": return new Acc[]{                    // a card, held up to the scanner
                    a(15, 6, "KKKKKKK", "KWWWWWK", "KWKWKKK", "KWWWWWK", "KKKKKKK"),
                    a(15, 4, "KKKKKKK", "KWWWWWK", "KWKWKKK", "KWWWWWK", "KKKKKKK")};
            case "coin": return new Acc[]{                    // a coin, flipping
                    a(16, -2, ".KKK.", "KWWWK", "KWKWK", "KWWWK", ".KKK."),
                    a(16, -4, "..K..", "..K..", "..K..", "..K..", "..K..")};
            case "chat": return new Acc[]{                    // a speech bubble, typing dots
                    a(14, -8, ".KKKKKKK.", "KWWWWWWWK", "KWKWWWWWK", "KWWWWWWWK", ".KKKKKKK.", "..K......"),
                    a(14, -8, ".KKKKKKK.", "KWWWWWWWK", "KWKWKWKWK", "KWWWWWWWK", ".KKKKKKK.", "..K......")};
            case "camera": return new Acc[]{                  // a camera, and the flash
                    a(14, 5, "..........", ".KK.......", "KKKKKKKK..", "KWWKKWWK..", "KWKWWKWK..", "KWWKKWWK..", "KKKKKKKK.."),
                    a(14, 5, ".......K.K", ".KK.....K.", "KKKKKKKK.K", "KWWKKWWK..", "KWKWWKWK..", "KWWKKWWK..", "KKKKKKKK..")};
            case "book": return new Acc[]{                    // the little black book, flipping
                    a(16, 7, "KKKKKKK", "KWWWWWK", "KWKKKWK", "KWWWWWK", "KKKKKKK"),
                    a(16, 7, "KKKKKKK", "KWWKWWK", "KWKKKWK", "KWWKWWK", "KKKKKKK")};
            case "sleep": return new Acc[]{                   // a nightcap, and a z drifting up
                    a(10, -6, "............KKKK", "..............K.", ".............K..", "............KKKK",
                            "...KKKKK........", ".KKWWWWWKK......", "KKKKKKKKKKKW...."),
                    a(10, -7, ".............KKKK", "...............K.", "..............K..", ".............KKKK", ".................",
                            "...KKKKK.........", ".KKWWWWWKK.......", "KKKKKKKKKKKW.....")};
            case "calc": return new Acc[]{                    // an adding machine, the tape curling out
                    a(15, 3, "...W...", "...W...", "KKKKKKK", "KWWWWWK", "KKKKKKK", "KWKWKWK", "KKKKKKK"),
                    a(15, 1, "...W...", "...WK..", "...W...", "...W...", "KKKKKKK", "KWWWWWK", "KKKKKKK", "KWKWKWK", "KKKKKKK")};
            case "cal": return new Acc[]{                     // a page off the calendar, the day ringed
                    a(15, 4, ".K...K.", "KKKKKKK", "KWWWWWK", "KWKWWWK", "KWWWWWK", "KKKKKKK"),
                    a(15, 4, ".K...K.", "KKKKKKK", "KWWWWWK", "KWWWKWK", "KWWWWWK", "KKKKKKK")};
            case "chart": return new Acc[]{                   // a little bar chart, the last bar growing
                    a(16, 4, "......K", "...K..K", "K..K..K", "K..K..K", "KKKKKKK"),
                    a(16, 4, "...K...", "...K..K", "K..K..K", "K..K..K", "KKKKKKK")};
            case "tracks": return new Acc[]{                  // paw prints, the next one appearing
                    a(15, 8, "K.K.K......", ".KKK.......", ".KKK......."),
                    a(15, 8, "K.K.K.K.K.K", ".KKK...KKK.", ".KKK...KKK.")};
            case "skis": return new Acc[]{                    // a pair of skis, the snow puffing up off the tips
                    a(14, 9, "K..........", ".KKKKKKKKKK", "K..........", ".KKKKKKKKKK"),
                    a(14, 8, "W..........", "K..........", ".KKKKKKKKKK", "K.W........", ".KKKKKKKKKK")};
            case "mixtape": return new Acc[]{
                    a(15, 7, "KKKKKKK", "KWKWKWK", "KKKKKKK"), a(15, 7, "KKKKKKK", "KKWKWKK", "KKKKKKK")};
            case "run": return new Acc[]{
                    a(-6, 9, ".KKK..................", "......................", "KKK...................", "......................", "......................", "...........RR.....RR..", "...........RRW....RRW.", "...........KKKK...KKKK"),
                    a(-6, 9, "KKK..................", ".....................", ".KKK.................", ".....................", ".....................", "............RR...RR..", "............RRW..RRW.", "............KKKK.KKKK")};
            case "bike": return new Acc[]{
                    a(-1, 3, ".R..................", "..RR................", "....RRR.............", ".......RRRR.........", "...........RRRRRRRR.", "....................", "....................", "....................", "................KK..", "...............K....", "..............K.....", "......K......KK.....", "..KKK..K....K..KKK..", ".K.K.K.K...K..KKK.K.", "K..K..K.K.K..K..K..K", "KKKKKKKKKK...KKKKKKK", "K..K..K..KK..K..K..K", ".K.K.K........K.K.K.", "..KKK..........KKK.."),
                    a(-1, 4, ".RR..RR.............", "...RR..R............", "........RRR.........", "...........RRRRRRRR.", "....................", "....................", "....................", "................KK..", "...............K....", "..............K.....", "......K......KK.....", "..KKK..K....K..KKK..", ".K...K.K...K..KK..K.", "K.K.K.K.K.K..K.KKK.K", "K..KKKKKKK...K..K..K", "K.K.K.K..KK..K.K.K.K", ".K...K........K...K.", "..KKK..........KKK..")};
            default: return null;
        }
    }
}
