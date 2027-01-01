package com.growup.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * On-phone setup: paste the two Apps Script web-app links (Bible, workout) and turn on
 * Notification access for the message "*" dots. Links live only on the phone, never in the repo.
 */
public class SettingsActivity extends Activity {

    private EditText bible, workout, news, skip, foxNames, lbMe, friends, almanac, books;
    private float d;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        SharedPreferences p = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(0xFFFFFFFF);
        int pad = (int) (24 * d);
        col.setPadding(pad, pad, pad, pad);

        col.addView(head("SETUP"));
        col.addView(label("Bible reading web-app link"));
        bible = field(p.getString("url_bible", ""));
        col.addView(bible);
        col.addView(note("From your Bible Apps Script: the Listen link (ends in /exec?t=...)."));

        col.addView(label("Workout web-app link"));
        workout = field(p.getString("url_workout", ""));
        col.addView(workout);
        col.addView(note("From your workout Apps Script after you deploy it and run setupWorkoutListen."));

        col.addView(label("News brief link"));
        news = field(p.getString("url_news", ""));
        news.setHint("https://...");
        col.addView(news);
        col.addView(note("Your Morning Paper's web-app link (script.google.com/.../exec), or any web link."));

        col.addView(label("Keep these emails out of the inbox"));
        skip = field(p.getString(NotifService.PREF_EMAIL_SKIP, Config.EMAIL_SKIP));
        col.addView(skip);
        col.addView(note("Comma-separated words. An email whose sender or subject has any of them is left out "
                + "(your Bible, workout and Morning Paper emails)."));

        col.addView(label("The raccoon turns into a fox for messages from"));
        foxNames = field(p.getString(Raccoon.PREF_FOX, "Jo"));
        col.addView(foxNames);
        col.addView(note("Names as they show in Messages / Messenger / WhatsApp, comma-separated. "
                + "While a text from them is waiting, the raccoon is a fox (on the wallpaper too)."));

        col.addView(label("Your Letterboxd username"));
        lbMe = field(p.getString(Films.PREF_ME, ""));
        col.addView(lbMe);
        col.addView(note("FILMS on the TODAY page shows what the people you follow watched, with their stars "
                + "and reviews. Who you follow is read from your public profile once a day."));
        col.addView(label("Also show (Letterboxd usernames)"));
        friends = field(p.getString(Films.PREF_FRIENDS, ""));
        col.addView(friends);
        col.addView(note("Optional, comma-separated: anyone else to include."));

        col.addView(label("Almanac link (your Yukon town)"));
        almanac = field(p.getString(AlmanacActivity.PREF_URL, ""));
        almanac.setHint("name/yukon");
        col.addView(almanac);
        col.addView(note("The GitHub repo of your town (owner/repo), or a link to its data/almanac.json. "
                + "The ALMANAC tool draws its charts from it."));

        col.addView(label("Book tracker link"));
        books = field(p.getString(BookTracker.PREF_URL, ""));
        col.addView(books);
        col.addView(note("From the book tracker Apps Script (books/apps-script/books.gs) after you deploy it and run setupBooks. "
                + "Finished books on the reading list go into your BOOK TRACKER sheet, and the sheet's books come into READ."));

        Button save = button("Save");
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).edit()
                        .putString("url_bible", bible.getText().toString().trim())
                        .putString("url_workout", workout.getText().toString().trim())
                        .putString("url_news", news.getText().toString().trim())
                        .putString(NotifService.PREF_EMAIL_SKIP, skip.getText().toString().trim())
                        .putString(Raccoon.PREF_FOX, foxNames.getText().toString().trim())
                        .putString(Films.PREF_ME, lbMe.getText().toString().trim())
                        .putString(Films.PREF_FRIENDS, friends.getText().toString().trim())
                        .putString(AlmanacActivity.PREF_URL, almanac.getText().toString().trim())
                        .putString(BookTracker.PREF_URL, books.getText().toString().trim())
                        .apply();
                Toast.makeText(SettingsActivity.this, "Saved", Toast.LENGTH_SHORT).show();
            }
        });
        col.addView(save);

        // KEEP RUNNING: Android puts apps to sleep; LISTEN needs AntennaPod and Spotify awake.
        col.addView(gap());
        col.addView(head("KEEP RUNNING"));
        col.addView(note("Android puts apps to sleep when it thinks you aren't using them. AntennaPod and Spotify "
                + "need to stay awake for LISTEN and the podcast screen to work. \"allow\" opens that app's page: "
                + "tap Battery (or App battery usage) and choose Unrestricted."));
        keepBox = new LinearLayout(this);
        keepBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(keepBox);

        // SECTIONS: tick what shows. Changes apply when you go back to the home screen.
        col.addView(gap());
        col.addView(head("SECTIONS"));
        col.addView(note("Untick anything you don't want. Goes back to the home screen as it is."));
        for (final String[] sec : Sections.ALL) {
            if (sec[0].startsWith("#")) {
                col.addView(label(sec[0].substring(1)));
                continue;
            }
            CheckBox cb = new CheckBox(this);
            cb.setText(sec[1]);
            cb.setTextColor(0xFF111111);
            cb.setTypeface(Typeface.MONOSPACE);
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            cb.setChecked(Sections.on(this, sec[0]));
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                public void onCheckedChanged(CompoundButton b, boolean on) {
                    Sections.set(SettingsActivity.this, sec[0], on);
                }
            });
            col.addView(cb);
        }

        col.addView(gap());
        col.addView(note("Message dots (*) need Notification access:"));
        Button notif = button("Open Notification access");
        notif.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); }
                catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
                }
            }
        });
        col.addView(notif);

        col.addView(gap());
        col.addView(note("Time on the phone today (home screen + TODAY page) needs Usage access. It stays on the phone."));
        Button usage = button("Open Usage access");
        usage.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
                catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) {}
                }
            }
        });
        col.addView(usage);

        col.addView(gap());
        col.addView(note("Hide notifications on the lock screen (Android setting): Notifications > "
                + "Lock screen / Notifications on lock screen > Don't show notifications."));
        Button lockNotifs = button("Open lock screen notification settings");
        lockNotifs.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String[] tries = {"android.settings.LOCK_SCREEN_SETTINGS", "android.settings.NOTIFICATION_SETTINGS",
                        Settings.ACTION_SETTINGS};
                for (String a : tries) {
                    try { startActivity(new Intent(a)); return; } catch (Exception ignored) {}
                }
            }
        });
        col.addView(lockNotifs);

        col.addView(gap());
        CheckBox overLock = new CheckBox(this);
        overLock.setText("Show phonesmart instead of Android's lock screen clock");
        overLock.setTextColor(0xFF111111);
        overLock.setTypeface(Typeface.MONOSPACE);
        overLock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        overLock.setChecked(p.getBoolean(LauncherActivity.PREF_OVER_LOCK, true));
        overLock.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).edit()
                        .putBoolean(LauncherActivity.PREF_OVER_LOCK, on).apply();
            }
        });
        col.addView(overLock);
        col.addView(note("Waking the phone shows the phonesmart home screen. Opening anything still unlocks first (with your PIN if you have one)."));

        col.addView(gap());
        col.addView(note("Side keys: teach the launcher the keypad's keys. The one under the phone key goes back a screen, the one under the hang-up key goes home."));
        Button keys = button("Side keys");
        keys.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startActivity(new Intent(SettingsActivity.this, KeysActivity.class)); }
        });
        col.addView(keys);

        col.addView(gap());
        col.addView(note("Wallpaper: the launcher's clock look, behind your lock screen."));
        Button wall = button("Set phonesmart wallpaper");
        wall.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
                    i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            new ComponentName(SettingsActivity.this, ClockWallpaper.class));
                    startActivity(i);
                } catch (Exception e) {
                    try { startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)); }
                    catch (Exception e2) {
                        Toast.makeText(SettingsActivity.this, "This phone has no live wallpaper picker",
                                Toast.LENGTH_LONG).show();
                    }
                }
            }
        });
        col.addView(wall);
        CheckBox showTime = new CheckBox(this);
        showTime.setText("Show the big time on the wallpaper");
        showTime.setTextColor(0xFF111111);
        showTime.setTypeface(Typeface.MONOSPACE);
        showTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        showTime.setChecked(p.getBoolean(ClockWallpaper.PREF_SHOW_TIME, true));
        showTime.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE).edit()
                        .putBoolean(ClockWallpaper.PREF_SHOW_TIME, on).apply();
            }
        });
        col.addView(showTime);
        col.addView(note("Untick it if your lock screen already puts its own clock on top."));

        col.addView(gap());
        Button now = button("Show the charging clock now");
        now.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { Nightstand.open(SettingsActivity.this); }
        });
        col.addView(now);
        col.addView(note("On the charger, the launcher shows it by itself after 20 seconds with nothing pressed (or type \"clock\" in search). If your phone has screen savers, you can also pick \"phonesmart clock\" there:"));
        Button dream = button("Open Screen saver settings");
        dream.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_DREAM_SETTINGS)); }
                catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS)); } catch (Exception ignored) {}
                }
            }
        });
        col.addView(dream);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFFFFFFFF);
        sv.addView(col);
        setContentView(sv);
    }

    private TextView head(String s) {
        TextView t = base(16, 0xFF111111);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        t.setLetterSpacing(0.3f);
        t.setText("* " + s + " *");
        t.setPadding(0, 0, 0, (int) (18 * d));
        return t;
    }

    private TextView label(String s) {
        TextView t = base(13, 0xFF111111);
        t.setText(s);
        t.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        return t;
    }

    private TextView note(String s) {
        TextView t = base(12, 0xFF8A8A8A);
        t.setText(s);
        t.setPadding(0, (int) (3 * d), 0, (int) (6 * d));
        return t;
    }

    private View gap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (18 * d)));
        return v;
    }

    private EditText field(String value) {
        EditText e = new EditText(this);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextColor(0xFF111111);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        e.setSingleLine(true);
        e.setText(value);
        e.setHint("https://script.google.com/.../exec?t=...");
        e.setHintTextColor(0xFFBDBDBD);
        return e;
    }

    private Button button(String s) {
        Button bt = new Button(this);
        bt.setText(s);
        bt.setAllCaps(false);
        bt.setTextColor(Color.WHITE);
        bt.setBackgroundColor(0xFF111111);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (12 * d);
        bt.setLayoutParams(lp);
        return bt;
    }

    private TextView base(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    private LinearLayout keepBox;

    @Override
    protected void onResume() {
        super.onResume();
        renderKeep();
    }

    /** AntennaPod ........ kept awake  /  Spotify ........ ▸ allow */
    private void renderKeep() {
        if (keepBox == null) return;
        keepBox.removeAllViews();
        String[][] apps = {{"AntennaPod", Podcasts.PKG}, {"Spotify", Spotify.PKG}, {"Strava", "com.strava"}, {"OpenTracks", StravaUp.OPENTRACKS}};   // Strava: GPS keeps recording with the screen off
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        float d = getResources().getDisplayMetrics().density;
        for (final String[] a : apps) {
            if (getPackageManager().getLaunchIntentForPackage(a[1]) == null) continue;
            boolean awake = pm != null && pm.isIgnoringBatteryOptimizations(a[1]);
            TextView t = new TextView(this);
            t.setTextColor(awake ? 0xFF111111 : 0xFFC81E2E);
            t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            t.setText(a[0] + "  ·  " + (awake ? "✓ kept awake" : "▸ allow"));
            t.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
            t.setFocusable(true);
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + a[1])));
                    } catch (Exception e) {
                        try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
                        catch (Exception ignored) {}
                    }
                }
            });
            keepBox.addView(t);
        }
    }
}
