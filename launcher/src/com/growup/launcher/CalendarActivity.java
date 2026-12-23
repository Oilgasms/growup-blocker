package com.growup.launcher;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CalendarContract;
import android.text.format.DateUtils;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * CALENDAR as a receipt: the next two weeks from the calendars on the phone (your Google calendar), a rule
 * per day, then one line per thing. OK on one prints its details; adding opens the phone's calendar.
 */
public class CalendarActivity extends ToolActivity {
    private static final int ASK = 31;
    private int screen, weeks = 2;

    static final class Ev {
        long id, begin, end;
        boolean allDay;
        String title, where, cal;
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** Everything between now (or the start of today) and `days` ahead, in order. */
    static List<Ev> upcoming(Context c, int days) {
        List<Ev> out = new ArrayList<>();
        if (!allowed(c)) return out;
        Calendar start = Calendar.getInstance();
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        long from = start.getTimeInMillis(), to = from + days * 86400000L;
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(u, from - 86400000L);                // a day either side: all-day events are stored
        ContentUris.appendId(u, to + 86400000L);                  // in UTC, so they're sorted out below
        try (Cursor q = c.getContentResolver().query(u.build(), new String[]{
                CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.VISIBLE},
                null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            while (q != null && q.moveToNext()) {
                if (q.getInt(7) == 0) continue;            // calendars you've hidden
                Ev e = new Ev();
                e.id = q.getLong(0);
                e.allDay = q.getInt(3) == 1;
                e.begin = q.getLong(1);
                e.end = q.getLong(2);
                if (e.allDay) {                             // all-day times are midnight UTC: move them to local midnight
                    int off = TimeZone.getDefault().getOffset(e.begin);
                    e.begin -= off;
                    e.end -= off;
                }
                e.title = q.getString(4) == null || q.getString(4).trim().isEmpty() ? "(no title)" : q.getString(4).trim();
                e.where = q.getString(5) == null ? "" : q.getString(5).trim();
                e.cal = q.getString(6) == null ? "" : q.getString(6);
                if (e.end <= from || e.begin >= to) continue;            // outside the days asked for
                if (e.end <= System.currentTimeMillis() && !e.allDay) continue;   // already over
                out.add(e);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** For the TOOLS row: "9:30 dentist" or "nothing today". */
    static String status(Context c) {
        if (!allowed(c)) return "allow ▸";
        for (Ev e : upcoming(c, 1)) return (e.allDay ? "" : time(e.begin) + " ") + e.title;
        return "nothing today";
    }

    static String time(long t) {
        return new SimpleDateFormat("h:mma", Locale.US).format(new Date(t)).toLowerCase(Locale.US).replace(":00", "").replace("m", "");
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!allowed(this)) requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, ASK);
        else agenda();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (screen == 0 && allowed(this) && body.getChildCount() > 0) agenda();     // back from adding one
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (allowed(this)) agenda();
        else {
            top("Calendar", "needs permission");
            para("Needs calendar access.", INK, 11);
        }
    }

    @Override
    public void onBackPressed() {
        if (screen == 1) { agenda(); return; }
        super.onBackPressed();
    }

    private void agenda() {
        screen = 0;
        List<Ev> evs = upcoming(this, weeks * 7);
        top("Calendar", evs.size() + " events · " + weeks + " weeks");
        SimpleDateFormat day = new SimpleDateFormat("EEE d MMM", Locale.US);
        String last = "";
        View first = null;
        Calendar today = Calendar.getInstance();
        for (final Ev e : evs) {
            long showDay = Math.max(e.begin, startOfToday());
            String k = day.format(new Date(showDay)).toUpperCase(Locale.US);
            if (!k.equals(last)) {
                last = k;
                label(DateUtils.isToday(showDay) ? "TODAY · " + k : isTomorrow(showDay) ? "TOMORROW · " + k : k);
            }
            String when = e.allDay ? "all day" : e.begin < startOfToday() ? "until " + time(e.end) : time(e.begin);
            View r = row(when + "  " + e.title, e.where.isEmpty() ? "" : short_(e.where), false, v -> detail(e), "ev:" + e.id + ":" + e.begin);
            if (first == null) first = r;
        }
        if (evs.isEmpty()) para("Nothing in the next " + weeks + " weeks.", FADE, 11);
        label(" ");
        row("+ add an event", "↗", true, v -> {
            try { startActivity(new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)); }
            catch (Exception ex) { toast("No calendar app to add one with"); }
        }, "add");
        if (weeks < 8) row("show further ahead", (weeks * 2) + " weeks ▸", false, v -> { weeks *= 2; agenda(); }, "more");
        if (first != null) first.requestFocus();
    }

    private static String short_(String s) { return s.length() > 18 ? s.substring(0, 17) + "…" : s; }

    private static long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static boolean isTomorrow(long t) { return DateUtils.isToday(t - 86400000L); }

    /** One thing, printed: when, where, which calendar, the notes. */
    private void detail(final Ev e) {
        screen = 1;
        SimpleDateFormat d = new SimpleDateFormat("EEE d MMM", Locale.US);
        String when = d.format(new Date(e.begin)).toLowerCase(Locale.US) + (e.allDay ? " · all day" : " · " + time(e.begin) + " – " + time(e.end));
        top(e.title, when);
        String notes = "";
        try (Cursor q = getContentResolver().query(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id),
                new String[]{CalendarContract.Events.DESCRIPTION}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) notes = q.getString(0).replaceAll("<[^>]+>", " ").trim();
        } catch (Exception ignored) {}
        if (!e.where.isEmpty()) row("where", short_(e.where), false, v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(e.where)))); } catch (Exception x) { toast("No maps app"); }
        }, "where");
        long mins = (e.end - e.begin) / 60000;
        if (!e.allDay) row("how long", mins >= 60 ? mins / 60 + "h" + (mins % 60 > 0 ? " " + mins % 60 + "m" : "") : mins + "m", false, null, null);
        if (!e.cal.isEmpty()) row("calendar", short_(e.cal), false, null, null);
        if (!notes.isEmpty()) { label("NOTES"); para(notes, INK, 11); }
        button("OPEN IN THE CALENDAR ↗", v -> {
            try { startActivity(new Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id))); }
            catch (Exception x) { toast("No calendar app"); }
        }, "open").requestFocus();
    }
}
