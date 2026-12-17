package com.growup.launcher;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Your texts, for the launcher's own Messages: every conversation from the phone's text store, and
 * sending through the phone's own SMS. The phone files what you send under Sent by itself, so it
 * shows up in Google Messages too. Text only: picture and group messages (MMS) aren't read here.
 */
final class Sms {
    private Sms() {}

    static final String[] PERMS = {Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CONTACTS};

    static boolean allowed(Context c) {
        for (String p : PERMS) if (c.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    static final class Thread {
        long id;
        String address, name, snippet;
        long date;
        int unread;
        boolean lastMine;
    }

    static final class Msg {
        String body;
        long date;
        boolean mine, failed, pending, unread;
    }

    /** Conversations, newest first. */
    static List<Thread> threads(Context c, int max) {
        Map<Long, Thread> m = new LinkedHashMap<>();
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                            Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ},
                    null, null, Telephony.Sms.DATE + " DESC");
            int rows = 0;
            while (q != null && q.moveToNext() && rows++ < 4000) {
                long id = q.getLong(0);
                int type = q.getInt(4);
                Thread t = m.get(id);
                if (t == null) {
                    if (m.size() >= max) continue;                    // still counting unread in the ones we have
                    t = new Thread();
                    t.id = id;
                    t.address = q.getString(1);
                    t.snippet = q.getString(2);
                    t.date = q.getLong(3);
                    t.lastMine = type != Telephony.Sms.MESSAGE_TYPE_INBOX;
                    m.put(id, t);
                }
                if (type == Telephony.Sms.MESSAGE_TYPE_INBOX && q.getInt(5) == 0) t.unread++;
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        List<Thread> out = new ArrayList<>(m.values());
        for (Thread t : out) t.name = name(c, t.address);
        return out;
    }

    /** One conversation, oldest first: the last `max` texts. */
    static List<Msg> messages(Context c, long thread, int max) {
        List<Msg> out = new ArrayList<>();
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ},
                    Telephony.Sms.THREAD_ID + "=?", new String[]{String.valueOf(thread)}, Telephony.Sms.DATE + " DESC");
            while (q != null && q.moveToNext() && out.size() < max) {
                Msg m = new Msg();
                m.body = q.getString(0);
                m.date = q.getLong(1);
                int type = q.getInt(2);
                m.mine = type != Telephony.Sms.MESSAGE_TYPE_INBOX;
                m.failed = type == Telephony.Sms.MESSAGE_TYPE_FAILED;
                m.pending = type == Telephony.Sms.MESSAGE_TYPE_OUTBOX || type == Telephony.Sms.MESSAGE_TYPE_QUEUED;
                m.unread = !m.mine && q.getInt(3) == 0;
                out.add(m);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        Collections.reverse(out);
        return out;
    }

    /** The conversation with this number (made if there isn't one yet), or -1. */
    static long threadFor(Context c, String address) {
        try { return Telephony.Threads.getOrCreateThreadId(c, address); } catch (Exception e) { return -1; }
    }

    /** The number of a conversation's other person. */
    static String addressOf(Context c, long thread) {
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Telephony.Sms.CONTENT_URI, new String[]{Telephony.Sms.ADDRESS},
                    Telephony.Sms.THREAD_ID + "=?", new String[]{String.valueOf(thread)}, Telephony.Sms.DATE + " DESC");
            if (q != null && q.moveToFirst()) return q.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return null;
    }

    /** Send a text; long ones go in parts. The phone files it under Sent itself. */
    @SuppressWarnings("deprecation")
    static void send(Context c, String address, String text) {
        SmsManager sm = Build.VERSION.SDK_INT >= 31 ? c.getSystemService(SmsManager.class) : SmsManager.getDefault();
        ArrayList<String> parts = sm.divideMessage(text);
        if (parts.size() == 1) sm.sendTextMessage(address, null, text, null, null);
        else sm.sendMultipartTextMessage(address, null, parts, null, null);
    }

    private static final Map<String, String> NAMES = new HashMap<>();

    /** The contact's name for a number, else the number. */
    static String name(Context c, String address) {
        if (address == null) return "?";
        String n = NAMES.get(address);
        if (n != null) return n;
        n = address;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(address)), new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
            if (q != null && q.moveToFirst() && q.getString(0) != null) n = q.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        NAMES.put(address, n);
        return n;
    }

    /** Is this the phone's texting app (the default one, or a well-known one)? */
    static boolean isTextApp(Context c, String pkg) {
        if (pkg == null) return false;
        String def = null;
        try { def = Telephony.Sms.getDefaultSmsPackage(c); } catch (Exception ignored) {}
        if (pkg.equals(def)) return true;
        return java.util.Arrays.asList("com.google.android.apps.messaging", "com.samsung.android.messaging",
                "com.android.mms", "com.android.messaging", "org.fossify.messages", "com.simplemobiletools.smsmessenger",
                "com.moez.QKSMS", "dev.octoshrimpy.quik", "com.textra", "com.verizon.messaging.vzmsgs",
                "com.oneplus.mms", "com.motorola.messaging", "com.sonyericsson.conversations").contains(pkg);
    }

    /** A notification's sender (a name or a number) as a number to text, or null. */
    static String numberFor(Context c, String who) {
        if (who == null) return null;
        String w = who.trim();
        if (w.replaceAll("[^0-9]", "").length() >= 3 && w.matches("[0-9+()\\-. ]+")) return w;
        for (String[] hit : search(c, w, 3)) if (hit[0] != null && hit[0].equalsIgnoreCase(w)) return hit[1];
        return null;
    }

    /** The contact's photo for a number (the big one if there is one), or null. */
    static android.graphics.Bitmap photo(Context c, String address) {
        if (address == null) return null;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(address)), new String[]{ContactsContract.PhoneLookup._ID}, null, null, null);
            if (q == null || !q.moveToFirst()) return null;
            Uri contact = android.content.ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, q.getLong(0));
            java.io.InputStream in = ContactsContract.Contacts.openContactPhotoInputStream(c.getContentResolver(), contact, true);
            if (in == null) return null;
            try { return android.graphics.BitmapFactory.decodeStream(in); } finally { in.close(); }
        } catch (Exception e) {
            return null;
        } finally {
            if (q != null) q.close();
        }
    }

    /** Contacts whose name or number matches what's typed: {name, number}. */
    static List<String[]> search(Context c, String typed, int max) {
        List<String[]> out = new ArrayList<>();
        if (typed.trim().isEmpty()) return out;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI,
                    Uri.encode(typed.trim())), new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null);
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (q != null && q.moveToNext() && out.size() < max) {
                String num = q.getString(1);
                if (num == null || !seen.add(num.replaceAll("[^0-9+]", ""))) continue;
                out.add(new String[]{q.getString(0), num});
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return out;
    }
}
