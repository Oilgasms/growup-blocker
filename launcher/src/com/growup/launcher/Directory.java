package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The directory: what's near you and open now, from OpenStreetMap - like the Light Phone's.
 * "coffee", "gas", "pharmacy", "near tim hortons", "pizza near me", or "directory" for the list.
 * Each place: how far and which way, open or closed (and until / from when), address and phone.
 */
final class Directory {
    private Directory() {}

    /** what you type -> {heading, overpass filter(s), ...} */
    static final Map<String, String[]> CATS = new LinkedHashMap<String, String[]>();
    private static void cat(String words, String heading, String... filters) {
        for (String w : words.split(",")) CATS.put(w.trim(), prepend(heading, filters));
    }
    private static String[] prepend(String h, String[] f) {
        String[] o = new String[f.length + 1];
        o[0] = h;
        System.arraycopy(f, 0, o, 1, f.length);
        return o;
    }
    static {
        cat("coffee,cafe,cafes,coffee shop", "coffee", "[amenity=cafe]");
        cat("food,restaurant,restaurants,eat,dinner,lunch", "food", "[amenity=restaurant]", "[amenity=fast_food]");
        cat("fast food,takeout", "fast food", "[amenity=fast_food]");
        cat("pizza", "pizza", "[cuisine~pizza]");
        cat("sushi", "sushi", "[cuisine~sushi]");
        cat("burger,burgers", "burgers", "[cuisine~burger]");
        cat("breakfast,brunch", "breakfast", "[cuisine~breakfast]", "[amenity=cafe]");
        cat("bakery", "bakery", "[shop=bakery]");
        cat("bar,bars,pub,pubs,beer", "bars", "[amenity=bar]", "[amenity=pub]");
        cat("gas,gas station,fuel", "gas", "[amenity=fuel]");
        cat("ev,charging,ev charging", "ev charging", "[amenity=charging_station]");
        cat("pharmacy,drugstore,drug store", "pharmacy", "[amenity=pharmacy]", "[shop=chemist]");
        cat("grocery,groceries,supermarket,food store", "groceries", "[shop=supermarket]", "[shop=convenience]", "[shop=greengrocer]");
        cat("convenience,corner store", "convenience", "[shop=convenience]");
        cat("liquor,liquor store,booze", "liquor", "[shop=alcohol]");
        cat("atm", "atm", "[amenity=atm]", "[amenity=bank]");
        cat("bank,banks", "bank", "[amenity=bank]");
        cat("hospital,emergency", "hospital", "[amenity=hospital]");
        cat("clinic,doctor,walk in,walk-in", "clinic", "[amenity=clinic]", "[amenity=doctors]");
        cat("dentist", "dentist", "[amenity=dentist]");
        cat("gym,gyms,fitness", "gym", "[leisure=fitness_centre]");
        cat("library,libraries", "library", "[amenity=library]");
        cat("post office,canada post", "post office", "[amenity=post_office]");
        cat("hardware,hardware store", "hardware", "[shop=hardware]", "[shop=doityourself]");
        cat("laundry,laundromat", "laundry", "[shop=laundry]");
        cat("parking", "parking", "[amenity=parking]");
        cat("hotel,hotels,motel", "hotels", "[tourism=hotel]", "[tourism=motel]");
        cat("bike shop,bike repair,bikes", "bike shop", "[shop=bicycle]");
        cat("bus,bus stop", "bus stops", "[highway=bus_stop]");
        cat("park,parks", "parks", "[leisure=park]");
        cat("washroom,washrooms,bathroom,toilet,toilets", "washrooms", "[amenity=toilets]");
        cat("church,churches", "churches", "[amenity=place_of_worship][religion=christian]");
        cat("vet,veterinarian", "vet", "[amenity=veterinary]");
        cat("car wash", "car wash", "[amenity=car_wash]");
        cat("mechanic,car repair", "car repair", "[shop=car_repair]");
        cat("cinema,movies,movie theatre,theater", "cinema", "[amenity=cinema]");
    }

    /** The list "directory" shows: one link per kind of place. */
    static final String[] MENU = {"coffee", "food", "groceries", "gas", "pharmacy", "atm", "bars",
            "clinic", "hospital", "hardware", "liquor", "post office", "library", "gym", "laundry", "washrooms"};

    /** Is this a directory question? Then the query to run (category or name), else null. */
    static String match(String q) {
        String s = q.trim().toLowerCase(Locale.US).replaceAll("\\s+", " ");
        if (s.equals("directory") || s.equals("near") || s.equals("near me") || s.equals("nearby")) return "";
        String t = s.replaceFirst("^(near|nearby|closest|nearest) ", "").replaceFirst(" (near me|nearby|near here|open now|around)$", "");
        if (CATS.containsKey(t)) return t;
        if (!t.equals(s) && !t.isEmpty()) return t;                      // "near tim hortons", "pizza near me"
        return null;
    }

    static Ask.Answer answer(Context c, String what) throws Exception {
        if (what.isEmpty()) {
            Ask.Answer a = new Ask.Answer("DIRECTORY", "What's near");
            a.lines.add("~open now, closest first · from OpenStreetMap");
            for (String m : MENU) a.lines.add(">{" + m + "|near " + m + "}");
            return a;
        }
        prefs(c).edit().putString("query", "near " + what).apply();
        double[] here = here(c);
        boolean located = here[2] > 0;
        String[] cat = CATS.get(what);
        List<Place> found = new ArrayList<Place>();
        Exception trouble = null;
        try {
            for (int radius : new int[]{1500, 5000, 20000}) {
                found = fetch(cat, what, here[0], here[1], radius);
                if (found.size() >= 4) break;
            }
        } catch (Exception e) {                                         // Overpass down or busy: ask Nominatim
            trouble = e;
        }
        if (trouble != null) {
            try {
                for (int radius : new int[]{5000, 25000}) {
                    found = nominatim(cat, what, here[0], here[1], radius);
                    if (found.size() >= 4) break;
                }
            } catch (Exception e) {
                throw new Exception(why(trouble) + " / " + why(e));
            }
        }
        Calendar now = Calendar.getInstance();
        for (Place p : found) {
            p.dist = meters(here[0], here[1], p.lat, p.lon);
            p.hours = Hours.parse(p.tags.optString("opening_hours", ""));
            p.state = p.hours == null ? null : p.hours.state(now);
        }
        Collections.sort(found, new Comparator<Place>() {
            public int compare(Place a, Place b) {
                int oa = a.state == null ? 1 : a.state.open ? 0 : 2, ob = b.state == null ? 1 : b.state.open ? 0 : 2;
                return oa != ob ? oa - ob : Double.compare(a.dist, b.dist);
            }
        });
        if (found.size() > 10) found = new ArrayList<Place>(found.subList(0, 10));
        remember(c, found, here);

        String head = cat != null ? cat[0] : what;
        Ask.Answer a = new Ask.Answer("DIRECTORY", head.substring(0, 1).toUpperCase(Locale.US) + head.substring(1) + " nearby");
        int open = 0;
        for (Place p : found) if (p.state != null && p.state.open) open++;
        a.lines.add("~" + (found.isEmpty() ? "nothing within 20 km" : found.size() + " found · " + open + " open now")
                + (located ? "" : " · near " + Config.PLACE));
        for (Place p : found) {
            a.lines.add(">{" + p.name() + "|place:" + p.id + "}");
            a.lines.add("~   " + distance(p.dist) + " " + compass(here[0], here[1], p.lat, p.lon) + "  ·  " + status(p.state));
        }
        return a;
    }

    /** One place in full (from the list just shown). */
    static Ask.Answer place(Context c, String id) throws Exception {
        SharedPreferences p = prefs(c);
        JSONObject all = new JSONObject(p.getString("last", "{}"));
        JSONObject o = all.optJSONObject(id);
        boolean saved = new JSONObject(p.getString("saved", "{}")).has(id);
        if (o == null) o = new JSONObject(p.getString("saved", "{}")).optJSONObject(id);
        if (o == null) return null;
        Place pl = Place.from(o);
        double[] here = here(c);                                         // where you are now (a saved place can be old)
        double lat = here[0], lon = here[1];
        boolean located = here[2] > 0;
        pl.hours = Hours.parse(pl.tags.optString("opening_hours", ""));
        pl.state = pl.hours == null ? null : pl.hours.state(Calendar.getInstance());
        Ask.Answer a = new Ask.Answer("DIRECTORY", pl.name());
        a.lines.add("~" + kind(pl.tags) + distance(meters(lat, lon, pl.lat, pl.lon)) + " " + compass(lat, lon, pl.lat, pl.lon));
        double far = meters(lat, lon, pl.lat, pl.lon);
        Route route = located && far > 40 && far < 400000 ? Route.get(c, lat, lon, pl.lat, pl.lon) : null;
        if (Sections.on(c, "nearmap")) {
            java.io.File map = MiniMap.make(c, id, pl.lat, pl.lon, lat, lon, located, route);
            if (map != null) a.lines.add("%" + map.getAbsolutePath());
        }
        boolean bare = pl.tags.optBoolean("bare");                     // just an address: no hours to tell
        if (!bare) a.lines.add("=NOW|" + status(pl.state));
        String addr = address(pl.tags);
        if (!addr.isEmpty() && !(bare && addr.equals(pl.name()))) a.lines.add("=ADDRESS|" + addr);
        String town = town(pl.tags);
        boolean addrShown = !addr.isEmpty() && !(bare && addr.equals(pl.name()));
        if (!town.isEmpty()) a.lines.add("=" + (addrShown ? "" : "TOWN") + "|" + town);
        String phone = pl.tags.optString("phone", pl.tags.optString("contact:phone", "")).split(";")[0].trim();
        if (!phone.isEmpty()) a.lines.add("=PHONE|{" + phone + "|call:" + phone.replaceAll("[^0-9+]", "") + "}");
        String oh = pl.tags.optString("opening_hours", "");
        if (!oh.isEmpty()) {
            a.lines.add("#HOURS");
            for (String rule : oh.split(";")) if (!rule.trim().isEmpty()) a.lines.add("~" + pretty(rule.trim()));
        }
        String web = pl.tags.optString("website", pl.tags.optString("contact:website", ""));
        if (!web.isEmpty()) a.lines.add("=WEB|" + web.replaceFirst("^https?://(www\\.)?", "").replaceFirst("/$", ""));
        if (route != null && !route.steps.isEmpty()) {                  // turn by turn, along the red line
            boolean walk = route.meters < 2500;
            a.lines.add("#DIRECTIONS");
            String wk = Route.minutes(route.meters / 1.39), dr = Route.minutes(route.seconds);   // receipt lines
            if (route.meters <= 5000 && walk) a.lines.add("=WALK|" + wk);
            a.lines.add("=DRIVE|" + dr);
            if (route.meters <= 5000 && !walk) a.lines.add("=WALK|" + wk);
            a.lines.add("=DISTANCE|" + Route.dist(route.meters));
            int n = 0;
            for (String[] st : route.steps) {
                double d = Double.parseDouble(st[2]);
                a.lines.add(String.format(Locale.US, "%2d %s %s", ++n, st[0], st[1]) + (d >= 5 ? " · " + Route.dist(d) : ""));
            }
        } else if (!located) a.lines.add(">{use where I am, for directions|locate}");
        a.lines.add(">{open in maps app ↗|map:" + pl.lat + "," + pl.lon + "," + pl.name().replace('|', ' ').replace('}', ' ') + "}");
        a.lines.add(saved ? ">{forget it (saved on Near)|forget:" + id + "}" : ">{★ save to Near|save:" + id + "}");
        return a;
    }

    // ------------------------------------------------------------------ places
    static final class Place {
        String id;
        double lat, lon, dist;
        JSONObject tags;
        Hours hours;
        Hours.State state;

        String name() {
            String n = tags.optString("name", "");
            if (n.isEmpty()) n = tags.optString("brand", "");
            if (n.isEmpty()) n = address(tags);
            if (n.isEmpty()) n = kind(tags).replace(" · ", "");
            return n.replace('|', ' ').replace('}', ' ').replace('{', ' ');
        }

        JSONObject json() throws Exception {
            return new JSONObject().put("lat", lat).put("lon", lon).put("tags", tags);
        }

        static Place from(JSONObject o) {
            Place p = new Place();
            p.lat = o.optDouble("lat");
            p.lon = o.optDouble("lon");
            p.tags = o.optJSONObject("tags");
            if (p.tags == null) p.tags = new JSONObject();
            return p;
        }
    }

    private static List<Place> fetch(String[] cat, String what, double lat, double lon, int radius) throws Exception {
        StringBuilder q = new StringBuilder("[out:json][timeout:20];(");
        String around = "(around:" + radius + "," + lat + "," + lon + ")";
        if (cat != null) {
            for (int i = 1; i < cat.length; i++) q.append("nwr").append(cat[i]).append(around).append(';');
        } else {                                                         // a name: "tim hortons"
            String rx = what.replaceAll("[^\\p{L}\\p{N} ']", "").replace("'", ".?");
            q.append("nwr[\"name\"~\"").append(rx).append("\",i]").append(around).append(';');
            q.append("nwr[\"brand\"~\"").append(rx).append("\",i]").append(around).append(';');
        }
        q.append(");out center;");
        String body = post(q.toString());
        JSONObject res = new JSONObject(body);
        if (res.optString("remark", "").contains("error")) throw new Exception("overpass busy");   // timed out on its side
        JSONArray els = res.optJSONArray("elements");
        List<Place> out = new ArrayList<Place>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        if (els == null) return out;
        for (int i = 0; i < els.length(); i++) {
            JSONObject e = els.getJSONObject(i);
            Place p = new Place();
            p.id = e.optString("type", "n").substring(0, 1) + e.optLong("id");
            JSONObject centre = e.optJSONObject("center");
            p.lat = centre != null ? centre.optDouble("lat") : e.optDouble("lat");
            p.lon = centre != null ? centre.optDouble("lon") : e.optDouble("lon");
            if (Double.isNaN(p.lat) || Double.isNaN(p.lon)) continue;
            p.tags = e.optJSONObject("tags");
            if (p.tags == null) p.tags = new JSONObject();
            boolean unnamed = p.tags.optString("name", p.tags.optString("brand", "")).isEmpty();
            if (unnamed && cat != null && !"parking bus stops washrooms parks".contains(cat[0])) continue;
            String dup = p.name().toLowerCase(Locale.US) + Math.round(p.lat * 500) + Math.round(p.lon * 500);
            if (!seen.add(dup)) continue;                                // the same shop as a point and a building
            out.add(p);
        }
        return out;
    }

    private static final String[] SERVERS = {"https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"};

    /** A short reason for the card: "busy (429)", "timed out", "no internet"… */
    static String why(Exception e) {
        String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        if (e instanceof java.net.SocketTimeoutException) return "timed out";
        if (e instanceof java.net.UnknownHostException) return "no internet";
        if (m.contains(" 429")) return "busy (429)";
        if (m.contains(" 504") || m.contains(" 503")) return "overloaded";
        return m.length() > 40 ? m.substring(0, 40) : m;
    }

    // ------------------------------------------------------------------ Nominatim, when Overpass won't answer
    /** The same search through OpenStreetMap's Nominatim: one kind at a time, a second apart (its rules). */
    private static List<Place> nominatim(String[] cat, String what, double lat, double lon, int radius) throws Exception {
        double dLat = radius / 111000.0, dLon = radius / (111000.0 * Math.max(0.2, Math.cos(Math.toRadians(lat))));
        String box = "&viewbox=" + (lon - dLon) + "," + (lat + dLat) + "," + (lon + dLon) + "," + (lat - dLat) + "&bounded=1";
        List<String> asks = new ArrayList<String>();
        String cuisine = null;
        if (cat != null) {
            for (int i = 1; i < cat.length; i++) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\[(\\w+)[=~]([^\\]]+)\\]").matcher(cat[i]);
                if (!m.find()) continue;
                String v = m.group(2).replace('_', ' ');
                if (m.group(1).equals("cuisine")) {                          // pizza, sushi: restaurants that serve it
                    cuisine = v;
                    if (!asks.contains("amenity=restaurant")) { asks.add("amenity=restaurant"); asks.add("amenity=fast+food"); }
                } else {
                    asks.add("amenity=" + URLEncoder.encode(v.equals("alcohol") ? "liquor store" : v, "UTF-8"));
                }
            }
            if (cuisine == null) asks.add("q=" + URLEncoder.encode(cat[0], "UTF-8"));   // and the plain word, in case
        } else {
            asks.add("q=" + URLEncoder.encode(what, "UTF-8"));
        }
        List<Place> out = new ArrayList<Place>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        Exception last = null;
        boolean any = false;
        for (int k = 0; k < asks.size(); k++) {
            if (k > 0) Thread.sleep(1100);
            String body;
            try {
                body = get("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=40&extratags=1&addressdetails=1&"
                        + asks.get(k) + box);
                any = true;
            } catch (Exception e) { last = e; continue; }
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.getJSONObject(i);
                Place p = new Place();
                p.id = e.optString("osm_type", "n").substring(0, 1) + e.optLong("osm_id");
                if (!seen.add(p.id)) continue;
                p.lat = Double.parseDouble(e.optString("lat", "0"));
                p.lon = Double.parseDouble(e.optString("lon", "0"));
                JSONObject t = e.optJSONObject("extratags");
                p.tags = t == null ? new JSONObject() : t;
                if (!e.optString("name", "").isEmpty()) p.tags.put("name", e.optString("name"));
                p.tags.put(e.optString("category", "amenity"), e.optString("type", ""));
                JSONObject a = e.optJSONObject("address");
                if (a != null) {
                    if (a.has("house_number")) p.tags.put("addr:housenumber", a.optString("house_number"));
                    if (a.has("road")) p.tags.put("addr:street", a.optString("road"));
                }
                if (p.tags.optString("name", "").isEmpty() && cat != null && !"parking washrooms parks".contains(cat[0])) continue;
                if (cuisine != null && !(p.tags.optString("cuisine", "") + " " + p.tags.optString("name", ""))
                        .toLowerCase(Locale.US).contains(cuisine)) continue;
                out.add(p);
            }
        }
        if (!any && last != null) throw last;
        return out;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(10000);
            h.setReadTimeout(20000);
            h.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (minimal phone launcher)");
            h.setRequestProperty("Accept-Language", "en");
            if (h.getResponseCode() != 200) throw new Exception("nominatim " + h.getResponseCode());
            InputStream in = h.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            in.close();
            return b.toString("UTF-8");
        } finally {
            h.disconnect();
        }
    }

    private static String post(String query) throws Exception {
        Exception last = null;
        for (String server : SERVERS) {
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(server).openConnection();
                h.setConnectTimeout(6000);
                h.setReadTimeout(15000);
                h.setDoOutput(true);
                h.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (minimal phone launcher)");
                h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                OutputStream o = h.getOutputStream();
                o.write(("data=" + URLEncoder.encode(query, "UTF-8")).getBytes("UTF-8"));
                o.close();
                if (h.getResponseCode() != 200) throw new Exception("overpass " + h.getResponseCode());
                InputStream in = h.getInputStream();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                in.close();
                return b.toString("UTF-8");
            } catch (java.net.SocketTimeoutException e) {
                throw e;                                                 // slow: don't wait on the others, go to Nominatim
            } catch (Exception e) {
                last = e;
            } finally {
                if (h != null) h.disconnect();
            }
        }
        throw last;
    }

    // ------------------------------------------------------------------ where you are
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("directory", Context.MODE_PRIVATE);
    }

    static boolean canLocate(Context c) {
        return c.checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == PackageManager.PERMISSION_GRANTED;
    }

    /** {lat, lon, 1 if it's really where you are (else the weather's town)}. */
    static double[] here(Context c) {
        if (canLocate(c)) {
            try {
                LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
                Location best = null;
                for (String pr : lm.getProviders(true)) {
                    @SuppressWarnings("MissingPermission") Location l = lm.getLastKnownLocation(pr);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                }
                if (best != null) return new double[]{best.getLatitude(), best.getLongitude(), 1};
            } catch (SecurityException ignored) {
            } catch (Exception ignored) {}
        }
        return new double[]{Config.LATITUDE, Config.LONGITUDE, 0};
    }

    /** Ask the phone for a fresh fix (the last-known one can be old); calls back on the main thread. */
    @SuppressWarnings("MissingPermission")
    static void freshen(Context c) {
        if (!canLocate(c)) return;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            for (String pr : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
                if (!lm.isProviderEnabled(pr)) continue;
                lm.requestSingleUpdate(pr, new android.location.LocationListener() {
                    public void onLocationChanged(Location l) {}
                    public void onStatusChanged(String p, int s, android.os.Bundle b) {}
                    public void onProviderEnabled(String p) {}
                    public void onProviderDisabled(String p) {}
                }, android.os.Looper.getMainLooper());
            }
        } catch (Exception ignored) {}
    }

    private static void remember(Context c, List<Place> found, double[] here) {
        try {
            JSONObject all = new JSONObject();
            for (Place p : found) all.put(p.id, p.json());
            prefs(c).edit().putString("last", all.toString())
                    .putFloat("lat", (float) here[0]).putFloat("lon", (float) here[1])
                    .putBoolean("located", here[2] > 0).apply();
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ words
    static double meters(double la1, double lo1, double la2, double lo2) {
        double r = 6371000, p1 = Math.toRadians(la1), p2 = Math.toRadians(la2);
        double dp = Math.toRadians(la2 - la1), dl = Math.toRadians(lo2 - lo1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    static String compass(double la1, double lo1, double la2, double lo2) {
        double y = Math.sin(Math.toRadians(lo2 - lo1)) * Math.cos(Math.toRadians(la2));
        double x = Math.cos(Math.toRadians(la1)) * Math.sin(Math.toRadians(la2))
                - Math.sin(Math.toRadians(la1)) * Math.cos(Math.toRadians(la2)) * Math.cos(Math.toRadians(lo2 - lo1));
        double b = (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
        return new String[]{"N", "NE", "E", "SE", "S", "SW", "W", "NW"}[(int) Math.round(b / 45) % 8];
    }

    static String distance(double m) {
        if (m < 950) return Math.max(10, Math.round(m / 10) * 10) + " m";
        return (m < 9500 ? String.format(Locale.US, "%.1f", m / 1000) : String.valueOf(Math.round(m / 1000))) + " km";
    }

    static String status(Hours.State s) {
        if (s == null) return "hours ?";
        if (s.always) return "open 24 h";
        if (s.open) return "open · closes " + s.when;
        return s.when.isEmpty() ? "closed" : "closed · opens " + s.when;
    }

    /** "Whitehorse YT  Y1A 2B2" */
    static String town(JSONObject t) {
        String s = t.optString("addr:city", "");
        String prov = t.optString("addr:province", "");
        if (!prov.isEmpty()) s += (s.isEmpty() ? "" : " ") + prov;
        String pc = t.optString("addr:postcode", "");
        if (!pc.isEmpty()) s += (s.isEmpty() ? "" : "  ") + pc.toUpperCase(Locale.US);
        return s.trim();
    }

    // ------------------------------------------------------------------ addresses: as you type, and saved
    /** One suggestion in the drop-down: what it shows, and the place behind it. */
    static final class Hint {
        String id, line1, line2;
        JSONObject place;
    }

    private static final String[][] PROVINCES = {{"Yukon", "YT"}, {"British Columbia", "BC"}, {"Alberta", "AB"},
            {"Northwest Territories", "NT"}, {"Nunavut", "NU"}, {"Saskatchewan", "SK"}, {"Manitoba", "MB"}, {"Ontario", "ON"},
            {"Quebec", "QC"}, {"New Brunswick", "NB"}, {"Nova Scotia", "NS"}, {"Prince Edward Island", "PE"},
            {"Newfoundland and Labrador", "NL"}, {"Alaska", "AK"}};

    /**
     * Addresses and places that start like what's typed, closest first: "211 Ma" -> "211 Main St / Whitehorse YT Y1A 2B2".
     * From Photon (OpenStreetMap's search-as-you-type), leaning towards where you are. Background thread.
     */
    static List<Hint> suggest(Context c, String q) throws Exception {
        double[] here = here(c);
        String url = "https://photon.komoot.io/api/?limit=6&lang=en&q=" + URLEncoder.encode(q, "UTF-8")
                + "&lat=" + here[0] + "&lon=" + here[1] + "&location_bias_scale=0.5&zoom=12";
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(5000);
            h.setReadTimeout(6000);
            h.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (personal phone launcher)");
            if (h.getResponseCode() != 200) throw new Exception("photon " + h.getResponseCode());
            InputStream in = h.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            in.close();
            return hints(b.toString("UTF-8"));
        } finally {
            h.disconnect();
        }
    }

    /** Photon's answer -> the drop-down's lines. */
    static List<Hint> hints(String json) throws Exception {
        List<Hint> out = new ArrayList<Hint>();
        {
            JSONArray fs = new JSONObject(json).getJSONArray("features");
            java.util.Set<String> seen = new java.util.HashSet<String>();
            for (int i = 0; i < fs.length(); i++) {
                JSONObject f = fs.getJSONObject(i), pr = f.getJSONObject("properties");
                JSONArray xy = f.getJSONObject("geometry").getJSONArray("coordinates");
                JSONObject t = new JSONObject();
                String key = pr.optString("osm_key"), val = pr.optString("osm_value");
                boolean bare = key.equals("place") && (val.equals("house") || val.equals("building"))
                        || key.equals("building") || key.equals("highway");
                if (!pr.optString("name").isEmpty() && !key.equals("highway")) t.put("name", pr.optString("name"));
                if (!pr.optString("housenumber").isEmpty()) t.put("addr:housenumber", pr.optString("housenumber"));
                if (!pr.optString("street").isEmpty()) t.put("addr:street", pr.optString("street"));
                else if (key.equals("highway")) t.put("addr:street", pr.optString("name"));
                if (!pr.optString("city").isEmpty()) t.put("addr:city", pr.optString("city"));
                String st = pr.optString("state");
                for (String[] pv : PROVINCES) if (pv[0].equalsIgnoreCase(st)) st = pv[1];
                if (!st.isEmpty() && st.length() <= 3) t.put("addr:province", st);
                if (!pr.optString("postcode").isEmpty()) t.put("addr:postcode", pr.optString("postcode"));
                if (!key.isEmpty() && !bare) t.put(key, val);
                if (bare) t.put("bare", true);
                Hint hn = new Hint();
                hn.id = "a" + pr.optString("osm_type") + pr.optLong("osm_id");
                String addr = address(t), town = town(t);
                hn.line1 = t.has("name") ? t.getString("name") : addr;
                hn.line2 = t.has("name") ? (addr.isEmpty() ? town : addr + " · " + town) : town;
                if (hn.line1.isEmpty()) continue;
                if (!seen.add(hn.line1 + "|" + hn.line2)) continue;
                hn.place = new JSONObject().put("lat", xy.getDouble(1)).put("lon", xy.getDouble(0)).put("tags", t);
                out.add(hn);
            }
        }
        return out;
    }

    /** Keep a picked suggestion where place() can find it, and say where you are for the distance. */
    static void pick(Context c, Hint hn) {
        try {
            SharedPreferences p = prefs(c);
            JSONObject all = new JSONObject(p.getString("last", "{}"));
            all.put(hn.id, hn.place);
            double[] here = here(c);
            p.edit().putString("last", all.toString()).putFloat("lat", (float) here[0]).putFloat("lon", (float) here[1])
                    .putBoolean("located", here[2] > 0).apply();
        } catch (Exception ignored) {}
    }

    /** Saved places, for the top of the Near page: {id, name} in the order saved. */
    static List<String[]> saved(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        try {
            JSONObject s = new JSONObject(prefs(c).getString("saved", "{}"));
            JSONArray names = s.names();
            if (names == null) return out;
            for (int i = 0; i < names.length(); i++) {
                Place pl = Place.from(s.getJSONObject(names.getString(i)));
                out.add(new String[]{names.getString(i), pl.name()});
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void save(Context c, String id, boolean keep) {
        try {
            SharedPreferences p = prefs(c);
            JSONObject s = new JSONObject(p.getString("saved", "{}"));
            if (keep) {
                JSONObject o = new JSONObject(p.getString("last", "{}")).optJSONObject(id);
                if (o != null) s.put(id, o);
            } else s.remove(id);
            p.edit().putString("saved", s.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static String kind(JSONObject t) {
        String[] keys = {"amenity", "shop", "leisure", "tourism", "highway"};
        for (String k : keys) {
            String v = t.optString(k, "");
            if (!v.isEmpty() && !v.equals("yes")) return v.replace('_', ' ') + " · ";
        }
        return "";
    }

    private static String address(JSONObject t) {
        String num = t.optString("addr:housenumber", ""), st = t.optString("addr:street", "");
        String unit = t.optString("addr:unit", "");
        String s = (unit.isEmpty() ? "" : unit + "-") + (num.isEmpty() ? "" : num + " ") + st;
        if (s.trim().isEmpty()) s = t.optString("addr:full", "");
        return s.trim();
    }

    /** "Mo-Fr 07:00-18:00" -> "mon–fri  7 am – 6 pm" */
    static String pretty(String rule) {
        String s = rule;
        String[][] days = {{"Mo", "mon"}, {"Tu", "tue"}, {"We", "wed"}, {"Th", "thu"}, {"Fr", "fri"}, {"Sa", "sat"}, {"Su", "sun"}, {"PH", "holidays"}};
        for (String[] dd : days) s = s.replaceAll("\\b" + dd[0] + "\\b", dd[1]);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2}):(\\d{2})").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Hours.clock(Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2))));
        m.appendTail(b);
        return b.toString().replace("-", " – ").replace(",", ", ").replace("off", "closed").replaceAll("\\s+", " ");
    }
}
