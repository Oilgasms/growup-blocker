package com.growup.launcher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CallLog;
import android.provider.ContactsContract;

import java.util.ArrayList;
import java.util.List;

/** The phone, for the launcher's own Phone sheet: starred contacts and recent calls, read on the phone only. */
final class Phone {
    private Phone() {}

    static final String[] PERMS = {Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG,
            Manifest.permission.CALL_PHONE};

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean canCall(Context c) {
        return c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
    }

    static final class Person {
        String name, number, label;
    }

    static final class Call {
        String name, number;
        int type;                 // CallLog.Calls.*_TYPE
        long time;
        int count = 1;            // the same number, several times in a row
    }

    /** Your starred contacts with a number, A to Z; their main number first. */
    static List<Person> favourites(Context c) {
        List<Person> out = new ArrayList<>();
        if (!allowed(c)) return out;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER,
                            ContactsContract.CommonDataKinds.Phone.TYPE,
                            ContactsContract.CommonDataKinds.Phone.LABEL},
                    ContactsContract.CommonDataKinds.Phone.STARRED + "=1", null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC, "
                            + ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY + " DESC");
            java.util.Set<Long> seen = new java.util.HashSet<>();
            while (q != null && q.moveToNext()) {
                if (!seen.add(q.getLong(0))) continue;                 // one number per person
                Person p = new Person();
                p.name = q.getString(1);
                p.number = q.getString(2);
                p.label = String.valueOf(ContactsContract.CommonDataKinds.Phone.getTypeLabel(c.getResources(),
                        q.getInt(3), q.getString(4))).toLowerCase(java.util.Locale.US);
                if (p.number != null) out.add(p);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return out;
    }

    /** The latest calls, newest first; the same number several times in a row counts as one line. */
    static List<Call> recents(Context c, int max) {
        List<Call> out = new ArrayList<>();
        if (!allowed(c)) return out;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE},
                    null, null, CallLog.Calls.DATE + " DESC");
            int rows = 0;
            while (q != null && q.moveToNext() && out.size() < max && rows++ < 200) {
                String num = q.getString(1);
                if (num == null || num.isEmpty()) continue;
                int type = q.getInt(2);
                Call last = out.isEmpty() ? null : out.get(out.size() - 1);
                if (last != null && same(last.number, num) && missed(last.type) == missed(type)) { last.count++; continue; }
                Call k = new Call();
                k.name = q.getString(0);
                k.number = num;
                k.type = type;
                k.time = q.getLong(3);
                out.add(k);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return out;
    }

    static boolean missed(int type) {
        return type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE;
    }

    /** ↙ missed, ↘ in, ↗ out. */
    static String arrow(int type) {
        if (missed(type)) return "↙";
        return type == CallLog.Calls.OUTGOING_TYPE ? "↗" : "↘";
    }

    private static boolean same(String a, String b) {
        String x = a.replaceAll("[^0-9]", ""), y = b.replaceAll("[^0-9]", "");
        int n = Math.min(10, Math.min(x.length(), y.length()));
        return n > 0 && x.substring(x.length() - n).equals(y.substring(y.length() - n));
    }
}
