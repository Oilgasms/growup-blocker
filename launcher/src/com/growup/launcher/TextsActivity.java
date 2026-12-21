package com.growup.launcher;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

/**
 * TEXTS ON COMPUTER: turns TextsServer on or off and shows what to type on the computer: the phone's
 * address on the Wi-Fi and the 6-digit code.
 */
public class TextsActivity extends ToolActivity {
    private static final int ASK = 7;
    private final Runnable tick = new Runnable() {
        public void run() {
            if (!state().equals(shown)) render();                 // only when something changed: e-ink flashes on redraw
            h.postDelayed(this, 3000);
        }
    };

    private String shown = "";

    private static String state() {
        return TextsServer.on + "|" + TextsServer.code + "|" + TextsServer.address + "|" + TextsServer.signedIn() + "|" + TextsServer.problem
                + "|" + Relay.problem + "|" + (Relay.lastHeard > 0) + "|" + (Relay.lastAsked / 60000);
    }

    static String status(Context c) {
        if (!TextsServer.on) return "off";
        String a = TextsServer.address;                          // on: what to type, right on the TOOLS line
        return a.isEmpty() ? "on" : "on · " + a + ":" + TextsServer.PORT + " · " + TextsServer.code;
    }

    @Override protected void onCreate(Bundle b) { super.onCreate(b); render(); }

    @Override protected void onResume() { super.onResume(); h.postDelayed(tick, 3000); }

    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == ASK && Sms.allowed(this)) { TextsServer.start(this); h.postDelayed(this::render, 600); }
    }

    private boolean askedOnce;

    private static final String[] STAY = {"hour", "day", "always"};
    private static final String[] STAY_WORDS = {"an hour after the computer's last visit", "a day after the computer's last visit",
            "until you turn it off (even after a restart)"};

    /** STAYS ON: OK or ◂ ▸ to choose. */
    private void stayRow() {
        String now = TextsServer.stay(this);
        int i = Math.max(0, java.util.Arrays.asList(STAY).indexOf(now));
        label("STAYS ON");
        android.widget.LinearLayout r = row(STAY_WORDS[i], "◂ ▸", true, v -> stayStep(1), "stay");
        r.setOnKeyListener((v, k, e) -> {
            if (e.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
            if (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) { stayStep(1); return true; }
            if (k == android.view.KeyEvent.KEYCODE_DPAD_LEFT) { stayStep(-1); return true; }
            return false;
        });
        if (i == 2) para("Always on keeps the phone's Wi-Fi awake, which uses more battery: a few percent a day on most phones.", FADE, 9.5f);
    }

    private void stayStep(int d) {
        int i = Math.max(0, java.util.Arrays.asList(STAY).indexOf(TextsServer.stay(this)));
        TextsServer.setStay(this, STAY[(i + d + STAY.length) % STAY.length]);
        render();
        if (body.findViewWithTag("stay") != null) body.findViewWithTag("stay").requestFocus();
    }

    /** Texts, plus the calendar (to read and add to) and photos (to take off the phone), the ones not yet allowed. */
    private String[] wanted() {
        java.util.List<String> l = new java.util.ArrayList<>(java.util.Arrays.asList(Sms.PERMS));
        l.add("android.permission.READ_CALENDAR");
        l.add("android.permission.WRITE_CALENDAR");
        l.add(android.os.Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES" : "android.permission.READ_EXTERNAL_STORAGE");
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String p : l) if (checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED) out.add(p);
        return out.toArray(new String[0]);
    }

    private String focused() {
        android.view.View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private void render() {
        String keep = focused();
        shown = state();
        boolean on = TextsServer.on;
        top("Texts on computer", on ? "on · texts, drops, lists, files" : "off");
        if (!on) {
            para("Use this phone from a computer on the same Wi-Fi: read and send texts, drop words and files onto the phone, "
                    + "write notes, add to to do, groceries, the reading list and the calendar, and take photos and voice memos off it. "
                    + "Nothing goes through the internet: the computer talks straight to this phone.", INK, 12);
            if (!TextsServer.problem.isEmpty()) para(TextsServer.problem, INK, 11);
            if (TextsServer.localAddress().isEmpty()) para("This phone isn't on Wi-Fi right now. Join the same Wi-Fi as the computer first.", INK, 11);
            button("TURN ON", v -> {
                String[] want = wanted();
                if (want.length > 0 && !askedOnce) { askedOnce = true; requestPermissions(want, ASK); return; }
                if (!Sms.allowed(this)) { requestPermissions(Sms.PERMS, ASK); return; }
                TextsServer.start(this);
                h.postDelayed(this::render, 600);
            }, "on").requestFocus();
            stayRow();
            relayRow();
            label("HOW IT WORKS");
            para("1. Turn it on here.\n2. On the computer, open a web browser and type the address this page shows.\n"
                    + "3. Type the 6-digit code from this page.\n\nA computer stays signed in for a month, so the code is only "
                    + "needed the first time. It turns off when you turn it off here or from the notification, or when no "
                    + "computer has used it for as long as STAYS ON says.", FADE, 11);
            return;
        }
        String addr = TextsServer.localAddress();                  // now, not when it started: the Wi-Fi can change
        label("ON THE COMPUTER, OPEN");
        big(addr.isEmpty() ? "(not on Wi-Fi)" : "http://" + addr + ":" + TextsServer.PORT, 19);
        if (!addr.isEmpty()) para("Page won't load? The computer has to be on this same Wi-Fi, with any work VPN off. "
                + "Work and guest Wi-Fi often keep devices apart: then turn on this phone's hotspot, join it from the computer, "
                + "and come back here for the new address.", FADE, 10);
        label("THEN TYPE THE CODE");
        big(TextsServer.code.substring(0, 3) + " " + TextsServer.code.substring(3), 34);
        int n = TextsServer.signedIn();
        row("computers signed in", String.valueOf(n), false, null, null);
        if (n > 0) row("sign them all out", "new code ▸", false, v -> { TextsServer.signOutAll(this); render(); }, "out");
        stayRow();
        relayRow();
        button("TURN OFF", v -> { TextsServer.stop(this); h.postDelayed(this::render, 400); }, "off");
        para("Same Wi-Fi only. The connection isn't encrypted, so use it on your own Wi-Fi, not a café's. "
                + "Group texts can be read on the computer but answered only from the phone.", FADE, 10);
        if (keep != null && body.findViewWithTag(keep) != null) body.findViewWithTag(keep).requestFocus();
        else if (body.findViewWithTag("off") != null) body.findViewWithTag("off").requestFocus();
    }

    /** FROM ANYWHERE: the relay through your Google account, for when the computer isn't on this Wi-Fi. */
    private void relayRow() {
        label("FROM ANYWHERE");
        String u = Relay.url(this);
        if (u == null) {
            para("Not on the same Wi-Fi (school, work, this phone on mobile data)? A relay in your own Google account can "
                    + "pass things between them. Set it up once on a computer (relay.gs in the launcher's files), then send its "
                    + "link to this phone from the DROP tab at home, or type it here.", FADE, 10.5f);
            row("add a relay link", "▸", false, v -> relayDialog(), "relay");
            return;
        }
        String st = !TextsServer.on ? "works while this is on" : !Relay.problem.isEmpty() ? Relay.problem
                : Relay.lastHeard == 0 ? "connecting…" : "connected ✓";
        row("relay", st, false, v -> relayDialog(), "relay");
        if (Relay.lastAsked > 0) para("a computer last used it " + ago(Relay.lastAsked), FADE, 10);
        para("On any computer with internet, open your relay link (the same one this phone has). "
                + (TextsServer.always(this) ? "" : "Set STAYS ON to always, or the relay sleeps when nobody has used it for a while and a computer can't wake it. ")
                + "It's slower than the Wi-Fi page: a second or two each time, and files up to 5 MB.", FADE, 10);
    }

    private void relayDialog() {
        final android.widget.EditText e = new android.widget.EditText(this);
        e.setHint("https://script.google.com/…/exec?t=…&relay=1");
        e.setSingleLine(false);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        String have = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).getString(Relay.PREF, "");
        e.setText(have);
        e.setSelection(e.length());
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this).setTitle("Relay link").setView(e)
                .setPositiveButton("Save", (dl, w) -> {
                    String t = e.getText().toString().trim();
                    if (!t.isEmpty() && !Relay.looksLikeOne(t)) { toast("That isn't a relay link. It starts https://script.google.com/ and has ?t= in it."); return; }
                    Relay.setUrl(this, t);
                    Relay.problem = "";
                    Relay.lastHeard = 0;
                    render();
                })
                .setNegativeButton("Cancel", null);
        if (!have.isEmpty()) b.setNeutralButton("Remove", (dl, w) -> { Relay.setUrl(this, ""); render(); });
        android.app.AlertDialog dlg = b.create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }

    private static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        return m < 1 ? "just now" : m < 60 ? m + " min ago" : m < 1440 ? m / 60 + " h ago" : m / 1440 + " d ago";
    }

    private void big(String s, float sp) {
        TextView t = text(sp, INK, true);
        t.setText(s);
        t.setGravity(Gravity.CENTER);
        int p = (int) (10 * d);
        t.setPadding(0, p, 0, p);
        body.addView(t);
    }
}
