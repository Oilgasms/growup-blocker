package com.growup.launcher;

import android.Manifest;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * CONTACTS as a receipt: favourites, then A to Z with the letters as rules. Type to find (names and
 * numbers). One person is a receipt too: numbers with CALL and TEXT, then email, birthday, address, the
 * latest calls, and a favourite switch. Holding a name calls their main number.
 */
public class ContactsActivity extends ToolActivity {
    private static final int ASK = 21;

    static final class Person {
        long id;
        String name, number = "", label = "", thumb;
        boolean star;
        final StringBuilder digits = new StringBuilder();      // all their numbers, digits only, for finding
    }

    private List<Person> all = new ArrayList<>();
    private final java.util.concurrent.ExecutorService thumbs = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thumbs.shutdownNow();
    }

    /** A contact photo printed in dots, like the rest of the launcher's pictures. */
    private android.graphics.Bitmap dots(Uri u, int cells, int px) {
        try (java.io.InputStream in = getContentResolver().openInputStream(u)) {
            android.graphics.Bitmap src = android.graphics.BitmapFactory.decodeStream(in);
            return src == null ? null : NowPlaying.print(src, null, cells, px, 0.8f, 0.3f);
        } catch (Exception e) {
            return null;
        }
    }
    private EditText find;
    private LinearLayout list;
    private int screen;                                     // 0 list · 1 a person

    static int count(android.content.Context c) {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return -1;
        try (Cursor q = c.getContentResolver().query(ContactsContract.Contacts.CONTENT_URI, new String[]{ContactsContract.Contacts._ID},
                ContactsContract.Contacts.IN_VISIBLE_GROUP + "=1 OR " + ContactsContract.Contacts.HAS_PHONE_NUMBER + "=1", null, null)) {
            return q == null ? 0 : q.getCount();
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.CALL_PHONE, Manifest.permission.WRITE_CONTACTS}, ASK);
        else first();
    }

    /** The list, or straight to one person when asked (a birthday on Home). */
    private void first() {
        home();
        long id = getIntent().getLongExtra("id", -1);
        if (id >= 0) person(id);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (screen == 0 && find != null) { load(); fill(); }   // back from adding one
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req != ASK) return;
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) first();
        else {
            top("Contacts", "needs permission");
            para("Needs contacts access.", INK, 11);
        }
    }

    @Override
    public void onBackPressed() {
        if (screen == 1) { home(); return; }
        if (find != null && find.length() > 0) { find.setText(""); return; }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- the list
    private void load() {
        Map<Long, Person> by = new HashMap<>();
        List<Person> out = new ArrayList<>();
        try (Cursor q = getContentResolver().query(ContactsContract.Contacts.CONTENT_URI,
                new String[]{ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.STARRED,
                        ContactsContract.Contacts.PHOTO_THUMBNAIL_URI},
                null, null, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " COLLATE NOCASE ASC")) {
            while (q != null && q.moveToNext()) {
                String n = q.getString(1);
                if (n == null || n.trim().isEmpty()) continue;
                Person p = new Person();
                p.id = q.getLong(0);
                p.name = n.trim();
                p.star = q.getInt(2) == 1;
                p.thumb = q.getString(3);
                by.put(p.id, p);
                out.add(p);
            }
        } catch (Exception ignored) {}
        try (Cursor q = getContentResolver().query(CommonDataKinds.Phone.CONTENT_URI,
                new String[]{CommonDataKinds.Phone.CONTACT_ID, CommonDataKinds.Phone.NUMBER, CommonDataKinds.Phone.TYPE,
                        CommonDataKinds.Phone.LABEL, CommonDataKinds.Phone.IS_SUPER_PRIMARY}, null, null, null)) {
            while (q != null && q.moveToNext()) {
                Person p = by.get(q.getLong(0));
                String num = q.getString(1);
                if (p == null || num == null) continue;
                p.digits.append(' ').append(num.replaceAll("[^0-9]", ""));
                if (p.number.isEmpty() || q.getInt(4) == 1) {
                    p.number = num;
                    p.label = label(q.getInt(2), q.getString(3));
                }
            }
        } catch (Exception ignored) {}
        all = out;
    }

    private String label(int type, String custom) {
        return String.valueOf(CommonDataKinds.Phone.getTypeLabel(getResources(), type, custom)).toLowerCase(Locale.US);
    }

    private void home() {
        screen = 0;
        load();
        top("Contacts", all.size() + " people");
        find = new EditText(this);
        find.setSingleLine(true);
        find.setTypeface(Fonts.mono(this));
        find.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        find.setTextColor(INK);
        find.setHint("find a name or number");
        find.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setStroke(Math.max(1, (int) (2 * d)), INK);
        find.setBackground(g);
        int pp = (int) (9 * d);
        find.setPadding(pp, pp, pp, pp);
        find.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { fill(); }
        });
        body.addView(find, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        body.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fill();
        View first = list.findViewWithTag("first");
        if (first != null) first.requestFocus();
    }

    /** Favourites, then A to Z; while you type, only the matches. */
    private void fill() {
        if (list == null) return;
        LinearLayout keep = body;
        body = list;
        list.removeAllViews();
        String q = find.getText().toString().trim().toLowerCase(Locale.US);
        String qd = q.replaceAll("[^0-9]", "");
        boolean first = true;
        if (q.isEmpty()) {
            boolean any = false;
            for (Person p : all) if (p.star) {
                if (!any) label("FAVOURITES");
                any = true;
                personRow(p, "* " + p.name, first);
                first = false;
            }
            String letter = "";
            for (Person p : all) {
                String l = initial(p.name);
                if (!l.equals(letter)) { letter = l; label(l); }
                personRow(p, p.name, first);
                first = false;
            }
            if (all.isEmpty()) para("No contacts yet.", FADE, 10);
        } else {
            label("FOUND");
            int n = 0;
            for (Person p : all) {
                String name = p.name.toLowerCase(Locale.US);
                boolean hit = name.startsWith(q) || name.contains(" " + q) || (q.length() > 2 && name.contains(q))
                        || (qd.length() >= 3 && p.digits.indexOf(qd) >= 0);
                if (!hit) continue;
                personRow(p, p.name, first);
                first = false;
                if (++n >= 40) break;
            }
            if (n == 0) para("Nobody called " + q + ".", FADE, 10);
            para("hold to call", FADE, 9);
        }
        label("NEW");
        row("+ add a contact", "", true, v -> {
            try { startActivity(new Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
                    .putExtra(ContactsContract.Intents.Insert.NAME, find.getText().toString().matches(".*[0-9].*") ? "" : find.getText().toString())
                    .putExtra(ContactsContract.Intents.Insert.PHONE, find.getText().toString().matches("[0-9 +()-]+") ? find.getText().toString() : "")); }
            catch (Exception e) { toast("No contacts app to add one with"); }
        }, "add");
        body = keep;
    }

    private static String initial(String n) {
        char c = Character.toUpperCase(n.charAt(0));
        return Character.isLetter(c) ? String.valueOf(c) : "#";
    }

    private void personRow(final Person p, String shown, boolean first) {
        LinearLayout r = row(shown, p.star || find.length() > 0 ? p.label : "", false, v -> person(p.id), first ? "first" : "p:" + p.id);
        final android.widget.ImageView pic = new android.widget.ImageView(this);   // their picture, in dots, if they have one
        int sz = (int) (24 * d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.rightMargin = (int) (8 * d);
        r.addView(pic, 0, lp);
        if (p.thumb != null) thumbs.submit(() -> {
            final android.graphics.Bitmap b = dots(Uri.parse(p.thumb), 24, Math.max(1, sz / 24));
            if (b != null) h.post(() -> pic.setImageBitmap(b));
        });
        r.setOnLongClickListener(v -> { if (!p.number.isEmpty()) call(p.number); else toast("No number for " + p.name); return true; });
    }

    /** Letters typed while you're on the list go into "find". */
    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
        if (screen == 0 && find != null && !find.isFocused()) {
            int ch = e.getUnicodeChar();
            if (ch > 0 && (Character.isLetterOrDigit(ch) || ch == ' ') && k != KeyEvent.KEYCODE_DPAD_CENTER) {
                find.append(String.valueOf((char) ch));
                View f = list.findViewWithTag("first");
                if (f != null) f.requestFocus();
                scroll.scrollTo(0, 0);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DEL && find.length() > 0) {
                find.getText().delete(find.length() - 1, find.length());
                return true;
            }
        }
        return super.onKeyDown(k, e);
    }

    // ---------------------------------------------------------------- one person
    private void person(final long id) {
        screen = 1;
        String name = "";
        boolean star = false;
        try (Cursor q = getContentResolver().query(ContentUrisCompat.contact(id),
                new String[]{ContactsContract.Contacts.DISPLAY_NAME_PRIMARY, ContactsContract.Contacts.STARRED}, null, null, null)) {
            if (q != null && q.moveToFirst()) { name = q.getString(0); star = q.getInt(1) == 1; }
        } catch (Exception ignored) {}
        List<String[]> phones = new ArrayList<>(), also = new ArrayList<>();
        try (Cursor q = getContentResolver().query(ContactsContract.Data.CONTENT_URI,
                new String[]{ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3},
                ContactsContract.Data.CONTACT_ID + "=?", new String[]{String.valueOf(id)}, ContactsContract.Data.IS_SUPER_PRIMARY + " DESC")) {
            while (q != null && q.moveToNext()) {
                String mime = q.getString(0), v = q.getString(1);
                if (v == null || v.trim().isEmpty()) continue;
                if (CommonDataKinds.Phone.CONTENT_ITEM_TYPE.equals(mime)) {
                    boolean dup = false;
                    for (String[] ph : phones) if (ph[1].replaceAll("[^0-9]", "").equals(v.replaceAll("[^0-9]", ""))) dup = true;
                    if (!dup) phones.add(new String[]{label(q.getInt(2), q.getString(3)), v});
                } else if (CommonDataKinds.Email.CONTENT_ITEM_TYPE.equals(mime)) also.add(new String[]{"email", v});
                else if (CommonDataKinds.Event.CONTENT_ITEM_TYPE.equals(mime) && q.getInt(2) == CommonDataKinds.Event.TYPE_BIRTHDAY)
                    also.add(new String[]{"birthday", birthday(v)});
                else if (CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE.equals(mime)) also.add(new String[]{"address", v.replace('\n', ' ')});
                else if (CommonDataKinds.Note.CONTENT_ITEM_TYPE.equals(mime)) also.add(new String[]{"note", v.replace('\n', ' ')});
            }
        } catch (Exception ignored) {}
        List<String[]> lately = calls(phones);
        top(name, lately.isEmpty() ? (phones.isEmpty() ? "no number" : phones.get(0)[0] + " " + phones.get(0)[1]) : "last call: " + lately.get(0)[1]);
        final android.widget.ImageView pic = new android.widget.ImageView(this);
        final int big = (int) (140 * d);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(big, 0);
        pp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        body.addView(pic, pp);
        new Thread(() -> {                                  // the big print, if there's a photo
            android.graphics.Bitmap b = null;
            try (java.io.InputStream in = ContactsContract.Contacts.openContactPhotoInputStream(getContentResolver(), ContentUrisCompat.contact(id), true)) {
                android.graphics.Bitmap src = in == null ? null : android.graphics.BitmapFactory.decodeStream(in);
                if (src != null) b = NowPlaying.print(src, null, 70, Math.max(1, big / 70), 0.8f, 0.3f);
            } catch (Exception ignored) {}
            final android.graphics.Bitmap fb = b;
            if (fb != null) h.post(() -> {
                if (screen != 1) return;
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) pic.getLayoutParams();
                lp.height = big;
                lp.setMargins(0, (int) (4 * d), 0, (int) (4 * d));
                pic.setLayoutParams(lp);
                pic.setImageBitmap(fb);
            });
        }).start();
        if (!phones.isEmpty()) {
            label("PHONE");
            for (final String[] ph : phones) {
                LinearLayout r = row(ph[0], ph[1], false, v -> call(ph[1]), "num:" + ph[1]);
                r.setOnLongClickListener(v -> { text(ph[1]); return true; });
            }
            final String main = phones.get(0)[1];
            LinearLayout two = new LinearLayout(this);
            LinearLayout keep = body;
            body = two;
            TextView call = button("CALL", v -> call(main), "call");
            TextView text = button("TEXT", v -> text(main), "text");
            body = keep;
            LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            a.rightMargin = (int) (6 * d);
            a.topMargin = (int) (10 * d);
            LinearLayout.LayoutParams t = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            t.leftMargin = (int) (6 * d);
            t.topMargin = (int) (10 * d);
            call.setLayoutParams(a);
            text.setLayoutParams(t);
            body.addView(two, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (phones.size() > 1) para("hold to text", FADE, 9);
            call.requestFocus();
        }
        if (!also.isEmpty()) {
            label("ALSO");
            for (final String[] x : also) {
                View.OnClickListener open = x[0].equals("email") ? v -> {
                    try { startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + x[1]))); } catch (Exception e) { toast("No email app"); }
                } : x[0].equals("address") ? v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(x[1])))); } catch (Exception e) { toast("No maps app"); }
                } : null;
                row(x[0], x[1], false, open, open == null ? null : "also:" + x[0]);
            }
        }
        if (!lately.isEmpty()) {
            label("LATELY");
            for (String[] c : lately) row(c[0], c[1], false, null, null);
        }
        label(" ");
        final boolean st = star;
        row(st ? "* a favourite · undo" : "* make a favourite", "", !st, v -> {
            if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.WRITE_CONTACTS}, ASK + 1);
                return;
            }
            try {
                ContentValues cv = new ContentValues();
                cv.put(ContactsContract.Contacts.STARRED, st ? 0 : 1);
                getContentResolver().update(ContentUrisCompat.contact(id), cv, null, null);
            } catch (Exception e) { toast("Couldn't change that"); }
            person(id);
        }, "star");
        row("edit in the contacts app", "↗", false, v -> {
            try { startActivity(new Intent(Intent.ACTION_EDIT, ContentUrisCompat.contact(id))); } catch (Exception e) { toast("No contacts app"); }
        }, "edit");
        if (phones.isEmpty()) { View f = body.findViewWithTag("star"); if (f != null) f.requestFocus(); }
    }

    /** "14 mar  (in 86 days)" from "--03-14" or "1990-03-14". */
    private static String birthday(String v) {
        try {
            String md = v.length() >= 5 ? v.substring(v.length() - 5) : v;
            int m = Integer.parseInt(md.substring(0, 2)) - 1, dd = Integer.parseInt(md.substring(3, 5));
            Calendar now = Calendar.getInstance(), next = Calendar.getInstance();
            next.set(Calendar.MONTH, m);
            next.set(Calendar.DAY_OF_MONTH, dd);
            next.set(Calendar.HOUR_OF_DAY, 23);
            if (next.before(now)) next.add(Calendar.YEAR, 1);
            long days = (next.getTimeInMillis() - now.getTimeInMillis()) / 86400000L;
            String when = new SimpleDateFormat("d MMM", Locale.US).format(next.getTime()).toLowerCase(Locale.US);
            return when + (days == 0 ? "  (today!)" : "  (in " + days + (days == 1 ? " day)" : " days)"));
        } catch (Exception e) {
            return v;
        }
    }

    /** Their last 3 calls: {"call out", "tue 6:10pm · 4m"}. */
    private List<String[]> calls(List<String[]> phones) {
        List<String[]> out = new ArrayList<>();
        if (phones.isEmpty() || checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return out;
        List<String> tails = new ArrayList<>();
        for (String[] p : phones) {
            String dg = p[1].replaceAll("[^0-9]", "");
            if (dg.length() >= 7) tails.add(dg.substring(dg.length() - 7));
        }
        try (Cursor q = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                new String[]{CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION},
                null, null, CallLog.Calls.DATE + " DESC LIMIT 300")) {
            while (q != null && q.moveToNext() && out.size() < 3) {
                String dg = String.valueOf(q.getString(0)).replaceAll("[^0-9]", "");
                if (dg.length() < 7 || !tails.contains(dg.substring(dg.length() - 7))) continue;
                int type = q.getInt(1);
                long when = q.getLong(2), secs = q.getLong(3);
                String kind = type == CallLog.Calls.OUTGOING_TYPE ? "call out" : Phone.missed(type) ? "missed" : "call in";
                String at = DateUtils.isToday(when) ? new SimpleDateFormat("h:mma", Locale.US).format(new Date(when))
                        : new SimpleDateFormat("EEE d MMM", Locale.US).format(new Date(when));
                out.add(new String[]{kind, at.toLowerCase(Locale.US) + (secs > 0 ? " · " + Math.max(1, secs / 60) + " min" : "")});
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void call(String number) {
        boolean can = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        try { startActivity(new Intent(can ? Intent.ACTION_CALL : Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))); }
        catch (Exception e) { toast("Can't call from this phone"); }
    }

    private void text(String number) {
        startActivity(new Intent(this, SmsActivity.class).putExtra("address", number));
    }

    static final class ContentUrisCompat {
        static Uri contact(long id) { return android.content.ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id); }
    }
}
