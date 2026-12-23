package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Spotify, as a receipt: connect once with your own key, then search and play exactly what you pick
 * (songs, artists, albums, playlists), your last plays and your playlists. Also where the browser comes
 * back to after signing in (growup://spotify).
 */
public class SpotifyActivity extends Activity {
    static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF, LINE = 0xFFC8C8C8;
    private static final LruCache<String, Bitmap> COVERS = new LruCache<>(80);
    private static final ExecutorService WORK = Executors.newFixedThreadPool(3);

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout top, body;
    private ScrollView scroll;
    private EditText query;
    private float d;
    private int searchNo;
    private final Runnable searchSoon = new Runnable() { public void run() { search(); } };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        int p = (int) (20 * d);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(p, (int) (12 * d), p, 0);
        root.addView(top);
        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(p, (int) (4 * d), p, (int) (28 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        Uri back = i == null ? null : i.getData();
        if (back != null && "growup".equals(back.getScheme())) {         // the browser, back from signing in
            final Uri u = back;
            message("signing in…");
            WORK.execute(new Runnable() {
                public void run() {
                    final String err = SpotifyApi.finishSignIn(SpotifyActivity.this, u);
                    if (err == null) {
                        try { SpotifyApi.playlists(SpotifyActivity.this); } catch (Exception ignored) {}
                    }
                    h.post(new Runnable() {
                        public void run() {
                            if (err != null) { setup(err); return; }
                            Toast.makeText(SpotifyActivity.this, "Spotify connected", Toast.LENGTH_SHORT).show();
                            searchScreen();
                        }
                    });
                }
            });
            return;
        }
        if (!SpotifyApi.connected(this) || (i != null && i.getBooleanExtra("setup", false))) setup(null);
        else searchScreen();
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_ESCAPE) { onBackPressed(); return true; }
        return super.onKeyUp(code, e);
    }

    // ---------------------------------------------------------------- connect, once
    private void setup(String problem) {
        top.removeAllViews();
        body.removeAllViews();
        top.addView(topRow(false));
        TextView t = text(22, INK, false);
        t.setTypeface(Fonts.display(this));
        t.setText("Spotify");
        top.addView(t);
        top.addView(rule(true));
        if (problem != null) {
            TextView pr = text(11, 0xFFC81E2E, true);
            pr.setText(problem);
            pr.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
            body.addView(pr);
        }
        body.addView(para("So the launcher can search Spotify and play exactly what you pick, it needs your own "
                + "Spotify key. It's free and takes about five minutes, on a computer or here.", FADE, 10.5f));
        String[][] steps = {
                {"1", "developer.spotify.com/dashboard → Create app (any name)"},
                {"2", "Redirect URI:  " + SpotifyApi.REDIRECT + "  (type it exactly, press Add)"},
                {"3", "Tick \"Web API\", agree, Save"},
                {"4", "Settings → copy the Client ID into the box below"},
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
        TextView dash = text(10.5f, INK, false);
        dash.setText("▸ open developer.spotify.com ↗");
        dash.setPadding(0, (int) (10 * d), 0, (int) (6 * d));
        dash.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { browse(Uri.parse("https://developer.spotify.com/dashboard")); }
        });
        body.addView(dpad(dash, "dash"));
        final EditText id = new EditText(this);
        id.setSingleLine(true);
        id.setTypeface(Fonts.mono(this));
        id.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        id.setTextColor(INK);
        id.setHint("Client ID");
        id.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        id.setText(SpotifyApi.clientId(this));
        id.setBackground(border(2));
        int pp = (int) (10 * d);
        id.setPadding(pp, pp, pp, pp);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = (int) (8 * d);
        body.addView(id, ilp);
        TextView go = text(13, PAPER, true);
        go.setGravity(Gravity.CENTER);
        go.setText("SIGN IN TO SPOTIFY ↗");
        go.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        go.setBackgroundColor(INK);
        go.setFocusable(true);
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String s = id.getText().toString().trim();
                if (!s.matches("[0-9a-fA-F]{32}")) {
                    Toast.makeText(SpotifyActivity.this, "That doesn't look like a Client ID (32 letters and numbers)", Toast.LENGTH_LONG).show();
                    return;
                }
                if (!s.equals(SpotifyApi.clientId(SpotifyActivity.this))) SpotifyApi.setClientId(SpotifyActivity.this, s);
                try { browse(SpotifyApi.signInUri(SpotifyActivity.this)); } catch (Exception e) {
                    Toast.makeText(SpotifyActivity.this, "Couldn't start sign-in", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = (int) (12 * d);
        body.addView(go, glp);
        body.addView(para("Opens Spotify's sign-in page once, then comes straight back here. The key and sign-in "
                + "stay on this phone. Playing from the launcher needs Spotify Premium (Spotify's rule); without "
                + "it, picking something opens it in Spotify instead.", FADE, 9.5f));
        if (SpotifyApi.connected(this)) {
            TextView out = text(11, INK, false);
            out.setText("▸ sign out of Spotify here");
            out.setPadding(0, (int) (14 * d), 0, (int) (6 * d));
            out.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { SpotifyApi.signOut(SpotifyActivity.this); setup(null); }
            });
            body.addView(dpad(out, "out"));
        }
    }

    private void browse(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(this, "No browser to open it in", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- search
    private void searchScreen() {
        top.removeAllViews();
        body.removeAllViews();
        top.addView(topRow(true));
        query = new EditText(this);
        query.setSingleLine(true);
        query.setTypeface(Fonts.mono(this));
        query.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        query.setTextColor(INK);
        query.setHint("search Spotify");
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setBackground(border(2));
        int pp = (int) (10 * d);
        query.setPadding(pp, pp, pp, pp);
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { h.removeCallbacks(searchSoon); h.postDelayed(searchSoon, 600); }
        });
        query.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                h.removeCallbacks(searchSoon);
                search();
                hideKeys();
                return true;
            }
        });
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.bottomMargin = (int) (6 * d);
        top.addView(query, qlp);
        home();
        query.requestFocus();
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    }

    /** Nothing typed: your last plays and your playlists. */
    private void home() {
        body.removeAllViews();
        List<SpotifyApi.Item> again = SpotifyApi.again(this);
        if (!again.isEmpty()) {
            body.addView(small("AGAIN"));
            for (SpotifyApi.Item it : again) body.addView(item(it, true));
        }
        final LinearLayout pls = new LinearLayout(this);
        pls.setOrientation(LinearLayout.VERTICAL);
        body.addView(pls);
        showPlaylists(pls, SpotifyApi.savedPlaylists(this));
        WORK.execute(new Runnable() {
            public void run() {
                try {
                    final List<SpotifyApi.Item> l = SpotifyApi.playlists(SpotifyActivity.this);
                    h.post(new Runnable() { public void run() { if (query == null || query.length() == 0) showPlaylists(pls, l); } });
                } catch (Exception ignored) {}
            }
        });
    }

    private void showPlaylists(LinearLayout box, List<SpotifyApi.Item> l) {
        box.removeAllViews();
        if (l.isEmpty()) return;
        box.addView(small("YOUR PLAYLISTS"));
        for (final SpotifyApi.Item it : l) {
            TextView a = text(12.5f, INK, false);
            a.setText("▶ " + it.name);
            TextView n = text(10, FADE, false);
            n.setText(it.sub);
            LinearLayout r = leaderRow(a, n);
            r.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { play(it); } });
            box.addView(dpad(r, "pl:" + it.uri));
        }
    }

    private void search() {
        final String q = query == null ? "" : query.getText().toString().trim();
        final int n = ++searchNo;
        if (q.isEmpty()) { home(); return; }
        WORK.execute(new Runnable() {
            public void run() {
                List<SpotifyApi.Item> res = null;
                String err = null;
                try { res = SpotifyApi.search(SpotifyActivity.this, q); } catch (Exception e) { err = e.getMessage(); }
                final List<SpotifyApi.Item> r = res;
                final String why = err;
                h.post(new Runnable() {
                    public void run() {
                        if (n != searchNo) return;                     // typed more since
                        if (r == null) {
                            if (!SpotifyApi.connected(SpotifyActivity.this)) { setup("Signed out of Spotify: sign in again"); return; }
                            message(why == null ? "Spotify didn't answer" : why);
                            return;
                        }
                        results(r);
                    }
                });
            }
        });
    }

    private void results(List<SpotifyApi.Item> r) {
        body.removeAllViews();
        if (r.isEmpty()) { message("nothing on Spotify for that"); return; }
        String last = "";
        boolean topDone = false;
        for (SpotifyApi.Item it : r) {
            if (it.kind.equals("artist")) {                            // just the best artist, up top
                if (topDone) continue;
                topDone = true;
                body.addView(small("TOP"));
                body.addView(item(it, false));
                continue;
            }
            if (!it.kind.equals(last)) {
                body.addView(small(it.kind.equals("song") ? "SONGS" : it.kind.equals("album") ? "ALBUMS" : "PLAYLISTS"));
                last = it.kind;
            }
            body.addView(item(it, false));
        }
        Anim.lines(body, 0);
    }

    /** A cover, the name in bold, what it is underneath; OK plays it. */
    private View item(final SpotifyApi.Item it, boolean forgettable) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
        int side = (int) (38 * d);
        r.addView(cover(it.image, side), new LinearLayout.LayoutParams(side, side));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = (int) (10 * d);
        r.addView(col, cp);
        TextView t = text(11.5f, INK, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(it.name);
        col.addView(t);
        String sub = it.sub, right = "";
        int bar = sub.lastIndexOf('|');
        if (bar >= 0) { right = sub.substring(bar + 1); sub = sub.substring(0, bar); }
        if (forgettable && !it.kind.equals("artist")) sub = sub.isEmpty() ? it.kind : sub + " · " + it.kind;
        LinearLayout line = new LinearLayout(this);
        TextView s = text(9.5f, FADE, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setText(sub);
        line.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!right.isEmpty()) {
            TextView rt = text(9.5f, FADE, false);
            rt.setText(right);
            line.addView(rt);
        }
        col.addView(line);
        r.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { play(it); } });
        if (forgettable) r.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { SpotifyApi.forget(SpotifyActivity.this, it); home(); return true; }
        });
        return dpad(r, "it:" + it.uri);
    }

    private void play(final SpotifyApi.Item it) {
        Toast.makeText(this, "▶ " + it.name, Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        WORK.execute(new Runnable() {
            public void run() {
                final StringBuilder why = new StringBuilder();
                final SpotifyApi.Played p = SpotifyApi.play(app, it, why);
                h.post(new Runnable() {
                    public void run() {
                        if (p == SpotifyApi.Played.FAILED) {
                            Toast.makeText(app, why.length() == 0 ? "Spotify didn't take it" : why, Toast.LENGTH_LONG).show();
                            if (!SpotifyApi.connected(app)) setup("Signed out of Spotify: sign in again");
                            return;
                        }
                        if (p == SpotifyApi.Played.OPENED_SPOTIFY && why.length() > 0 && why.indexOf("Premium") >= 0)
                            Toast.makeText(app, why, Toast.LENGTH_LONG).show();
                        hideKeys();
                        finish();                                  // back to the launcher; NOW PLAYING has it
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- covers, printed
    private ImageView cover(final String url, int px) {
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setForeground(border(1));
        if (url == null) { iv.setImageBitmap(NowPlaying.blank(24, 3)); return iv; }
        Bitmap c = COVERS.get(url);
        if (c != null) { iv.setImageBitmap(c); return iv; }
        final boolean colour = Sections.on(this, "rollcolour");
        WORK.execute(new Runnable() {
            public void run() {
                try {
                    byte[] b = Films.bytes(url);
                    Bitmap src = BitmapFactory.decodeByteArray(b, 0, b.length);
                    if (src == null) return;
                    final Bitmap out = colour ? Roll.autochrome(src, 24, 3) : NowPlaying.print(src, null, 24, 3, 0.6f, 0.9f);
                    COVERS.put(url, out);
                    h.post(new Runnable() { public void run() { iv.setImageBitmap(out); } });
                } catch (Exception ignored) {}
            }
        });
        return iv;
    }

    // ---------------------------------------------------------------- receipt bits
    private View topRow(boolean connected) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView b = text(9.5f, FADE, false);
        b.setLetterSpacing(0.2f);
        b.setText("← BACK");
        b.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { hideKeys(); finish(); } });
        r.addView(dpad(b, "back"));
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView a = text(9.5f, FADE, false);
        a.setLetterSpacing(0.1f);
        a.setText(connected ? "key · sign out" : "open Spotify ↗");
        a.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        a.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (connected(v)) { setup(null); return; }
                Intent i = getPackageManager().getLaunchIntentForPackage(Spotify.PKG);
                if (i != null) startActivity(i);
            }
        });
        r.addView(dpad(a, "app"));
        return r;
    }

    private boolean connected(View v) { return SpotifyApi.connected(this) && query != null && query.getParent() != null; }

    private void message(String m) {
        body.removeAllViews();
        TextView t = text(11.5f, FADE, false);
        t.setText(m);
        t.setPadding(0, (int) (12 * d), 0, 0);
        body.addView(t);
    }

    private void hideKeys() {
        View f = getCurrentFocus();
        if (f != null) ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(), 0);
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

    private TextView small(String s) {
        TextView t = text(8.5f, FADE, true);
        t.setLetterSpacing(0.3f);
        t.setText(s);
        t.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        return t;
    }

    private View rule(boolean heavy) {
        Dash v = new Dash(this, d, heavy ? 2.2f : 1f, heavy ? 7 : 3, heavy ? 4 : 3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) ((heavy ? 4 : 3) * d));
        lp.setMargins(0, (int) ((heavy ? 8 : 4) * d), 0, (int) (4 * d));
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout leaderRow(TextView left, TextView right) {
        LinearLayout r = new LinearLayout(this);
        left.setSingleLine(true);
        left.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lead.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
        r.addView(new Dots(this, d), lead);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.gravity = Gravity.BOTTOM;
        r.addView(right, rp);
        return r;
    }

    private GradientDrawable border(int w) {
        GradientDrawable g = new GradientDrawable();
        g.setStroke(Math.max(1, (int) (w * d)), INK);
        return g;
    }

    private ColorStateList inverted(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, PAPER, normal});
    }

    private <T extends View> T dpad(T v, Object tag) {
        v.setFocusable(true);
        if (tag != null) v.setTag(tag);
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
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Dash(Context c, float d, float width, float on, float off) {
            super(c);
            paint.setColor(INK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, width * d));
            paint.setPathEffect(new DashPathEffect(new float[]{on * d, off * d}, 0));
        }
        @Override protected void onDraw(Canvas c) { c.drawLine(0, getHeight() / 2f, getWidth(), getHeight() / 2f, paint); }
    }

    private static class Dots extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        Dots(Context c, float density) {
            super(c);
            d = density;
            paint.setColor(LINE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.6f * d);
            paint.setPathEffect(new DashPathEffect(new float[]{0.1f, 3.4f * d}, 0));
        }
        @Override protected void onDraw(Canvas c) {
            float y = getHeight() - 4f * d;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }
}
