package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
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
    private int red = INK, blue = INK;                       // unread and drafts: red and blue when colour is on
    private long thread = -1;
    private String address;
    private LinearLayout body, top;                          // top: the heading, which stays put as you scroll
    private ScrollView scroll;
    private List<String> people = new java.util.ArrayList<>();   // a chat's people: more than one = a group
    private EditText input;
    private TextView echo;                                   // what you're typing, in blue: the only place it shows
    private int echoCursor;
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
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        if (Sections.on(this, "rollcolour")) { red = MiniMap.ROUTE_RED; blue = MiniMap.PIN_BLUE; }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10);
        thread = getIntent().getLongExtra("thread", -1);
        address = getIntent().getStringExtra("address");
        if (thread >= 0 && Sms.allowed(this)) people = Sms.recipients(this, thread);
        if (people.size() > 1) address = people.get(0);
        if (thread < 0 && address != null && Sms.allowed(this)) thread = Sms.threadFor(this, address);
        if (address == null && thread >= 0 && Sms.allowed(this)) address = Sms.addressOf(this, thread);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(PAPER);
        top.setPadding((int) (20 * d), (int) (12 * d), (int) (20 * d), 0);
        root.addView(top);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        body.setPadding(p, (int) (4 * d), p, (int) (14 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (chat()) {
            echo = text(13, INK);                            // what you're typing, at the top: the keyboard covers the line
            echo.setPadding(p, (int) (10 * d), p, (int) (10 * d));
            echo.setMaxLines(5);
            echo.setVerticalScrollBarEnabled(false);
            echo.setOnTouchListener(new View.OnTouchListener() {    // tap the words to type: the cursor goes where you tap
                public boolean onTouch(View v, android.view.MotionEvent e) {
                    if (e.getAction() != android.view.MotionEvent.ACTION_UP || input == null) return true;
                    String txt = input.getText().toString();
                    int at = txt.isEmpty() ? 0 : echo.getOffsetForPosition(e.getX(), e.getY());
                    if (at > echoCursor) at--;                       // the ▌ isn't part of what you wrote
                    openKeyboard(at);
                    return true;
                }
            });
            echo.setVisibility(View.GONE);
            root.addView(echo, 1);
            root.addView(group() ? groupBar() : replyBar());
            String dr = drafts().getString(draftKey(), "");
            if (!dr.isEmpty()) { input.setText(dr); input.setSelection(dr.length()); }
            if (input != null) showEcho(input.getText().toString());
        }
        setContentView(root);
        if (chat()) {                                            // keyboard up: fold the header to one line
            final View rootV = root;
            rootV.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                public void onGlobalLayout() {
                    boolean up = lift > 0 || rootV.getRootView().getHeight() - rootV.getHeight() > (int) (160 * d);
                    if (up != keys) { keys = up; fold(); }
                }
            });
            // Some phones put the keyboard over the page instead of making room for it, so you'd type blind.
            // Wherever the keyboard covers the bottom of the page, lift the page by that much.
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                rootV.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                        int ime = in.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                        int[] at = new int[2];
                        v.getLocationOnScreen(at);
                        int keyboardTop = v.getRootView().getHeight() - ime;
                        int covered = ime <= 0 ? 0 : Math.max(0, at[1] + v.getHeight() - keyboardTop);
                        if (covered != lift) {
                            lift = covered;
                            v.setPadding(0, 0, 0, covered);
                            if (covered > 0) scroll.post(new Runnable() { public void run() { scroll.fullScroll(View.FOCUS_DOWN); } });
                        }
                        return in;
                    }
                });
            }
        }
    }

    private boolean keys;
    private int lift;                                        // how far the page is lifted over a keyboard that covers it

    /** Show the slim line or the full header, whichever suits the keyboard. */
    private void fold() {
        if (top == null || top.getChildCount() == 0 || !"slim".equals(top.getChildAt(0).getTag())) return;
        for (int i = 0; i < top.getChildCount(); i++) {
            View v = top.getChildAt(i);
            boolean slim = "slim".equals(v.getTag());
            v.setVisibility(slim == keys ? View.VISIBLE : View.GONE);
        }
        if (keys) scroll.post(new Runnable() { public void run() { scroll.fullScroll(View.FOCUS_DOWN); } });
    }

    /** "← MUM ............ call ↗": the whole header while the keyboard is up. */
    private View slim(String name) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setTag("slim");
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text(12, FADE);
        back.setText("←");
        back.setPadding(0, (int) (2 * d), (int) (10 * d), (int) (4 * d));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onBackPressed(); } });
        r.addView(back);
        TextView n = text(14, INK);
        n.setTypeface(Fonts.name(this));
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setText(name.toUpperCase(Locale.US));
        r.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!group() && address != null) {
            TextView call = text(9.5f, FADE);
            call.setText("call ↗");
            call.setPadding((int) (8 * d), (int) (2 * d), 0, (int) (4 * d));
            call.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    boolean can = Phone.canCall(SmsActivity.this);
                    try {
                        startActivity(new Intent(can ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                                android.net.Uri.parse("tel:" + android.net.Uri.encode(address))));
                    } catch (Exception ignored) {}
                }
            });
            r.addView(call);
        }
        box.addView(r);
        box.addView(rule());
        box.setVisibility(View.GONE);
        return box;
    }

    private boolean chat() { return thread >= 0 || address != null; }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        for (String u : new String[]{"content://mms-sms/", "content://sms/", "content://mms/"})   // texts, groups, pictures
            try { getContentResolver().registerContentObserver(Uri.parse(u), true, changed); } catch (Exception ignored) {}
    }

    private android.content.SharedPreferences drafts() {
        return getSharedPreferences("sms_drafts", MODE_PRIVATE);
    }

    private String draftKey() {
        if (group()) return "";                              // no drafts for groups: they're answered in the phone's app
        return address == null ? "" : address.replaceAll("[^0-9+]", "");
    }

    private boolean group() { return people.size() > 1; }

    @Override
    protected void onPause() {
        super.onPause();
        if (input != null && !draftKey().isEmpty()) {      // what you typed and didn't send stays, as a draft
            String t = input.getText().toString();
            if (t.trim().isEmpty()) drafts().edit().remove(draftKey()).apply();
            else drafts().edit().putString(draftKey(), t).apply();
        }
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
        top.removeAllViews();
        top.addView(topRow("← BACK"));
        top.addView(masthead("Messages"));
        top.addView(rule());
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
        top.removeAllViews();
        top.addView(topRow("← BACK"));
        top.addView(masthead("Messages"));
        List<Sms.Thread> ts = Sms.threads(this, 60);
        int unreadCount = 0;
        for (Sms.Thread t : ts) if (t.unread > 0) unreadCount++;
        top.addView(printed(ts.size() + " CONVERSATIONS" + (unreadCount > 0 ? "   ·   " + unreadCount + " UNREAD" : "")));
        top.addView(rule());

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
            boolean unread = t.unread > 0;
            TextView who = text(12.5f, unread ? red : INK);
            if (unread) who.setTypeface(Fonts.monoBold(this));
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            who.setText((unread ? "● " : "") + t.name + (t.unread > 1 ? "  (" + t.unread + ")" : ""));
            TextView when = text(9.5f, unread ? red : FADE);
            when.setText(when(t.date));
            box.addView(leaderRow(who, when));
            String dr = t.address == null || t.group ? "" : drafts().getString(t.address.replaceAll("[^0-9+]", ""), "");
            TextView snip = text(11, unread ? red : FADE);
            snip.setMaxLines(2);
            snip.setEllipsize(TextUtils.TruncateAt.END);
            snip.setText((t.lastMine ? "you: " : "") + (t.snippet == null ? "" : t.snippet.replace('\n', ' ')));
            snip.setPadding(0, (int) (2 * d), 0, 0);
            box.addView(snip);
            if (!dr.isEmpty()) {                              // a draft you haven't sent, in blue
                TextView dt = text(11, blue);
                dt.setMaxLines(1);
                dt.setEllipsize(TextUtils.TruncateAt.END);
                dt.setText("✎ draft: " + dr.replace('\n', ' '));
                dt.setPadding(0, (int) (2 * d), 0, 0);
                box.addView(dt);
            }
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
        Contrast.watch(dlg.getWindow());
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
        Sms.markSeen(this, thread);                             // new ones show red this once, then they're read
        boolean grew = shown >= 0 && msgs.size() != shown;
        body.removeAllViews();
        top.removeAllViews();
        top.addView(topRow("← MESSAGES"));
        String name = group() ? Sms.groupName(this, people) : Sms.name(this, address);
        top.addView(header(name, msgs.size()));
        top.addView(rule());
        top.addView(slim(name), 0);                             // while typing: just this line
        fold();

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
            }
            body.addView(block(m, group() ? Sms.name(this, m.from) : name));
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

    /** Theirs on the left under their name; yours on the right under "time · YOU". All in bold. */
    private View block(Sms.Msg m, String name) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(m.mine ? Gravity.END : Gravity.START);
        box.setPadding(m.mine ? (int) (44 * d) : 0, (int) (8 * d), m.mine ? 0 : (int) (44 * d), (int) (8 * d));
        String stamp = m.failed ? "NOT SENT" : m.pending ? "SENDING…" : time(m.date);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(9.5f, m.unread ? red : FADE);
        t.setTypeface(Fonts.monoBold(this));
        if (m.failed) t.setTextColor(INK);
        if (m.mine) {
            t.setText(stamp + "  ·  YOU");
            top.addView(t);
        } else {
            TextView who = text(9.5f, m.unread ? red : INK);
            who.setTypeface(Fonts.name(this));
            who.setSingleLine(true);
            who.setEllipsize(TextUtils.TruncateAt.END);
            who.setMaxWidth((int) (180 * d));
            String first = name.equals(address) || name.indexOf(' ') < 0 ? name : name.substring(0, name.indexOf(' '));
            who.setText(first.toUpperCase(Locale.US));                // the first name is enough here
            top.addView(who);
            t.setText("  ·  " + stamp);
            t.setSingleLine(true);
            top.addView(t);
        }
        box.addView(top);
        TextView msg = text(13.5f, m.unread ? red : INK);     // new to you: red
        msg.setTypeface(Fonts.monoBold(this));
        msg.setLineSpacing(0, 1.15f);
        msg.setGravity(m.mine ? Gravity.END : Gravity.START);
        msg.setText(m.body);
        msg.setPadding(0, (int) (3 * d), 0, 0);
        if (m.body != null && !m.body.isEmpty()) box.addView(msg);
        for (long part : m.pictures) box.addView(photo(part, m.mine));
        return box;
    }

    private static final android.util.LruCache<Long, android.graphics.Bitmap> PICS = new android.util.LruCache<>(24);
    private static final java.util.concurrent.ExecutorService WORK = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** A picture someone sent, printed like the roll; OK opens it as it really is. */
    private View photo(final long part, boolean mine) {
        final android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_START);
        final int w = (int) (200 * d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (6 * d);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        iv.setLayoutParams(lp);
        iv.setMinimumHeight((int) (60 * d));
        GradientDrawable frame = new GradientDrawable();
        frame.setStroke(Math.max(1, (int) d), INK);
        iv.setForeground(frame);
        android.graphics.Bitmap cached = PICS.get(part);
        if (cached != null) iv.setImageBitmap(cached);
        else {
            final boolean colour = Sections.on(this, "rollcolour");
            WORK.execute(new Runnable() {
                public void run() {
                    android.graphics.Bitmap src = Sms.picture(SmsActivity.this, part, 480);
                    if (src == null) return;
                    int cells = Math.max(40, w / 3);
                    final android.graphics.Bitmap b = colour ? Roll.autochrome(src, cells, 3) : NowPlaying.print(src, null, cells, 3, 0.6f, 0.9f);
                    PICS.put(part, b);
                    h.post(new Runnable() { public void run() { iv.setImageBitmap(b); Anim.printIn(iv); } });
                }
            });
        }
        iv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showPicture(part); } });
        return dpad(iv);
    }

    private void showPicture(final long part) {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        Contrast.watch(dlg.getWindow());
        final android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setBackgroundColor(PAPER);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        iv.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { dlg.dismiss(); } });
        dlg.setContentView(iv);
        dlg.show();
        WORK.execute(new Runnable() {
            public void run() {
                final android.graphics.Bitmap b = Sms.picture(SmsActivity.this, part, 1600);
                h.post(new Runnable() { public void run() { if (b != null) iv.setImageBitmap(b); } });
            }
        });
    }

    /** ← BACK on the left, the phone's own texting app on the right. */
    private View topRow(String backText) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(back(backText), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView real = text(9.5f, FADE);
        real.setLetterSpacing(0.1f);
        real.setText("open in " + realLabel() + " ↗");
        real.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        real.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { openReal(); } });
        r.addView(dpad(real), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    private String realPkg() {
        try { return Telephony.Sms.getDefaultSmsPackage(this); } catch (Exception e) { return null; }
    }

    private String realLabel() {
        String pkg = realPkg();
        try {
            if (pkg != null) return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception ignored) {}
        return "texts app";
    }

    /** The phone's own texting app: this conversation if we're in one, else its list. */
    private void openReal() {
        String pkg = realPkg();
        Intent i = null;
        if (chat() && address != null) {
            i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + TextUtils.join(";", group() ? people : java.util.Collections.singletonList(address))));
            if (pkg != null) i.setPackage(pkg);
        } else if (pkg != null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        try {
            if (i != null) { startActivity(i); return; }
        } catch (Exception ignored) {}
        try {
            Intent any = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
            if (any != null) startActivity(any);
            else Toast.makeText(this, "No texting app found", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "No texting app found", Toast.LENGTH_LONG).show();
        }
    }

    /** Groups are read here and answered in the phone's own app. */
    private View groupBar() {
        TextView t = text(12, INK);
        t.setTypeface(Fonts.monoBold(this));
        t.setGravity(Gravity.CENTER);
        t.setText("reply to the group in " + realLabel() + " ↗");
        int p = (int) (20 * d);
        t.setPadding(p, (int) (14 * d), p, (int) (14 * d));
        t.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { openReal(); } });
        return dpad(t);
    }

    private static final java.util.Map<String, android.graphics.Bitmap> PRINTS = new java.util.HashMap<>();

    /** Their photo (printed like the roll) or a dashed box with their initial, then the name and number. */
    private View header(String name, int count) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (4 * d), 0, 0);
        int side = (int) (64 * d);                            // compact: it stays on screen while you scroll
        View pic = picture(name, side);
        row.addView(pic, new LinearLayout.LayoutParams(side, side));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = (int) (14 * d);
        row.addView(col, cp);

        TextView title = text(26, INK);
        title.setTypeface(Fonts.name(this));
        title.setText(name.toUpperCase(Locale.US));
        int room = getResources().getDisplayMetrics().widthPixels - (int) ((40 + 64 + 14) * d);
        fitName(title, room);
        col.addView(title);

        boolean known = !name.equals(address);
        TextView num = text(9.5f, FADE);
        num.setText((group() ? people.size() + " PEOPLE   ·   " : known ? address + "   ·   " : "") + count + (count == 1 ? " TEXT" : " TEXTS")
                + (count >= 150 ? " (LATEST)" : ""));
        num.setPadding(0, (int) (4 * d), 0, 0);
        col.addView(num);
        TextView call = text(9.5f, FADE);
        call.setLetterSpacing(0.1f);
        call.setText("call ↗");
        call.setPadding(0, (int) (2 * d), (int) (6 * d), (int) (2 * d));
        call.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (address == null) return;
                boolean can = Phone.canCall(SmsActivity.this);
                try {
                    startActivity(new Intent(can ? Intent.ACTION_CALL : Intent.ACTION_DIAL,
                            android.net.Uri.parse("tel:" + android.net.Uri.encode(address))));
                } catch (Exception ignored) {}
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (!group()) col.addView(dpad(call), lp);
        return row;
    }

    /** As big as fits: 26sp for short names, down to 13sp on two lines for long ones. */
    private void fitName(TextView t, int room) {
        android.text.TextPaint tp = new android.text.TextPaint(t.getPaint());
        CharSequence s = t.getText();
        float sp = 26;
        for (; sp > 13; sp -= 1) {
            tp.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
            android.text.StaticLayout l = new android.text.StaticLayout(s, tp, Math.max(1, room),
                    android.text.Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
            boolean wordSplit = false;                         // don't break inside a word if a smaller size avoids it
            for (int i = 0; i < l.getLineCount() - 1; i++) {
                int e = l.getLineEnd(i);
                if (e > 0 && e < s.length() && !Character.isWhitespace(s.charAt(e - 1)) && s.charAt(e - 1) != '-') wordSplit = true;
            }
            if ((l.getLineCount() == 1 && sp >= 18) || (l.getLineCount() <= 2 && !wordSplit && sp < 18)) break;
        }
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setLineSpacing(0, 1.05f);
    }

    private View picture(String name, int side) {
        android.graphics.Bitmap b = group() ? null : PRINTS.get(address);
        if (!group() && b == null && !PRINTS.containsKey(address)) {
            android.graphics.Bitmap src = Sms.photo(this, address);
            if (src != null) {
                int sq = Math.min(src.getWidth(), src.getHeight());   // the middle square
                src = android.graphics.Bitmap.createBitmap(src, (src.getWidth() - sq) / 2, (src.getHeight() - sq) / 2, sq, sq);
                int cells = Math.max(24, Math.min(64, side / 3));
                b = Sections.on(this, "rollcolour") ? Roll.autochrome(src, cells, 3)
                        : NowPlaying.print(src, null, cells, 3, 0.6f, 0.9f);
            }
            PRINTS.put(address, b);
        }
        if (b != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(b);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
            GradientDrawable frame = new GradientDrawable();
            frame.setStroke(Math.max(1, (int) d), INK);
            iv.setForeground(frame);
            return iv;
        }
        TextView t = text(30, INK);                          // no photo: their initial in a dashed box
        t.setTypeface(Fonts.name(this));
        t.setGravity(Gravity.CENTER);
        String n = name.replaceAll("[^\\p{L}\\p{N}]", "");
        t.setText(group() ? String.valueOf(people.size()) : n.isEmpty() ? "#" : n.substring(0, 1).toUpperCase(Locale.US));
        GradientDrawable box = new GradientDrawable();
        box.setStroke((int) (1.6f * d), INK, 4 * d, 3 * d);
        t.setBackground(box);
        return t;
    }

    /** A line to type on and a [ send ] box. */
    private View replyBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PAPER);
        int p = (int) (20 * d);
        bar.setPadding(p, (int) (8 * d), p, (int) (12 * d));
        input = new EditText(this) {
            @Override protected void onSelectionChanged(int a, int b) {   // the cursor moved: the echo follows it
                super.onSelectionChanged(a, b);
                if (input != null) showEcho(getText().toString());
            }
        };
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
        // The keyboard types into this, but it isn't seen: the blue lines above show what you write, so it's in one place.
        input.setBackground(null);
        input.setAlpha(0f);
        input.setCursorVisible(false);
        input.setPadding(0, 0, 0, 0);
        bar.addView(input, new LinearLayout.LayoutParams(0, 1, 1f));
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { showEcho(s.toString()); }
        });
        input.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean has) { showEcho(input.getText().toString()); }
        });
        final TextView quick = button("quick");                 // "On my way" and the like: one pick, then send
        bar.addView(quick, new LinearLayout.LayoutParams((int) (70 * d), (int) (40 * d)));
        TextView write = button("write");                      // the way in: OK here (or tap) brings the keyboard up
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams((int) (70 * d), (int) (40 * d));
        wp.leftMargin = (int) (8 * d);
        bar.addView(write, wp);
        write.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openKeyboard(input.getSelectionEnd() < 0 ? input.length() : input.getSelectionEnd()); }
        });
        final TextView send = button("send");
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams((int) (70 * d), (int) (40 * d));
        sp.leftMargin = (int) (8 * d);
        bar.addView(send, sp);
        send.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { sendIt(); } });
        quick.setOnClickListener(v -> QuickReplies.pick(this, t -> {
            input.setText(t);
            input.setSelection(t.length());
            showEcho(t);
            send.requestFocus();                                    // OK now sends it
        }));
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                if (a == EditorInfo.IME_ACTION_SEND) { sendIt(); return true; }
                return false;
            }
        });
        return bar;
    }

    /** A boxed word that turns black when it's picked: [ write ] and [ send ]. */
    private TextView button(String label) {
        TextView send = text(12, INK);
        send.setTypeface(Fonts.monoBold(this));
        send.setGravity(Gravity.CENTER);
        send.setText(label);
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
        return send;
    }

    /** Puts the cursor at [at] and brings the keyboard up. Asked again a moment later: right after focus moves the
     *  keyboard isn't listening yet, and the box it types into is out of sight, so it won't come up on its own. */
    private void openKeyboard(int at) {
        if (input == null) return;
        final int len = input.length();
        input.setFocusableInTouchMode(true);
        input.requestFocus();
        input.setSelection(Math.max(0, Math.min(len, at)));
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        final android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        Runnable show = new Runnable() {
            public void run() {
                if (!input.hasFocus()) input.requestFocus();
                if (android.os.Build.VERSION.SDK_INT >= 30 && input.getWindowInsetsController() != null)
                    input.getWindowInsetsController().show(android.view.WindowInsets.Type.ime());
                if (im != null) im.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        };
        input.post(show);
        input.postDelayed(show, 150);
        showEcho(input.getText().toString());
    }

    private void showEcho(String txt) {
        if (echo == null) return;
        echo.setVisibility(View.VISIBLE);
        if (txt.isEmpty()) {                                   // nothing yet: where to tap
            echoCursor = 0;
            echo.setTextColor(LINE);
            echo.setTypeface(Fonts.mono(this));
            echo.setGravity(Gravity.END);
            echo.setText((input != null && input.hasFocus() ? "▌ " : "") + "tap here to write…");
            echo.scrollTo(0, 0);
            return;
        }
        echo.setTextColor(blue);
        echo.setTypeface(Fonts.monoBold(this));
        echo.setGravity(Gravity.END);                         // where it will print: on your side
        int at = input == null ? txt.length() : Math.max(0, Math.min(txt.length(), input.getSelectionEnd()));
        echoCursor = at;
        echo.setText(txt.substring(0, at) + "▌" + txt.substring(at));     // the cursor, where it really is
        final int cursor = at;
        echo.post(new Runnable() {                            // and the lines around it in view, not the first ones
            public void run() {
                android.text.Layout l = echo.getLayout();
                if (l == null) return;
                int line = l.getLineForOffset(Math.min(cursor, echo.getText().length()));
                int shown = echo.getHeight() - echo.getPaddingTop() - echo.getPaddingBottom();
                int y = l.getLineBottom(line) - shown;
                echo.scrollTo(0, Math.max(0, y));
            }
        });
    }

    private void sendIt() {
        String txt = input.getText().toString().trim();
        if (txt.isEmpty() || address == null) return;
        if (!Sms.allowed(this)) { requestPermissions(Sms.PERMS, ASK); return; }
        try {
            Sms.send(this, address, txt);
            input.setText("");
            drafts().edit().remove(draftKey()).apply();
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

    /** The heavy line under a heading, printed in dashes. */
    private View rule() {
        Dash v = new Dash(this, d, INK, 2.2f, 7, 4);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (4 * d));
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
        Dash(Context c, float d) { this(c, d, LINE, 1, 4, 4); }
        Dash(Context c, float d, int colour, float width, float on, float off) {
            super(c);
            paint.setColor(colour);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, width * d));
            paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{on * d, off * d}, 0));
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
