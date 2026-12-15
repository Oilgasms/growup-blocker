package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The receipt-style list of chats. Shown as the INBOX page of the launcher (swipe left from home)
 * and by InboxActivity; tapping a chat opens it (InboxActivity, with the reply box).
 */
final class InboxList {

    private static final int PAPER = 0xFFFFFFFF, INK = 0xFF111111, FADE = 0xFF8A8A8A,
            LINE = 0xFFD2D2D2, RED = 0xFF111111;   // black and white

    interface OnOpen { void open(String key); }

    private final Activity a;
    private final float d;
    private final OnOpen onOpen;

    InboxList(Activity a, OnOpen onOpen) {
        this.a = a;
        this.onOpen = onOpen;
        this.d = a.getResources().getDisplayMetrics().density;
    }

    /** Fill body with the chat list; if locked, only a line asking to unlock (nothing private shows). */
    void render(LinearLayout body, boolean locked, final Runnable unlock) {
        body.removeAllViews();
        if (locked) {
            body.addView(masthead("Inbox"));
            body.addView(printed("LOCKED"));
            body.addView(redRule());
            TextView t = text(12, INK);
            t.setGravity(Gravity.CENTER);
            t.setText("unlock to read →");
            t.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
            t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { unlock.run(); } });
            t.setTag("inbox:unlock");
            body.addView(dpad(t));
            return;
        }
        body.addView(masthead("Inbox"));
        List<NotifService.Convo> all = NotifService.convos();
        int live = 0;
        for (NotifService.Convo c : all) if (c.live) live++;
        body.addView(printed(new SimpleDateFormat("EEE dd MMM yyyy   " + (Config.CLOCK_24H ? "HH:mm" : "h:mm a"),
                Locale.US).format(new Date()).toUpperCase(Locale.US)));
        body.addView(printed(all.size() + (all.size() == 1 ? " CHAT" : " CHATS") + "   ·   " + live + " NEW"));
        body.addView(redRule());

        if (all.isEmpty()) {
            TextView t = text(12, FADE);
            t.setGravity(Gravity.CENTER);
            t.setText("nothing yet\n\nnew messages from messages, messenger,\nwhatsapp and email show up here as they come in.\n\n"
                    + "(needs Notification access: APPS > setup)");
            t.setPadding(0, (int) (24 * d), 0, 0);
            body.addView(t);
            return;
        }
        boolean first = true;
        for (final NotifService.Convo c : all) {
            if (!first) body.addView(new DashDivider(a, d));
            first = false;
            body.addView(chatRow(c));
        }
        body.addView(endMark());
    }

    /** NAME ......... 7:41  /  WHATSAPP  /  last message (2 lines). */
    private View chatRow(final NotifService.Convo c) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (8 * d), 0, (int) (8 * d));

        TextView name = text(13, INK);
        name.setTypeface(Fonts.monoBold(a));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(c.title);
        TextView time = text(10.5f, FADE);
        time.setText(when(c.time()));
        box.addView(leaderRow(name, time));

        TextView app = text(9, c.live ? RED : FADE);
        app.setLetterSpacing(0.25f);
        app.setText(c.app.toUpperCase(Locale.US) + (c.live ? "" : "  ·  CLEARED"));
        app.setPadding(0, (int) (1 * d), 0, (int) (3 * d));
        box.addView(app);

        List<NotifService.Msg> msgs = c.all();
        NotifService.Msg last = msgs.isEmpty() ? null : msgs.get(msgs.size() - 1);
        TextView preview = text(11.5f, FADE);
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setText(last == null ? "" : (last.me ? "you: " : "") + last.text);
        box.addView(preview);

        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                onOpen.open(c.key);
            }
        });
        box.setTag("inbox:" + c.key);
        return dpad(box);
    }


    private String when(long t) {
        if (t <= 0) return "";
        String time = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(new Date(t));
        if (DateUtils.isToday(t)) return time;
        return new SimpleDateFormat("EEE", Locale.US).format(new Date(t)).toLowerCase(Locale.US) + " " + time;
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(a);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(a));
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
        t.setTypeface(Fonts.display(a));
        t.setGravity(Gravity.CENTER);
        t.setText(s.toUpperCase(Locale.US));
        return t;
    }

    private View redRule() {
        View v = new View(a);
        v.setBackgroundColor(RED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (2.2f * d));
        lp.setMargins(0, (int) (8 * d), 0, (int) (4 * d));
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout leaderRow(TextView left, TextView right) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        left.setMaxWidth((int) (230 * d));         // long names get "…" so the time always fits
        r.addView(left, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lead.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
        r.addView(new DottedLeader(a, d), lead);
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
