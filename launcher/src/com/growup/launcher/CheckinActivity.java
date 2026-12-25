package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * YESTERDAY: the check-in, on the phone. Three short questions, one press each: READ? (no, a book you're
 * reading, or a new one; the page you're on if you like), WORKOUT? (each slot planned in your sheet: done, rest,
 * missed), BIBLE? (the readings not yet ticked). SAVE puts it all away; Back asks again later.
 */
public class CheckinActivity extends ToolActivity {
    private String day;
    private JSONObject q = new JSONObject();
    private boolean sheetLoading = true;

    private String read;                                   // null: not answered · "" no · a title · "+" a new one
    private final Map<String, String> slots = new LinkedHashMap<>();   // slot → done|rest|missed
    private boolean[] bible;
    private EditText page, title;
    private boolean saving;

    static void open(Context c) {
        c.startActivity(new Intent(c, CheckinActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        day = Checkin.yesterday();
        page = field("page you're on now (optional)", InputType.TYPE_CLASS_NUMBER);
        title = field("the book's title", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        page.setTag("page");
        title.setTag("title");
        q = Checkin.questions(this, day, false);                  // the books at once; the sheet when it comes
        render("read:");
        new Thread(() -> {
            final JSONObject full = Checkin.questions(getApplicationContext(), day, true);
            h.post(() -> {
                if (isFinishing()) return;
                q = full;
                sheetLoading = false;
                Object at = focusedTag();
                render(at == null ? "read:" : at);
            });
        }, "checkin").start();
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        e.setHintTextColor(FADE);
        return e;
    }

    private Object focusedTag() {
        View f = getCurrentFocus();
        return f == null ? null : f.getTag();
    }

    /** The whole page again from the answers so far; focus back where it was. */
    private void render(Object focus) {
        top("Yesterday", Checkin.label(day) + " · a few quick ones");

        // READ?
        label("READ?");
        JSONObject had = q.optJSONObject("read");
        if (had != null && read == null) read = had.optString("t");
        choice("no", "", "".equals(read), () -> { read = ""; render("read:"); }, "read:");
        JSONArray books = q.optJSONArray("books");
        for (int i = 0; books != null && i < books.length(); i++) {
            final JSONObject bk = books.optJSONObject(i);
            final String t = bk.optString("t");
            String at = bk.optInt("p") > 0 ? "p." + bk.optInt("p") + (bk.optInt("n") > 0 ? " of " + bk.optInt("n") : "") : "";
            choice(t, at, t.equals(read), () -> { read = t; render("read:" + t); }, "read:" + t);
            if (t.equals(read)) add(page);
        }
        choice("+ a new book", "", "+".equals(read), () -> { read = "+"; render("read:+"); }, "read:+");
        if ("+".equals(read)) { add(title); add(page); }

        // WORKOUT?
        JSONArray w = q.optJSONArray("workout");
        if (sheetLoading) { label("WORKOUT · BIBLE"); para("looking at your sheets…", FADE, 10); }
        else if (q.has("sheetError")) { label("WORKOUT · BIBLE"); para(q.optString("sheetError"), FADE, 10); }
        if (w != null && w.length() > 0) {
            label("WORKOUT?");
            for (int i = 0; i < w.length(); i++) {
                final JSONObject s = w.optJSONObject(i);
                final String slot = s.optString("slot");
                if (!slots.containsKey(slot) && !s.optString("was").isEmpty()) slots.put(slot, s.optString("was"));
                para(slot + (s.optString("plan").isEmpty() ? "" : " · " + s.optString("plan")), INK, 11);
                LinearLayout three = new LinearLayout(this);
                for (final String v : new String[]{"done", "rest", "missed"})
                    three.addView(pill(v, v.equals(slots.get(slot)), () -> { slots.put(slot, v); render("w:" + slot + ":" + v); },
                            "w:" + slot + ":" + v), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                body.addView(three);
            }
        }

        // BIBLE?
        JSONArray bs = q.optJSONArray("bible");
        if (bs != null && bs.length() > 0) {
            if (bible == null) { bible = new boolean[bs.length()]; for (int i = 0; i < bs.length(); i++) bible[i] = bs.optJSONObject(i).optBoolean("done"); }
            label("BIBLE?");
            boolean all = true;
            for (boolean x : bible) all &= x;
            final boolean allNow = all;
            choice("all " + bs.length() + " read", "", all, () -> { for (int i = 0; i < bible.length; i++) bible[i] = !allNow; render("b:all"); }, "b:all");
            for (int i = 0; i < bs.length(); i++) {
                final int k = i;
                JSONObject r = bs.optJSONObject(i);
                choice(r.optString("ref").isEmpty() ? r.optString("label") : r.optString("ref"), r.optString("label").toLowerCase(java.util.Locale.US),
                        bible[i], () -> { bible[k] = !bible[k]; render("b:" + k); }, "b:" + k);
            }
        }

        button(saving ? "SAVING…" : "SAVE", v -> save(), "save");
        row("skip this day", "", false, v -> send(new JSONObjectBuilder().put("d", day).put("skip", true).o, "Skipped"), "skip");
        View f = body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
        else if (body.findViewWithTag("read:") != null) body.findViewWithTag("read:").requestFocus();
    }

    private void add(EditText e) {
        if (e.getParent() != null) ((ViewGroup) e.getParent()).removeView(e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = (int) (18 * d);
        body.addView(e, lp);
    }

    /** "● title ........ p.120" or "○ …": one press picks it. */
    private void choice(String left, String right, boolean on, final Runnable pick, String tag) {
        row((on ? "● " : "○ ") + left, right, on, v -> pick.run(), tag);
    }

    /** A small box button; filled when it's the answer. */
    private TextView pill(String s, boolean on, final Runnable pick, String tag) {
        TextView t = text(11, on ? PAPER : INK, on);
        t.setText(on ? "● " + s : s);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setColor(on ? INK : PAPER);
        ring.setStroke(Math.max(1, (int) (1.5f * d)), INK);
        android.graphics.drawable.GradientDrawable sel = new android.graphics.drawable.GradientDrawable();
        sel.setColor(on ? PAPER : INK);
        sel.setStroke(Math.max(2, (int) (3 * d)), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, sel);
        bg.addState(new int[]{android.R.attr.state_pressed}, sel);
        bg.addState(new int[]{}, ring);
        t.setBackground(bg);
        t.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{on ? INK : PAPER, on ? INK : PAPER, on ? PAPER : INK}));
        t.setFocusable(true);
        t.setTag(tag);
        t.setOnClickListener(v -> pick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins((int) (3 * d), (int) (2 * d), (int) (3 * d), (int) (6 * d));
        t.setLayoutParams(lp);
        return t;
    }

    private void save() {
        if (saving) return;
        try {
            JSONObject a = new JSONObject().put("d", day);
            if (read != null) {
                if (read.isEmpty()) a.put("read", new JSONObject().put("none", true));
                else {
                    String t = "+".equals(read) ? title.getText().toString().trim() : read;
                    if ("+".equals(read) && t.isEmpty()) { toast("Type the book's title first"); title.requestFocus(); return; }
                    int pg = 0;
                    try { pg = Integer.parseInt(page.getText().toString().trim()); } catch (Exception ignored) {}
                    a.put("read", new JSONObject().put("t", t).put("page", pg));
                }
            }
            if (!slots.isEmpty()) {
                JSONObject w = new JSONObject();
                JSONArray ws = q.optJSONArray("workout");
                for (int i = 0; ws != null && i < ws.length(); i++) {          // only what changed from the sheet
                    String s = ws.optJSONObject(i).optString("slot");
                    if (slots.containsKey(s) && !slots.get(s).equals(ws.optJSONObject(i).optString("was"))) w.put(s, slots.get(s));
                }
                if (w.length() > 0) a.put("workout", w);
            }
            JSONArray bs = q.optJSONArray("bible");
            if (bible != null && bs != null) {
                boolean changed = false;
                JSONArray b = new JSONArray();
                for (int i = 0; i < bible.length; i++) { b.put(bible[i]); changed |= bible[i] != bs.optJSONObject(i).optBoolean("done"); }
                if (changed) a.put("bible", b);
            }
            send(a, "Saved");
        } catch (Exception e) { toast("Couldn't save that"); }
    }

    private void send(final JSONObject a, final String said) {
        saving = true;
        render("save");
        final Context app = getApplicationContext();
        new Thread(() -> {
            final JSONObject r = Checkin.answer(app, a);
            h.post(() -> {
                saving = false;
                if (r.has("error")) { toast(r.optString("error")); render("save"); return; }
                toast(r.optBoolean("queued") ? said + " · the sheet gets it when there's signal" : said);
                finish();
            });
        }, "checkin-save").start();
    }

    @Override
    public void onBackPressed() {
        Checkin.later(this);                                    // asks again next time (three times at most)
        super.onBackPressed();
    }

    /** new JSONObject().put(…) without the checked exception. */
    private static final class JSONObjectBuilder {
        final JSONObject o = new JSONObject();
        JSONObjectBuilder put(String k, Object v) { try { o.put(k, v); } catch (Exception ignored) {} return this; }
    }
}
