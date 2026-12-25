package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Spotify's Web API with your own key: you make a free app on developer.spotify.com, paste its Client ID
 * here, and sign in once (PKCE, so there's no secret on the phone). Then the launcher can search Spotify,
 * list your playlists, and play exactly what you pick on this phone (Spotify's rule: Premium only).
 * The Client ID and tokens live in the phone's prefs, never in the code.
 */
final class SpotifyApi {
    private SpotifyApi() {}

    static final String REDIRECT = "growup://spotify";
    private static final String SCOPES = "user-modify-playback-state user-read-playback-state "
            + "playlist-read-private user-read-recently-played";

    /** One thing you can play: a song, artist, album or playlist. */
    static final class Item {
        final String kind, uri, name, sub, image;
        Item(String kind, String uri, String name, String sub, String image) {
            this.kind = kind; this.uri = uri; this.name = name; this.sub = sub == null ? "" : sub; this.image = image;
        }
        JSONObject json() throws Exception {
            return new JSONObject().put("k", kind).put("u", uri).put("n", name).put("s", sub).put("i", image == null ? "" : image);
        }
        static Item from(JSONObject o) {
            String img = o.optString("i", "");
            return new Item(o.optString("k"), o.optString("u"), o.optString("n"), o.optString("s"), img.isEmpty() ? null : img);
        }
    }

    static final class Result { int code; String body = ""; }

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("spotify", Context.MODE_PRIVATE); }

    static String clientId(Context c) { return p(c).getString("client_id", ""); }

    static void setClientId(Context c, String id) {
        p(c).edit().putString("client_id", id.trim()).remove("access").remove("refresh").apply();
    }

    static boolean connected(Context c) { return !p(c).getString("refresh", "").isEmpty() && !clientId(c).isEmpty(); }

    static void signOut(Context c) { p(c).edit().remove("access").remove("refresh").remove("playlists").apply(); }

    // ---------------------------------------------------------------- sign in (PKCE)
    /** The address of Spotify's sign-in page for this phone. */
    static Uri signInUri(Context c) throws Exception {
        byte[] raw = new byte[48];
        new SecureRandom().nextBytes(raw);
        String verifier = b64(raw);
        String challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")));
        byte[] sr = new byte[12];
        new SecureRandom().nextBytes(sr);
        String state = b64(sr);
        p(c).edit().putString("verifier", verifier).putString("state", state).apply();
        return Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
                .appendQueryParameter("client_id", clientId(c))
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", REDIRECT)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("state", state)
                .appendQueryParameter("scope", SCOPES)
                .build();
    }

    /** Spotify sent the browser back with a code: trade it for tokens. Slow: call off the main thread. */
    static String finishSignIn(Context c, Uri back) {
        try {
            String err = back.getQueryParameter("error");
            if (err != null) return "Spotify said: " + err.replace('_', ' ');
            String code = back.getQueryParameter("code");
            if (code == null) return "Spotify didn't send a code back";
            String st = back.getQueryParameter("state");
            String want = p(c).getString("state", null);
            if (st == null || want == null || !st.equals(want)) return "That sign-in wasn't started here, or is an old one; try again";
            p(c).edit().remove("state").apply();                              // good for one sign-in only
            Result r = token(c, "grant_type=authorization_code&code=" + enc(code) + "&redirect_uri=" + enc(REDIRECT)
                    + "&client_id=" + enc(clientId(c)) + "&code_verifier=" + enc(p(c).getString("verifier", "")));
            if (r.code != 200) return "Sign-in didn't take (" + r.code + "): " + reason(r.body);
            return null;
        } catch (Exception e) {
            return "Sign-in didn't take: " + e.getMessage();
        }
    }

    private static Result token(Context c, String form) throws Exception {
        Result r = http("POST", "https://accounts.spotify.com/api/token", null, form, "application/x-www-form-urlencoded");
        if (r.code == 200) {
            JSONObject o = new JSONObject(r.body);
            SharedPreferences.Editor e = p(c).edit()
                    .putString("access", o.getString("access_token"))
                    .putLong("expires", System.currentTimeMillis() + o.optLong("expires_in", 3600) * 1000L - 60_000L);
            if (o.has("refresh_token")) e.putString("refresh", o.getString("refresh_token"));
            e.apply();
        }
        return r;
    }

    /** A working access token, refreshed when it has run out. Null if signed out. */
    private static String access(Context c) throws Exception {
        if (!connected(c)) return null;
        if (System.currentTimeMillis() < p(c).getLong("expires", 0) && !p(c).getString("access", "").isEmpty())
            return p(c).getString("access", "");
        Result r = token(c, "grant_type=refresh_token&refresh_token=" + enc(p(c).getString("refresh", ""))
                + "&client_id=" + enc(clientId(c)));
        if (r.code == 400 || r.code == 401) { signOut(c); return null; }      // the key was revoked: sign in again
        return r.code == 200 ? p(c).getString("access", "") : null;
    }

    private static Result api(Context c, String method, String path, String json) throws Exception {
        String tok = access(c);
        if (tok == null) { Result r = new Result(); r.code = 401; return r; }
        return http(method, "https://api.spotify.com/v1" + path, tok, json, "application/json");
    }

    // ---------------------------------------------------------------- search, playlists
    /** Spotify's search: the top artist, then songs, albums, playlists (5 of each: Spotify's cap is 10). */
    static List<Item> search(Context c, String q) throws Exception {
        Result r = api(c, "GET", "/search?type=artist,track,album,playlist&limit=5&q=" + enc(q), null);
        if (r.code != 200) throw new Exception(r.code == 401 ? "signed out of Spotify" : "Spotify said " + r.code + ": " + reason(r.body));
        JSONObject o = new JSONObject(r.body);
        List<Item> out = new ArrayList<>();
        JSONArray ar = items(o, "artists");
        for (int i = 0; i < ar.length(); i++) {
            JSONObject a = ar.optJSONObject(i);
            if (a == null) continue;
            out.add(new Item("artist", a.optString("uri"), a.optString("name"), "artist", image(a)));
        }
        JSONArray tr = items(o, "tracks");
        for (int i = 0; i < tr.length(); i++) {
            JSONObject t = tr.optJSONObject(i);
            if (t == null) continue;
            JSONObject al = t.optJSONObject("album");
            out.add(new Item("song", t.optString("uri"), t.optString("name"),
                    artists(t) + (al == null ? "" : " · " + al.optString("name")) + "|" + mins(t.optLong("duration_ms")),
                    al == null ? null : image(al)));
        }
        JSONArray al = items(o, "albums");
        for (int i = 0; i < al.length(); i++) {
            JSONObject a = al.optJSONObject(i);
            if (a == null) continue;
            String year = a.optString("release_date", "");
            out.add(new Item("album", a.optString("uri"), a.optString("name"),
                    artists(a) + (year.length() >= 4 ? " · " + year.substring(0, 4) : ""), image(a)));
        }
        JSONArray pl = items(o, "playlists");
        for (int i = 0; i < pl.length(); i++) {
            JSONObject a = pl.optJSONObject(i);                          // Spotify sometimes sends nulls here
            if (a == null) continue;
            JSONObject owner = a.optJSONObject("owner");
            out.add(new Item("playlist", a.optString("uri"), a.optString("name"),
                    owner == null ? "playlist" : owner.optString("display_name", "playlist"), image(a)));
        }
        return out;
    }

    /** How many songs the album has (Spotify's own count); 0 if it can't say or you're signed out. */
    static int albumTracks(Context c, String album, String artist) {
        try {
            Result r = api(c, "GET", "/search?type=album&limit=5&q=" + enc("album:" + album + (artist.isEmpty() ? "" : " artist:" + artist)), null);
            if (r.code != 200) return 0;
            JSONArray al = items(new JSONObject(r.body), "albums");
            int first = 0;
            for (int i = 0; i < al.length(); i++) {
                JSONObject a = al.optJSONObject(i);
                if (a == null) continue;
                if (first == 0) first = a.optInt("total_tracks");
                if (a.optString("name").equalsIgnoreCase(album)) return a.optInt("total_tracks");
            }
            return first;
        } catch (Exception e) { return 0; }
    }

    /** Your playlists, newest-touched first (also kept for the desk). */
    static List<Item> playlists(Context c) throws Exception {
        Result r = api(c, "GET", "/me/playlists?limit=30", null);
        if (r.code != 200) throw new Exception("Spotify said " + r.code);
        JSONArray a = new JSONObject(r.body).optJSONArray("items");
        List<Item> out = new ArrayList<>();
        JSONArray keep = new JSONArray();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            JSONObject tr = o.optJSONObject("tracks");
            Item it = new Item("playlist", o.optString("uri"), o.optString("name"),
                    tr == null ? "" : String.valueOf(tr.optInt("total")), image(o));
            out.add(it);
            keep.put(it.json());
        }
        p(c).edit().putString("playlists", keep.toString()).putLong("playlists_at", System.currentTimeMillis()).apply();
        return out;
    }

    static List<Item> savedPlaylists(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("playlists", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Item.from(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static boolean playlistsStale(Context c) {
        return System.currentTimeMillis() - p(c).getLong("playlists_at", 0) > 6 * 3600_000L;
    }

    // ---------------------------------------------------------------- what you played from here
    static List<Item> again(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("again", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Item.from(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }

    static void remember(Context c, Item it) {
        JSONArray a = new JSONArray();
        try {
            a.put(it.json());
            for (Item o : again(c)) {
                if (o.uri.equals(it.uri)) continue;
                if (a.length() >= 10) break;
                a.put(o.json());
            }
        } catch (Exception ignored) {}
        p(c).edit().putString("again", a.toString()).apply();
    }

    static void forget(Context c, Item it) {
        JSONArray a = new JSONArray();
        try { for (Item o : again(c)) if (!o.uri.equals(it.uri)) a.put(o.json()); } catch (Exception ignored) {}
        p(c).edit().putString("again", a.toString()).apply();
    }

    // ---------------------------------------------------------------- play
    /** What happened when asked to play. */
    enum Played { PLAYING, OPENED_SPOTIFY, FAILED }

    /**
     * Play it on this phone. Slow: call off the main thread. If Spotify isn't running (no device to play
     * on), it opens Spotify on the thing itself and tries once more a few seconds later.
     */
    static Played play(Context c, Item it, StringBuilder why) {
        remember(c, it);
        try {
            String body = it.kind.equals("song") ? new JSONObject().put("uris", new JSONArray().put(it.uri)).toString()
                    : new JSONObject().put("context_uri", it.uri).toString();
            String dev = device(c);                            // always this phone, never the laptop it was last on
            boolean woke = false;
            if (dev == null) {                                 // Spotify isn't up on the phone: wake it on the thing
                open(c, it);
                woke = true;
                for (int i = 0; i < 6 && dev == null; i++) { Thread.sleep(1500); dev = device(c); }
                if (dev == null) { why.append("opened Spotify"); return Played.OPENED_SPOTIFY; }
            }
            Result r = api(c, "PUT", "/me/player/play?device_id=" + enc(dev), body);
            if (r.code == 404 || r.code == 502) {              // the phone has only just woken: once more
                Thread.sleep(1500);
                r = api(c, "PUT", "/me/player/play?device_id=" + enc(dev), body);
            }
            if (ok(r)) {
                if (woke) backHome(c);
                return Played.PLAYING;
            }
            if (r.code == 403) {                               // no Premium: open it, one tap to play
                if (!woke) open(c, it);
                why.append("Spotify only lets Premium start music from other apps; opened it instead");
                return Played.OPENED_SPOTIFY;
            }
            if (r.code == 401) { why.append("signed out of Spotify"); return Played.FAILED; }
            why.append("Spotify said ").append(r.code).append(": ").append(reason(r.body));
            return Played.FAILED;
        } catch (Exception e) {
            why.append(e.getMessage() == null ? "no connection" : e.getMessage());
            return Played.FAILED;
        }
    }

    /** Back to the launcher once Spotify (brought up to wake it) is playing. */
    static void backHome(Context c) {
        try {
            c.startActivity(new Intent(c, LauncherActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignored) {}
    }

    private static boolean ok(Result r) { return r.code == 200 || r.code == 202 || r.code == 204; }

    /** This phone in Spotify's device list (by its model name, else any phone). Null if Spotify isn't up here. */
    private static String device(Context c) throws Exception {
        Result r = api(c, "GET", "/me/player/devices", null);
        if (r.code != 200) return null;
        JSONArray a = new JSONObject(r.body).optJSONArray("devices");
        if (a == null || a.length() == 0) return null;
        String model = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL.trim();
        String named = null, phone = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (o.optBoolean("is_restricted")) continue;
            if (!"smartphone".equals(o.optString("type").toLowerCase(Locale.US))) continue;
            if (named == null && !model.isEmpty() && o.optString("name").equalsIgnoreCase(model)) named = o.optString("id");
            if (phone == null || o.optBoolean("is_active")) phone = o.optString("id");
        }
        return named != null ? named : phone;
    }

    /** Open Spotify on the thing itself (spotify:track:…, spotify:album:…). */
    static void open(Context c, Item it) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(it.uri)).setPackage(Spotify.PKG)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- bits
    private static JSONArray items(JSONObject o, String key) {
        JSONObject x = o.optJSONObject(key);
        JSONArray a = x == null ? null : x.optJSONArray("items");
        return a == null ? new JSONArray() : a;
    }

    /** The smallest picture at least 160 px wide (they're printed small anyway). */
    private static String image(JSONObject o) {
        JSONArray a = o.optJSONArray("images");
        if (a == null || a.length() == 0) return null;
        String best = null;
        int bw = Integer.MAX_VALUE;
        for (int i = 0; i < a.length(); i++) {
            JSONObject im = a.optJSONObject(i);
            if (im == null) continue;
            int w = im.optInt("width", 0);
            if (best == null || (w >= 160 && w < bw) || (bw < 160 && w > bw)) { best = im.optString("url"); bw = w == 0 ? 300 : w; }
        }
        return best;
    }

    private static String artists(JSONObject o) {
        JSONArray a = o.optJSONArray("artists");
        StringBuilder b = new StringBuilder();
        for (int i = 0; a != null && i < Math.min(2, a.length()); i++) {
            if (b.length() > 0) b.append(", ");
            b.append(a.optJSONObject(i) == null ? "" : a.optJSONObject(i).optString("name"));
        }
        return b.toString();
    }

    private static String mins(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + String.format(Locale.US, "%02d", s % 60);
    }

    private static String reason(String body) {
        try {
            JSONObject o = new JSONObject(body);
            Object e = o.opt("error");
            if (e instanceof JSONObject) return ((JSONObject) e).optString("message", "");
            String d = o.optString("error_description", "");
            return d.isEmpty() ? String.valueOf(e) : d;
        } catch (Exception x) {
            return body.length() > 80 ? body.substring(0, 80) : body;
        }
    }

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    private static Result http(String method, String url, String bearer, String body, String type) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        h.setRequestMethod(method);
        if (bearer != null) h.setRequestProperty("Authorization", "Bearer " + bearer);
        try {
            if (body != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", type);
                OutputStream o = h.getOutputStream();
                o.write(body.getBytes("UTF-8"));
                o.close();
            } else if (method.equals("PUT")) {
                h.setDoOutput(true);
                h.setFixedLengthStreamingMode(0);
            }
            Result r = new Result();
            r.code = h.getResponseCode();
            InputStream in = r.code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (in != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                r.body = out.toString("UTF-8");
            }
            return r;
        } finally {
            h.disconnect();
        }
    }
}
