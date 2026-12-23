package com.growup.launcher;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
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
 * Receipt-style inbox (APPS > inbox): your Messages / Messenger / WhatsApp chats, as their
 * notifications show them, with a reply box that uses the notification's own Reply button.
 * No history beyond what the notifications carry; for anything else, "open in app".
 */
public class InboxActivity extends Activity {

    private static final int PAPER = 0xFFFFFFFF, INK = 0xFF111111, FADE = 0xFF8A8A8A,
            LINE = 0xFFD2D2D2, RED = 0xFF111111;   // black and white

    private float d;
    private String key;                 // null = the list of chats
    private LinearLayout body;
    private ScrollView scroll;
    private EditText input;
    private TextView echo;

    private final BroadcastReceiver changed = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { render(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10);
        key = getIntent().getStringExtra("key");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int h = (int) (20 * d);
        body.setPadding(h, (int) (14 * d), h, (int) (14 * d));
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (key != null) {
            // What you're typing, mirrored at the very top: the touch keyboard covers the reply line.
            echo = text(13, INK);
            echo.setBackgroundColor(PAPER);
            echo.setPadding(h, (int) (10 * d), h, (int) (10 * d));
            echo.setMaxLines(4);
            echo.setVisibility(View.GONE);
            LinearLayout echoBox = new LinearLayout(this);
            echoBox.setOrientation(LinearLayout.VERTICAL);
            echoBox.addView(echo);
            View rule = new View(this);
            rule.setBackgroundColor(RED);
            echoBox.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (2 * d)));
            rule.setVisibility(View.GONE);
            echo.setTag(rule);
            root.addView(echoBox, 0);
            root.addView(replyBar());
        }
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changed, new IntentFilter(NotifService.ACTION), Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changed, new IntentFilter(NotifService.ACTION));
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(changed); } catch (RuntimeException ignored) {}
    }

    private void render() {
        if (key == null) renderList(); else renderChat();
    }

    // ---------------------------------------------------------------- the list of chats
    private void renderList() {
        new InboxList(this, new InboxList.OnOpen() {
            public void open(String k) {
                startActivity(new Intent(InboxActivity.this, InboxActivity.class).putExtra("key", k));
            }
        }).render(body, false, null);
    }

    // ---------------------------------------------------------------- one chat
    private void renderChat() {
        body.removeAllViews();
        final NotifService.Convo c = NotifService.convo(key);

        TextView back = text(9.5f, FADE);
        back.setLetterSpacing(0.2f);
        back.setText("← INBOX");
        back.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        body.addView(dpad(back));

        if (c == null) {
            body.addView(masthead("Gone"));
            body.addView(redRule());
            TextView t = text(12, FADE);
            t.setText("this chat isn't here any more (the phone may have restarted).");
            body.addView(t);
            if (input != null) input.setEnabled(false);
            return;
        }

        TextView app = text(9.5f, RED);
        app.setLetterSpacing(0.25f);
        app.setText(c.app.toUpperCase(Locale.US));
        body.addView(app);
        TextView title = text(22, INK);
        title.setTypeface(Fonts.display(this));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(c.title.toUpperCase(Locale.US));
        title.setPadding(0, (int) (2 * d), 0, 0);
        body.addView(title);
        List<NotifService.Msg> msgs = c.all();
        body.addView(printedLeft(msgs.size() + (msgs.size() == 1 ? " MESSAGE" : " MESSAGES")
                + (c.live ? "" : "   ·   CLEARED")));
        body.addView(redRule());

        for (int i = 0; i < msgs.size(); i++) {
            if (i > 0) body.addView(new DashDivider(this, d));
            body.addView(messageBlock(msgs.get(i)));
        }

        body.addView(endMark());

        // open in app  ·  mark read
        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setPadding(0, (int) (4 * d), 0, 0);
        TextView open = text(11.5f, RED);
        open.setText(c.callBack != null ? "call back →" : "missed call".equals(c.app) ? "open call log →" : "open in " + c.app + " →");
        open.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        open.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (c.callBack == null || !fire(c.callBack.actionIntent, null)) openInApp(c);
            }
        });
        links.addView(dpad(open));
        if (c.markRead != null) {
            TextView sp = text(11.5f, FADE);
            sp.setText("   ·   ");
            links.addView(sp);
            TextView read = text(11.5f, INK);
            read.setText("mark read");
            read.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
            read.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (fire(c.markRead.actionIntent, null)) Toast.makeText(InboxActivity.this, "Marked read", Toast.LENGTH_SHORT).show();
                }
            });
            links.addView(dpad(read));
        }
        body.addView(links);

        if (input != null) {
            input.setEnabled(c.reply != null);
            input.setHint(c.reply != null ? "reply…" : "can't reply here - open in app");
        }
        scroll.post(new Runnable() { public void run() { scroll.fullScroll(View.FOCUS_DOWN); } });
    }

    /** SENDER ......... 7:41  then the text. Your own lines are marked YOU in red. */
    private View messageBlock(NotifService.Msg m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
        TextView who = text(9.5f, m.me ? RED : FADE);
        who.setLetterSpacing(0.2f);
        if (m.me) who.setTypeface(Fonts.monoBold(this));
        who.setSingleLine(true);
        who.setEllipsize(TextUtils.TruncateAt.END);
        who.setText((m.me ? "you" : m.sender).toUpperCase(Locale.US));
        TextView t = text(9.5f, FADE);
        t.setText(when(m.time));
        box.addView(leaderRow(who, t));
        TextView msg = text(13.5f, INK);
        msg.setLineSpacing(0, 1.15f);
        msg.setText(m.text);
        msg.setTextIsSelectable(false);
        msg.setPadding(0, (int) (3 * d), 0, 0);
        box.addView(msg);
        return box;
    }

    /** The bottom bar: a line to type on and a red [ send ] box. */
    private View replyBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PAPER);
        int h = (int) (20 * d);
        bar.setPadding(h, (int) (8 * d), h, (int) (12 * d));

        input = new EditText(this);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        input.setTypeface(Fonts.mono(this));
        input.setTextColor(INK);
        input.setHintTextColor(LINE);
        input.setHint("reply…");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        GradientDrawable underline = new GradientDrawable();
        underline.setColor(PAPER);
        underline.setStroke((int) (1.5f * d), INK);
        input.setBackground(underline);
        input.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
        bar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { showEcho(s.toString()); }
        });

        TextView send = text(12, RED);
        send.setTypeface(Fonts.monoBold(this));
        send.setGravity(Gravity.CENTER);
        send.setText("send");
        send.setFocusable(true);
        send.setTextColor(inverted(RED));
        GradientDrawable off = new GradientDrawable();
        off.setColor(PAPER);
        off.setStroke((int) (2.2f * d), RED);
        GradientDrawable on = new GradientDrawable();
        on.setColor(RED);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{}, off);
        send.setBackground(bg);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams((int) (76 * d), (int) (40 * d));
        sp.leftMargin = (int) (8 * d);
        bar.addView(send, sp);
        send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { sendReply(); } });
        TextView quick = text(12, INK);                             // "On my way" and the like: one pick, then send
        quick.setTypeface(Fonts.monoBold(this));
        quick.setGravity(Gravity.CENTER);
        quick.setText("quick");
        quick.setFocusable(true);
        quick.setTextColor(inverted(INK));
        GradientDrawable qOff = new GradientDrawable();
        qOff.setColor(PAPER);
        qOff.setStroke((int) (1.5f * d), INK);
        GradientDrawable qOn = new GradientDrawable();
        qOn.setColor(INK);
        StateListDrawable qbg = new StateListDrawable();
        qbg.addState(new int[]{android.R.attr.state_pressed}, qOn);
        qbg.addState(new int[]{android.R.attr.state_focused}, qOn);
        qbg.addState(new int[]{}, qOff);
        quick.setBackground(qbg);
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams((int) (64 * d), (int) (40 * d));
        qp.leftMargin = (int) (8 * d);
        bar.addView(quick, 1, qp);
        final TextView sendView = send;
        quick.setOnClickListener(v -> QuickReplies.pick(this, t -> {
            input.setText(t);
            input.setSelection(t.length());
            sendView.requestFocus();                                // OK now sends it
        }));
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, android.view.KeyEvent e) {
                if (action == EditorInfo.IME_ACTION_SEND) { sendReply(); return true; }
                return false;
            }
        });
        return bar;
    }

    /** "YOU › what you've typed▌" at the top while there's text in the reply line. */
    private void showEcho(String txt) {
        if (echo == null) return;
        boolean on = !txt.isEmpty();
        echo.setVisibility(on ? View.VISIBLE : View.GONE);
        ((View) echo.getTag()).setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        if (txt.length() > 180) txt = "…" + txt.substring(txt.length() - 180);         // the end is what matters
        android.text.SpannableString sp = new android.text.SpannableString("YOU ›  " + txt + "▌");
        sp.setSpan(new android.text.style.ForegroundColorSpan(RED), 0, 5, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.ForegroundColorSpan(FADE), sp.length() - 1, sp.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        echo.setText(sp);
    }

    private void sendReply() {
        NotifService.Convo c = NotifService.convo(key);
        String txt = input.getText().toString().trim();
        if (c == null || txt.isEmpty()) return;
        if (c.reply == null) {
            Toast.makeText(this, "Can't reply to this one here - open it in the app", Toast.LENGTH_LONG).show();
            return;
        }
        RemoteInput[] ris = c.reply.getRemoteInputs();
        Intent fill = new Intent();
        Bundle results = new Bundle();
        for (RemoteInput ri : ris) results.putCharSequence(ri.getResultKey(), txt);
        RemoteInput.addResultsToIntent(ris, fill, results);
        if (Build.VERSION.SDK_INT >= 28) RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
        if (fire(c.reply.actionIntent, fill)) {
            c.sentHere.add(new NotifService.Msg("you", txt, System.currentTimeMillis(), true));
            input.setText("");
            render();
        }
    }

    private void openInApp(NotifService.Convo c) {
        if (Sections.on(this, "ownapps") && Sms.isTextApp(this, c.pkg)) {     // texts open in the launcher's Messages
            Intent sms = new Intent(this, SmsActivity.class);
            String num = Sms.allowed(this) ? Sms.numberFor(this, c.title) : null;
            if (num != null) sms.putExtra("address", num);
            startActivity(sms);
            return;
        }
        if (c.open != null && fire(c.open, null)) return;
        Intent i = getPackageManager().getLaunchIntentForPackage(c.pkg);
        if (i != null) startActivity(i);
    }

    /** Send one of the notification's own buttons (reply / mark read / open). */
    private boolean fire(PendingIntent pi, Intent fill) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                pi.send(this, 0, fill, null, null, null, o.toBundle());
            } else {
                pi.send(this, 0, fill);
            }
            return true;
        } catch (PendingIntent.CanceledException e) {
            Toast.makeText(this, "That chat moved on - open it in the app", Toast.LENGTH_LONG).show();
            return false;
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't do that here - open it in the app", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    // ---------------------------------------------------------------- receipt bits
    private String when(long t) {
        if (t <= 0) return "";
        String time = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(new Date(t));
        if (DateUtils.isToday(t)) return time;
        return new SimpleDateFormat("EEE", Locale.US).format(new Date(t)).toLowerCase(Locale.US) + " " + time;
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(this));
        return t;
    }

    /** A small centred "printed" line under the masthead, like a till receipt's header. */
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

    /** The bottom of the receipt. */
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

    private View redRule() {
        View v = new View(this);
        v.setBackgroundColor(RED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (2.2f * d));
        lp.setMargins(0, (int) (8 * d), 0, (int) (4 * d));
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout leaderRow(TextView left, TextView right) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        left.setMaxWidth((int) (230 * d));         // long names get "…" so the time always fits
        r.addView(left, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lead.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
        r.addView(new DottedLeader(this, d), lead);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.gravity = Gravity.BOTTOM;
        r.addView(right, rp);
        return r;
    }

    private ColorStateList inverted(int normal) {
        return new ColorStateList(
                new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, PAPER, normal});
    }

    /** D-pad selectable: inverts (ink block, paper text) when selected or pressed. */
    private <T extends View> T dpad(T v) {
        v.setFocusable(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(INK));
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(INK));
        bg.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(bg);
        int h = (int) (6 * d);
        v.setPadding(Math.max(h, v.getPaddingLeft()), v.getPaddingTop(), Math.max(h, v.getPaddingRight()), v.getPaddingBottom());
        recolor(v);
        return v;
    }

    private void recolor(View v) {
        if (v instanceof TextView) {
            ((TextView) v).setTextColor(inverted(((TextView) v).getCurrentTextColor()));
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                c.setDuplicateParentStateEnabled(true);
                recolor(c);
            }
        }
    }

    /** Faint dashed line between chats / messages. */
    private static class DashDivider extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        DashDivider(Context c, float d) {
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

    /** Dotted leader between a label and its value. */
    private static class DottedLeader extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float d;
        DottedLeader(Context c, float density) {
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
