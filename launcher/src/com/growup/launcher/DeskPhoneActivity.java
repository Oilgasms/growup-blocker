package com.growup.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The phone, as a 1990s desk set: SPEED DIAL (eight memories), DIAL (a keypad and a little LCD),
 * and CALLER ID (every call, or just the missed ones). It is also the dialer Android opens for tel: links
 * once you make it the phone app. Calls themselves are on InCallActivity.
 */
public class DeskPhoneActivity extends Activity {
    static final int INK = DeskPhone.INK, PAPER = DeskPhone.PAPER;
    private static final int ASK_PERMS = 41, ASK_ROLE = 42;
    private static final int MAIN = 0, DIAL = 1, LOG = 2;

    private final Handler h = new Handler(Looper.getMainLooper());
    private ScrollView scroll;
    private LinearLayout body;
    private float d;
    private int screen = MAIN;
    private boolean asked;                                   // the permission prompt, once per visit

    // DIAL
    private final StringBuilder typed = new StringBuilder();
    private TextView numView, countView, matchView;
    private String matchNumber;
    // LOG
    private int tab;                                         // 0 all, 1 missed, 2 in, 3 out
    private List<DeskPhone.Entry> log = new ArrayList<>();
    private int picked;
    private TextView[] lcdTop, lcdBottom;
    private TextView lcdName, lcdNumber;
    private boolean heldDigit;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);
        d = DeskPhone.dp(this);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (20 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        fromIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        fromIntent(i);
        render();
    }

    /** tel:… from a link, or "show missed calls": go to the right screen. */
    private void fromIntent(Intent i) {
        if (i == null) return;
        Uri u = i.getData();
        if (u != null && "tel".equals(u.getScheme())) {
            typed.setLength(0);
            typed.append(u.getSchemeSpecificPart().replaceAll("[^0-9+*#]", ""));
            screen = DIAL;
        } else if (Intent.ACTION_DIAL.equals(i.getAction())) screen = DIAL;
        else if ("missed".equals(i.getStringExtra("show"))) { screen = LOG; tab = 1; picked = 0; }
        else screen = MAIN;                                  // from the home screen: always speed dial
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!asked && (!Phone.allowed(this) || !Phone.canCall(this) || !canReadPhone())) {
            asked = true;
            String[] all = java.util.Arrays.copyOf(Phone.PERMS, Phone.PERMS.length + 1);
            all[all.length - 1] = android.Manifest.permission.READ_PHONE_STATE;   // for the message-waiting lamp
            requestPermissions(all, ASK_PERMS);
        }
        watchLamp(true);
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (screen == LOG) DeskPhone.sawLog(this);
        h.removeCallbacksAndMessages(null);
        watchLamp(false);
    }

    // ---------------------------------------------------------------- MESSAGE WAITING
    private boolean canReadPhone() {
        return checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** Carriers that send only the bare "message waiting" signal: watched while this screen is up. */
    @SuppressWarnings("deprecation")
    private final android.telephony.PhoneStateListener mwi = new android.telephony.PhoneStateListener() {
        @Override public void onMessageWaitingIndicatorChanged(boolean on) {
            int now = Voicemail.waiting(DeskPhoneActivity.this);
            if (on == (now != 0)) return;
            Voicemail.set(DeskPhoneActivity.this, on ? -1 : 0);
            if (screen == MAIN) render();
        }
    };

    @SuppressWarnings("deprecation")
    private void watchLamp(boolean on) {
        if (!canReadPhone()) return;
        try {
            android.telephony.TelephonyManager t = (android.telephony.TelephonyManager) getSystemService(TELEPHONY_SERVICE);
            t.listen(mwi, on ? android.telephony.PhoneStateListener.LISTEN_MESSAGE_WAITING_INDICATOR : android.telephony.PhoneStateListener.LISTEN_NONE);
        } catch (Exception ignored) {}
    }

    /** [lamp] MESSAGE WAITING / 2 VOICEMAILS · SINCE 10:02 AM · OK TO PLAY: a key, OK dials the voicemail box. */
    private View lampKey() {
        int n = Voicemail.waiting(this);
        boolean on = n != 0;
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.HORIZONTAL);
        k.setGravity(Gravity.CENTER_VERTICAL);
        k.setBackground(DeskPhone.keycap(this, false, false));
        k.setPadding((int) (10 * d), 0, (int) (10 * d), (int) (4 * d));
        k.setFocusable(true);
        k.setClickable(true);
        Voicemail.Lamp lamp = new Voicemail.Lamp(this);
        lamp.set(on);
        k.addView(lamp, new LinearLayout.LayoutParams((int) (34 * d), (int) (34 * d)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding((int) (12 * d), 0, 0, 0);
        TextView big = new TextView(this);
        big.setTypeface(Fonts.monoBold(this));
        big.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(on ? 19 : 16));
        big.setLetterSpacing(0.1f);
        big.setText(on ? "MESSAGE WAITING" : "VOICEMAIL");
        big.setTextColor(DeskPhone.capText(false));
        big.setIncludeFontPadding(false);
        big.setDuplicateParentStateEnabled(true);
        TextView sub = new TextView(this);
        sub.setTypeface(Fonts.monoBold(this));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(11));
        sub.setLetterSpacing(0.12f);
        String count = n > 0 ? n + (n == 1 ? " VOICEMAIL" : " VOICEMAILS") : "VOICEMAIL";
        long at = Voicemail.since(this);
        sub.setText(on ? count + (at > 0 ? " · SINCE " + when(at) : "") + " · OK TO PLAY" : "NO NEW MESSAGES · OK TO CALL THE BOX");
        sub.setTextColor(DeskPhone.capText(false));
        sub.setDuplicateParentStateEnabled(true);
        words.addView(big);
        words.addView(sub);
        k.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        k.setOnClickListener(v -> Voicemail.call(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (58 * d));
        lp.topMargin = (int) (12 * d);
        k.setLayoutParams(lp);
        return k;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) { render(); }

    @Override
    protected void onActivityResult(int code, int res, Intent i) { render(); }

    @Override
    public void onBackPressed() {
        if (screen != MAIN) {
            if (screen == LOG) DeskPhone.sawLog(this);
            screen = MAIN;
            render();
        } else super.onBackPressed();
    }

    private void go(int s) {
        if (screen == LOG && s != LOG) DeskPhone.sawLog(this);
        screen = s;
        render();
        scroll.scrollTo(0, 0);
    }

    private void render() {
        body.removeAllViews();
        h.removeCallbacksAndMessages(null);
        if (screen == DIAL) dial();
        else if (screen == LOG) callerId();
        else main();
    }

    // ================================================================ SPEED DIAL
    private void main() {
        List<DeskPhone.Entry> l = DeskPhone.log(this, 60);
        int fresh = DeskPhone.fresh(l);
        DeskPhone.plate(this, body, "PHONESMART · TEL-90", "LINE 1 ●");

        LinearLayout lcd = DeskPhone.lcd(this);
        final TextView[] top = DeskPhone.lcdRow(this, lcd, 20);
        final TextView clock = DeskPhone.lcdText(this, 52);
        lcd.addView(clock);
        TextView last = DeskPhone.lcdText(this, 20);
        lcd.addView(last);
        Runnable tick = new Runnable() {
            public void run() {
                Calendar c = Calendar.getInstance();
                top[0].setText(new SimpleDateFormat("EEE MM-dd", Locale.US).format(c.getTime()).toUpperCase(Locale.US));
                clock.setText(new SimpleDateFormat("h:mm a", Locale.US).format(c.getTime()));
                h.postDelayed(this, 60000 - System.currentTimeMillis() % 60000 + 50);
            }
        };
        tick.run();
        top[1].setText(fresh > 0 ? fresh + " NEW" : "");
        DeskPhone.inverse(top[1], fresh > 0);
        if (!l.isEmpty()) {
            DeskPhone.Entry e = l.get(0);
            last.setText("▸ LAST: " + DeskPhone.who(this, e).toUpperCase(Locale.US) + " · " + when(e.time));
        } else last.setText(Phone.allowed(this) ? "▸ NO CALLS YET" : "▸ ALLOW CALLS & CONTACTS");
        body.addView(lcd);

        body.addView(DeskPhone.label(this, "SPEED DIAL"));
        DeskPhone.Memory[] mem = DeskPhone.memories(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        View first = null;
        for (int i = 0; i < mem.length; i++) {
            if (i % 2 == 0) row = DeskPhone.gridRow(this, grid, 10);
            View k = memoryKey(i + 1, mem[i]);
            DeskPhone.cell(row, k, 62, 10);
            if (first == null) first = k;
        }
        body.addView(grid);
        body.addView(lampKey());

        if (fresh > 0) {
            TextView lamp = DeskPhone.hint(this, "✕ " + fresh + " MISSED · " + DeskPhone.who(this, firstMissed(l)).toUpperCase(Locale.US)
                    + " · OPEN CALLER ID");
            lamp.setGravity(Gravity.START);
            body.addView(lamp);
        }
        body.addView(DeskPhone.hint(this, "▲▼◀▶ PICK · OK CALLS · HOLD OK FOR MORE"));

        LinearLayout keys = DeskPhone.gridRow(this, body, 8);
        final String redial = DeskPhone.prefs(this).getString("redial", null);
        String rName = redial == null ? "—" : nameFor(redial);
        TextView r = DeskPhone.key(this, two("REDIAL", rName), 17, false);
        r.setOnClickListener(v -> { if (redial != null) DeskPhone.call(this, redial); });
        DeskPhone.cell(keys, r, 58, 8);
        TextView cid = DeskPhone.key(this, two("CALLER ID", fresh > 0 ? fresh + " MISSED" : "LOG"), 17, false);
        cid.setOnClickListener(v -> { tab = fresh > 0 ? 1 : 0; picked = 0; go(LOG); });
        DeskPhone.cell(keys, cid, 58, 8);
        TextView dl = DeskPhone.key(this, "DIAL ▸", 20, true);
        dl.setOnClickListener(v -> { typed.setLength(0); go(DIAL); });
        DeskPhone.cell(keys, dl, 58, 8);

        if (!DeskPhone.isPhoneApp(this)) {
            TextView make = DeskPhone.key(this, "MAKE THIS THE PHONE APP ▸", 15, false);
            make.setOnClickListener(v -> DeskPhone.askToBePhoneApp(this, ASK_ROLE));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (48 * d));
            lp.topMargin = (int) (14 * d);
            body.addView(make, lp);
            body.addView(DeskPhone.hint(this, "THEN CALLS RING ON THIS SCREEN, WITH THE KEYGUARD"));
        }
        if (getCurrentFocus() == null && first != null) first.requestFocus();
    }

    private static DeskPhone.Entry firstMissed(List<DeskPhone.Entry> l) {
        for (DeskPhone.Entry e : l) if (e.fresh) return e;
        return l.get(0);
    }

    /** "M1 | MOM / MOBILE": a small box tag, then the name big and the label small. */
    private View memoryKey(final int slot, final DeskPhone.Memory m) {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.HORIZONTAL);
        k.setGravity(Gravity.CENTER_VERTICAL);
        k.setBackground(DeskPhone.keycap(this, false, false));
        k.setPadding((int) (8 * d), 0, (int) (8 * d), (int) (4 * d));
        k.setFocusable(true);
        k.setClickable(true);
        TextView tag = new TextView(this);
        tag.setTypeface(Fonts.monoBold(this));
        tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(13));
        tag.setText("M" + slot);
        tag.setGravity(Gravity.CENTER);
        tag.setTextColor(DeskPhone.capText(false));
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setStroke((int) (1.5f * d), INK);
        tag.setBackground(box);
        tag.setDuplicateParentStateEnabled(true);
        k.addView(tag, new LinearLayout.LayoutParams((int) (30 * d), (int) (24 * d)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding((int) (8 * d), 0, 0, 0);
        TextView name = new TextView(this);
        name.setTypeface(Fonts.monoBold(this));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(m.empty() ? 14 : 20));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setText(m.empty() ? "— EMPTY —" : m.name.toUpperCase(Locale.US));
        name.setTextColor(DeskPhone.capText(false));
        name.setIncludeFontPadding(false);
        name.setDuplicateParentStateEnabled(true);
        TextView sub = new TextView(this);
        sub.setTypeface(Fonts.monoBold(this));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(11));
        sub.setLetterSpacing(0.15f);
        sub.setText(m.empty() ? "HOLD OK TO SET" : (m.label == null || m.label.isEmpty() ? DeskPhone.pretty(m.number) : m.label).toUpperCase(Locale.US));
        sub.setTextColor(DeskPhone.capText(false));
        sub.setDuplicateParentStateEnabled(true);
        words.addView(name);
        words.addView(sub);
        k.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        k.setOnClickListener(v -> { if (m.empty()) setMemory(slot); else DeskPhone.call(this, m.number); });
        k.setOnLongClickListener(v -> { memoryMenu(slot, m); return true; });
        // keep the box round "M1" in step with the key's colour
        k.setOnFocusChangeListener((v, has) -> box.setStroke((int) (1.5f * d), has ? PAPER : INK));
        return k;
    }

    private void memoryMenu(final int slot, final DeskPhone.Memory m) {
        if (m.empty()) { setMemory(slot); return; }
        String[] items = {"call " + m.name, "text " + m.name, "change M" + slot, "clear M" + slot};
        new AlertDialog.Builder(this).setTitle("M" + slot + " · " + m.name).setItems(items, (dl, w) -> {
            if (w == 0) DeskPhone.call(this, m.number);
            else if (w == 1) DeskPhone.text(this, m.number);
            else if (w == 2) setMemory(slot);
            else { DeskPhone.setMemory(this, slot, null, null, null); render(); }
        }).show();
    }

    /** Type a name or number; pick the person. */
    private void setMemory(final int slot) {
        final android.app.Dialog dlg = new android.app.Dialog(this);
        Contrast.watch(dlg.getWindow());
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(PAPER);
        col.setPadding((int) (20 * d), (int) (16 * d), (int) (20 * d), (int) (16 * d));
        col.addView(DeskPhone.label(this, "M" + slot + " · WHO"));
        final EditText to = new EditText(this);
        to.setTypeface(Fonts.mono(this));
        to.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(16));
        to.setSingleLine(true);
        to.setHint("a name or a number");
        col.addView(to);
        final LinearLayout hits = new LinearLayout(this);
        hits.setOrientation(LinearLayout.VERTICAL);
        col.addView(hits);
        to.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                hits.removeAllViews();
                String q = s.toString().trim();
                for (final String[] p : Sms.search(DeskPhoneActivity.this, q, 5)) hits.addView(pickRow(p[0], p[1], dlg, slot));
                if (DeskPhone.digits(q).length() >= 3 && q.matches("[0-9 +()\\-]+")) hits.addView(pickRow(DeskPhone.pretty(DeskPhone.digits(q)), q, dlg, slot));
            }
        });
        dlg.setContentView(col);
        dlg.show();
        to.requestFocus();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    private View pickRow(final String name, final String number, final android.app.Dialog dlg, final int slot) {
        TextView t = DeskPhone.key(this, two(name.toUpperCase(Locale.US), DeskPhone.pretty(DeskPhone.digits(number))), 16, false);
        t.setOnClickListener(v -> {
            DeskPhone.setMemory(this, slot, name, number, "");
            dlg.dismiss();
            render();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (54 * d));
        lp.topMargin = (int) (8 * d);
        t.setLayoutParams(lp);
        return t;
    }

    // ================================================================ DIAL
    private void dial() {
        back("DIAL");
        LinearLayout lcd = DeskPhone.lcd(this);
        TextView[] top = DeskPhone.lcdRow(this, lcd, 20);
        top[0].setText("NUMBER");
        countView = top[1];
        numView = DeskPhone.lcdText(this, 46);
        numView.setEllipsize(android.text.TextUtils.TruncateAt.START);
        lcd.addView(numView);
        matchView = DeskPhone.lcdText(this, 20);
        lcd.addView(matchView);
        body.addView(lcd);
        matchView.setOnClickListener(v -> { if (matchNumber != null) DeskPhone.call(this, matchNumber); });

        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setPadding(0, (int) (14 * d), 0, 0);
        String[][] k = {{"1", ""}, {"2", "ABC"}, {"3", "DEF"}, {"4", "GHI"}, {"5", "JKL"}, {"6", "MNO"}, {"7", "PQRS"}, {"8", "TUV"},
                {"9", "WXYZ"}, {"✱", ""}, {"0", "+"}, {"#", ""}};
        LinearLayout row = null;
        View five = null;
        for (int i = 0; i < k.length; i++) {
            if (i % 3 == 0) row = DeskPhone.gridRow(this, pad, 10);
            final String digit = k[i][0].equals("✱") ? "*" : k[i][0];
            TextView key = DeskPhone.key(this, digitLabel(k[i][0], k[i][1]), 30, false);
            key.setOnClickListener(v -> press(digit));
            if (digit.equals("0")) key.setOnLongClickListener(v -> { press("+"); return true; });
            DeskPhone.cell(row, key, 60, 10);
            if (digit.equals("5")) five = key;
        }
        body.addView(pad);
        LinearLayout end = DeskPhone.gridRow(this, body, 12);
        TextView erase = DeskPhone.key(this, "⌫ ERASE", 18, false);
        erase.setOnClickListener(v -> { if (typed.length() > 0) typed.setLength(typed.length() - 1); showTyped(); });
        erase.setOnLongClickListener(v -> { typed.setLength(0); showTyped(); return true; });
        DeskPhone.cell(end, erase, 58, 10);
        TextView call = DeskPhone.key(this, "CALL", 24, true);
        call.setOnClickListener(v -> callTyped());
        DeskPhone.cell(end, call, 58, 10);
        ((LinearLayout.LayoutParams) call.getLayoutParams()).weight = 2;
        body.addView(DeskPhone.hint(this, "KEYS TYPE · HOLD 0 FOR + · HOLD ERASE TO CLEAR"));
        showTyped();
        if (five != null) five.requestFocus();
    }

    private CharSequence digitLabel(String digit, String letters) {
        SpannableStringBuilder b = new SpannableStringBuilder(digit);
        if (!letters.isEmpty()) {
            int s = b.length();
            b.append("\n").append(letters);
            b.setSpan(new AbsoluteSizeSpan((int) DeskPhone.type(11), true), s, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return b;
    }

    private void press(String digit) {
        if (typed.length() >= 24) return;
        typed.append(digit);
        showTyped();
    }

    private void callTyped() {
        if (typed.length() == 0) {                                     // CALL on an empty line: the last number again
            String r = DeskPhone.prefs(this).getString("redial", null);
            if (r != null) { typed.append(r); showTyped(); }
            return;
        }
        DeskPhone.call(this, typed.toString());
    }

    private void showTyped() {
        String n = typed.toString();
        numView.setText(n.isEmpty() ? "_" : DeskPhone.pretty(n));
        int digits = DeskPhone.digits(n).length();
        countView.setText(digits == 0 ? "" : digits + (digits == 1 ? " DIGIT" : " DIGITS"));
        matchNumber = null;
        matchView.setText(" ");
        matchView.setFocusable(false);
        if (digits >= 3) {
            List<String[]> hits = Sms.search(this, DeskPhone.digits(n), 1);
            if (!hits.isEmpty()) {
                matchNumber = hits.get(0)[1];
                matchView.setText("= " + hits.get(0)[0].toUpperCase(Locale.US) + " (CONTACTS)");
            }
        } else if (digits == 0) {
            String r = DeskPhone.prefs(this).getString("redial", null);
            if (r != null) matchView.setText("CALL REDIALS " + nameFor(r).toUpperCase(Locale.US));
        }
    }

    // ================================================================ CALLER ID
    private static final String[] TABS = {"ALL", "✕ MISSED", "↙ IN", "↗ OUT"};

    private void callerId() {
        back("CALLER ID");
        List<DeskPhone.Entry> all = DeskPhone.log(this, 80);
        log = new ArrayList<>();
        int missed = 0;
        for (DeskPhone.Entry e : all) {
            int k = DeskPhone.kind(e.type);
            if (k == 0) missed++;
            if (tab == 0 || (tab == 1 && k == 0) || (tab == 2 && k == 1) || (tab == 3 && k == 2)) log.add(e);
        }
        picked = Math.max(0, Math.min(picked, log.size() - 1));

        LinearLayout lcd = DeskPhone.lcd(this);
        lcdTop = DeskPhone.lcdRow(this, lcd, 20);
        lcdName = DeskPhone.lcdText(this, 40);
        lcd.addView(lcdName);
        lcdNumber = DeskPhone.lcdText(this, 28);
        lcdNumber.setLetterSpacing(0.08f);
        lcd.addView(lcdNumber);
        lcdBottom = DeskPhone.lcdRow(this, lcd, 20);
        body.addView(lcd);

        LinearLayout tabs = DeskPhone.gridRow(this, body, 12);
        for (int i = 0; i < TABS.length; i++) {
            final int t = i;
            String label = TABS[i] + (i == 0 ? " " + all.size() : i == 1 ? " " + missed : "");
            TextView b = DeskPhone.key(this, label, 14, i == tab);
            b.setOnClickListener(v -> { tab = t; picked = 0; render(); });
            DeskPhone.cell(tabs, b, 40, 6);
        }

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, (int) (10 * d), 0, 0);
        View pick = null;
        for (int i = 0; i < log.size(); i++) {
            final int at = i;
            final DeskPhone.Entry e = log.get(i);
            View r = logRow(e);
            r.setOnFocusChangeListener((v, has) -> { if (has) { picked = at; showPicked(); } });
            r.setOnClickListener(v -> DeskPhone.call(this, e.number));
            r.setOnLongClickListener(v -> { DeskPhone.text(this, e.number); return true; });
            list.addView((View) r.getTag());                     // the row with its dotted rule under it
            if (i == picked) pick = r;
        }
        if (log.isEmpty()) {
            TextView none = DeskPhone.hint(this, tab == 1 ? "NO MISSED CALLS" : "NOTHING HERE YET");
            none.setPadding(0, (int) (20 * d), 0, (int) (20 * d));
            list.addView(none);
        }
        body.addView(list);

        LinearLayout keys = DeskPhone.gridRow(this, body, 12);
        TextView back = DeskPhone.key(this, "CALL BACK", 18, true);
        back.setOnClickListener(v -> { if (!log.isEmpty()) DeskPhone.call(this, log.get(picked).number); });
        DeskPhone.cell(keys, back, 50, 10);
        TextView text = DeskPhone.key(this, "TEXT", 18, false);
        text.setOnClickListener(v -> { if (!log.isEmpty()) DeskPhone.text(this, log.get(picked).number); });
        DeskPhone.cell(keys, text, 50, 10);
        body.addView(DeskPhone.hint(this, "◀▶ SWITCH LIST · ▲▼ SCROLL · OK CALLS BACK"));
        showPicked();
        if (pick != null) pick.requestFocus();
    }

    /** ↙ MOM ×2 ........ 12:15 PM */
    private View logRow(DeskPhone.Entry e) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding((int) (8 * d), (int) (8 * d), (int) (8 * d), (int) (8 * d));
        r.setFocusable(true);
        r.setClickable(true);
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, new android.graphics.drawable.ColorDrawable(INK));
        bg.addState(new int[]{android.R.attr.state_pressed}, new android.graphics.drawable.ColorDrawable(INK));
        android.graphics.drawable.GradientDrawable under = new android.graphics.drawable.GradientDrawable();
        under.setColor(PAPER);
        bg.addState(new int[]{}, under);
        r.setBackground(bg);
        android.content.res.ColorStateList ink = new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}}, new int[]{PAPER, PAPER, INK});
        boolean miss = DeskPhone.kind(e.type) == 0;
        TextView a = new TextView(this);
        a.setTypeface(miss ? Fonts.monoBold(this) : Fonts.monoBold(this));   // the key face has no arrows
        a.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(18));
        a.setText(miss ? "✕" : DeskPhone.kind(e.type) == 2 ? "↗" : "↙");
        a.setTextColor(ink);
        a.setDuplicateParentStateEnabled(true);
        r.addView(a, new LinearLayout.LayoutParams((int) (26 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView n = new TextView(this);
        n.setTypeface(miss ? Fonts.monoBold(this) : Fonts.mono(this));
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(miss ? 19 : 14));
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        n.setText(DeskPhone.who(this, e).toUpperCase(Locale.US) + (e.count > 1 ? "  ×" + e.count : "") + (e.fresh ? "  ●" : ""));
        n.setTextColor(ink);
        n.setDuplicateParentStateEnabled(true);
        r.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(this);
        t.setTypeface(Fonts.lcd(this));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(19));
        t.setText(when(e.time));
        t.setTextColor(ink);
        t.setDuplicateParentStateEnabled(true);
        r.addView(t);
        // a dotted line between rows, like a printed log
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(r);
        View dots = new View(this) {
            final android.graphics.Paint p = new android.graphics.Paint();
            @Override protected void onDraw(android.graphics.Canvas c) {
                p.setColor(INK);
                for (float x = 0; x < getWidth(); x += 4 * d) c.drawRect(x, 0, x + 1.2f * d, 1.2f * d, p);
            }
        };
        wrap.addView(dots, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (2 * d)));
        r.setTag(wrap);
        r.setOnKeyListener((v, code, ev) -> {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                tab = (tab + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : TABS.length - 1)) % TABS.length;
                picked = 0;
                render();
                return true;
            }
            return false;
        });
        return r;
    }

    private void showPicked() {
        if (lcdTop == null) return;
        if (log.isEmpty()) {
            lcdTop[0].setText("CALL 00 / 00");
            lcdTop[1].setText("");
            DeskPhone.inverse(lcdTop[1], false);
            lcdName.setText("- - -");
            lcdNumber.setText(" ");
            lcdBottom[0].setText(" ");
            lcdBottom[1].setText(" ");
            return;
        }
        DeskPhone.Entry e = log.get(picked);
        lcdTop[0].setText(String.format(Locale.US, "CALL %02d / %02d", picked + 1, log.size()));
        lcdTop[1].setText(e.fresh ? "NEW" : "");
        DeskPhone.inverse(lcdTop[1], e.fresh);
        lcdName.setText(DeskPhone.who(this, e).toUpperCase(Locale.US));
        lcdNumber.setText(e.number.isEmpty() ? "NO NUMBER" : DeskPhone.pretty(DeskPhone.digits(e.number).isEmpty() ? e.number : e.number.replaceAll("[^0-9+]", "")));
        lcdBottom[0].setText(new SimpleDateFormat("MM-dd h:mma", Locale.US).format(new Date(e.time)).replace("AM", "A").replace("PM", "P"));
        int k = DeskPhone.kind(e.type);
        String how = k == 0 ? "✕ MISSED" : k == 2 ? "↗ OUT" : "↙ IN";
        if (k != 0 && e.dur > 0) how += " " + (e.dur / 60) + ":" + String.format(Locale.US, "%02d", e.dur % 60);
        lcdBottom[1].setText(DeskPhone.arrows(this, how + (e.count > 1 ? " ×" + e.count : "")));
    }

    // ================================================================ shared
    private void back(String title) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, 0, 0, (int) (10 * d));
        TextView b = DeskPhone.key(this, "◀ BACK", 14, false);
        b.setOnClickListener(v -> onBackPressed());
        r.addView(b, new LinearLayout.LayoutParams((int) (84 * d), (int) (38 * d)));
        TextView t = new TextView(this);
        t.setTypeface(Fonts.monoBold(this));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(22));
        t.setLetterSpacing(0.3f);
        t.setTextColor(INK);
        t.setGravity(Gravity.END);
        t.setText(title);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(r);
        b.setFocusable(false);                       // BACK is the key on the side; this one is for touch
    }

    private CharSequence two(String big, String small) {
        SpannableStringBuilder b = new SpannableStringBuilder(big);
        int s = b.length();
        b.append("\n").append(small.toUpperCase(Locale.US));
        b.setSpan(new AbsoluteSizeSpan((int) DeskPhone.type(11), true), s, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new TypefaceSpan("sans-serif-condensed"), s, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    private String nameFor(String number) {
        String n = Sms.name(this, number);
        return n == null || n.equals(number) ? DeskPhone.pretty(DeskPhone.digits(number)) : n;
    }

    static String when(long t) {
        Calendar now = Calendar.getInstance(), c = Calendar.getInstance();
        c.setTimeInMillis(t);
        boolean today = now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR);
        if (today) return new SimpleDateFormat("h:mm a", Locale.US).format(c.getTime());
        if (now.getTimeInMillis() - t < 6 * 86400000L) return new SimpleDateFormat("EEE h a", Locale.US).format(c.getTime()).toUpperCase(Locale.US);
        return new SimpleDateFormat("MMM d", Locale.US).format(c.getTime()).toUpperCase(Locale.US);
    }

    // ================================================================ the hardware keys
    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        String digit = digitOf(code, e);
        if (digit != null) {
            e.startTracking();
            if (e.getRepeatCount() == 0) heldDigit = false;
            return true;
        }
        if (code == KeyEvent.KEYCODE_CALL) {
            if (screen == DIAL) callTyped();
            else { String r = DeskPhone.prefs(this).getString("redial", null); if (r != null) DeskPhone.call(this, r); }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DEL && screen == DIAL) {
            if (typed.length() > 0) typed.setLength(typed.length() - 1);
            showTyped();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyLongPress(int code, KeyEvent e) {
        String digit = digitOf(code, e);
        if (digit == null) return super.onKeyLongPress(code, e);
        heldDigit = true;
        if (screen == DIAL && digit.equals("0")) { press("+"); return true; }
        if (digit.matches("[1-8]")) {                         // hold 1-8: that memory, straight away
            DeskPhone.Memory m = DeskPhone.memories(this)[Integer.parseInt(digit) - 1];
            if (!m.empty()) DeskPhone.call(this, m.number);
        }
        return true;
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        String digit = digitOf(code, e);
        if (digit != null) {
            if (heldDigit) { heldDigit = false; return true; }
            if (screen != DIAL) { typed.setLength(0); screen = DIAL; render(); }
            press(digit);
            return true;
        }
        if (code == KeyEvent.KEYCODE_ESCAPE) { onBackPressed(); return true; }
        return super.onKeyUp(code, e);
    }

    private static String digitOf(int code, KeyEvent e) {
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) return String.valueOf(code - KeyEvent.KEYCODE_0);
        if (code == KeyEvent.KEYCODE_STAR) return "*";
        if (code == KeyEvent.KEYCODE_POUND) return "#";
        return null;
    }
}
