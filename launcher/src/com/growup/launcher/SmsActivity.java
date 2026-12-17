package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The launcher's own Messages, as receipts: your conversations (APPS > messages, or picking the
 * Messages app), each with its whole history, a reply line, and new texts to anyone.
 * Extras: "thread" (a conversation) or "address" (a number to text); neither = the list.
 */
public class SmsActivity extends Activity {

    private static final int PAPER = 0xFFFFFFFF, INK = 0xFF111111, FADE = 0xFF8A8A8A, LINE = 0xFFD2D2D2;
    private static final int ASK = 51;

    private float d;
    private long thread = -1;
    private String address;
    private LinearLayout body;
    private ScrollView scroll;
    private EditText input;
    private TextView echo;
    private final Handler h = new Handler(Looper.getMainLooper());
    private int shown = -1;                                  // how many texts the chat showed last time

    private final Runnable reload = new Runnable() { public void run() { render(); } };
    private final ContentObserver changed = new ContentObserver(h) {
        @Override public void onChange(boolean self) {      // a text came in or went out: print it
            h.removeCallbacks(reload);
            h.postDelayed(reload, 300);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10);
        thread = getIntent().getLongExtra("thread", -1);
        address = getIntent().getStringExtra("address");
        if (thread < 0 && address != null && Sms.allowed(this)) thread = Sms.threadFor(this, address);
        if (address == null && thread >= 0 && Sms.allowed(this)) address = Sms.addressOf(this, thread);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        body.setPadding(p, (int) (14 * d), p, (int) (14 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (chat()) {
            echo = text(13, INK);                            // what you're typing, at the top: the keyboard covers the line
            echo.setPadding(p, (int) (10 * d), p, (int) (10 * d));
            echo.setMaxLines(4);
            echo.setVisibility(View.GONE);
            root.addView(echo, 0);
            root.addView(replyBar());
        }
        setContentView(root);
    }

    private boolean chat() { return thread >= 0 || address != null; }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        try { getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, changed); } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { getContentResolver().unregisterContentObserver(changed); } catch (Exception ignored) {}
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == ASK && Sms.allowed(this)) recreate();
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_ESCAPE) { finish(); return true; }
        return super.onKeyUp(code, e);
    }

    private void render() {
        if (!Sms.allowed(this)) { renderAsk(); return; }
        if (chat()) renderChat(); else renderList();
    }

    private void renderAsk() {
        body.removeAllViews();
        body.addView(back("← BACK"));
        body.addView(masthead("Messages"));
        body.addView(rule());
        TextView t = text(12, INK);
        t.setText("▸ let the launcher read and send your texts");
        t.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { requestPermissions(Sms.PERMS, ASK); }
        });
        body.addView(dpad(t));
        t.requestFocus();
    }

    // ---------------------------------------------------------------- the conversations
    private void renderList() {
        Object focus = getCurrentFocus() == null ? null : getCurrentFocus().getTag();
        body.removeAllViews();
        body.addView(back("← BACK"));
        body.addView(masthead("Messages"));
        List<Sms.Thread> ts = Sms.threads(this, 60);
        int unread = 0;
        for (Sms.Thread t : ts) if (t.unread > 0) unread++;
        body.addView(printed(ts.size() + " CONVERSATIONS" + (unread > 0 ? "   ·   " + unread + " UNREAD" : "")));
        body.addView(rule());

        TextView compose = text(13, INK);
        compose.setTypeface(Fonts.monoBold(this));
        compose.setText("+  new message");
        compose.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        compose.setTag("sms:new");
        compose.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { newMessage(); } });
        body.addView(dpad(compose));

        for (int i = 0; i < ts.size(); i++) {
            final Sms.Thread t = ts.get(i);
            body.addView(new Dash(this, d));
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
            TextView who = text(12.5f, INK);
            if (t.unread > 0) who.setTypeface(Fonts.monoBold(this));
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            who.setText((t.unread > 0 ? "● " : "") + t.name);
            TextView when = text(9.5f, FADE);
            when.setText(when(t.date));
            box.addView(leaderRow(who, when));
            TextView snip = text(11, t.unread > 0 ? INK : FADE);
            snip.setMaxLines(2);
            snip.setEllipsize(TextUtils.TruncateAt.END);
            snip.setText((t.lastMine ? "you: " : "") + (t.snippet == null ? "" : t.snippet.replace('\n', ' ')));
            snip.setPadding(0, (int) (2 * d), 0, 0);
            box.addView(snip);
            box.setTag("sms:t:" + t.id);
            box.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    startActivity(new Intent(SmsActivity.this, SmsActivity.class).putExtra("thread", t.id).putExtra("address", t.address));
                }
            });
            body.addView(dpad(box));
        }
        if (ts.isEmpty()) {
            TextView t = text(11.5f, FADE);
            t.setText("no texts yet");
            t.setPadding(0, (int) (10 * d), 0, 0);
            body.addView(t);
        }
        body.addView(endMark());
        View f = focus == null ? null : body.findViewWithTag(focus);
        if (f != null) f.requestFocus();
        else if (shown < 0) {
            compose.requestFocus();
            if (body.getChildCount() > 0) Anim.lines(body, 0);
        }
        shown = ts.size();
    }

    /** Who to text: type a name or number, pick from your contacts as you go. */
    private void newMessage() {
        final android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(PAPER);
        col.setPadding((int) (20 * d), (int) (16 * d), (int) (20 * d), (int) (16 * d));
        TextView hd = text(9, FADE);
        hd.setLetterSpacing(0.3f);
        hd.setText("TO  ·  A NAME OR A NUMBER");
        col.addView(hd);
        final EditText to = new EditText(this);
        to.setTypeface(Fonts.mono(this));
        to.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        to.setSingleLine(true);
        to.setImeOptions(EditorInfo.IME_ACTION_GO);
        col.addView(to);
        final LinearLayout hits = new LinearLayout(this);
        hits.setOrientation(LinearLayout.VERTICAL);
        col.addView(hits);
        to.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                hits.removeAllViews();
                for (final String[] p : Sms.search(SmsActivity.this, s.toString(), 6)) {
                    TextView l = text(12.5f, INK);
                    l.setText(p[0]);
                    TextView r = text(10, FADE);
                    r.setText(p[1]);
                    LinearLayout row = leaderRow(l, r);
                    row.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) { dlg.dismiss(); open(p[1]); }
                    });
                    hits.addView(dpad(row));
                }
            }
        });
        to.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                String s = to.getText().toString().trim();
                if (hits.getChildCount() > 0) hits.getChildAt(0).performClick();
                else if (s.replaceAll("[^0-9]", "").length() >= 3) { dlg.dismiss(); open(s); }
                return true;
            }
        });
        dlg.setContentView(col);
        dlg.show();
        to.requestFocus();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private void open(String number) {
        startActivity(new Intent(this, SmsActivity.class).putExtra("address", number));
    }

    // ---------------------------------------------------------------- one conversation
    private void renderChat() {
        if (thread < 0 && address != null) thread = Sms.threadFor(this, address);
        List<Sms.Msg> msgs = thread < 0 ? new java.util.ArrayList<Sms.Msg>() : Sms.messages(this, thread, 150);
        boolean grew = shown >= 0 && msgs.size() != shown;
        body.removeAllViews();
        body.addView(back("← MESSAGES"));
        TextView kind = text(9.5f, INK);
        kind.setLetterSpacing(0.25f);
        kind.setText("TEXT");
        body.addView(kind);
        String name = Sms.name(this, address);
        TextView title = text(22, INK);
        title.setTypeface(Fonts.display(this));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(name.toUpperCase(Locale.US));
        title.setPadding(0, (int) (2 * d), 0, 0);
        body.addView(title);
        body.addView(printedLeft((name.equals(address) ? "" : address + "   ·   ") + msgs.size()
                + (msgs.size() == 1 ? " TEXT" : " TEXTS") + (msgs.size() >= 150 ? " (LATEST)" : "")));
        body.addView(rule());

        String day = "";
        for (int i = 0; i < msgs.size(); i++) {
            Sms.Msg m = msgs.get(i);
            String dd = new SimpleDateFormat("EEE d MMM yyyy", Locale.US).format(new Date(m.date)).toUpperCase(Locale.US);
            if (!dd.equals(day)) {                          // - - TUE 16 DEC - -
                day = dd;
                String yr = new SimpleDateFormat("yyyy", Locale.US).format(new Date());
                TextView sep = printed("- -   " + (DateUtils.isToday(m.date) ? "TODAY" : dd.replace(" " + yr, "")) + "   - -");
                sep.setPadding(0, (int) (10 * d), 0, (int) (2 * d));
                body.addView(sep);
            } else body.addView(new Dash(this, d));
            body.addView(block(m, name));
        }
        if (msgs.isEmpty()) {
            TextView t = text(11.5f, FADE);
            t.setText("no texts yet - write the first one below");
            t.setPadding(0, (int) (10 * d), 0, 0);
            body.addView(t);
        }
        body.addView(endMark());
        if (grew && !msgs.isEmpty()) {                         // the new one prints out
            View last = body.getChildAt(body.getChildCount() - 2);
            if (last instanceof ViewGroup) Anim.lines((ViewGroup) last, 0);
        }
        shown = msgs.size();
        scroll.post(new Runnable() { public void run() { scroll.fullScroll(View.FOCUS_DOWN); } });
    }

    /** NAME ........ 7:41 then the text; yours are YOU, in bold. */
    private View block(Sms.Msg m, String name) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
        TextView who = text(9.5f, m.mine ? INK : FADE);
        who.setLetterSpacing(0.2f);
        if (m.mine) who.setTypeface(Fonts.monoBold(this));
        who.setSingleLine(true);
        who.setEllipsize(TextUtils.TruncateAt.END);
        who.setText((m.mine ? "you" : name).toUpperCase(Locale.US));
        TextView t = text(9.5f, FADE);
        t.setText(m.failed ? "NOT SENT" : m.pending ? "SENDING…" : time(m.date));
        if (m.failed) { t.setTextColor(INK); t.setTypeface(Fonts.monoBold(this)); }
        box.addView(leaderRow(who, t));
        TextView msg = text(13.5f, INK);
        msg.setLineSpacing(0, 1.15f);
        msg.setText(m.body);
        msg.setPadding(0, (int) (3 * d), 0, 0);
        box.addView(msg);
        return box;
    }

    /** A line to type on and a [ send ] box. */
    private View replyBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PAPER);
        int p = (int) (20 * d);
        bar.setPadding(p, (int) (8 * d), p, (int) (12 * d));
        input = new EditText(this);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        input.setTypeface(Fonts.mono(this));
        input.setTextColor(INK);
        input.setHintTextColor(LINE);
        input.setHint("text…");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        GradientDrawable line = new GradientDrawable();
        line.setColor(PAPER);
        line.setStroke((int) (1.5f * d), INK);
        input.setBackground(line);
        input.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
        bar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { showEcho(s.toString()); }
        });
        TextView send = text(12, INK);
        send.setTypeface(Fonts.monoBold(this));
        send.setGravity(Gravity.CENTER);
        send.setText("send");
        send.setFocusable(true);
        send.setTextColor(inverted(INK));
        GradientDrawable off = new GradientDrawable();
        off.setColor(PAPER);
        off.setStroke((int) (2.2f * d), INK);
        GradientDrawable on = new GradientDrawable();
        on.setColor(INK);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{}, off);
        send.setBackground(bg);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams((int) (76 * d), (int) (40 * d));
        sp.leftMargin = (int) (8 * d);
        bar.addView(send, sp);
        send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { sendIt(); } });
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                if (a == EditorInfo.IME_ACTION_SEND) { sendIt(); return true; }
                return false;
            }
        });
        return bar;
    }

    private void showEcho(String txt) {
        if (echo == null) return;
        echo.setVisibility(txt.isEmpty() ? View.GONE : View.VISIBLE);
        if (txt.length() > 180) txt = "…" + txt.substring(txt.length() - 180);
        echo.setText("YOU ›  " + txt + "▌");
    }

    private void sendIt() {
        String txt = input.getText().toString().trim();
        if (txt.isEmpty() || address == null) return;
        if (!Sms.allowed(this)) { requestPermissions(Sms.PERMS, ASK); return; }
        try {
            Sms.send(this, address, txt);
            input.setText("");
            h.postDelayed(reload, 700);                      // the phone files it under Sent: then it prints
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't send: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- receipt bits
    private String time(long t) {
        return new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(new Date(t));
    }

    private String when(long t) {
        if (DateUtils.isToday(t)) return time(t);
        long days = (System.currentTimeMillis() - t) / 86400_000L;
        if (days < 6) return new SimpleDateFormat("EEE", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
        return new SimpleDateFormat("d MMM", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }

    private TextView back(String s) {
        TextView b = text(9.5f, FADE);
        b.setLetterSpacing(0.2f);
        b.setText(s);
        b.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        return dpad(b);
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(this));
        return t;
    }

    private TextView printed(String s) {
        TextView t = text(9.5f, FADE);
        t.setLetterSpacing(0.18f);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setPadding(0, (int) (3 * d), 0, 0);
        return t;
    }

    private TextView printedLeft(String s) {
        TextView t = printed(s);
        t.setGravity(Gravity.START);
        return t;
    }

    private View endMark() {
        TextView t = text(9.5f, FADE);
        t.setLetterSpacing(0.3f);
        t.setGravity(Gravity.CENTER);
        t.setText("* * *   END   * * *");
        t.setPadding(0, (int) (14 * d), 0, (int) (6 * d));
        return t;
    }

    private TextView masthead(String s) {
        TextView t = text(24, INK);
        t.setTypeface(Fonts.display(this));
        t.setGravity(Gravity.CENTER);
        t.setText(s.toUpperCase(Locale.US));
        return t;
    }

    private View rule() {
        View v = new View(this);
        v.setBackgroundColor(INK);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (2.2f * d));
        lp.setMargins(0, (int) (8 * d), 0, (int) (4 * d));
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout leaderRow(TextView left, TextView right) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        left.setMaxWidth((int) (230 * d));
        r.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lead.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
        r.addView(new Dots(this, d), lead);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.gravity = Gravity.BOTTOM;
        r.addView(right, rp);
        return r;
    }

    private ColorStateList inverted(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, PAPER, normal});
    }

    private <T extends View> T dpad(T v) {
        v.setFocusable(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(INK));
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(INK));
        bg.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(bg);
        int p = (int) (6 * d);
        v.setPadding(Math.max(p, v.getPaddingLeft()), v.getPaddingTop(), Math.max(p, v.getPaddingRight()), v.getPaddingBottom());
        recolor(v);
        return v;
    }

    private void recolor(View v) {
        if (v instanceof TextView) ((TextView) v).setTextColor(inverted(((TextView) v).getCurrentTextColor()));
        else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                g.getChildAt(i).setDuplicateParentStateEnabled(true);
                recolor(g.getChildAt(i));
            }
        }
    }

    private static class Dash extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        Dash(Context c, float d) {
            super(c);
            paint.setColor(LINE);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, d));
            paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{4 * d, 4 * d}, 0));
            setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * d)));
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float y = getHeight() / 2f;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }

    private static class Dots extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float d;
        Dots(Context c, float density) {
            super(c);
            d = density;
            paint.setColor(LINE);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeWidth(1.6f * d);
            paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{0.1f, 3.4f * d}, 0));
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float y = getHeight() - 3.5f * d;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }
}
