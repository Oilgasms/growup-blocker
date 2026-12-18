package com.growup.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Connect Strava, once: your own free API app's Client ID and Secret, then sign in. Also where the browser
 * (or the Strava app) comes back to after signing in (growup://localhost). The week itself lives on TODAY.
 */
public class StravaActivity extends Activity {
    static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF, RED = 0xFFC81E2E;

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout body;
    private float d;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        body.setPadding(p, (int) (12 * d), p, (int) (28 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_ESCAPE) { onBackPressed(); return true; }
        return super.onKeyUp(code, e);
    }

    private void handle(Intent i) {
        final Uri back = i == null ? null : i.getData();
        if (back != null && "growup".equals(back.getScheme())) {
            body.removeAllViews();
            TextView t = text(11.5f, FADE, false);
            t.setText("signing in to Strava…");
            body.addView(t);
            new Thread(new Runnable() {
                public void run() {
                    final String err = Strava.finishSignIn(StravaActivity.this, back);
                    h.post(new Runnable() {
                        public void run() {
                            if (err != null) { setup(err); return; }
                            Toast.makeText(StravaActivity.this, "Strava connected", Toast.LENGTH_SHORT).show();
                            Intent home = new Intent(StravaActivity.this, LauncherActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                            startActivity(home);
                            finish();
                        }
                    });
                }
            }).start();
            return;
        }
        setup(null);
    }

    private void setup(String problem) {
        body.removeAllViews();
        TextView back = text(9.5f, FADE, false);
        back.setLetterSpacing(0.2f);
        back.setText("← BACK");
        back.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        body.addView(dpad(back), wrap());
        TextView t = text(22, INK, false);
        t.setTypeface(Fonts.display(this));
        t.setText("Strava");
        body.addView(t);
        View rule = new View(this);
        rule.setBackgroundColor(RED);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, (int) (2 * d)));
        rl.setMargins(0, (int) (6 * d), 0, (int) (6 * d));
        body.addView(rule, rl);
        if (problem != null) {
            TextView pr = text(11, RED, true);
            pr.setText(problem);
            pr.setPadding(0, (int) (6 * d), 0, (int) (4 * d));
            body.addView(pr);
        }
        if (Strava.connected(this)) {
            body.addView(para("Connected. Your week shows on TODAY: hold the STRAVA line to update it.", INK, 10.5f));
        }
        body.addView(para("So TODAY can show your week, Strava needs your own (free) API app. About five minutes, "
                + "easiest on a computer.", FADE, 10.5f));
        String[][] steps = {
                {"1", "strava.com/settings/api → create an app (any name and website)"},
                {"2", "Authorization Callback Domain:  localhost"},
                {"3", "Copy the Client ID and the Client Secret into the boxes below"},
        };
        for (String[] s : steps) {
            LinearLayout r = new LinearLayout(this);
            r.setPadding(0, (int) (6 * d), 0, 0);
            TextView n = text(11, INK, true);
            n.setText(s[0]);
            r.addView(n, new LinearLayout.LayoutParams((int) (18 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView x = text(11, INK, false);
            x.setText(s[1]);
            r.addView(x, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            body.addView(r);
        }
        TextView site = text(10.5f, INK, false);
        site.setText("▸ open strava.com/settings/api ↗");
        site.setPadding(0, (int) (10 * d), 0, (int) (6 * d));
        site.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { browse(Uri.parse("https://www.strava.com/settings/api")); }
        });
        body.addView(dpad(site), wrap());
        final EditText id = field("Client ID (a number)", Strava.clientId(this), false);
        final EditText secret = field("Client Secret", Strava.secret(this), true);
        TextView go = text(13, PAPER, true);
        go.setGravity(Gravity.CENTER);
        go.setText("SIGN IN TO STRAVA ↗");
        go.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        go.setBackgroundColor(INK);
        go.setFocusable(true);
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String i = id.getText().toString().trim(), s = secret.getText().toString().trim();
                if (!i.matches("[0-9]{3,12}")) { toast("The Client ID is a short number"); return; }
                if (!s.matches("[0-9a-fA-F]{20,64}")) { toast("The Client Secret is a long string of letters and numbers"); return; }
                if (!i.equals(Strava.clientId(StravaActivity.this)) || !s.equals(Strava.secret(StravaActivity.this)))
                    Strava.setKeys(StravaActivity.this, i, s);
                browse(Strava.signInUri(StravaActivity.this));
            }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = (int) (12 * d);
        body.addView(go, glp);
        body.addView(para("Opens Strava's sign-in once, then comes straight back. The keys and sign-in stay on this "
                + "phone; the launcher only reads your activities.", FADE, 9.5f));
        if (Strava.connected(this)) {
            TextView out = text(11, INK, false);
            out.setText("▸ sign out of Strava here");
            out.setPadding(0, (int) (14 * d), 0, (int) (6 * d));
            out.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { Strava.signOut(StravaActivity.this); setup(null); }
            });
            body.addView(dpad(out), wrap());
        }
    }

    private EditText field(String hint, String value, boolean secret) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTypeface(Fonts.mono(this));
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTextColor(INK);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
        e.setText(value);
        GradientDrawable g = new GradientDrawable();
        g.setStroke(Math.max(1, (int) (2 * d)), INK);
        e.setBackground(g);
        int pp = (int) (10 * d);
        e.setPadding(pp, pp, pp, pp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * d);
        body.addView(e, lp);
        return e;
    }

    private void browse(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            toast("No browser to open it in");
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(float sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(bold ? Fonts.monoBold(this) : Fonts.mono(this));
        return t;
    }

    private TextView para(String s, int colour, float sp) {
        TextView t = text(sp, colour, false);
        t.setText(s);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, (int) (10 * d), 0, (int) (4 * d));
        return t;
    }

    private <T extends TextView> T dpad(T v) {
        v.setFocusable(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(INK));
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(INK));
        bg.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(bg);
        int p = (int) (6 * d);
        v.setPadding(Math.max(p, v.getPaddingLeft()), v.getPaddingTop(), Math.max(p, v.getPaddingRight()), v.getPaddingBottom());
        v.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, PAPER, v.getCurrentTextColor()}));
        return v;
    }
}
