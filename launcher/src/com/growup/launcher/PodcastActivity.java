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
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Podcasts, as a receipt, on top of AntennaPod (which still downloads and plays): what's playing,
 * the queue, continue listening, new episodes, downloads, every subscription as printed covers,
 * search, and a full-screen player with speed, sleep timer, chapters and skip.
 */
public class PodcastActivity extends Activity {
    static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF, LINE = 0xFFC8C8C8;
    private static final LruCache<String, Bitmap> COVERS = new LruCache<>(60);
    private static final ExecutorService WORK = Executors.newFixedThreadPool(2);

    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<Runnable> live = new ArrayList<>();
    private final ArrayDeque<String[]> stack = new ArrayDeque<>();     // {screen, id, title}
    private Podcasts pods;
    private LinearLayout body, top;
    private ScrollView scroll;
    private float d;
    private boolean ready;
    private final Set<String> queued = new HashSet<>(), downloaded = new HashSet<>(), fresh = new HashSet<>();

    private final Runnable tick = new Runnable() {
        public void run() {
            for (Runnable r : live) r.run();
            h.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        top.setPadding(p, (int) (12 * d), p, 0);
        root.addView(top);
        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(p, (int) (4 * d), p, (int) (28 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        stack.push(new String[]{"home", "", "Podcasts"});
        if (getIntent().getBooleanExtra("player", false)) stack.push(new String[]{"player", "", "Playing"});
        String screen = getIntent().getStringExtra("screen");     // from LISTEN: straight to one screen
        if ("search".equals(screen)) stack.push(new String[]{"search", "", "search"});
        else if ("queue".equals(screen)) stack.push(new String[]{"list", "queue", "up next"});
        else if ("subs".equals(screen)) stack.push(new String[]{"subs", "subscriptions", "subscriptions"});
        message("asking AntennaPod…");
        connect();
    }

    private boolean connecting, wentToApp;

    private void connect() {
        connecting = true;
        if (pods != null) pods.disconnect();
        pods = new Podcasts(this);
        pods.connect(new Podcasts.Ready() {
            public void ready() {
                connecting = false;
                ready = true;
                if (pods.browsing()) marks(new Runnable() { public void run() { render(); } });
                else render();
            }
            public void failed(String why) {
                connecting = false;
                message(why + ".\n\nSome phones won't let one app start another in the background. "
                        + "Open AntennaPod once (it can stay in the background), then come back here and it'll try again.");
                TextView go = text(12.5f, INK, true);
                go.setText("▸ open AntennaPod, then come back");
                go.setPadding(0, (int) (14 * d), 0, (int) (6 * d));
                go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { openAntennaPod(); } });
                body.addView(dpad(go, "wake"));
                TextView again = text(12.5f, INK, false);
                again.setText("▸ try again");
                again.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
                again.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { message("asking AntennaPod…"); connect(); }
                });
                body.addView(dpad(again, "retry"));
                go.requestFocus();
            }
        });
    }

    private void openAntennaPod() {
        Intent i = getPackageManager().getLaunchIntentForPackage(Podcasts.PKG);
        if (i == null) return;
        wentToApp = true;
        startActivity(i);
    }

    @Override protected void onResume() {
        super.onResume();
        h.removeCallbacks(tick);
        h.postDelayed(tick, 1000);
        if (wentToApp && !connecting && (!ready || !pods.browsing())) {     // back from AntennaPod: ask again
            wentToApp = false;
            ready = false;
            message("asking AntennaPod…");
            connect();
        } else if (ready) render();
    }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }
    @Override protected void onDestroy() { super.onDestroy(); h.removeCallbacksAndMessages(null); if (pods != null) pods.disconnect(); }

    @Override
    public void onBackPressed() {
        if (stack.size() > 1) { stack.pop(); render(); }
        else super.onBackPressed();
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_ESCAPE) { onBackPressed(); return true; }
        return super.onKeyUp(code, e);
    }

    private void go(String screen, String id, String title) {
        stack.push(new String[]{screen, id, title});
        render();
        scroll.scrollTo(0, 0);
    }

    /** Which episodes are queued, downloaded, new: read from AntennaPod's own lists. */
    private void marks(final Runnable then) {
        pods.list("queue", new Podcasts.Items() {
            public void got(List<MediaBrowser.MediaItem> q) {
                queued.clear();
                for (MediaBrowser.MediaItem i : q) queued.add(i.getMediaId());
                pods.list("downloads", new Podcasts.Items() {
                    public void got(List<MediaBrowser.MediaItem> dl) {
                        downloaded.clear();
                        for (MediaBrowser.MediaItem i : dl) downloaded.add(i.getMediaId());
                        pods.list("episodes", new Podcasts.Items() {
                            public void got(List<MediaBrowser.MediaItem> ep) {
                                fresh.clear();
                                for (int i = 0; i < Math.min(30, ep.size()); i++) fresh.add(ep.get(i).getMediaId());
                                then.run();
                            }
                        });
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- screens
    private void render() {
        live.clear();
        String[] s = stack.peek();
        top.removeAllViews();
        body.removeAllViews();
        top.addView(topRow(stack.size() > 1 ? "← " + stackParentTitle() : "← BACK"));
        if (!ready) return;
        switch (s[0]) {
            case "home": home(); break;
            case "list": list(s[1], s[2]); break;
            case "subs": subscriptions(); break;
            case "search": search(); break;
            case "player": player(); break;
        }
    }

    private String stackParentTitle() {
        java.util.Iterator<String[]> it = stack.iterator();
        it.next();
        return it.hasNext() ? it.next()[2].toUpperCase(Locale.US) : "BACK";
    }

    private void message(String m) {
        top.removeAllViews();
        top.addView(topRow("← BACK"));
        top.addView(masthead("Podcasts"));
        top.addView(rule(true));
        body.removeAllViews();
        TextView t = text(11.5f, FADE, false);
        t.setText(m);
        t.setPadding(0, (int) (12 * d), 0, 0);
        body.addView(t);
    }

    private void home() {
        top.addView(masthead("Podcasts"));
        top.addView(rule(true));
        final MediaController mc = pods.controller();
        if (mc != null && mc.getMetadata() != null) body.addView(nowCard(mc));
        if (!pods.browsing()) {              // only the playing episode came through, not the library
            TextView t = text(11, FADE, false);
            t.setText("AntennaPod is only sharing what's playing, not your library. Open it once, then come back.");
            t.setPadding(0, (int) (12 * d), 0, (int) (6 * d));
            body.addView(t);
            TextView go = text(12.5f, INK, true);
            go.setText("▸ open AntennaPod, then come back");
            go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { openAntennaPod(); } });
            body.addView(dpad(go, "wake"));
            return;
        }
        final LinearLayout q = new LinearLayout(this);
        q.setOrientation(LinearLayout.VERTICAL);
        body.addView(q);
        pods.list("episodes", new Podcasts.Items() {          // newest first, as AntennaPod sorts its episodes
            public void got(List<MediaBrowser.MediaItem> items) {
                q.addView(label("NEWEST", items.isEmpty() ? "nothing new" : items.size() + (items.size() >= 100 ? "+" : "") + " episodes"));
                for (int i = 0; i < Math.min(15, items.size()); i++) q.addView(episode(items.get(i)));
                if (items.size() > 15) q.addView(more("all episodes", "list", "episodes"));
                Anim.lines(q, 0);
                focusFirst();
            }
        });
        body.addView(label("MORE", null));
        body.addView(more("up next (queue)" + (queued.isEmpty() ? "" : "  ·  " + queued.size()), "list", "queue"));
        body.addView(more("downloads" + (downloaded.isEmpty() ? "" : "  ·  " + downloaded.size()), "list", "downloads"));
        body.addView(more("subscriptions", "subs", "subscriptions"));
        body.addView(more("search", "search", ""));
    }

    private View more(final String name, final String screen, final String id) {
        TextView l = text(12.5f, INK, false);
        l.setText(name);
        TextView r = text(10, FADE, false);
        r.setText("›");
        LinearLayout row = leaderRow(l, r);
        row.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { go(screen, id, name); }
        });
        return dpad(row, "more:" + name);
    }

    private void list(final String id, final String title) {
        TextView t = text(15, INK, false);
        t.setTypeface(Fonts.name(this));
        t.setText(title.toUpperCase(Locale.US));
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(t);
        final TextView sub = text(9.5f, FADE, false);
        sub.setPadding(0, (int) (2 * d), 0, 0);
        top.addView(sub);
        top.addView(rule(true));
        final TextView wait = text(11, FADE, false);
        wait.setText("reading…");
        body.addView(wait);
        pods.list(id, new Podcasts.Items() {
            public void got(List<MediaBrowser.MediaItem> items) {
                body.removeView(wait);
                sub.setText(items.size() + (items.size() == 1 ? " EPISODE" : " EPISODES"));
                if (items.isEmpty()) {
                    TextView none = text(11.5f, FADE, false);
                    none.setText("nothing here");
                    body.addView(none);
                }
                for (MediaBrowser.MediaItem it : items) body.addView(episode(it));
                Anim.lines(body, 0);
                focusFirst();
            }
        });
    }

    private void subscriptions() {
        top.addView(masthead("Subscriptions"));
        top.addView(rule(true));
        pods.list("subscriptions", new Podcasts.Items() {
            public void got(List<MediaBrowser.MediaItem> items) {
                LinearLayout row = null;
                int col = 0;
                int gap = (int) (10 * d);
                int w = (getResources().getDisplayMetrics().widthPixels - (int) (40 * d) - 2 * gap) / 3;
                for (final MediaBrowser.MediaItem it : items) {
                    if (col == 0) {
                        row = new LinearLayout(this_());
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
                        body.addView(row);
                    }
                    LinearLayout cell = new LinearLayout(this_());
                    cell.setOrientation(LinearLayout.VERTICAL);
                    ImageView iv = coverView(it.getDescription(), w, w / 3);
                    cell.addView(iv, new LinearLayout.LayoutParams(w, w));
                    TextView name = text(9, INK, false);
                    name.setMaxLines(2);
                    name.setEllipsize(TextUtils.TruncateAt.END);
                    name.setText(String.valueOf(it.getDescription().getTitle()));
                    name.setPadding(0, (int) (4 * d), 0, 0);
                    cell.addView(name, new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT));
                    final String title = String.valueOf(it.getDescription().getTitle());
                    cell.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) { go("list", it.getMediaId(), title); }
                    });
                    cell.setFocusable(true);
                    cell.setTag("sub:" + it.getMediaId());
                    cell.setForeground(frame());
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (col > 0) lp.leftMargin = gap;
                    row.addView(cell, lp);
                    col = (col + 1) % 3;
                }
                if (items.isEmpty()) {
                    TextView none = text(11.5f, FADE, false);
                    none.setText("no subscriptions in AntennaPod");
                    body.addView(none);
                }
                focusFirst();
            }
        });
    }

    private Activity this_() { return this; }

    private void search() {
        top.addView(masthead("Search"));
        final EditText q = new EditText(this);
        q.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        q.setTypeface(Fonts.mono(this));
        q.setTextColor(INK);
        q.setHintTextColor(FADE);
        q.setHint("an episode or show");
        q.setSingleLine(true);
        q.setInputType(InputType.TYPE_CLASS_TEXT);
        q.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        q.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent e) {
                View best = body.findViewWithTag("search:best");
                if (best != null) best.requestFocus();
                return true;
            }
        });
        GradientDrawable box = new GradientDrawable();
        box.setColor(PAPER);
        box.setStroke((int) (2 * d), INK);
        q.setBackground(box);
        int p = (int) (10 * d);
        q.setPadding(p, p, p, p);
        top.addView(q);
        top.addView(rule(false));
        final List<MediaBrowser.MediaItem> pool = new ArrayList<>();    // your shows, then the latest episodes
        pods.list("subscriptions", new Podcasts.Items() {
            public void got(List<MediaBrowser.MediaItem> shows) {
                pool.addAll(shows);
                pods.list("episodes", new Podcasts.Items() {
                    public void got(List<MediaBrowser.MediaItem> eps) { pool.addAll(eps); }
                });
            }
        });
        final Runnable[] run = new Runnable[1];
        run[0] = new Runnable() {
            public void run() {
                final String s = q.getText().toString().trim();
                body.removeAllViews();
                if (s.length() < 2) return;
                TextView best = text(12, INK, true);
                best.setText("▶ play the best match for \"" + s + "\"");
                best.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
                best.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        pods.playSearch(s);
                        h.postDelayed(new Runnable() { public void run() { go("player", "", "Playing"); } }, 900);
                    }
                });
                body.addView(dpad(best, "search:best"));
                String low = s.toLowerCase(Locale.US);
                int n = 0;
                for (MediaBrowser.MediaItem it : pool) {
                    MediaDescription ds = it.getDescription();
                    String hay = (ds.getTitle() + " " + ds.getSubtitle()).toLowerCase(Locale.US);
                    if (!hay.contains(low)) continue;
                    body.addView(episode(it));
                    if (++n >= 30) break;
                }
                if (n == 0) {
                    TextView none = text(10, FADE, false);
                    none.setText("no show or recent episode matches - the best match searches everything");
                    none.setPadding(0, (int) (6 * d), 0, 0);
                    body.addView(none);
                }
            }
        };
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { h.removeCallbacks(run[0]); h.postDelayed(run[0], 400); }
        });
        q.requestFocus();
    }

    // ---------------------------------------------------------------- playing
    private View nowCard(final MediaController mc) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (10 * d), 0, (int) (4 * d));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int side = (int) (70 * d);
        ImageView art = new ImageView(this);
        art.setForeground(border());
        setNowArt(art, mc.getMetadata(), side);
        row.addView(art, new LinearLayout.LayoutParams(side, side));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = (int) (12 * d);
        row.addView(col, cp);
        TextView k = text(8.5f, FADE, true);
        k.setLetterSpacing(0.2f);
        col.addView(k);
        TextView title = text(12.5f, INK, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        TextView show = text(9.5f, FADE, false);
        show.setSingleLine(true);
        show.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(show);
        final TextView times = text(9.5f, INK, false);
        times.setPadding(0, (int) (4 * d), 0, 0);
        col.addView(times);
        row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { go("player", "", "Playing"); } });
        box.addView(dpad(row, "now"));
        final DotBar bar = new DotBar(this, d);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (14 * d));
        bp.topMargin = (int) (10 * d);
        box.addView(bar, bp);
        box.addView(controls(mc, 11));
        fill(mc, k, title, show, times, bar, null);
        live.add(new Runnable() { public void run() { fill(mc, k_(k), title, show, times, bar, null); } });
        return box;
    }

    private TextView k_(TextView t) { return t; }

    private void fill(MediaController mc, TextView kick, TextView title, TextView show, TextView times, DotBar bar, TextView left) {
        MediaMetadata md = mc.getMetadata();
        PlaybackState ps = mc.getPlaybackState();
        if (md == null) return;
        boolean playing = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
        if (kick != null) kick.setText(playing ? "NOW PLAYING" : "PAUSED");
        title.setText(md.getString(MediaMetadata.METADATA_KEY_TITLE));
        String sh = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (sh == null) sh = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
        show.setText(sh == null ? "" : sh);
        long dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long pos = position(ps);
        float speed = ps == null ? 1f : ps.getPlaybackSpeed();
        if (times != null) times.setText(clock(pos) + (dur > 0 ? " / " + clock(dur) : "")
                + (speed > 0 && Math.abs(speed - 1f) > 0.01f ? String.format(Locale.US, "  ·  %.1f×", speed) : ""));
        if (left != null) left.setText(dur > 0 ? "−" + clock(Math.max(0, dur - pos)) : "");
        bar.set(dur > 0 ? pos / (float) dur : 0);
    }

    private static long position(PlaybackState ps) {
        if (ps == null) return 0;
        long p = ps.getPosition();
        if (ps.getState() == PlaybackState.STATE_PLAYING && ps.getLastPositionUpdateTime() > 0)
            p += (long) ((android.os.SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime()) * ps.getPlaybackSpeed());
        return Math.max(0, p);
    }

    private static String clock(long ms) {
        long s = ms / 1000, hh = s / 3600, m = (s % 3600) / 60, ss = s % 60;
        return hh > 0 ? String.format(Locale.US, "%d:%02d:%02d", hh, m, ss) : String.format(Locale.US, "%d:%02d", m, ss);
    }

    /** « back   ‖ / ▶   ahead » */
    private View controls(final MediaController mc, float sp) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, (int) (8 * d), 0, 0);
        TextView back = chip("« back", sp);
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { mc.getTransportControls().rewind(); } });
        final TextView play = chip("", sp);
        final Runnable label = new Runnable() {
            public void run() {
                PlaybackState ps = mc.getPlaybackState();
                boolean on = ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
                play.setText(on ? "‖ pause" : "▶ play");
            }
        };
        label.run();
        live.add(label);
        play.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                PlaybackState ps = mc.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) mc.getTransportControls().pause();
                else mc.getTransportControls().play();
                h.postDelayed(label, 300);
            }
        });
        TextView ahead = chip("ahead »", sp);
        ahead.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { mc.getTransportControls().fastForward(); } });
        tag(back, "ctl:back");
        tag(play, "ctl:play");
        tag(ahead, "ctl:ahead");
        r.addView(back, weight());
        r.addView(play, weight());
        r.addView(ahead, weight());
        return r;
    }

    private void tag(View v, String t) { v.setTag(t); }

    private void player() {
        final MediaController mc = pods.controller();
        if (mc == null || mc.getMetadata() == null) {
            TextView t = text(11.5f, FADE, false);
            t.setText("nothing playing - pick an episode");
            body.addView(t);
            return;
        }
        int side = getResources().getDisplayMetrics().widthPixels - (int) (100 * d);
        ImageView art = new ImageView(this);
        art.setForeground(border());
        setNowArt(art, mc.getMetadata(), side);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(side, side);
        ap.gravity = Gravity.CENTER_HORIZONTAL;
        ap.topMargin = (int) (6 * d);
        body.addView(art, ap);
        final TextView title = text(14, INK, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, (int) (12 * d), 0, (int) (2 * d));
        body.addView(title);
        final TextView show = text(9.5f, FADE, false);
        show.setGravity(Gravity.CENTER);
        body.addView(show);
        final DotBar bar = new DotBar(this, d);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (14 * d));
        bp.topMargin = (int) (14 * d);
        body.addView(bar, bp);
        final TextView at = text(9.5f, FADE, false);
        final TextView left = text(9.5f, FADE, false);
        LinearLayout tr = new LinearLayout(this);
        tr.addView(at, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tr.addView(left);
        body.addView(tr);
        Runnable u = new Runnable() {
            public void run() {
                fill(mc, null, title, show, null, bar, left);
                at.setText(clock(position(mc.getPlaybackState())));
            }
        };
        u.run();
        live.add(u);
        body.addView(controls(mc, 14));

        if (Build.VERSION.SDK_INT >= 29) {
            body.addView(small("SPEED"));
            LinearLayout sp = new LinearLayout(this);
            final float[] speeds = {0.8f, 1f, 1.2f, 1.5f, 2f};
            PlaybackState ps = mc.getPlaybackState();
            float now = ps == null ? 1f : ps.getPlaybackSpeed();
            for (final float s : speeds) {
                boolean on = Math.abs(s - now) < 0.05f;
                TextView c = chip((s == (int) s ? String.valueOf((int) s) : String.valueOf(s)) + "×", 11);
                if (on) c.setText("[" + c.getText() + "]");
                c.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        try { mc.getTransportControls().setPlaybackSpeed(s); } catch (Exception ignored) {}
                        h.postDelayed(new Runnable() { public void run() { render(); } }, 400);
                    }
                });
                tag(c, "speed:" + s);
                sp.addView(c, weight());
            }
            body.addView(sp);
        }
        body.addView(small("SLEEP TIMER"));
        LinearLayout sl = new LinearLayout(this);
        String[][] sleep = {{"start", "set_sleep_timer"}, {"+10 min", "extend_sleep_timer"}, {"off", "disable_sleep_timer"}};
        for (final String[] s : sleep) {
            if (pods.oldService() && s[0].startsWith("+")) continue;      // the released AntennaPod can't extend
            TextView c = chip(s[0], 11);
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    pods.command(s[1], s[1].startsWith("extend") ? 600_000L : 0);
                    android.widget.Toast.makeText(PodcastActivity.this, s[0].equals("off") ? "Sleep timer off"
                            : s[0].equals("start") ? "Sleep timer on (your AntennaPod length)" : "Sleep timer +10 min",
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            tag(c, "sleep:" + s[0]);
            sl.addView(c, weight());
        }
        body.addView(sl);
        LinearLayout more = new LinearLayout(this);
        more.setPadding(0, (int) (14 * d), 0, 0);
        TextView ch = text(11.5f, INK, false);
        ch.setText("next chapter ›");
        ch.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { pods.command("next_chapter", 0); } });
        TextView sk = text(11.5f, INK, false);
        sk.setText("skip episode ›");
        sk.setGravity(Gravity.END);
        sk.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pods.command("skip_episode", 0);
                h.postDelayed(new Runnable() { public void run() { render(); } }, 900);
            }
        });
        more.addView(dpad(ch, "ctl:chapter"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        more.addView(dpad(sk, "ctl:skip"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(more);
        View playBtn = body.findViewWithTag("ctl:play");
        if (playBtn != null) playBtn.requestFocus();
    }

    // ---------------------------------------------------------------- an episode row
    private View episode(final MediaBrowser.MediaItem it) {
        MediaDescription ds = it.getDescription();
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        int side = (int) (38 * d);
        if (it.isBrowsable()) side = (int) (44 * d);
        r.addView(coverView(ds, side, 28), new LinearLayout.LayoutParams(side, side));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = (int) (10 * d);
        r.addView(col, cp);
        TextView t = text(11.5f, INK, true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(ds.getTitle());
        col.addView(t);
        String id = it.getMediaId();
        String mark = queued.contains(id) ? "queued" : "";
        if (downloaded.contains(id)) mark += (mark.isEmpty() ? "" : " · ") + "downloaded";
        if (mark.isEmpty() && fresh.contains(id)) mark = "new";
        TextView s = text(9.5f, FADE, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setText((ds.getSubtitle() == null ? "" : ds.getSubtitle()) + (mark.isEmpty() ? "" : "   ·   " + mark));
        col.addView(s);
        final String title = String.valueOf(ds.getTitle());
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (it.isBrowsable()) { go("list", it.getMediaId(), title); return; }
                MediaController mc = pods.controller();
                if (mc == null) return;
                try { mc.getTransportControls().playFromMediaId(it.getMediaId(), new Bundle()); } catch (Exception ignored) {}
                h.postDelayed(new Runnable() { public void run() { go("player", "", "Playing"); } }, 700);
            }
        });
        return dpad(r, "ep:" + id);
    }

    // ---------------------------------------------------------------- covers, printed
    private ImageView coverView(final MediaDescription ds, final int px, final int cells) {
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setForeground(border());
        final String key = (ds.getIconUri() != null ? ds.getIconUri().toString() : ds.getMediaId()) + "@" + cells;
        Bitmap c = COVERS.get(key);
        if (c != null) { iv.setImageBitmap(c); return iv; }
        final Bitmap icon = ds.getIconBitmap();
        final Uri uri = ds.getIconUri();
        if (icon == null && uri == null) { iv.setImageBitmap(NowPlaying.blank(Math.max(12, cells), 3)); return iv; }
        final boolean colour = Sections.on(this, "rollcolour");
        WORK.execute(new Runnable() {
            public void run() {
                Bitmap src = icon != null ? icon : load(uri);
                if (src == null) return;
                final Bitmap b = colour ? Roll.autochrome(src, Math.max(12, cells), 3) : NowPlaying.print(src, null, Math.max(12, cells), 3, 0.6f, 0.9f);
                COVERS.put(key, b);
                h.post(new Runnable() { public void run() { iv.setImageBitmap(b); } });
            }
        });
        return iv;
    }

    private void setNowArt(final ImageView iv, MediaMetadata md, int px) {
        if (md == null) return;
        Bitmap art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        String u = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
        if (u == null) u = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);
        if (u == null) u = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        final Bitmap given = art;
        final String url = u;
        final int cells = Math.max(24, Math.min(120, px / (int) (3 * d)));
        final String key = "now:" + md.getString(MediaMetadata.METADATA_KEY_TITLE) + "@" + cells;
        Bitmap c = COVERS.get(key);
        if (c != null) { iv.setImageBitmap(c); return; }
        iv.setImageBitmap(NowPlaying.blank(Math.max(12, cells / 2), 3));
        final boolean colour = Sections.on(this, "rollcolour");
        WORK.execute(new Runnable() {
            public void run() {
                Bitmap src = given != null ? given : url != null ? load(Uri.parse(url)) : null;
                if (src == null) return;
                final Bitmap b = colour ? Roll.autochrome(src, cells, 3) : NowPlaying.print(src, null, cells, 3, 0.6f, 0.9f);
                COVERS.put(key, b);
                h.post(new Runnable() { public void run() { iv.setImageBitmap(b); Anim.printIn(iv); } });
            }
        });
    }

    /** A cover from the web (cached on the phone) or from AntennaPod. */
    private Bitmap load(Uri u) {
        try {
            String s = u.toString();
            if (s.startsWith("http")) {
                File dir = new File(getCacheDir(), "podcovers");
                dir.mkdirs();
                File f = new File(dir, Integer.toHexString(s.hashCode()) + ".img");
                if (!f.exists()) {
                    byte[] b = Films.bytes(s);
                    FileOutputStream o = new FileOutputStream(f);
                    o.write(b);
                    o.close();
                }
                return decode(f.getPath());
            }
            java.io.InputStream in = getContentResolver().openInputStream(u);
            if (in == null) return null;
            try { return BitmapFactory.decodeStream(in); } finally { in.close(); }
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap decode(String path) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 400) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        return BitmapFactory.decodeFile(path, o);
    }

    // ---------------------------------------------------------------- receipt bits
    private View topRow(String backText) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView b = text(9.5f, FADE, false);
        b.setLetterSpacing(0.2f);
        b.setText(backText);
        b.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onBackPressed(); } });
        r.addView(dpad(b, "back"), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView app = text(9.5f, FADE, false);
        app.setLetterSpacing(0.1f);
        app.setText("open AntennaPod ↗");
        app.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        app.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openAntennaPod();
            }
        });
        r.addView(dpad(app, "app"));
        return r;
    }

    private void focusFirst() {
        if (getCurrentFocus() != null && getCurrentFocus().getTag() != null
                && !"back".equals(getCurrentFocus().getTag()) && !"app".equals(getCurrentFocus().getTag())) return;
        View f = android.view.FocusFinder.getInstance().findNextFocus(body, null, View.FOCUS_DOWN);
        if (f != null) f.requestFocus();
    }

    private TextView text(float sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(bold ? Fonts.monoBold(this) : Fonts.mono(this));
        return t;
    }

    private TextView masthead(String s) {
        TextView t = text(24, INK, false);
        t.setTypeface(Fonts.display(this));
        t.setGravity(Gravity.CENTER);
        t.setText(s.toUpperCase(Locale.US));
        return t;
    }

    private TextView small(String s) {
        TextView t = text(8.5f, FADE, true);
        t.setLetterSpacing(0.2f);
        t.setText(s);
        t.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        return t;
    }

    private View label(String s, String hint) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (16 * d), 0, (int) (4 * d));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.BOTTOM);
        TextView t = text(9.5f, INK, true);
        t.setLetterSpacing(0.2f);
        t.setText(s);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (hint != null) {
            TextView hh = text(8.5f, FADE, false);
            hh.setText(hint);
            row.addView(hh);
        }
        box.addView(row);
        box.addView(rule(false));
        return box;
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
        r.setOrientation(LinearLayout.HORIZONTAL);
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

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins((int) (1 * d), (int) (2 * d), (int) (1 * d), (int) (2 * d));
        return lp;
    }

    private TextView chip(String s, float sp) {
        TextView t = text(sp, INK, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setText(s);
        t.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        GradientDrawable box = new GradientDrawable();
        box.setStroke(Math.max(1, (int) d), INK);
        GradientDrawable on = new GradientDrawable();
        on.setColor(INK);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{}, box);
        t.setBackground(bg);
        t.setFocusable(true);
        t.setTextColor(inverted(INK));
        return t;
    }

    private GradientDrawable border() {
        GradientDrawable g = new GradientDrawable();
        g.setStroke(Math.max(1, (int) d), INK);
        return g;
    }

    /** A cover cell: thin frame, thick when focused. */
    private StateListDrawable frame() {
        GradientDrawable thick = new GradientDrawable();
        thick.setStroke((int) (4 * d), INK);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, thick);
        s.addState(new int[]{android.R.attr.state_pressed}, thick);
        s.addState(new int[]{}, new ColorDrawable(0));
        return s;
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

    /** ●●●●●○○○○ how far in. */
    private static class DotBar extends View {
        private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private float frac;
        DotBar(Context c, float d) { super(c); this.d = d; on.setColor(INK); off.setColor(LINE); }
        void set(float f) { if (Math.abs(f - frac) > 0.001f) { frac = f; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            int n = Math.max(8, (int) (getWidth() / (9 * d)));
            float r = 2.6f * d, y = getHeight() / 2f;
            for (int i = 0; i < n; i++) {
                float x = r + i * (getWidth() - 2 * r) / (n - 1);
                c.drawCircle(x, y, r, i / (float) (n - 1) <= frac ? on : off);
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
