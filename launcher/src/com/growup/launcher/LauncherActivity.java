package com.growup.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Grow Up launcher: a receipt / e-ink home screen.
 *   Home (centre): the time, and schedule shortcuts that appear only in their window.
 *   Swipe right  : the weather (built for a bike commute).
 *   Swipe left   : your apps.
 * No news here on purpose.
 */
public class LauncherActivity extends Activity {

    // Warm "thermal paper" palette.
    private static final int PAPER = 0xFFEAE7E0;
    private static final int INK = 0xFF2A2621;
    private static final int FADE = 0xFF8C8578;
    private static final int LINE = 0xFFB5AE9F;

    private static final int WEATHER = 0, HOME = 1, APPS = 2;

    private float d;
    private ViewFlipper flipper;
    private TextView footer;
    private TextView clockView, dateView;
    private LinearLayout shortcutBox, homeAppsBox, weatherBody, appsBox;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private android.view.GestureDetector gestures;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10 /* LIGHT_NAV_BAR */);

        flipper = new ViewFlipper(this);
        flipper.addView(wrapScroll(buildWeather()));   // 0
        flipper.addView(buildHome());                   // 1
        flipper.addView(wrapScroll(buildApps()));       // 2
        flipper.setDisplayedChild(HOME);

        footer = make(11, FADE);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, (int) (6 * d), 0, (int) (10 * d));
        footer.setLetterSpacing(0.15f);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        LinearLayout.LayoutParams fill = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(flipper, fill);
        root.addView(footer);
        setContentView(root);

        gestures = new android.view.GestureDetector(this, new Swiper());
        refreshFooter();

        appsBox.removeAllViews();
        TextView setup = make(18, INK);
        setup.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        setup.setText("* setup *");
        int sv = (int) (12 * d);
        setup.setPadding(0, sv, 0, sv);
        setup.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { startActivity(new Intent(LauncherActivity.this, SettingsActivity.class)); }
        });
        appsBox.addView(setup);
        appsBox.addView(divider());
        for (View v : appRows()) appsBox.addView(v);
    }

    // ---------------------------------------------------------------- lifecycle
    private final BroadcastReceiver tick = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { refreshHome(); }
    };

    /** Fired by NotifService when notifications change, so the "*" dots update at once. */
    private final BroadcastReceiver notif = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { refreshHome(); }
    };

    @Override
    protected void onResume() {
        super.onResume();
        refreshHome();
        renderWeather();
        if (Weather.isStale(this)) {
            Weather.refresh(this, new Runnable() {
                public void run() { handler.post(new Runnable() { public void run() { renderWeather(); } }); }
            });
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(tick, f);
        registerLocal(notif, new IntentFilter(NotifService.ACTION));
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(tick); } catch (RuntimeException ignored) {}
        try { unregisterReceiver(notif); } catch (RuntimeException ignored) {}
    }

    /** Register an app-internal receiver, honouring Android 13+'s exported flag requirement. */
    private void registerLocal(BroadcastReceiver r, IntentFilter f) {
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(r, f);
    }

    /** The launcher is home: Back shouldn't leave. It just returns to the clock. */
    @Override
    public void onBackPressed() {
        if (flipper.getDisplayedChild() != HOME) showPage(HOME);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        gestures.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    // ---------------------------------------------------------------- pages
    private View buildHome() {
        LinearLayout col = column();
        col.setGravity(Gravity.CENTER);

        clockView = make(72, INK);
        clockView.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        clockView.setGravity(Gravity.CENTER);
        col.addView(clockView);

        dateView = make(15, FADE);
        dateView.setGravity(Gravity.CENTER);
        dateView.setLetterSpacing(0.2f);
        col.addView(dateView);

        col.addView(divider());

        homeAppsBox = new LinearLayout(this);
        homeAppsBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        col.addView(homeAppsBox, alp);

        shortcutBox = new LinearLayout(this);
        shortcutBox.setOrientation(LinearLayout.VERTICAL);
        shortcutBox.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (6 * d);
        col.addView(shortcutBox, lp);

        return pad(col);
    }

    private View buildWeather() {
        LinearLayout col = column();
        col.addView(receiptTitle(Config.PLACE.toUpperCase(Locale.US)));
        col.addView(divider());
        weatherBody = new LinearLayout(this);
        weatherBody.setOrientation(LinearLayout.VERTICAL);
        col.addView(weatherBody);
        return pad(col);
    }

    private View buildApps() {
        LinearLayout col = column();
        col.addView(receiptTitle("APPS"));
        col.addView(divider());
        appsBox = new LinearLayout(this);
        appsBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(appsBox);
        return pad(col);
    }

    // ---------------------------------------------------------------- home content
    private void refreshHome() {
        Date now = new Date();
        clockView.setText(new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(now));
        String date = new SimpleDateFormat("EEE dd MMM yyyy", Locale.US).format(now).toUpperCase(Locale.US);
        dateView.setText(Config.CLOCK_24H ? date
                : new SimpleDateFormat("a", Locale.US).format(now).toUpperCase(Locale.US) + "   " + date);

        homeAppsBox.removeAllViews();
        boolean first = true;
        for (Config.HomeApp a : Config.HOME_APPS) {
            final String pkg = resolvePkg(a.target);
            if (pkg == null || getPackageManager().getLaunchIntentForPackage(pkg) == null) continue;  // not installed
            if (!first) homeAppsBox.addView(divider());
            first = false;
            homeAppsBox.addView(homeAppRow(a.label, pkg));
        }

        shortcutBox.removeAllViews();
        int minutes = now.getHours() * 60 + now.getMinutes();
        for (Config.Shortcut s : Config.SHORTCUTS) {
            if (inWindow(s.windows, minutes)) shortcutBox.addView(shortcutRow(s));
        }
    }

    /** "messages", "whatsapp", etc. — label left, a "*" on the right when something's unread. */
    private View homeAppRow(String label, final String pkg) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        int v = (int) (11 * d);
        r.setPadding(0, v, 0, v);

        TextView l = make(19, INK);
        l.setText(label.toLowerCase(Locale.US));

        int n = NotifService.count(pkg);
        TextView star = make(19, INK);
        star.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        star.setGravity(Gravity.END);
        star.setText(n > 0 ? stars(n) : "");

        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(star, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { launchPackage(pkg); }
        });
        return r;
    }

    private String stars(int n) {
        if (n <= 1) return "*";
        if (n == 2) return "**";
        return "*** ";   // 3+
    }

    /** "sms" → the phone's default texting app; anything else is a package name as given. */
    private String resolvePkg(String target) {
        if (!"sms".equalsIgnoreCase(target)) return target;
        String def = Telephony.Sms.getDefaultSmsPackage(this);
        return def != null ? def : "com.google.android.apps.messaging";
    }

    private View shortcutRow(final Config.Shortcut s) {
        TextView t = make(22, INK);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        t.setText("→ " + s.label.toUpperCase(Locale.US));
        int v = (int) (10 * d);
        t.setPadding(v, v, v, v);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) { launchTarget(s); }
        });
        return t;
    }

    // ---------------------------------------------------------------- weather content
    private void renderWeather() {
        if (weatherBody == null) return;
        weatherBody.removeAllViews();
        SharedPreferences p = Weather.prefs(this);
        if (p.getLong("at", 0) == 0) {
            weatherBody.addView(center("weather appears\nonce you're online"));
            return;
        }
        weatherBody.addView(bigLine(p.getInt("temp", 0) + "°C  " + Weather.condition(p.getInt("code", -1))));
        weatherBody.addView(row("FEELS LIKE", p.getInt("feels", 0) + "°C"));
        weatherBody.addView(row("WIND FROM", p.getString("from", "?") + "  " + p.getInt("wind", 0) + " km/h"));
        weatherBody.addView(row("GUSTING", p.getInt("gust", 0) + " km/h"));
        weatherBody.addView(row("RAIN/SNOW", p.getInt("pop", 0) + "%"));
        weatherBody.addView(row("HIGH / LOW", p.getInt("hi", 0) + "° / " + p.getInt("lo", 0) + "°"));
        weatherBody.addView(divider());
        weatherBody.addView(row("SUNRISE", p.getString("sunrise", "?")));
        weatherBody.addView(row("SUNSET", p.getString("sunset", "?")));
        weatherBody.addView(row("DAYLIGHT", p.getString("light", "?") + " h"));

        weatherBody.addView(divider());
        weatherBody.addView(row("MOON", Moon.symbol() + "  " + Moon.name()));
        weatherBody.addView(row("ILLUMINATED", Moon.illumination() + "%"));
        weatherBody.addView(row("NEXT FULL", Moon.daysToFull() == 0 ? "tonight" : Moon.daysToFull() + " days"));

        String days = p.getString("days", "");
        if (!days.isEmpty()) {
            weatherBody.addView(divider());
            weatherBody.addView(subhead("7 DAYS"));
            for (String entry : days.split(";")) {
                String[] f = entry.split("\\|");
                if (f.length < 5) continue;
                weatherBody.addView(forecastRow(f));
            }
        }

        weatherBody.addView(divider());
        TextView stamp = make(11, FADE);
        stamp.setGravity(Gravity.CENTER);
        stamp.setText("updated " + new SimpleDateFormat("HH:mm", Locale.US).format(new Date(p.getLong("at", 0))));
        weatherBody.addView(stamp);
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
            if (pkg.equals(getPackageName())) continue;  // don't list ourselves
            String label = ri.loadLabel(pm).toString();
            TextView t = make(18, INK);
            t.setTypeface(Typeface.MONOSPACE);
            t.setText(label.toLowerCase(Locale.US));
            int vY = (int) (12 * d);
            t.setPadding(0, vY, 0, vY);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) { launchPackage(pkg); }
            });
            out.add(t);
            out.add(divider());
        }
        if (out.isEmpty()) out.add(center("no apps found"));
        return out;
    }

    // ---------------------------------------------------------------- launching
    private void launchTarget(Config.Shortcut s) {
        String t = s.target == null ? "" : s.target.trim();
        if (t.isEmpty()) {
            Toast.makeText(this, "Set a target for \"" + s.label + "\" in Config", Toast.LENGTH_LONG).show();
        } else if (t.startsWith("read:")) {
            Intent r = new Intent(this, ReaderActivity.class);
            r.putExtra("key", t.substring("read:".length()));
            startActivity(r);
        } else if (t.equalsIgnoreCase("email")) {
            openEmail();
        } else if (t.startsWith("http://") || t.startsWith("https://") || t.startsWith("mailto:")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(t)));
            } catch (Exception e) {
                Toast.makeText(this, "Nothing on the phone can open that", Toast.LENGTH_LONG).show();
            }
        } else {
            launchPackage(t);
        }
    }

    private void launchPackage(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) startActivity(i);
        else Toast.makeText(this, "Can't find: " + pkg, Toast.LENGTH_LONG).show();
    }

    /** Open whatever email app is set up (K-9 on the Sidephone), by category first, then by name. */
    private void openEmail() {
        Intent app = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL);
        if (app.resolveActivity(getPackageManager()) != null) {
            app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(app);
            return;
        }
        String[] known = {"com.fsck.k9", "net.thunderbird.android", "org.kman.AquaMail",
                "ch.protonmail.android", "me.bluemail.mail", "com.google.android.gm"};
        for (String pkg : known) {
            Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
            if (li != null) { startActivity(li); return; }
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
        refreshFooter();
    }

    private Animation slide(int fromX, int toX) {
        TranslateAnimation a = new TranslateAnimation(fromX, toX, 0, 0);
        a.setDuration(180);
        return a;
    }

    private void refreshFooter() {
        int i = flipper.getDisplayedChild();
        footer.setText(mark("WEATHER", i == WEATHER) + "   ·   "
                + mark("HOME", i == HOME) + "   ·   " + mark("APPS", i == APPS));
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
        int h = (int) (26 * d);
        v.setPadding(h, (int) (28 * d), h, (int) (20 * d));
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
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    private TextView receiptTitle(String s) {
        TextView t = make(13, INK);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.4f);
        t.setText("* " + s + " *");
        return t;
    }

    private TextView center(String s) {
        TextView t = make(15, FADE);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        int v = (int) (20 * d);
        t.setPadding(0, v, 0, v);
        return t;
    }

    private TextView bigLine(String s) {
        TextView t = make(26, INK);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (2 * d), 0, (int) (10 * d));
        t.setText(s);
        return t;
    }

    /** A receipt line: label on the left, value right-aligned. */
    private View row(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        int v = (int) (7 * d);
        r.setPadding(0, v, 0, v);
        TextView l = make(15, FADE);
        l.setText(label);
        l.setLetterSpacing(0.05f);
        TextView val = make(15, INK);
        val.setText(value);
        val.setGravity(Gravity.END);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    private TextView subhead(String s) {
        TextView t = make(11, FADE);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.3f);
        t.setPadding(0, (int) (2 * d), 0, (int) (6 * d));
        t.setText("* " + s + " *");
        return t;
    }

    /** One forecast line: weekday + sky glyph on the left, high/low and rain chance on the right. */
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

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        int v = (int) (6 * d);
        r.setPadding(0, v, 0, v);

        TextView left = make(15, INK);
        left.setText(Weather.symbol(code) + "  " + wd);
        TextView right = make(15, FADE);
        right.setGravity(Gravity.END);
        right.setText(hi + "° / " + lo + "°" + (pop > 0 ? "   " + pop + "%" : ""));

        r.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f));
        r.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    private static int parseIntSafe(String s, int dflt) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return dflt; }
    }

    private View divider() {
        return new DashDivider(this, d);
    }

    /** A dashed tear-off rule, like a perforated receipt line. */
    private static class DashDivider extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        DashDivider(Context c, float density) {
            super(c);
            d = density;
            paint.setColor(LINE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, d));
            paint.setPathEffect(new DashPathEffect(new float[]{4 * d, 4 * d}, 0));
            setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, (int) (9 * d)));
        }
        @Override
        protected void onDraw(Canvas c) {
            float y = getHeight() / 2f;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }

    // ---------------------------------------------------------------- time windows
    /** "06:00-07:00, 21:00-23:00" → is the given minute-of-day inside any window? */
    static boolean inWindow(String windows, int minute) {
        for (String part : windows.split(",")) {
            String[] ab = part.trim().split("-");
            if (ab.length != 2) continue;
            int from = parseMin(ab[0]), to = parseMin(ab[1]);
            if (from < 0 || to < 0) continue;
            if (from <= to ? (minute >= from && minute < to) : (minute >= from || minute < to)) return true;
        }
        return false;
    }

    private static int parseMin(String hhmm) {
        String[] p = hhmm.trim().split(":");
        try {
            return Integer.parseInt(p[0]) * 60 + (p.length > 1 ? Integer.parseInt(p[1]) : 0);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
