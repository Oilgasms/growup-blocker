package com.growup.launcher;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.session.MediaController;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.AlarmClock;
import android.provider.Telephony;
import android.util.TypedValue;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.Animation;
import android.view.animation.TranslateAnimation;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ViewFlipper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * phonesmart (formerly Grow Up): a receipt / vintage home screen.
 *   Home (centre): the time (tap it for the clock app) and your message apps (red * when unread).
 *   Under them   : NOW PLAYING (Spotify / AntennaPod): big replay / pause / skip, no unlock needed.
 *   Little extras : battery in the date line (red when low), next alarm under the clock,
 *                   the torch is a switch on TODAY, time on the phone today (TODAY page
 *                   has the per-app breakdown),
 *                   tap WEATHER's title to refresh, long-press a message app for the inbox,
 *                   long-press an app in APPS for its App info (uninstall / notifications).
 *   D-pad        : everything is selectable (inverted highlight); left/right at the edge changes page.
 *   Scroll down  : TODAY - workout, bible reading, news brief (with streaks).
 *   (TODAY is one list: workout · bible · news · to do · hockey · F1 · films, then phone switches and the roll.)
 *   Swipe right  : the weather (built for a bike commute) + moon + 7-day.
 *   Swipe left   : LISTEN (now playing, then music and podcasts), then your apps.
 */
public class LauncherActivity extends Activity {

    // Black and white, like a thermal receipt: ink on paper, one grey for the small print.
    // (RED and BLUE are kept as names for the accents but print in ink now.)
    private static final int PAPER = 0xFFFFFFFF;
    private static final int INK = 0xFF111111;
    private static final int FADE = 0xFF7A7A7A;
    private static final int LINE = 0xFFD2D2D2;
    private static final int RED = INK;
    private static final int BLUE = INK;

    private static final int NEAR = 0, WEATHER = 1, HOME = 2, LISTEN = 3, APPS = 4;

    /** In ReaderActivity.PREFS: show this home screen over the lock screen (instead of Android's clock). */
    static final String PREF_OVER_LOCK = "over_lock";

    private float d;
    private ViewFlipper flipper;
    private TextView footer;
    private TextView clockView, dateView, alarmView, screenView, torchView;
    private static boolean webWarm;
    private LinearLayout screenBox, todoBox, usedBox, askBox, alarmBox, spotifyBox;
    private TextView glanceView, daylightView, focusView, skyView, agoView, checkinView, churchView;
    private LinearLayout birthdayBox;
    private View timerView, focusRowView, quickView;
    private LinearLayout hockeyBox, f1Box, filmsBox, rollBox;
    private String lastPrintedSong = "";
    private volatile String rollSig = "";
    private LinearLayout mixtapeBox;
    private Raccoon raccoon;
    private World world;                     // the overworld (null: the old five pages)
    private View pagesRoot;                  // the old pages, shown when a room goes deeper
    private boolean torchOn;
    private String torchId;
    private List<ScreenTime.App> screenApps = new ArrayList<ScreenTime.App>();
    private long screenAt;
    private LinearLayout toolsBox, shortcutBox, homeAppsBox, mediaBox, weatherBody, appsBox;
    private SnapScroll homeScroll;
    private LinearLayout cityBox;
    private LinearLayout playPage, listenPage, listenDial, podBox;
    private SnapScroll listenScroll;                 // the LISTEN page: NOW PLAYING (while something plays) over the dial
    private View deskPage;
    private TextView todayDate, todayUp, listenUp;
    private LinearLayout stravaBox, emailBox, frenchBox, chessBox;
    private FlipClock clockFlip;
    private TextView homeHint, playTime, playLeft;
    private NowPlaying.DotBar playBar;
    private MediaController watched;
    private Lyrics.Song playLyrics;
    private NowPlaying.SideLyrics sideLyrics;
    private TextView lyricLine;
    private int playTicks;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private android.view.GestureDetector gestures;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10 /* LIGHT_NAV_BAR */);

        flipper = new ViewFlipper(this);
        flipper.addView(wrapScroll(buildNear()));      // 0: the directory, past the weather
        flipper.addView(wrapScroll(buildWeather()));   // 1
        flipper.addView(buildHome());                   // 2
        flipper.addView(listenScroll);                  // 3: now playing, then music + podcasts
        flipper.addView(wrapScroll(buildApps()));       // 4
        flipper.setDisplayedChild(HOME);

        footer = make(9.5f, FADE);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, (int) (4 * d), 0, (int) (8 * d));
        footer.setLetterSpacing(0.08f);                       // five pages now: keep it on one line
        footer.setSingleLine(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(flipper, fill);
        root.addView(footer);
        android.widget.FrameLayout stage = new android.widget.FrameLayout(this);
        stage.addView(root);
        pagesRoot = root;
        if (Sections.on(this, "overworld")) {
            world = new World(this, worldHost);
            stage.addView(world, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            root.setVisibility(View.GONE);
        }
        raccoon = new Raccoon(this);
        stage.addView(raccoon, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));   // d-pad buddy
        setContentView(stage);

        gestures = new android.view.GestureDetector(this, new Swiper());
        refreshFooter();

        appsBox.removeAllViews();
        askBox = new LinearLayout(this);
        askBox.setOrientation(LinearLayout.VERTICAL);
        appsBox.addView(askBox);
        renderAsk();
        toolsBox = new LinearLayout(this);
        toolsBox.setOrientation(LinearLayout.VERTICAL);
        appsBox.addView(toolsBox);
        usedBox = new LinearLayout(this);
        usedBox.setOrientation(LinearLayout.VERTICAL);
        appsBox.addView(usedBox);
        TextView setup = make(13, INK);
        setup.setTypeface(Fonts.monoBold(this));
        setup.setText("* setup *");
        int sv = (int) (8 * d);
        setup.setPadding(0, sv, 0, sv);
        setup.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { go(new Intent(LauncherActivity.this, SettingsActivity.class)); }
        });
        dpad(setup, INK, "setup");
        appsBox.addView(setup);
        appsBox.addView(divider());

        for (View v : appRows()) appsBox.addView(v);
    }

    // ---------------------------------------------------------------- lifecycle
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            refreshHome();
            if (world != null && world.getVisibility() == View.VISIBLE) world.tick();
            if (Intent.ACTION_POWER_CONNECTED.equals(i.getAction())) armNightstand();
        }
    };

    // ---- the charging clock: on the charger with nothing pressed for a bit, the launcher shows it
    private static final long NIGHTSTAND_IDLE = 20_000;
    private boolean resumed;
    private final Runnable nightstand = new Runnable() {
        public void run() {
            if (!resumed || !Sections.on(LauncherActivity.this, "nightstand")) return;
            if (!hasWindowFocus()) { armNightstand(); return; }          // a dialog's open (typing, lyrics): wait
            if (charging()) Nightstand.open(LauncherActivity.this);
        }
    };

    private void armNightstand() {
        handler.removeCallbacks(nightstand);
        if (resumed && Sections.on(this, "nightstand")) handler.postDelayed(nightstand, NIGHTSTAND_IDLE);
    }

    private boolean charging() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        armNightstand();
    }
    private final BroadcastReceiver notif = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { refreshHome(); }
    };

    @Override
    protected void onResume() {
        super.onResume();
        if (Sections.on(this, "overworld") != (world != null)) { recreate(); return; }   // the map ticked on or off in setup
        Log.flushSoon(this);                 // (a log save that couldn't get through earlier)
        StravaUp.soon(this, this::renderStrava);   // a run OpenTracks saved: up to Strava
        StravaUp.toTown(this);                     // ...and to the Yukon town, through the relay
        SkyWatch.arm(this);                  // (the aurora knock: on or off with its setup tick)
        Sabbath.arm(this);
        Walk.arm(this);                      // (the 2 pm walk note, work days)                   // (the sabbath bell, and a note if it began while away)
        Sabbath.greet(this);
        if (Checkin.popUp(this) && !checkinAsked.equals(Checkin.yesterday())) {   // first open of the day: yesterday?
            checkinAsked = Checkin.yesterday();
            handler.postDelayed(new Runnable() {
                public void run() { if (resumed && Checkin.popUp(LauncherActivity.this)) CheckinActivity.open(LauncherActivity.this); }
            }, 600);
        }
        if (Sections.on(this, "onthisday") && OnThisDay.stale(this))
            OnThisDay.refresh(getApplicationContext(), new Runnable() {
                public void run() { handler.post(new Runnable() { public void run() { renderAgo(); } }); }
            });
        Birthdays.forget();                  // (contacts may have changed while away)
        Mixtape.share(this);                 // (to the relay, once a day, for the town's record corner)
        resumed = true;
        armNightstand();
        applyOverLock();
        refreshHome();
        renderTools();
        renderWeather();
        restorePlace();
        if (world != null && world.getVisibility() == View.VISIBLE) world.redraw();
        if ((Sections.on(this, "nhl") || Sections.on(this, "standings") || Sections.on(this, "leaders"))
                && Hockey.isStale(this)) {
            Hockey.refresh(this, new Runnable() {
                public void run() { handler.post(new Runnable() { public void run() { renderHockey(); } }); }
            });
        }
        if (Sections.on(this, "f1") && F1.isStale(this)) {
            F1.refresh(this, new Runnable() {
                public void run() { handler.post(new Runnable() { public void run() { renderF1(); } }); }
            });
        }
        if (Sections.on(this, "films") && Films.setUp(this) && Films.isStale(this)) {
            Films.refresh(this, new Runnable() {
                public void run() { handler.post(new Runnable() { public void run() { renderFilms(); } }); }
            });
        }
        ReaderActivity.prefetchAll(getApplicationContext());     // workout · bible open at once
        Podcasts.keep(getApplicationContext(), new Runnable() {  // keep AntennaPod awake, and feed LISTEN
            public void run() { renderPods(); }
        });
        if (!webWarm) {                                           // load the web engine once, while idle,
            webWarm = true;                                       // so the first page doesn't wait for it
            handler.postDelayed(new Runnable() {
                public void run() {
                    try { new android.webkit.WebView(getApplicationContext()).destroy(); } catch (Exception ignored) {}
                }
            }, 3000);
        }
        if (Sections.on(this, "blurbs") && Brief.isStale(this)) {
            Brief.refresh(this, new Runnable() {
                public void run() { handler.post(new Runnable() { public void run() { refreshHome(); } }); }
            });
        }
        if (Weather.city(this) != null) {
            new Thread(new Runnable() {
                public void run() {
                    Weather.refreshCity(LauncherActivity.this);
                    handler.post(new Runnable() { public void run() { renderCity(); } });
                }
            }).start();
        }
        if (Weather.isStale(this)) {
            Weather.refresh(this, new Runnable() {
                public void run() {
                    SkyWatch.knock(getApplicationContext());
                    handler.post(new Runnable() { public void run() { renderWeather(); renderSky(); } });
                }
            });
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(tick, f);
        registerLocal(notif, new IntentFilter(NotifService.ACTION));
        try {
            ((android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE))
                    .registerTorchCallback(torchWatch, handler);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        rememberPlace();                                 // another screen opens: come back to here
        handler.removeCallbacks(nightstand);
        try { unregisterReceiver(tick); } catch (RuntimeException ignored) {}
        try { unregisterReceiver(notif); } catch (RuntimeException ignored) {}
        handler.removeCallbacks(playTick);
        watch(null);
        try {
            ((android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE))
                    .unregisterTorchCallback(torchWatch);
        } catch (Exception ignored) {}
    }

    private void registerLocal(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(r, f);
    }

    // ---------------------------------------------------------------- coming back to exactly where you were
    private int savedChild = -1, savedY = -1;
    private Object savedFocus;

    /** Before a sheet or another screen opens: the page, how far down it, and what was picked. */
    private void rememberPlace() {
        if (flipper == null) return;
        savedChild = flipper.getDisplayedChild();
        View cur = flipper.getCurrentView();
        savedY = cur instanceof ScrollView ? cur.getScrollY() : -1;
        savedFocus = focusedTag();
    }

    /** After it closes (Back): the same page, scrolled the same, the same thing picked. */
    private void restorePlace() {
        if (flipper == null || savedChild < 0) return;
        final int child = savedChild, y = savedY;
        final Object tag = savedFocus;
        Runnable r = new Runnable() {
            public void run() {
                if (flipper.getDisplayedChild() != child) return;     // you've moved on since
                View cur = flipper.getCurrentView();
                if (y >= 0 && cur instanceof ScrollView) {             // the scroll first, then what was picked
                    if (cur instanceof SnapScroll) ((SnapScroll) cur).restoreY(y);
                    else cur.scrollTo(0, y);
                }
                if (tag != null) {
                    View v = flipper.findViewWithTag(tag);
                    if (v != null && !v.isFocused()) v.requestFocus();
                }
            }
        };
        handler.post(r);
        handler.postDelayed(r, 250);                              // again once the page has settled its layout
    }

    private void forgetPlace() {
        savedChild = -1;
        savedY = -1;
        savedFocus = null;
    }

    // ---------------------------------------------------------------- the overworld's hands
    /** Back to the map from one of the old pages. */
    private void showWorld() {
        if (world == null) return;
        pagesRoot.setVisibility(View.GONE);
        world.setVisibility(View.VISIBLE);
        world.redraw();
    }

    /** A room went deeper into one of the old pages: show it, Back comes out to the map. */
    private void showOld(int page) {
        takeBack();                                           // the room's sections go home to their pages
        if (world != null) {
            world.setVisibility(View.GONE);
            pagesRoot.setVisibility(View.VISIBLE);
        }
        showPage(page);
        View np = flipper.getCurrentView();
        if (np instanceof ViewGroup) {
            View first = FocusFinder.getInstance().findNextFocus((ViewGroup) np, null, View.FOCUS_DOWN);
            if (first != null) first.requestFocus();
        }
    }

    /** {view, its page's parent, where it sat, its layout}: sections lent to the room on show. */
    private final java.util.List<Object[]> lent = new java.util.ArrayList<Object[]>();

    private View lend(View v) {
        if (v == null) return null;
        ViewGroup p = (ViewGroup) v.getParent();
        if (p != null) {
            lent.add(new Object[]{v, p, p.indexOfChild(v), v.getLayoutParams()});
            p.removeView(v);
        }
        return v;
    }

    private void takeBack() {
        for (int i = lent.size() - 1; i >= 0; i--) {           // last lent first, so every index is right again
            Object[] o = lent.get(i);
            View v = (View) o[0];
            ViewGroup p = (ViewGroup) o[1];
            if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
            p.addView(v, Math.min((Integer) o[2], p.getChildCount()), (ViewGroup.LayoutParams) o[3]);
        }
        lent.clear();
    }

    private final World.Host worldHost = new World.Host() {
        public void go(Intent i) { LauncherActivity.this.go(i); }

        public void open(String what) {
            if (what.startsWith("page:")) {
                String p = what.substring(5);
                showOld(p.equals("weather") ? WEATHER : p.equals("near") ? NEAR : p.equals("listen") ? LISTEN
                        : p.equals("apps") ? APPS : HOME);
            } else if (what.startsWith("app:")) {
                openApp(resolvePkg(what.substring(4)));
            } else if (what.equals("email")) {
                openEmail();
            } else if (what.equals("ask")) {
                showOld(APPS);
                askDialog();
            } else if (what.equals("todo:add")) {
                askTodo();
            } else if (what.startsWith("today:")) {
                String t = what.substring(6);
                Config.Shortcut hit = null;
                for (Config.Shortcut s : Config.SHORTCUTS) if (t.equals(s.target)) hit = s;
                launchTarget(hit != null ? hit : new Config.Shortcut(t.replaceFirst("^read:", ""), t));
            } else if (what.equals("sheet:hockey")) {
                renderHockey(); sheetOpener("Hockey", hockeyBox, "hockey").run();
            } else if (what.equals("sheet:f1")) {
                renderF1(); sheetOpener("F1", f1Box, "f1").run();
            } else if (what.equals("sheet:films")) {
                renderFilms(); sheetOpener("Films", filmsBox, "films").run();
            }
        }

        public int count(String what) {
            if (what.equals("email")) return Sections.on(LauncherActivity.this, "emailbtn") ? emailUnread() : -1;
            if (what.startsWith("app:")) {
                String pkg = resolvePkg(what.substring(4));
                if (pkg == null || getPackageManager().getLaunchIntentForPackage(pkg) == null) return -1;
                return NotifService.count(pkg);
            }
            return -1;
        }

        public View borrow(String what) {
            switch (what) {
                case "playPage": refreshMedia(); return lend(playPage);
                case "listenDial": renderListen(); return lend(listenDial);
                case "spotifyBox": return lend(spotifyBox);
                case "podBox": return lend(podBox);
                case "shortcutBox": refreshHome(); return lend(shortcutBox);
                case "todoBox": refreshTodos(); return lend(todoBox);
                case "hockeyBox": renderHockey(); return lend(hockeyBox);
                case "f1Box": renderF1(); return lend(f1Box);
                case "filmsBox": renderFilms(); return lend(filmsBox);
                case "rollBox": renderRoll(); return lend(rollBox);
                case "mixtapeBox": renderMixtapeRow(); return lend(mixtapeBox);
                case "cityBox": return lend(cityBox);
                case "weatherBody": renderWeather(); return lend(weatherBody);
                case "askBox": renderAsk(); return lend(askBox);
                case "toolsBox": renderTools(); return lend(toolsBox);
                case "quickView": return Sections.on(LauncherActivity.this, "quick") ? lend(quickView) : null;
                case "screenBox": refreshScreenTime(); return lend(screenBox);
                case "usedBox": return lend(usedBox);
                case "nearBody": renderNear(); return lend(nearBody);
            }
            return null;
        }

        public void giveBack() { takeBack(); }

        public String summary(String what) {
            if (what.equals("hockey")) { renderHockey(); return summaryOf(hockeyBox); }
            if (what.equals("f1")) { renderF1(); return summaryOf(f1Box); }
            if (what.equals("films")) { renderFilms(); return Films.setUp(LauncherActivity.this) ? summaryOf(filmsBox) : "set up ▸"; }
            return "";
        }
    };

    @Override
    public void onBackPressed() {
        if (lyricsDlg != null) { lyricsDlg.dismiss(); return; }
        if (world != null) {
            if (world.getVisibility() == View.VISIBLE && nearBody != null && nearBody.getParent() != null
                    && World.inside(nearBody, world) && !nearStack.isEmpty()) { nearBack(); return; }   // the map room's directory
            if (world.getVisibility() != View.VISIBLE) {
                if (flipper.getDisplayedChild() == NEAR && !nearStack.isEmpty()) { nearBack(); return; }
                showWorld();
            } else world.back();
            return;
        }
        if (flipper != null && flipper.getDisplayedChild() == NEAR && !nearStack.isEmpty()) { nearBack(); return; }
        if (flipper.getDisplayedChild() != HOME) showPage(HOME);
        else if (homeScroll != null) homeScroll.snapTo(0);
    }

    @Override
    protected void onNewIntent(Intent i) {          // Home button pressed: back to the clock
        super.onNewIntent(i);
        forgetPlace();
        if (world != null) { showWorld(); world.home(); return; }
        if (flipper == null) return;
        if (flipper.getDisplayedChild() != HOME) showPage(HOME);
        if (homeScroll != null) homeScroll.snapTo(0);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        armNightstand();
        gestures.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    // ---------------------------------------------------------------- pages
    /** The home page is drawn 5% tighter than the other pages (text and spacing). */
    private static final float HOME_K = 0.95f;

    private View buildHome() {
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER);

        dateView = make(9.5f * HOME_K, FADE);
        dateView.setGravity(Gravity.CENTER);
        dateView.setLetterSpacing(0.28f);
        col.addView(dateView);

        clockView = make(48 * HOME_K, INK);                   // (kept for old hooks; the flip cards show the time)
        clockFlip = new FlipClock(this, 76);
        final android.widget.FrameLayout clockBox = new android.widget.FrameLayout(this);
        clockBox.setPadding((int) (8 * d), (int) (6 * d), (int) (8 * d), (int) (6 * d));
        clockBox.addView(clockFlip, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        clockBox.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { openClock(); }
        });
        clockBox.setFocusable(true);                          // black cards: focus is an outline, not a fill
        clockBox.setTag("clock");
        StateListDrawable cbg = new StateListDrawable();
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setStroke(Math.max(2, (int) (2 * d)), INK);
        cbg.addState(new int[]{android.R.attr.state_pressed}, ring);
        cbg.addState(new int[]{android.R.attr.state_focused}, ring);
        cbg.addState(new int[]{}, new ColorDrawable(0));
        clockBox.setBackground(cbg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = (int) (6 * d);
        clp.bottomMargin = (int) (6 * d);
        col.addView(clockBox, clp);

        glanceView = make(9.5f * HOME_K, BLUE);
        glanceView.setLetterSpacing(0.2f);
        glanceView.setGravity(Gravity.CENTER);
        glanceView.setVisibility(View.GONE);
        glanceView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { showPage(WEATHER); }
        });
        dpad(glanceView, BLUE, "glance");
        col.addView(glanceView);

        daylightView = make(8.5f * HOME_K, FADE);                  // "DAYLIGHT 5H 38M · −41S TODAY"
        daylightView.setLetterSpacing(0.16f);
        daylightView.setGravity(Gravity.CENTER);
        daylightView.setPadding(0, (int) (2 * getResources().getDisplayMetrics().density), 0, 0);
        col.addView(daylightView);

        churchView = make(8.5f * HOME_K, FADE);                    // "● CHRISTMAS · DAY 1 OF 12": the church year
        churchView.setLetterSpacing(0.16f);
        churchView.setGravity(Gravity.CENTER);
        churchView.setPadding(0, (int) (2 * getResources().getDisplayMetrics().density), 0, 0);
        churchView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { go(new Intent(LauncherActivity.this, ChurchActivity.class)); }
        });
        dpad(churchView, INK, "church");
        col.addView(churchView);

        alarmView = make(9.5f * HOME_K, FADE);
        alarmView.setLetterSpacing(0.2f);
        alarmView.setGravity(Gravity.CENTER);
        alarmView.setVisibility(View.GONE);
        col.addView(alarmView);

        skyView = make(9.5f * HOME_K, RED);                          // "AURORA LIKELY TONIGHT · KP 4.3 · 20% CLOUD"
        skyView.setLetterSpacing(0.2f);
        skyView.setGravity(Gravity.CENTER);
        skyView.setTypeface(Fonts.monoBold(this));
        skyView.setVisibility(View.GONE);
        skyView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { showPage(WEATHER); }
        });
        dpad(skyView, RED, "sky");
        col.addView(skyView);

        checkinView = make(9.5f * HOME_K, INK);                      // "YESTERDAY · CHECK IN ▸" till it's answered
        checkinView.setLetterSpacing(0.2f);
        checkinView.setGravity(Gravity.CENTER);
        checkinView.setTypeface(Fonts.monoBold(this));
        checkinView.setVisibility(View.GONE);
        checkinView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                Object url = checkinView.getTag(R_ESSAY);                // the weekend essay: open it to read
                if (url instanceof String && ((String) url).startsWith("http")) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse((String) url))); return; } catch (Exception ignored) {}
                }
                CheckinActivity.open(LauncherActivity.this);
            }
        });
        dpad(checkinView, INK, "checkin");
        col.addView(checkinView);

        birthdayBox = new LinearLayout(this);                        // "BIRTHDAY · MOM · TODAY": OK opens them
        birthdayBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(birthdayBox);

        focusView = make(9.5f * HOME_K, INK);
        focusView.setLetterSpacing(0.2f);
        focusView.setGravity(Gravity.CENTER);
        focusView.setTypeface(Fonts.monoBold(this));
        focusView.setVisibility(View.GONE);
        focusView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { Focus.stop(LauncherActivity.this); refreshHome(); }
        });
        dpad(focusView, INK, "focus");
        col.addView(focusView);

        torchView = make(9.5f * HOME_K, RED);
        torchView.setLetterSpacing(0.2f);
        torchView.setGravity(Gravity.CENTER);
        torchView.setTypeface(Fonts.monoBold(this));
        torchView.setText("TORCH ON · TAP TO TURN OFF");
        torchView.setVisibility(View.GONE);
        torchView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { setTorch(false); }
        });
        dpad(torchView, RED, "torch");
        col.addView(torchView);

        View homeRule = redRule();
        LinearLayout.LayoutParams hr = (LinearLayout.LayoutParams) homeRule.getLayoutParams();
        hr.topMargin = Math.round(hr.topMargin * HOME_K);
        hr.bottomMargin = Math.round(hr.bottomMargin * HOME_K);
        col.addView(homeRule);

        homeAppsBox = new LinearLayout(this);
        homeAppsBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(homeAppsBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        emailBox = new LinearLayout(this);                    // [ email  3 ]: one press, unread count in red
        emailBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(emailBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mediaBox = new LinearLayout(this);
        mediaBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(mediaBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        screenView = make(9.5f * HOME_K, FADE);
        screenView.setLetterSpacing(0.2f);
        screenView.setGravity(Gravity.CENTER);
        screenView.setPadding(0, (int) (10 * HOME_K * d), 0, (int) (2 * d));
        screenView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                if (!ScreenTime.allowed(LauncherActivity.this))
                    go(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
                else if (homeScroll != null) homeScroll.snapTo(deskPage);
            }
        });
        dpad(screenView, FADE, "screen");
        col.addView(screenView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // The home screen: centred, with a small "today" hint at the bottom.
        LinearLayout home = column();
        home.setGravity(Gravity.CENTER_HORIZONTAL);
        home.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        home.addView(col, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        home.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        home.addView(homeHint = hint("today ↓"));
        pad(home);

        // Scroll down from home while something plays: NOW PLAYING - the cover printed in dots, and the buttons.
        playPage = column();
        playPage.setGravity(Gravity.CENTER_HORIZONTAL);
        pad(playPage);
        playPage.setVisibility(View.GONE);

        // Then LISTEN: a dial between MUSIC (Spotify) and PODCASTS (AntennaPod).
        listenPage = column();
        listenPage.addView(listenUp = hint(""));
        listenPage.addView(masthead("Listen"));
        listenPage.addView(redRule());
        listenDial = new LinearLayout(this);
        listenDial.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = (int) (6 * d);
        dlp.bottomMargin = (int) (8 * d);
        listenPage.addView(listenDial, dlp);
        spotifyBox = new LinearLayout(this);                  // MUSIC: search, last plays, playlists
        spotifyBox.setOrientation(LinearLayout.VERTICAL);
        listenPage.addView(spotifyBox);
        podBox = new LinearLayout(this);                      // PODCASTS: search, newest, more
        podBox.setOrientation(LinearLayout.VERTICAL);
        listenPage.addView(podBox);
        listenPage.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        pad(listenPage);

        // Scroll down: TODAY - one list. Every line is a raccoon, NAME ▸, a dashed lead and a blue summary:
        // workout / bible / news open on OK, the rest fold open. Then the phone switches and the roll.
        LinearLayout today = column();
        today.addView(todayUp = hint("↑ home"));
        today.addView(masthead("Today"));
        today.addView(redRule());
        TextView date = make(8.5f, FADE);
        date.setLetterSpacing(0.15f);
        date.setGravity(Gravity.CENTER);
        date.setText(todayLine());
        date.setPadding(0, (int) (2 * d), 0, (int) (6 * d));
        today.addView(date, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        agoView = make(8.5f, FADE);                           // "A YEAR AGO TODAY · WATCHED …" from the diary
        agoView.setLetterSpacing(0.12f);
        agoView.setGravity(Gravity.CENTER);
        agoView.setPadding((int) (8 * d), 0, (int) (8 * d), (int) (8 * d));
        agoView.setVisibility(View.GONE);
        today.addView(agoView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        todayDate = date;
        shortcutBox = new LinearLayout(this);                 // workout, STRAVA, bible
        stravaBox = new LinearLayout(this);
        stravaBox.setOrientation(LinearLayout.VERTICAL);
        frenchBox = new LinearLayout(this);                   // FRENCH ▸ leçon 3 · 8 cards
        frenchBox.setOrientation(LinearLayout.VERTICAL);
        chessBox = new LinearLayout(this);                    // CHESS ▸ your move ×2
        chessBox.setOrientation(LinearLayout.VERTICAL);
        shortcutBox.setOrientation(LinearLayout.VERTICAL);
        today.addView(shortcutBox);
        mixtapeBox = new LinearLayout(this);                  // Sundays: the week's mixtape
        mixtapeBox.setOrientation(LinearLayout.VERTICAL);
        // mixtapeBox now lives in TOOLS (a sheet), not on TODAY
        todoBox = new LinearLayout(this);                     // TO DO ▸ 3 left
        todoBox.setOrientation(LinearLayout.VERTICAL);
        // todoBox now lives in TOOLS (a sheet), not on TODAY
        hockeyBox = new LinearLayout(this);                   // HOCKEY ▸ scores, standings, leaders
        hockeyBox.setOrientation(LinearLayout.VERTICAL);
        // hockeyBox now lives in TOOLS (a sheet), not on TODAY
        f1Box = new LinearLayout(this);                       // F1 ▸ next race, last podium, drivers
        f1Box.setOrientation(LinearLayout.VERTICAL);
        // f1Box now lives in TOOLS (a sheet), not on TODAY
        filmsBox = new LinearLayout(this);                    // FILMS ▸ what friends watched on Letterboxd
        filmsBox.setOrientation(LinearLayout.VERTICAL);
        // filmsBox now lives in TOOLS (a sheet), not on TODAY
        timerView = timerRow();                               // alarms and timers live in the Clock app now,
        alarmBox = new LinearLayout(this);                    // focus and screen time are gone (kept, unshown, for old hooks)
        alarmBox.setOrientation(LinearLayout.VERTICAL);
        focusRowView = focusRow();
        screenBox = new LinearLayout(this);
        screenBox.setOrientation(LinearLayout.VERTICAL);
        quickView = new LinearLayout(this);                   // PHONE: wifi · sound · bt · data · ink
        ((LinearLayout) quickView).setOrientation(LinearLayout.VERTICAL);
        ((LinearLayout) quickView).addView(smallHead("PHONE", null));
        ((LinearLayout) quickView).addView(quickRow());
        today.addView(quickView);
        rollBox = new LinearLayout(this);                     // and at the very bottom: the camera roll, on film
        rollBox.setOrientation(LinearLayout.VERTICAL);
        today.addView(rollBox);
        pad(today);
        deskPage = today;

        homeScroll = new SnapScroll(this, home, today);
        listenScroll = new SnapScroll(this, playPage, listenPage);
        return homeScroll;
    }

    // ---------------------------------------------------------------- NEAR: the directory
    private LinearLayout nearBody;
    private final java.util.ArrayList<String> nearStack = new java.util.ArrayList<String>();   // queries shown, oldest first
    private Ask.Answer nearShown;

    private View buildNear() {
        LinearLayout col = column();
        col.addView(masthead("Near"));
        col.addView(redRule());
        nearBody = new LinearLayout(this);
        nearBody.setOrientation(LinearLayout.VERTICAL);
        col.addView(nearBody);
        renderNear();
        return pad(col);
    }

    /** The list of kinds of places (or, once you've picked one, what's there). */
    private void renderNear() {
        if (nearBody == null) return;
        nearBody.removeAllViews();
        if (nearShown != null) {
            TextView back = make(10.5f, FADE);
            back.setLetterSpacing(0.15f);
            back.setText("◂ BACK");
            back.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
            back.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { nearBack(); } });
            nearBody.addView(dpad(back, INK, "near:back"));
            View card = answerCard(nearShown, new Links() {
                public void go(String q) {                                   // "try again" doesn't stack up
                    runNear(q, nearStack.isEmpty() || !q.equals(nearStack.get(nearStack.size() - 1)));
                }
            });
            card.setTag("near:card");
            nearBody.addView(card);
            return;
        }
        TextView find = make(13, INK);
        find.setText("? find a place or a kind of place");
        find.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        find.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { nearDialog(); } });
        nearBody.addView(dpad(find, INK, "near:find"));
        TextView where = make(9, FADE);
        where.setLetterSpacing(0.2f);
        where.setText((Directory.canLocate(this) ? "OPEN NOW · CLOSEST FIRST" : "NEAR " + Config.PLACE.toUpperCase(Locale.US) + " · OPEN NOW FIRST"));
        where.setPadding(0, (int) (2 * d), 0, (int) (6 * d));
        nearBody.addView(where);
        List<String[]> saved = Directory.saved(this);
        if (!saved.isEmpty()) {
            nearBody.addView(sectionLabel("SAVED"));
            for (final String[] sv : saved) {
                LinearLayout r = new LinearLayout(this);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
                TextView star = make(11, FADE);
                star.setText("★");
                r.addView(star, new LinearLayout.LayoutParams((int) (30 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
                TextView t = make(13, INK);
                t.setText(sv[1]);
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView go = make(13, INK);
                go.setText("→");
                r.addView(go);
                r.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { runNear("place:" + sv[0], true); } });
                nearBody.addView(new DashDivider(this, d, FADE));
                nearBody.addView(dpad(r, INK, "near:saved:" + sv[0]));
            }
            nearBody.addView(sectionLabel("KINDS OF PLACES"));
        }
        int n = 0;
        for (final String m : Directory.MENU) {
            nearBody.addView(new DashDivider(this, d, FADE));
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
            TextView num = make(11, FADE);
            num.setText(String.format(Locale.US, "%02d", ++n));
            r.addView(num, new LinearLayout.LayoutParams((int) (30 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView t = make(13, INK);
            t.setText(m);
            r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView go = make(13, INK);
            go.setText("→");
            r.addView(go);
            r.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { runNear("near " + m, true); } });
            nearBody.addView(dpad(r, INK, "near:" + m));
        }
        if (!Directory.canLocate(this)) {
            TextView loc = make(10.5f, INK);
            loc.setText("▸ use where I am, not " + Config.PLACE);
            loc.setPadding(0, (int) (12 * d), 0, (int) (6 * d));
            loc.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { action("locate"); } });
            nearBody.addView(dpad(loc, INK, "near:locate"));
        }
    }

    private void nearDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setTypeface(Fonts.mono(this));
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        in.setHint("211 main st · tim hortons · pizza");
        in.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.addView(in);
        final LinearLayout drop = new LinearLayout(this);                // the drop-down: addresses as you type
        drop.setOrientation(LinearLayout.VERTICAL);
        box.addView(drop);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("What's near…")
                .setView(box)
                .setPositiveButton("Find", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface di, int w) { runNear("near " + in.getText().toString().trim(), true); }
                })
                .setNegativeButton("Cancel", null)
                .create();
        Contrast.watch(dlg.getWindow());
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (e != null && e.getAction() != KeyEvent.ACTION_DOWN) return true;
                dlg.dismiss();
                runNear("near " + in.getText().toString().trim(), true);
                return true;
            }
        });
        final int[] seq = {0};
        final Context app = getApplicationContext();
        in.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence t, int a, int b, int c) {}
            public void onTextChanged(CharSequence t, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable e) {
                final String q = e.toString().trim();
                final int mine = ++seq[0];
                if (q.length() < 3 || Directory.CATS.containsKey(q.toLowerCase(Locale.US))) { drop.removeAllViews(); return; }
                handler.postDelayed(new Runnable() {                         // wait for a pause in the typing
                    public void run() {
                        if (mine != seq[0]) return;
                        new Thread(new Runnable() {
                            public void run() {
                                List<Directory.Hint> got;
                                try { got = Directory.suggest(app, q); } catch (Exception ex) { got = null; }
                                final List<Directory.Hint> hints = got;
                                handler.post(new Runnable() {
                                    public void run() {
                                        if (mine != seq[0] || !dlg.isShowing()) return;
                                        showHints(drop, hints, dlg);
                                    }
                                });
                            }
                        }).start();
                    }
                }, 280);
            }
        });
        pinTop(dlg);
        dlg.show();
        in.requestFocus();
    }

    /** The drop-down under the search box: two lines each, like the post office's address finder. */
    private void showHints(LinearLayout drop, List<Directory.Hint> hints, final android.app.AlertDialog dlg) {
        drop.removeAllViews();
        if (hints == null) {
            TextView t = make(10, FADE);
            t.setText("no suggestions right now · press Find to search");
            t.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
            drop.addView(t);
            return;
        }
        for (final Directory.Hint h : hints) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding((int) (4 * d), (int) (6 * d), (int) (4 * d), (int) (6 * d));
            TextView a = make(13, INK);
            a.setText(h.line1);
            a.setSingleLine(true);
            a.setEllipsize(android.text.TextUtils.TruncateAt.END);
            r.addView(a);
            if (h.line2 != null && !h.line2.isEmpty()) {
                TextView b = make(10.5f, FADE);
                b.setText(h.line2);
                b.setSingleLine(true);
                b.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(b);
            }
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    dlg.dismiss();
                    Directory.pick(LauncherActivity.this, h);
                    runNear("place:" + h.id, true);
                }
            });
            drop.addView(new DashDivider(this, d, FADE));
            drop.addView(dpad(r, INK, "near:hint:" + h.id));
        }
    }

    /** Look it up and show it on the NEAR page: a kind ("near coffee"), a name, or one place ("place:n123"). */
    private void runNear(final String q, boolean push) {
        if (q.trim().isEmpty() || q.trim().equals("near")) return;
        if (action(q)) return;
        if (push) nearStack.add(q);
        Ask.Answer wait = new Ask.Answer("DIRECTORY", "Looking…");
        wait.lines.add("~" + q.replaceFirst("^near ", "").replaceFirst("^place:.*", "that place"));
        nearShown = wait;
        renderNear();
        Directory.freshen(this);
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                Ask.Answer a;
                try {
                    if (q.startsWith("place:")) a = Directory.place(app, q.substring(6));
                    else {
                        String m = Directory.match(q);
                        a = Directory.answer(app, m != null ? m : q.trim());
                    }
                } catch (Exception e) {
                    a = new Ask.Answer("DIRECTORY", "Couldn't get the map data");
                    a.lines.add("~" + Directory.why(e) + " · try again in a bit");
                    a.lines.add(">{try again|" + q + "}");
                }
                if (a == null) { a = new Ask.Answer("DIRECTORY", "Gone"); a.lines.add("~look it up again"); }
                final Ask.Answer got = a;
                handler.post(new Runnable() {
                    public void run() {
                        nearShown = got;
                        renderNear();
                        View printed = nearBody.findViewWithTag("near:card");
                        if (printed instanceof ViewGroup) Anim.lines((ViewGroup) printed, 0);
                        if (flipper != null && flipper.getDisplayedChild() == NEAR) {
                            View c = nearBody.findViewWithTag("near:card");
                            View first = c instanceof ViewGroup ? FocusFinder.getInstance().findNextFocus((ViewGroup) c, null, View.FOCUS_DOWN) : null;
                            if (first != null) first.requestFocus(); else if (c != null) c.requestFocus();
                        }
                    }
                });
            }
        }).start();
    }

    private void nearBack() {
        if (!nearStack.isEmpty()) nearStack.remove(nearStack.size() - 1);
        if (nearStack.isEmpty()) {
            nearShown = null;
            renderNear();
            View f = nearBody.findViewWithTag("near:find");
            if (f != null) f.requestFocus();
        } else {
            runNear(nearStack.get(nearStack.size() - 1), false);
        }
    }

    private View buildWeather() {
        LinearLayout col = column();
        TextView place = masthead(Config.PLACE);
        place.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                Toast.makeText(LauncherActivity.this, "Updating weather…", Toast.LENGTH_SHORT).show();
                Weather.refresh(LauncherActivity.this, new Runnable() {
                    public void run() {
                        SkyWatch.knock(getApplicationContext());
                        handler.post(new Runnable() { public void run() { renderWeather(); renderSky(); } });
                    }
                });
            }
        });
        col.addView(dpad(place, INK, "weather:refresh"));
        col.addView(redRule());
        cityBox = new LinearLayout(this);                     // "? look up a city", and the city looked up
        cityBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(cityBox);
        weatherBody = new LinearLayout(this);
        weatherBody.setOrientation(LinearLayout.VERTICAL);
        col.addView(weatherBody);
        return pad(col);
    }

    private View buildApps() {
        LinearLayout col = column();
        col.addView(masthead("Apps"));
        col.addView(redRule());
        appsBox = new LinearLayout(this);
        appsBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(appsBox);
        return pad(col);
    }

    // ---------------------------------------------------------------- home content
    private void refreshHome() {
        Object focusTag = focusedTag();
        Date now = new Date();
        clockView.setText(new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(now));
        clockFlip.setTime(clockView.getText().toString());
        dateView.setText(kicker(now));
        refreshGlance();
        long fu = Focus.until(this);
        focusView.setText(fu == 0 ? "" : "FOCUS · " + Math.max(1, (fu - now.getTime() + 59999) / 60000) + " MIN LEFT · TAP TO END");
        focusView.setVisibility(fu == 0 ? View.GONE : View.VISIBLE);
        String alarm = nextAlarm();
        alarmView.setText(alarm);
        alarmView.setVisibility(alarm.isEmpty() ? View.GONE : View.VISIBLE);
        renderSky();
        renderBirthdays();
        renderCheckin();

        homeAppsBox.removeAllViews();
        boolean first = true;
        for (Config.HomeApp a : Config.HOME_APPS) {
            final String pkg = resolvePkg(a.target);
            if (pkg == null || getPackageManager().getLaunchIntentForPackage(pkg) == null) continue;
            if (!first) homeAppsBox.addView(divider());
            first = false;
            homeAppsBox.addView(homeAppRow(a.label, pkg));
        }
        renderEmailButton();

        if (Sections.on(this, "media")) refreshMedia();
        else { mediaBox.removeAllViews(); showPlayPage(false); }

        shortcutBox.removeAllViews();
        for (int i = 0; i < Config.SHORTCUTS.length; i++) {
            shortcutBox.addView(readLine(Config.SHORTCUTS[i]));
        }
        shortcutBox.addView(frenchBox);                       // TODAY: workout, bible, french, chess
        shortcutBox.addView(chessBox);
        renderFrench();
        renderChess();
        if (todayDate != null) todayDate.setText(todayLine());
        renderAgo();
        renderHockey();
        renderF1();
        renderFilms();
        renderRoll();
        renderMixtapeRow();
        refreshTodos();
        timerView.setVisibility(Sections.on(this, "timers") ? View.VISIBLE : View.GONE);
        renderAlarm();
        renderListen();
        quickView.setVisibility(Sections.on(this, "quick") ? View.VISIBLE : View.GONE);
        restoreFocus(focusTag);
    }

    /** "messages" ....... * (red when unread). */
    private View homeAppRow(String label, final String pkg) {
        return homeRow(label, NotifService.count(pkg), new Runnable() { public void run() { openApp(pkg); } }, "home:" + pkg);
    }

    /** "label ........ **": a home list line, with a red star per unread. */
    private View homeRow(String label, int n, final Runnable open, String tag) {
        TextView l = make(13 * HOME_K, INK);
        l.setText(label.toLowerCase(Locale.US));

        TextView star = make(13 * HOME_K, RED);
        star.setTypeface(Fonts.monoBold(this));
        star.setGravity(Gravity.END);
        star.setText(n > 0 ? stars(n) : "");

        LinearLayout r = leaderRow(l, star, 5);
        int pv = Math.round(5 * HOME_K * d);
        r.setPadding(r.getPaddingLeft(), pv, r.getPaddingRight(), pv);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { open.run(); }
        });
        return dpad(r, INK, tag);
    }

    /** "MON · 14 DEC · 72%" - the battery part goes red at 15% or less, "+" while charging. */
    private CharSequence kicker(Date now) {
        String date = new SimpleDateFormat("EEE · dd MMM", Locale.US).format(now).toUpperCase(Locale.US);
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return date;
        int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (lvl < 0 || scale <= 0) return date;
        int pct = Math.round(lvl * 100f / scale);
        int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        String batt = pct + "%" + (charging ? "+" : "");
        SpannableString out = new SpannableString(date + " · " + batt);
        if (pct <= 15 && !charging) {
            out.setSpan(new ForegroundColorSpan(RED), out.length() - batt.length(), out.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }

    /** "ALARM 6:30" when an alarm is set within the next 24 hours, else "". */
    private String nextAlarm() {
        try {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
            if (next == null) return "";
            long at = next.getTriggerTime();
            if (at - System.currentTimeMillis() > 24L * 3600 * 1000) return "";
            return "ALARM " + new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm a", Locale.US)
                    .format(new Date(at)).toUpperCase(Locale.US);
        } catch (Exception e) {
            return "";
        }
    }

    private String stars(int n) {
        if (n <= 1) return "*";
        if (n == 2) return "**";
        return "***";
    }

    private String resolvePkg(String target) {
        if (!"sms".equalsIgnoreCase(target)) return target;
        String def = Telephony.Sms.getDefaultSmsPackage(this);
        return def != null ? def : "com.google.android.apps.messaging";
    }

    // ---------------------------------------------------------------- now playing
    private final Runnable refreshSoon = new Runnable() { public void run() { refreshMedia(); } };

    /** Media apps tell us about new tracks and pause / play straight away, not just via their notification. */
    private final MediaController.Callback mediaWatch = new MediaController.Callback() {
        @Override public void onMetadataChanged(android.media.MediaMetadata m) { soon(); }
        @Override public void onPlaybackStateChanged(android.media.session.PlaybackState st) { soon(); }
        @Override public void onSessionDestroyed() { soon(); }
        private void soon() {
            handler.removeCallbacks(refreshSoon);
            handler.postDelayed(refreshSoon, 250);
        }
    };

    private void watch(MediaController mc) {
        if (watched != null && mc != null && watched.getSessionToken().equals(mc.getSessionToken())) return;
        if (watched != null) try { watched.unregisterCallback(mediaWatch); } catch (Exception ignored) {}
        watched = mc;
        if (mc != null) try { mc.registerCallback(mediaWatch, handler); } catch (Exception ignored) {}
    }

    private void showPlayPage(boolean show) {
        if (listenScroll == null || playPage == null) return;
        listenScroll.setShown(playPage, show);
        updateHints();
        handler.removeCallbacks(playTick);
        if (show) handler.postDelayed(playTick, 1000);
    }

    /**
     * Home: one line - what's playing - that takes you down to the NOW PLAYING sheet (only while something
     * plays, or was just paused). The sheet: the cover printed in dots like a receipt camera, title and
     * artist, a dotted progress bar, and  « prev  [ pause ]  next »  - no unlock needed.
     */
    private void refreshMedia() {
        Object focusTag = focusedTag();
        mediaBox.removeAllViews();
        final MediaController mc = Media.current(this);
        watch(mc);
        if (mc == null) { Mixtape.playing(this, false); showPlayPage(false); restoreFocus(focusTag); return; }
        final boolean playing = Media.isPlaying(mc);
        final String pkg = mc.getPackageName();
        if (Media.isPodcast(mc)) {                                    // recent listening: where you stopped
            PodRecent.heard(this, mc);
            String now = Media.title(mc) + "|" + playing;
            if (!now.equals(podHeard)) { podHeard = now; renderPods(); }
        }
        if (playing && Sections.on(this, "mixtape")) {
            final Context app = getApplicationContext();
            new Thread(new Runnable() { public void run() { Mixtape.seen(app, mc); } }).start();
        } else if (!playing && !Media.isPodcast(mc)) Mixtape.playing(this, false);   // paused: it stops counting

        // the line on home
        TextView line = make(10.5f * HOME_K, INK);
        line.setSingleLine(true);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setGravity(Gravity.CENTER);
        String st = Media.subtitle(mc);
        SpannableStringBuilder sb = new SpannableStringBuilder(playing ? "▶  " : "❚❚  ");
        int b0 = sb.length();
        sb.append(Media.title(mc));
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), b0, sb.length(), 0);
        if (!st.isEmpty()) sb.append("  ·  ").append(st);
        line.setText(sb);
        line.setPadding(0, (int) (10 * HOME_K * d), 0, (int) (4 * d));
        line.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { showNowPlaying(); }
        });
        mediaBox.addView(dpad(line, INK, "media:line"));
        if (Sections.on(this, "mixtape")) albumLine(mc);

        buildPlayPage(mc, playing, pkg);
        showPlayPage(true);
        restoreFocus(focusTag);
    }

    /** The home line: over to LISTEN, at NOW PLAYING. */
    private void showNowPlaying() {
        showPage(LISTEN);
        if (listenScroll != null && playPage != null) {
            listenScroll.snapTo(playPage);
            playPage.post(new Runnable() { public void run() { listenScroll.snapTo(playPage); } });
        }
    }

    /** NOW PLAYING's ↗: AntennaPod opens the launcher's own player; the rest open their app. */
    private void openPlayingApp(String pkg) {
        if (Podcasts.PKG.equals(pkg) && Sections.on(this, "ownapps")) {
            go(new Intent(this, PodcastActivity.class).putExtra("player", true));
            return;
        }
        launchPackage(pkg);
    }

    private void buildPlayPage(final MediaController mc, final boolean playing, final String pkg) {
        final boolean podcast = Media.isPodcast(mc);
        playPage.removeAllViews();

        TextView kick = make(9, FADE);
        kick.setLetterSpacing(0.3f);
        kick.setGravity(Gravity.CENTER);
        kick.setText(((playing ? "NOW PLAYING" : "PAUSED") + "  ·  " + Media.label(pkg) + " ↗").toUpperCase(Locale.US));
        kick.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
        kick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { openPlayingApp(pkg); }
        });
        playPage.addView(dpad(kick, FADE, "media:open"));
        DoubleRule rule = new DoubleRule(this, d);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (5 * d));
        rp.setMargins(0, (int) (4 * d), 0, (int) (8 * d));
        playPage.addView(rule, rp);

        // the cover, printed in round thermal dots: as big as the page allows, everything else fits around it
        String key = Media.title(mc) + "|" + Media.subtitle(mc);
        android.graphics.Bitmap cover = NowPlaying.cover(mc);
        android.graphics.Bitmap printed = cover != null ? NowPlaying.print(cover, key, 120, 4) : NowPlaying.blank(64, 6);
        NowPlaying.FitArt art = new NowPlaying.FitArt(this);
        art.setImageBitmap(printed);
        if (cover != null && !key.equals(lastPrintedSong)) {
            lastPrintedSong = key;
            Anim.printIn(art);
        }
        art.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        art.setBackground(border(1f));
        int b = (int) (3 * d);
        art.setPadding(b, b, b, b);
        art.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { openPlayingApp(pkg); }
        });
        final android.widget.FrameLayout artBox = new android.widget.FrameLayout(this);
        final android.widget.FrameLayout.LayoutParams artLp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        artBox.addView(art, artLp);

        // lyrics (music only): sideways either side of the cover - gone by on the left, coming up on the right
        final Lyrics.Song before = playLyrics;
        playLyrics = null;
        sideLyrics = null;
        lyricLine = null;
        if (!podcast && !Media.title(mc).isEmpty()) {
            final String lk = Lyrics.key(Media.title(mc), Media.subtitle(mc));
            Lyrics.Song song = Lyrics.cached(lk);
            if (song == null) {                                         // look it up, then redraw the sheet
                final String t = Media.title(mc), a = Media.subtitle(mc);
                final long dur = NowPlaying.duration(mc);
                new Thread(new Runnable() {
                    public void run() {
                        final Lyrics.Song got = Lyrics.fetch(t, a, dur);
                        if (got == Lyrics.NONE) return;
                        handler.post(new Runnable() {
                            public void run() {
                                if (watched != null && lk.equals(Lyrics.key(Media.title(watched), Media.subtitle(watched)))) refreshMedia();
                            }
                        });
                    }
                }).start();
            } else if (song != Lyrics.NONE) {
                playLyrics = song;
                sideLyrics = new NowPlaying.SideLyrics(this, art, d);
                sideLyrics.setTag("media:lyrics");
                sideLyrics.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View x) { showLyrics(Media.title(mc)); }
                });
                artBox.addView(sideLyrics, new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        if (!podcast && !Media.title(mc).isEmpty() && Lyrics.cached(Lyrics.key(Media.title(mc), Media.subtitle(mc))) != Lyrics.NONE) {
            artLp.leftMargin = artLp.rightMargin = NowPlaying.SideLyrics.gutter(this);   // lyrics always beside it, never under
            art.setLayoutParams(artLp);
        }
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        abp.leftMargin = abp.rightMargin = -(int) (14 * d);              // nearly to the screen's edges
        playPage.addView(artBox, abp);

        TextView title = make(17, INK);
        title.setTypeface(Fonts.display(this));
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(Media.title(mc));
        title.setPadding(0, (int) (8 * d), 0, (int) (1 * d));
        playPage.addView(title);
        MediaMetadataSafe md = new MediaMetadataSafe(mc);
        String who = Media.subtitle(mc), album = md.album();
        TextView sub = make(10.5f, FADE);
        sub.setGravity(Gravity.CENTER);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setText(who + (!album.isEmpty() && !album.equals(who) && !album.equals(Media.title(mc)) ? "  ·  " + album : ""));
        playPage.addView(sub);
        // 1:23 ●●●●●●○○○○○○ 3:45
        LinearLayout prog = new LinearLayout(this);
        prog.setOrientation(LinearLayout.HORIZONTAL);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        prog.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        playTime = make(9.5f, INK);
        playLeft = make(9.5f, FADE);
        playBar = new NowPlaying.DotBar(this, d);
        prog.addView(playTime);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, (int) (10 * d), 1f);
        bp.setMargins((int) (8 * d), 0, (int) (8 * d), 0);
        prog.addView(playBar, bp);
        prog.addView(playLeft);
        playPage.addView(prog, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateProgress(mc);

        final MediaController.TransportControls tc = mc.getTransportControls();
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        ctl.addView(control(podcast ? "« 10s" : "« prev", false, "media:replay", new Runnable() {
            public void run() { if (podcast) tc.rewind(); else tc.skipToPrevious(); }
        }));
        ctl.addView(control(playing ? "pause" : "play", true, "media:main", new Runnable() {
            public void run() { if (playing) tc.pause(); else tc.play(); }
        }));
        ctl.addView(control(podcast ? "30s »" : "next »", false, "media:skip", new Runnable() {
            public void run() { if (podcast) tc.fastForward(); else tc.skipToNext(); }
        }));
        for (int i = 0; i < ctl.getChildCount(); i++) ctl.getChildAt(i).getLayoutParams().height = (int) (44 * d);
        playPage.addView(ctl, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        playPage.addView(new View(this), new LinearLayout.LayoutParams(1, (int) (4 * d)));
        if (lyricsDlg != null && playLyrics != before) lyricsDlg.dismiss();      // a new song: back to the player
        updateLyrics();
    }

    /** Move the lyrics on to the line being sung (only redraws when the line changes: e-ink). */
    private void updateLyrics() {
        if (playLyrics == null || watched == null) return;
        int i = playLyrics.index(NowPlaying.position(watched));
        if (sideLyrics != null) sideLyrics.set(playLyrics, i);
        if (lyricLine != null) {
            String t = i >= 0 ? playLyrics.lines.get(i).text : playLyrics.timed ? "♪  lyrics" : "lyrics ▸";
            if (!t.contentEquals(lyricLine.getText())) lyricLine.setText(t);
        }
        if (lyricsList != null) markLyric(i);
    }

    // ---- the full lyrics: a page of its own, opened from the lyrics on the sheet
    private android.app.Dialog lyricsDlg;
    private LinearLayout lyricsList;
    private ScrollView lyricsScroll;
    private int lyricsAt = -2;
    private long lyricsTouched;

    private void showLyrics(String title) {
        if (playLyrics == null) return;
        final Lyrics.Song song = playLyrics;
        LinearLayout col = column();
        TextView kick = make(9, FADE);
        kick.setLetterSpacing(0.3f);
        kick.setGravity(Gravity.CENTER);
        kick.setText(("LYRICS  ·  " + title).toUpperCase(Locale.US));
        kick.setSingleLine(true);
        kick.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(kick);
        col.addView(redRule());
        lyricsScroll = new ScrollView(this);
        lyricsScroll.setVerticalScrollBarEnabled(false);
        lyricsScroll.setFocusable(true);
        lyricsScroll.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) { lyricsTouched = android.os.SystemClock.uptimeMillis(); return false; }
        });
        lyricsList = new LinearLayout(this);
        lyricsList.setOrientation(LinearLayout.VERTICAL);
        for (Lyrics.Line l : song.lines) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding((int) (6 * d), (int) (5 * d), (int) (6 * d), (int) (5 * d));
            if (song.timed) {
                TextView at = make(9, FADE);
                at.setText(NowPlaying.clock(l.at));
                at.setPadding(0, (int) (3 * d), 0, 0);
                r.addView(at, new LinearLayout.LayoutParams((int) (38 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            TextView t = make(13, INK);
            t.setText(l.text.isEmpty() ? " " : l.text);
            r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            lyricsList.addView(r);
        }
        View tail = new View(this);                                     // room to scroll the last line up
        lyricsList.addView(tail, new LinearLayout.LayoutParams(1, getResources().getDisplayMetrics().heightPixels / 2));
        lyricsScroll.addView(lyricsList);
        col.addView(lyricsScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        View cut = new DashDivider(this, d, FADE);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * d));
        cp.setMargins(0, (int) (6 * d), 0, (int) (2 * d));
        col.addView(cut, cp);
        TextView back = make(9, FADE);
        back.setLetterSpacing(0.2f);
        back.setGravity(Gravity.CENTER);
        back.setText(song.timed ? "FOLLOWS THE SONG  ·  BACK: PLAYER" : "BACK: PLAYER");
        col.addView(back);
        pad(col);

        lyricsDlg = new android.app.Dialog(this, android.R.style.Theme_Light_NoTitleBar_Fullscreen);
        Contrast.watch(lyricsDlg.getWindow());
        lyricsDlg.setContentView(col);
        lyricsDlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) {
                if (listenScroll != null && playPage != null && playPage.getVisibility() == View.VISIBLE) {
                    listenScroll.snapTo(playPage);
                    playPage.post(new Runnable() { public void run() { if (listenScroll != null) listenScroll.snapTo(playPage); } });
                }
                lyricsDlg = null;
                lyricsList = null;
                lyricsScroll = null;
                lyricsAt = -2;
            }
        });
        lyricsDlg.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface di, int code, KeyEvent e) {
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {   // back: to the player, nowhere else
                    if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) di.dismiss();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) lyricsTouched = android.os.SystemClock.uptimeMillis();
                if (e.getAction() == KeyEvent.ACTION_UP && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
                    di.dismiss();
                    return true;
                }
                return false;
            }
        });
        lyricsDlg.show();
        lyricsTouched = 0;
        lyricsScroll.requestFocus();
        lyricsScroll.post(new Runnable() { public void run() { updateLyrics(); } });
    }

    /** Reverse-print the line being sung, grey out the ones gone by, and keep it a third of the way down. */
    private void markLyric(int i) {
        if (lyricsList == null || i == lyricsAt) return;
        lyricsAt = i;
        int n = playLyrics == null ? 0 : playLyrics.lines.size();
        for (int k = 0; k < n && k < lyricsList.getChildCount(); k++) {
            LinearLayout r = (LinearLayout) lyricsList.getChildAt(k);
            boolean cur = k == i, past = playLyrics.timed && k < i;
            r.setBackgroundColor(cur ? INK : 0x00000000);
            for (int j = 0; j < r.getChildCount(); j++) {
                TextView t = (TextView) r.getChildAt(j);
                boolean stamp = playLyrics.timed && j == 0;
                t.setTextColor(cur ? PAPER : past || stamp ? FADE : INK);
                t.setTypeface(cur ? Fonts.monoBold(this) : Fonts.mono(this));
            }
        }
        if (i >= 0 && i < lyricsList.getChildCount() && lyricsScroll != null
                && android.os.SystemClock.uptimeMillis() - lyricsTouched > 8000) {     // you scrolled: leave it be a while
            View r = lyricsList.getChildAt(i);
            lyricsScroll.smoothScrollTo(0, Math.max(0, r.getTop() - lyricsScroll.getHeight() / 3));
        }
    }

    /** The album name, if the app gives one. */
    private static final class MediaMetadataSafe {
        private final android.media.MediaMetadata md;
        MediaMetadataSafe(MediaController mc) { md = mc.getMetadata(); }
        String album() {
            if (md == null) return "";
            String a = md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM);
            return a == null ? "" : a;
        }
    }

    private void updateProgress(MediaController mc) {
        if (playTime == null) return;
        long pos = NowPlaying.position(mc), dur = NowPlaying.duration(mc);
        if (dur > 0) pos = Math.min(pos, dur);
        playTime.setText(NowPlaying.clock(pos));
        playLeft.setText(dur > 0 ? NowPlaying.clock(dur) : "--:--");
        playBar.set(dur > 0 ? pos / (float) dur : 0);
    }

    /** While the sheet is on screen and playing: the time and the dots move along (every few seconds: e-ink). */
    private final Runnable playTick = new Runnable() {
        public void run() {
            if (listenScroll == null || playPage == null || playPage.getVisibility() == View.GONE) return;
            boolean onPage = flipper != null && flipper.getDisplayedChild() == LISTEN && listenScroll.isOn(playPage);
            boolean on = watched != null && Media.isPlaying(watched) && (onPage || lyricsDlg != null);
            if (on && playTicks++ % 3 == 0) updateProgress(watched);
            if (on && playTicks % 30 == 0 && Media.isPodcast(watched)) PodRecent.heard(LauncherActivity.this, watched);
            if (on) updateLyrics();
            handler.postDelayed(this, 1000);
        }
    };

    /** A big receipt-style box button: outlined, filled (inverted) when pressed or D-pad selected. */
    private TextView control(String s, boolean main, String tag, final Runnable action) {
        int color = main ? RED : INK;
        TextView t = make(11.5f * HOME_K, color);
        t.setTypeface(Fonts.monoBold(this));
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setTag(tag);
        t.setFocusable(true);
        t.setTextColor(inverted(color));

        GradientDrawable off = new GradientDrawable();
        off.setColor(PAPER);
        off.setStroke((int) ((main ? 2.2f : 1.5f) * d), color);
        GradientDrawable on = new GradientDrawable();
        on.setColor(color);
        on.setStroke((int) ((main ? 2.2f : 1.5f) * d), color);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{}, off);
        t.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (40 * d), main ? 1.25f : 1f);
        int m = (int) (3 * d);
        lp.setMargins(m, 0, m, 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                try { action.run(); } catch (Exception ignored) {}
                handler.postDelayed(refreshSoon, 500);
                handler.postDelayed(refreshSoon, 1500);
            }
        });
        return t;
    }

    // ---------------------------------------------------------------- D-pad
    /** Text color that flips to paper when the row is selected / pressed (the row goes ink). */
    private ColorStateList inverted(int normal) {
        return new ColorStateList(
                new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, PAPER, normal});
    }

    /** Make a row / link D-pad selectable: it inverts (ink block, paper text) when selected. */
    private <T extends View> T dpad(T v, int fill, String tag) {
        v.setFocusable(true);
        v.setTag(tag);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(fill));
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(fill));
        bg.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(bg);
        int h = (int) (6 * d);
        v.setPadding(Math.max(h, v.getPaddingLeft()), v.getPaddingTop(),
                Math.max(h, v.getPaddingRight()), v.getPaddingBottom());
        if (v instanceof TextView) {
            ((TextView) v).setTextColor(inverted(((TextView) v).getCurrentTextColor()));
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                c.setDuplicateParentStateEnabled(true);
                if (c instanceof TextView) ((TextView) c).setTextColor(inverted(((TextView) c).getCurrentTextColor()));
            }
        }
        return v;
    }

    private Object focusedTag() {
        View f = getCurrentFocus();
        return f == null ? null : f.getTag();
    }

    private void restoreFocus(Object tag) {
        if (tag == null || flipper == null) return;
        View v = flipper.findViewWithTag(tag);
        if (v != null && !v.isFocused()) v.requestFocus();
    }

    private static boolean inside(View v, View parent) {
        for (View x = v; x != null; ) {
            if (x == parent) return true;
            x = x.getParent() instanceof View ? (View) x.getParent() : null;
        }
        return false;
    }

    /** Arrows move the selection; past the left/right edge they change page; weather scrolls. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) armNightstand();
        if (raccoon != null && e.getAction() == KeyEvent.ACTION_DOWN) raccoon.poke();
        int k = e.getKeyCode();
        if (world != null && world.getVisibility() == View.VISIBLE) {
            if (world.key(e)) return true;
            if (e.getAction() == KeyEvent.ACTION_DOWN && Sections.on(this, "ask")
                    && (k == KeyEvent.KEYCODE_SLASH || k == KeyEvent.KEYCODE_SEARCH)) {
                worldHost.open("ask");
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        int dir = k == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                : k == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                : k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                : k == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : 0;
        if (dir == 0 && flipper != null && flipper.getDisplayedChild() == APPS
                && e.getAction() == KeyEvent.ACTION_DOWN && k >= KeyEvent.KEYCODE_A && k <= KeyEvent.KEYCODE_Z) {
            jumpToLetter((char) ('a' + (k - KeyEvent.KEYCODE_A)));     // keyboard: type a letter, land on it
            return true;
        }
        if (dir == 0 && flipper != null && e.getAction() == KeyEvent.ACTION_DOWN && Sections.on(this, "ask")
                && (k == KeyEvent.KEYCODE_SLASH || k == KeyEvent.KEYCODE_SEARCH)) {
            showPage(APPS);                                         // keyboard: "/" asks from anywhere
            askDialog();
            return true;
        }
        if (dir == 0 || flipper == null) return super.dispatchKeyEvent(e);
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;

        View page = flipper.getCurrentView();
        View cur = getCurrentFocus();
        if (cur != null && !inside(cur, page)) cur = null;
        View next = page instanceof ViewGroup
                ? FocusFinder.getInstance().findNextFocus((ViewGroup) page, cur, dir) : null;
        if ((dir == View.FOCUS_UP || dir == View.FOCUS_DOWN) && page instanceof ScrollView) {
            boolean down = dir == View.FOCUS_DOWN;
            if (page instanceof SnapScroll ? ((SnapScroll) page).dpadScroll(cur, next, down)
                    : scrollInstead((ScrollView) page, cur, next, down, 0)) {
                return true;                  // long text (hockey, a lookup card): the arrows scroll it
            }
        }
        if (next != null && (dir == View.FOCUS_LEFT || dir == View.FOCUS_RIGHT) && !sideways(cur, next)) next = null;
        if (next != null) {
            next.requestFocus(dir);
            return true;
        }
        if (dir == View.FOCUS_LEFT || dir == View.FOCUS_RIGHT) {
            showPage(flipper.getDisplayedChild() + (dir == View.FOCUS_LEFT ? -1 : 1));
            View np = flipper.getCurrentView();
            if (np instanceof ViewGroup) {
                View first = FocusFinder.getInstance().findNextFocus((ViewGroup) np, null, View.FOCUS_DOWN);
                if (first != null) first.requestFocus();
            }
        } else if (page instanceof ScrollView && !(page instanceof SnapScroll)) {
            ((ScrollView) page).smoothScrollBy(0, (dir == View.FOCUS_DOWN ? 1 : -1) * page.getHeight() / 2);
        }
        return true;
    }

    /**
     * Left / right go to something you can see, or along the strip you're already in (the roll).
     * Without this, a photo scrolled off the side counts as "to the right" of everything on the page,
     * and the arrows wander through the whole roll before they'll change page.
     */
    private boolean sideways(View cur, View next) {
        android.widget.HorizontalScrollView a = strip(cur), b = strip(next);
        if (b != null && a == b) return true;
        if (b != null) return false;                                     // into a strip: only by up / down
        Rect r = new Rect();
        return next.getGlobalVisibleRect(r) && r.width() > 0;
    }

    private static android.widget.HorizontalScrollView strip(View v) {
        for (android.view.ViewParent p = v == null ? null : v.getParent(); p != null; p = p.getParent())
            if (p instanceof android.widget.HorizontalScrollView) return (android.widget.HorizontalScrollView) p;
        return null;
    }

    private void jumpToLetter(char ch) {
        for (int i = 0; i < appsBox.getChildCount(); i++) {
            View v = appsBox.getChildAt(i);
            Object tag = v.getTag();
            if (v instanceof TextView && tag instanceof String && ((String) tag).startsWith("app:")
                    && ((TextView) v).getText().toString().startsWith(String.valueOf(ch))) {
                v.requestFocus();
                return;
            }
        }
    }

    // ---------------------------------------------------------------- screen time
    /** Home line "PHONE TODAY · 1H 12M" (red past Config.SCREEN_GOAL_MIN) + the TODAY page breakdown. */
    private void refreshScreenTime() {
        if (screenView == null) return;
        boolean showLine = Sections.on(this, "phone"), showList = Sections.on(this, "screen");
        screenView.setVisibility(showLine ? View.VISIBLE : View.GONE);
        if (!showLine && !showList && !Sections.on(this, "used")) {
            screenBox.removeAllViews();
            if (usedBox != null) usedBox.removeAllViews();
            return;
        }
        boolean allowed = ScreenTime.allowed(this);
        if (!allowed) {
            screenView.setText("PHONE TODAY · TAP TO TURN ON");
            screenView.setTextColor(inverted(FADE));
            screenBox.removeAllViews();
            refreshUsed();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - screenAt > 2 * 60 * 1000) {          // Android's records: re-read every 2 minutes at most
            screenApps = ScreenTime.today(this);
            screenAt = now;
        }
        long total = ScreenTime.sum(screenApps);
        boolean over = total > Config.SCREEN_GOAL_MIN * 60000L;
        screenView.setText("PHONE TODAY · " + ScreenTime.format(total).toUpperCase(Locale.US)
                + (over ? " · OVER " + ScreenTime.format(Config.SCREEN_GOAL_MIN * 60000L).toUpperCase(Locale.US) : ""));
        screenView.setTextColor(inverted(over ? RED : FADE));
        refreshUsed();

        screenBox.removeAllViews();
        if (!showList) return;
        screenBox.addView(sectionLabel("SCREEN TIME"));
        if (screenApps.isEmpty()) {
            screenBox.addView(row("NOTHING YET", "0m"));
            return;
        }
        int shown = 0;
        long rest = 0;
        for (ScreenTime.App a : screenApps) {
            if (shown < 5) {
                TextView l = make(11.5f, INK);
                l.setText(a.label);
                TextView r = make(11.5f, INK);
                r.setGravity(Gravity.END);
                r.setText(ScreenTime.format(a.ms));
                screenBox.addView(leaderRow(l, r, 3));
                shown++;
            } else rest += a.ms;
        }
        if (rest > 0) screenBox.addView(row("everything else", ScreenTime.format(rest)));
        screenBox.addView(divider());
        TextView tl = make(11.5f, INK);
        tl.setTypeface(Fonts.monoBold(this));
        tl.setText("TOTAL");
        TextView tr = make(11.5f, over ? RED : INK);
        tr.setTypeface(Fonts.monoBold(this));
        tr.setGravity(Gravity.END);
        tr.setText(ScreenTime.format(total) + " / " + ScreenTime.format(Config.SCREEN_GOAL_MIN * 60000L));
        screenBox.addView(leaderRow(tl, tr, 4));
    }

    // ---------------------------------------------------------------- ask: look up + quick math
    /** APPS page top: "?  look up · math" and, under it, the last answer as a receipt. */
    private void renderAsk() {
        if (askBox == null) return;
        Object focusTag = focusedTag();
        askBox.removeAllViews();
        if (!Sections.on(this, "ask")) return;
        TextView q = make(13, FADE);
        SpannableString sp = new SpannableString("?   look up · math · convert");
        sp.setSpan(new ForegroundColorSpan(BLUE), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        q.setText(sp);
        int v = (int) (8 * d);
        q.setPadding(0, v, 0, v);
        q.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { askDialog(); }
        });
        askBox.addView(dpad(q, INK, "ask"));

        Ask.Answer a = Ask.last(this);
        if (a != null) askBox.addView(answerCard(a));
        int kept = Words.count(this);
        if (kept > 0) {                                               // the words you kept, to read back
            TextView w = make(11, FADE);
            w.setText("★ saved words · " + kept + " ▸");
            w.setPadding(0, (int) (4 * d), 0, (int) (6 * d));
            w.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { go(new Intent(LauncherActivity.this, WordsActivity.class)); }
            });
            askBox.addView(dpad(w, INK, "ask:words"));
        }
        restoreFocus(focusTag);
    }

    /**
     * The last answer as a bordered receipt (thicker border when selected). Lines: "@" picture,
     * "~" subtitle, "=LABEL|value" rows, "#HEADING", else text. With a picture, the name and the
     * first few rows sit beside it.
     */
    /** Where a card's links go: search (the APPS page), or the NEAR page's directory. */
    private interface Links { void go(String q); }

    private View answerCard(Ask.Answer a) {
        return answerCard(a, new Links() { public void go(String q) { runAsk(q); } });
    }

    private View answerCard(Ask.Answer a, final Links links) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (10 * d));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, border(2.6f));
        bg.addState(new int[]{android.R.attr.state_pressed}, border(2.6f));
        bg.addState(new int[]{}, border(1f));
        card.setBackground(bg);
        card.setFocusable(true);
        card.setTag("ask:answer");

        boolean big = a.kind.equals("MATH") || a.kind.equals("CONVERT") || a.kind.equals("TAPE");
        java.io.File pic = new java.io.File(getFilesDir(), "ask.png");
        boolean hasPic = !a.lines.isEmpty() && a.lines.get(0).equals("@") && pic.exists();
        LinearLayout head = card;
        if (hasPic) {
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(pic.getAbsolutePath());
            if (bm != null) {
                android.widget.ImageView iv = new android.widget.ImageView(this);
                android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable(getResources(), bm);
                bd.setFilterBitmap(false);                               // crisp printed dots
                bd.setAntiAlias(false);
                iv.setImageDrawable(bd);
                iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
                int w = (int) (92 * d);
                LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(w, Math.round(w * bm.getHeight() / (float) bm.getWidth()));
                ip.rightMargin = (int) (10 * d);
                ip.topMargin = (int) (2 * d);
                iv.setBackground(border(0.8f));
                int b = Math.max(1, Math.round(d));
                iv.setPadding(b, b, b, b);
                top.addView(iv, ip);
            }
            head = new LinearLayout(this);
            head.setOrientation(LinearLayout.VERTICAL);
            top.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(top);
        }

        TextView kind = make(9, FADE);
        kind.setLetterSpacing(0.3f);
        kind.setText(a.kind);
        head.addView(kind);
        int i = hasPic ? 1 : 0;
        if (big && i < a.lines.size()) {                                  // the question, small, above the answer
            TextView ql = make(11.5f, FADE);
            ql.setText(a.lines.get(i++));
            head.addView(ql);
        }
        TextView title = make(big ? 18 : 14, big ? BLUE : INK);
        title.setTypeface(big ? Fonts.monoBold(this) : Fonts.display(this));
        if (!big) title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setText(a.title);
        title.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
        head.addView(title);
        if (i < a.lines.size() && a.lines.get(i).startsWith("~")) {
            TextView sub = make(10.5f, FADE);
            sub.setText(a.lines.get(i++).substring(1));
            sub.setPadding(0, 0, 0, (int) (4 * d));
            head.addView(sub);
        }
        int beside = 0;
        TextView lastProse = null;
        for (; i < a.lines.size(); i++) {
            String line = a.lines.get(i);
            int bar0 = line.indexOf('|');
            // beside the picture: only the first few short rows (long ones like DIRECTOR get the full width)
            boolean shortRow = line.startsWith("=") && bar0 > 0 && linkText(line.substring(bar0 + 1)).length() <= 15;
            LinearLayout into = hasPic && beside < 4 && shortRow ? head : card;
            if (into == head) beside++;
            else if (hasPic) beside = 99;                                // the rest goes full width
            if (line.startsWith("=")) {
                int bar = line.indexOf('|');
                TextView l = make(9.5f, FADE);
                l.setLetterSpacing(0.12f);
                l.setText(bar > 1 ? line.substring(1, bar) : "");
                String raw = bar >= 0 ? line.substring(bar + 1) : line.substring(1);
                final String q = linkQuery(raw);
                TextView v = make(11.5f, INK);
                v.setGravity(Gravity.END);
                v.setText(linkSpans(raw));
                LinearLayout row = leaderRow(l, v, 2);
                if (q != null) {                                         // a name or title: select / tap to look it up
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View x) { links.go(q); }
                    });
                    dpad(row, INK, "ask:link:" + q);
                }
                into.addView(row);
            } else if (line.startsWith(">")) {                           // a name on its own line, e.g. the cast
                final String q = linkQuery(line.substring(1));
                TextView t = make(11.5f, INK);
                SpannableStringBuilder sb = new SpannableStringBuilder("· ");
                sb.append(linkSpans(line.substring(1)));
                t.setText(sb);
                t.setPadding(0, (int) (3 * d), 0, (int) (3 * d));
                if (q != null) {
                    t.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View x) { links.go(q); }
                    });
                    dpad(t, INK, "ask:link:" + q);
                }
                into.addView(t);
            } else if (line.startsWith("#")) {
                LinearLayout h = new LinearLayout(this);
                h.setOrientation(LinearLayout.HORIZONTAL);
                h.setGravity(Gravity.CENTER_VERTICAL);
                h.setPadding(0, (int) (10 * d), 0, (int) (3 * d));
                TextView t = make(9, FADE);
                t.setLetterSpacing(0.3f);
                t.setText(line.substring(1));
                h.addView(t);
                View rule = new DashDivider(this, d, INK);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, (int) (6 * d), 1f);
                rp.leftMargin = (int) (10 * d);
                h.addView(rule, rp);
                into.addView(h);
            } else if (line.startsWith("%")) {                           // a printed picture, full width (the directory's map)
                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(line.substring(1));
                if (bm != null) {
                    android.widget.ImageView iv = new android.widget.ImageView(this);
                    android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable(getResources(), bm);
                    bd.setFilterBitmap(true);
                    iv.setImageDrawable(bd);
                    iv.setAdjustViewBounds(true);
                    iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                    iv.setBackground(border(0.8f));
                    int b = Math.max(1, Math.round(d));
                    iv.setPadding(b, b, b, b);
                    LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    ip.topMargin = (int) (4 * d);
                    ip.bottomMargin = (int) (6 * d);
                    into.addView(iv, ip);
                    final String path = line.substring(1);
                    final String mapTitle = a.title;
                    if (path.contains("/map")) {                                 // press it: the big map, to move and zoom
                        iv.setFocusable(true);
                        iv.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View x) {
                                go(new Intent(LauncherActivity.this, MapActivity.class)
                                        .putExtra(MapActivity.META, path).putExtra("title", mapTitle));
                            }
                        });
                        dpad(iv, INK, "near:map");
                    }
                    if (path.contains("/map") && !path.endsWith("-l.png")) {     // street names come a few seconds later
                        final android.widget.ImageView target = iv;
                        final Context app = getApplicationContext();
                        new Thread(new Runnable() {
                            public void run() {
                                final java.io.File l = MiniMap.labelled(app, new java.io.File(path));
                                if (l == null) return;
                                final android.graphics.Bitmap lb = android.graphics.BitmapFactory.decodeFile(l.getAbsolutePath());
                                if (lb == null) return;
                                handler.post(new Runnable() {
                                    public void run() {
                                        if (target.isAttachedToWindow())
                                            target.setImageDrawable(new android.graphics.drawable.BitmapDrawable(getResources(), lb));
                                    }
                                });
                            }
                        }).start();
                    }
                }
            } else if (line.startsWith("~")) {                           // a small grey note
                TextView t = make(10.5f, FADE);
                t.setText(line.substring(1));
                t.setPadding(0, (int) (1 * d), 0, (int) (2 * d));
                into.addView(t);
            } else if (line.startsWith("+") && lastProse != null) {     // "more": the rest of the article's opening
                final TextView prose = lastProse;
                final String full = line.substring(1);
                final TextView more = make(10.5f, INK);
                SpannableStringBuilder sb = new SpannableStringBuilder("▸ more");
                sb.setSpan(new android.text.style.UnderlineSpan(), 2, 6, 0);
                more.setText(sb);
                more.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
                more.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View x) {
                        prose.setText(full);
                        ViewGroup parent = (ViewGroup) more.getParent();
                        int at = parent.indexOfChild(more);
                        more.setVisibility(View.GONE);
                        // keep the d-pad somewhere sensible: the next link, else the card
                        View next = at + 1 < parent.getChildCount() ? parent.getChildAt(at + 1) : null;
                        if (next != null && next.isFocusable()) next.requestFocus(); else card.requestFocus();
                    }
                });
                dpad(more, INK, "ask:more");
                into.addView(more);
            } else {
                TextView l = make(11.5f, INK);
                l.setText(line.isEmpty() ? " " : linkText(line));
                l.setLineSpacing(0, 1.15f);
                l.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
                into.addView(l);
                if (!line.isEmpty()) lastProse = l;
            }
        }
        if (Words.keepable(a) && links != null && !a.lines.isEmpty()) {     // keep it, to read again later
            final Ask.Answer kept = a;
            final boolean was = Words.saved(this, a);
            TextView save = make(11, was ? INK : BLUE);
            save.setTypeface(Fonts.monoBold(this));
            save.setText(was ? "★ saved · press to remove" : "☆ save " + (a.kind.equals("DEFINE") ? "word" : "this"));
            save.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
            save.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (was) Words.remove(LauncherActivity.this, Words.word(kept));
                    else Words.save(LauncherActivity.this, kept);
                    android.widget.Toast.makeText(LauncherActivity.this, was ? "Removed" : "Saved: " + Words.word(kept),
                            android.widget.Toast.LENGTH_SHORT).show();
                    renderAsk();
                }
            });
            card.addView(dpad(save, was ? INK : BLUE, "ask:save"));
        }
        if (Books.isBook(a) && links != null) {                          // onto the reading list
            final Ask.Answer kept = a;
            org.json.JSONObject on = Books.find(this, a.title);
            final boolean listed = on != null;
            TextView want = make(11, listed ? INK : BLUE);
            want.setTypeface(Fonts.monoBold(this));
            String st = on == null ? "" : on.optString("s");
            want.setText(!listed ? "☆ want to read" : "★ on your list · " + (Books.READING.equals(st) ? "reading" : Books.DONE.equals(st) ? "read" : "to read") + " ▸");
            want.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
            want.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (listed) { go(new Intent(LauncherActivity.this, ReadingActivity.class)); return; }
                    Books.addCard(LauncherActivity.this, kept);
                    android.widget.Toast.makeText(LauncherActivity.this, "On your reading list: " + kept.title,
                            android.widget.Toast.LENGTH_SHORT).show();
                    renderAsk();
                    renderTools();
                }
            });
            card.addView(dpad(want, listed ? INK : BLUE, "ask:want"));
        }
        if (Watch.isWatchable(a) && links != null) {                    // onto the watchlist
            final Ask.Answer kept = a;
            final boolean listed = Watch.find(this, a.title) != null;
            TextView watch = make(11, listed ? INK : BLUE);
            watch.setTypeface(Fonts.monoBold(this));
            watch.setText(listed ? "★ on your watchlist ▸" : "☆ add to watchlist");
            watch.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
            watch.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (listed) { go(new Intent(LauncherActivity.this, WatchActivity.class)); return; }
                    Watch.add(LauncherActivity.this, kept.title, Watch.kindOf(kept), "", "", kept);
                    android.widget.Toast.makeText(LauncherActivity.this, "On your watchlist: " + kept.title + " (add who told you there)",
                            android.widget.Toast.LENGTH_SHORT).show();
                    renderAsk();
                    renderTools();
                }
            });
            card.addView(dpad(watch, listed ? INK : BLUE, "ask:watch"));
        }
        TextView hint = make(9, FADE);
        hint.setText("tap: ask again · hold: clear");
        hint.setGravity(Gravity.END);
        hint.setPadding(0, (int) (6 * d), 0, 0);
        card.addView(hint);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { askDialog(); }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {
                Ask.save(LauncherActivity.this, null);
                renderAsk();
                return true;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, (int) (2 * d), 0, (int) (6 * d));
        card.setLayoutParams(lp);
        return card;
    }

    // Links in answers: "{shown}" or "{shown|what to search}".
    private static final java.util.regex.Pattern LINK = java.util.regex.Pattern.compile("\\{([^}|]*)(?:\\|([^}]*))?\\}");

    /** The text as shown (links without their braces). */
    private static String linkText(String s) {
        return LINK.matcher(s).replaceAll("$1");
    }

    /** What the first link searches for, or null. */
    private static String linkQuery(String s) {
        java.util.regex.Matcher m = LINK.matcher(s);
        if (!m.find()) return null;
        return m.group(2) != null && !m.group(2).isEmpty() ? m.group(2) : m.group(1);
    }

    /** The text as shown, with links underlined. */
    private static CharSequence linkSpans(String s) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        java.util.regex.Matcher m = LINK.matcher(s);
        int at = 0;
        while (m.find()) {
            sb.append(s, at, m.start());
            int st = sb.length();
            sb.append(m.group(1));
            sb.setSpan(new android.text.style.UnderlineSpan(), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            at = m.end();
        }
        sb.append(s.substring(at));
        return sb;
    }

    /** Keep pop-up boxes at the top of the screen so the touch keyboard never covers what you type. */
    private void pinTop(android.app.AlertDialog dlg) {
        android.view.Window w = dlg.getWindow();
        if (w == null) return;
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.gravity = Gravity.TOP;
        lp.y = (int) (6 * d);
        w.setAttributes(lp);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
    }

    /** Type a question: math and conversions answer as you type; Enter looks words up. */
    private void askDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setTypeface(Fonts.mono(this));
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        in.setHint("look up · math · convert");
        in.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.addView(in);
        final TextView live = make(16, BLUE);
        live.setTypeface(Fonts.monoBold(this));
        live.setPadding(0, (int) (6 * d), 0, (int) (4 * d));
        box.addView(live);
        in.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                String pv = Ask.preview(LauncherActivity.this, s.toString());
                live.setText(pv == null ? "" : pv);
            }
        });
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Ask")
                .setView(box)
                .setPositiveButton("Go", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface di, int w) { runAsk(in.getText().toString()); }
                })
                .setNegativeButton("Cancel", null)
                .create();
        Contrast.watch(dlg.getWindow());
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (e != null && e.getAction() != KeyEvent.ACTION_DOWN) return true;
                dlg.dismiss();
                runAsk(in.getText().toString());
                return true;
            }
        });
        pinTop(dlg);
        dlg.show();
        in.requestFocus();
    }

    /** Links that do something rather than look something up: dial, directions, use my location. */
    private boolean action(String q) {
        if (q.startsWith("save:") || q.startsWith("forget:")) {          // the Near page's saved places
            boolean keep = q.startsWith("save:");
            Directory.save(this, q.substring(q.indexOf(':') + 1), keep);
            Toast.makeText(this, keep ? "Saved to the Near page" : "Forgotten", Toast.LENGTH_SHORT).show();
            if (!nearStack.isEmpty()) runNear(nearStack.get(nearStack.size() - 1), false);   // redraw the card
            return true;
        }
        if (q.startsWith("call:")) {                                  // a phone number from the directory
            try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + q.substring(5)))); } catch (Exception ignored) {}
            return true;
        }
        if (q.startsWith("map:")) {                                   // directions: whatever maps app there is
            String[] f = q.substring(4).split(",", 3);
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + f[0] + "," + f[1] + "?q=" + f[0] + "," + f[1]
                        + (f.length > 2 ? "(" + Uri.encode(f[2]) + ")" : ""))));
            } catch (Exception e) {
                Toast.makeText(this, "No maps app to show it", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        if (q.equals("locate")) {                                     // let the directory use where you are
            if (Build.VERSION.SDK_INT >= 23) requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.ACCESS_COARSE_LOCATION"}, LOCATE_ASK);
            return true;
        }
        return false;
    }

    private void runAsk(final String q) {
        if (q.trim().isEmpty()) return;
        if (q.trim().toLowerCase(Locale.US).matches("mix ?tape")) { showMixtape(); return; }
        if (q.trim().toLowerCase(Locale.US).matches("(charging )?clock|nightstand")) { Nightstand.open(this); return; }
        if (action(q)) return;

        Ask.Answer quick = Ask.local(this, q, false);
        Ask.Answer wait = new Ask.Answer("ASK", q.trim());
        wait.lines.add(quick != null ? "…" : "looking it up…");
        Ask.save(this, wait);
        renderAsk();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                final Ask.Answer a = Ask.answer(app, q);
                handler.post(new Runnable() {
                    public void run() {
                        Ask.save(LauncherActivity.this, a);
                        renderAsk();
                        View card = askBox == null ? null : askBox.findViewWithTag("ask:answer");
                        if (card instanceof ViewGroup) Anim.lines((ViewGroup) card, 0);
                        if (card != null && flipper != null && flipper.getDisplayedChild() == APPS) card.requestFocus();
                    }
                });
            }
        }).start();
    }

    /** APPS page: TOOLS. The folding TODAY lines that moved here open as a sheet; the rest are pages or apps. */
    /** The read & watch row: the book you're on, else the show, else what's waiting. */
    private String readWatch() {
        String b = Books.status(this), w = Watch.status(this);
        if (!b.endsWith("▸") && !b.endsWith("to read")) return b;
        if (!w.endsWith("▸") && !w.endsWith("waiting")) return w;
        int n = 0;
        try { n += Integer.parseInt(b.split(" ")[0]); } catch (Exception ignored) {}
        try { n += Integer.parseInt(w.split(" ")[0]); } catch (Exception ignored) {}
        return n > 0 ? n + " waiting" : "books, films, shows ▸";
    }

    private void renderTools() {
        if (toolsBox == null) return;
        toolsBox.removeAllViews();
        if (!Sections.on(this, "tools")) return;
        toolsBox.addView(sectionLabel("TOOLS"));
        ChessActivity.refreshIfStale(getApplicationContext(), new Runnable() {
            public void run() { handler.post(new Runnable() { public void run() { renderChess(); } }); }
        });
        BibleActivity.syncIfStale(getApplicationContext(), null);
        if (Sections.on(this, "f1")) { renderF1(); tool("f1", summaryOf(f1Box), sheetOpener("F1", f1Box, "f1")); }
        if (Sections.on(this, "nhl") || Sections.on(this, "standings") || Sections.on(this, "leaders")) {
            renderHockey(); tool("hockey", summaryOf(hockeyBox), sheetOpener("Hockey", hockeyBox, "hockey"));
        }
        if (Sections.on(this, "todo")) { refreshTodos(); tool("to do", summaryOf(todoBox), sheetOpener("To do", todoBox, "todo")); }
        if (Sections.on(this, "films") && Films.setUp(this)) { renderFilms(); tool("films", summaryOf(filmsBox), sheetOpener("Films", filmsBox, "films")); }
        tool("records", RecordsActivity.status(this), activity(RecordsActivity.class));
        if (Sections.on(this, "checkin")) {                              // log any day: first in TOOLS, outside the folders
            int missed = Checkin.pending(this).size();
            org.json.JSONObject sync = Log.status(this);
            if (sync != null && sync.optBoolean("old")) tool("log", "! redeploy relay script", new Runnable() { public void run() { CheckinActivity.pick(LauncherActivity.this); } });
            else tool("log", missed > 0 ? missed + (missed > 1 ? " days" : " day") + " to catch up" : Checkin.answered(this, Checkin.today()) ? "today ✓" : "today ▸",
                    new Runnable() { public void run() { CheckinActivity.pick(LauncherActivity.this); } });
        }
        tool("tuner", "e a d g b e", activity(TunerActivity.class));
        tool("memo", MemoActivity.status(this), activity(MemoActivity.class));
        int people = ContactsActivity.count(this);
        tool("contacts", people < 0 ? "allow ▸" : String.valueOf(people), activity(ContactsActivity.class));
        tool("calculator", CalculatorActivity.status(this), activity(CalculatorActivity.class));
        tool("calendar", CalendarActivity.status(this), activity(CalendarActivity.class));
        tool("notes", NotesActivity.status(this), activity(NotesActivity.class));
        tool("read & watch", readWatch(), activity(WatchActivity.class));
        tool("groceries", Groceries.status(this), activity(GroceriesActivity.class));
        tool("from computer", Drops.unseen(this) > 0 ? Drops.unseen(this) + " new" : Drops.all(this).length() + " kept", activity(DropsActivity.class));
        tool("photos", PhotosActivity.status(this), activity(PhotosActivity.class));
        tool("sounds", SoundsActivity.status(this), activity(SoundsActivity.class));
        tool("almanac", AlmanacActivity.status(this), activity(AlmanacActivity.class));
        tool("natureboy", NatureActivity.status(this), activity(NatureActivity.class));
        tool("mount sima", SimaActivity.status(this), activity(SimaActivity.class));
        tool("texts on computer", TextsActivity.status(this), activity(TextsActivity.class));
        tool("spotify", SpotifyApi.connected(this) ? "open" : "set up ▸", activity(SpotifyActivity.class));
        tool("podcasts", "antennapod", activity(PodcastActivity.class));
        tool("passes", PassesActivity.count(this) == 0 ? "add one" : String.valueOf(PassesActivity.count(this)), activity(PassesActivity.class));
        final Intent otApp = getPackageManager().getLaunchIntentForPackage(StravaUp.OPENTRACKS);   // record a run: one press
        tool("opentracks", otApp != null ? "record ↗" : "get it ↗", new Runnable() {
            public void run() { go(otApp != null ? otApp : new Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/" + StravaUp.OPENTRACKS + "/"))); }
        });
        String up = StravaUp.status(this);
        tool("strava", !up.isEmpty() ? up : StravaUp.hasFolder(this) ? "runs ▸" : "set up ▸", activity(StravaActivity.class));
        appTool("wealthsimple", "wealthsimple");
        appTool("signal", "signal");
        appTool("camera", "camera");
        // into folders: each a line that opens in place, its tools A to Z under it
        java.util.Map<String, View> rows = new java.util.HashMap<String, View>();
        while (toolsBox.getChildCount() > 1) {
            View v = toolsBox.getChildAt(1);
            toolsBox.removeViewAt(1);
            rows.put(String.valueOf(v.getTag()).replaceFirst("^tool:", ""), v);
        }
        java.util.Set<String> open = new java.util.HashSet<String>(getSharedPreferences("tools", MODE_PRIVATE).getStringSet("open", new java.util.HashSet<String>()));
        java.util.Set<String> placed = new java.util.HashSet<String>();
        for (String[] f : TOOL_FOLDERS) {
            List<String> in = new ArrayList<String>();
            for (int i = 1; i < f.length; i++) if (rows.containsKey(f[i])) in.add(f[i]);
            if (in.isEmpty()) continue;
            Collections.sort(in, String.CASE_INSENSITIVE_ORDER);
            placed.addAll(in);
            boolean isOpen = open.contains(f[0]);
            folder(f[0], in, isOpen);
            if (isOpen) for (String n : in) toolsBox.addView(indent(rows.get(n)));
        }
        View logRow = rows.remove("log");                         // log: first, above the folders
        if (logRow != null) toolsBox.addView(logRow, 1);
        List<String> loose = new ArrayList<String>();             // anything not in a folder, at the end
        for (String n : rows.keySet()) if (!placed.contains(n)) loose.add(n);
        Collections.sort(loose, String.CASE_INSENSITIVE_ORDER);
        for (String n : loose) toolsBox.addView(rows.get(n));
        if (focusTool != null) {
            View f = toolsBox.findViewWithTag(focusTool);
            focusTool = null;
            if (f != null) f.requestFocus();
        }
    }

    /** The TOOLS folders: a name, then the tools in it. */
    private static final String[][] TOOL_FOLDERS = {
            {"listen", "spotify", "records", "podcasts", "sounds", "memo", "tuner"},
            {"follow", "read & watch", "films", "f1", "hockey"},
            {"plan", "to do", "groceries", "calendar", "notes", "passes", "calculator", "wealthsimple"},
            {"people", "contacts", "texts on computer", "from computer", "signal"},
            {"outside", "opentracks", "strava", "mount sima", "natureboy", "almanac", "camera", "photos"},
    };
    private String focusTool;

    /** "▸ listen ........ spotify · podcasts · sounds": OK opens or closes it, right where it is. */
    private void folder(final String name, List<String> in, final boolean isOpen) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int v = (int) (5 * d);
        row.setPadding(0, v, 0, v);
        View seat = new View(this);
        seat.setTag(Raccoon.SEAT);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams((int) (30 * d), (int) (26 * d));
        cp.rightMargin = (int) (6 * d);
        row.addView(seat, cp);
        TextView l = make(13, INK);
        l.setTypeface(Fonts.monoBold(this));
        l.setText((isOpen ? "▾ " : "▸ ") + name);
        TextView r = make(11.5f, FADE);
        r.setGravity(Gravity.END);
        r.setSingleLine(true);
        r.setEllipsize(TextUtils.TruncateAt.END);
        r.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.55f));
        StringBuilder b = new StringBuilder();
        if (isOpen) b.append(in.size());
        else for (String n : in) b.append(b.length() > 0 ? " · " : "").append(n);
        r.setText(b.toString());
        row.addView(leaderRow(l, r, 3), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                SharedPreferences p = getSharedPreferences("tools", MODE_PRIVATE);
                java.util.Set<String> o = new java.util.HashSet<String>(p.getStringSet("open", new java.util.HashSet<String>()));
                if (!o.remove(name)) o.add(name);
                p.edit().putStringSet("open", o).apply();
                focusTool = "tool:folder:" + name;
                renderTools();
            }
        });
        toolsBox.addView(dpad(row, INK, "tool:folder:" + name));
    }

    /** A tool inside an open folder, set in a little. */
    private View indent(View row) {
        row.setPadding((int) (14 * d), row.getPaddingTop(), row.getPaddingRight(), row.getPaddingBottom());
        return row;
    }

    private Runnable activity(final Class<?> cls) {
        return new Runnable() { public void run() { go(new Intent(LauncherActivity.this, cls)); } };
    }

    /** A TOOLS row for an installed app found by its name; left out if it isn't installed. */
    private void appTool(String name, String label) {
        String pkg = null;
        if (label.equals("camera")) {
            ResolveInfo ri = getPackageManager().resolveActivity(new Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), 0);
            if (ri != null && ri.activityInfo != null && !"android".equals(ri.activityInfo.packageName)) pkg = ri.activityInfo.packageName;
        }
        if (pkg == null) {
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(main, 0))
                if (ri.loadLabel(getPackageManager()).toString().toLowerCase(Locale.US).startsWith(label)) { pkg = ri.activityInfo.packageName; break; }
        }
        if (pkg == null) return;
        final String p = pkg;
        tool(name, "open ↗", new Runnable() { public void run() { launchPackage(p); } });
    }

    /** The summary at the end of a folding line's head ("W 3–2 @ CGY · next sat"). */
    private static String summaryOf(LinearLayout box) {
        if (box == null || box.getChildCount() == 0 || !(box.getChildAt(0) instanceof ViewGroup)) return "";
        ViewGroup head = (ViewGroup) box.getChildAt(0);
        View last = head.getChildAt(head.getChildCount() - 1);
        return last instanceof TextView ? ((TextView) last).getText().toString() : "";
    }

    /** Opens a folding line (hockey, F1, films, to do) unfolded, in a full-screen receipt sheet. */
    private Runnable sheetOpener(final String title, final LinearLayout box, final String kind) {
        return new Runnable() {
            public void run() {
                final SharedPreferences p = kind.equals("hockey") ? Hockey.prefs(LauncherActivity.this)
                        : kind.equals("f1") ? F1.prefs(LauncherActivity.this)
                        : kind.equals("films") ? Films.prefs(LauncherActivity.this)
                        : getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE);
                final String key = kind.equals("todo") ? "todo_open" : "open";
                p.edit().putBoolean(key, true).apply();
                rerender(kind);
                LinearLayout col = column();
                final android.app.Dialog dlg = openSheet(col);
                col.addView(sheetTitle(title));
                if (box.getParent() != null) ((ViewGroup) box.getParent()).removeView(box);
                col.addView(box);
                dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    public void onDismiss(android.content.DialogInterface di) {
                        if (box.getParent() != null) ((ViewGroup) box.getParent()).removeView(box);
                        p.edit().putBoolean(key, false).apply();
                        rerender(kind);
                        renderTools();
                        restorePlace();
                    }
                });
                showSheet(dlg, col);
            }
        };
    }

    private void rerender(String kind) {
        if (kind.equals("hockey")) renderHockey();
        else if (kind.equals("f1")) renderF1();
        else if (kind.equals("films")) renderFilms();
        else refreshTodos();
    }

    /** "f1 ........ next: Australian GP" with a seat for the raccoon, who brings that tool's prop. */
    private void tool(String name, String info, final Runnable open) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int v = (int) (3 * d);
        row.setPadding(0, v, 0, v);
        View seat = new View(this);
        seat.setTag(Raccoon.SEAT);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams((int) (30 * d), (int) (26 * d));
        cp.rightMargin = (int) (6 * d);
        row.addView(seat, cp);
        TextView l = make(13, INK);
        l.setText(name);
        TextView r = make(11.5f, FADE);
        r.setGravity(Gravity.END);
        r.setSingleLine(true);
        r.setEllipsize(TextUtils.TruncateAt.END);
        r.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.5f));
        r.setText(info == null ? "" : info);
        LinearLayout lr = leaderRow(l, r, 3);
        row.addView(lr, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { open.run(); } });
        toolsBox.addView(dpad(row, INK, "tool:" + name));
    }

    /** APPS page top: the 4 apps you've used most today, so they're one tap away. */
    private void refreshUsed() {
        if (usedBox == null) return;
        usedBox.removeAllViews();
        if (!Sections.on(this, "used")) return;
        int n = 0;
        for (ScreenTime.App a : screenApps) {
            if (n >= 4) break;
            final String pkg = a.pkg;
            if (getPackageManager().getLaunchIntentForPackage(pkg) == null) continue;
            if (n == 0) usedBox.addView(sectionLabel("MOST USED TODAY"));
            TextView l = make(13, INK);
            l.setText(a.label);
            TextView r = make(11.5f, FADE);
            r.setGravity(Gravity.END);
            r.setText(ScreenTime.format(a.ms));
            LinearLayout row = leaderRow(l, r, 6);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { openApp(pkg); }
            });
            usedBox.addView(dpad(row, INK, "used:" + pkg));
            n++;
        }
        if (n > 0) usedBox.addView(sectionLabel("ALL"));
    }

    // ---------------------------------------------------------------- TODAY: the week
    // ---------------------------------------------------------------- NHL
    /** TODAY: NHL scores, today then yesterday. Favourite teams (Config.NHL_FAVS) in bold. */
    private void renderHockey() {
        if (hockeyBox == null) return;
        Object focusTag = focusedTag();
        hockeyBox.removeAllViews();
        boolean any = Sections.on(this, "nhl") || Sections.on(this, "standings") || Sections.on(this, "leaders");
        if (!any) return;
        final SharedPreferences p = Hockey.prefs(this);
        String[] prev = null, now = null, next = null;
        for (String line : p.getString("oil", "").split("\n")) {
            int h = line.indexOf('#');
            if (h < 0) continue;
            String[] f = line.substring(h + 1).split("\\|", -1);
            if (f.length < 8) continue;
            String which = line.substring(0, h);
            if (which.equals("PREV")) prev = f; else if (which.equals("TODAY")) now = f; else if (which.equals("NEXT")) next = f;
        }
        final boolean open = p.getBoolean("open", false);

        // The fold: "HOCKEY ▸ ——— W 3–2 @ CGY · next sat"  (tap to open / close, long-press to update)
        LinearLayout head = lineHead("hockey", open ? "HOCKEY ▾" : "HOCKEY ▸", hockeySummary(prev, now, next), null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                p.edit().putBoolean("open", !open).apply();
                renderHockey();
                if (!open) Anim.lines(hockeyBox, 1);
            }
        });
        head.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {
                Toast.makeText(LauncherActivity.this, "Updating hockey…", Toast.LENGTH_SHORT).show();
                Hockey.refresh(LauncherActivity.this, new Runnable() {
                    public void run() { handler.post(new Runnable() { public void run() { renderHockey(); } }); }
                });
                return true;
            }
        });
        hockeyBox.addView(dpad(head, INK, "nhl:fold"));
        if (!open) { restoreFocus(focusTag); return; }

        if (Sections.on(this, "nhl")) {
            if (prev == null && now == null && next == null) {
                hockeyBox.addView(row(p.getLong("at", 0) == 0 ? "games appear once you're online" : "no games scheduled", ""));
            }
            String[][] games = {prev, now, next};
            String[] labels = {"last", "today", "next"};
            for (int k = 0; k < 3; k++) {
                String[] f = games[k];
                if (f == null) continue;
                hockeyBox.addView(oilRow(labels[k], f));
                String det = p.getString("det:" + f[6], "");
                if (k < 2 && !det.isEmpty()) hockeyBox.addView(gameDetails(det, f[0]));
            }
        }
        renderStandings(p);
        renderLeaders(p);
        restoreFocus(focusTag);
    }

    // ---------------------------------------------------------------- F1
    /** TODAY, under hockey: "F1 ▸ ——— next: Australian GP · sun 8 mar" folding open to the details. */
    // ---- the mixtape: Sundays, the week's top 10 printed as a cassette insert
    private void renderMixtapeRow() {
        if (mixtapeBox == null) return;
        mixtapeBox.removeAllViews();
        long now = System.currentTimeMillis();
        if (!Sections.on(this, "mixtape") || !Mixtape.showing(now)) return;
        long from = Mixtape.weekStart(now);
        List<Mixtape.Track> top = Mixtape.top(this, from, from + 7 * Mixtape.DAY, 10);
        if (top.size() < 3) return;
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        TextView a = make(13, INK);
        a.setText("▮▮ mixtape · wk " + Mixtape.week(from));
        r.addView(a);
        View lead = new DashDivider(this, d, FADE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (6 * d), 1f);
        lp.setMargins((int) (8 * d), (int) (3 * d), (int) (8 * d), 0);
        r.addView(lead, lp);
        TextView b = make(10.5f, INK);
        b.setTypeface(Fonts.monoBold(this));
        b.setLetterSpacing(0.15f);
        b.setText(top.size() + " SONGS");
        r.addView(b);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { showMixtape(); }
        });
        mixtapeBox.addView(dpad(r, INK, "today:mixtape"));
    }

    /** The cassette insert: title, the week, side A (1-5) and side B (6-10), each with its cover in dots. */
    private void showMixtape() {
        final long now = System.currentTimeMillis();
        final long from = Mixtape.showing(now) ? Mixtape.weekStart(now) : Mixtape.weekStart(now) + 7 * Mixtape.DAY;
        final long to = Mixtape.showing(now) ? from + 7 * Mixtape.DAY : now;          // midweek: this week so far
        final List<Mixtape.Track> top = Mixtape.top(this, from, to, 10);
        final int plays = Mixtape.plays(this, from, to);
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Light_NoTitleBar_Fullscreen);
        Contrast.watch(dlg.getWindow());
        final LinearLayout col = column();
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(col);
        dlg.setContentView(pad(sv));

        TextView kick = make(9, FADE);
        kick.setLetterSpacing(0.3f);
        kick.setGravity(Gravity.CENTER);
        SimpleDateFormat f = new SimpleDateFormat("d MMM", Locale.US);
        kick.setText(("C-60  ·  WK " + Mixtape.week(from) + "  ·  " + f.format(new Date(from)) + " – "
                + f.format(new Date(to - 1))).toUpperCase(Locale.US));
        col.addView(kick);
        TextView title = make(30, INK);
        title.setTypeface(Fonts.display(this));
        title.setGravity(Gravity.CENTER);
        title.setText(Mixtape.showing(now) ? "Mixtape" : "So far");
        col.addView(title);
        col.addView(redRule());
        if (top.isEmpty()) {
            TextView t = make(11.5f, FADE);
            t.setText("nothing played yet this week");
            t.setPadding(0, (int) (10 * d), 0, 0);
            col.addView(t);
        }
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        for (int i = 0; i < top.size(); i++) {
            if (i == 0 || i == 5) list.addView(sectionLabel(i == 0 ? "SIDE A" : "SIDE B"));
            final Mixtape.Track t = top.get(i);
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
            TextView n = make(11, FADE);
            n.setText(String.format(Locale.US, "%02d", i + 1));
            r.addView(n, new LinearLayout.LayoutParams((int) (24 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
            android.widget.ImageView art = new android.widget.ImageView(this);
            art.setTag("cover");
            art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            art.setBackground(border(1f));
            int ap = (int) (1.5f * d);
            art.setPadding(ap, ap, ap, ap);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d));
            alp.rightMargin = (int) (10 * d);
            r.addView(art, alp);
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView tt = make(12.5f, INK);
            tt.setSingleLine(true);
            tt.setEllipsize(TextUtils.TruncateAt.END);
            tt.setText(t.title);
            words.addView(tt);
            TextView aa = make(10, FADE);
            aa.setSingleLine(true);
            aa.setEllipsize(TextUtils.TruncateAt.END);
            aa.setText(t.artist);
            words.addView(aa);
            r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView x = make(10.5f, INK);
            x.setTypeface(Fonts.monoBold(this));
            x.setText("×" + t.plays);
            x.setPadding((int) (8 * d), 0, 0, 0);
            r.addView(x);
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { dlg.dismiss(); playSong(t); }
            });
            list.addView(dpad(r, INK, "mix:" + i));
        }
        View cut = new DashDivider(this, d, FADE);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * d));
        cp.setMargins(0, (int) (10 * d), 0, (int) (4 * d));
        col.addView(cut, cp);
        TextView foot = make(9, FADE);
        foot.setLetterSpacing(0.2f);
        foot.setGravity(Gravity.CENTER);
        foot.setText(plays + " PLAYS  ·  PRESS A SONG TO PLAY");
        col.addView(foot);
        rememberPlace();
        dlg.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {   // Back: right where you were
            public void onCancel(android.content.DialogInterface di) { restorePlace(); }
        });
        dlg.show();
        Anim.feedIn(col);
        if (list.getChildCount() > 1) list.getChildAt(1).requestFocus();

        new Thread(new Runnable() {                              // covers, printed in dots, as they're ready
            public void run() {
                for (int i = 0; i < top.size(); i++) {
                    Bitmap src = Mixtape.cover(LauncherActivity.this, top.get(i));
                    final Bitmap dots = src == null ? null : NowPlaying.print(src, null, 44, 3);
                    final int k = i;
                    if (dots == null) continue;
                    handler.post(new Runnable() {
                        public void run() {
                            int row = 0;
                            for (int c = 0; c < list.getChildCount(); c++) {
                                View v = list.getChildAt(c);
                                if (!(v.getTag() instanceof String) || !((String) v.getTag()).startsWith("mix:")) continue;
                                if (row++ == k) {
                                    View art = v.findViewWithTag("cover");
                                    if (art instanceof android.widget.ImageView) {
                                        ((android.widget.ImageView) art).setImageBitmap(dots);
                                        Anim.printIn(art);
                                    }
                                }
                            }
                        }
                    });
                }
            }
        }).start();
    }

    /** Ask the app it was played in to play it again (Spotify takes a "play from search"). */
    private void playSong(Mixtape.Track t) {
        Intent i = new Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                .putExtra(android.app.SearchManager.QUERY, t.title + " " + t.artist)
                .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio")
                .putExtra(android.provider.MediaStore.EXTRA_MEDIA_TITLE, t.title)
                .putExtra(android.provider.MediaStore.EXTRA_MEDIA_ARTIST, t.artist)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (t.pkg != null && !t.pkg.isEmpty()) i.setPackage(t.pkg);
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(t.title + " " + t.artist)))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e2) {
                Toast.makeText(this, "Couldn't open it to play", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ---- the camera roll: recent photos and videos as a strip of film, printed in dots
    private static final int ROLL_ASK = 41, LOCATE_ASK = 42;

    private void renderRoll() {
        if (rollBox == null) return;
        if (!Sections.on(this, "roll")) { rollBox.removeAllViews(); rollSig = ""; return; }
        if (!Roll.allowed(this)) {
            if (rollSig.equals("ask")) return;
            rollSig = "ask";
            rollBox.removeAllViews();
            rollBox.addView(smallHead("ROLL", null));
            TextView t = make(11.5f, INK);
            t.setText("▸ let the roll see your photos");
            t.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (Build.VERSION.SDK_INT >= 23) requestPermissions(Roll.permissions(), ROLL_ASK);
                }
            });
            rollBox.addView(dpad(t, INK, "roll:ask"));
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                final List<Roll.Item> items = Roll.recent(LauncherActivity.this);
                StringBuilder sb = new StringBuilder();
                for (Roll.Item it : items) sb.append(it.video ? 'v' : 'i').append(it.id).append(',');
                final String sig = sb.toString();
                if (sig.equals(rollSig)) return;                       // nothing new: leave the strip be (e-ink)
                final List<Bitmap> pics = new ArrayList<Bitmap>();
                for (Roll.Item it : items) pics.add(Roll.print(LauncherActivity.this, it));
                handler.post(new Runnable() {
                    public void run() { showRoll(items, pics, sig); }
                });
            }
        }).start();
    }

    private void showRoll(List<Roll.Item> items, List<Bitmap> pics, String sig) {
        if (rollBox == null || !Sections.on(this, "roll")) return;
        Object focusTag = focusedTag();
        boolean fresh = !rollSig.isEmpty() && !rollSig.equals("ask");    // a new photo since the roll was last printed
        rollSig = sig;
        rollBox.removeAllViews();
        rollBox.addView(smallHead("ROLL", items.isEmpty() ? null : Roll.stamp(items.get(items.size() - 1)) + " – " + Roll.stamp(items.get(0))));
        if (items.isEmpty()) {
            TextView t = make(11.5f, FADE);
            t.setText("no photos yet");
            rollBox.addView(t);
            return;
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < items.size(); i++) {
            final Roll.Item it = items.get(i);
            Roll.Frame f = new Roll.Frame(this, d, pics.get(i), i + 1, it);
            f.setTag("roll:" + it.id);
            if (i == 0 && fresh) Anim.printIn(f);                     // the newest photo prints onto the roll
            f.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    try {
                        Intent v = new Intent(Intent.ACTION_VIEW).setDataAndType(it.uri, it.video ? "video/*" : "image/*")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(v);
                    } catch (Exception e) {
                        Toast.makeText(LauncherActivity.this, "No gallery app to open it", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            strip.addView(f);
        }
        hs.addView(strip);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = -(int) (4 * d);
        rollBox.addView(hs, lp);
        final List<Roll.Frame> movies = new ArrayList<Roll.Frame>();
        final List<Roll.Item> movieItems = new ArrayList<Roll.Item>();
        for (int i = 0; i < strip.getChildCount() && movies.size() < Roll.MOVING; i++) {
            if (items.get(i).video) { movies.add((Roll.Frame) strip.getChildAt(i)); movieItems.add(items.get(i)); }
        }
        if (!movies.isEmpty()) {                                       // videos: little flip-books, a frame a second
            new Thread(new Runnable() {
                public void run() {
                    for (int i = 0; i < movies.size(); i++) {
                        final Bitmap[] f = Roll.frames(LauncherActivity.this, movieItems.get(i));
                        final Roll.Frame fr = movies.get(i);
                        if (f != null) handler.post(new Runnable() { public void run() { fr.animate(f); } });
                    }
                }
            }).start();
        }
        TextView foot = make(8.5f, FADE);
        foot.setLetterSpacing(0.2f);
        foot.setText(items.size() + " FRAMES  ·  ◂ ▸ TO WIND");
        foot.setPadding(0, (int) (2 * d), 0, (int) (10 * d));
        rollBox.addView(foot);
        restoreFocus(focusTag);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == LOCATE_ASK && Directory.canLocate(this)) {            // run the last directory search again, from here
            Directory.freshen(this);
            if (nearShown == null) { renderNear(); return; }
            String last = Directory.prefs(this).getString("query", "");
            if (!last.isEmpty()) runNear(last, false);
        }
        if (code == ROLL_ASK) { rollSig = ""; renderRoll(); }
        if (code == PHONE_ASK && Phone.allowed(this)) showPhone();
    }

    private void renderF1() {
        if (f1Box == null) return;
        Object focusTag = focusedTag();
        f1Box.removeAllViews();
        if (!Sections.on(this, "f1")) return;
        final SharedPreferences p = F1.prefs(this);
        final boolean open = p.getBoolean("open", false);
        String[] n = p.getString("next", "").split("\\|", -1);
        boolean hasNext = n.length >= 8 && !n[0].isEmpty();
        String[] last = p.getString("last", "").split(";");
        String[] lh = last[0].split("\\|", -1);

        String sum;
        if (hasNext) {
            long race = F1.parse(n[4]);
            long days = (race - System.currentTimeMillis()) / 86400_000L;
            sum = F1.gp(n[0]) + " · " + (days <= 0 && race > System.currentTimeMillis() - 3 * 3600_000L
                    ? "today " + F1.local(race).replaceAll("^.*· ", "") : F1.shortDay(race));
        } else if (lh.length >= 3 && last.length > 1) {
            String[] win = last[1].split("\\|", -1);
            sum = F1.gp(lh[0]) + ": " + (win.length > 1 ? win[1] : "?") + " won" + (n.length >= 8 ? " · " + n[7] + " tba" : "");
        } else {
            sum = p.getLong("at", 0) == 0 ? "once you're online" : "";
        }

        LinearLayout head = lineHead("f1", open ? "F1 ▾" : "F1 ▸", sum, null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                p.edit().putBoolean("open", !open).apply();
                renderF1();
                if (!open) Anim.lines(f1Box, 1);
            }
        });
        head.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {
                Toast.makeText(LauncherActivity.this, "Updating F1…", Toast.LENGTH_SHORT).show();
                F1.refresh(LauncherActivity.this, new Runnable() {
                    public void run() { handler.post(new Runnable() { public void run() { renderF1(); } }); }
                });
                return true;
            }
        });
        f1Box.addView(dpad(head, INK, "f1:fold"));
        if (!open) { restoreFocus(focusTag); return; }

        // next race
        if (hasNext) {
            f1Box.addView(sectionLabel("NEXT · ROUND " + n[3] + (n[7].isEmpty() ? "" : " OF " + n[7])));
            TextView nm = make(13, INK);
            nm.setTypeface(Fonts.monoBold(this));
            nm.setText(F1.gp(n[0]));
            TextView where = make(11.5f, FADE);
            where.setGravity(Gravity.END);
            where.setText(n[1] + (n[2].isEmpty() ? "" : ", " + n[2]));
            f1Box.addView(leaderRow(nm, where, 3));
            if (F1.parse(n[6]) > 0) f1Box.addView(row("sprint", F1.local(F1.parse(n[6]))));
            if (F1.parse(n[5]) > 0) f1Box.addView(row("qualifying", F1.local(F1.parse(n[5]))));
            TextView rl = make(11.5f, FADE);
            rl.setText("race");
            TextView rv = make(11.5f, BLUE);
            rv.setTypeface(Fonts.monoBold(this));
            rv.setGravity(Gravity.END);
            rv.setText(F1.local(F1.parse(n[4])));
            f1Box.addView(leaderRow(rl, rv, 4));
        } else if (n.length >= 8) {
            f1Box.addView(sectionLabel("NEXT"));
            f1Box.addView(row(n[7] + " calendar", "not out yet"));
        }

        // last race podium
        if (lh.length >= 3 && last.length > 1) {
            f1Box.addView(sectionLabel("LAST · " + F1.gp(lh[0]).toUpperCase(Locale.US)));
            for (int i = 1; i < last.length; i++) {
                String[] f = last[i].split("\\|", -1);
                if (f.length < 5) continue;
                TextView l = make(11.5f, INK);
                SpannableString sp = new SpannableString(f[0] + "  " + f[2] + "  " + f[3]);
                sp.setSpan(new ForegroundColorSpan(FADE), sp.length() - f[3].length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (i == 1) sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0,
                        sp.length() - f[3].length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                l.setText(sp);
                TextView r = make(11.5f, FADE);
                r.setGravity(Gravity.END);
                r.setText(f[4]);
                f1Box.addView(leaderRow(l, r, 2));
            }
        }

        // drivers' championship
        String dr = p.getString("drivers", "");
        if (!dr.isEmpty()) {
            f1Box.addView(sectionLabel("DRIVERS"));
            for (String line : dr.split(";")) {
                String[] f = line.split("\\|", -1);
                if (f.length < 5) continue;
                TextView l = make(11.5f, INK);
                String team = "  " + f[2];
                SpannableString sp = new SpannableString(String.format(Locale.US, "%2s  %s", f[0], f[1]) + team);
                sp.setSpan(new ForegroundColorSpan(FADE), sp.length() - team.length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                l.setText(sp);
                TextView r = make(11.5f, INK);
                r.setGravity(Gravity.END);
                String wins = Integer.parseInt("0" + f[4].replaceAll("\\D", "")) > 0 ? "  " + f[4] + "w" : "";
                SpannableString rs = new SpannableString(f[3] + wins);
                if (!wins.isEmpty()) rs.setSpan(new ForegroundColorSpan(FADE), f[3].length(), rs.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                r.setText(rs);
                f1Box.addView(leaderRow(l, r, 2));
            }
        }
        restoreFocus(focusTag);
    }

    // ---------------------------------------------------------------- FILMS (friends on Letterboxd)
    /** TODAY, under F1: "FILMS ▸ ——— Sam ★★★★ Anora", folding open to what friends watched lately. */
    private void renderFilms() {
        if (filmsBox == null) return;
        Object focusTag = focusedTag();
        filmsBox.removeAllViews();
        if (!Sections.on(this, "films")) return;
        final SharedPreferences p = Films.prefs(this);
        final boolean open = p.getBoolean("open", false);
        final boolean none = !Films.setUp(this);
        final List<Films.Entry> feed = Films.load(this);

        String sum;
        if (none) sum = "add your username in setup";
        else if (feed.isEmpty()) sum = p.getLong("at", 0) == 0 ? "once you're online"
                : Films.friends(this).isEmpty() ? "can't see who you follow" : "nothing logged yet";
        else {
            Films.Entry e = feed.get(0);
            String st = Films.stars(e.stars);
            sum = first(e.who) + " " + (st.isEmpty() ? "·" : st) + " " + e.film;
            if (sum.length() > 30) sum = sum.substring(0, 29) + "…";
        }

        LinearLayout head = lineHead("films", open ? "FILMS ▾" : "FILMS ▸", sum, null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                if (none) { startActivity(new Intent(LauncherActivity.this, SettingsActivity.class)); return; }
                p.edit().putBoolean("open", !open).apply();
                renderFilms();
                if (!open) Anim.lines(filmsBox, 1);
            }
        });
        head.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {
                Toast.makeText(LauncherActivity.this, "Updating films…", Toast.LENGTH_SHORT).show();
                Films.refresh(LauncherActivity.this, new Runnable() {
                    public void run() { handler.post(new Runnable() { public void run() { renderFilms(); } }); }
                });
                return true;
            }
        });
        filmsBox.addView(dpad(head, INK, "films:fold"));
        if (!open || none) { restoreFocus(focusTag); return; }

        for (int i = 0; i < Math.min(10, feed.size()); i++) {
            final Films.Entry e = feed.get(i);
            if (i > 0) filmsBox.addView(new DashDivider(this, d, FADE),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (5 * d)));
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding(0, (int) (6 * d), 0, (int) (6 * d));

            TextView who = make(9, FADE);                      // KARSTEN ········ ★★★★ ♥ · tue
            who.setLetterSpacing(0.2f);
            who.setText(first(e.who).toUpperCase(Locale.US));
            TextView right = make(10.5f, INK);
            right.setGravity(Gravity.END);
            String st = Films.stars(e.stars) + (e.like ? " ♥" : "") + (e.rewatch ? " ↻" : "");
            SpannableString rs = new SpannableString(st.trim() + (st.trim().isEmpty() ? "" : " · ") + Films.when(e.watched));
            rs.setSpan(new ForegroundColorSpan(FADE), st.trim().length(), rs.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            right.setText(rs);
            r.addView(leaderRow(who, right, 0));

            TextView film = make(12.5f, INK);                  // The Odyssey  2026
            film.setTypeface(Fonts.monoBold(this));
            SpannableString fs = new SpannableString(e.film + (e.year > 0 ? "  " + e.year : ""));
            fs.setSpan(new ForegroundColorSpan(FADE), e.film.length(), fs.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            fs.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.NORMAL), e.film.length(), fs.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            film.setText(fs);
            r.addView(film);

            if (!e.review.isEmpty()) {                         // the first two lines of the review
                TextView rv = make(10.5f, FADE);
                rv.setMaxLines(2);
                rv.setEllipsize(TextUtils.TruncateAt.END);
                rv.setLineSpacing(0, 1.1f);
                rv.setText(e.spoilers ? "▸ spoilers · press to read" : "“" + e.review.replace("\n\n", " ") + "”");
                rv.setPadding(0, (int) (2 * d), 0, 0);
                r.addView(rv);
            }
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { showFilm(e); }
            });
            filmsBox.addView(dpad(r, INK, "film:" + e.user + ":" + e.at));
        }
        restoreFocus(focusTag);
    }

    /** "Karsten Smith" → "Karsten". */
    private static String first(String name) {
        String n = name.trim();
        int sp = n.indexOf(' ');
        return sp > 0 ? n.substring(0, sp) : n;
    }

    /** The whole review, printed: poster in dots, title, stars, and the words. */
    private void showFilm(final Films.Entry e) {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Light_NoTitleBar_Fullscreen);
        Contrast.watch(dlg.getWindow());
        final LinearLayout col = column();
        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(col);
        dlg.setContentView(pad(sv));

        TextView back = make(11.5f, INK);                      // a way out you can see and press, whatever the keys do
        back.setText("◂ BACK");
        back.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { dlg.dismiss(); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        col.addView(dpad(back, INK, "film:back"), blp);

        TextView kick = make(9, FADE);
        kick.setLetterSpacing(0.3f);
        kick.setGravity(Gravity.CENTER);
        kick.setText(("LETTERBOXD  ·  " + e.who + (e.watched.isEmpty() ? "" : "  ·  " + Films.when(e.watched)))
                .toUpperCase(Locale.US));
        col.addView(kick);

        final android.widget.ImageView art = new android.widget.ImageView(this);
        art.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);       // printed like an album cover
        art.setBackground(border(1f));
        int abp = (int) (3 * d);
        art.setPadding(abp, abp, abp, abp);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams((int) (180 * d), (int) (270 * d));
        ap.gravity = Gravity.CENTER_HORIZONTAL;
        ap.setMargins(0, (int) (12 * d), 0, (int) (6 * d));
        art.setVisibility(View.GONE);
        col.addView(art, ap);

        TextView title = make(24, INK);
        title.setTypeface(Fonts.display(this));
        title.setGravity(Gravity.CENTER);
        title.setText(e.film);
        col.addView(title);
        TextView sub = make(16, INK);
        sub.setGravity(Gravity.CENTER);
        String st = Films.stars(e.stars);
        sub.setText((e.year > 0 ? e.year + "   " : "") + st + (e.like ? "  ♥" : ""));
        col.addView(sub);
        if (e.rewatch) {
            TextView rw = make(9, FADE);
            rw.setLetterSpacing(0.3f);
            rw.setGravity(Gravity.CENTER);
            rw.setText("↻ REWATCH");
            col.addView(rw);
        }
        col.addView(redRule());

        final TextView words = make(12.5f, INK);
        words.setLineSpacing(0, 1.25f);
        words.setPadding(0, (int) (10 * d), 0, (int) (6 * d));
        if (e.review.isEmpty()) {
            words.setTextColor(FADE);
            words.setText(st.isEmpty() ? "watched, no words" : "no review, just the stars");
            col.addView(words);
        } else if (e.spoilers) {                               // hidden until you ask
            TextView warn = make(11.5f, INK);
            warn.setText("▸ this review has spoilers · press to read");
            warn.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
            warn.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    x.setVisibility(View.GONE);
                    words.setText(e.review);
                    words.setVisibility(View.VISIBLE);
                    sv.requestFocus();
                }
            });
            col.addView(dpad(warn, INK, "film:spoil"));
            words.setVisibility(View.GONE);
            col.addView(words);
        } else {
            words.setText(e.review);
            col.addView(words);
        }

        View cut = new DashDivider(this, d, FADE);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * d));
        cp.setMargins(0, (int) (10 * d), 0, (int) (4 * d));
        col.addView(cut, cp);
        TextView foot = make(9, FADE);
        foot.setLetterSpacing(0.2f);
        foot.setGravity(Gravity.CENTER);
        foot.setText("▴▾ READ  ·  ◂ OR OK: BACK");
        col.addView(foot);
        sv.setFocusable(true);                                 // so the d-pad scrolls the words
        final String rowTag = "film:" + e.user + ":" + e.at;
        dlg.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface di, int code, KeyEvent k) {
                View f = dlg.getCurrentFocus();
                boolean onWords = f == null || f == sv || "film:back".equals(f.getTag());
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_DPAD_LEFT
                        || (onWords && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER))) {
                    // back, ◂ or OK: to the list, nowhere else (closes on release, so the key doesn't reach the page)
                    if (k.getAction() == KeyEvent.ACTION_UP && !k.isCanceled()) di.dismiss();
                    return true;
                }
                return false;
            }
        });
        rememberPlace();
        savedFocus = rowTag;                                    // the film you opened, still picked
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) { restorePlace(); }
        });
        dlg.show();
        Anim.feedIn(col);
        sv.requestFocus();

        new Thread(new Runnable() {                            // the poster, printed in dots
            public void run() {
                Bitmap src = Films.poster(LauncherActivity.this, e);
                final Bitmap dots = src == null ? null : NowPlaying.print(src, null, 120, 4);   // as fine as the album art
                if (dots == null) return;
                handler.post(new Runnable() {
                    public void run() { art.setImageBitmap(dots); art.setVisibility(View.VISIBLE); Anim.printIn(art); }
                });
            }
        }).start();
    }

    /** One line for the folded header: today's game if there is one, else the last result and when's next. */
    private String hockeySummary(String[] prev, String[] now, String[] next) {
        if (now != null) {
            if (now[5].equals("L")) return now[0] + " " + now[1] + "–" + now[3] + " " + now[2] + " · " + now[4];
            if (now[5].equals("F")) return result(now);
            return "tonight " + now[4] + " " + opponent(now);
        }
        String s = prev != null ? result(prev) : "";
        if (next != null) s += (s.isEmpty() ? "" : " · ") + "next " + shortDay(next[7]);
        return s;
    }

    /** "W 3–2 @ CGY" from the favourite team's side. */
    private String result(String[] f) {
        boolean favAway = isFav(f[0]);
        int us = parseIntSafe(favAway ? f[1] : f[3], 0), them = parseIntSafe(favAway ? f[3] : f[1], 0);
        String ot = f[4].endsWith("/ot") ? " ot" : f[4].endsWith("/so") ? " so" : "";
        return (us > them ? "W " : "L ") + us + "–" + them + ot + " " + opponent(f);
    }

    /** "@ CGY" (away) or "vs CGY" (home). */
    private String opponent(String[] f) {
        return isFav(f[0]) ? "@ " + f[2] : "vs " + f[0];
    }

    private String shortDay(String ymd) {
        try {
            Date dt = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(ymd);
            return new SimpleDateFormat("EEE d MMM", Locale.US).format(dt).toLowerCase(Locale.US);
        } catch (Exception e) {
            return ymd;
        }
    }

    /** "last   EDM 3 @ CGY 2 ...... final · thu 10 dec" */
    private View oilRow(String label, String[] f) {
        boolean upcoming = f[5].equals("U"), live = f[5].equals("L");
        TextView l = make(11.5f, INK);
        String game = upcoming
                ? String.format(Locale.US, "%-3s     @  %-3s", f[0], f[2])
                : String.format(Locale.US, "%-3s %2s  @  %-3s %2s", f[0], f[1], f[2], f[3]);
        SpannableString sp = new SpannableString(String.format(Locale.US, "%-6s", label) + game);
        sp.setSpan(new ForegroundColorSpan(FADE), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(BLUE), 6, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 6, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        l.setText(sp);
        TextView r = make(11.5f, live ? RED : upcoming ? INK : FADE);
        if (live) r.setTypeface(Fonts.monoBold(this));
        r.setGravity(Gravity.END);
        String when = label.equals("today") ? (upcoming ? "tonight · " + f[4] : f[4])
                : upcoming ? shortDay(f[7]) + " · " + f[4]
                : shortDay(f[7]) + (f[4].endsWith("/ot") ? " · ot" : f[4].endsWith("/so") ? " · so" : "");
        r.setText(when);
        return leaderRow(l, r, 3);
    }

    /** Wild-card standings: each division's top 3, then the wild-card race with a cut line after 2. */
    private void renderStandings(SharedPreferences p) {
        if (!Sections.on(this, "standings")) return;
        boolean westFirst = !Config.NHL_CONF.equalsIgnoreCase("E");
        for (String conf : westFirst ? new String[]{"W", "E"} : new String[]{"E", "W"}) {
            String st = p.getString("standings_" + conf, "");
            if (!st.isEmpty()) renderConference(conf.equals("W") ? "WEST · STANDINGS" : "EAST · STANDINGS", st);
        }
    }

    private void renderConference(String title, String st) {
        hockeyBox.addView(sectionLabel(title));
        String group = "";
        for (String line : st.split(";")) {
            String[] f = line.split("\\|", -1);
            if (f.length < 6) continue;
            if (!f[0].equals(group)) {
                group = f[0];
                TextView g = make(9, FADE);
                g.setLetterSpacing(0.25f);
                g.setText(group);
                g.setPadding(0, (int) (8 * d), 0, (int) (2 * d));
                hockeyBox.addView(g);
            }
            boolean fav = isFav(f[2]);
            TextView l = make(11.5f, fav ? BLUE : INK);
            if (fav) l.setTypeface(Fonts.monoBold(this));
            l.setText(String.format(Locale.US, "%2s  %s", f[1], f[2]));
            TextView r = make(11.5f, fav ? BLUE : INK);
            r.setGravity(Gravity.END);
            String rest = "  " + f[5] + "  " + f[4] + "gp";
            SpannableString sp = new SpannableString(f[3] + " pts" + rest);
            sp.setSpan(new ForegroundColorSpan(FADE), sp.length() - rest.length(), sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            r.setText(sp);
            hockeyBox.addView(leaderRow(l, r, 2));
            if (group.equals("WILD CARD") && f[1].equals("2")) {            // the playoff line
                TextView cut = make(8.5f, RED);
                cut.setLetterSpacing(0.2f);
                cut.setGravity(Gravity.CENTER);
                cut.setText("- - - - - - - -  PLAYOFF LINE  - - - - - - - -");
                cut.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
                hockeyBox.addView(cut);
            }
        }
    }

    /** NHL top 10 in points: " 1  mcdavid  EDM ......... 52" */
    private void renderLeaders(SharedPreferences p) {
        String ld = p.getString("leaders", "");
        if (ld.isEmpty() || !Sections.on(this, "leaders")) return;
        hockeyBox.addView(sectionLabel("NHL · POINTS"));
        int i = 1;
        for (String line : ld.split(";")) {
            String[] f = line.split("\\|", -1);
            if (f.length < 3) continue;
            boolean fav = isFav(f[1]);
            TextView l = make(11.5f, fav ? BLUE : INK);
            if (fav) l.setTypeface(Fonts.monoBold(this));
            l.setText(String.format(Locale.US, "%2d  %s  ", i++, f[0]));
            TextView team = make(11.5f, FADE);
            team.setText(f[1]);
            LinearLayout left = new LinearLayout(this);
            left.addView(l);
            left.addView(team);
            TextView r = make(11.5f, fav ? BLUE : INK);
            r.setGravity(Gravity.END);
            r.setText(f[2]);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, (int) (2 * d), 0, (int) (2 * d));
            row.addView(left);
            LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lead.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
            row.addView(new DottedLeader(this, d), lead);
            row.addView(r);
            hockeyBox.addView(row);
        }
    }

    /**
     * Under an Oilers game: who got points for each team (favourite first) and both goalies' saves.
     *   EDM   mcdavid 1g 2a · draisaitl 2g
     *   CGY   kadri 1g
     *   SV    skinner 28/30 · markstrom 31/35
     */
    private View gameDetails(String det, String awayTeam) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (10 * d), 0, 0, (int) (6 * d));
        List<String> lines = new ArrayList<String>(java.util.Arrays.asList(det.split("\n")));
        Collections.sort(lines, new Comparator<String>() {             // favourite team, other team, saves
            public int compare(String a, String b) { return rank(a) - rank(b); }
            int rank(String l) { return l.startsWith("SV=") ? 2 : isFav(l.split("=", 2)[0]) ? 0 : 1; }
        });
        for (String line : lines) {
            String[] kv = line.split("=", 2);
            if (kv.length < 2 || kv[1].isEmpty()) continue;
            String head = kv[0].equals("SV") ? "SV " : kv[0];
            String body = kv[1].replace(",", " · ");
            SpannableString sp = new SpannableString(head + "  " + body);
            sp.setSpan(new ForegroundColorSpan(isFav(kv[0]) ? BLUE : INK), 0, head.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, head.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView t = make(10.5f, FADE);
            t.setText(sp);
            t.setPadding(0, (int) (1 * d), 0, (int) (1 * d));
            box.addView(t);
        }
        return box;
    }

    private static boolean isFav(String team) {
        for (String t : Config.NHL_FAVS) if (t.equalsIgnoreCase(team)) return true;
        return false;
    }

    // ---------------------------------------------------------------- to do + timers
    /** TODAY page "TO DO": tap to tick, long-press to delete, "+ add" to write one. */
    private void refreshTodos() {
        if (todoBox == null) return;
        todoBox.removeAllViews();
        if (!Sections.on(this, "todo")) return;
        List<Todos.Item> items = Todos.load(this);
        int left = 0;
        for (Todos.Item it : items) if (!it.done) left++;
        final SharedPreferences lp = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE);
        final boolean open = lp.getBoolean("todo_open", false);
        String sum = items.isEmpty() ? "add one" : left == 0 ? "all done" : left + " left";
        LinearLayout head = lineHead("todo", open ? "TO DO ▾" : "TO DO ▸", sum, null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                if (items0(LauncherActivity.this)) { askTodo(); return; }
                lp.edit().putBoolean("todo_open", !open).apply();
                refreshTodos();
                if (!open) Anim.lines(todoBox, 1);
            }
        });
        todoBox.addView(dpad(head, INK, "todo:fold"));
        if (!open) return;
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            Todos.Item it = items.get(i);
            final String text = it.text;
            final boolean done = it.done, memo = text.startsWith(MemoActivity.TODO_PREFIX);
            TextView t = make(13, it.done ? FADE : INK);
            t.setText(it.text);
            t.setLineSpacing(0, 1.1f);
            if (it.done) t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            LinearLayout r = todoLine(it.done ? "■" : "□", it.done ? FADE : INK, t);
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (memo && !done) {                       // a voice memo: OK plays it; DONE on the memo page ticks it
                        go(new Intent(LauncherActivity.this, MemoActivity.class).putExtra("play", text));
                        return;
                    }
                    Todos.toggle(LauncherActivity.this, idx);
                    refreshHome();
                }
            });
            r.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View x) {
                    Todos.remove(LauncherActivity.this, idx);
                    Toast.makeText(LauncherActivity.this, "Deleted", Toast.LENGTH_SHORT).show();
                    refreshHome();
                    return true;
                }
            });
            todoBox.addView(dpad(r, INK, "todo:" + i));
        }
        TextView add = make(13, RED);
        add.setTypeface(Fonts.monoBold(this));
        add.setText("add");
        LinearLayout r = todoLine("+", RED, add);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { askTodo(); }
        });
        todoBox.addView(dpad(r, RED, "todo:add"));
    }

    /** A to-do line: the box in its own column, so a long to-do wraps under its words, not under the box. */
    private LinearLayout todoLine(String box, int colour, TextView text) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        int v = (int) (7 * d);                                         // the same rhythm as the rest of the desk
        r.setPadding(0, v, 0, v);
        TextView b = make(13, colour);
        b.setText(box);
        if (colour == RED) b.setTypeface(Fonts.monoBold(this));
        r.addView(b, new LinearLayout.LayoutParams((int) (24 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    private void askTodo() {
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setTypeface(Fonts.mono(this));
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        in.setHint("to do…");
        in.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("To do")
                .setView(in)
                .setPositiveButton("Add", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface di, int w) {
                        Todos.add(LauncherActivity.this, in.getText().toString());
                        refreshHome();
                    }
                })
                .setNegativeButton("Cancel", null)
                .create();
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                Todos.add(LauncherActivity.this, in.getText().toString());
                dlg.dismiss();
                refreshHome();
                return true;
            }
        });
        pinTop(dlg);
        dlg.show();
        in.requestFocus();
    }

    /** Home line under the clock: "-14° ❄ LIGHT SNOW · 60% SNOW" (tap: weather page). */
    private void refreshGlance() {
        renderChurch();
        if (Sections.on(this, "daylight")) {
            daylightView.setText(Daylight.line(java.util.Calendar.getInstance(), Config.LATITUDE));
            daylightView.setVisibility(View.VISIBLE);
        } else daylightView.setVisibility(View.GONE);
        SharedPreferences p = Weather.prefs(this);
        if (p.getLong("at", 0) == 0 || !Sections.on(this, "glance")) { glanceView.setVisibility(View.GONE); return; }
        int code = p.getInt("code", -1), pop = p.getInt("pop", 0);
        String g = p.getInt("temp", 0) + "° " + Weather.symbol(code) + " " + Weather.condition(code);
        int feels = p.getInt("feels", 0), temp = p.getInt("temp", 0);
        if (feels <= -20 || temp - feels >= 8) g += " · FEELS " + feels + "°";
        if (pop >= 30) g += " · " + pop + "% " + (p.getInt("hi", 0) <= 0 ? "SNOW" : "RAIN");
        // and when it gets dark, while it's still light out
        String sunset = p.getString("sunset", "");
        String nowHm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
        if (sunset.length() == 5 && nowHm.compareTo(sunset) < 0) {
            String shown = sunset;
            if (!Config.CLOCK_24H) {
                int hh = parseIntSafe(sunset.substring(0, 2), 0);
                shown = (hh % 12 == 0 ? 12 : hh % 12) + sunset.substring(2);
            }
            g += " · DARK " + shown;
        }
        glanceView.setText(g.toUpperCase(Locale.US));
        PixelIcons.apply(glanceView);
        glanceView.setVisibility(View.VISIBLE);
    }

    /**
     * Under the song: how far into the album you are today. "ALBUM ●●●●○○○ 4 OF 10 · 3 MORE TO COUNT", then
     * "✓ WHOLE ALBUM" once 70% of its songs are heard. The song count is looked up once, in the background.
     */
    private String albumAsked = "";
    private static final int R_ESSAY = 0x7f0f0e55;                  // a view tag key (any id-shaped int)

    private void albumLine(final MediaController mc) {
        org.json.JSONObject pr = Albums.progress(this, mc);
        if (pr == null) return;
        final String album = pr.optString("album"), artist = pr.optString("artist");
        if (pr.optInt("of") == 0 && !albumAsked.equals(album)) {
            albumAsked = album;
            final Context app = getApplicationContext();
            new Thread(() -> { if (Albums.total(app, album, artist, 0, true) > 0) handler.post(this::refreshMedia); }, "album-n").start();
        }
        int heard = pr.optInt("heard"), need = pr.optInt("need"), of = pr.optInt("of");
        StringBuilder s = new StringBuilder();
        if (pr.optBoolean("counted")) s.append("✓ WHOLE ALBUM · ").append(heard).append(of > 0 ? " OF " + of : "").append(" SONGS");
        else {
            s.append("ALBUM ");
            int dots = of > 0 ? of : need;
            for (int i = 0; i < Math.min(dots, 20); i++) s.append(i < heard ? '●' : i < need ? '○' : '·');
            int left = need - heard;
            s.append("  ").append(left).append(left == 1 ? " MORE SONG" : " MORE SONGS").append(" TO COUNT");
        }
        TextView t = make(8.5f * HOME_K, pr.optBoolean("counted") ? INK : FADE);
        t.setText(s);
        t.setLetterSpacing(0.12f);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        mediaBox.addView(t);
    }

    /** The season of the church year, its colour as a dot; great days in ink. */
    private void renderChurch() {
        if (churchView == null) return;
        String rest = "";                                      // (the Sabbath line is gone from the home screen: room for the rest)
        if (!Sections.on(this, "churchyear")) {
            churchView.setText(rest.trim());
            churchView.setVisibility(rest.isEmpty() ? View.GONE : View.VISIBLE);
            return;
        }
        Liturgy.Day l = Liturgy.today();
        ChurchActivity.Saint st = ChurchActivity.today(this);
        String line = l.line + (st == null || l.feast ? "" : " · " + st.name.toUpperCase(Locale.US));
        android.text.SpannableString sp = new android.text.SpannableString(rest + "● " + line);
        int at = rest.length();
        if (at > 0) sp.setSpan(new android.text.style.ForegroundColorSpan(INK), 0, at, 0);
        sp.setSpan(new android.text.style.ForegroundColorSpan(l.colour), at, at + 1, 0);
        if (l.feast) sp.setSpan(new android.text.style.ForegroundColorSpan(INK), at + 2, sp.length(), 0);
        churchView.setText(sp);
        churchView.setVisibility(View.VISIBLE);
    }

    /** A red line on HOME on a night worth stepping outside for. */
    private void renderSky() {
        String s = Sections.on(this, "aurora") ? SkyWatch.tonight(this) : null;
        skyView.setText(s == null ? "" : s);
        skyView.setVisibility(s == null ? View.GONE : View.VISIBLE);
    }

    private String birthdaysShown = "";
    private String checkinAsked = "";

    /** "YESTERDAY · CHECK IN ▸" on HOME while it's still to answer. */
    private void renderCheckin() {
        int n = Checkin.onPhone(this).size();                          // days handed to the computer aren't asked here
        if (n > 0) {
            checkinView.setText(n > 1 ? "CHECK IN · " + n + " DAYS TO CATCH UP ▸" : "YESTERDAY · CHECK IN ▸");
            checkinView.setVisibility(View.VISIBLE);
            return;
        }
        checkinView.setTag(R_ESSAY, null);                             // no habit reminders on HOME: the weekend essay only
        org.json.JSONObject es = Sections.on(this, "essaynudge") ? Essays.nudge(this) : null;
        if (es == null) { checkinView.setVisibility(View.GONE); return; }
        checkinView.setText(es.optString("line"));
        checkinView.setTag(R_ESSAY, es.optString("url"));
        checkinView.setVisibility(View.VISIBLE);
    }

    /** This week's birthdays from contacts; today's in red. OK opens the person, ready to call or text. */
    private void renderBirthdays() {
        java.util.List<Birthdays.One> list = Sections.on(this, "birthdays") ? Birthdays.soon(this, 7) : new java.util.ArrayList<Birthdays.One>();
        StringBuilder key = new StringBuilder();
        for (Birthdays.One o : list) key.append(o.id).append(o.inDays).append(';');
        if (key.toString().equals(birthdaysShown)) return;          // unchanged: leave focus alone
        birthdaysShown = key.toString();
        birthdayBox.removeAllViews();
        int shown = 0;
        for (final Birthdays.One o : list) {
            if (++shown > 3) break;
            TextView t = make(9.5f * HOME_K, o.inDays == 0 ? RED : FADE);
            t.setLetterSpacing(0.2f);
            t.setGravity(Gravity.CENTER);
            if (o.inDays == 0) t.setTypeface(Fonts.monoBold(this));
            t.setText("BIRTHDAY · " + o.line());
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    go(new Intent(LauncherActivity.this, ContactsActivity.class).putExtra("id", o.id));
                }
            });
            dpad(t, o.inDays == 0 ? RED : INK, "birthday:" + o.id);
            birthdayBox.addView(t);
        }
    }

    /** "FOCUS · MIN  25 · 50 · 90": Do Not Disturb for that long, then back on by itself. */
    private View focusRow() {
        return boxRow("FOCUS · NO PINGS · MIN", Config.FOCUS, new IntAction() {
            public void run(int min) {
                if (!Focus.allowed(LauncherActivity.this)) {
                    Toast.makeText(LauncherActivity.this, "Allow phonesmart, then tap again", Toast.LENGTH_LONG).show();
                    go(new Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                    return;
                }
                Focus.start(LauncherActivity.this, min);
                Toast.makeText(LauncherActivity.this, "Focus: " + min + " min, no notifications", Toast.LENGTH_SHORT).show();
                refreshHome();
                if (homeScroll != null) homeScroll.snapTo(0);
            }
        }, "focus:");
    }

    /** "wifi · sound · bluetooth · data": Android's quick panels, without digging through Settings. */
    private View quickRow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        final String[][] items = {
                {"wifi", "android.settings.panel.action.WIFI", android.provider.Settings.ACTION_WIFI_SETTINGS},
                {"sound", "android.settings.panel.action.VOLUME", android.provider.Settings.ACTION_SOUND_SETTINGS},
                {"bt", android.provider.Settings.ACTION_BLUETOOTH_SETTINGS, android.provider.Settings.ACTION_BLUETOOTH_SETTINGS},
                {"data", "android.settings.panel.action.INTERNET_CONNECTIVITY", android.provider.Settings.ACTION_WIRELESS_SETTINGS},
                {"ink", "", ""},
                {"torch", "", ""},
        };
        for (final String[] it : items) {
            if (it[0].equals("torch") && !Sections.on(this, "torch")) continue;
            TextView t = make(11.5f, INK);
            t.setGravity(Gravity.CENTER);
            t.setText(it[0]);
            int v = (int) (7 * d);
            t.setPadding(0, v, 0, v);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (it[0].equals("ink")) { inkFlash(); return; }
                    if (it[0].equals("torch")) { setTorch(!torchOn); return; }
                    Intent panel = new Intent(Build.VERSION.SDK_INT >= 29 ? it[1] : it[2]);
                    go(panel.resolveActivity(getPackageManager()) != null ? panel : new Intent(it[2]));
                }
            });
            t.setText("[" + it[0] + "]");
            t.setSingleLine(true);                                  // "[sound]" never breaks onto a second line
            dpad(t, INK, "quick:" + it[0]);
            // each button gets its own text's width, and the spare room is shared out
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins((int) (1 * d), 0, (int) (1 * d), 0);
            r.addView(t, lp);
        }
        box.addView(r);
        return box;
    }

    /**
     * QUICK "ink": flash the whole screen black, then white, then back, which makes an e-ink
     * screen do a full refresh and clears the ghosting left by earlier pages.
     */
    private void inkFlash() {
        final ViewGroup stage = (ViewGroup) getWindow().getDecorView().findViewById(android.R.id.content);
        final View cover = new View(this);
        cover.setBackgroundColor(0xFF000000);
        stage.addView(cover, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handler.postDelayed(new Runnable() { public void run() { cover.setBackgroundColor(0xFFFFFFFF); } }, 180);
        handler.postDelayed(new Runnable() { public void run() { stage.removeView(cover); } }, 360);
    }

    private interface IntAction { void run(int n); }

    /** A labelled row of boxed numbers (timers, focus). */
    private View boxRow(String label, int[] values, final IntAction action, String tagPrefix) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(sectionLabel(label));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        for (final int n : values) {
            TextView t = make(13, INK);
            t.setTypeface(Fonts.monoBold(this));
            t.setGravity(Gravity.CENTER);
            t.setText("[ " + n + " ]");
            int v = (int) (7 * d);
            t.setPadding(0, v, 0, v);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { action.run(n); }
            });
            dpad(t, INK, tagPrefix + n);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins((int) (2 * d), 0, (int) (2 * d), 0);
            r.addView(t, lp);
        }
        box.addView(r);
        return box;
    }

    // ---------------------------------------------------------------- ALARM
    /** DESK: "next ....... tue 6:30" and [6:00] [6:30] [7:00] [7:30] [+8h], set in the clock app without opening it. */
    private void renderAlarm() {
        if (alarmBox == null) return;
        Object focusTag = focusedTag();
        alarmBox.removeAllViews();
        if (!Sections.on(this, "alarm")) return;
        alarmBox.addView(sectionLabel("ALARM"));
        AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
        AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
        TextView l = make(11.5f, FADE);
        l.setText("next");
        TextView r = make(11.5f, INK);
        r.setTypeface(Fonts.monoBold(this));
        r.setGravity(Gravity.END);
        r.setText(next == null ? "none set" : alarmWhen(next.getTriggerTime()));
        LinearLayout row = leaderRow(l, r, 6);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { openClock(); }                  // all your alarms, in the clock app
        });
        if (next != null) row.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {                          // hold: skip the next one
                if (Sections.on(LauncherActivity.this, "ownapps")) { openClock(); return true; }
                try {
                    startActivity(new Intent(AlarmClock.ACTION_DISMISS_ALARM)
                            .putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT));
                } catch (Exception e) { openClock(); }
                return true;
            }
        });
        alarmBox.addView(dpad(row, INK, "alarm:next"));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        String[] all = new String[Config.ALARMS.length + 1];
        System.arraycopy(Config.ALARMS, 0, all, 0, Config.ALARMS.length);
        all[all.length - 1] = "+8h";
        for (final String a : all) {
            TextView t = make(13, INK);
            t.setTypeface(Fonts.monoBold(this));
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setText("[" + a + "]");
            int v = (int) (7 * d);
            t.setPadding(0, v, 0, v);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    int h, m;
                    if (a.startsWith("+")) {                                // 8 hours from now, to the next 5 minutes
                        java.util.Calendar c = java.util.Calendar.getInstance();
                        c.add(java.util.Calendar.HOUR_OF_DAY, 8);
                        int mm = (c.get(java.util.Calendar.MINUTE) + 4) / 5 * 5;
                        c.set(java.util.Calendar.MINUTE, 0);
                        c.add(java.util.Calendar.MINUTE, mm);
                        h = c.get(java.util.Calendar.HOUR_OF_DAY);
                        m = c.get(java.util.Calendar.MINUTE);
                    } else {
                        h = Integer.parseInt(a.split(":")[0]);
                        m = Integer.parseInt(a.split(":")[1]);
                    }
                    setAlarm(h, m);
                }
            });
            dpad(t, INK, "alarm:" + a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins((int) (1 * d), 0, (int) (1 * d), 0);
            btns.addView(t, lp);
        }
        alarmBox.addView(btns);
        restoreFocus(focusTag);
    }

    private void setAlarm(int h, int m) {
        if (Sections.on(this, "ownapps")) {                              // the launcher's own clock rings it
            Clock.Alarm a = Clock.addOnce(this, h, m);
            Toast.makeText(this, "Alarm " + Clock.hm(h, m) + "  ·  " + Clock.until(Clock.next(a, System.currentTimeMillis()),
                    System.currentTimeMillis()), Toast.LENGTH_SHORT).show();
            handler.postDelayed(new Runnable() { public void run() { renderAlarm(); } }, 400);
            return;
        }
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, h)
                .putExtra(AlarmClock.EXTRA_MINUTES, m)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "phonesmart")
                .putExtra(AlarmClock.EXTRA_VIBRATE, true)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        try {
            startActivity(i);
            Toast.makeText(this, String.format(Locale.US, "Alarm %d:%02d", h, m), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "No clock app to set it in", Toast.LENGTH_LONG).show();
        }
        handler.postDelayed(new Runnable() { public void run() { renderAlarm(); } }, 1500);   // the clock app takes a moment
    }

    /** "today 22:30", "tomorrow 6:30", "tue 6:30". */
    private static String alarmWhen(long t) {
        java.util.Calendar a = java.util.Calendar.getInstance(), now = java.util.Calendar.getInstance();
        a.setTimeInMillis(t);
        int days = a.get(java.util.Calendar.DAY_OF_YEAR) - now.get(java.util.Calendar.DAY_OF_YEAR);
        if (days < 0) days += now.getActualMaximum(java.util.Calendar.DAY_OF_YEAR);
        String day = days == 0 ? "today" : days == 1 ? "tomorrow"
                : new SimpleDateFormat("EEE", Locale.US).format(a.getTime()).toLowerCase(Locale.US);
        return day + " " + new SimpleDateFormat("H:mm", Locale.US).format(a.getTime());
    }

    /** "TIMER   5 · 10 · 25 · 60": starts a countdown in the clock app without opening it. */
    private View timerRow() {
        return boxRow("TIMER · MIN", Config.TIMERS, new IntAction() {
            public void run(int min) { startTimer(min); }
        }, "timer:");
    }

    private void startTimer(int min) {
        if (Sections.on(this, "ownapps")) {
            Clock.startTimer(this, min + " min", min * 60);
            Toast.makeText(this, "Timer: " + min + " min", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, min * 60)
                .putExtra(AlarmClock.EXTRA_MESSAGE, min + " min")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        try {
            startActivity(i);
            Toast.makeText(this, "Timer: " + min + " min", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "No clock app takes timers", Toast.LENGTH_LONG).show();
        }
    }

    /** A thin ink box around a d-pad button (the button keeps its own highlight). */
    private static class FrameBox extends android.widget.FrameLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        FrameBox(Context c, View child, float d) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, d));
            p.setColor(INK);
            int m = (int) Math.max(1, d);
            setPadding(m, m, m, m);
            setWillNotDraw(false);
            addView(child, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        @Override protected void onDraw(Canvas c) {
            float h = p.getStrokeWidth() / 2;
            c.drawRect(h, h, getWidth() - h, getHeight() - h, p);
        }
    }

    // ---------------------------------------------------------------- torch
    /** Long-press the clock: flashlight on/off. */
    private void setTorch(boolean on) {
        try {
            android.hardware.camera2.CameraManager cm =
                    (android.hardware.camera2.CameraManager) getSystemService(CAMERA_SERVICE);
            if (torchId == null) {
                for (String id : cm.getCameraIdList()) {
                    Boolean flash = cm.getCameraCharacteristics(id)
                            .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    if (flash != null && flash) { torchId = id; break; }
                }
            }
            if (torchId == null) {
                Toast.makeText(this, "No flashlight on this phone", Toast.LENGTH_SHORT).show();
                return;
            }
            cm.setTorchMode(torchId, on);
            torchOn = on;
        } catch (Exception e) {
            torchOn = false;
            Toast.makeText(this, "Flashlight unavailable", Toast.LENGTH_SHORT).show();
        }
        torchView.setVisibility(torchOn ? View.VISIBLE : View.GONE);
    }

    private final android.hardware.camera2.CameraManager.TorchCallback torchWatch =
            new android.hardware.camera2.CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean enabled) {
            if (torchId != null && !id.equals(torchId)) return;
            torchOn = enabled;
            if (torchView != null) torchView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
    };

    // ---------------------------------------------------------------- TODAY: the date-due card
    private int cardNumW() { return (int) (24 * d); }
    private int cardStampW() { return (int) (50 * d); }

    private GradientDrawable border(float widthDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(PAPER);
        g.setStroke(Math.max(1, Math.round(widthDp * d)), INK);
        return g;
    }

    private View hairline() {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(d))));
        return v;
    }

    private LinearLayout cardRow(int minH) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(minH);
        int p = (int) (6 * d);
        r.setPadding(p, 0, p, 0);
        return r;
    }

    private TextView cardCell(String text, float sp, int color, int width, int gravity) {
        TextView t = make(sp, color);
        if (sp < 9) t.setLetterSpacing(0.2f);
        t.setText(text);
        t.setGravity(gravity);
        t.setLayoutParams(new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private static boolean items0(Context c) { return Todos.load(c).isEmpty(); }

    // ---------------------------------------------------------------- email button (home)
    /** "email ........ ***" in the home list, under the messages: opens your mail app. */
    private void renderEmailButton() {
        if (emailBox == null) return;
        emailBox.removeAllViews();
        if (!Sections.on(this, "emailbtn")) { renderDropsRow(); return; }
        if (homeAppsBox.getChildCount() > 0) homeAppsBox.addView(divider());
        homeAppsBox.addView(homeRow("email", emailUnread(), new Runnable() { public void run() { openEmail(); } }, "home:email"));
        renderDropsRow();
    }

    /** "from computer ..... **": only while something sent from the computer page waits; a star per new one. */
    private void renderDropsRow() {
        if (Drops.all(this).length() == 0) return;
        if (homeAppsBox.getChildCount() > 0) homeAppsBox.addView(divider());
        homeAppsBox.addView(homeRow("from computer", Drops.unseen(this), new Runnable() {
            public void run() { go(new Intent(LauncherActivity.this, DropsActivity.class)); }
        }, "home:drops"));
    }

    /** Unread mail: notifications from the mail apps (yours, and the usual ones). */
    private int emailUnread() {
        java.util.Set<String> pk = new java.util.HashSet<String>(java.util.Arrays.asList(Config.EMAIL_APPS));
        try {
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL), 0);
            if (ri != null && ri.activityInfo != null) pk.add(ri.activityInfo.packageName);
        } catch (Exception ignored) {}
        int n = 0;
        for (String p : pk) {
            int c = NotifService.count(p);
            n += c > 1 ? c - 1 : c;                               // leave out the "3 new emails" summary
        }
        return n;
    }

    // ---------------------------------------------------------------- STRAVA (TODAY, under workout)
    /** STRAVA ▸ ---- open ↗ : one press into the Strava app. */
    private void renderStrava() {
        if (stravaBox == null) return;
        Object focusTag = focusedTag();
        stravaBox.removeAllViews();
        if (!Sections.on(this, "strava")) return;
        // a run: OpenTracks when it's set up to upload (or installed), else the Strava app
        final Intent ot = getPackageManager().getLaunchIntentForPackage(StravaUp.OPENTRACKS);
        final Intent app = ot != null ? ot : getPackageManager().getLaunchIntentForPackage("com.strava");
        String said = StravaUp.status(this);
        String right = !said.isEmpty() ? said : ot != null && !StravaUp.hasFolder(this) ? "set up ▸" : app != null ? "record ↗" : "set up ▸";
        LinearLayout head = lineHead("strava", ot != null ? "RUN ▸" : "STRAVA ▸", right, null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                if (app != null && (ot == null || StravaUp.hasFolder(LauncherActivity.this))) go(app);
                else go(new Intent(LauncherActivity.this, StravaActivity.class));
            }
        });
        head.setOnLongClickListener(new View.OnLongClickListener() {          // hold: the Strava page (uploads, setup)
            public boolean onLongClick(View x) { go(new Intent(LauncherActivity.this, StravaActivity.class)); return true; }
        });
        stravaBox.addView(dpad(head, INK, "strava:fold"));
        restoreFocus(focusTag);
    }

    // ---------------------------------------------------------------- FRENCH (TODAY, after the readings)
    /** FRENCH ▸ ---- leçon 3 · 8 cards (DONE · once the lesson and cards are done today). */
    private void renderFrench() {
        if (frenchBox == null) return;
        Object focusTag = focusedTag();
        frenchBox.removeAllViews();
        if (!Sections.on(this, "french")) return;
        boolean done = Streaks.doneToday(this, "french");
        String st = FrenchActivity.status(this);
        LinearLayout head = lineHead("french", "FRENCH ▸", done ? "à demain" : st, done ? "DONE" : null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { go(new Intent(LauncherActivity.this, FrenchActivity.class)); }
        });
        frenchBox.addView(dpad(head, INK, "french:fold"));
        restoreFocus(focusTag);
    }

    /** CHESS ▸ ---- your move ×2 */
    private void renderChess() {
        if (chessBox == null) return;
        Object focusTag = focusedTag();
        chessBox.removeAllViews();
        if (!Sections.on(this, "chess")) return;
        LinearLayout head = lineHead("chess", "CHESS ▸", ChessActivity.status(this), null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { go(new Intent(LauncherActivity.this, ChessActivity.class)); }
        });
        chessBox.addView(dpad(head, INK, "chess:fold"));
        restoreFocus(focusTag);
    }

    /** "FRI · 18 DEC" (and the countdown in December). */
    private String todayLine() {
        Calendar c = Calendar.getInstance();
        String s = new SimpleDateFormat("EEE · d MMM", Locale.US).format(c.getTime()).toUpperCase(Locale.US);
        int day = c.get(Calendar.DAY_OF_MONTH), month = c.get(Calendar.MONTH);
        int left = 25 - day;
        if (month == Calendar.DECEMBER && left > 0)
            s += " · " + (left == 1 ? "CHRISTMAS EVE" : left + " DAYS TO CHRISTMAS");
        else if (month == Calendar.DECEMBER && day == 25) s += " · MERRY CHRISTMAS";
        else if (month == Calendar.DECEMBER && day == 31) s += " · LAST DAY OF THE YEAR";
        else if (month == Calendar.JANUARY && day == 1) s += " · HAPPY NEW YEAR";
        return s;
    }

    /** The diary, a year (or two, or a month) back. */
    private void renderAgo() {
        if (agoView == null) return;
        String s = Sections.on(this, "onthisday") ? OnThisDay.line(this) : "";
        agoView.setText(s);
        agoView.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** A TODAY line: a seat for the raccoon, NAME ▸, a dashed lead, then a blue summary (with DONE · in red once done). */
    private LinearLayout lineHead(String kind, String label, String summary, String stamp) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        head.setMinimumHeight((int) (42 * d));
        View seat = new View(this);                           // where the raccoon sits when you're on this line
        seat.setTag(Raccoon.SEAT);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams((int) (30 * d), (int) (26 * d));
        cp.rightMargin = (int) (6 * d);
        head.addView(seat, cp);
        TextView t = make(9.5f, INK);
        t.setTypeface(Fonts.monoBold(this));
        t.setLetterSpacing(0.3f);
        t.setText(label);
        head.addView(t);
        View bar = new DashDivider(this, d, INK);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, (int) (6 * d), 1f);
        bp.setMargins((int) (10 * d), (int) (2 * d), (int) (8 * d), 0);
        head.addView(bar, bp);
        if (stamp != null) {
            TextView st = make(10.5f, RED);
            st.setTypeface(Fonts.monoBold(this));
            st.setText(stamp + " · ");
            head.addView(st);
        }
        TextView sm = make(10.5f, BLUE);
        sm.setSingleLine(true);
        sm.setEllipsize(TextUtils.TruncateAt.END);
        sm.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * (stamp != null ? 0.38f : 0.5f)));
        sm.setText(summary == null ? "" : summary);
        head.addView(sm);
        return head;
    }

    /** Small spaced label over the phone switches and the roll: "P H O N E", with an optional note. */
    private View smallHead(String title, String note) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (18 * d), 0, (int) (6 * d));
        TextView t = make(9, FADE);
        t.setLetterSpacing(0.4f);
        t.setText(title + (note == null ? "" : "  ·  " + note));
        r.addView(t);
        return r;
    }

    /** WORKOUT ▸ ---- run 8k easy · core  (OK opens it; DONE · in red once it's done today). */
    private View readLine(final Config.Shortcut s) {
        boolean done = Sections.on(this, "streaks") && Streaks.doneToday(this, s.target);
        String kind = s.target.startsWith("read:") ? s.target.substring(5) : null;
        String sum = "";
        if (kind != null && Sections.on(this, "blurbs")) {
            List<String> blurb = Brief.lines(this, kind);
            if (!blurb.isEmpty() && kind.equals("news")) sum = blurb.get(0).replaceFirst("^[·•\\-]\\s*", "");
            else for (String line : blurb) {
                String x = line.replaceFirst("^morning:\\s*", "").replaceFirst("^lunch:\\s*", "")
                        .replaceFirst("^evening:\\s*", "");
                sum += (sum.isEmpty() ? "" : " · ") + x;
            }
        }
        if (sum.isEmpty()) sum = "open";
        String name = s.label.split(" ")[0].toUpperCase(Locale.US);
        LinearLayout head = lineHead(kind, name + " ▸", sum, done ? "DONE" : null);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { launchTarget(s); }
        });
        return dpad(head, INK, "today:" + s.target);
    }

    /** The card's rows, with the two column rules (after NO. and before STAMP) drawn behind them. */
    private static class CardColumns extends LinearLayout {
        private final Paint p = new Paint();
        private final int left, right;
        CardColumns(Context c, int left, int right, int color) {
            super(c);
            this.left = left;
            this.right = right;
            p.setColor(color);
            setWillNotDraw(false);
        }
        @Override protected void dispatchDraw(Canvas c) {
            float w = Math.max(1, getResources().getDisplayMetrics().density);
            c.drawRect(left, 0, left + w, getHeight(), p);
            c.drawRect(getWidth() - right, 0, getWidth() - right + w, getHeight(), p);
            super.dispatchDraw(c);
        }
    }

    /** Every page says what's above and below it, the same way: "↑ HOME" at the top, "TODAY ↓" at the bottom. */
    private void updateHints() {
        boolean play = playPage != null && playPage.getVisibility() != View.GONE;
        boolean listen = listenPage != null && listenPage.getVisibility() != View.GONE;
        if (homeHint != null) homeHint.setText("TODAY ↓");
        if (listenUp != null) {
            listenUp.setText(play ? "↑ NOW PLAYING" : "");
            listenUp.setVisibility(play ? View.VISIBLE : View.GONE);
        }
        if (todayUp != null) todayUp.setText("↑ HOME");
    }

    /** Small faded hint, e.g. "today ↓". */
    private TextView hint(String s) {
        TextView t = make(9.5f, FADE);
        t.setLetterSpacing(0.2f);
        t.setGravity(Gravity.CENTER);
        t.setText(s.toUpperCase(Locale.US));
        t.setPadding(0, (int) (4 * d), 0, (int) (8 * d));
        t.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    // ---------------------------------------------------------------- weather content
    /** Top of WEATHER: "? look up a city" - and once looked up, that city's weather, in its own time. */
    private void renderCity() {
        if (cityBox == null) return;
        Object focusTag = focusedTag();
        cityBox.removeAllViews();
        final org.json.JSONObject c = Weather.city(this);
        TextView ask = make(11.5f, FADE);
        SpannableStringBuilder sb = new SpannableStringBuilder("?  ");
        sb.setSpan(new ForegroundColorSpan(INK), 0, 1, 0);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, 1, 0);
        sb.append(c == null ? "look up a city" : "another city");
        ask.setText(sb);
        ask.setPadding((int) (6 * d), (int) (6 * d), 0, (int) (6 * d));
        ask.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { cityDialog(); }
        });
        cityBox.addView(dpad(ask, INK, "city:ask"));
        if (c == null) { restoreFocus(focusTag); return; }

        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (8 * d));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, border(2.6f));
        bg.addState(new int[]{android.R.attr.state_pressed}, border(2.6f));
        bg.addState(new int[]{}, border(1f));
        card.setBackground(bg);
        card.setFocusable(true);
        card.setTag("city:card");

        if (c.optString("err").length() > 0) {                  // "no such place" / offline
            TextView t = make(11.5f, INK);
            t.setText(c.optString("err"));
            card.addView(t);
        } else {
            TextView kind = make(9, FADE);
            kind.setLetterSpacing(0.3f);
            long local = System.currentTimeMillis() + c.optInt("offset", 0) * 1000L;
            SimpleDateFormat lf = new SimpleDateFormat(Config.CLOCK_24H ? "EEE HH:mm" : "EEE h:mm a", Locale.US);
            lf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            kind.setText(("CITY  ·  " + lf.format(new Date(local)) + " there").toUpperCase(Locale.US));
            card.addView(kind);
            TextView name = make(17, INK);
            name.setTypeface(Fonts.display(this));
            name.setText(c.optString("name"));
            name.setPadding(0, (int) (2 * d), 0, 0);
            card.addView(name);
            TextView where = make(10.5f, FADE);
            where.setText(c.optString("where"));
            where.setPadding(0, 0, 0, (int) (4 * d));
            card.addView(where);
            int code = c.optInt("code", -1);
            TextView big = make(16, INK);
            big.setTypeface(Fonts.monoBold(this));
            big.setText(Weather.symbol(code) + " " + c.optInt("temp") + "°C  " + Weather.condition(code));
            big.setPadding(0, (int) (2 * d), 0, (int) (4 * d));
            card.addView(big);
            card.addView(row("FEELS LIKE", c.optInt("feels") + "°C"));
            card.addView(row("WIND FROM", c.optString("from") + "  " + c.optInt("wind") + " km/h"));
            card.addView(row("SUN", c.optString("sunrise") + " – " + c.optString("sunset")));
            String hours = c.optString("hours");
            if (!hours.isEmpty()) {
                card.addView(sectionLabel("NEXT HOURS"));
                boolean first = true;
                for (String e : hours.split(";")) {
                    String[] f = e.split("\\|");
                    if (f.length < 5) continue;
                    card.addView(hourRow(f, first));
                    first = false;
                }
            }
            String days = c.optString("days");
            if (!days.isEmpty()) {
                card.addView(sectionLabel("5 DAYS"));
                for (String e : days.split(";")) {
                    String[] f = e.split("\\|");
                    if (f.length >= 5) card.addView(forecastRow(f));
                }
            }
        }
        TextView fine = make(9, FADE);
        fine.setGravity(Gravity.END);
        fine.setText("tap: another city · hold: clear");
        fine.setPadding(0, (int) (6 * d), 0, 0);
        card.addView(fine);
        card.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { cityDialog(); }
        });
        card.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {
                Weather.clearCity(LauncherActivity.this);
                renderCity();
                View a = cityBox.findViewWithTag("city:ask");
                if (a != null) a.requestFocus();
                return true;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, (int) (2 * d), 0, (int) (10 * d));
        cityBox.addView(card, lp);
        PixelIcons.applyTree(card);
        restoreFocus(focusTag);
    }

    private void cityDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);
        final android.widget.EditText in = new android.widget.EditText(this);
        in.setSingleLine(true);
        in.setTypeface(Fonts.mono(this));
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        in.setHint("tokyo · paris, texas");
        in.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        box.addView(in);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Weather in…")
                .setView(box)
                .setPositiveButton("Go", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface di, int w) { runCity(in.getText().toString()); }
                })
                .setNegativeButton("Cancel", null)
                .create();
        Contrast.watch(dlg.getWindow());
        in.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (e != null && e.getAction() != KeyEvent.ACTION_DOWN) return true;
                dlg.dismiss();
                runCity(in.getText().toString());
                return true;
            }
        });
        pinTop(dlg);
        dlg.show();
        in.requestFocus();
    }

    private void runCity(final String q) {
        if (q.trim().isEmpty()) return;
        Toast.makeText(this, "Looking up " + q.trim() + "…", Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                String err = null;
                try {
                    if (Weather.lookupCity(app, q) == null) err = "no place called \"" + q.trim() + "\"";
                } catch (Exception e) {
                    err = "offline? couldn't look up " + q.trim();
                }
                if (err != null) {
                    try {
                        org.json.JSONObject o = new org.json.JSONObject().put("err", err).put("q", q.trim());
                        Weather.prefs(app).edit().putString("city", o.toString()).apply();
                    } catch (Exception ignored) {}
                }
                handler.post(new Runnable() {
                    public void run() {
                        renderCity();
                        View card = cityBox == null ? null : cityBox.findViewWithTag("city:card");
                        if (card != null) card.requestFocus();
                    }
                });
            }
        }).start();
    }

    /**
     * WEATHER, printed: the temperature big with what it's doing beside it; the next eight hours as a strip
     * with the chance of snow or rain as bars; the sky (today's sun over the horizon, the moon, the aurora);
     * the week; the towns around. Tap the town's name (or the temperature) for a fresh one.
     */
    private void renderWeather() {
        if (weatherBody == null) return;
        renderCity();
        weatherBody.removeAllViews();
        SharedPreferences p = Weather.prefs(this);
        long at = p.getLong("at", 0);
        if (at == 0) {
            weatherBody.addView(center("weather appears\nonce you're online"));
            return;
        }
        int code = p.getInt("code", -1);
        boolean snowy = p.getInt("hi", 0) <= 0;

        // NOW: -18°  ❄ LIGHT SNOW / feels · hi lo / wind
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        TextView big = make(50, INK);
        big.setTypeface(Fonts.display(this));
        big.setIncludeFontPadding(false);
        big.setText(p.getInt("temp", 0) + "°");
        big.setPadding(0, 0, (int) (12 * d), 0);
        hero.addView(big);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        TextView cond = make(11.5f, INK);
        cond.setTypeface(Fonts.monoBold(this));
        cond.setText(Weather.symbol(code) + " " + Weather.condition(code).toUpperCase(Locale.US));
        side.addView(cond);
        int feels = p.getInt("feels", 0), pop = p.getInt("pop", 0);
        TextView l2 = make(9, FADE);
        l2.setText("FEELS " + feels + "° · HI " + p.getInt("hi", 0) + "° LO " + p.getInt("lo", 0) + "°");
        l2.setPadding(0, (int) (4 * d), 0, 0);
        side.addView(l2);
        TextView l3 = make(9, FADE);
        l3.setText("WIND " + p.getInt("wind", 0) + " " + p.getString("from", "") + " · GUSTS " + p.getInt("gust", 0)
                + (pop > 0 ? " · " + pop + "% " + (snowy ? "SNOW" : "RAIN") : ""));
        l3.setPadding(0, (int) (4 * d), 0, 0);
        side.addView(l3);
        hero.addView(side, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                Toast.makeText(LauncherActivity.this, "Updating weather…", Toast.LENGTH_SHORT).show();
                Weather.refresh(LauncherActivity.this, new Runnable() {
                    public void run() {
                        SkyWatch.knock(getApplicationContext());
                        handler.post(new Runnable() { public void run() { renderWeather(); renderSky(); } });
                    }
                });
            }
        });
        weatherBody.addView(dpad(hero, INK, "weather:now"));

        // NEXT HOURS: 8 columns (hour, sky, temperature), the chance of snow / rain under them as bars
        String hours = p.getString("hours", "");
        if (!hours.isEmpty() && Sections.on(this, "hourly")) {
            List<String[]> next = new ArrayList<String[]>();
            int nowH = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), prevH = -1;
            boolean wrapped = false;
            for (String entry : hours.split(";")) {
                String[] f = entry.split("\\|");
                if (f.length < 5) continue;
                int h = parseIntSafe(f[0], 0);
                if (h < prevH) wrapped = true;
                prevH = h;
                if (!wrapped && h < nowH) continue;     // saved a while ago: skip hours already gone
                next.add(f);
                if (next.size() == 8) break;
            }
            if (!next.isEmpty()) {
                weatherBody.addView(wxLabel("NEXT HOURS"));
                LinearLayout strip = new LinearLayout(this);
                strip.setOrientation(LinearLayout.HORIZONTAL);
                float[] pops = new float[next.size()];
                boolean any = false;
                for (int i = 0; i < next.size(); i++) {
                    String[] f = next.get(i);
                    pops[i] = parseIntSafe(f[3], 0);
                    any |= pops[i] > 0;
                    TextView cell = make(9, i == 0 ? INK : INK);
                    cell.setGravity(Gravity.CENTER);
                    cell.setLineSpacing(0, 1.25f);
                    cell.setText((i == 0 ? "now" : f[0]) + "\n" + Weather.symbol(parseIntSafe(f[1], -1)) + "\n" + f[2] + "°");
                    if (i == 0) cell.setTypeface(Fonts.monoBold(this));
                    strip.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }
                weatherBody.addView(strip);
                if (any) {
                    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (22 * d));
                    bp.topMargin = (int) (4 * d);
                    weatherBody.addView(new Room.Bars(this, pops, null), bp);
                    TextView cap = make(8.5f, FADE);
                    cap.setGravity(Gravity.CENTER);
                    cap.setPadding(0, (int) (3 * d), 0, 0);
                    cap.setText("BARS: CHANCE OF " + (snowy ? "SNOW" : "RAIN") + " EACH HOUR");
                    weatherBody.addView(cap);
                }
            }
        }

        // SKY: the sun's arc over the horizon, then sun / moon / aurora / cloud
        weatherBody.addView(wxLabel("SKY"));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (130 * d));
        ap.topMargin = (int) (2 * d);
        weatherBody.addView(new SunArc(this), ap);
        String rise = p.getString("sunrise", ""), set = p.getString("sunset", "");
        if (!rise.isEmpty()) weatherBody.addView(wxLine("sun", "UP " + rise + " · DOWN " + set));
        if (Sections.on(this, "daylight"))
            weatherBody.addView(wxLine("daylight", Daylight.line(java.util.Calendar.getInstance(), Config.LATITUDE)
                    .replaceFirst("^DAYLIGHT\\s*", "").toLowerCase(Locale.US)));
        if (Sections.on(this, "moon"))
            weatherBody.addView(wxLine("moon", Moon.symbol() + " " + Moon.name() + " · " + Moon.illumination() + "%"
                    + (Moon.daysToFull() == 0 ? "" : " · full in " + Moon.daysToFull() + "d")));
        if (Sections.on(this, "aurora") && p.getLong("kp_at", 0) > System.currentTimeMillis() - 12L * 3600 * 1000) {
            int kp10 = p.getInt("kp", 0);
            String odds = kp10 >= 50 ? "storm! look up" : kp10 >= 30 ? "good chance" : kp10 >= 20 ? "maybe" : "unlikely";
            weatherBody.addView(wxLine("aurora", "kp " + (kp10 / 10) + "." + (kp10 % 10) + " · " + odds, kp10 >= 30 ? RED : INK));
        }
        int cloud = p.getInt("cloud_night", -1);
        if (cloud >= 0) weatherBody.addView(wxLine("tonight's cloud", cloud + "%" + (cloud <= 30 ? " · clear-ish" : cloud >= 75 ? " · socked in" : "")));

        // THE WEEK
        String days = p.getString("days", "");
        if (!days.isEmpty() && Sections.on(this, "days")) {
            weatherBody.addView(wxLabel("THE WEEK"));
            String[] ds = days.split(";");
            for (int i = 0; i < ds.length; i++) {
                String[] f = ds[i].split("\\|");
                if (f.length < 5) continue;
                String name;
                try { name = i == 0 ? "TODAY" : java.time.LocalDate.parse(f[0]).getDayOfWeek().toString().substring(0, 3); }
                catch (Exception e) { name = f[0]; }
                int c = parseIntSafe(f[1], -1), dp = parseIntSafe(f[4], 0);
                weatherBody.addView(wxLine(String.format(Locale.US, "%-5s", name) + " " + Weather.symbol(c) + " " + Weather.condition(c).toLowerCase(Locale.US),
                        f[2] + "° / " + f[3] + "°" + (dp >= 30 ? "  " + dp + "%" : "")));
            }
        }

        // NEARBY: the towns around (Config.NEARBY)
        String nearby = p.getString("nearby", "");
        if (!nearby.isEmpty() && Sections.on(this, "nearby")) {
            weatherBody.addView(wxLabel("NEARBY"));
            for (String entry : nearby.split(";")) {
                String[] f = entry.split("\\|");
                if (f.length < 6) continue;
                weatherBody.addView(nearbyRow(f));
            }
        }

        TextView stamp = make(8.5f, FADE);
        stamp.setGravity(Gravity.CENTER);
        stamp.setLetterSpacing(0.12f);
        stamp.setPadding(0, (int) (14 * d), 0, (int) (6 * d));
        stamp.setText("PRINTED " + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(at)) + " · TAP THE TEMPERATURE FOR A NEW ONE");
        weatherBody.addView(stamp);
        PixelIcons.applyTree(weatherBody);                     // ☀ ❄ ☁ … as printed pixel icons
    }

    /** "SKY ─ ─ ─ ─ ─": a section label with a dashed rule to the edge. */
    private View wxLabel(String s) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (14 * d), 0, (int) (6 * d));
        TextView t = make(8.5f, INK);
        t.setTypeface(Fonts.monoBold(this));
        t.setLetterSpacing(0.25f);
        t.setText(s);
        r.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (4 * d), 1f);
        lp.leftMargin = (int) (8 * d);
        r.addView(new Room.Rule(this, true), lp);
        return r;
    }

    private View wxLine(String left, String right) { return wxLine(left, right, INK); }

    /** "left ........ right" in the weather's print. */
    private View wxLine(String left, String right, int rightColor) {
        TextView l = make(11.5f, INK);
        l.setText(left);
        l.setSingleLine(true);
        TextView r = make(11.5f, rightColor);
        r.setText(right);
        r.setGravity(Gravity.END);
        LinearLayout row = leaderRow(l, r, 3);
        row.setPadding(row.getPaddingLeft(), (int) (3 * d), row.getPaddingRight(), (int) (3 * d));
        return row;
    }

    // ---------------------------------------------------------------- apps content
    private List<View> appRows() {
        List<View> out = new ArrayList<View>();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager().queryIntentActivities(main, 0);
        final android.content.pm.PackageManager pm = getPackageManager();
        Collections.sort(apps, new Comparator<ResolveInfo>() {
            public int compare(ResolveInfo a, ResolveInfo b) {
                return a.loadLabel(pm).toString().compareToIgnoreCase(b.loadLabel(pm).toString());
            }
        });
        for (ResolveInfo ri : apps) {
            final String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            String label = ri.loadLabel(pm).toString();
            TextView t = make(13, INK);
            t.setText(label.toLowerCase(Locale.US));
            int vY = (int) (8 * d);
            t.setPadding(0, vY, 0, vY);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { openApp(pkg); }
            });
            t.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View x) {
                    go(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + pkg)));
                    return true;
                }
            });
            dpad(t, INK, "app:" + pkg);
            out.add(t);
            out.add(divider());
        }
        if (out.isEmpty()) out.add(center("no apps found"));
        return out;
    }

    // ---------------------------------------------------------------- lock screen
    /** Show the phonesmart home screen on top of the lock screen, so waking the phone shows our clock. */
    private void applyOverLock() {
        boolean on = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).getBoolean(PREF_OVER_LOCK, true);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(on);
        } else if (on) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        }
    }

    /** Open something; if the phone is still locked, unlock first (asks for your PIN if you have one). */
    private void go(final Intent i) {
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardLocked()) {
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override public void onDismissSucceeded() { safeStart(i); }
            });
        } else {
            safeStart(i);
        }
    }

    private void safeStart(Intent i) {
        try { startActivity(i); }
        catch (Exception e) { Toast.makeText(this, "Nothing on the phone can open that", Toast.LENGTH_LONG).show(); }
    }

    // ---------------------------------------------------------------- launching
    private void launchTarget(Config.Shortcut s) {
        String t = s.target == null ? "" : s.target.trim();
        if (t.isEmpty()) {
            Toast.makeText(this, "Set a target for \"" + s.label + "\" in Config", Toast.LENGTH_LONG).show();
        } else if (t.equals("read:bible")) {                  // the offline Bible: it ticks itself when all four are read
            go(new Intent(this, BibleActivity.class));
        } else if (t.startsWith("read:")) {                   // opening isn't doing: the check-in marks it
            Intent r = new Intent(this, ReaderActivity.class);
            r.putExtra("key", t.substring("read:".length()));
            go(r);
        } else if (t.equalsIgnoreCase("email")) {
            openEmail();
        } else if (t.startsWith("http://") || t.startsWith("https://") || t.startsWith("mailto:")) {
            try {
                go(new Intent(Intent.ACTION_VIEW, Uri.parse(t)));
            } catch (Exception e) {
                Toast.makeText(this, "Nothing on the phone can open that", Toast.LENGTH_LONG).show();
            }
        } else {
            launchPackage(t);
        }
    }

    // ---------------------------------------------------------------- the launcher's own versions of apps
    /** An app picked from the home screen or APPS: open the launcher's own version when it has one. */
    private void openApp(String pkg) {
        if (!Sections.on(this, "ownapps")) { launchPackage(pkg); return; }
        if (Sms.isTextApp(this, pkg)) { go(new Intent(this, SmsActivity.class)); return; }   // texts: the launcher's Messages
        String dialer = null;
        try { dialer = ((android.telecom.TelecomManager) getSystemService(TELECOM_SERVICE)).getDefaultDialerPackage(); }
        catch (Exception ignored) {}
        if (pkg.equals(dialer) || pkg.equals("com.google.android.dialer") || pkg.equals("com.android.dialer")
                || pkg.equals("com.samsung.android.dialer")) { showPhone(); return; }
        java.util.List<String> clocks = java.util.Arrays.asList("com.google.android.deskclock", "com.android.deskclock",
                "com.sec.android.app.clockpackage", "com.oneplus.deskclock", "com.simplemobiletools.clock");
        if (clocks.contains(pkg)) { go(new Intent(this, ClockActivity.class)); return; }   // the launcher's own clock
        if (pkg.equals("de.danoeh.antennapod")) { go(new Intent(this, PodcastActivity.class)); return; }   // the full podcast app
        launchPackage(pkg);
    }

    /** A full-screen receipt sheet: ◂ BACK at the top, Back / ◂ close it, and you land where you were. */
    private android.app.Dialog openSheet(final LinearLayout col) {
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Light_NoTitleBar_Fullscreen);
        Contrast.watch(dlg.getWindow());
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(col);
        dlg.setContentView(pad(sv));
        TextView back = make(11.5f, INK);
        back.setText("◂ BACK");
        back.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { dlg.dismiss(); } });
        col.addView(dpad(back, INK, "sheet:back"), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface di, int code, KeyEvent k) {
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (k.getAction() == KeyEvent.ACTION_UP && !k.isCanceled()) di.dismiss();
                    return true;
                }
                return false;
            }
        });
        rememberPlace();
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) { restorePlace(); }
        });
        return dlg;
    }

    private void showSheet(android.app.Dialog dlg, LinearLayout col) {
        dlg.show();
        Anim.feedIn(col);
        Anim.lines(col, 0);
        View first = FocusFinder.getInstance().findNextFocus(col, null, View.FOCUS_DOWN);
        if (first != null && col.getChildCount() > 1) {             // start on the first thing past ◂ BACK
            View second = FocusFinder.getInstance().findNextFocus(col, first, View.FOCUS_DOWN);
            (second != null ? second : first).requestFocus();
        }
    }

    private TextView sheetTitle(String s) {
        TextView t = make(30, INK);
        t.setTypeface(Fonts.display(this));
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        return t;
    }

    // ---------------------------------------------------------------- SPOTIFY
    /** DESK: "▸ play on Spotify…" (opens the box to type in) and your last plays, one press each. */
    // ---------------------------------------------------------------- LISTEN
    private boolean musicOn() { return Sections.on(this, "spotify") && Spotify.installed(this); }
    private boolean podsOn() { return Podcasts.installed(this); }

    /** The dial: [ MUSIC | PODCASTS ], then whichever is turned to. */
    private void renderListen() {
        if (listenPage == null) return;
        boolean m = musicOn(), pc = podsOn();
        if (listenScroll != null) listenScroll.setShown(listenPage, true);
        updateHints();
        if (!m && !pc) return;
        Object focusTag = focusedTag();
        String dial = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).getString("listen_dial", m ? "music" : "pods");
        if (!m) dial = "pods";
        if (!pc) dial = "music";
        listenDial.removeAllViews();
        listenDial.setVisibility(m && pc ? View.VISIBLE : View.GONE);
        for (final String[] k : new String[][]{{"music", "MUSIC"}, {"pods", "PODCASTS"}}) {
            boolean on = k[0].equals(dial);
            TextView c = make(12, on ? PAPER : INK);
            c.setTypeface(Fonts.monoBold(this));
            c.setGravity(Gravity.CENTER);
            c.setText(k[1]);
            int v = (int) (8 * d);
            c.setPadding(0, v, 0, v);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(on ? INK : PAPER);
            bg.setStroke((int) (2 * d), INK);
            c.setBackground(bg);
            c.setFocusable(true);
            c.setTag("listen:" + k[0]);
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).edit().putString("listen_dial", k[0]).apply();
                    renderListen();
                }
            });
            c.setOnFocusChangeListener(new View.OnFocusChangeListener() {     // focused: underlined
                public void onFocusChange(View x, boolean has) {
                    TextView tv = (TextView) x;
                    tv.setPaintFlags(has ? tv.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG
                            : tv.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins((int) (1 * d), 0, (int) (1 * d), 0);
            listenDial.addView(c, lp);
        }
        spotifyBox.setVisibility(dial.equals("music") ? View.VISIBLE : View.GONE);
        podBox.setVisibility(dial.equals("pods") ? View.VISIBLE : View.GONE);
        if (dial.equals("music")) renderSpotify(); else renderPods();
        restoreFocus(focusTag);
    }

    private String podHeard = "";

    /** PODCASTS: a switch between CARRY ON (where you stopped) and NEW, the last 10 of either in a box that
     *  scrolls, then search and more. */
    private void renderPods() {
        if (podBox == null || podBox.getVisibility() == View.GONE) return;
        Object focusTag = focusedTag();
        podBox.removeAllViews();
        final Podcasts pods = Podcasts.shared();
        boolean awake = pods != null && pods.browsing();

        org.json.JSONArray rec = PodRecent.all(this);
        List<org.json.JSONObject> going = new java.util.ArrayList<>();
        int done = 0;
        for (int i = 0; i < rec.length(); i++) {
            org.json.JSONObject o = rec.optJSONObject(i);
            if (o == null) continue;
            if (PodRecent.finished(o)) done++; else if (going.size() < 10) going.add(o);
        }
        android.content.SharedPreferences sp = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE);
        final String tab = sp.getString("pods_tab", going.isEmpty() ? "new" : "carry");

        // the switch: [ CARRY ON | NEW ]
        LinearLayout sw = new LinearLayout(this);
        for (final String[] k : new String[][]{{"carry", "CARRY ON" + (going.isEmpty() ? "" : " · " + going.size())}, {"new", "NEW"}}) {
            boolean on = k[0].equals(tab);
            TextView c = make(10, on ? PAPER : INK);
            c.setTypeface(Fonts.monoBold(this));
            c.setGravity(Gravity.CENTER);
            c.setText(k[1]);
            int v = (int) (5 * d);
            c.setPadding(0, v, 0, v);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(on ? INK : PAPER);
            bg.setStroke(Math.max(1, (int) (1.5f * d)), INK);
            c.setBackground(bg);
            c.setFocusable(true);
            c.setTag("pods:tab:" + k[0]);
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).edit().putString("pods_tab", k[0]).apply();
                    renderPods();
                }
            });
            c.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View x, boolean has) {
                    TextView tv = (TextView) x;
                    tv.setPaintFlags(has ? tv.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG
                            : tv.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
                }
            });
            sw.addView(c, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams swp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swp.bottomMargin = (int) (6 * d);
        podBox.addView(sw, swp);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        podBox.addView(scrollBox(list, 4));
        if (tab.equals("carry")) {
            MediaController mc = watched != null && Media.isPodcast(watched) ? watched : null;
            String playingNow = mc != null && Media.isPlaying(mc) ? Media.title(mc) : null;
            if (going.isEmpty()) {
                TextView t = make(10.5f, FADE);
                t.setText("Nothing on the go. Whatever you listen to shows up here, so a paused one is a press away.");
                t.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
                list.addView(t);
            }
            for (org.json.JSONObject o : going) list.addView(recentRow(o, o.optString("t").equals(playingNow)));
        } else if (!awake) {
            String why = Podcasts.sharedWhy();
            TextView t = make(11, FADE);
            t.setText(why == null ? "asking AntennaPod…" : "AntennaPod is asleep  ▸ wake it");
            t.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
            if (why != null) t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { launchPackage(Podcasts.PKG); }
            });
            list.addView(dpad(t, FADE, "pods:wake"));
        } else {
            pods.list("episodes", new Podcasts.Items() {
                public void got(List<android.media.browse.MediaBrowser.MediaItem> items) {
                    Object ft = focusedTag();
                    list.removeAllViews();
                    if (items.isEmpty()) list.addView(row("nothing new", ""));
                    for (int i = 0; i < Math.min(10, items.size()); i++) list.addView(podRow(pods, items.get(i)));
                    restoreFocus(ft);
                }
            });
        }

        TextView box = make(12.5f, INK);
        box.setText("▸ search podcasts…");
        int v = (int) (8 * d);
        box.setPadding((int) (10 * d), v, (int) (10 * d), v);
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { startActivity(new Intent(LauncherActivity.this, PodcastActivity.class).putExtra("screen", "search")); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (10 * d);
        podBox.addView(new FrameBox(this, dpad(box, INK, "pods:search"), d), lp);

        podBox.addView(sectionLabel("MORE"));
        for (final String[] m : new String[][]{{"up next (queue)", "queue"}, {"subscriptions", "subs"}, {"all podcasts", ""},
                {done > 0 ? "finished lately · " + done : "", "finished"}}) {
            if (m[0].isEmpty()) continue;
            TextView l = make(11.5f, INK);
            l.setText(m[0]);
            TextView rr = make(10, FADE);
            rr.setText("›");
            LinearLayout row = leaderRow(l, rr, 5);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (m[1].equals("finished")) { finishedDialog(); return; }
                    Intent i = new Intent(LauncherActivity.this, PodcastActivity.class);
                    if (!m[1].isEmpty()) i.putExtra("screen", m[1]);
                    startActivity(i);
                }
            });
            podBox.addView(dpad(row, INK, "pods:" + m[1]));
        }
        restoreFocus(focusTag);
    }

    /** A list that shows about `rows` lines and scrolls for the rest (d-pad focus scrolls it along). */
    private View scrollBox(View content, final int rows) {
        final int max = (int) (rows * 44 * d);
        ScrollView sv = new ScrollView(this) {
            @Override protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST));
            }
        };
        sv.setVerticalScrollBarEnabled(true);
        sv.setScrollbarFadingEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    /** A recent episode: cover, title, the show and what's left, a bar. OK carries on; hold forgets it. */
    private View recentRow(final org.json.JSONObject o, boolean playingNow) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        int side = (int) (30 * d);
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        GradientDrawable frame = new GradientDrawable();
        frame.setStroke(Math.max(1, (int) d), INK);
        iv.setForeground(frame);
        Podcasts.cover(this, iv, PodRecent.description(o), 20);
        r.addView(iv, new LinearLayout.LayoutParams(side, side));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = (int) (8 * d);
        r.addView(col, cp);
        TextView t = make(11, INK);
        t.setTypeface(Fonts.monoBold(this));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText((playingNow ? "▶ " : "") + o.optString("t"));
        col.addView(t);
        TextView s2 = make(9.5f, FADE);
        s2.setSingleLine(true);
        s2.setEllipsize(TextUtils.TruncateAt.END);
        String left = PodRecent.left(o);
        s2.setText(o.optString("show") + (left.isEmpty() ? "" : (o.optString("show").isEmpty() ? "" : " · ") + left));
        col.addView(s2);
        if (o.optLong("dur") > 0) {
            TextView b = make(7.5f, INK);
            b.setText(PodRecent.bar(o, 16));
            b.setLetterSpacing(-0.05f);
            col.addView(b);
        }
        final String title = o.optString("t"), show = o.optString("show");
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { carryOn(o); }
        });
        r.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View x) {
                PodRecent.forget(LauncherActivity.this, title, show);
                Toast.makeText(LauncherActivity.this, "Taken off: " + title, Toast.LENGTH_SHORT).show();
                renderPods();
                return true;
            }
        });
        return dpad(r, INK, "pods:recent:" + title);
    }

    /** Pick up where you stopped: AntennaPod's paused episode just plays; any other, AntennaPod opens at its saved place. */
    private void carryOn(org.json.JSONObject o) {
        String t = o.optString("t");
        MediaController mc = watched != null && Media.isPodcast(watched) ? watched : Media.current(this);
        if (mc != null && Media.isPodcast(mc) && t.equals(Media.title(mc))) {
            if (Media.isPlaying(mc)) { if (listenScroll != null) listenScroll.snapTo(playPage); }
            else { mc.getTransportControls().play(); Toast.makeText(this, "▶ " + t, Toast.LENGTH_SHORT).show(); }
            return;
        }
        Podcasts pods = Podcasts.shared();
        if (pods == null) {
            Toast.makeText(this, "Waking AntennaPod. Press it again in a moment.", Toast.LENGTH_LONG).show();
            launchPackage(Podcasts.PKG);
            return;
        }
        if (!o.optString("id").isEmpty()) pods.playId(o.optString("id"));
        else pods.playSearch(t);
        Toast.makeText(this, "▶ " + t + (o.optLong("pos") > 0 ? " · from " + PodRecent.clock(o.optLong("pos")) : ""), Toast.LENGTH_SHORT).show();
    }

    /** The ones heard to the end, in case one needs playing again. */
    private void finishedDialog() {
        final org.json.JSONArray rec = PodRecent.all(this);
        final List<org.json.JSONObject> fin = new java.util.ArrayList<>();
        for (int i = 0; i < rec.length(); i++) if (PodRecent.finished(rec.optJSONObject(i))) fin.add(rec.optJSONObject(i));
        if (fin.isEmpty()) return;
        String[] names = new String[fin.size()];
        for (int i = 0; i < names.length; i++) names[i] = fin.get(i).optString("t") + " · " + fin.get(i).optString("show");
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this).setTitle("Finished lately")
                .setItems(names, (dl, w) -> carryOn(fin.get(w))).setNegativeButton("Close", null).create();
        dlg.show();
        Contrast.watch(dlg.getWindow());
    }

    /** A printed cover, the episode in bold, the show underneath; OK plays it in AntennaPod. */
    private View podRow(final Podcasts pods, final android.media.browse.MediaBrowser.MediaItem it) {
        android.media.MediaDescription ds = it.getDescription();
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
        int side = (int) (30 * d);
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        GradientDrawable frame = new GradientDrawable();
        frame.setStroke(Math.max(1, (int) d), INK);
        iv.setForeground(frame);
        Podcasts.cover(this, iv, ds, 20);
        r.addView(iv, new LinearLayout.LayoutParams(side, side));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = (int) (8 * d);
        r.addView(col, cp);
        TextView t = make(11, INK);
        t.setTypeface(Fonts.monoBold(this));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(ds.getTitle());
        col.addView(t);
        TextView s2 = make(9.5f, FADE);
        s2.setSingleLine(true);
        s2.setEllipsize(TextUtils.TruncateAt.END);
        s2.setText(ds.getSubtitle() == null ? "" : ds.getSubtitle());
        col.addView(s2);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                if (pods.play(it)) Toast.makeText(LauncherActivity.this, "▶ " + it.getDescription().getTitle(), Toast.LENGTH_SHORT).show();
                else startActivity(new Intent(LauncherActivity.this, PodcastActivity.class));
            }
        });
        return dpad(r, INK, "pods:ep:" + it.getMediaId());
    }

    private void renderSpotify() {
        if (spotifyBox == null) return;
        Object focusTag = focusedTag();
        spotifyBox.removeAllViews();
        if (!Sections.on(this, "spotify") || !Spotify.installed(this)) return;
        if (SpotifyApi.connected(this)) { renderSpotifyApi(); restoreFocus(focusTag); return; }
        TextView box = make(12.5f, INK);
        box.setText("▸ play on Spotify…");
        int v = (int) (8 * d);
        box.setPadding((int) (10 * d), v, (int) (10 * d), v);
        box.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { showSpotify(); } });
        spotifyBox.addView(new FrameBox(this, dpad(box, INK, "spotify:box"), d));
        List<String[]> again = Spotify.recent(this);
        LinearLayout recent = new LinearLayout(this);
        recent.setOrientation(LinearLayout.VERTICAL);
        if (!again.isEmpty()) spotifyBox.addView(scrollBox(recent, 5));
        for (int i = 0; i < Math.min(10, again.size()); i++) {
            final String[] r = again.get(i);
            TextView l = make(11.5f, INK);
            l.setText("▶ " + r[0]);
            TextView k = make(10, FADE);
            k.setText(Spotify.kindLabel(r[1]));
            LinearLayout row = leaderRow(l, k, 6);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { playSpotify(r[0], r[1]); } });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View x) { Spotify.forget(LauncherActivity.this, r[0], r[1]); renderSpotify(); return true; }
            });
            recent.addView(dpad(row, INK, "spotify:r:" + r[0] + ":" + r[1]));
        }
        TextView link = make(10.5f, FADE);
        link.setText("▸ connect Spotify: real results, plays exactly what you pick");
        link.setPadding(0, (int) (8 * d), 0, (int) (4 * d));
        link.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { startActivity(new Intent(LauncherActivity.this, SpotifyActivity.class).putExtra("setup", true)); }
        });
        spotifyBox.addView(dpad(link, FADE, "spotify:connect"));
        restoreFocus(focusTag);
    }

    /** MUSIC, signed in to Spotify: search, your last plays, your playlists; a tap plays it on this phone. */
    private void renderSpotifyApi() {
        TextView box = make(12.5f, INK);
        box.setText("▸ search Spotify…");
        int v = (int) (8 * d);
        box.setPadding((int) (10 * d), v, (int) (10 * d), v);
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { startActivity(new Intent(LauncherActivity.this, SpotifyActivity.class)); }
        });
        spotifyBox.addView(new FrameBox(this, dpad(box, INK, "spotify:box"), d));
        LinearLayout lists = new LinearLayout(this);
        lists.setOrientation(LinearLayout.VERTICAL);
        LinearLayout outer = spotifyBox;
        spotifyBox.addView(scrollBox(lists, 6));
        spotifyBox = lists;                                          // the rows below go in the scrolling box
        List<SpotifyApi.Item> again = SpotifyApi.again(this);
        if (!again.isEmpty()) spotifyBox.addView(sectionLabel("AGAIN"));
        for (int i = 0; i < Math.min(10, again.size()); i++) {
            final SpotifyApi.Item it = again.get(i);
            TextView l = make(11.5f, INK);
            l.setText("▶ " + it.name);
            TextView k = make(10, FADE);
            k.setText(it.kind);
            LinearLayout row = leaderRow(l, k, 6);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { playSpotifyItem(it); } });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View x) { SpotifyApi.forget(LauncherActivity.this, it); renderSpotify(); return true; }
            });
            spotifyBox.addView(dpad(row, INK, "spotify:a:" + it.uri));
        }
        List<SpotifyApi.Item> pls = SpotifyApi.savedPlaylists(this);
        if (!pls.isEmpty()) spotifyBox.addView(sectionLabel("YOUR PLAYLISTS"));
        for (int i = 0; i < Math.min(10, pls.size()); i++) {
            final SpotifyApi.Item it = pls.get(i);
            TextView l = make(11.5f, INK);
            l.setText("▶ " + it.name);
            TextView k = make(10, FADE);
            k.setText(it.sub);
            LinearLayout row = leaderRow(l, k, 6);
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { playSpotifyItem(it); } });
            spotifyBox.addView(dpad(row, INK, "spotify:p:" + it.uri));
        }
        spotifyBox = outer;
        if (SpotifyApi.playlistsStale(this)) {
            final Context app = getApplicationContext();
            new Thread(new Runnable() {
                public void run() {
                    try {
                        SpotifyApi.playlists(app);
                        handler.post(new Runnable() { public void run() { renderSpotify(); } });
                    } catch (Exception ignored) {}
                }
            }).start();
        }
    }

    private void playSpotifyItem(final SpotifyApi.Item it) {
        Toast.makeText(this, "▶ " + it.name, Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                final StringBuilder why = new StringBuilder();
                final SpotifyApi.Played p = SpotifyApi.play(app, it, why);
                handler.post(new Runnable() {
                    public void run() {
                        if (p != SpotifyApi.Played.PLAYING && why.length() > 0 && why.indexOf("opened Spotify") != 0)
                            Toast.makeText(app, why, Toast.LENGTH_LONG).show();
                        renderSpotify();
                    }
                });
            }
        }).start();
    }

    /**
     * If Spotify is running, ask it quietly; if not, ask it the way a voice assistant does (it comes up and
     * plays its best match, then the launcher comes back). Watched for 10 s; only if nothing starts does
     * Spotify open on the search results instead.
     */
    private void playSpotify(final String q, final String kind) {
        android.media.session.MediaController mc = Spotify.running(this);
        final String before = mc == null ? "" : Spotify.nowKey(mc);
        boolean quiet = mc != null && Spotify.playQuiet(this, q, kind);
        if (!quiet) {
            try {
                Spotify.playFromSearchApp(this, q, kind);
            } catch (Exception e) {
                try { Spotify.openSearch(this, q, kind); } catch (Exception e2) {
                    Toast.makeText(this, "Spotify didn't take it", Toast.LENGTH_LONG).show();
                }
                return;
            }
        }
        Toast.makeText(this, "Spotify: " + q, Toast.LENGTH_SHORT).show();
        watchSpotify(q, kind, before, quiet, 0);
    }

    private void watchSpotify(final String q, final String kind, final String before, final boolean quiet, final int tries) {
        handler.postDelayed(new Runnable() {
            public void run() {
                android.media.session.MediaController now = Spotify.running(LauncherActivity.this);
                boolean playing = now != null && now.getPlaybackState() != null
                        && now.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PLAYING
                        && !Spotify.nowKey(now).equals(before);
                if (playing) {
                    if (!quiet) SpotifyApi.backHome(LauncherActivity.this);   // Spotify came up to play it: come back
                    renderSpotify();
                    return;
                }
                if (tries < 9) { watchSpotify(q, kind, before, quiet, tries + 1); return; }
                if (quiet) {                                      // the quiet way didn't start: the assistant way
                    try { Spotify.playFromSearchApp(LauncherActivity.this, q, kind); watchSpotify(q, kind, before, false, 0); }
                    catch (Exception e) { try { Spotify.openSearch(LauncherActivity.this, q, kind); } catch (Exception ignored) {} }
                } else {
                    try { Spotify.openSearch(LauncherActivity.this, q, kind); } catch (Exception ignored) {}
                }
                renderSpotify();
            }
        }, 1000);
    }

    /** Type what to play, say what it is (or not), PLAY. */
    private void showSpotify() {
        final LinearLayout col = column();
        final android.app.Dialog dlg = openSheet(col);
        col.addView(sheetTitle("Play"));
        col.addView(redRule());
        final android.widget.EditText q = new android.widget.EditText(this);
        q.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        q.setTypeface(Fonts.mono(this));
        q.setTextColor(INK);
        q.setHintTextColor(FADE);
        q.setHint("a song, artist, album or playlist");
        q.setSingleLine(true);
        q.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        android.graphics.drawable.GradientDrawable fr = new android.graphics.drawable.GradientDrawable();
        fr.setColor(0xFFFFFFFF);
        fr.setStroke((int) (2 * d), INK);
        q.setBackground(fr);
        int p = (int) (10 * d);
        q.setPadding(p, p, p, p);
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qp.topMargin = (int) (12 * d);
        col.addView(q, qp);
        final String[] kind = {"any"};
        final LinearLayout kinds = new LinearLayout(this);
        kinds.setPadding(0, (int) (10 * d), 0, 0);
        final List<TextView> chips = new ArrayList<>();
        for (final String k : Spotify.KINDS) {
            final TextView c = make(11.5f, INK);
            c.setTypeface(Fonts.monoBold(this));
            c.setGravity(Gravity.CENTER);
            c.setSingleLine(true);
            c.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
            chips.add(c);
            c.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    kind[0] = k;
                    for (int i = 0; i < chips.size(); i++)
                        chips.get(i).setText(Spotify.KINDS[i].equals(kind[0]) ? "[" + Spotify.KINDS[i] + "]" : Spotify.KINDS[i]);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            kinds.addView(new FrameBox(this, dpad(c, INK, "spk:" + k), d), lp);
        }
        for (int i = 0; i < chips.size(); i++) chips.get(i).setText(i == 0 ? "[any]" : Spotify.KINDS[i]);
        col.addView(kinds);
        final TextView go = make(15, 0xFFFFFFFF);
        go.setTypeface(Fonts.monoBold(this));
        go.setGravity(Gravity.CENTER);
        go.setText("▶  PLAY");
        go.setBackgroundColor(INK);
        go.setPadding(0, (int) (12 * d), 0, (int) (12 * d));
        final Runnable play = new Runnable() {
            public void run() {
                String s = q.getText().toString().trim();
                if (s.isEmpty()) { q.requestFocus(); return; }
                dlg.dismiss();
                playSpotify(s, kind[0]);
            }
        };
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { play.run(); } });
        go.setFocusable(true);
        go.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View x, boolean f) {
                go.setBackgroundColor(f ? 0xFFFFFFFF : INK);
                go.setTextColor(f ? INK : 0xFFFFFFFF);
            }
        });
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = (int) (14 * d);
        col.addView(new FrameBox(this, go, d), gp);
        q.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int a, KeyEvent e) { play.run(); return true; }
        });
        TextView note = make(10, FADE);
        note.setText("Spotify plays its best match. If Spotify isn't running yet it opens for a moment to start, then you're brought back.");
        note.setPadding(0, (int) (14 * d), 0, 0);
        col.addView(note);
        showSheet(dlg, col);
        q.requestFocus();
    }

    // ---------------------------------------------------------------- PODCASTS
    /** AntennaPod's queue and new episodes as a receipt; press one and it plays (now playing takes over). */
    private void showPodcasts() {
        final LinearLayout col = column();
        final android.app.Dialog dlg = openSheet(col);
        col.addView(sheetTitle("Podcasts"));
        col.addView(redRule());
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        col.addView(body);
        final TextView wait = make(11.5f, FADE);
        wait.setText("reading your queue…");
        wait.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
        body.addView(wait);
        TextView app = make(12.5f, INK);
        app.setText("open AntennaPod ↗");
        app.setPadding(0, (int) (7 * d), 0, (int) (7 * d));
        app.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { dlg.dismiss(); launchPackage(Podcasts.PKG); }
        });
        col.addView(sectionLabel("MORE"));
        col.addView(dpad(app, INK, "pod:app"));
        showSheet(dlg, col);

        final Podcasts pods = new Podcasts(this);
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) { pods.close(); restorePlace(); }
        });
        pods.load(new Podcasts.Done() {
            public void loaded(List<android.media.browse.MediaBrowser.MediaItem> queue,
                               List<android.media.browse.MediaBrowser.MediaItem> fresh) {
                if (!dlg.isShowing()) return;
                body.removeAllViews();
                addEpisodes(body, "UP NEXT", queue, 12, pods, dlg);
                addEpisodes(body, "NEW", fresh, 10, pods, dlg);
                if (queue.isEmpty() && fresh.isEmpty()) {
                    TextView t = make(11.5f, FADE);
                    t.setText("nothing queued");
                    t.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
                    body.addView(t);
                }
                Anim.lines(body, 0);
                View first = FocusFinder.getInstance().findNextFocus(body, null, View.FOCUS_DOWN);
                if (first != null) first.requestFocus();
            }

            public void failed(String why) {
                if (!dlg.isShowing()) return;
                wait.setText(why + " · open it below");
            }
        });
    }

    private void addEpisodes(LinearLayout body, String label, List<android.media.browse.MediaBrowser.MediaItem> items,
                             int max, final Podcasts pods, final android.app.Dialog dlg) {
        if (items.isEmpty()) return;
        body.addView(sectionLabel(label));
        for (int i = 0; i < Math.min(max, items.size()); i++) {
            final android.media.browse.MediaBrowser.MediaItem it = items.get(i);
            android.media.MediaDescription ds = it.getDescription();
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
            TextView n = make(11, FADE);
            n.setText(String.format(Locale.US, "%02d", i + 1));
            r.addView(n, new LinearLayout.LayoutParams((int) (28 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            TextView t = make(12.5f, INK);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setText(String.valueOf(ds.getTitle()));
            words.addView(t);
            CharSequence sub = ds.getSubtitle();
            if (sub != null && sub.length() > 0) {
                TextView s = make(10, FADE);
                s.setSingleLine(true);
                s.setEllipsize(TextUtils.TruncateAt.END);
                s.setText(sub);
                words.addView(s);
            }
            r.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    if (pods.play(it)) {
                        Toast.makeText(LauncherActivity.this, "Playing", Toast.LENGTH_SHORT).show();
                        dlg.dismiss();
                    } else {
                        dlg.dismiss();
                        launchPackage(Podcasts.PKG);
                    }
                }
            });
            body.addView(dpad(r, INK, "pod:" + label + ":" + i));
        }
    }

    // ---------------------------------------------------------------- PHONE
    private static final int PHONE_ASK = 43;

    /** Favourites and recent calls as a receipt; press one to call. */
    /** The phone is the desk phone now: speed dial, dial, Caller ID. */
    private void showPhone() {
        go(new Intent(this, DeskPhoneActivity.class));
    }

    private void launchPackage(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) go(i);
        else Toast.makeText(this, "Can't find: " + pkg, Toast.LENGTH_LONG).show();
    }

    /** Tap the time: open the phone's clock app (alarms). */
    private void openClock() {
        if (Sections.on(this, "ownapps")) { go(new Intent(this, ClockActivity.class)); return; }
        try {
            Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
            if (i.resolveActivity(getPackageManager()) != null) { go(i); return; }
        } catch (Exception ignored) {}
        String[] known = {"com.google.android.deskclock", "com.android.deskclock",
                "com.sec.android.app.clockpackage", "com.oneplus.deskclock", "com.simplemobiletools.clock"};
        for (String pkg : known) {
            Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
            if (li != null) { go(li); return; }
        }
        Toast.makeText(this, "No clock app found", Toast.LENGTH_LONG).show();
    }

    private void openEmail() {
        Intent app = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL);
        if (app.resolveActivity(getPackageManager()) != null) {
            app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            go(app);
            return;
        }
        String[] known = {"com.fsck.k9", "net.thunderbird.android", "org.kman.AquaMail",
                "ch.protonmail.android", "me.bluemail.mail", "com.google.android.gm"};
        for (String pkg : known) {
            Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
            if (li != null) { go(li); return; }
        }
        Toast.makeText(this, "No email app found", Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- paging
    private void showPage(int target) {
        int cur = flipper.getDisplayedChild();
        if (target < 0 || target > APPS || target == cur) return;
        boolean forward = target > cur;
        int w = flipper.getWidth();
        flipper.setInAnimation(slide(forward ? w : -w, 0));
        flipper.setOutAnimation(slide(0, forward ? -w : w));
        flipper.setDisplayedChild(target);
        if (target == LISTEN) { refreshMedia(); renderListen(); }
        refreshFooter();
    }

    private Animation slide(int fromX, int toX) {
        TranslateAnimation a = new TranslateAnimation(fromX, toX, 0, 0);
        boolean on = Sections.on(this, "anim");
        a.setDuration(on ? 180 : 0);
        a.setInterpolator(new android.view.animation.Interpolator() {      // three clean steps, so e-ink doesn't smear
            public float getInterpolation(float t) { return (float) Math.ceil(t * 3) / 3; }
        });
        return a;
    }

    private void refreshFooter() {
        int i = flipper.getDisplayedChild();
        String txt = mark("NEAR", i == NEAR) + " · " + mark("WEATHER", i == WEATHER) + " · " + mark("HOME", i == HOME)
                + " · " + mark("LISTEN", i == LISTEN) + " · " + mark("APPS", i == APPS);
        SpannableString sp = new SpannableString(txt);
        int a = txt.indexOf('['), b = txt.indexOf(']');
        if (a >= 0 && b > a) {
            sp.setSpan(new ForegroundColorSpan(BLUE), a, b + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), a, b + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        footer.setText(sp);
    }

    private String mark(String s, boolean on) { return on ? "[" + s + "]" : s; }

    private class Swiper extends android.view.GestureDetector.SimpleOnGestureListener {
        public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
            if (e1 == null || e2 == null) return false;
            float dx = e2.getX() - e1.getX(), dy = e2.getY() - e1.getY();
            if (Math.abs(dx) < 60 * d || Math.abs(dx) < Math.abs(dy) * 1.3f) return false;
            showPage(flipper.getDisplayedChild() + (dx > 0 ? -1 : 1));
            return true;
        }
    }

    // ---------------------------------------------------------------- view helpers
    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundColor(PAPER);
        return c;
    }

    private View pad(View v) {
        int h = (int) (20 * d);
        v.setPadding(h, (int) (14 * d), h, (int) (10 * d));
        return v;
    }

    private View wrapScroll(View v) {
        ScrollView s = new ScrollView(this);
        s.setBackgroundColor(PAPER);
        s.addView(v, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }

    private TextView make(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(this));
        return t;
    }

    /** Big League Spartan page title, like the WORKOUT masthead. */
    private TextView masthead(String s) {
        TextView t = make(24, INK);
        t.setTypeface(Fonts.display(this));
        t.setGravity(Gravity.CENTER);
        t.setText(s.toUpperCase(Locale.US));
        return t;
    }

    private TextView center(String s) {
        TextView t = make(12, FADE);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        int v = (int) (16 * d);
        t.setPadding(0, v, 0, v);
        return t;
    }

    private TextView bigLine(String s) {
        TextView t = make(18, INK);
        t.setTypeface(Fonts.monoBold(this));
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (2 * d), 0, (int) (8 * d));
        t.setText(s);
        return t;
    }

    /** A receipt line: label — dotted leader — value. */
    private View row(String label, String value) {
        TextView l = make(11.5f, FADE);
        l.setText(label);
        l.setLetterSpacing(0.05f);
        TextView val = make(11.5f, INK);
        val.setText(value);
        val.setGravity(Gravity.END);
        return leaderRow(l, val, 4);
    }

    /** label (left, wrap) ....... value (right, wrap), dotted leader filling the middle. */
    private LinearLayout leaderRow(TextView left, TextView right, int padV) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        int v = (int) (padV * d);
        r.setPadding(0, v, 0, v);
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

    /** A small label with a red rule trailing off to the right, like the page's "THE NOTES —". */
    private View sectionLabel(String s) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, (int) (12 * d), 0, (int) (6 * d));
        TextView t = make(9, FADE);
        t.setLetterSpacing(0.3f);
        t.setText(s);
        r.addView(t);
        View bar = new DashDivider(this, d, INK);              // "HOURLY - - - - - - -"
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, (int) (6 * d), 1f);
        bp.setMargins((int) (10 * d), (int) (2 * d), 0, 0);
        r.addView(bar, bp);
        return r;
    }

    private View forecastRow(String[] f) {
        String date = f[0];
        int code = parseIntSafe(f[1], -1), hi = parseIntSafe(f[2], 0), lo = parseIntSafe(f[3], 0),
                pop = parseIntSafe(f[4], 0);
        String wd;
        try {
            Date dt = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date);
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            wd = date.equals(today) ? "today"
                    : new SimpleDateFormat("EEE", Locale.US).format(dt).toLowerCase(Locale.US);
        } catch (Exception e) { wd = date; }

        TextView left = make(11.5f, INK);
        left.setText(Weather.symbol(code) + "  " + wd);
        TextView right = make(11.5f, FADE);
        right.setText(hi + "° / " + lo + "°" + (pop > 0 ? "   " + pop + "%" : ""));
        right.setGravity(Gravity.END);
        return leaderRow(left, right, 3);
    }

    /** "❄  5 pm ........ -14°  40%  12 km/h" */
    private View hourRow(String[] f, boolean now) {
        int h = parseIntSafe(f[0], 0), code = parseIntSafe(f[1], -1), temp = parseIntSafe(f[2], 0),
                pop = parseIntSafe(f[3], 0), wind = parseIntSafe(f[4], 0);
        String when = now ? "now" : Config.CLOCK_24H ? String.format(Locale.US, "%02d:00", h)
                : ((h % 12 == 0 ? 12 : h % 12) + (h < 12 ? " am" : " pm"));
        TextView left = make(11.5f, now ? INK : FADE);
        if (now) left.setTypeface(Fonts.monoBold(this));
        left.setText(Weather.symbol(code) + "  " + when);
        TextView right = make(11.5f, INK);
        String rest = (pop > 0 ? "  " + pop + "%" : "") + "  " + wind + " km/h";
        SpannableString s = new SpannableString(temp + "°" + rest);
        s.setSpan(new ForegroundColorSpan(FADE), s.length() - rest.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        right.setText(s);
        right.setGravity(Gravity.END);
        return leaderRow(left, right, 2);
    }

    /** "☁ dawson city ......... -22°  -18/-27  40%" */
    private View nearbyRow(String[] f) {
        int temp = parseIntSafe(f[1], 0), code = parseIntSafe(f[2], -1),
                hi = parseIntSafe(f[3], 0), lo = parseIntSafe(f[4], 0), pop = parseIntSafe(f[5], 0);
        TextView left = make(11.5f, INK);
        left.setText(Weather.symbol(code) + "  " + f[0]);
        TextView right = make(11.5f, INK);
        String rest = "  " + hi + "/" + lo + (pop > 0 ? "  " + pop + "%" : "");
        SpannableString s = new SpannableString(temp + "°" + rest);
        s.setSpan(new ForegroundColorSpan(FADE), s.length() - rest.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        right.setText(s);
        right.setGravity(Gravity.END);
        return leaderRow(left, right, 3);
    }

    private static int parseIntSafe(String s, int dflt) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return dflt; }
    }

    /** A bold red hairline, like the rule under the masthead. */
    /** DESK group heading: big bold word, a note on the right, a solid rule under, room above. */
    private View groupHead(String title, String hint) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, (int) (26 * d), 0, (int) (8 * d));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.BOTTOM);
        TextView t = make(19, INK);
        t.setTypeface(Fonts.display(this));
        t.setText(title);
        r.addView(t);
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        if (hint != null) {
            TextView h = make(9, FADE);
            h.setText(hint);
            h.setPadding(0, 0, 0, (int) (3 * d));
            r.addView(h);
        }
        col.addView(r);
        View line = new View(this);
        line.setBackgroundColor(INK);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, (int) (2 * d)));
        lp.topMargin = (int) (6 * d);
        col.addView(line, lp);
        return col;
    }

    private View redRule() {
        View v = new DoubleRule(this, d);                     // receipt-style ═══ under the masthead
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (5 * d));
        lp.setMargins(0, (int) (8 * d), 0, (int) (4 * d));
        v.setLayoutParams(lp);
        return v;
    }

    private View divider() {
        return new DashDivider(this, d);
    }

    /**
     * Full-screen pages stacked vertically (home, now playing, TODAY, DESK) that snap: a flick or a drag past
     * halfway moves to the next page, anything less springs back. A page set to GONE (now playing, when
     * nothing plays) is skipped; the last page can run longer than a screen and scrolls freely.
     */
    private static class SnapScroll extends ScrollView {
        private final View[] pages;
        private boolean flung;
        private View at;                                  // the page we're on
        private final LinearLayout inner;

        SnapScroll(Context c, View... pages) {
            super(c);
            this.pages = pages;
            this.at = pages[0];
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setBackgroundColor(PAPER);
            inner = new LinearLayout(c);
            inner.setOrientation(LinearLayout.VERTICAL);
            for (View v : pages)
                inner.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            addView(inner, new ScrollView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        private java.util.List<View> shown() {
            java.util.List<View> l = new java.util.ArrayList<View>();
            for (View v : pages) if (v.getVisibility() != View.GONE) l.add(v);
            return l;
        }

        private int last() { return shown().size() - 1; }

        private int page() { return Math.max(0, shown().indexOf(at)); }

        @Override
        protected void onSizeChanged(final int w, final int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            if (h <= 0 || h == oh) return;
            // a full-screen sheet hides the status bar and the height flickers: keep our place on the long page
            final int extra = oh > 0 && page() == last() ? Math.max(0, getScrollY() - page() * oh) : 0;
            post(new Runnable() { public void run() { layoutPages(h, extra); } });
        }

        private void layoutPages(final int h) { layoutPages(h, 0); }

        private void layoutPages(final int h, final int extra) {
            java.util.List<View> l = shown();
            for (int i = 0; i < l.size(); i++) {
                View v = l.get(i);
                if (v.getParent() != inner) continue;     // lent to a room of the map: it's sized there
                if (i < l.size() - 1) { v.getLayoutParams().height = h; v.setMinimumHeight(0); }
                else {
                    v.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    v.setMinimumHeight(h);                 // the last page can run longer than a screen
                }
                v.requestLayout();
            }
            post(new Runnable() { public void run() { scrollTo(0, page() * h + extra); } });
        }

        /** Back to exactly this scroll position, on whichever page it falls in. */
        void restoreY(int y) {
            int h = getHeight();
            java.util.List<View> l = shown();
            if (h > 0) at = l.get(Math.max(0, Math.min(l.size() - 1, y / h)));
            scrollTo(0, y);                               // land there at once,
            smoothScrollBy(0, 0);                         // and stop any snap still under way
        }

        /** Show or hide a page (now playing), keeping the page we're on - or going home if that one goes. */
        void setShown(View v, boolean show) {
            if ((v.getVisibility() != View.GONE) == show) return;
            if (!show && at == v) at = pages[0];
            v.setVisibility(show ? View.VISIBLE : View.GONE);
            if (getHeight() > 0) layoutPages(getHeight());
        }

        @Override
        public void fling(int velocityY) {            // replace the free fling with a snap
            flung = true;
            int h = getHeight(), y = getScrollY(), end = last() * h;
            if (h <= 0) return;
            if (y > end || (y >= end - 2 && velocityY > 0)) {
                super.fling(velocityY);               // further down the last page: scroll freely
                return;
            }
            int target = velocityY > 0 ? y / h + 1 : (y + h - 1) / h - 1;
            snapTo(Math.max(0, Math.min(last(), target)));
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) flung = false;
            return super.onInterceptTouchEvent(e);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) flung = false;
            boolean r = super.onTouchEvent(e);
            int h = getHeight();
            if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && !flung && h > 0
                    && getScrollY() < last() * h) {
                snapTo(Math.round(getScrollY() / (float) h));
            }
            return r;
        }

        @Override
        protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            if (page() != last()) return 0;
            int delta = super.computeScrollDeltaToGetChildRectOnScreen(r);
            int end = last() * getHeight();
            if (getScrollY() + delta < end) delta = end - getScrollY();
            return delta;
        }

        @Override
        public void requestChildFocus(View child, View focused) {
            super.requestChildFocus(child, focused);
            java.util.List<View> l = shown();
            int p = 0;
            for (int i = 0; i < l.size(); i++) if (inside(focused, l.get(i))) p = i;
            int y = getScrollY(), h = getHeight();
            boolean off = p < last() ? y != p * h : y < p * h;
            if (p != page() || off) snapTo(p);
        }

        /** On the last (long) page the arrows scroll through stretches with nothing to select. */
        boolean dpadScroll(View cur, View next, boolean down) {
            int h = getHeight(), y = getScrollY(), end = last() * h;
            if (h <= 0 || page() != last() || y < end - 2) return false;
            return scrollInstead(this, cur, next, down, end);
        }

        boolean isOn(View v) { return at == v; }

        void snapTo(View v) {
            int i = shown().indexOf(v);
            if (i >= 0) snapTo(i);
        }

        void snapTo(int p) {
            java.util.List<View> l = shown();
            p = Math.max(0, Math.min(l.size() - 1, p));
            at = l.get(p);
            smoothScrollTo(0, p * getHeight());
        }
    }

    /** Top and bottom of a descendant, in the scroll view's content coordinates. */
    private static int[] span(ScrollView sv, View v) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        sv.offsetDescendantRectToMyCoords(v, r);
        return new int[]{r.top, r.bottom};
    }

    /**
     * Scroll instead of moving the selection when the next stop is off screen (down) or the selected
     * row has scrolled away above (up), so long cards and lists can be read with the arrows.
     * Returns false to let the selection move as usual. top = the highest the arrows may scroll to.
     */
    private static boolean scrollInstead(ScrollView sv, View cur, View next, boolean down, int top) {
        int h = sv.getHeight(), y = sv.getScrollY();
        if (h <= 0) return false;
        int step = h * 2 / 3;
        if (down) {
            if (next != null && span(sv, next)[0] < y + h) return false;        // next stop is in view
            if (!sv.canScrollVertically(1)) return false;
            sv.smoothScrollBy(0, step);
            return true;
        }
        if (y <= top) return false;
        boolean curAbove = cur == null || span(sv, cur)[1] <= y;
        boolean nextAbove = next == null || span(sv, next)[1] <= y;
        if (!curAbove && !nextAbove) return false;
        if (!curAbove && next != null) return false;                           // ordinary move up
        sv.smoothScrollBy(0, -Math.min(step, y - top));
        return true;
    }

    /** Two thin ink lines, like the double rule across a till receipt. */
    private static class DoubleRule extends View {
        private final Paint paint = new Paint();
        private final float d;
        DoubleRule(Context c, float density) {
            super(c);
            d = density;
            paint.setColor(INK);
        }
        @Override
        protected void onDraw(Canvas c) {
            float w = Math.max(1f, Math.round(d));
            c.drawRect(0, 0, getWidth(), w, paint);
            c.drawRect(0, getHeight() - w, getWidth(), getHeight(), paint);
        }
    }

    /** A faint dashed separator between list rows. */
    private static class DashDivider extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        DashDivider(Context c, float density) { this(c, density, LINE); }
        DashDivider(Context c, float density, int color) {
            super(c);
            d = density;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, d));
            paint.setPathEffect(new DashPathEffect(new float[]{4 * d, 4 * d}, 0));
            setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (6 * d)));
        }
        @Override
        protected void onDraw(Canvas c) {
            float y = getHeight() / 2f;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }

    /** The dotted leader that fills the gap between a label and its value. */
    private static class DottedLeader extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        DottedLeader(Context c, float density) {
            super(c);
            d = density;
            paint.setColor(LINE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.6f * d);
            paint.setPathEffect(new DashPathEffect(new float[]{0.1f, 3.4f * d}, 0));
        }
        @Override
        protected void onDraw(Canvas c) {
            float y = getHeight() - 3.5f * d;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }
}
