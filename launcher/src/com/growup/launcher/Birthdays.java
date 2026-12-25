package com.growup.launcher;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Birthdays from the phone's contacts, coming up this week, for a line on HOME: "BIRTHDAY · MOM · TODAY".
 * Read once a day (and when contacts might have changed: opening Contacts), so HOME stays quick.
 */
final class Birthdays {
    private Birthdays() {}

    static final class One {
        final long id; final String name; final int inDays, turns;
        One(long id, String name, int inDays, int turns) { this.id = id; this.name = name; this.inDays = inDays; this.turns = turns; }

        /** "MOM · TODAY", "SAM · TURNS 30 · FRI", "JO · TOMORROW" */
        String line() {
            String when = inDays == 0 ? "TODAY" : inDays == 1 ? "TOMORROW" : day(inDays);
            return name.toUpperCase(Locale.US) + (turns > 0 && turns < 120 ? " · TURNS " + turns : "") + " · " + when;
        }

        private static String day(int in) {
            Calendar c = Calendar.getInstance();
            c.add(Calendar.DAY_OF_YEAR, in);
            return new SimpleDateFormat("EEE", Locale.US).format(c.getTime()).toUpperCase(Locale.US);
        }
    }

    private static List<One> cache;
    private static String cachedFor = "";

    static void forget() { cachedFor = ""; }

    /** This week's birthdays, soonest first. Empty without contacts permission. */
    static List<One> soon(Context c, int days) {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        if (today.equals(cachedFor) && cache != null) return cache;
        List<One> out = new ArrayList<>();
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return out;
        try (Cursor q = c.getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data.CONTACT_ID, ContactsContract.Data.DISPLAY_NAME_PRIMARY, CommonDataKinds.Event.START_DATE},
                ContactsContract.Data.MIMETYPE + "=? AND " + CommonDataKinds.Event.TYPE + "=?",
                new String[]{CommonDataKinds.Event.CONTENT_ITEM_TYPE, String.valueOf(CommonDataKinds.Event.TYPE_BIRTHDAY)}, null)) {
            java.util.Set<Long> seen = new java.util.HashSet<>();
            while (q != null && q.moveToNext()) {
                long id = q.getLong(0);
                if (!seen.add(id)) continue;
                One o = parse(id, q.getString(1), q.getString(2), Calendar.getInstance(), days);
                if (o != null) out.add(o);
            }
        } catch (Exception ignored) {}
        Collections.sort(out, (a, b) -> a.inDays != b.inDays ? a.inDays - b.inDays : a.name.compareToIgnoreCase(b.name));
        cache = out;
        cachedFor = today;
        return out;
    }

    /** "--03-14", "1990-03-14", "19900314" or "03-14": when next, within `days`; the age they turn if the year is known. */
    static One parse(long id, String name, String v, Calendar now, int days) {
        if (name == null || v == null) return null;
        String d = v.trim().replaceAll("T.*$", "");
        int year = 0, m, dd;
        try {
            if (d.matches("\\d{8}")) { year = Integer.parseInt(d.substring(0, 4)); m = Integer.parseInt(d.substring(4, 6)); dd = Integer.parseInt(d.substring(6, 8)); }
            else {
                String md = d.length() >= 5 ? d.substring(d.length() - 5) : d;
                m = Integer.parseInt(md.substring(0, 2));
                dd = Integer.parseInt(md.substring(3, 5));
                if (d.matches("\\d{4}-\\d{2}-\\d{2}")) year = Integer.parseInt(d.substring(0, 4));
            }
        } catch (Exception e) { return null; }
        if (m < 1 || m > 12 || dd < 1 || dd > 31) return null;
        Calendar today = (Calendar) now.clone();
        today.set(Calendar.HOUR_OF_DAY, 0); today.set(Calendar.MINUTE, 0); today.set(Calendar.SECOND, 0); today.set(Calendar.MILLISECOND, 0);
        Calendar next = (Calendar) today.clone();
        next.set(Calendar.DAY_OF_MONTH, 1);
        next.set(Calendar.MONTH, m - 1);
        if (m == 2 && dd == 29 && next.getActualMaximum(Calendar.DAY_OF_MONTH) < 29) dd = 28;   // leap-day people: the 28th
        next.set(Calendar.DAY_OF_MONTH, Math.min(dd, next.getActualMaximum(Calendar.DAY_OF_MONTH)));
        if (next.before(today)) {
            next.add(Calendar.YEAR, 1);
            next.set(Calendar.DAY_OF_MONTH, 1);
            next.set(Calendar.MONTH, m - 1);
            next.set(Calendar.DAY_OF_MONTH, Math.min(dd == 28 && m == 2 && v.contains("02-29") ? 29 : dd, next.getActualMaximum(Calendar.DAY_OF_MONTH)));
        }
        int in = (int) Math.round((next.getTimeInMillis() - today.getTimeInMillis()) / 86400_000.0);
        if (in > days) return null;
        int turns = year > 1900 && year != 1604 ? next.get(Calendar.YEAR) - year : 0;   // 1604: phones' "no year" marker
        String first = name.trim();
        return new One(id, first, in, turns);
    }
}
