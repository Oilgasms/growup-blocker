package com.growup.launcher;

import android.animation.ObjectAnimator;
import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * THE OVERWORLD: the launcher as a printed map of 25 rooms, HOME in the middle. Every room fits one screen.
 * The d-pad moves down a room's lines; past the last line (or the signpost at the edge) it snaps into the next
 * room. 2 4 6 8 walk straight there, 5 or Back goes home, 0 opens the atlas, OK goes deeper, holding OK
 * refreshes what the room shows (or, on a line you made, deletes it).
 */
final class World extends FrameLayout {

    /** What the launcher does for the rooms: open its own pages and sheets, count unread. */
    interface Host {
        void go(Intent i);
        /** "page:weather", "app:sms", "email", "ask", "today:read:workout", "sheet:hockey", "todo:add"... */
        void open(String what);
        /** Unread for "app:sms" or "email"; -1 when there's no such app. */
        int count(String what);
        /** The one-line summary the launcher already keeps for "hockey", "f1", "films". */
        String summary(String what);
        /** One of the launcher's own live sections ("playPage", "podBox", "hockeyBox"...), freshly drawn and
         *  lent to the room: it keeps updating itself where it is. Null if there's no such thing. */
        View borrow(String what);
        /** Everything lent goes back where it came from. */
        void giveBack();
    }

    static final int R = 2;                          // rooms run from -2 to 2 each way
    final Host host;
    final Handler ui = new Handler(Looper.getMainLooper());
    final FlipClock clock;                           // one clock, carried between draws so its digits flip
    private final Room[][] rooms = Rooms.atlas();
    private final LinearLayout page;
    private final LinearLayout body;
    final android.widget.ScrollView scroll;     // a room can run longer than a screen: the d-pad scrolls it
    private LinearLayout atlas;
    private int x, y;
    private final float d;

    World(Context c, Host host) {
        super(c);
        this.host = host;
        d = c.getResources().getDisplayMetrics().density;
        setBackgroundColor(Room.PAPER);
        clock = new FlipClock(c, 70);
        page = new LinearLayout(c);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Room.PAPER);
        body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll = new android.widget.ScrollView(c);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(body, new android.widget.ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(page, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        SharedPreferences p = prefs();
        x = clamp(p.getInt("x", 0));
        y = clamp(p.getInt("y", 0));
        print(null);
    }

    private SharedPreferences prefs() { return getContext().getSharedPreferences("world", Context.MODE_PRIVATE); }

    private static int clamp(int v) { return Math.max(-R, Math.min(R, v)); }

    Room room() { return rooms[y + R][x + R]; }

    Room at(int rx, int ry) {
        return rx < -R || rx > R || ry < -R || ry > R ? null : rooms[ry + R][rx + R];
    }

    boolean atHome() { return x == 0 && y == 0 && atlas == null; }

    boolean atlasOpen() { return atlas != null; }

    // ================================================================ drawing a room
    /** Print the room again where you stand, keeping your place on the line you were on. */
    void redraw() {
        View f = findFocus();
        Object tag = f == null ? null : f.getTag();
        final int y0 = scroll.getScrollY();
        print(null);
        if (tag != null) {
            View again = page.findViewWithTag(tag);
            if (again != null) again.requestFocus();
        }
        scroll.post(() -> scroll.scrollTo(0, y0));
    }

    /** The minute: rooms that print the time themselves reprint; the rest keep themselves live. */
    void tick() {
        if (atlas == null && room().ticks()) redraw();
    }

    /** Print the room; arriving says where you came in (a signpost to land on), or null. */
    private void print(String arriving) {
        Context c = getContext();
        page.removeAllViews();
        body.removeAllViews();
        try { host.giveBack(); } catch (Throwable ignored) {}
        Room r = room();
        page.addView(sign(at(x, y - 1), "▲", "N"));
        page.addView(header(r));
        page.addView(sides());
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.scrollTo(0, 0);
        page.addView(sign(at(x, y + 1), "▼", "S"));
        body.setPadding((int) (14 * d), (int) (2 * d), (int) (14 * d), 0);
        Room.Ink k = new Room.Ink(this, body);
        try {
            r.draw(k);
        } catch (Throwable t) {                                   // one bad room never takes the map down
            body.removeAllViews();
            k.small("THIS ROOM DIDN'T PRINT: " + t.getClass().getSimpleName() + ". HOLD OK TO TRY AGAIN.");
        }
        if (arriving != null) {
            View s = page.findViewWithTag(arriving);
            if (s != null && s.isFocusable()) s.requestFocus();
            if ("sign:S".equals(arriving))                         // came in from the south: start at the bottom
                scroll.post(() -> scroll.scrollTo(0, Math.max(0, body.getHeight() - scroll.getHeight())));
        }
    }

    /** "▲ OBSERVATORY": the way out at the top or bottom. The last stop before you cross. */
    private View sign(Room to, String arrow, String side) {
        TextView t = new TextView(getContext());
        t.setTypeface(Fonts.monoBold(getContext()));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        t.setLetterSpacing(0.2f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
        t.setIncludeFontPadding(false);
        t.setTextColor(Room.FADE);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (to == null) {
            t.setText("· EDGE OF THE MAP ·");
            return t;
        }
        t.setText(arrow + " " + to.name + " " + arrow);
        final int dy = "N".equals(side) ? -1 : 1;
        Room.Ink k = new Room.Ink(this, body);
        k.pickable(t, () -> walk(0, dy), null, "sign:" + side, t);
        return t;
    }

    /** The black bar: the radar, the room's name, its job. */
    private View header(Room r) {
        Context c = getContext();
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Room.INK);
        bar.setPadding((int) (10 * d), (int) (6 * d), (int) (10 * d), (int) (6 * d));
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(c);
        name.setTypeface(Fonts.monoBold(c));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        name.setLetterSpacing(0.18f);
        name.setTextColor(Room.PAPER);
        name.setIncludeFontPadding(false);
        name.setText((r.x == 0 && r.y == 0 ? "★ " : "") + r.name);
        TextView job = new TextView(c);
        job.setTypeface(Fonts.mono(c));
        job.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8);
        job.setLetterSpacing(0.12f);
        job.setTextColor(0xFFBDBDBD);
        job.setIncludeFontPadding(false);
        job.setPadding(0, (int) (3 * d), 0, 0);
        job.setText(r.job.toUpperCase(Locale.US) + "  ·  " + r.x + "," + r.y);
        words.addView(name);
        words.addView(job);
        bar.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(new Radar(c, r.x, r.y), new LinearLayout.LayoutParams((int) (31 * d), (int) (31 * d)));
        return bar;
    }

    /** "◀ SOUND ROOM ........ TODAY ▶": where left and right go. Left and right cross straight away. */
    private View sides() {
        Context c = getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) (10 * d), (int) (4 * d), (int) (10 * d), (int) (2 * d));
        Room w = at(x - 1, y), e = at(x + 1, y);
        TextView l = side(w == null ? "·" : "◀ " + w.shortName);
        TextView rt = side(e == null ? "·" : e.shortName + " ▶");
        row.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (2 * d), 1f);
        lp.leftMargin = lp.rightMargin = (int) (6 * d);
        row.addView(new Room.Rule(c, false), lp);
        row.addView(rt);
        return row;
    }

    private TextView side(String s) {
        TextView t = new TextView(getContext());
        t.setTypeface(Fonts.mono(getContext()));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        t.setLetterSpacing(0.1f);
        t.setTextColor(Room.FADE);
        t.setIncludeFontPadding(false);
        t.setText(s);
        return t;
    }

    // ================================================================ moving
    /** Step one room over (dx, dy), snapping across with a printer-beat slide. */
    void walk(int dx, int dy) {
        Room to = at(x + dx, y + dy);
        if (to == null) { bump(dx, dy); return; }
        go(x + dx, y + dy, dx, dy);
    }

    /** Fast travel (or a walk): print the room at (nx, ny), sliding in from the way you went. */
    void go(int nx, int ny, int dx, int dy) {
        closeAtlas();
        x = clamp(nx);
        y = clamp(ny);
        prefs().edit().putInt("x", x).putInt("y", y).apply();
        // coming in moving north you're at the room's south edge: land on the signpost back; moving
        // south, on the north one. Sideways, on the room's first line.
        print(dy < 0 ? "sign:S" : dy > 0 ? "sign:N" : null);
        if (dy == 0) focusFirst();
        slide(dx, dy);
        try { room().enter(this); } catch (Throwable ignored) {}
    }

    void home() {
        if (x == 0 && y == 0) { closeAtlas(); redraw(); return; }
        int dx = Integer.signum(-x), dy = Integer.signum(-y);
        go(0, 0, dx, dy);
    }

    /** Holding OK: the room fetches or re-reads what it shows. */
    void refresh() {
        Room r = room();
        boolean did;
        try { did = r.refresh(this); } catch (Throwable t) { did = false; }
        if (!did) redraw();
        page.animate().cancel();
        page.setAlpha(0.35f);                                       // a printer blink: the room reprints
        page.animate().alpha(1f).setDuration(220).setInterpolator(STEPS).start();
    }

    private void focusFirst() {
        View first = FocusFinder.getInstance().findNextFocus(body, null, View.FOCUS_DOWN);
        if (first != null) first.requestFocus();
    }

    /** Four hard steps, like a print head, not a glide. */
    private static final TimeInterpolator STEPS = t -> (float) Math.floor(t * 4) / 4f;

    private void slide(int dx, int dy) {
        if (!Sections.on(getContext(), "anim") || (dx == 0 && dy == 0)) return;
        int w = getWidth(), h = getHeight();
        if (w == 0) return;
        page.animate().cancel();
        page.setTranslationX(dx * w);
        page.setTranslationY(dy * h);
        page.animate().translationX(0).translationY(0).setDuration(200).setInterpolator(STEPS).start();
    }

    /** At the edge of the map: a little shove that goes nowhere. */
    private void bump(int dx, int dy) {
        page.animate().cancel();
        ObjectAnimator a = ObjectAnimator.ofFloat(page, dx != 0 ? "translationX" : "translationY", 0, (dx + dy) * 8 * d, 0);
        a.setDuration(160);
        a.setInterpolator(STEPS);
        a.start();
    }

    // ================================================================ keys
    /** The launcher hands keys here first; true: the world used it. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (atlas != null) return atlasKey(e, k, down);
        int dir = k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                : k == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                : k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                : k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : 0;
        if (dir != 0) {
            if (!down) return true;
            View cur = findFocus();
            boolean across = dir == View.FOCUS_LEFT || dir == View.FOCUS_RIGHT;
            View next;
            Rect seen = offScreen(cur);
            if (!across && seen != null) {                       // scrolled away from the pick: carry on from what's in view
                next = FocusFinder.getInstance().findNextFocusFromRect(page, seen, dir);
                cur = null;
            } else next = FocusFinder.getInstance().findNextFocus(page, cur, dir);
            if (!across && scrollInstead(next, dir == View.FOCUS_DOWN ? 1 : -1)) return true;
            if (next != null && across && !sameRow(cur, next)) next = null;
            if (cur == null && next != null && !across) { next.requestFocus(); return true; }
            if (next != null) { next.requestFocus(dir); return true; }
            walk(dir == View.FOCUS_LEFT ? -1 : dir == View.FOCUS_RIGHT ? 1 : 0,
                    dir == View.FOCUS_UP ? -1 : dir == View.FOCUS_DOWN ? 1 : 0);
            return true;
        }
        if (k == KeyEvent.KEYCODE_0 || k == KeyEvent.KEYCODE_5 || k == KeyEvent.KEYCODE_2 || k == KeyEvent.KEYCODE_4
                || k == KeyEvent.KEYCODE_6 || k == KeyEvent.KEYCODE_8) {
            if (!down || e.getRepeatCount() > 0) return true;
            if (k == KeyEvent.KEYCODE_0) openAtlas();
            else if (k == KeyEvent.KEYCODE_5) home();
            else walk(k == KeyEvent.KEYCODE_4 ? -1 : k == KeyEvent.KEYCODE_6 ? 1 : 0,
                    k == KeyEvent.KEYCODE_2 ? -1 : k == KeyEvent.KEYCODE_8 ? 1 : 0);
            return true;
        }
        // OK held with nothing picked (rare: every line and signpost handles its own hold)
        if ((k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) && findFocus() == null) {
            if (down && e.getRepeatCount() == 0) { focusFirst(); return true; }
        }
        return false;
    }

    /** Back: shut the atlas, else home. False once you're home already. */
    boolean back() {
        if (atlas != null) { closeAtlas(); return true; }
        if (x == 0 && y == 0) return false;
        home();
        return true;
    }

    /**
     * A long room: if the next thing to land on is more than half a screen away (or there's nothing left but
     * the signpost) and there's still paper that way, scroll instead, so text with nothing to pick still reads.
     */
    private boolean scrollInstead(View next, int sign) {
        if (!scroll.canScrollVertically(sign)) return false;
        int h = scroll.getHeight(), top = scroll.getScrollY();
        boolean near = false;
        if (next != null && inside(next, body)) {
            Rect r = new Rect();
            next.getDrawingRect(r);
            body.offsetDescendantRectToMyCoords(next, r);
            near = sign > 0 ? r.bottom - (top + h) < h / 2 : top - r.top < h / 2;
        }
        if (near) return false;
        scroll.smoothScrollBy(0, sign * h * 2 / 3);
        return true;
    }

    /** The pick is in the room but scrolled out of sight: the edge of what's in view, in page coordinates. */
    private Rect offScreen(View cur) {
        if (cur == null || !inside(cur, body)) return null;
        Rect r = new Rect();
        cur.getDrawingRect(r);
        body.offsetDescendantRectToMyCoords(cur, r);
        int top = scroll.getScrollY(), h = scroll.getHeight();
        if (r.bottom > top && r.top < top + h) return null;
        Rect edge = new Rect(0, 0, scroll.getWidth(), 1);
        boolean above = r.bottom <= top;                         // the pick is above: start from the view's top
        edge.offset(0, top + (above ? 0 : h - 1));             // in the scroll's own (scrolled) coordinates
        page.offsetDescendantRectToMyCoords(scroll, edge);
        return edge;
    }

    static boolean inside(View v, View in) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == in) return true;
        return false;
    }

    private static android.widget.HorizontalScrollView strip(View v) {
        for (android.view.ViewParent p = v == null ? null : v.getParent(); p != null; p = p.getParent())
            if (p instanceof android.widget.HorizontalScrollView) return (android.widget.HorizontalScrollView) p;
        return null;
    }

    private static boolean sameRow(View a, View b) {
        if (a == null) return false;
        android.widget.HorizontalScrollView sa = strip(a), sb = strip(b);
        if (sb != null) return sa == sb;                        // along a strip (the roll); into one only up / down
        Rect ra = new Rect(), rb = new Rect();
        a.getGlobalVisibleRect(ra);
        b.getGlobalVisibleRect(rb);
        return rb.top < ra.bottom && rb.bottom > ra.top;
    }

    // ================================================================ the atlas
    /** 0: the whole map printed at once. Move to a room, OK to go there. */
    void openAtlas() {
        if (atlas != null) { closeAtlas(); return; }
        Context c = getContext();
        atlas = new LinearLayout(c);
        atlas.setOrientation(LinearLayout.VERTICAL);
        atlas.setBackgroundColor(Room.PAPER);
        atlas.setClickable(true);
        atlas.setPadding((int) (8 * d), (int) (10 * d), (int) (8 * d), (int) (8 * d));
        TextView head = new TextView(c);
        head.setTypeface(Fonts.monoBold(c));
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        head.setLetterSpacing(0.3f);
        head.setTextColor(Room.PAPER);
        head.setBackgroundColor(Room.INK);
        head.setGravity(Gravity.CENTER);
        head.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
        head.setText("THE ATLAS");
        atlas.addView(head);
        TextView sub = new TextView(c);
        sub.setTypeface(Fonts.mono(c));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8);
        sub.setLetterSpacing(0.12f);
        sub.setTextColor(Room.FADE);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, (int) (5 * d), 0, (int) (8 * d));
        sub.setText("NEAR THE MIDDLE: EVERY DAY · OUT AT THE EDGE: NOW AND THEN");
        atlas.addView(sub);
        View here = null;
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        atlas.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        for (int ry = -R; ry <= R; ry++) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            for (int rx = -R; rx <= R; rx++) {
                View cell = cell(at(rx, ry), rx == x && ry == y);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                lp.setMargins((int) (2 * d), (int) (2 * d), (int) (2 * d), (int) (2 * d));
                row.addView(cell, lp);
                if (rx == x && ry == y) here = cell;
            }
            grid.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        TextView hint = new TextView(c);
        hint.setTypeface(Fonts.mono(c));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        hint.setLetterSpacing(0.12f);
        hint.setTextColor(Room.FADE);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, (int) (10 * d), 0, 0);
        hint.setText("OK GO THERE · 0 OR BACK CLOSE · 5 HOME\n2 4 6 8 WALK · RED: UNREAD");
        atlas.addView(hint);
        addView(atlas, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (here != null) here.requestFocus();
        if (Sections.on(c, "anim")) {
            atlas.setScaleX(1.25f);
            atlas.setScaleY(1.25f);
            atlas.setAlpha(0f);
            atlas.animate().scaleX(1).scaleY(1).alpha(1).setDuration(200).setInterpolator(STEPS).start();
        }
    }

    void closeAtlas() {
        if (atlas == null) return;
        removeView(atlas);
        atlas = null;
    }

    /** One square of the atlas: the short name and what's live in there. */
    private View cell(final Room r, boolean here) {
        Context c = getContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        boolean home = r.x == 0 && r.y == 0;
        int ring = Math.max(0, Math.max(Math.abs(r.x), Math.abs(r.y)));
        GradientDrawable idle = new GradientDrawable();
        idle.setColor(ring == 2 ? 0xFFF4F4F4 : Room.PAPER);           // the outer ring, a shade back
        idle.setStroke((int) ((home || here ? 2.5f : 1f) * d), Room.INK);
        if (ring == 2) idle.setStroke((int) ((here ? 2.5f : 1f) * d), here ? Room.INK : 0xFF9A9A9A, 3 * d, here ? 0 : 2 * d);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(Room.INK));
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(Room.INK));
        bg.addState(new int[]{}, idle);
        box.setPadding((int) (2 * d), (int) (3 * d), (int) (2 * d), (int) (3 * d));
        TextView n = new TextView(c);
        n.setTypeface(Fonts.monoBold(c));
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f);
        n.setGravity(Gravity.CENTER);
        n.setIncludeFontPadding(false);
        n.setText((home ? "★\n" : "") + r.shortName.replace(' ', '\n'));
        n.setTextColor(Room.INK);
        TextView b = new TextView(c);
        b.setTypeface(Fonts.mono(c));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setPadding(0, (int) (4 * d), 0, 0);
        String badge = "";
        try { badge = r.badge(this); } catch (Throwable ignored) {}
        boolean urgent = badge.startsWith("!");
        if (urgent) badge = badge.substring(1);
        b.setText(badge);
        b.setTextColor(urgent ? Room.RED : Room.FADE);
        box.addView(n);
        if (!badge.isEmpty()) box.addView(b);
        if (here) {
            TextView you = new TextView(c);
            you.setTypeface(Fonts.monoBold(c));
            you.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7);
            you.setText("YOU");
            you.setGravity(Gravity.CENTER);
            you.setTextColor(Room.INK);
            you.setPadding(0, (int) (3 * d), 0, 0);
            box.addView(you);
        }
        new Room.Ink(this, body).pickable(box, () -> go(r.x, r.y, Integer.signum(r.x - x), Integer.signum(r.y - y)),
                () -> go(r.x, r.y, 0, 0), "atlas:" + r.x + "," + r.y, words(box));
        box.setBackground(bg);                               // after pickable: keep the square's border
        return box;
    }

    private static TextView[] words(ViewGroup g) {
        TextView[] out = new TextView[g.getChildCount()];
        for (int i = 0; i < out.length; i++) out[i] = (TextView) g.getChildAt(i);
        return out;
    }

    private boolean atlasKey(KeyEvent e, int k, boolean down) {
        int dir = k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                : k == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                : k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                : k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : 0;
        if (dir == 0 && k >= KeyEvent.KEYCODE_2 && k <= KeyEvent.KEYCODE_8 && k != KeyEvent.KEYCODE_5
                && k != KeyEvent.KEYCODE_3 && k != KeyEvent.KEYCODE_7)
            dir = k == KeyEvent.KEYCODE_2 ? View.FOCUS_UP : k == KeyEvent.KEYCODE_8 ? View.FOCUS_DOWN
                    : k == KeyEvent.KEYCODE_4 ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        if (dir != 0) {
            if (!down) return true;
            View next = FocusFinder.getInstance().findNextFocus(atlas, atlas.findFocus(), dir);
            if (next != null) next.requestFocus(dir);
            return true;
        }
        if (k == KeyEvent.KEYCODE_0) { if (down && e.getRepeatCount() == 0) closeAtlas(); return true; }
        if (k == KeyEvent.KEYCODE_5) { if (down && e.getRepeatCount() == 0) home(); return true; }
        return false;
    }

    // ================================================================ the radar
    /** 5×5 dots in the corner: you're the square, home's the ring. */
    static final class Radar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int rx, ry;

        Radar(Context c, int rx, int ry) {
            super(c);
            this.rx = rx;
            this.ry = ry;
        }

        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density, step = getWidth() / 5f, cx0 = step / 2;
            for (int j = -R; j <= R; j++) {
                for (int i = -R; i <= R; i++) {
                    float cx = cx0 + (i + R) * step, cy = cx0 + (j + R) * step;
                    p.setColor(Room.PAPER);
                    if (i == rx && j == ry) {
                        p.setStyle(Paint.Style.FILL);
                        c.drawRect(cx - 2.4f * d, cy - 2.4f * d, cx + 2.4f * d, cy + 2.4f * d, p);
                    } else if (i == 0 && j == 0) {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(1.1f * d);
                        c.drawCircle(cx, cy, 2.1f * d, p);
                    } else {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(0xFF8A8A8A);
                        c.drawCircle(cx, cy, 0.9f * d, p);
                    }
                }
            }
        }
    }

    // ================================================================ little helpers for rooms
    /** "4M AGO", "2H AGO", "3D AGO": how old a saved copy is. */
    static String age(long at) {
        if (at <= 0) return "NEVER";
        long m = (System.currentTimeMillis() - at) / 60000;
        if (m < 1) return "JUST NOW";
        if (m < 60) return m + "M AGO";
        if (m < 48 * 60) return m / 60 + "H AGO";
        return m / 1440 + "D AGO";
    }

    /** Words with the counted part in red: ("messages", 3) -> "messages" + red " ●●●". */
    static CharSequence red(String s) {
        SpannableStringBuilder b = new SpannableStringBuilder(s);
        b.setSpan(new ForegroundColorSpan(Room.RED), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /** Run on the main thread, then print the room again (if you're still in it). */
    void later(final Room r) {
        ui.post(() -> { if (room() == r && atlas == null) redraw(); });
    }
}
