package com.growup.launcher;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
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
 * shows up in Google Messages too. Group and picture messages (MMS) are read too: who sent each
 * one, its words and its pictures. Sending is to one person by text.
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
        List<String> addresses = new ArrayList<>();
        long date;
        int unread;
        boolean lastMine, group;
    }

    static final class Msg {
        String body, from;                                    // from: their number (for groups)
        long date;
        boolean mine, failed, pending, unread;
        final List<Long> pictures = new ArrayList<>();        // MMS part ids
    }

    private static final Uri THREADS = Uri.parse("content://mms-sms/conversations?simple=true");
    private static final Uri MMS = Uri.parse("content://mms");
    private static final Map<String, String> CANON = new java.util.concurrent.ConcurrentHashMap<>();   // the phone and computer use it at once

    /** A thread's people, from the phone's list of numbers. */
    private static List<String> addresses(Context c, String ids) {
        List<String> out = new ArrayList<>();
        if (ids == null) return out;
        for (String id : ids.trim().split(" ")) {
            if (id.isEmpty()) continue;
            String a = CANON.get(id);
            if (a == null) {
                Cursor q = null;
                try {
                    q = c.getContentResolver().query(Uri.parse("content://mms-sms/canonical-address/" + id),
                            new String[]{"address"}, null, null, null);
                    if (q != null && q.moveToFirst()) a = q.getString(0);
                } catch (Exception ignored) {
                } finally {
                    if (q != null) q.close();
                }
                if (a != null) CANON.put(id, a);
            }
            if (a != null && !a.isEmpty()) out.add(a);
        }
        return out;
    }

    /** "Kai, Jo, Mum" or "Kai, Jo, Mum +2". */
    static String groupName(Context c, List<String> addresses) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (String a : addresses) {
            if (n == 3) { b.append(" +").append(addresses.size() - 3); break; }
            String nm = name(c, a);
            if (!nm.equals(a) && nm.indexOf(' ') > 0) nm = nm.substring(0, nm.indexOf(' '));
            b.append(n++ > 0 ? ", " : "").append(nm);
        }
        return b.toString();
    }

    /** A conversation's people (more than one for a group). */
    static List<String> recipients(Context c, long thread) {
        Cursor q = null;
        try {
            q = c.getContentResolver().query(THREADS, new String[]{"_id", "recipient_ids"}, null, null, null);
            while (q != null && q.moveToNext()) if (q.getLong(0) == thread) return addresses(c, q.getString(1));
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        List<String> one = new ArrayList<>();
        String a = addressOf(c, thread);
        if (a != null) one.add(a);
        return one;
    }

    /** Conversations, newest first: texts, groups and picture messages. */
    static List<Thread> threads(Context c, int max) {
        List<Thread> out = new ArrayList<>();
        Map<Long, Thread> byId = new HashMap<>();
        Map<Long, String> tableSnippet = new HashMap<>();          // the phone's own line for the latest message
        Cursor q = null;
        try {
            q = c.getContentResolver().query(THREADS, new String[]{"_id", "date", "recipient_ids", "snippet"},
                    null, null, "date DESC");
            while (q != null && q.moveToNext() && out.size() < max) {
                Thread t = new Thread();
                t.id = q.getLong(0);
                t.date = q.getLong(1);
                t.addresses = addresses(c, q.getString(2));
                if (t.addresses.isEmpty()) continue;
                t.snippet = q.getString(3);
                tableSnippet.put(t.id, t.snippet);
                t.address = t.addresses.get(0);
                t.group = t.addresses.size() > 1;
                out.add(t);
                byId.put(t.id, t);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        if (out.isEmpty()) return smsThreads(c, max);
        Map<Long, Long> latest = new HashMap<>();
        try {                                                       // texts: unread, and who wrote last
            q = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.THREAD_ID, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ},
                    null, null, Telephony.Sms.DATE + " DESC");
            int rows = 0;
            while (q != null && q.moveToNext() && rows++ < 4000) {
                Thread t = byId.get(q.getLong(0));
                if (t == null) continue;
                int type = q.getInt(3);
                if (!latest.containsKey(t.id)) {
                    latest.put(t.id, q.getLong(2));
                    t.snippet = q.getString(1);
                    t.lastMine = type != Telephony.Sms.MESSAGE_TYPE_INBOX;
                }
                if (type == Telephony.Sms.MESSAGE_TYPE_INBOX && q.getInt(4) == 0 && q.getLong(2) > seen(c, t.id)) t.unread++;
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        try {                                                       // picture and group messages
            q = c.getContentResolver().query(MMS, new String[]{"thread_id", "date", "msg_box", "read"}, null, null, "date DESC");
            int rows = 0;
            Map<Long, Boolean> seen = new HashMap<>();
            while (q != null && q.moveToNext() && rows++ < 2000) {
                Thread t = byId.get(q.getLong(0));
                if (t == null) continue;
                long date = q.getLong(1) * 1000L;
                int box = q.getInt(2);
                if (!seen.containsKey(t.id)) {
                    seen.put(t.id, true);
                    Long smsDate = latest.get(t.id);
                    if (smsDate == null || date > smsDate) {
                        t.lastMine = box != 1;
                        String ts = tableSnippet.get(t.id);
                        t.snippet = ts == null || ts.trim().isEmpty() ? "▣ picture" : ts;
                    }
                }
                if (box == 1 && q.getInt(3) == 0 && date > seen(c, t.id)) t.unread++;
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        for (Thread t : out) t.name = t.group ? groupName(c, t.addresses) : name(c, t.address);
        return out;
    }

    /** The old way, texts only: if the phone won't list its conversations. */
    private static List<Thread> smsThreads(Context c, int max) {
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
                if (type == Telephony.Sms.MESSAGE_TYPE_INBOX && q.getInt(5) == 0 && q.getLong(3) > seen(c, id)) t.unread++;
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        List<Thread> out = new ArrayList<>(m.values());
        for (Thread t : out) { t.name = name(c, t.address); t.addresses.add(t.address); }
        return out;
    }

    // ---------------------------------------------------------------- read / unread
    // Only the phone's default texting app may mark texts read, so opening a chat here wouldn't clear
    // them: the launcher remembers when you last opened each chat, and anything older isn't new.
    private static SharedPreferences seenPrefs(Context c) { return c.getSharedPreferences("sms_seen", Context.MODE_PRIVATE); }

    static long seen(Context c, long thread) { return seenPrefs(c).getLong(String.valueOf(thread), 0); }

    /** You've opened this chat: everything in it so far is read (and marked read too, where the phone lets us). */
    static void markSeen(Context c, long thread) {
        if (thread < 0) return;
        seenPrefs(c).edit().putLong(String.valueOf(thread), System.currentTimeMillis()).apply();
        try {
            ContentValues v = new ContentValues();
            v.put("read", 1);
            String[] arg = {String.valueOf(thread)};
            c.getContentResolver().update(Telephony.Sms.CONTENT_URI, v, "thread_id=? AND read=0", arg);
            c.getContentResolver().update(MMS, v, "thread_id=? AND read=0", arg);
        } catch (Exception ignored) {}                          // not the default texting app: the memory above does it
    }

    /** One conversation, oldest first: the last `max` texts. */
    static List<Msg> messages(Context c, long thread, int max) {
        List<Msg> out = new ArrayList<>();
        long seenAt = seen(c, thread);
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ, Telephony.Sms.ADDRESS},
                    Telephony.Sms.THREAD_ID + "=?", new String[]{String.valueOf(thread)}, Telephony.Sms.DATE + " DESC");
            while (q != null && q.moveToNext() && out.size() < max) {
                Msg m = new Msg();
                m.body = q.getString(0);
                m.date = q.getLong(1);
                int type = q.getInt(2);
                m.mine = type != Telephony.Sms.MESSAGE_TYPE_INBOX;
                m.failed = type == Telephony.Sms.MESSAGE_TYPE_FAILED;
                m.pending = type == Telephony.Sms.MESSAGE_TYPE_OUTBOX || type == Telephony.Sms.MESSAGE_TYPE_QUEUED;
                m.unread = !m.mine && q.getInt(3) == 0 && m.date > seenAt;
                m.from = q.getString(4);
                out.add(m);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        q = null;
        try {                                                       // picture and group messages, with their words
            q = c.getContentResolver().query(MMS, new String[]{"_id", "date", "msg_box", "read"},
                    "thread_id=?", new String[]{String.valueOf(thread)}, "date DESC");
            int n = 0;
            while (q != null && q.moveToNext() && n++ < max) {
                Msg m = new Msg();
                long id = q.getLong(0);
                m.date = q.getLong(1) * 1000L;
                int box = q.getInt(2);
                m.mine = box != 1;
                m.failed = box == 5;
                m.pending = box == 4;
                m.unread = !m.mine && q.getInt(3) == 0 && m.date > seenAt;
                parts(c, id, m);
                if (!m.mine) m.from = mmsFrom(c, id);
                out.add(m);
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        addOutgoing(c, thread, out);
        Collections.sort(out, new java.util.Comparator<Msg>() {
            public int compare(Msg a, Msg b) { return Long.compare(b.date, a.date); }
        });
        if (out.size() > max) out = new ArrayList<>(out.subList(0, max));
        Collections.reverse(out);
        return out;
    }

    /** An MMS's words and pictures. */
    private static void parts(Context c, long mms, Msg m) {
        Cursor q = null;
        StringBuilder words = new StringBuilder();
        try {
            q = c.getContentResolver().query(Uri.parse("content://mms/part"), new String[]{"_id", "ct", "text", "_data"},
                    "mid=?", new String[]{String.valueOf(mms)}, null);
            while (q != null && q.moveToNext()) {
                String ct = q.getString(1) == null ? "" : q.getString(1);
                if (ct.startsWith("image/")) m.pictures.add(q.getLong(0));
                else if (ct.equals("text/plain")) {
                    String t = q.getString(2);
                    if (t == null && q.getString(3) != null) t = readPart(c, q.getLong(0));
                    if (t != null) words.append(words.length() > 0 ? "\n" : "").append(t);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        m.body = words.toString();
    }

    private static String readPart(Context c, long part) {
        try (java.io.InputStream in = c.getContentResolver().openInputStream(Uri.parse("content://mms/part/" + part))) {
            if (in == null) return null;
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
            return b.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /** Who sent an MMS. */
    private static String mmsFrom(Context c, long mms) {
        Cursor q = null;
        try {
            q = c.getContentResolver().query(Uri.parse("content://mms/" + mms + "/addr"), new String[]{"address", "type"},
                    "type=137", null, null);
            if (q != null && q.moveToFirst()) return q.getString(0);
        } catch (Exception ignored) {
        } finally {
            if (q != null) q.close();
        }
        return null;
    }

    /** A picture from an MMS, scaled down to about `max` pixels across. */
    static android.graphics.Bitmap picture(Context c, long part, int max) {
        Uri u = Uri.parse("content://mms/part/" + part);
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.InputStream in = c.getContentResolver().openInputStream(u)) { android.graphics.BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2;
            o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = s;
            try (java.io.InputStream in = c.getContentResolver().openInputStream(u)) { return android.graphics.BitmapFactory.decodeStream(in, null, o); }
        } catch (Exception e) {
            return null;
        }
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

    /** A text on its way out. Some phones take minutes to file what was sent, so we remember it until they do. */
    static final class Out {
        final String to, body; final long at; volatile int state; // 0 sending, 1 sent, 2 failed
        int parts;
        Out(String to, String body) { this.to = to; this.body = body; this.at = System.currentTimeMillis(); }
    }
    private static final List<Out> OUT = new ArrayList<>();
    private static final String SENT = "com.growup.launcher.SMS_SENT";
    private static boolean listening;

    private static synchronized void listen(Context c) {
        if (listening) return;
        listening = true;
        android.content.BroadcastReceiver r = new android.content.BroadcastReceiver() {
            public void onReceive(Context x, android.content.Intent i) {
                long at = i.getLongExtra("at", -1);
                boolean ok = getResultCode() == android.app.Activity.RESULT_OK;
                synchronized (OUT) {
                    for (Out o : OUT) if (o.at == at) {
                        if (!ok) o.state = 2;                     // one part failing fails the text
                        else if (--o.parts <= 0 && o.state == 0) o.state = 1;
                    }
                }
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter(SENT);
        if (Build.VERSION.SDK_INT >= 33) c.getApplicationContext().registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
        else c.getApplicationContext().registerReceiver(r, f);
    }

    /** Send a text; long ones go in parts. The phone files it under Sent itself, sometimes slowly. */
    @SuppressWarnings("deprecation")
    static void send(Context c, String address, String text) {
        listen(c);
        SmsManager sm = Build.VERSION.SDK_INT >= 31 ? c.getSystemService(SmsManager.class) : SmsManager.getDefault();
        ArrayList<String> parts = sm.divideMessage(text);
        Out o = new Out(address, text);
        o.parts = parts.size();
        android.content.Intent i = new android.content.Intent(SENT).setPackage(c.getPackageName()).putExtra("at", o.at);
        android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(c, (int) o.at, i,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
        synchronized (OUT) {
            OUT.add(o);
            while (OUT.size() > 50) OUT.remove(0);
        }
        try {
            if (parts.size() == 1) sm.sendTextMessage(address, null, text, pi, null);
            else {
                ArrayList<android.app.PendingIntent> pis = new ArrayList<>();
                for (int k = 0; k < parts.size(); k++) pis.add(pi);
                sm.sendMultipartTextMessage(address, null, parts, pis, null);
            }
        } catch (RuntimeException e) {
            synchronized (OUT) { OUT.remove(o); }
            throw e;
        }
    }

    private static String tail(String n) {
        String d = n == null ? "" : n.replaceAll("[^0-9]", "");
        return d.length() > 7 ? d.substring(d.length() - 7) : d;
    }

    /** Texts sent to this conversation that the phone hasn't filed yet: shown as sending (or failed) till it does. */
    private static void addOutgoing(Context c, long thread, List<Msg> out) {
        List<Out> mine;
        synchronized (OUT) {
            if (OUT.isEmpty()) return;
            mine = new ArrayList<>(OUT);
        }
        List<String> who = recipients(c, thread);
        if (who.size() != 1) return;
        String t = tail(who.get(0));
        long now = System.currentTimeMillis();
        for (Out o : mine) {
            if (!tail(o.to).equals(t)) continue;
            boolean filed = false;
            for (Msg m : out) if (m.mine && o.body.equals(m.body) && m.date >= o.at - 120000) { filed = true; break; }
            if (filed || now - o.at > 6 * 3600000L) { synchronized (OUT) { OUT.remove(o); } continue; }
            Msg m = new Msg();
            m.body = o.body; m.date = o.at; m.mine = true;
            m.pending = o.state == 0; m.failed = o.state == 2;
            out.add(m);
        }
    }

    private static final Map<String, String> NAMES = new java.util.concurrent.ConcurrentHashMap<>();   // the phone and computer use it at once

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
