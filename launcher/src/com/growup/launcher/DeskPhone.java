package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.CallLog;
import android.telecom.TelecomManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The desk phone's shared parts: the speed-dial memories, the call log as Caller ID reads it, placing a call,
 * and the look (keycaps with a hard shadow under them, the little LCD, labels with a double rule).
 * Black on white, like a printed receipt; the voicemail lamp is the one spot of red.
 */
final class DeskPhone {
    private DeskPhone() {}

    static final int INK = 0xFF000000, PAPER = 0xFFFFFFFF;
    static final int MEMORIES = 8;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("deskphone", Context.MODE_PRIVATE); }

    // ---------------------------------------------------------------- speed dial
    static final class Memory {
        String name, number, label;
        boolean empty() { return number == null || number.isEmpty(); }
    }

    /** M1..M8. The first time, filled from your starred contacts. */
    static Memory[] memories(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("set", false) && Phone.allowed(c)) {
            List<Phone.Person> fav = Phone.favourites(c);
            SharedPreferences.Editor e = p.edit().putBoolean("set", true);
            for (int i = 0; i < Math.min(MEMORIES, fav.size()); i++) e.putString("m" + (i + 1), json(fav.get(i).name, fav.get(i).number, fav.get(i).label));
            e.apply();
        }
        Memory[] out = new Memory[MEMORIES];
        for (int i = 0; i < MEMORIES; i++) {
            Memory m = new Memory();
            try {
                JSONObject o = new JSONObject(p.getString("m" + (i + 1), "{}"));
                m.name = o.optString("n");
                m.number = o.optString("num");
                m.label = o.optString("l");
            } catch (Exception ignored) {}
            out[i] = m;
        }
        return out;
    }

    static void setMemory(Context c, int slot, String name, String number, String label) {
        SharedPreferences.Editor e = prefs(c).edit().putBoolean("set", true);
        if (number == null) e.remove("m" + slot);
        else e.putString("m" + slot, json(name, number, label));
        e.apply();
    }

    private static String json(String n, String num, String l) {
        try { return new JSONObject().put("n", n == null ? "" : n).put("num", num).put("l", l == null ? "" : l).toString(); }
        catch (Exception e) { return "{}"; }
    }

    // ---------------------------------------------------------------- the call log
    static final class Entry {
        String name, number;
        int type, count = 1;
        long time, dur;
        boolean fresh;            // missed since you last looked at Caller ID
    }

    /** Newest first; the same number the same way several times in a row is one line, "×3". */
    static List<Entry> log(Context c, int max) {
        List<Entry> out = new ArrayList<>();
        if (!Phone.allowed(c)) return out;
        long seen = prefs(c).getLong("seen", 0);
        Cursor q = null;
        try {
            q = c.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE,
                            CallLog.Calls.DURATION}, null, null, CallLog.Calls.DATE + " DESC");
            int rows = 0;
            while (q != null && q.moveToNext() && out.size() < max && rows++ < 400) {
                String num = q.getString(1);
                if (num == null) num = "";
                int type = q.getInt(2);
                Entry last = out.isEmpty() ? null : out.get(out.size() - 1);
                if (last != null && digits(last.number).equals(digits(num)) && kind(last.type) == kind(type)) { last.count++; continue; }
                Entry k = new Entry();
                k.name = q.getString(0);
                k.number = num;
                k.type = type;
                k.time = q.getLong(3);
                k.dur = q.getLong(4);
                k.fresh = Phone.missed(type) && k.time > seen;
                out.add(k);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return out;
    }

    /** 0 missed, 1 in, 2 out. */
    static int kind(int type) {
        if (Phone.missed(type)) return 0;
        return type == CallLog.Calls.OUTGOING_TYPE ? 2 : 1;
    }

    static int fresh(List<Entry> log) {
        int n = 0;
        for (Entry e : log) if (e.fresh) n++;
        return n;
    }

    static void sawLog(Context c) { prefs(c).edit().putLong("seen", System.currentTimeMillis()).apply(); }

    static String who(Context c, Entry e) {
        if (e.name != null && !e.name.isEmpty()) return e.name;
        if (e.number.isEmpty()) return "PRIVATE";
        String n = Sms.name(c, e.number);
        return n == null || n.equals(e.number) ? pretty(e.number) : n;
    }

    // ---------------------------------------------------------------- calling
    static boolean isPhoneApp(Context c) {
        try {
            TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            return t != null && c.getPackageName().equals(t.getDefaultDialerPackage());
        } catch (Exception e) { return false; }
    }

    /** Ask Android to make the launcher the phone app (it shows its own yes/no). */
    static void askToBePhoneApp(Activity a, int code) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm = a.getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_DIALER)) {
                    a.startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER), code);
                    return;
                }
            }
            a.startActivityForResult(new Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                    .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, a.getPackageName()), code);
        } catch (Exception ignored) {}
    }

    static void call(Activity a, String number) {
        String n = number == null ? "" : number.replaceAll("[^0-9+*#,;]", "");
        if (n.isEmpty()) return;
        prefs(a).edit().putString("redial", n).apply();
        Uri u = Uri.fromParts("tel", n, null);
        if (Phone.canCall(a)) {
            try {
                ((TelecomManager) a.getSystemService(Context.TELECOM_SERVICE)).placeCall(u, null);
                return;
            } catch (Exception ignored) {}
            try { a.startActivity(new Intent(Intent.ACTION_CALL, u)); return; } catch (Exception ignored) {}
        }
        try { a.startActivity(new Intent(Intent.ACTION_DIAL, u)); } catch (Exception ignored) {}
    }

    static void text(Activity a, String number) {
        a.startActivity(new Intent(a, SmsActivity.class).putExtra("address", number));
    }

    static String digits(String s) { return s == null ? "" : s.replaceAll("[^0-9]", ""); }

    /** 7805550142 → 780-555-0142, as it's typed; anything else as it is. */
    static String pretty(String n) {
        if (n == null) return "";
        if (!n.matches("[0-9]*")) return n;
        String s = n.length() == 11 && n.startsWith("1") ? n.substring(1) : n;
        String pre = s == n ? "" : "1-";
        if (s.length() > 10) return n;
        if (s.length() == 7) return pre + s.substring(0, 3) + "-" + s.substring(3);
        if (s.length() <= 3) return pre + s;
        if (s.length() <= 6) return pre + s.substring(0, 3) + "-" + s.substring(3);
        return pre + s.substring(0, 3) + "-" + s.substring(3, 6) + "-" + s.substring(6);
    }

    // ---------------------------------------------------------------- the look
    /** The key and LCD faces have no ↙ ↗ arrows; draw those few in Space Mono, at full size. */
    static CharSequence arrows(Context c, CharSequence s) {
        android.text.SpannableString out = new android.text.SpannableString(s);
        final android.graphics.Typeface tf = Fonts.monoBold(c);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '↙' || ch == '↗' || ch == '↘')
                out.setSpan(new android.text.style.MetricAffectingSpan() {
                    @Override public void updateMeasureState(android.text.TextPaint p) { p.setTypeface(tf); }
                    @Override public void updateDrawState(android.text.TextPaint p) { p.setTypeface(tf); }
                }, i, i + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }

    /** Everything on the desk phone is drawn a little smaller than the launcher's usual sizes. */
    static final float SCALE = 0.8f;

    static float dp(Context c) { return c.getResources().getDisplayMetrics().density * SCALE; }

    /** Receipt type (Space Mono) runs wide, so it's set smaller again; never under the launcher's 9 pt small print. */
    static float type(float sp) { return Math.max(9f, sp * 0.72f); }

    /** The LCD's own face. */
    static float lcd(float sp) { return sp * SCALE; }

    /** A keycap: white, a black edge, and a hard black shadow under it; it sinks when pressed, goes black when picked. */
    static Drawable keycap(Context c, boolean dark, boolean dashed) {
        float d = dp(c);
        int sh = (int) (4 * d);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, cap(d, sh, true, true, dashed));
        s.addState(new int[]{android.R.attr.state_focused}, cap(d, sh, !dark, false, dashed));
        s.addState(new int[]{}, cap(d, sh, dark, false, dashed));
        return s;
    }

    private static Drawable cap(float d, int sh, boolean black, boolean down, boolean dashed) {
        GradientDrawable shadow = new GradientDrawable();
        shadow.setColor(INK);
        GradientDrawable face = new GradientDrawable();
        face.setColor(black ? INK : PAPER);
        if (dashed) face.setStroke((int) (2 * d), INK, 6 * d, 4 * d);
        else face.setStroke((int) (2 * d), INK);
        if (dashed) {                                              // a key that does nothing right now: no shadow
            LayerDrawable l = new LayerDrawable(new Drawable[]{face});
            l.setLayerInset(0, 0, sh, 0, 0);
            return l;
        }
        LayerDrawable out = new LayerDrawable(new Drawable[]{shadow, face});   // the shadow sits lower than the face
        out.setLayerInset(0, 0, sh, 0, 0);
        out.setLayerInset(1, 0, down ? sh : 0, 0, down ? 0 : sh);
        return out;
    }

    static ColorStateList capText(boolean dark) {
        return new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, dark ? INK : PAPER, dark ? PAPER : INK});
    }

    /** One key: a word (and small print under it), focusable for the d-pad. */
    static TextView key(Context c, CharSequence label, float sp, boolean dark) {
        float d = dp(c);
        TextView t = new TextView(c);
        t.setTypeface(Fonts.monoBold(c));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(sp));
        t.setLetterSpacing(0.03f);
        t.setGravity(Gravity.CENTER);
        t.setText(label);
        t.setTextColor(capText(dark));
        t.setBackground(keycap(c, dark, false));
        t.setPadding((int) (6 * d), 0, (int) (6 * d), (int) (4 * d));   // the shadow's room at the bottom
        t.setFocusable(true);
        t.setClickable(true);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A key drawn dashed and flat: there, but switched off. */
    static TextView deadKey(Context c, String label) {
        float d = dp(c);
        TextView t = new TextView(c);
        t.setTypeface(Fonts.monoBold(c));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(15));
        t.setLetterSpacing(0.12f);
        t.setGravity(Gravity.CENTER);
        t.setText(label);
        t.setTextColor(INK);
        t.setBackground(keycap(c, false, true));
        t.setPadding(0, (int) (4 * d), 0, 0);
        return t;
    }

    /** The liquid-crystal window: a black frame, the VT323 face inside. */
    static LinearLayout lcd(Context c) {
        float d = dp(c);
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(PAPER);
        g.setStroke((int) (2 * d), INK);
        g.setCornerRadius(3 * d);
        l.setBackground(g);
        l.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (10 * d));
        return l;
    }

    static TextView lcdText(Context c, float sp) {
        TextView t = new TextView(c);
        t.setTypeface(Fonts.lcd(c));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, lcd(sp));
        t.setTextColor(INK);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    /** "LEFT ........ RIGHT" in the LCD face; returns the pair so they can change. */
    static TextView[] lcdRow(Context c, LinearLayout into, float sp) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView a = lcdText(c, sp), b = lcdText(c, sp);
        r.addView(a, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(b, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        into.addView(r);
        return new TextView[]{a, b};
    }

    /** Inverse type in the LCD: "NEW", "MUTED". */
    static void inverse(TextView t, boolean on) {
        float d = dp(t.getContext());
        t.setBackgroundColor(on ? INK : 0);
        t.setTextColor(on ? PAPER : INK);
        t.setPadding(on ? (int) (5 * d) : 0, 0, on ? (int) (5 * d) : 0, 0);
    }

    /** "SPEED DIAL ════════": a label and a thick-over-thin rule to the edge. */
    static View label(Context c, String s) {
        float d = dp(c);
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (12 * d), 0, (int) (8 * d));
        TextView t = new TextView(c);
        t.setTypeface(Fonts.monoBold(c));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(14));
        t.setLetterSpacing(0.3f);
        t.setTextColor(INK);
        t.setText(s);
        t.setIncludeFontPadding(false);
        r.addView(t);
        View rule = new View(c) {
            final Paint p = new Paint();
            @Override protected void onDraw(Canvas cv) {
                p.setColor(INK);
                float m = getHeight() / 2f;
                cv.drawRect(0, m - 2.5f * d, getWidth(), m - 0.5f * d, p);
                cv.drawRect(0, m + 1f * d, getWidth(), m + 2f * d, p);
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (10 * d), 1f);
        lp.leftMargin = (int) (10 * d);
        r.addView(rule, lp);
        return r;
    }

    /** Small print in the keycap face, letter-spaced: hints along the bottom. */
    static TextView hint(Context c, String s) {
        float d = dp(c);
        TextView t = new TextView(c);
        t.setTypeface(Fonts.monoBold(c));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(11.5f));
        t.setLetterSpacing(0.14f);
        t.setTextColor(INK);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setPadding(0, (int) (10 * d), 0, (int) (4 * d));
        return t;
    }

    /** The phone's name plate: "PHONESMART · TEL-90" and the line lamp. */
    static TextView[] plate(Context c, LinearLayout into, String left, String right) {
        float d = dp(c);
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, 0, 0, (int) (8 * d));
        TextView a = new TextView(c), b = new TextView(c);
        for (TextView t : new TextView[]{a, b}) {
            t.setTypeface(Fonts.monoBold(c));
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(13));
            t.setLetterSpacing(0.25f);
            t.setTextColor(INK);
            t.setIncludeFontPadding(false);
        }
        a.setText(left);
        b.setText(right);
        r.addView(a, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(b);
        into.addView(r);
        return new TextView[]{a, b};
    }

    /** A grid of equal cells, n across; returns the row to add to. */
    static LinearLayout gridRow(Context c, LinearLayout into, float gapDp) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setBaselineAligned(false);                              // keys of one or two lines sit level
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (into.getChildCount() > 0) lp.topMargin = (int) (gapDp * dp(c));
        into.addView(r, lp);
        return r;
    }

    static void cell(LinearLayout row, View v, int heightDp, float gapDp) {
        float d = dp(row.getContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (heightDp * d), 1f);
        if (row.getChildCount() > 0) lp.leftMargin = (int) (gapDp * d);
        row.addView(v, lp);
    }

    /** A speaker grille: holes in a round pattern, like the earpiece on a desk set. */
    static final class Grille extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        boolean loud;                                   // speaker on: rings drawn round it, like sound coming out

        Grille(Context c) {
            super(c);
            d = dp(c);
            p.setColor(INK);
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float R = Math.min(getHeight(), getWidth()) / 2f - 9 * d - (loud ? 14 * d : 0);   // room for the rim (and sound rings)
            float step = 7 * d, r = 1.9f * d;
            int n = (int) (R / step);
            p.setStyle(Paint.Style.FILL);
            for (int i = -n; i <= n; i++)                         // from the middle out, so the holes sit even
                for (int j = -n; j <= n; j++) {
                    float dx = j * step, dy = i * step;
                    if (dx * dx + dy * dy <= R * R) c.drawCircle(cx + dx, cy + dy, r, p);
                }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * d);
            c.drawCircle(cx, cy, R + 6 * d, p);
            if (loud) {
                p.setStrokeWidth(1.5f * d);
                p.setPathEffect(new DashPathEffect(new float[]{3 * d, 4 * d}, 0));
                c.drawArc(new RectF(cx - R - 14 * d, cy - R - 14 * d, cx + R + 14 * d, cy + R + 14 * d), 0, 360, false, p);
                p.setPathEffect(null);
            }
        }
    }
}
