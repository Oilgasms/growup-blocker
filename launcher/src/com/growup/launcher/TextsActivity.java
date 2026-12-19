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
        return TextsServer.on + "|" + TextsServer.code + "|" + TextsServer.address + "|" + TextsServer.signedIn() + "|" + TextsServer.problem;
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

    private String focused() {
        android.view.View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private void render() {
        String keep = focused();
        shown = state();
        boolean on = TextsServer.on;
        top("Texts on computer", on ? "on" : "off");
        if (!on) {
            para("Read and send your texts from a computer on the same Wi-Fi. Nothing goes through the internet: "
                    + "the computer talks straight to this phone.", INK, 12);
            if (!TextsServer.problem.isEmpty()) para(TextsServer.problem, INK, 11);
            if (TextsServer.localAddress().isEmpty()) para("This phone isn't on Wi-Fi right now. Join the same Wi-Fi as the computer first.", INK, 11);
            button("TURN ON", v -> {
                if (!Sms.allowed(this)) { requestPermissions(Sms.PERMS, ASK); return; }
                TextsServer.start(this);
                h.postDelayed(this::render, 600);
            }, "on").requestFocus();
            label("HOW IT WORKS");
            para("1. Turn it on here.\n2. On the computer, open a web browser and type the address this page shows.\n"
                    + "3. Type the 6-digit code from this page.\n\nIt turns itself off after an hour with no computer using it, "
                    + "or when you turn it off here or from the notification.", FADE, 11);
            return;
        }
        String addr = TextsServer.address.isEmpty() ? TextsServer.localAddress() : TextsServer.address;
        label("ON THE COMPUTER, OPEN");
        big(addr.isEmpty() ? "(not on Wi-Fi)" : "http://" + addr + ":" + TextsServer.PORT, 19);
        label("THEN TYPE THE CODE");
        big(TextsServer.code.substring(0, 3) + " " + TextsServer.code.substring(3), 34);
        int n = TextsServer.signedIn();
        row("computers signed in", String.valueOf(n), false, null, null);
        if (n > 0) row("sign them all out", "new code ▸", false, v -> { TextsServer.signOutAll(); render(); }, "out");
        button("TURN OFF", v -> { TextsServer.stop(this); h.postDelayed(this::render, 400); }, "off");
        para("Same Wi-Fi only. The connection isn't encrypted, so use it on your own Wi-Fi, not a café's. "
                + "Group texts can be read on the computer but answered only from the phone.", FADE, 10);
        if (keep != null && body.findViewWithTag(keep) != null) body.findViewWithTag(keep).requestFocus();
        else if (body.findViewWithTag("off") != null) body.findViewWithTag("off").requestFocus();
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
