package com.growup.launcher;

import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** The next calendar event in the coming 12 hours, read from the phone's own calendar. */
final class Agenda {
    private Agenda() {}

    static final class Event {
        final long id, begin, end;
        final String title;
        Event(long id, long begin, long end, String title) {
            this.id = id; this.begin = begin; this.end = end; this.title = title;
        }

        /** "2:00 PM · DENTIST", "NOW · STANDUP", "IN 10 MIN · BUS" */
        String line() {
            long now = System.currentTimeMillis();
            String when;
            if (begin <= now) when = "NOW";
            else if (begin - now < 60 * 60 * 1000) when = "IN " + Math.max(1, (begin - now) / 60000) + " MIN";
            else when = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm a", Locale.US).format(new Date(begin));
            String t = title == null || title.trim().isEmpty() ? "(no title)" : title.trim();
            if (t.length() > 22) t = t.substring(0, 21) + "…";
            return (when + " · " + t).toUpperCase(Locale.US);
        }

        Uri uri() { return ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id); }
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    static Event next(Context c) {
        if (!allowed(c)) return null;
        long now = System.currentTimeMillis();
        Uri.Builder b = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(b, now - 6 * 60 * 60 * 1000L);
        ContentUris.appendId(b, now + 12 * 60 * 60 * 1000L);
        String[] proj = {CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END, CalendarContract.Instances.TITLE};
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(b.build(), proj,
                    CalendarContract.Instances.ALL_DAY + "=0 AND " + CalendarContract.Instances.END + ">?"
                            + " AND " + CalendarContract.Instances.SELF_ATTENDEE_STATUS + "!="
                            + CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                    new String[]{String.valueOf(now)},
                    CalendarContract.Instances.BEGIN + " ASC");
            if (cur != null && cur.moveToFirst())
                return new Event(cur.getLong(0), cur.getLong(1), cur.getLong(2), cur.getString(3));
        } catch (Exception ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return null;
    }
}
