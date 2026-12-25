package com.growup.launcher;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.CalendarContract;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The rest of the computer page (TextsServer): everything that isn't a text. Things sent from the computer
 * (words, files), the notes, to do and grocery lists, the reading list and the calendar to read and add to,
 * and what can be taken off the phone (photos, voice memos, lists as text).
 * Each call answers a JSON object, or null when the path isn't one of these.
 */
final class Desk {
    private Desk() {}

    static final long MAX_UPLOAD = 500L * 1024 * 1024;

    static JSONObject route(Context c, String method, String path, java.util.Map<String, String> p, String body) throws Exception {
        boolean post = method.equals("POST");
        JSONObject in = post && !body.isEmpty() ? new JSONObject(body) : new JSONObject();
        switch (path) {
            // ---- sent to the phone
            // ---- the log: a day of the workout sheet and the M'Cheyne plan, through the relay
            case "/api/diary": return Diary.month(c, p.get("month"));
            case "/api/diary/entry": if (post) return Diary.entry(c, in); break;
            case "/api/log/day": return Log.get(c, p.get("d"));
            case "/api/log/week": return Log.week(c, p.get("d"));
            case "/api/log/save": if (post) return Log.save(c, in); break;
            case "/api/checkin":                                          // yesterday's reading, workouts, Bible
                if (post) return Checkin.answer(c, in);
                return Checkin.questions(c, p.containsKey("d") ? p.get("d") : Checkin.yesterday(), !"0".equals(p.get("sheet")));
            case "/api/sketches": {                                         // drawing: the prompt, the day's photos, the sketchbook
                String d = p.containsKey("d") ? p.get("d") : Records.today();
                if (post) {
                    String op = in.optString("op"), dd = in.optString("d", d);
                    if (op.equals("keep")) return Sketches.keep(c, dd, in.optLong("m"));
                    if (op.equals("remove")) return Sketches.remove(c, dd, in.optString("id"));
                    Sketches.drew(c, dd, in.optBoolean("yes", true));
                    return ok();
                }
                return ok().put("prompt", Sketches.prompt()).put("photos", new JSONArray(Sketches.photosOn(c, d)))
                        .put("kept", Sketches.on(c, d)).put("book", Sketches.book(c));
            }
            case "/api/essays":                                             // essays to read; read one; save one
                if (post) {
                    String op = in.optString("op");
                    if (op.equals("remove")) return Essays.remove(c, in.optString("id"));
                    if (op.equals("read")) return Essays.read(c, in.optString("id"), in.optString("d", Records.today()));
                    return Essays.save(c, in.optString("t"), in.optString("url"), in.optString("a"));
                }
                return ok().put("essays", Essays.queue(c)).put("stats", Essays.stats(c));
            case "/api/records/year": {                                     // the year in records and albums
                int y = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
                try { y = Integer.parseInt(p.get("y")); } catch (Exception ignored) {}
                return ok().put("year", Albums.year(c, y));
            }
            case "/api/records":                                             // vinyl, CDs, tapes: the shelf; a play
                if (!post) return ok().put("shelf", Records.shelf(c)).put("today", Records.today());
                if ("remove".equals(in.optString("op"))) return Records.remove(c, in.optString("d"), in.optString("id"));
                return Records.add(c, in.optString("d"), in.optString("t"), in.optString("a"), in.optString("f"));
            case "/api/habits": {                                           // the habit log: the tracker, up to a year
                int n = 28;
                try { n = Math.max(7, Math.min(371, Integer.parseInt(p.get("days")))); } catch (Exception ignored) {}
                return ok().put("habits", Habits.board(c, n));
            }
            case "/api/drops": return new JSONObject().put("drops", Drops.all(c));
            case "/api/drop":
                if (!post) return null;
                String t = in.optString("text").trim();
                if (t.isEmpty()) return err("Nothing to send.");
                String relayLink = Relay.find(t);
                if (relayLink != null) {                                     // the relay's link: kept, not dropped
                    Relay.setUrl(c, relayLink);
                    return ok().put("relay", true);
                }
                java.util.regex.Matcher bm = java.util.regex.Pattern.compile("https://script\\.google\\.com/\\S+/exec\\?t=[A-Za-z0-9_-]+").matcher(t);
                if (bm.find() && !t.contains("relay=1")) {                  // the book tracker's link: kept, then the sheet read in
                    c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).edit().putString(BookTracker.PREF_URL, bm.group()).apply();
                    final Context app = c.getApplicationContext();
                    new Thread(() -> { try { BookTracker.pull(app); } catch (Exception ignored) {} }).start();
                    return ok().put("books", true);
                }
                Drops.addText(c, t);
                return ok();
            case "/api/drop/remove":
                if (!post) return null;
                Drops.remove(c, in.optLong("id"));
                return ok();

            // ---- notes
            case "/api/notes": {
                JSONArray a = new JSONArray();
                for (File f : NotesActivity.all(c)) {
                    String text = NotesActivity.read(f);
                    a.put(new JSONObject().put("id", f.getName()).put("text", text).put("at", f.lastModified()));
                }
                return new JSONObject().put("notes", a);
            }
            case "/api/note": {
                if (!post) return null;
                String id = in.optString("id"), text = in.optString("text");
                File f = id.isEmpty() ? freshNote(c) : note(c, id);
                if (f == null) return err("No such note.");
                if (text.trim().isEmpty()) { f.delete(); return ok().put("id", ""); }
                write(f, text);
                return ok().put("id", f.getName()).put("at", f.lastModified());
            }
            case "/api/note/remove": {
                if (!post) return null;
                File f = note(c, in.optString("id"));
                if (f != null) f.delete();
                return ok();
            }

            // ---- to do and groceries
            case "/api/lists": return lists(c);
            case "/api/list": {
                if (!post) return null;
                boolean groc = "groceries".equals(in.optString("list"));
                String op = in.optString("op");
                int i = in.optInt("index", -1);
                if (op.equals("add")) {
                    for (String line : in.optString("text").split("\n")) {
                        if (line.trim().isEmpty()) continue;
                        if (groc) Groceries.add(c, line); else Todos.add(c, line);
                    }
                } else if (op.equals("toggle")) { if (groc) Groceries.toggle(c, i); else Todos.toggle(c, i); }
                else if (op.equals("remove")) { if (groc) Groceries.remove(c, i); else Todos.remove(c, i); }
                else if (op.equals("clear") && groc) Groceries.clearTicked(c);
                return lists(c);
            }

            // ---- reading
            case "/api/books": return new JSONObject().put("books", books(c)).put("tracker", BookTracker.setUp(c));
            case "/api/book": {
                if (!post) return null;
                String op = in.optString("op"), title = in.optString("title").trim();
                if (op.equals("add")) {
                    if (title.isEmpty()) return err("Type a title.");
                    String author = in.optString("author").trim();
                    Ask.Answer a = null;
                    try { a = Ask.answer(c, title + (author.isEmpty() ? "" : " " + author)); } catch (Exception ignored) {}
                    if (Books.isBook(a)) Books.addCard(c, a);
                    else Books.add(c, title, author, 0, null);
                    String who = in.optString("who").trim();
                    if (!who.isEmpty()) Books.update(c, Books.isBook(a) ? a.title : title, o("who", who));
                    return new JSONObject().put("books", books(c)).put("found", Books.isBook(a)).put("title", Books.isBook(a) ? a.title : title);
                }
                if (Books.find(c, title) == null) return err("Not on the list.");
                if (op.equals("start")) Books.update(c, title, o("s", Books.READING, "st", System.currentTimeMillis()));
                else if (op.equals("want")) Books.update(c, title, o("s", Books.WANT));
                else if (op.equals("finish")) Books.update(c, title, o("s", Books.DONE, "fin", System.currentTimeMillis()));
                else if (op.equals("page")) {
                    JSONObject ch = o("p", Math.max(0, in.optInt("page")));
                    if (in.optInt("pages") > 0) ch.put("n", in.optInt("pages"));
                    Books.update(c, title, ch);
                }
                else if (op.equals("cover")) {
                    String u = in.optString("cover").trim();
                    if (!u.isEmpty() && !u.matches("https?://\\S+")) return err("Paste a link to the picture (it starts with https://).");
                    Books.update(c, title, o("cover", u));
                    Diary.forgetBook(c, title);
                }
                else if (op.equals("stars")) Books.update(c, title, o("r", Math.max(0, Math.min(5, Math.round(in.optDouble("stars", 0) * 2) / 2.0))));
                else if (op.equals("review")) Books.update(c, title, o("review", in.optString("review").trim()));
                else if (op.equals("who")) Books.update(c, title, o("who", in.optString("who").trim()));
                else if (op.equals("sheet")) {
                    String why = BookTracker.send(c, title);
                    if (why != null) return err(why);
                }
                else if (op.equals("remove")) Books.remove(c, title);
                return new JSONObject().put("books", books(c)).put("tracker", BookTracker.setUp(c));
            }

            // ---- watchlist
            // ---- Letterboxd friends
            case "/api/letterboxd": {
                if (post) {
                    String op = in.optString("op");
                    if (op.equals("add")) { String why = Letterboxd.addFriend(c, in.optString("name")); if (why != null) return err(why); }
                    else if (op.equals("remove")) Letterboxd.removeFriend(c, Letterboxd.clean(in.optString("name")));
                    else if (op.equals("refresh")) { String why = Letterboxd.refreshFeed(c); if (why != null) return err(why); }
                }
                JSONArray feed = Letterboxd.feed(c), top = new JSONArray();
                for (int i = 0; i < Math.min(40, feed.length()); i++) top.put(feed.get(i));
                return new JSONObject().put("user", Letterboxd.user(c)).put("friends", Letterboxd.friends(c))
                        .put("feed", top).put("at", Letterboxd.feedAt(c));
            }

            // ---- French
            case "/api/french": return french(c);
            case "/api/french/phrase": {
                if (!post) return null;
                String op = in.optString("op");
                if (op.equals("add")) {
                    String fr = in.optString("fr").trim(), en = in.optString("en").trim();
                    if (fr.isEmpty() || en.isEmpty()) return err("Both, please: the French and what it means.");
                    if (fr.length() > 200 || en.length() > 200) return err("Keep it to a sentence.");
                    FrenchActivity.addMine(c, fr, en);
                } else if (op.equals("remove")) FrenchActivity.removeMine(c, in.optString("id"));
                return french(c);
            }
            case "/api/french/mark": {
                if (!post) return null;
                FrenchAudio.unmark(c, in.optLong("at"));
                return french(c);
            }
            case "/api/french/time": {
                if (!post) return null;
                int m = in.optInt("minutes");
                if (m < -180 || m > 300 || m == 0) return err("A few minutes to a few hours.");
                long s0 = FrenchActivity.secs(c, "s_other");
                FrenchActivity.addSeconds(c, "s_other", Math.max(-s0, m * 60L));
                return french(c);
            }
            case "/api/quick": {
                if (post) {
                    JSONArray l = in.optJSONArray("list");
                    if (l == null) return err("Nothing to save.");
                    java.util.List<String> out = new java.util.ArrayList<>();
                    for (int i = 0; i < l.length(); i++) out.add(l.optString(i));
                    String why = QuickReplies.set(c, out);
                    if (why != null) return err(why);
                }
                return new JSONObject().put("list", new JSONArray(QuickReplies.all(c)));
            }
            case "/api/watch": return new JSONObject().put("watch", watch(c));
            case "/api/watch/item": {
                if (!post) return null;
                String op = in.optString("op"), title = in.optString("title").trim();
                if (op.equals("add")) {
                    if (title.isEmpty()) return err("Type a title.");
                    String kind = in.optString("kind", "film");
                    if (java.util.Arrays.asList(Watch.KINDS).indexOf(kind) < 0) kind = "other";
                    Ask.Answer a = null;
                    if (kind.equals("film") || kind.equals("tv"))
                        try { a = Ask.answer(c, title + (kind.equals("tv") ? " tv series" : " film")); } catch (Exception ignored) {}
                    boolean found = Watch.isWatchable(a);
                    String name = found ? a.title : title;
                    Watch.add(c, name, found ? Watch.kindOf(a) : kind, in.optString("who").trim(), in.optString("note").trim(), found ? a : null);
                    return new JSONObject().put("watch", watch(c)).put("found", found).put("title", name);
                }
                if (Watch.find(c, title) == null) return err("Not on the list.");
                if (op.equals("start")) Watch.update(c, title, o("s", Watch.ON, "st", System.currentTimeMillis()));
                else if (op.equals("want")) Watch.update(c, title, o("s", Watch.WANT));
                else if (op.equals("finish")) Watch.update(c, title, o("s", Watch.DONE, "fin", System.currentTimeMillis()));
                else if (op.equals("up")) Watch.update(c, title, o("up", in.optString("up").trim()));
                else if (op.equals("stars")) Watch.update(c, title, o("r", Math.max(0, Math.min(5, Math.round(in.optDouble("stars", 0) * 2) / 2.0))));
                else if (op.equals("who")) Watch.update(c, title, o("who", in.optString("who").trim(), "note", in.optString("note").trim()));
                else if (op.equals("remove")) Watch.remove(c, title);
                else if (op.equals("review")) {
                    String rv = in.optString("review").trim();
                    if (rv.length() > 8000) return err("That's long: keep it under 8,000 characters.");
                    Watch.update(c, title, o("rv", rv, "pst", false, "rvAt", System.currentTimeMillis()));
                }
                else if (op.equals("posted")) Watch.update(c, title, o("pst", in.optBoolean("posted", true)));
                return new JSONObject().put("watch", watch(c));
            }

            // ---- calendar
            case "/api/calendar": return calendar(c, Math.max(1, Math.min(120, parse(p.get("days"), 45))));
            case "/api/event": {
                if (!post) return null;
                return addEvent(c, in);
            }

            // ---- off the phone
            case "/api/photos": return photos(c, parse(p.get("offset"), 0));
            case "/api/memos": {
                JSONArray a = new JSONArray();
                for (File f : MemoActivity.memos(c))
                    a.put(new JSONObject().put("id", f.getName()).put("when", MemoActivity.when(f)).put("secs", MemoActivity.secs(f))
                            .put("song", f.getName().startsWith("song_")).put("size", f.length()));
                return new JSONObject().put("memos", a);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- files from the computer

    /** Saves an upload where the phone's tools find it: pictures in Photos, sound in Music, the rest in Downloads. */
    static JSONObject receive(Context c, String name, String mime, InputStream in, long len) throws Exception {
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_").trim();
        if (name.isEmpty() || name.matches("\\.+")) name = "file";
        if (mime == null || mime.isEmpty() || mime.equals("application/octet-stream")) mime = mimeOf(name);
        String lower = name.toLowerCase(Locale.US);
        if (mime.startsWith("text/plain") || lower.endsWith(".txt") || lower.endsWith(".md")) {
            if (len > 2_000_000) return err("That text file is too big for a note.");
            byte[] b = readAll(in, len);
            String text = new String(b, StandardCharsets.UTF_8);
            File f = freshNote(c);
            String title = name.replaceAll("\\.(txt|md)$", "");
            write(f, text.startsWith(title) ? text : title + "\n" + text);
            Drops.addFile(c, name, "note", "", len, f.getName());
            return ok().put("where", "notes");
        }
        Uri dest;
        String where;
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        if (mime.startsWith("image/")) {
            if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/From computer");
            dest = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            where = "photos";
        } else if (mime.startsWith("audio/")) {
            if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/From computer");
            dest = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            where = "music";
        } else if (Build.VERSION.SDK_INT >= 29) {
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/From computer");
            dest = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            where = "downloads";
        } else {
            File dir = new File(c.getExternalFilesDir(null), "From computer");
            dir.mkdirs();
            File f = new File(dir, name);
            try (OutputStream o = new FileOutputStream(f)) { copy(in, o, len); }
            Drops.addFile(c, name, mime, Uri.fromFile(f).toString(), len, "");
            return ok().put("where", "files");
        }
        if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u = cr.insert(dest, v);
        if (u == null) return err("The phone wouldn't make room for it.");
        try (OutputStream o = cr.openOutputStream(u)) {
            if (o == null) throw new Exception("no place to write");
            copy(in, o, len);
        } catch (Exception e) {
            cr.delete(u, null, null);
            throw e;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(u, done, null, null);
        }
        Drops.addFile(c, name, mime, u.toString(), len, "");
        return ok().put("where", where);
    }

    static String mimeOf(String name) {
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.US) : "";
        String m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return m != null ? m : "application/octet-stream";
    }

    // ---------------------------------------------------------------- off the phone

    private static JSONObject photos(Context c, int offset) {
        JSONArray a = new JSONArray();
        boolean more = false;
        try (Cursor q = c.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN,
                        MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.SIZE},
                null, null, MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            if (q != null && q.moveToPosition(offset)) {
                do {
                    if (a.length() >= 60) { more = true; break; }
                    long taken = q.getLong(2);
                    a.put(new JSONObject().put("id", q.getLong(0)).put("name", q.getString(1))
                            .put("when", taken > 0 ? taken : q.getLong(3) * 1000).put("size", q.getLong(4)));
                } while (q.moveToNext());
            }
        } catch (SecurityException e) {
            return err("Let the launcher see photos on the phone first (open the photos tool once).");
        } catch (Exception ignored) {}
        try { return new JSONObject().put("photos", a).put("more", more); } catch (Exception e) { return new JSONObject(); }
    }

    /** A photo: small for the grid, or the original file. Null if there's no such photo. */
    static byte[] photo(Context c, long id, boolean full, String[] nameOut) throws Exception {
        Uri u = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        if (full) {
            try (Cursor q = c.getContentResolver().query(u, new String[]{MediaStore.Images.Media.DISPLAY_NAME}, null, null, null)) {
                if (q != null && q.moveToFirst()) nameOut[0] = q.getString(0);
            }
            try (InputStream in = c.getContentResolver().openInputStream(u)) { return in == null ? null : readAll(in, -1); }
        }
        Bitmap b;
        if (Build.VERSION.SDK_INT >= 29) b = c.getContentResolver().loadThumbnail(u, new android.util.Size(360, 360), null);
        else b = MediaStore.Images.Thumbnails.getThumbnail(c.getContentResolver(), id, MediaStore.Images.Thumbnails.MINI_KIND, null);
        if (b == null) return null;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 82, o);
        return o.toByteArray();
    }

    static File memo(Context c, String id) {
        if (id == null || !id.matches("[A-Za-z0-9_.\\-]+\\.m4a")) return null;
        File f = new File(MemoActivity.dir(c), id);
        return f.exists() ? f : null;
    }

    /** Saved words, the reading list or every note, as plain text to keep. */
    static String export(Context c, String what) {
        StringBuilder b = new StringBuilder();
        String day = new SimpleDateFormat("d MMM yyyy", Locale.US).format(new Date());
        if (what.equals("words")) {
            b.append("SAVED WORDS · ").append(day).append("\n\n");
            JSONArray l = Words.all(c);
            for (int i = 0; i < l.length(); i++) {
                JSONObject o = l.optJSONObject(i);
                Ask.Answer a = Ask.Answer.decode(o.optString("a"));
                b.append(a != null ? a.title : o.optString("w")).append('\n');
                if (a != null) for (String line : a.lines) {
                    if (line.isEmpty() || "@%+".indexOf(line.charAt(0)) >= 0) continue;
                    String x = line.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
                    if (x.startsWith("#")) x = "\n" + x.substring(1);
                    else if (x.startsWith("=") || x.startsWith("~") || x.startsWith(">")) x = x.substring(1).replace('|', ' ');
                    b.append("  ").append(x).append('\n');
                }
                b.append('\n');
            }
        } else if (what.equals("books")) {
            b.append("READING · ").append(day).append('\n');
            JSONArray l = Books.all(c);
            for (String[] s : new String[][]{{Books.READING, "READING NOW"}, {Books.WANT, "WANT TO READ"}, {Books.DONE, "READ"}}) {
                b.append('\n').append(s[1]).append('\n');
                for (int i = 0; i < l.length(); i++) {
                    JSONObject o = l.optJSONObject(i);
                    if (!s[0].equals(o.optString("s", Books.WANT))) continue;
                    b.append("- ").append(o.optString("t"));
                    if (!o.optString("a").isEmpty()) b.append(" — ").append(o.optString("a"));
                    if (s[0].equals(Books.READING) && o.optInt("p") > 0) b.append("  (p.").append(o.optInt("p")).append(o.optInt("n") > 0 ? " of " + o.optInt("n") : "").append(")");
                    if (s[0].equals(Books.DONE) && o.optDouble("r", 0) > 0) b.append("  ").append(ReadingActivity.stars(o.optDouble("r")));
                    if (s[0].equals(Books.DONE) && !o.optString("review").isEmpty()) b.append("\n    ").append(o.optString("review"));
                    b.append('\n');
                }
            }
        } else {
            b.append("NOTES · ").append(day).append("\n");
            for (File f : NotesActivity.all(c)) b.append("\n────────────\n").append(NotesActivity.read(f).trim()).append('\n');
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- calendar

    private static boolean can(Context c, String perm) {
        return c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private static JSONObject calendar(Context c, int days) throws Exception {
        if (!can(c, "android.permission.READ_CALENDAR")) return err("Let the launcher read the calendar first (open texts on computer on the phone and allow it).");
        long now = System.currentTimeMillis();
        java.util.Calendar from = java.util.Calendar.getInstance();
        from.set(java.util.Calendar.HOUR_OF_DAY, 0); from.set(java.util.Calendar.MINUTE, 0); from.set(java.util.Calendar.SECOND, 0);
        Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(u, from.getTimeInMillis());
        ContentUris.appendId(u, now + days * 86_400_000L);
        JSONArray a = new JSONArray();
        try (Cursor q = c.getContentResolver().query(u.build(), new String[]{CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                        CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
                        CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.VISIBLE},
                null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            while (q != null && q.moveToNext()) {
                if (q.getInt(6) == 0) continue;
                boolean allDay = q.getInt(3) == 1;
                long b = q.getLong(1), e = q.getLong(2);
                if (allDay) { b = utcDayToLocal(b); e = utcDayToLocal(e); }
                a.put(new JSONObject().put("title", q.getString(0) == null ? "(no title)" : q.getString(0)).put("begin", b).put("end", e)
                        .put("allDay", allDay).put("where", q.getString(4) == null ? "" : q.getString(4))
                        .put("cal", q.getString(5) == null ? "" : q.getString(5)));
            }
        }
        return new JSONObject().put("events", a).put("canAdd", can(c, "android.permission.WRITE_CALENDAR") && calendarId(c) >= 0);
    }

    /** All-day events are stored at UTC midnight: the same calendar day at local midnight. */
    private static long utcDayToLocal(long t) {
        java.util.Calendar u = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        u.setTimeInMillis(t);
        java.util.Calendar l = java.util.Calendar.getInstance();
        l.clear();
        l.set(u.get(java.util.Calendar.YEAR), u.get(java.util.Calendar.MONTH), u.get(java.util.Calendar.DAY_OF_MONTH));
        return l.getTimeInMillis();
    }

    /** The calendar new events go in: the main one you can write to. */
    private static long calendarId(Context c) {
        try (Cursor q = c.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                new String[]{CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL},
                CalendarContract.Calendars.VISIBLE + "=1 AND " + CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + ">=" + CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR,
                null, null)) {
            long any = -1;
            while (q != null && q.moveToNext()) {
                if (q.getInt(1) == 1) return q.getLong(0);
                if (any < 0) any = q.getLong(0);
            }
            return any;
        } catch (Exception e) { return -1; }
    }

    /** {title, date: "2026-12-24", time: "18:30" or "", minutes, where} */
    private static JSONObject addEvent(Context c, JSONObject in) throws Exception {
        if (!can(c, "android.permission.WRITE_CALENDAR")) return err("Let the launcher add to the calendar first: open texts on computer on the phone and allow it.");
        long cal = calendarId(c);
        if (cal < 0) return err("There's no calendar on the phone to add to.");
        String title = in.optString("title").trim();
        if (title.isEmpty()) return err("Give it a name.");
        String date = in.optString("date"), time = in.optString("time");
        boolean allDay = time.isEmpty();
        SimpleDateFormat f = new SimpleDateFormat(allDay ? "yyyy-MM-dd" : "yyyy-MM-dd HH:mm", Locale.US);
        if (allDay) f.setTimeZone(TimeZone.getTimeZone("UTC"));
        long begin = f.parse(allDay ? date : date + " " + time).getTime();
        long end = allDay ? begin + 86_400_000L : begin + Math.max(5, in.optInt("minutes", 60)) * 60_000L;
        ContentValues v = new ContentValues();
        v.put(CalendarContract.Events.CALENDAR_ID, cal);
        v.put(CalendarContract.Events.TITLE, title);
        v.put(CalendarContract.Events.DTSTART, begin);
        v.put(CalendarContract.Events.DTEND, end);
        v.put(CalendarContract.Events.ALL_DAY, allDay ? 1 : 0);
        v.put(CalendarContract.Events.EVENT_TIMEZONE, allDay ? "UTC" : TimeZone.getDefault().getID());
        if (!in.optString("where").trim().isEmpty()) v.put(CalendarContract.Events.EVENT_LOCATION, in.optString("where").trim());
        Uri u = c.getContentResolver().insert(CalendarContract.Events.CONTENT_URI, v);
        if (u == null) return err("The calendar wouldn't take it.");
        return ok();
    }

    // ---------------------------------------------------------------- bits

    private static JSONObject lists(Context c) throws Exception {
        JSONArray t = new JSONArray(), g = new JSONArray();
        for (Todos.Item i : Todos.load(c)) t.put(new JSONObject().put("text", i.text).put("done", i.done));
        for (Groceries.Item i : Groceries.load(c)) g.put(new JSONObject().put("text", i.text).put("done", i.done));
        return new JSONObject().put("todo", t).put("groceries", g);
    }

    private static JSONArray watch(Context c) throws Exception {
        JSONArray l = Watch.all(c), out = new JSONArray();
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.getJSONObject(i), w = new JSONObject();
            for (String k : new String[]{"t", "k", "who", "note", "s", "at", "st", "fin", "up", "r", "rv", "pst"}) if (o.has(k)) w.put(k, o.get(k));
            if (!o.optString("rv").isEmpty()) w.put("lb", Letterboxd.filmUrl(c, o.optString("t")));
            Ask.Answer a = o.has("c") ? Ask.Answer.decode(o.optString("c")) : null;
            if (a != null) {
                StringBuilder about = new StringBuilder();
                for (String line : a.lines) {
                    if (line.isEmpty() || "@%+>".indexOf(line.charAt(0)) >= 0) continue;
                    String x = line.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
                    if (x.startsWith("=")) { int b = x.indexOf('|'); x = b > 1 ? x.substring(1, b).toLowerCase(java.util.Locale.US) + ": " + x.substring(b + 1) : x.substring(1); }
                    about.append(x.startsWith("#") ? "\n" + x.substring(1) + "\n" : x.startsWith("~") ? x.substring(1) + "\n" : x + "\n");
                }
                w.put("about", about.toString().trim());
            }
            out.put(w);
        }
        return out;
    }

    private static JSONArray books(Context c) throws Exception {
        JSONArray l = Books.all(c), out = new JSONArray();
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.getJSONObject(i), b = new JSONObject();
            for (String k : new String[]{"t", "a", "s", "p", "n", "r", "at", "st", "fin", "review", "sheet", "cover", "who"}) if (o.has(k)) b.put(k, o.get(k));
            b.put("img", "/api/diary/img?b=" + java.net.URLEncoder.encode(o.optString("t"), "UTF-8") + "&v=" + Integer.toHexString(o.optString("cover").hashCode()));
            String pace = Books.pace(c, o);
            if (!pace.isEmpty()) b.put("pace", pace);
            Ask.Answer a = o.has("c") ? Ask.Answer.decode(o.optString("c")) : null;
            if (a != null) {
                StringBuilder about = new StringBuilder();
                for (String line : a.lines) {
                    if (line.isEmpty() || "@%+=".indexOf(line.charAt(0)) >= 0) continue;
                    String x = line.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
                    about.append(x.startsWith("#") ? "\n" + x.substring(1) + "\n" : x.startsWith("~") ? x.substring(1) + "\n" : x + "\n");
                }
                b.put("about", about.toString().trim());
            }
            out.put(b);
        }
        return out;
    }

    /** A new note's file: never one that's already there, even two in the same moment. */
    private static synchronized File freshNote(Context c) {
        long t = System.currentTimeMillis();
        File f;
        while ((f = new File(NotesActivity.dir(c), "n" + t + ".txt")).exists()) t++;
        try { f.createNewFile(); } catch (Exception ignored) {}
        return f;
    }

    private static File note(Context c, String id) {
        if (id == null || !id.matches("[A-Za-z0-9_.\\-]+\\.txt")) return null;
        File f = new File(NotesActivity.dir(c), id);
        return f.exists() ? f : null;
    }

    private static void write(File f, String text) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
    }

    static byte[] readAll(InputStream in, long len) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        copy(in, o, len);
        return o.toByteArray();
    }

    /** len < 0: to the end. */
    private static void copy(InputStream in, OutputStream o, long len) throws Exception {
        byte[] b = new byte[65536];
        long left = len < 0 ? Long.MAX_VALUE : len;
        while (left > 0) {
            int r = in.read(b, 0, (int) Math.min(b.length, left));
            if (r < 0) { if (len >= 0) throw new Exception("the upload stopped early"); break; }
            o.write(b, 0, r);
            left -= r;
        }
    }

    private static int parse(String s, int d) { try { return Integer.parseInt(s); } catch (Exception e) { return d; } }

    private static JSONObject french(Context c) throws Exception {
        float h = FrenchActivity.hours(c);
        Object[][] ar = FrenchActivity.around(h);
        java.util.List<FrenchActivity.Lesson> ls = FrenchActivity.lessons(c);
        int done = FrenchActivity.lessonsDone(c);
        FrenchActivity.Lesson last = done > 0 ? ls.get(Math.min(done, ls.size()) - 1) : null;
        JSONArray mine = new JSONArray();
        for (FrenchActivity.Phrase p : FrenchActivity.mine(c)) mine.put(new JSONObject().put("id", p.id).put("fr", p.fr).put("en", p.en));
        JSONObject o = new JSONObject()
                .put("hours", h)
                .put("study", FrenchActivity.secs(c, "s_study") / 3600.0)
                .put("listen", FrenchActivity.secs(c, "s_listen") / 3600.0)
                .put("other", FrenchActivity.secs(c, "s_other") / 3600.0)
                .put("from", ar[0][1]).put("fromName", ar[0][0])
                .put("lessons", done).put("total", ls.size())
                .put("next", done < ls.size() ? ls.get(done).title : "")
                .put("due", FrenchActivity.due(c).size())
                .put("stage", FrenchActivity.stage(h))
                .put("mine", mine)
                .put("marks", FrenchAudio.marks(c));
        if (ar[1] != null) o.put("to", ar[1][1]).put("toName", ar[1][0]);
        if (last != null) o.put("practice", last.practice).put("practiceFor", last.title);
        return o;
    }

    static JSONObject ok() throws Exception { return new JSONObject().put("ok", true); }

    static JSONObject err(String why) {
        try { return new JSONObject().put("error", why); } catch (Exception e) { return new JSONObject(); }
    }

    private static JSONObject o(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]); } catch (Exception ignored) {}
        return o;
    }

}
