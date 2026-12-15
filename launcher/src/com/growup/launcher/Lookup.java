package com.growup.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * People, films and shows for the APPS "?" box, from Wikipedia + Wikidata (+ the NHL for hockey players,
 * + Letterboxd for film ratings). Builds an Ask.Answer whose lines use small markers:
 *   "@"            there's a picture (dithered, saved as files/ask.png)
 *   "~text"        subtitle under the name
 *   "=LABEL|value" a receipt row
 *   "#HEADING"     a small section heading
 *   anything else  plain text
 */
final class Lookup {
    private Lookup() {}

    static final String UA = "GrowUpLauncher/1.0 (https://github.com/Oilgasms/growup-blocker)";

    static final class Hit {
        String title, extract = "", qid, thumb;
    }

    // ------------------------------------------------------------------ finding the thing
    /** Wikipedia's best match: title, opening text, Wikidata id and picture, in one request. */
    static Hit wikipedia(String q) throws Exception {
        String url = "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1"
                + "&generator=search&gsrlimit=1&gsrsearch=" + URLEncoder.encode(q, "UTF-8")
                + "&prop=extracts|pageprops|pageimages&ppprop=wikibase_item&piprop=thumbnail&pithumbsize=330&pilicense=any"
                + "&exintro=1&explaintext=1&exchars=700";
        String body = get(url);
        if (body == null) return null;
        JSONObject query = new JSONObject(body).optJSONObject("query");
        JSONArray pages = query == null ? null : query.optJSONArray("pages");
        if (pages == null || pages.length() == 0) return null;
        JSONObject pg = pages.getJSONObject(0);
        Hit h = new Hit();
        h.title = pg.optString("title", q);
        h.extract = pg.optString("extract", "").replaceAll("\\s*\\([^()]*\\)", "").replaceAll("\\s+", " ").trim();
        JSONObject pp = pg.optJSONObject("pageprops");
        if (pp != null) h.qid = pp.optString("wikibase_item", null);
        JSONObject th = pg.optJSONObject("thumbnail");
        if (th != null) h.thumb = th.optString("source", null);
        return h;
    }

    /** Backup when Wikipedia is unreachable: Wikidata's own search. */
    static String searchQid(String q) throws Exception {
        JSONArray b = sparql("SELECT ?item WHERE { SERVICE wikibase:mwapi { bd:serviceParam wikibase:endpoint \"www.wikidata.org\"; "
                + "wikibase:api \"EntitySearch\"; mwapi:search \"" + q.replace("\\", "").replace("\"", "") + "\"; mwapi:language \"en\". "
                + "?item wikibase:apiOutputItem mwapi:item. ?num wikibase:apiOrdinal true. } } ORDER BY ?num LIMIT 1");
        if (b == null || b.length() == 0) return null;
        String u = val(b.getJSONObject(0), "item");
        return u.substring(u.lastIndexOf('/') + 1);
    }

    /** A film or show by exact title and year ("Oppenheimer", 2023), for the links in a card. */
    static String findWork(String title, int year, String kind) throws Exception {
        String t = title.replace("\\", "").replace("\"", "");
        JSONArray b = sparql("SELECT ?x WHERE { VALUES ?l { \"" + t + "\"@en \"" + t + "\"@mul }"
                + (kind.equals("book") ? " ?x rdfs:label ?l ; wdt:P31 ?t . VALUES ?t { " + BOOKS + " }"
                   : kind.equals("album") ? " ?x rdfs:label ?l ; wdt:P31 ?t . VALUES ?t { " + ALBUMS + " }"
                   : " ?x rdfs:label ?l ; wdt:P31/wdt:P279* wd:" + (kind.startsWith("tv") ? "Q5398426" : "Q11424") + " .")
                + " OPTIONAL { ?x wdt:P577 ?d } OPTIONAL { ?x wdt:P580 ?s }"
                + " FILTER(YEAR(COALESCE(?d, ?s)) = " + year + ") } LIMIT 1");
        if (b == null || b.length() == 0) return null;
        String u = val(b.getJSONObject(0), "x");
        return u.substring(u.lastIndexOf('/') + 1);
    }

    // ------------------------------------------------------------------ the card
    private static final String FACTS = "SELECT (SAMPLE(?d) AS ?desc) (SAMPLE(?b) AS ?birth) (SAMPLE(?dd) AS ?death)"
            + " (SAMPLE(?hv) AS ?h) (SAMPLE(?hu) AS ?hu_) (SAMPLE(?mv) AS ?m) (SAMPLE(?mu) AS ?mu_) (SAMPLE(?lab) AS ?name)"
            + " (SAMPLE(?pl) AS ?place) (GROUP_CONCAT(DISTINCT ?ol; separator=\"|\") AS ?occ)"
            + " (GROUP_CONCAT(DISTINCT ?tl; separator=\"|\") AS ?types) (SAMPLE(?posl) AS ?pos) (SAMPLE(?img) AS ?image)"
            + " (SAMPLE(?lb) AS ?letterboxd) (SAMPLE(?rt) AS ?runtime) (MIN(?pub) AS ?released) (SAMPLE(?st) AS ?started)"
            + " (GROUP_CONCAT(DISTINCT ?dirl; separator=\"|\") AS ?directors) (MAX(?box) AS ?boxoffice)"
            + " (GROUP_CONCAT(DISTINCT ?gl; separator=\"|\") AS ?genres) (SAMPLE(?ns) AS ?seasons)"
            + " (GROUP_CONCAT(DISTINCT ?aul; separator=\"|\") AS ?authors) (GROUP_CONCAT(DISTINCT ?pfl; separator=\"|\") AS ?artists)"
            + " (SAMPLE(?pg) AS ?pages) (SAMPLE(?sel) AS ?series) (SAMPLE(?rll) AS ?label) (MIN(?inc) AS ?formed) WHERE {"
            + " OPTIONAL { wd:QID schema:description ?d FILTER(lang(?d)=\"en\") }"
            + " OPTIONAL { wd:QID wdt:P31 ?t } OPTIONAL { wd:QID wdt:P569 ?b } OPTIONAL { wd:QID wdt:P570 ?dd }"
            + " OPTIONAL { wd:QID p:P2048/psv:P2048 [wikibase:quantityAmount ?hv; wikibase:quantityUnit ?hu] }"
            + " OPTIONAL { wd:QID p:P2067/psv:P2067 [wikibase:quantityAmount ?mv; wikibase:quantityUnit ?mu] }"
            + " OPTIONAL { wd:QID wdt:P19 ?p } OPTIONAL { wd:QID wdt:P106 ?o } OPTIONAL { wd:QID wdt:P413 ?po }"
            + " OPTIONAL { wd:QID wdt:P18 ?img } OPTIONAL { wd:QID wdt:P6127 ?lb } OPTIONAL { wd:QID wdt:P2047 ?rt }"
            + " OPTIONAL { wd:QID wdt:P577 ?pub } OPTIONAL { wd:QID wdt:P580 ?st } OPTIONAL { wd:QID wdt:P57 ?di }"
            + " OPTIONAL { wd:QID wdt:P2142 ?box } OPTIONAL { wd:QID wdt:P136 ?g } OPTIONAL { wd:QID wdt:P2437 ?ns }"
            + " OPTIONAL { wd:QID wdt:P50 ?au } OPTIONAL { wd:QID wdt:P175 ?pf } OPTIONAL { wd:QID wdt:P1104 ?pg }"
            + " OPTIONAL { wd:QID wdt:P179 ?se } OPTIONAL { wd:QID wdt:P264 ?rl } OPTIONAL { wd:QID wdt:P571 ?inc }"
            + " SERVICE wikibase:label { bd:serviceParam wikibase:language \"en,mul\". wd:QID rdfs:label ?lab . ?t rdfs:label ?tl ."
            + " ?p rdfs:label ?pl . ?o rdfs:label ?ol . ?po rdfs:label ?posl . ?di rdfs:label ?dirl . ?g rdfs:label ?gl ."
            + " ?au rdfs:label ?aul . ?pf rdfs:label ?pfl . ?se rdfs:label ?sel . ?rl rdfs:label ?rll . } }";

    /** novel, literary work, book, written work, novel series, novella */
    private static final String BOOKS = "wd:Q7725634 wd:Q8261 wd:Q571 wd:Q47461344 wd:Q1667921 wd:Q149537";
    private static final String ALBUMS = "wd:Q482994 wd:Q208569";

    private static final String WORKS = "SELECT ?k ?x (SAMPLE(?lab) AS ?name) (MIN(?s) AS ?start) (MAX(?e) AS ?end) (MAX(?bo) AS ?box)"
            + " (MAX(?ln) AS ?links) (SAMPLE(?nm) AS ?num) (MAX(?tv) AS ?series) WHERE {"
            + " { BIND(\"team\" AS ?k) wd:QID p:P54 ?st . ?st ps:P54 ?x . OPTIONAL{?st pq:P580 ?s} OPTIONAL{?st pq:P582 ?e} OPTIONAL{?st pq:P1618 ?nm} }"
            + " UNION { ?x ?role wd:QID . VALUES (?role ?k) { (wdt:P161 \"cast\") (wdt:P57 \"dir\") }"
            + "   ?x wdt:P31/wdt:P279* ?root . VALUES ?root { wd:Q11424 wd:Q5398426 wd:Q18011172 }"
            + "   BIND(IF(?root = wd:Q5398426, 1, 0) AS ?tv)"
            + "   OPTIONAL{?x wdt:P577 ?s} OPTIONAL{?x wdt:P580 ?s} OPTIONAL{?x wdt:P2142 ?bo} ?x wikibase:sitelinks ?ln }"
            + " UNION { BIND(\"album\" AS ?k) ?x wdt:P175 wd:QID ; wdt:P31 ?at . VALUES ?at { wd:Q482994 wd:Q208569 }"
            + "   BIND(IF(EXISTS{ ?x wdt:P7937|wdt:P31 wd:Q208569 }, 1, 0) AS ?tv) OPTIONAL{?x wdt:P577 ?s} ?x wikibase:sitelinks ?ln }"
            + " UNION { BIND(\"book\" AS ?k) ?x wdt:P50 wd:QID ; wdt:P31 ?bt . VALUES ?bt { " + BOOKS + " }"
            + "   BIND(IF(?bt = wd:Q1667921, 1, 0) AS ?tv) OPTIONAL{?x wdt:P577 ?s} ?x wikibase:sitelinks ?ln }"
            + " UNION { BIND(\"star\" AS ?k) wd:QID wdt:P161 ?x . ?x wikibase:sitelinks ?ln }"
            + " SERVICE wikibase:label { bd:serviceParam wikibase:language \"en,mul\". ?x rdfs:label ?lab . }"
            + "} GROUP BY ?k ?x";

    private static final class Work {
        String k, name, start = "", end = "", num = "";
        double box;
        int links;
        boolean series;                                     // a tv show; a book series; a studio album
        String kind = "film";
        int year() { return start.length() >= 4 ? Integer.parseInt(start.substring(0, 4)) : 0; }
    }

    /** A person / film / show card, or null if the thing is something else (then the plain summary is used). */
    static Ask.Answer card(Context c, Hit hit) throws Exception {
        JSONArray fb = sparql(FACTS.replace("QID", hit.qid));
        if (fb == null || fb.length() == 0) return null;
        JSONObject f = fb.getJSONObject(0);
        String types = "|" + val(f, "types").toLowerCase(Locale.US) + "|";
        String desc = val(f, "desc");
        boolean person = types.contains("|human|");
        boolean group = types.matches(".*\\|[^|]*(musical group|band|musical duo|girl group|boy band)\\|.*");
        boolean album = !person && types.matches(".*\\|[^|]*album\\|.*");
        boolean book = !person && !album && types.matches(".*\\|(novel|literary work|book|written work|novel series|novella|short story collection)\\|.*");
        boolean show = types.contains("television series") || types.contains("miniseries");
        boolean film = !person && (types.contains("film") || show || desc.toLowerCase(Locale.US).matches(".*\\bfilm\\b.*"));
        if (!person && !group && !album && !book && !film) return null;

        List<Work> works = new ArrayList<Work>();
        JSONArray wb = sparql(WORKS.replace("QID", hit.qid));
        for (int i = 0; wb != null && i < wb.length(); i++) {
            JSONObject o = wb.getJSONObject(i);
            Work w = new Work();
            w.k = val(o, "k");
            w.name = val(o, "name");
            if (w.name.isEmpty() || w.name.matches("Q\\d+")) continue;
            w.start = val(o, "start");
            w.end = val(o, "end");
            w.num = val(o, "num");
            w.box = num(val(o, "box"));
            w.links = (int) num(val(o, "links"));
            w.series = val(o, "series").equals("1");
            if (w.k.equals("book") || w.k.equals("album")) w.kind = w.k;
            works.add(w);
        }
        String name = val(f, "name").isEmpty() ? hit.title : val(f, "name");
        Ask.Answer a = person || group ? person(c, hit, f, name, works, group) : album ? album(f, name)
                : book ? book(f, name) : film(hit, f, name, works, show);
        if (!hit.extract.isEmpty() && !hit.extract.endsWith("may refer to:")) {
            a.lines.add("");
            a.lines.add(sentences(hit.extract, 2, 320));
        }
        // the picture: NHL headshot (set by person()), else Wikipedia's, else Wikidata's
        String img = a.lines.contains("@nhl") ? null : hit.thumb;
        if (a.lines.contains("@nhl")) { a.lines.remove("@nhl"); img = nhlShot; }
        if (img == null && !val(f, "image").isEmpty())
            img = commonsThumb(val(f, "image"));
        if (img != null && picture(c, img)) a.lines.add(0, "@");
        return a;
    }

    private static String nhlShot;

    private static Ask.Answer person(Context c, Hit hit, JSONObject f, String name, List<Work> works, boolean group) {
        String occ = "|" + val(f, "occ").toLowerCase(Locale.US) + "|";
        boolean hockey = occ.contains("ice hockey");
        List<Work> cast = filter(works, "cast"), dir = filter(works, "dir"), albums = filter(works, "album"), books = filter(works, "book"), teams = filter(works, "team");
        int notable = 0;
        for (Work w : cast) if (w.links >= 15) notable++;
        boolean actor = (occ.contains("actor") || occ.contains("actress")) && notable >= 2;
        boolean director = dir.size() >= 2 && (occ.contains("director") || occ.contains("filmmaker"));
        boolean music = albums.size() >= 1 && (group || occ.matches(".*(singer|musician|rapper|songwriter|guitarist|composer|pianist|drummer|disc jockey|record producer).*"));
        boolean writer = books.size() >= 1 && occ.matches(".*\\b(?<!song)(?<!screen)(writer|novelist|author|poet|essayist|playwright|journalist|historian).*");
        boolean athlete = !teams.isEmpty() || occ.contains("player") || occ.contains("athlete");
        // what they're known as comes first: "English musician and actor" → albums, then films
        String d = val(f, "desc").toLowerCase(Locale.US);
        int at = first(d, "actor", "actress", "comedian", "entertainer", "filmmaker", "director");
        int mt = first(d, "musician", "singer", "rapper", "songwriter", "band", "composer", "guitarist", "dj", "producer");
        int wt = first(d, "novelist", "writer", "author", "poet", "essayist", "playwright", "journalist", "historian");
        if (actor && at < 0 && (mt >= 0 && music || wt >= 0 && writer)) actor = false;   // a few cameos
        if (writer && wt < 0 && (actor || director || music)) writer = false;            // a screenplay in print
        boolean artsFirst = (music && mt >= 0 || writer && wt >= 0) && (at < 0 || Math.min(mt < 0 ? 999 : mt, wt < 0 ? 999 : wt) < at);

        String film = actor && director ? "ACTOR · DIRECTOR" : director ? "DIRECTOR" : actor ? "ACTOR" : null;
        String art = music ? "MUSIC" : writer ? "AUTHOR" : null;
        String kind = group ? "BAND" : hockey ? "HOCKEY"
                : film != null && art != null ? (artsFirst ? art + " · " + film.replace(" · DIRECTOR", "") : film + " · " + art)
                : film != null ? film : art != null ? art : athlete ? "ATHLETE" : "PERSON";
        Ask.Answer a = new Ask.Answer(kind, name);
        String sub = val(f, "desc").replaceAll("\\s*\\((born|\\d{4}).*\\)$", "");
        if (!sub.isEmpty()) a.lines.add("~" + sub);

        // age · born
        Calendar born = cal(val(f, "birth")), died = cal(val(f, "death"));
        if (born != null) {
            Calendar until = died != null ? died : Calendar.getInstance();
            int age = until.get(Calendar.YEAR) - born.get(Calendar.YEAR);
            if (until.get(Calendar.DAY_OF_YEAR) < born.get(Calendar.DAY_OF_YEAR)) age--;
            if (died != null) a.lines.add("=DIED|" + died.get(Calendar.YEAR) + " · aged " + age);
            else a.lines.add("=AGE|" + age + " · " + day(born));
        }
        double cm = height(val(f, "h"), val(f, "hu_")), kg = mass(val(f, "m"), val(f, "mu_"));

        // hockey players: the NHL's own numbers
        JSONObject nhl = hockey ? nhl(name.replaceAll("\\s*\\(.*\\)", "")) : null;
        if (nhl != null) {
            if (nhl.optInt("heightInInches", 0) > 0) cm = nhl.optInt("heightInInches") * 2.54;
            if (nhl.optInt("weightInPounds", 0) > 0) kg = nhl.optInt("weightInPounds") * 0.45359237;
            String shot = nhl.optString("headshot", "");
            if (!shot.isEmpty()) { nhlShot = shot; a.lines.add("@nhl"); }
        }
        if (cm > 0) {
            int in = (int) Math.round(cm / 2.54);
            a.lines.add("=HEIGHT|" + in / 12 + "'" + in % 12 + "\" · " + Math.round(cm) + " cm");
        }
        if (kg > 0) a.lines.add("=WEIGHT|" + Math.round(kg / 0.45359237) + " lb · " + Math.round(kg) + " kg");
        if (!val(f, "place").isEmpty()) a.lines.add("=FROM|" + val(f, "place"));
        if (group && !val(f, "formed").isEmpty()) a.lines.add("=FORMED|" + val(f, "formed").substring(0, 4));

        if (nhl != null) nhlRows(a, nhl);
        else if (athlete && !teams.isEmpty()) teamRows(a, teams, val(f, "pos"));

        if (artsFirst) { artRows(a, albums, books, music, writer); filmRows(a, cast, dir, actor, director); }
        else { filmRows(a, cast, dir, actor, director); artRows(a, albums, books, music, writer); }
        return a;
    }

    private static void filmRows(Ask.Answer a, List<Work> cast, List<Work> dir, boolean actor, boolean director) {
        if (actor && !cast.isEmpty()) castRows(a, cast, !director);
        if (director) {
            a.lines.add("#DIRECTED");
            sortNewest(dir);
            int n = 0;
            for (Work w : dir) {
                if (n++ >= 14) { a.lines.add("+ " + (dir.size() - 14) + " more"); break; }
                a.lines.add("=" + yearOrSoon(w) + "|" + title(w) + (w.series ? " (tv)" : "") + (w.box > 0 ? "  " + money(w.box) : ""));
            }
        }
    }

    private static void artRows(Ask.Answer a, List<Work> albums, List<Work> books, boolean music, boolean writer) {
        if (music) {
            List<Work> studio = new ArrayList<Work>();
            for (Work w : albums) if (w.series && !reissue(w.name)) studio.add(w);
            if (studio.isEmpty()) for (Work w : albums) if (w.links >= 10 && !reissue(w.name)) studio.add(w);
            if (studio.isEmpty()) studio = albums;
            shelf(a, studio, "ALBUMS");
        }
        if (writer) {
            List<Work> real = new ArrayList<Work>();
            for (Work w : books) if (w.links >= 2) real.add(w);
            shelf(a, real.isEmpty() ? books : real, "BOOKS");
        }
    }

    /** where the first of these words is in s, or -1 */
    private static int first(String s, String... words) {
        int best = -1;
        for (String w : words) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + w + "\\b").matcher(s);
            if (m.find() && (best < 0 || m.start() < best)) best = m.start();
        }
        return best;
    }

    /** KNOWN FOR · LATEST · NEXT, then the list (newest first; just the best-known 12 when there are lots). */
    private static void shelf(Ask.Answer a, List<Work> all, String heading) {
        boolean under = false;
        for (String l : a.lines) if (l.startsWith("=LATEST|") || l.startsWith("#")) under = true;
        if (under) a.lines.add("#" + heading);
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        List<Work> out = new ArrayList<Work>(), soon = new ArrayList<Work>();
        for (Work w : all) (w.start.length() >= 10 && w.start.substring(0, 10).compareTo(today) > 0 ? soon : out).add(w);
        List<Work> known = new ArrayList<Work>(out);
        Collections.sort(known, new Comparator<Work>() { public int compare(Work x, Work y) { return y.links - x.links; } });
        if (known.size() > 3) {
            StringBuilder k = new StringBuilder();
            for (int i = 0; i < 3; i++) k.append(i > 0 ? " · " : "").append(title(known.get(i)));
            a.lines.add("=KNOWN FOR|" + k);
        }
        List<Work> dated = new ArrayList<Work>();
        for (Work w : out) if (w.year() > 0) dated.add(w);
        sortNewest(dated);
        if (!dated.isEmpty()) a.lines.add("=LATEST|" + title(dated.get(0)) + " · " + dated.get(0).year());
        if (!soon.isEmpty()) {
            sortNewest(soon);
            Work n = soon.get(soon.size() - 1);
            a.lines.add("=NEXT|" + title(n) + " · " + monthYear(n.start));
        }
        List<Work> list = out.size() > 12 ? new ArrayList<Work>(known.subList(0, 12)) : out;
        sortNewest(list);
        if (!under) a.lines.add("#" + heading);
        if (out.size() > 12) a.lines.add("~best known 12 of " + out.size());
        for (Work w : list)
            a.lines.add("=" + (w.year() > 0 ? String.valueOf(w.year()) : "—") + "|" + title(w) + (w.kind.equals("book") && w.series ? " (series)" : ""));
    }

    /** "Red (Taylor's Version)", "… (Deluxe Edition)", "… (Live …)": the same album again. */
    private static boolean reissue(String n) {
        return n.matches("(?i).*(\\(.*(version|edition|deluxe|remaster|live|sessions).*\\)|anniversary|remaster|deluxe|: .*edition).*");
    }

    private static void castRows(Ask.Answer a, List<Work> cast, boolean list) {
        boolean under = false;
        for (String l : a.lines) if (l.startsWith("#")) under = true;   // after albums or books: a heading first
        if (under) a.lines.add("#FILMS + TV");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        List<Work> out = new ArrayList<Work>(), soon = new ArrayList<Work>();
        for (Work w : cast) (w.start.isEmpty() || w.start.substring(0, 10).compareTo(today) > 0 ? soon : out).add(w);
        List<Work> known = new ArrayList<Work>(out);
        Collections.sort(known, new Comparator<Work>() { public int compare(Work x, Work y) { return y.links - x.links; } });
        StringBuilder k = new StringBuilder();
        for (int i = 0; i < known.size() && i < 3; i++) k.append(i > 0 ? " · " : "").append(title(known.get(i)));
        if (k.length() > 0) a.lines.add("=KNOWN FOR|" + k);
        Work big = null;
        for (Work w : out) if (w.box > 0 && (big == null || w.box > big.box)) big = w;
        if (big != null) a.lines.add("=BIGGEST|" + title(big) + " · " + money(big.box));
        sortNewest(out);
        if (!out.isEmpty()) a.lines.add("=LATEST|" + title(out.get(0)) + " · " + out.get(0).year());
        if (!soon.isEmpty()) {
            sortNewest(soon);
            Work n = soon.get(soon.size() - 1);
            a.lines.add("=NEXT|" + title(n) + (n.start.isEmpty() ? " · tba" : " · " + monthYear(n.start)));
        }
        if (!list) return;
        if (!under) a.lines.add("#FILMS + TV");
        int n = 0;
        for (Work w : out) {
            if (w.links < 3) continue;
            if (n++ >= 10) break;
            a.lines.add("=" + w.year() + "|" + title(w) + (w.series ? " (tv)" : ""));
        }
    }

    private static void teamRows(Ask.Answer a, List<Work> teams, String pos) {
        Work now = null;
        List<Work> past = new ArrayList<Work>();
        for (Work w : teams) {
            String l = w.name.toLowerCase(Locale.US);
            if (l.contains("under-") || l.matches(".* (b|c|ii|u\\d+)$") || l.contains("youth")) continue;
            if (w.end.isEmpty() && !l.contains("national")) { if (now == null || w.start.compareTo(now.start) > 0) now = w; }
            else if (!l.contains("national")) past.add(w);
        }
        if (now != null) a.lines.add("=TEAM|" + now.name + (now.num.isEmpty() ? "" : " · #" + now.num));
        if (!pos.isEmpty()) a.lines.add("=POSITION|" + pos);
        if (past.isEmpty()) return;
        sortNewest(past);
        a.lines.add("#BEFORE");
        for (int i = 0; i < past.size() && i < 5; i++) {
            Work w = past.get(i);
            int y1 = w.year(), y2 = w.end.length() >= 4 ? Integer.parseInt(w.end.substring(0, 4)) : 0;
            a.lines.add("=" + (y1 > 0 ? y1 + (y2 > 0 ? "–" + String.valueOf(y2).substring(2) : "") : "") + "|" + w.name);
        }
    }

    // ------------------------------------------------------------------ films + shows
    private static Ask.Answer film(Hit hit, JSONObject f, String name, List<Work> works, boolean show) {
        Ask.Answer a = new Ask.Answer(show ? "TV" : "FILM", name);
        if (!val(f, "desc").isEmpty()) a.lines.add("~" + val(f, "desc"));
        String rel = !val(f, "released").isEmpty() ? val(f, "released") : val(f, "started");
        if (!rel.isEmpty()) a.lines.add("=" + (show ? "STARTED" : "RELEASED") + "|" + day(rel));
        if (!val(f, "directors").isEmpty()) {
            StringBuilder dl = new StringBuilder();
            for (String dn : val(f, "directors").split("\\|")) dl.append(dl.length() > 0 ? " · " : "").append(link(dn, dn));
            a.lines.add("=" + (val(f, "directors").contains("|") ? "DIRECTORS" : "DIRECTOR") + "|" + dl);
        }
        double rt = num(val(f, "runtime"));
        if (rt > 600) rt = Math.round(rt / 60);                  // some films store seconds, not minutes
        if (rt > 0) a.lines.add("=RUNTIME|" + ((int) rt >= 60 ? (int) rt / 60 + "h " : "") + (int) rt % 60 + "m");
        if (!val(f, "seasons").isEmpty()) a.lines.add("=SEASONS|" + (int) num(val(f, "seasons")));
        if (!val(f, "genres").isEmpty()) {
            StringBuilder g = new StringBuilder();
            String[] gs = val(f, "genres").split("\\|");
            for (int i = 0; i < gs.length && i < 2; i++)
                g.append(i > 0 ? " · " : "").append(gs[i].replaceAll(" (film|television series)$", ""));
            a.lines.add("=GENRE|" + g);
        }
        double box = num(val(f, "boxoffice"));
        if (box > 0) a.lines.add("=BOX OFFICE|" + money(box));
        String lb = letterboxd(val(f, "letterboxd"));
        if (lb != null) a.lines.add("=LETTERBOXD|★ " + lb + " / 5");
        List<Work> stars = filter(works, "star");
        Collections.sort(stars, new Comparator<Work>() { public int compare(Work x, Work y) { return y.links - x.links; } });
        if (!stars.isEmpty()) {
            a.lines.add("#STARRING");
            for (int i = 0; i < stars.size() && i < 6; i++) a.lines.add(">" + link(stars.get(i).name, stars.get(i).name));
        }
        return a;
    }

    // ------------------------------------------------------------------ albums + books
    private static Ask.Answer album(JSONObject f, String name) {
        Ask.Answer a = new Ask.Answer("ALBUM", name);
        if (!val(f, "desc").isEmpty()) a.lines.add("~" + val(f, "desc"));
        people(a, val(f, "artists"), "ARTIST", "ARTISTS");
        if (!val(f, "released").isEmpty()) a.lines.add("=RELEASED|" + day(val(f, "released")));
        double rt = num(val(f, "runtime"));
        if (rt > 600) rt = Math.round(rt / 60);
        if (rt > 0) a.lines.add("=LENGTH|" + (int) rt + " min");
        genres(a, f);
        if (!val(f, "label").isEmpty()) a.lines.add("=LABEL|" + val(f, "label"));
        return a;
    }

    private static Ask.Answer book(JSONObject f, String name) {
        boolean series = ("|" + val(f, "types").toLowerCase(Locale.US) + "|").contains("|novel series|");
        Ask.Answer a = new Ask.Answer(series ? "BOOK SERIES" : "BOOK", name);
        if (!val(f, "desc").isEmpty()) a.lines.add("~" + val(f, "desc"));
        people(a, val(f, "authors"), "AUTHOR", "AUTHORS");
        if (!val(f, "released").isEmpty()) a.lines.add("=PUBLISHED|" + day(val(f, "released")));
        if (!val(f, "series").isEmpty()) a.lines.add("=SERIES|" + val(f, "series"));
        if (num(val(f, "pages")) > 0) a.lines.add("=PAGES|" + (int) num(val(f, "pages")));
        genres(a, f);
        return a;
    }

    /** "=AUTHOR|{Stephen King}": each name a link. */
    private static void people(Ask.Answer a, String names, String one, String many) {
        if (names.isEmpty()) return;
        StringBuilder l = new StringBuilder();
        for (String n : names.split("\\|")) l.append(l.length() > 0 ? " · " : "").append(link(n, n));
        a.lines.add("=" + (names.contains("|") ? many : one) + "|" + l);
    }

    private static void genres(Ask.Answer a, JSONObject f) {
        if (val(f, "genres").isEmpty()) return;
        StringBuilder g = new StringBuilder();
        String[] gs = val(f, "genres").split("\\|");
        for (int i = 0; i < gs.length && i < 2; i++) g.append(i > 0 ? " · " : "").append(gs[i]);
        a.lines.add("=GENRE|" + g);
    }

    /** "4.24" from the film's Letterboxd page, or null. */
    private static String letterboxd(String slug) {
        if (slug.isEmpty()) return null;
        try {
            String html = get("https://letterboxd.com/film/" + slug + "/");
            if (html == null) return null;
            Matcher m = Pattern.compile("twitter:data2\" content=\"([0-9.]+) out of 5").matcher(html);
            return m.find() ? m.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ NHL
    private static JSONObject nhl(String name) {
        try {
            String body = get("https://search.d3.nhle.com/api/v1/search/player?culture=en-us&limit=20&q="
                    + URLEncoder.encode(name, "UTF-8"));
            if (body == null) return null;
            JSONArray arr = new JSONArray(body);
            JSONObject best = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.getJSONObject(i);
                if (!p.optString("name").equalsIgnoreCase(name)) continue;
                if (best == null || (p.optBoolean("active") && !best.optBoolean("active"))) best = p;
            }
            if (best == null) return null;
            String land = get("https://api-web.nhle.com/v1/player/" + best.optString("playerId") + "/landing");
            return land == null ? null : new JSONObject(land);
        } catch (Exception e) {
            return null;
        }
    }

    private static void nhlRows(Ask.Answer a, JSONObject p) {
        boolean goalie = "G".equals(p.optString("position"));
        if (p.optBoolean("isActive", true) && !p.optString("currentTeamAbbrev").isEmpty())
            a.lines.add("=TEAM|" + p.optString("currentTeamAbbrev") + (p.has("sweaterNumber") ? " · #" + p.optInt("sweaterNumber") : "")
                    + " · " + p.optString("position"));
        JSONObject dr = p.optJSONObject("draftDetails");
        if (dr != null) a.lines.add("=DRAFT|" + dr.optInt("year") + " · #" + dr.optInt("overallPick") + " overall · " + dr.optString("teamAbbrev"));
        JSONObject fs = p.optJSONObject("featuredStats");
        JSONObject rs = fs == null ? null : fs.optJSONObject("regularSeason");
        if (rs != null) {
            String season = String.valueOf(fs.optInt("season"));
            JSONObject sub = rs.optJSONObject("subSeason"), car = rs.optJSONObject("career");
            if (sub != null) a.lines.add("=" + (season.length() == 8 ? season.substring(0, 4) + "–" + season.substring(6) : "SEASON")
                    + "|" + statLine(sub, goalie));
            if (car != null) a.lines.add("=CAREER|" + statLine(car, goalie));
        }
        JSONArray aw = p.optJSONArray("awards");
        if (aw != null && aw.length() > 0) {
            StringBuilder t = new StringBuilder();
            for (int i = 0; i < aw.length(); i++) {
                JSONObject o = aw.optJSONObject(i);
                JSONObject tr = o == null ? null : o.optJSONObject("trophy");
                JSONArray ss = o == null ? null : o.optJSONArray("seasons");
                if (tr == null) continue;
                String nm = tr.optString("default").replaceAll(" (Memorial )?(Trophy|Award)$", "");
                t.append(t.length() > 0 ? " · " : "").append(ss != null && ss.length() > 1 ? ss.length() + "× " : "").append(nm);
            }
            if (t.length() > 0) { a.lines.add("#TROPHIES"); a.lines.add(t.toString()); }
        }
    }

    private static String statLine(JSONObject s, boolean goalie) {
        if (goalie) return s.optInt("gamesPlayed") + " gp · " + s.optInt("wins") + "-" + s.optInt("losses") + "-" + s.optInt("otLosses")
                + " · " + String.format(Locale.US, "%.3f", s.optDouble("savePctg", 0)).replaceFirst("^0", "")
                + " · " + String.format(Locale.US, "%.2f", s.optDouble("goalsAgainstAvg", 0));
        int pm = s.optInt("plusMinus");
        return s.optInt("gamesPlayed") + " gp · " + s.optInt("goals") + "g " + s.optInt("assists") + "a · "
                + s.optInt("points") + " pts · " + (pm > 0 ? "+" : "") + pm;
    }

    // ------------------------------------------------------------------ the picture
    /** Download, then print it like a receipt: grey, contrast-stretched, Floyd-Steinberg dithered to ink + paper. */
    private static boolean picture(Context c, String url) {
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            con.setRequestProperty("User-Agent", UA);
            if (con.getResponseCode() != 200) return false;
            InputStream in = con.getInputStream();
            Bitmap src = BitmapFactory.decodeStream(in);
            in.close();
            if (src == null) return false;
            int w = 120, h = Math.min(170, Math.max(40, Math.round(src.getHeight() * (w / (float) src.getWidth()))));
            Bitmap s = Bitmap.createScaledBitmap(src, w, h, true);
            int[] px = new int[w * h];
            s.getPixels(px, 0, w, 0, 0, w, h);
            float[] g = new float[w * h];
            float lo = 255, hi = 0;
            for (int i = 0; i < px.length; i++) {
                int p = px[i], al = Color.alpha(p);
                float l = 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p);
                l = (l * al + 255 * (255 - al)) / 255f;            // transparent (NHL headshots) = paper
                g[i] = l;
                if (al > 0) { lo = Math.min(lo, l); hi = Math.max(hi, l); }
            }
            float span = Math.max(40, hi - lo);
            for (int i = 0; i < g.length; i++) g[i] = Math.max(0, Math.min(255, (g[i] - lo) * 255 / span));
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                float old = g[i], nw = old < 128 ? 0 : 255, e = old - nw;
                px[i] = nw == 0 ? 0xFF111111 : 0xFFFFFFFF;
                if (x + 1 < w) g[i + 1] += e * 7 / 16;
                if (y + 1 < h) {
                    if (x > 0) g[i + w - 1] += e * 3 / 16;
                    g[i + w] += e * 5 / 16;
                    if (x + 1 < w) g[i + w + 1] += e / 16;
                }
            }
            Bitmap out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            FileOutputStream fo = new FileOutputStream(new File(c.getFilesDir(), "ask.png"));
            out.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Special:FilePath/Some%20Name.jpg -> upload.wikimedia.org/.../320px-Some_Name.jpg (no redirect hop). */
    private static String commonsThumb(String filePath) {
        try {
            String name = java.net.URLDecoder.decode(filePath.substring(filePath.lastIndexOf('/') + 1), "UTF-8").replace(' ', '_');
            byte[] md = java.security.MessageDigest.getInstance("MD5").digest(name.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (byte x : md) hex.append(String.format("%02x", x));
            String enc = URLEncoder.encode(name, "UTF-8").replace("+", "%20");
            String thumb = "330px-" + enc + (name.toLowerCase(Locale.US).endsWith(".svg") ? ".png" : "");
            return "https://upload.wikimedia.org/wikipedia/commons/thumb/" + hex.charAt(0) + "/" + hex.substring(0, 2) + "/" + enc + "/" + thumb;
        } catch (Exception e) {
            return null;
        }
    }

    /** "{shown|search}": a name the launcher lets you select to look it up. */
    private static String link(String shown, String search) {
        String s = shown.replace("{", "(").replace("}", ")").replace("|", "/");
        String q = search.replace("{", "(").replace("}", ")").replace("|", "/");
        return "{" + s + (q.equals(s) ? "" : "|" + q) + "}";
    }

    /** A film or show as a link that searches "Title 2023 film" (so it finds the right one). */
    private static String title(Work w) {
        String what = w.kind.equals("film") ? (w.series ? "tv series" : "film") : w.kind;
        return link(w.name, w.name + (w.year() > 0 ? " " + w.year() : "") + " " + what);
    }

    // ------------------------------------------------------------------ helpers
    static JSONArray sparql(String q) throws Exception {
        String body = get("https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(q, "UTF-8"));
        if (body == null) return null;
        return new JSONObject(body).getJSONObject("results").getJSONArray("bindings");
    }

    private static String val(JSONObject row, String k) {
        JSONObject o = row.optJSONObject(k);
        return o == null ? "" : o.optString("value", "");
    }

    private static double num(String s) {
        try { return s.isEmpty() ? 0 : Double.parseDouble(s); } catch (Exception e) { return 0; }
    }

    private static List<Work> filter(List<Work> all, String k) {
        List<Work> out = new ArrayList<Work>();
        Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>();
        for (Work w : all) if (w.k.equals(k) && seen.put(w.name, true) == null) out.add(w);
        return out;
    }

    private static void sortNewest(List<Work> l) {
        Collections.sort(l, new Comparator<Work>() { public int compare(Work x, Work y) { return y.start.compareTo(x.start); } });
    }

    private static String yearOrSoon(Work w) {
        return w.year() > 0 ? String.valueOf(w.year()) : "soon";
    }

    private static Calendar cal(String iso) {
        if (iso.length() < 10) return null;
        try {
            Calendar c = Calendar.getInstance();
            c.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso.substring(0, 10)));
            return c;
        } catch (Exception e) {
            return null;
        }
    }

    /** "12 nov 1980", or just "1980" when Wikidata only knows the year. */
    private static String day(Calendar c) {
        return new SimpleDateFormat("d MMM yyyy", Locale.US).format(c.getTime()).toLowerCase(Locale.US);
    }

    private static String day(String iso) {
        if (iso.length() >= 10 && iso.substring(4, 10).equals("-01-01")) return iso.substring(0, 4);
        Calendar c = cal(iso);
        return c == null ? iso : day(c);
    }

    private static String monthYear(String iso) {
        if (iso.length() >= 10 && iso.substring(4, 10).equals("-01-01")) return iso.substring(0, 4);
        Calendar c = cal(iso);
        return c == null ? iso : new SimpleDateFormat("MMM yyyy", Locale.US).format(c.getTime()).toLowerCase(Locale.US);
    }

    private static double height(String v, String unit) {
        double x = num(v);
        if (x <= 0) return 0;
        if (unit.endsWith("/Q11573")) return x * 100;          // metre
        if (unit.endsWith("/Q218593")) return x * 2.54;        // inch
        if (unit.endsWith("/Q3710")) return x * 30.48;         // foot
        return unit.endsWith("/Q174728") ? x : 0;              // centimetre
    }

    private static double mass(String v, String unit) {
        double x = num(v);
        if (x <= 0) return 0;
        if (unit.endsWith("/Q100995")) return x * 0.45359237;  // pound
        return unit.endsWith("/Q11570") ? x : 0;               // kilogram
    }

    static String money(double v) {
        if (v >= 1e9) return String.format(Locale.US, "$%.2fB", v / 1e9);
        if (v >= 1e6) return String.format(Locale.US, v >= 1e8 ? "$%.0fM" : "$%.1fM", v / 1e6);
        return String.format(Locale.US, "$%,.0f", v);
    }

    static String sentences(String s, int n, int max) {
        int end = 0;
        for (int i = 0; i < n; i++) {
            int dot = s.indexOf(". ", end);
            if (dot < 0) { end = s.length(); break; }
            end = dot + 1;
        }
        String out = s.substring(0, Math.max(1, Math.min(end, s.length()))).trim();
        return out.length() > max ? out.substring(0, max).replaceAll("\\s+\\S*$", "") + "…" : out;
    }

    static String get(String url) throws Exception {
        for (int hop = 0; hop < 4; hop++) {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(20000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", UA);
            con.setRequestProperty("Accept", "application/json, text/html");
            int code = con.getResponseCode();
            if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                url = new URL(new URL(url), con.getHeaderField("Location")).toString();
                continue;
            }
            if (code != 200) return null;
            InputStream in = con.getInputStream();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            in.close();
            return bos.toString("UTF-8");
        }
        return null;
    }
}
