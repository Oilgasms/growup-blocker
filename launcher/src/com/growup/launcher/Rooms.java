package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The 25 rooms. HOME in the middle, the everyday ring round it, the now-and-then ring at the edge. */
final class Rooms {
    private Rooms() {}

    /** [y + 2][x + 2] */
    static Room[][] atlas() {
        Room[][] a = new Room[5][5];
        for (Room r : all()) a[r.y + 2][r.x + 2] = r;
        return a;
    }

    static List<Room> all() {
        List<Room> l = new ArrayList<Room>();
        // the middle
        l.add(new Home());
        // the inner ring: what you touch every day
        l.add(new Clockwork());
        l.add(new WeatherRoom());
        l.add(new Body());
        l.add(new SoundRoom());
        l.add(new Today());
        l.add(new Workbench());
        l.add(new TheDesk());
        l.add(new Library());
        // the outer ring: archives, charts and field guides (fuller rooms come next)
        l.add(new Door("WILD", "WILD", "trails & tracks", -2, -2)
                .item("field guide", NatureActivity::status, open(NatureActivity.class))
                .item("near here", c -> "the directory", page("near")));
        l.add(new Door("FIELD", "FIELD", "birds & flora", -1, -2)
                .item("natureboy", NatureActivity::status, open(NatureActivity.class)));
        l.add(new Observatory());
        l.add(new Door("MOUNT SIMA", "SIMA", "the hill", 1, -2)
                .item("mount sima", SimaActivity::status, open(SimaActivity.class)));
        l.add(new Door("SCOREBOARD", "SCORES", "nhl · f1", 2, -2)
                .item("hockey", c -> "", w -> w.host.open("sheet:hockey"))
                .reads("hockey", "hockey")
                .item("f1", c -> "", w -> w.host.open("sheet:f1"))
                .reads("f1", "f1"));
        l.add(new Door("MAP ROOM", "MAPS", "places & maps", -2, -1)
                .item("directory", c -> "what's near", page("near")));
        l.add(new Door("LEDGER", "LEDGER", "screen time & streaks", 2, -1)
                .item("screen time", Rooms::screenToday, open(AlmanacActivity.class))
                .item("almanac", AlmanacActivity::status, open(AlmanacActivity.class)));
        l.add(new Door("RECORD SHOP", "RECORDS", "spotify · mixtape", -2, 0)
                .item("spotify", c -> SpotifyApi.connected(c) ? "open" : "set up ▸", open(SpotifyActivity.class)));
        l.add(new Door("READING ROOM", "READING", "paper · bible", 2, 0)
                .item("bible", c -> Streaks.doneToday(c, "read:bible") ? "DONE" : "today's passage", w -> w.host.open("today:read:bible"))
                .item("the paper", c -> "", w -> w.host.open("today:read:news")));
        l.add(new Door("STUDIO", "STUDIO", "tuner · memos", -2, 1)
                .item("tuner", c -> "e a d g b e", open(TunerActivity.class))
                .item("memos", MemoActivity::status, open(MemoActivity.class)));
        l.add(new Door("CINEMA", "CINEMA", "watch · letterboxd", 2, 1)
                .item("watchlist", c -> "", open(WatchActivity.class))
                .item("films", c -> "", w -> w.host.open("sheet:films"))
                .reads("films", "films"));
        l.add(new Door("DARKROOM", "DARKROOM", "camera roll", -2, 2)
                .item("photos", PhotosActivity::status, open(PhotosActivity.class)));
        l.add(new Door("WALLET & SYSTEM", "WALLET", "passes · apps", -1, 2)
                .item("passes", c -> PassesActivity.count(c) == 0 ? "add one" : String.valueOf(PassesActivity.count(c)), open(PassesActivity.class))
                .item("all apps", c -> "", page("apps"))
                .item("setup", c -> "", open(SettingsActivity.class)));
        l.add(new Door("TELEGRAPH", "TELEGRAPH", "computer · relay", 0, 2)
                .item("texts on computer", TextsActivity::status, open(TextsActivity.class))
                .item("from computer", c -> Drops.unseen(c) > 0 ? Drops.unseen(c) + " new" : Drops.all(c).length() + " kept", open(DropsActivity.class)));
        l.add(new Door("FRENCH QUARTER", "FRENCH", "leçons · cards", 1, 2)
                .item("français", FrenchActivity::status, open(FrenchActivity.class)));
        l.add(new Door("CHESS PARLOUR", "CHESS", "games by post", 2, 2)
                .item("chess", ChessActivity::status, open(ChessActivity.class)));
        return l;
    }

    interface Read { String get(Context c); }
    interface Act { void run(World w); }

    static Act open(final Class<?> cls) { return w -> w.host.go(new Intent(w.getContext(), cls)); }

    static Act page(final String p) { return w -> w.host.open("page:" + p); }

    static final int INK = Room.INK, FADE = Room.FADE, RED = Room.RED, BLUE = Room.BLUE;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    static String hm(long t) {
        return new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(new Date(t));
    }

    static String dots(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(n, 5); i++) b.append('●');
        return n > 5 ? b + "+" : b.toString();
    }

    static String screenToday(Context c) {
        if (!ScreenTime.allowed(c)) return "allow ▸";
        return ScreenTime.format(ScreenTime.sum(ScreenTime.today(c)));
    }

    // ================================================================ ★ HOME (0,0)
    /** Time, people, and anything that can't wait. */
    static final class Home extends Room {
        Home() { super("HOME", "HOME", "time · people · urgent", 0, 0); }

        @Override void draw(Ink k) {
            Context c = k.c;
            Date now = new Date();
            k.w.clock.setTime(new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(now));
            if (k.w.clock.getParent() != null) ((ViewGroup) k.w.clock.getParent()).removeView(k.w.clock);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, (int) (104 * k.d));
            lp.topMargin = (int) (10 * k.d);
            k.body.addView(k.w.clock, lp);
            TextView date = k.text(kicker(c, now), 9.5f, FADE, false);
            date.setGravity(Gravity.CENTER);
            date.setLetterSpacing(0.18f);
            date.setPadding(0, (int) (8 * k.d), 0, 0);
            String glance = glance(c);
            if (!glance.isEmpty()) {
                TextView g = k.text(glance, 9.5f, INK, false);
                g.setGravity(Gravity.CENTER);
                g.setLetterSpacing(0.14f);
                g.setPadding(0, (int) (4 * k.d), 0, 0);
                PixelIcons.apply(g);
            }

            k.label("PEOPLE");
            for (final Config.HomeApp a : Config.HOME_APPS) {
                int n = k.host.count("app:" + a.target);
                if (n < 0) continue;
                k.line(a.label, n > 0 ? World.red(dots(n)) : "", () -> k.host.open("app:" + a.target), null, "home:" + a.target, INK, 12.5f);
            }
            int missed = missed(c);
            k.line("phone", missed > 0 ? World.red(missed + " MISSED") : "", () -> {
                Intent i = new Intent(c, DeskPhoneActivity.class);
                if (missed(c) > 0) i.putExtra("show", "missed");
                k.host.go(i);
            }, null, "home:phone", INK, 12.5f);
            int mail = k.host.count("email");
            if (mail >= 0)
                k.line("email", mail > 0 ? World.red(dots(mail)) : "", () -> k.host.open("email"), null, "home:email", INK, 12.5f);
            int vm = Voicemail.waiting(c);
            if (vm != 0)
                k.line("voicemail", World.red(vm > 0 ? vm + " WAITING" : "WAITING"),
                        () -> { if (c instanceof Activity) Voicemail.call((Activity) c); }, null, "home:vm", INK, 12.5f);
            int drops = Drops.unseen(c);
            if (drops > 0)
                k.line("from computer", World.red(drops + " NEW"), () -> k.host.go(new Intent(c, DropsActivity.class)), null, "home:drops", INK, 12.5f);

            k.spring();
            String urgent = urgent(c);
            if (!urgent.isEmpty()) {
                TextView u = k.text(urgent, 9.5f, INK, true);
                u.setGravity(Gravity.CENTER);
                u.setLetterSpacing(0.14f);
                u.setPadding(0, 0, 0, (int) (6 * k.d));
            }
            TextView hint = k.small("0 ATLAS · 2 4 6 8 WALK · 5 HOME · HOLD OK REFRESH");
            hint.setGravity(Gravity.CENTER);
            hint.setTextSize(8);
            hint.setPadding(0, 0, 0, (int) (6 * k.d));
        }

        @Override String badge(World w) {
            Context c = w.getContext();
            int n = Math.max(0, missed(c)) + Math.max(0, Drops.unseen(c)) + Math.max(0, w.host.count("email"));
            for (Config.HomeApp a : Config.HOME_APPS) n += Math.max(0, w.host.count("app:" + a.target));
            return n > 0 ? "!" + n : "";
        }

        static int missed(Context c) {
            try { return DeskPhone.fresh(DeskPhone.log(c, 40)); } catch (Throwable t) { return 0; }
        }

        /** "WED · 23 DEC · 72%" (battery in red at 15% or less). */
        static CharSequence kicker(Context c, Date now) {
            String date = new SimpleDateFormat("EEE · d MMM", Locale.US).format(now).toUpperCase(Locale.US);
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return date;
            int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (lvl < 0 || scale <= 0) return date;
            int pct = Math.round(100f * lvl / scale);
            boolean plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            String bat = pct + "%" + (plugged ? "+" : "");
            android.text.SpannableStringBuilder s = new android.text.SpannableStringBuilder(date + " · ");
            s.append(pct <= 15 && !plugged ? World.red(bat) : bat);
            return s;
        }

        /** "-18° ☁ CLOUDY · ALARM 6:30" from the saved forecast and the next alarm. */
        static String glance(Context c) {
            List<String> bits = new ArrayList<String>();
            SharedPreferences p = Weather.prefs(c);
            if (p.getLong("at", 0) > 0) {
                int code = p.getInt("code", -1);
                bits.add(p.getInt("temp", 0) + "° " + Weather.symbol(code) + " " + Weather.condition(code));
            }
            try {
                android.app.AlarmManager am = (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                android.app.AlarmManager.AlarmClockInfo next = am == null ? null : am.getNextAlarmClock();
                if (next != null && next.getTriggerTime() - System.currentTimeMillis() < 18 * 3600_000L)
                    bits.add("ALARM " + hm(next.getTriggerTime()));
            } catch (Throwable ignored) {}
            return android.text.TextUtils.join(" · ", bits).toUpperCase(Locale.US);
        }

        /** The one line that can't wait: focus running, a timer going, what's playing. */
        static String urgent(Context c) {
            long now = System.currentTimeMillis();
            long fu = Focus.until(c);
            if (fu > now) return "FOCUS · " + Math.max(1, (fu - now + 59999) / 60000) + " MIN LEFT";
            for (Clock.Running r : Clock.running(c))
                if (r.remaining(now) > 0) return "TIMER " + r.name.toUpperCase(Locale.US) + " · " + Clock.dur(r.remaining(now) / 1000);
            try {
                MediaController mc = Media.current(c);
                if (mc != null && Media.isPlaying(mc)) return "▶ " + Media.title(mc).toUpperCase(Locale.US);
            } catch (Throwable ignored) {}
            return Daylight.line(Calendar.getInstance(), Config.LATITUDE);
        }
    }

    // ================================================================ CLOCKWORK (0,-1)
    static final class Clockwork extends Room {
        Clockwork() { super("CLOCKWORK", "CLOCK", "timers & alarms", 0, -1); }

        @Override void draw(Ink k) {
            final Context c = k.c;
            long now = System.currentTimeMillis();
            final Act clock = open(ClockActivity.class);
            k.label("TIMERS");
            List<Clock.Running> run = Clock.running(c);
            if (run.isEmpty()) {
                List<Clock.Preset> ps = Clock.presets(c);
                for (int i = 0; i < Math.min(3, ps.size()); i++) {
                    Clock.Preset p = ps.get(i);
                    k.line(p.name, Clock.dur(p.secs) + " ▸", () -> clock.run(k.w), null, "preset:" + i);
                }
                if (ps.isEmpty()) k.line("start a timer", "▸", () -> clock.run(k.w), null, "timer:new");
            } else for (Clock.Running r : run) {
                String left = Clock.dur(r.remaining(now) / 1000) + (r.left >= 0 ? " ‖" : "");
                k.line(r.name, r.remaining(now) == 0 ? World.red("DONE") : left, () -> clock.run(k.w), null, "timer:" + r.id);
            }

            k.label("ALARMS");
            List<Clock.Alarm> on = new ArrayList<Clock.Alarm>();
            for (Clock.Alarm a : Clock.alarms(c)) if (a.on) on.add(a);
            final long t0 = now;
            Collections.sort(on, (a, b) -> Long.compare(Clock.next(a, t0), Clock.next(b, t0)));
            for (int i = 0; i < Math.min(3, on.size()); i++) {
                Clock.Alarm a = on.get(i);
                k.line(Clock.hm(a.h, a.m) + "  " + Clock.days(a.days).toLowerCase(Locale.US), Clock.until(Clock.next(a, now), now),
                        () -> clock.run(k.w), null, "alarm:" + a.id);
            }
            if (on.isEmpty()) k.line("no alarms set", "add ▸", () -> clock.run(k.w), null, "alarm:new");

            k.label("FOCUS");
            long fu = Focus.until(c);
            if (fu > now) {
                k.line("focus", Math.max(1, (fu - now + 59999) / 60000) + " MIN LEFT", () -> {}, () -> { Focus.stop(c); k.w.redraw(); }, "focus");
                k.small("HOLD OK TO END IT.");
            } else if (Focus.allowed(c)) {
                k.line("focus for 25 min", "▸", () -> { Focus.start(c, 25); k.w.redraw(); }, null, "focus");
            } else k.line("focus", "allow ▸", () -> k.host.go(new Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)), null, "focus");

            k.spring();
            TextView now2 = k.text(new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm a", Locale.US).format(new Date()).toUpperCase(Locale.US),
                    9, FADE, false);
            now2.setGravity(Gravity.CENTER);
            now2.setPadding(0, 0, 0, (int) (4 * k.d));
        }

        @Override String badge(Context c) {
            long now = System.currentTimeMillis();
            for (Clock.Running r : Clock.running(c)) return Clock.dur(r.remaining(now) / 1000);
            long best = Long.MAX_VALUE;
            for (Clock.Alarm a : Clock.alarms(c)) if (a.on) best = Math.min(best, Clock.next(a, now));
            return best == Long.MAX_VALUE || best - now > 24 * 3600_000L ? "" : hm(best);
        }
    }

    // ================================================================ WEATHER (-1,-1)
    static final class WeatherRoom extends Room {
        WeatherRoom() { super("WEATHER", "WEATHER", "now · hours · days", -1, -1); }

        @Override void draw(Ink k) {
            Context c = k.c;
            SharedPreferences p = Weather.prefs(c);
            long at = p.getLong("at", 0);
            final Act more = page("weather");
            if (at == 0) {
                k.gap(20);
                k.text("NO FORECAST YET", 12, INK, true).setGravity(Gravity.CENTER);
                k.small("IT FETCHES WHEN YOU STEP IN WITH SIGNAL, OR HOLD OK.").setGravity(Gravity.CENTER);
                return;
            }
            int code = p.getInt("code", -1);
            LinearLayout row = k.across();
            TextView big = k.make(p.getInt("temp", 0) + "°", 50, INK, false);
            big.setTypeface(Fonts.display(c));
            big.setPadding(0, (int) (6 * k.d), (int) (12 * k.d), 0);
            row.addView(big);
            LinearLayout side = new LinearLayout(c);
            side.setOrientation(LinearLayout.VERTICAL);
            side.setPadding(0, (int) (12 * k.d), 0, 0);
            TextView cond = k.make(Weather.symbol(code) + " " + Weather.condition(code).toUpperCase(Locale.US), 11, INK, true);
            PixelIcons.apply(cond);
            side.addView(cond);
            side.addView(k.make("FEELS " + p.getInt("feels", 0) + "° · HI " + p.getInt("hi", 0) + "° LO " + p.getInt("lo", 0) + "°", 9, FADE, false));
            side.addView(k.make("WIND " + p.getInt("wind", 0) + " " + p.getString("from", "") + " · GUSTS " + p.getInt("gust", 0), 9, FADE, false));
            for (int i = 1; i < side.getChildCount(); i++) side.getChildAt(i).setPadding(0, (int) (4 * k.d), 0, 0);
            row.addView(side, new LinearLayout.LayoutParams(0, WRAP, 1f));
            k.pickable(row, () -> more.run(k.w), null, "wx:now", big, cond);

            String hours = p.getString("hours", "");
            if (!hours.isEmpty()) {
                k.label("NEXT HOURS");
                String[] hs = hours.split(";");
                int n = Math.min(8, hs.length);
                float[] pops = new float[n];
                LinearLayout strip = k.across();
                boolean any = false;
                for (int i = 0; i < n; i++) {
                    String[] f = hs[i].split("\\|");
                    if (f.length < 5) continue;
                    pops[i] = parse(f[3]);
                    any |= pops[i] > 0;
                    TextView cell = k.make(f[0] + "\n" + Weather.symbol(parse(f[1])) + "\n" + f[2] + "°", 9, INK, false);
                    cell.setGravity(Gravity.CENTER);
                    cell.setLineSpacing(0, 1.25f);
                    PixelIcons.apply(cell);
                    Ink.cell(strip, cell);
                }
                if (any) {
                    k.gap(4);
                    k.add(new Room.Bars(c, pops, null), 22);
                    k.small("BARS: CHANCE OF " + (p.getInt("hi", 0) <= 0 ? "SNOW" : "RAIN") + " EACH HOUR").setGravity(Gravity.CENTER);
                }
            }
            String days = p.getString("days", "");
            if (!days.isEmpty()) {
                k.label("DAYS");
                String[] ds = days.split(";");
                for (int i = 1; i < Math.min(4, ds.length); i++) {
                    String[] f = ds[i].split("\\|");
                    if (f.length < 5) continue;
                    String name;
                    try { name = LocalDate.parse(f[0]).getDayOfWeek().toString().substring(0, 3); } catch (Exception e) { name = f[0]; }
                    int pop = parse(f[4]);
                    k.line(name + "  " + Weather.symbol(parse(f[1])) + " " + Weather.condition(parse(f[1])).toLowerCase(Locale.US),
                            f[2] + "° / " + f[3] + "°" + (pop >= 40 ? "  " + pop + "%" : ""), () -> more.run(k.w), null, "wx:day" + i);
                }
                for (int i = 0; i < k.body.getChildCount(); i++) PixelIcons.applyTree(k.body.getChildAt(i));
            }
            k.spring();
            TextView age = k.small("PRINTED " + World.age(at) + " · HOLD OK FOR A NEW ONE");
            age.setGravity(Gravity.CENTER);
            age.setPadding(0, 0, 0, (int) (4 * k.d));
        }

        static int parse(String s) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; } }

        @Override void enter(World w) { if (Weather.isStale(w.getContext())) refresh(w); }

        @Override boolean refresh(final World w) {
            final Room me = this;
            Weather.refresh(w.getContext().getApplicationContext(), () -> w.later(me));
            return false;
        }

        @Override String badge(Context c) {
            SharedPreferences p = Weather.prefs(c);
            return p.getLong("at", 0) == 0 ? "" : p.getInt("temp", 0) + "°";
        }
    }

    // ================================================================ BODY (1,-1)
    static final class Body extends Room {
        Body() { super("BODY", "BODY", "lifts · runs · commutes", 1, -1); }

        @Override void draw(Ink k) {
            Context c = k.c;
            final Act almanac = open(AlmanacActivity.class);
            boolean done = Streaks.doneToday(c, "read:workout");
            String plan = join(Brief.lines(c, "workout"));
            k.label("TODAY");
            k.line("workout", done ? World.red("DONE") : plan.isEmpty() ? "open ▸" : plan, () -> k.host.open("today:read:workout"), null, "body:workout");
            JSONObject a = load(c);
            if (a == null) {
                k.label("THE ALMANAC");
                k.line("set up the almanac", "▸", () -> almanac.run(k.w), null, "body:almanac");
                k.small("LIFTS, RUNS AND THE COMMUTE PRINT HERE ONCE ITS LINK IS IN SETUP.");
                return;
            }
            String[] under = new String[12];
            under[0] = "12W";
            under[11] = "NOW";
            k.label("LIFT SESSIONS A WEEK");
            k.add(new Room.Bars(c, weeks(arr(a, "sessions"), 1, 12), under), 44);
            JSONArray lifts = arr(a, "lifts"), runs = arr(a, "runs"), com = arr(a, "commute");
            k.line("lifts", lifts.length() + " tracked ▸", () -> almanac.run(k.w), null, "body:lifts");
            float km = 0;
            for (float v : weeks(runs, 1, 4)) km += v;
            k.label("RUNS · KM A WEEK");
            k.add(new Room.Bars(c, weeks(runs, 1, 12), under), 36);
            k.line("runs", Math.round(km) + " km in 4 weeks ▸", () -> almanac.run(k.w), null, "body:runs");
            float rides = 0;
            for (float v : weeks(com, -1, 4)) rides += v;
            k.line("commute", Math.round(rides) + " days in 4 weeks ▸", () -> almanac.run(k.w), null, "body:commute");
            k.spring();
            TextView age = k.small("ALMANAC " + World.age(AlmanacActivity.cache(c).lastModified()));
            age.setGravity(Gravity.CENTER);
            age.setPadding(0, 0, 0, (int) (4 * k.d));
        }

        static JSONObject load(Context c) {
            try {
                java.io.File f = AlmanacActivity.cache(c);
                if (!f.exists()) return null;
                byte[] b = new byte[(int) f.length()];
                java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f));
                try { in.readFully(b); } finally { in.close(); }
                return new JSONObject(new String(b, "UTF-8"));
            } catch (Exception e) { return null; }
        }

        static JSONArray arr(JSONObject o, String k) {
            JSONArray a = o.optJSONArray(k);
            return a == null ? new JSONArray() : a;
        }

        /** Per week, oldest first: the sum of column vi (or a count, vi < 0) of rows [date, ...]. */
        static float[] weeks(JSONArray rows, int vi, int n) {
            float[] out = new float[n];
            LocalDate now = LocalDate.now().with(DayOfWeek.MONDAY);
            for (int i = 0; i < rows.length(); i++) {
                JSONArray r = rows.optJSONArray(i);
                if (r == null) continue;
                LocalDate d;
                try { d = LocalDate.parse(r.optString(0).substring(0, 10)).with(DayOfWeek.MONDAY); } catch (Exception e) { continue; }
                long w = ChronoUnit.WEEKS.between(d, now);
                if (w < 0 || w >= n) continue;
                out[(int) (n - 1 - w)] += vi < 0 ? 1 : (float) r.optDouble(vi, 0);
            }
            return out;
        }

        @Override String badge(Context c) { return Streaks.doneToday(c, "read:workout") ? "DONE" : ""; }
    }

    static String join(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String l : lines) {
            String x = l.replaceFirst("^(morning|lunch|evening):\\s*", "").replaceFirst("^[·•\\-]\\s*", "");
            if (x.isEmpty()) continue;
            if (b.length() > 0) b.append(" · ");
            b.append(x);
        }
        return b.toString();
    }

    // ================================================================ SOUND ROOM (-1,0)
    static final class SoundRoom extends Room {
        SoundRoom() { super("SOUND ROOM", "SOUND", "player · sounds · podcasts", -1, 0); }

        @Override void draw(Ink k) {
            final Context c = k.c;
            MediaController mc = null;
            try { mc = Media.current(c); } catch (Throwable ignored) {}
            if (mc != null) {
                final MediaController m = mc;
                k.label("NOW PLAYING · " + String.valueOf(Media.label(mc.getPackageName())).toUpperCase(Locale.US));
                TextView t = k.text(Media.title(mc), 13, INK, true);
                t.setMaxLines(2);
                t.setPadding(0, (int) (4 * k.d), 0, 0);
                TextView s = k.text(Media.subtitle(mc), 10, FADE, false);
                s.setMaxLines(1);
                s.setPadding(0, (int) (3 * k.d), 0, (int) (6 * k.d));
                long dur = NowPlaying.duration(mc), pos = NowPlaying.position(mc);
                if (dur > 0) {
                    k.add(new Stipple(c, Math.min(1f, pos / (float) dur)), 10);
                    TextView when = k.small(PodRecent.clock(pos) + " / " + PodRecent.clock(dur));
                    when.setGravity(Gravity.END);
                }
                boolean playing = Media.isPlaying(mc);
                k.line(playing ? "‖ pause" : "▶ play", "", () -> {
                    PlaybackState st = m.getPlaybackState();
                    if (st != null && st.getState() == PlaybackState.STATE_PLAYING) m.getTransportControls().pause();
                    else m.getTransportControls().play();
                    k.w.ui.postDelayed(k.w::redraw, 400);
                }, null, "snd:play");
                k.line("▸▸ next", "", () -> { m.getTransportControls().skipToNext(); k.w.ui.postDelayed(k.w::redraw, 600); }, null, "snd:next");
            } else {
                k.label("NOW PLAYING");
                k.small("NOTHING PLAYING. PICK SOMETHING BELOW.");
            }
            k.label("SOUNDS");
            String playing = SoundsService.playing;
            k.line(playing != null ? playing.toLowerCase(Locale.US) : "rain · fire · river", playing != null ? SoundsService.left() : SoundsActivity.status(c),
                    () -> open(SoundsActivity.class).run(k.w), null, "snd:sounds");
            k.label("PODCASTS");
            JSONArray pods = PodRecent.all(c);
            int shown = 0;
            for (int i = 0; i < pods.length() && shown < 2; i++) {
                JSONObject o = pods.optJSONObject(i);
                if (o == null || PodRecent.finished(o)) continue;
                shown++;
                k.line(o.optString("t"), PodRecent.left(o), () -> open(PodcastActivity.class).run(k.w), null, "snd:pod" + i);
            }
            k.line(shown == 0 ? "podcasts" : "all podcasts", "▸", () -> open(PodcastActivity.class).run(k.w), null, "snd:pods");
        }

        @Override String badge(Context c) {
            try {
                MediaController mc = Media.current(c);
                if (mc != null && Media.isPlaying(mc)) return "▶";
            } catch (Throwable ignored) {}
            return SoundsService.playing != null ? "≈" : "";
        }
    }

    // ================================================================ TODAY (1,0)
    /** The daily four, with this week's marks. */
    static final class Today extends Room {
        Today() { super("TODAY", "TODAY", "the daily four", 1, 0); }

        static final String[] KEYS = {"read:workout", "read:bible", "french", "chess"};
        static final String[] NAMES = {"workout", "bible", "french", "chess"};

        @Override void draw(Ink k) {
            final Context c = k.c;
            Calendar cal = Calendar.getInstance();
            TextView date = k.text(new SimpleDateFormat("EEEE d MMMM", Locale.US).format(cal.getTime()).toUpperCase(Locale.US), 9, FADE, false);
            date.setLetterSpacing(0.15f);
            date.setGravity(Gravity.CENTER);
            date.setPadding(0, (int) (6 * k.d), 0, (int) (2 * k.d));
            k.label("TODAY");
            for (int i = 0; i < 4; i++) {
                final int ix = i;
                boolean done = Streaks.doneToday(c, KEYS[i]);
                String sum;
                if (i < 2) sum = join(Brief.lines(c, NAMES[i]));
                else if (i == 2) sum = FrenchActivity.status(c);
                else sum = ChessActivity.status(c);
                if (sum == null || sum.isEmpty()) sum = "open ▸";
                k.line(NAMES[i], done ? World.red("DONE") : sum, () -> {
                    if (ix == 0) k.host.open("today:read:workout");
                    else if (ix == 1) k.host.open("today:read:bible");
                    else if (ix == 2) open(FrenchActivity.class).run(k.w);
                    else open(ChessActivity.class).run(k.w);
                }, null, "today:" + NAMES[i]);
            }
            k.label("THIS WEEK");
            String[] dates = new String[7];
            Calendar mon = Calendar.getInstance();
            int back = (mon.get(Calendar.DAY_OF_WEEK) + 5) % 7;                 // days since Monday
            mon.add(Calendar.DAY_OF_YEAR, -back);
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            for (int i = 0; i < 7; i++) { dates[i] = iso.format(mon.getTime()); mon.add(Calendar.DAY_OF_YEAR, 1); }
            TextView headRow = k.text(String.format(Locale.US, "%-9s", "") + "M T W T F S S", 10, FADE, false);
            headRow.setPadding((int) (4 * k.d), 0, 0, (int) (2 * k.d));
            for (int i = 0; i < 3; i++) {
                StringBuilder b = new StringBuilder(String.format(Locale.US, "%-9s", NAMES[i]));
                for (int dI = 0; dI < 7; dI++) {
                    b.append(dI > back ? '·' : Streaks.doneOn(c, KEYS[i], dates[dI]) ? '●' : '○');
                    if (dI < 6) b.append(' ');
                }
                TextView r = k.text(b.toString(), 10, INK, false);
                r.setPadding((int) (4 * k.d), (int) (3 * k.d), 0, (int) (3 * k.d));
            }
            k.spring();
            int n = 0;
            for (String key : KEYS) if (Streaks.doneToday(c, key)) n++;
            if (n == 4) {
                TextView st = k.stamp("ALL FOUR DONE");
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                lp.bottomMargin = (int) (12 * k.d);
                k.body.addView(st, lp);
            } else {
                TextView left = k.small((4 - n) + " TO GO TODAY");
                left.setGravity(Gravity.CENTER);
                left.setPadding(0, 0, 0, (int) (4 * k.d));
            }
        }

        @Override String badge(Context c) {
            int n = 0;
            for (String key : KEYS) if (Streaks.doneToday(c, key)) n++;
            return n + "/4";
        }
    }

    // ================================================================ WORKBENCH (-1,1)
    static final class Workbench extends Room {
        Workbench() { super("WORKBENCH", "BENCH", "look up · sums · words", -1, 1); }

        @Override void draw(Ink k) {
            final Context c = k.c;
            k.gap(4);
            k.line("ask anything", "/ ▸", () -> k.host.open("ask"), null, "bench:ask", INK, 13f);
            Ask.Answer last = Ask.last(c);
            if (last != null && !last.title.isEmpty()) {
                k.label("LAST LOOK-UP" + (last.kind.isEmpty() ? "" : " · " + last.kind));
                TextView t = k.text(last.title, 12, INK, true);
                t.setMaxLines(2);
                t.setPadding(0, (int) (4 * k.d), 0, (int) (2 * k.d));
                int shown = 0;
                for (String l : last.lines) {
                    if (l.trim().isEmpty() || shown == 3) continue;
                    TextView x = k.small(l);
                    x.setMaxLines(2);
                    shown++;
                }
            }
            List<Tape.Entry> tape = Tape.entries(c);
            k.label("SUMS");
            if (!tape.isEmpty())
                k.line("the tape (" + tape.size() + ")", "= " + Ask.fmt(Tape.total(tape)), () -> open(CalculatorActivity.class).run(k.w), null, "bench:tape");
            k.line("calculator", CalculatorActivity.status(c), () -> open(CalculatorActivity.class).run(k.w), null, "bench:calc");
            k.label("WORDS KEPT");
            JSONArray words = Words.all(c);
            if (words.length() > 0) {
                JSONObject w = words.optJSONObject(0);
                k.line(w.optString("w"), words.length() + " kept ▸", () -> open(WordsActivity.class).run(k.w), null, "bench:words");
            } else k.small("LOOK A WORD UP AND KEEP IT: IT LANDS HERE.");
        }
    }

    // ================================================================ THE DESK (0,1)
    static final class TheDesk extends Room {
        TheDesk() { super("THE DESK", "DESK", "calendar · to do · lists", 0, 1); }

        @Override void draw(Ink k) {
            final Context c = k.c;
            k.label("COMING UP");
            if (CalendarActivity.allowed(c)) {
                List<CalendarActivity.Ev> evs = CalendarActivity.upcoming(c, 3);
                for (int i = 0; i < Math.min(3, evs.size()); i++) {
                    CalendarActivity.Ev e = evs.get(i);
                    String when = new SimpleDateFormat("EEE", Locale.US).format(new Date(e.begin)).toLowerCase(Locale.US)
                            + (e.allDay ? "" : " " + CalendarActivity.time(e.begin));
                    k.line(e.title, when, () -> open(CalendarActivity.class).run(k.w), null, "desk:ev" + i);
                }
                if (evs.isEmpty()) k.line("nothing for 3 days", "▸", () -> open(CalendarActivity.class).run(k.w), null, "desk:cal");
            } else k.line("calendar", "allow ▸", () -> open(CalendarActivity.class).run(k.w), null, "desk:cal");

            k.label("TO DO · OK TICKS · HOLD OK BINS");
            List<Todos.Item> items = Todos.load(c);
            int shown = 0;
            for (int i = 0; i < items.size() && shown < 5; i++) {
                final int ix = i;
                Todos.Item it = items.get(i);
                if (it.done && shown >= 3) continue;
                shown++;
                k.line((it.done ? "☑ " : "☐ ") + it.text, "", () -> { Todos.toggle(c, ix); k.w.redraw(); },
                        () -> { Todos.remove(c, ix); k.w.redraw(); }, "desk:todo" + i, it.done ? FADE : INK, 11.5f);
            }
            k.line("+ add one", "", () -> k.host.open("todo:add"), null, "desk:add");

            k.label("LISTS");
            k.line("groceries", Groceries.status(c), () -> open(GroceriesActivity.class).run(k.w), null, "desk:groc");
            k.line("notes", NotesActivity.status(c), () -> open(NotesActivity.class).run(k.w), null, "desk:notes");
        }

        @Override String badge(Context c) {
            int left = 0;
            for (Todos.Item it : Todos.load(c)) if (!it.done) left++;
            return left > 0 ? left + " TO DO" : "";
        }
    }

    // ================================================================ LIBRARY (1,1)
    static final class Library extends Room {
        Library() { super("LIBRARY", "LIBRARY", "books · words", 1, 1); }

        @Override void draw(Ink k) {
            final Context c = k.c;
            final Act reading = open(ReadingActivity.class);
            JSONArray books = Books.all(c);
            int want = 0, read = 0, shown = 0;
            k.label("READING NOW");
            for (int i = 0; i < books.length(); i++) {
                JSONObject o = books.optJSONObject(i);
                if (o == null) continue;
                String s = o.optString("s");
                if (Books.WANT.equals(s)) want++;
                if (Books.DONE.equals(s)) read++;
                if (!Books.READING.equals(s) || shown >= 2) continue;
                shown++;
                LinearLayout box = new LinearLayout(c);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding((int) (4 * k.d), (int) (6 * k.d), (int) (4 * k.d), (int) (6 * k.d));
                TextView t = k.make(o.optString("t"), 12.5f, INK, true);
                t.setMaxLines(2);
                TextView a = k.make(o.optString("a"), 9.5f, FADE, false);
                a.setPadding(0, (int) (3 * k.d), 0, (int) (5 * k.d));
                box.addView(t);
                box.addView(a);
                int p = o.optInt("p"), n = o.optInt("n");
                if (n > 0) {
                    box.addView(new Stipple(c, Math.min(1f, p / (float) n)), new LinearLayout.LayoutParams(MATCH, (int) (9 * k.d)));
                    TextView pg = k.make("P." + p + " OF " + n + " · " + Math.round(100f * p / n) + "%", 8.5f, FADE, false);
                    pg.setPadding(0, (int) (3 * k.d), 0, 0);
                    box.addView(pg);
                } else if (p > 0) box.addView(k.make("P." + p, 8.5f, FADE, false));
                k.pickable(box, () -> reading.run(k.w), null, "lib:book" + i, t);
                k.add(box);
            }
            if (shown == 0) k.small("NOTHING ON THE GO. PICK ONE FROM WANT TO READ.");
            k.label("SHELVES");
            k.line("want to read", String.valueOf(want), () -> reading.run(k.w), null, "lib:want");
            k.line("read", String.valueOf(read), () -> reading.run(k.w), null, "lib:read");
            k.label("WORDS");
            JSONArray words = Words.all(c);
            k.line(words.length() == 0 ? "saved words" : words.optJSONObject(0).optString("w"), words.length() + " kept",
                    () -> open(WordsActivity.class).run(k.w), null, "lib:words");
        }

        @Override String badge(Context c) {
            JSONArray books = Books.all(c);
            for (int i = 0; i < books.length(); i++) {
                JSONObject o = books.optJSONObject(i);
                if (o != null && Books.READING.equals(o.optString("s")) && o.optInt("p") > 0) return "P." + o.optInt("p");
            }
            return "";
        }
    }

    // ================================================================ OBSERVATORY (0,-2)
    static final class Observatory extends Room {
        Observatory() { super("OBSERVATORY", "OBSERV", "sun · moon · dark", 0, -2); }

        @Override void draw(Ink k) {
            Context c = k.c;
            k.gap(6);
            k.add(new SunArc(c), 150);
            SharedPreferences p = Weather.prefs(c);
            k.label("SKY");
            String rise = p.getString("sunrise", ""), set = p.getString("sunset", "");
            if (!rise.isEmpty()) k.line("sun", "UP " + rise + " · DOWN " + set, () -> page("weather").run(k.w), null, "obs:sun");
            k.line("moon", Moon.name().toLowerCase(Locale.US) + " · " + Moon.illumination() + "%", () -> page("weather").run(k.w), null, "obs:moon");
            if (p.getLong("at", 0) > 0)
                k.line("tonight's cloud", p.getInt("cloud_night", 0) + "%", () -> page("weather").run(k.w), null, "obs:cloud");
            k.small(Daylight.line(Calendar.getInstance(), Config.LATITUDE));
        }

        @Override String badge(Context c) { return Moon.illumination() + "%"; }
    }

    // ================================================================ a plain door (the outer ring for now)
    static final class Door extends Room {
        private final List<String> labels = new ArrayList<String>();
        private final List<Read> reads = new ArrayList<Read>();
        private final List<Act> acts = new ArrayList<Act>();
        private final List<String> summaries = new ArrayList<String>();

        Door(String name, String shortName, String job, int x, int y) { super(name, shortName, job, x, y); }

        Door item(String label, Read read, Act act) {
            labels.add(label);
            reads.add(read);
            acts.add(act);
            summaries.add(null);
            return this;
        }

        /** The last item's readout comes from the launcher's own summary for that thing. */
        Door reads(String label, String summary) {
            summaries.set(summaries.size() - 1, summary);
            return this;
        }

        @Override void draw(Ink k) {
            k.gap(6);
            for (int i = 0; i < labels.size(); i++) {
                final Act a = acts.get(i);
                String r = "";
                try {
                    r = summaries.get(i) != null ? k.host.summary(summaries.get(i)) : reads.get(i).get(k.c);
                } catch (Throwable ignored) {}
                k.line(labels.get(i), r == null ? "" : r, () -> a.run(k.w), null, "door:" + i, INK, 12.5f);
            }
        }
    }
}
