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
    /**
     * Wikipedia's best match: title, opening text, Wikidata id and picture. The search is full-text, so a typo
     * ("tokyo grandfathers") can land on some popular page that happens to contain the words. So: prefer a
     * result whose title looks like what was typed, else Wikipedia's "did you mean", else its first result.
     */
    static Hit wikipedia(String q) throws Exception {
        List<String> titles = new ArrayList<String>();
        bestTitles(q, true, titles);
        for (int i = 0; i < titles.size() && i < 3; i++) {
            Hit h = page(titles.get(i));
            if (h != null) return h;                              // null: a "may refer to" page, try the next
        }
        return null;
    }

    private static Hit page(String title) throws Exception {
        String url = "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1"
                + "&titles=" + URLEncoder.encode(title, "UTF-8")
                + "&prop=extracts|pageprops|pageimages&ppprop=wikibase_item|disambiguation&piprop=thumbnail&pithumbsize=330&pilicense=any"
                + "&exintro=1&explaintext=1";
        String body = get(url);
        if (body == null) return null;
        JSONObject query = new JSONObject(body).optJSONObject("query");
        JSONArray pages = query == null ? null : query.optJSONArray("pages");
        if (pages == null || pages.length() == 0) return null;
        JSONObject pg = pages.getJSONObject(0);
        if (pg.optBoolean("missing", false)) return null;
        Hit h = new Hit();
        h.title = pg.optString("title", title);
        h.extract = pg.optString("extract", "").replaceAll("\\s*\\([^()]*\\)", "").replaceAll("\\s+", " ").trim();
        if (h.extract.length() > 2000) h.extract = sentences(h.extract, 99, 2000);
        JSONObject pp = pg.optJSONObject("pageprops");
        if (pp != null && pp.has("disambiguation")) return null;
        if (pp != null) h.qid = pp.optString("wikibase_item", null);
        JSONObject th = pg.optJSONObject("thumbnail");
        if (th != null) h.thumb = th.optString("source", null);
        return h;
    }

    /** Search results, the ones whose title looks like what was typed first; else "did you mean"'s; else as given. */
    private static void bestTitles(final String q, boolean retry, List<String> out) throws Exception {
        String body = get("https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&list=search"
                + "&srlimit=6&srprop=&srinfo=suggestion&srsearch=" + URLEncoder.encode(q, "UTF-8"));
        if (body == null) return;
        JSONObject query = new JSONObject(body).optJSONObject("query");
        if (query == null) return;
        JSONArray res = query.optJSONArray("search");
        String suggestion = query.optJSONObject("searchinfo") == null ? "" : query.optJSONObject("searchinfo").optString("suggestion", "");
        // good: every word typed is (nearly) in the title; partial: at least half are
        List<String> good = new ArrayList<String>(), partial = new ArrayList<String>(), rest = new ArrayList<String>();
        for (int i = 0; res != null && i < res.length(); i++) {
            String t = res.getJSONObject(i).optString("title");
            (matches(q, t) == 1 ? good : looksLike(q, t) ? partial : rest).add(t);
        }
        if (good.isEmpty() && retry) {
            // a typo: Wikipedia's "did you mean", else titles that start the same way ("tokyo g…" → Tokyo Godfathers)
            if (!suggestion.isEmpty() && !suggestion.equalsIgnoreCase(q)) {
                List<String> again = new ArrayList<String>();
                bestTitles(suggestion, false, again);
                if (!again.isEmpty() && matches(q, again.get(0)) == 1) { out.addAll(again); return; }
            }
            String[] w = q.trim().split("\\s+");
            String last = w[w.length - 1];
            String stem = w.length > 1 ? q.trim().substring(0, q.trim().length() - last.length()) + last.charAt(0)
                    : last.substring(0, Math.max(3, (last.length() + 1) / 2));
            for (String prefix : new String[]{q, stem}) {
                for (String t : opensearch(prefix)) if (matches(q, t) == 1 && !good.contains(t)) good.add(t);
                if (!good.isEmpty()) break;
            }
        }
        Collections.sort(good, new Comparator<String>() {          // "The Bear (TV series)" over "Bear"
            public int compare(String x, String y) { return Double.compare(fit(q, y), fit(q, x)); }
        });
        Collections.sort(partial, new Comparator<String>() {
            public int compare(String x, String y) { return Double.compare(fit(q, y), fit(q, x)); }
        });
        out.addAll(good);
        out.addAll(partial);
        out.addAll(rest);
    }

    /** Titles starting with what's typed, most-read first (Wikipedia's own search-box suggestions). */
    private static List<String> opensearch(String prefix) throws Exception {
        List<String> out = new ArrayList<String>();
        String body = get("https://en.wikipedia.org/w/api.php?action=opensearch&format=json&namespace=0&limit=40&search="
                + URLEncoder.encode(prefix, "UTF-8"));
        if (body == null) return out;
        JSONArray t = new JSONArray(body).optJSONArray(1);
        for (int i = 0; t != null && i < t.length(); i++) out.add(t.optString(i));
        return out;
    }

    /** How well a title fits: words typed that are in it, less a little for each extra word; episodes and lists last. */
    private static double fit(String q, String title) {
        String base = title.replaceAll("\\s*\\(.*\\)$", "");
        String[] tw = words(base), qw = words(q);
        int hit = 0;
        for (String w : qw) for (String t : tw) if (t.equals(w) || close(w, t)) { hit++; break; }
        double score = hit - 0.25 * Math.max(0, tw.length - hit);
        String tl = title.toLowerCase(Locale.US);
        if (tl.contains("episode)") || tl.contains("song)") || tl.startsWith("list of") || tl.contains("disambiguation")) score -= 1;
        return score;
    }

    private static final java.util.Set<String> FILLER = new java.util.HashSet<String>(java.util.Arrays.asList(
            "the", "a", "an", "of", "and", "in", "on", "movie", "film", "show", "tv", "series", "book", "novel", "album",
            "band", "who", "what", "is", "was", "city", "town", "actor", "singer", "player"));

    /** At least half the words typed are (nearly) in the title. */
    static boolean looksLike(String q, String title) {
        return matches(q, title) >= 0.5;
    }

    /** The share of the words typed (leaving out filler like "the", "movie") that are (nearly) in the title. */
    static double matches(String q, String title) {
        String[] tw = words(title);
        int want = 0, got = 0;
        for (String w : words(q)) {
            if (FILLER.contains(w) || w.matches("\\d{4}")) continue;
            want++;
            for (String t : tw) if (t.equals(w) || close(w, t)) { got++; break; }
        }
        return want == 0 ? 0 : got / (double) want;
    }

    private static String[] words(String s) {
        return java.text.Normalizer.normalize(s.toLowerCase(Locale.US), java.text.Normalizer.Form.NFD)
                .replaceAll("[^a-z0-9 ]", " ").trim().split("\\s+");
    }

    /** "grandfathers" ~ "godfathers", "mcdavd" ~ "mcdavid": an edit distance of up to a third of the word. */
    private static boolean close(String a, String b) {
        if (a.length() < 4 || Math.abs(a.length() - b.length()) > a.length() / 3) return false;
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1], prev[j]) + 1, prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()] * 3 <= Math.max(a.length(), b.length());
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
                   : kind.startsWith("tv") ? " ?x rdfs:label ?l ; wdt:P31/wdt:P279* ?t . VALUES ?t { wd:Q5398426 wd:Q526877 }"
                   : " ?x rdfs:label ?l ; wdt:P31/wdt:P279* wd:Q11424 .")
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
            + " (SAMPLE(?pg) AS ?pages) (SAMPLE(?sel) AS ?series) (SAMPLE(?rll) AS ?label) (MIN(?inc) AS ?formed)"
            + " (SAMPLE(?ep) AS ?episodes) (MAX(?en) AS ?ended) (GROUP_CONCAT(DISTINCT ?nwl; separator=\"|\") AS ?network)"
            + " (GROUP_CONCAT(DISTINCT ?crl; separator=\"|\") AS ?creators) (SAMPLE(?im) AS ?imdb) (SAMPLE(?co) AS ?coord) WHERE {"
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
            + " OPTIONAL { wd:QID wdt:P1113 ?ep } OPTIONAL { wd:QID wdt:P582 ?en } OPTIONAL { wd:QID wdt:P449 ?nw }"
            + " OPTIONAL { wd:QID wdt:P170 ?cr } OPTIONAL { wd:QID wdt:P345 ?im } OPTIONAL { wd:QID wdt:P625 ?co }"
            + " SERVICE wikibase:label { bd:serviceParam wikibase:language \"en,mul\". wd:QID rdfs:label ?lab . ?t rdfs:label ?tl ."
            + " ?p rdfs:label ?pl . ?o rdfs:label ?ol . ?po rdfs:label ?posl . ?di rdfs:label ?dirl . ?g rdfs:label ?gl ."
            + " ?au rdfs:label ?aul . ?pf rdfs:label ?pfl . ?se rdfs:label ?sel . ?rl rdfs:label ?rll . ?nw rdfs:label ?nwl . ?cr rdfs:label ?crl . } }";

    /** novel, literary work, book, written work, novel series, novella */
    private static final String BOOKS = "wd:Q7725634 wd:Q8261 wd:Q571 wd:Q47461344 wd:Q1667921 wd:Q149537";
    private static final String ALBUMS = "wd:Q482994 wd:Q208569";

    private static final String WORKS = "SELECT ?k ?x (SAMPLE(?lab) AS ?name) (MIN(?s) AS ?start) (MAX(?e) AS ?end) (MAX(?bo) AS ?box)"
            + " (MAX(?ln) AS ?links) (SAMPLE(?nm) AS ?num) (MAX(?tv) AS ?series) WHERE {"
            + " { BIND(\"team\" AS ?k) wd:QID p:P54 ?st . ?st ps:P54 ?x . OPTIONAL{?st pq:P580 ?s} OPTIONAL{?st pq:P582 ?e} OPTIONAL{?st pq:P1618 ?nm} }"
            + " UNION { ?x ?role wd:QID . VALUES (?role ?k) { (wdt:P161 \"cast\") (wdt:P57 \"dir\") }"
            + "   ?x wdt:P31/wdt:P279* ?root . VALUES ?root { wd:Q11424 wd:Q5398426 wd:Q18011172 wd:Q526877 }"
            + "   BIND(IF(?root IN (wd:Q5398426, wd:Q526877), 1, 0) AS ?tv)"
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
        boolean show = types.matches(".*\\|[^|]*(television series|miniseries|web series|television program|sitcom|anime|animated series|soap opera|docuseries|reality television)[^|]*\\|.*");
        boolean film = !person && (types.contains("film") || show || desc.toLowerCase(Locale.US).matches(".*\\bfilm\\b.*"));
        boolean place = !person && !group && !album && !book && !film && !val(f, "coord").isEmpty();
        if (!person && !group && !album && !book && !film && !place) return null;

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
                : book ? book(f, name) : place ? place(hit.qid, f, name) : film(hit, f, name, works, show);
        if (!hit.extract.isEmpty() && !hit.extract.endsWith("may refer to:")) {
            a.lines.add("");
            prose(a.lines, hit.extract, 2, 320);
        }
        if (book) {                                               // the story, what critics said, and readers' stars
            try { sections(a, hit.title); } catch (Exception ignored) {}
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
            int um = until.get(Calendar.MONTH), bm = born.get(Calendar.MONTH);   // month and day: a leap year shifts the day of the year
            if (um < bm || (um == bm && until.get(Calendar.DAY_OF_MONTH) < born.get(Calendar.DAY_OF_MONTH))) age--;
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
        if (show) tvRows(a, f);                                  // status, seasons, episodes, creators
        if (!rel.isEmpty()) a.lines.add(show ? 1 + (a.lines.get(0).startsWith("~") ? 1 : 0) : a.lines.size(),
                "=" + (show ? "STARTED" : "RELEASED") + "|" + day(rel));
        if (!show && !val(f, "directors").isEmpty()) {
            StringBuilder dl = new StringBuilder();
            for (String dn : val(f, "directors").split("\\|")) dl.append(dl.length() > 0 ? " · " : "").append(link(dn, dn));
            a.lines.add("=" + (val(f, "directors").contains("|") ? "DIRECTORS" : "DIRECTOR") + "|" + dl);
        }
        double rt = num(val(f, "runtime"));
        if (rt > 600) rt = Math.round(rt / 60);                  // some films store seconds, not minutes
        if (show && tvRuntime > 0) rt = tvRuntime;
        if (show && tvRating != null) a.lines.add(tvRating);
        if (rt > 0) a.lines.add("=RUNTIME|" + ((int) rt >= 60 ? (int) rt / 60 + "h " : "") + (int) rt % 60 + "m");

        if (!val(f, "genres").isEmpty()) {
            StringBuilder g = new StringBuilder();
            String[] gs = val(f, "genres").split("\\|");
            for (int i = 0; i < gs.length && i < 2; i++)
                g.append(i > 0 ? " · " : "").append(gs[i].replaceAll(" (film|television series)$", ""));
            a.lines.add("=GENRE|" + g);
        }
        double box = num(val(f, "boxoffice"));
        if (box > 0) a.lines.add("=BOX OFFICE|" + money(box));
        String lbPage = show ? null : letterboxdPage(val(f, "letterboxd"));
        String lb = letterboxdRating(lbPage);
        if (lb != null) a.lines.add("=LETTERBOXD|★ " + lb + " / 5");
        List<Work> stars = filter(works, "star");
        Collections.sort(stars, new Comparator<Work>() { public int compare(Work x, Work y) { return y.links - x.links; } });
        if (!stars.isEmpty()) {
            a.lines.add("#STARRING");
            for (int i = 0; i < stars.size() && i < 6; i++) a.lines.add(">" + link(stars.get(i).name, stars.get(i).name));
        }
        letterboxdReviews(lbPage, a);
        return a;
    }

    // ------------------------------------------------------------------ tv
    private static int tvRuntime;
    private static String tvRating;

    /** Network, seasons · episodes, creators, and from TVmaze: running or ended, the next / last episode, rating. */
    private static void tvRows(Ask.Answer a, JSONObject f) {
        tvRuntime = 0;
        tvRating = null;
        JSONObject tv = null;
        try {
            String id = val(f, "imdb");
            String body = id.startsWith("tt") ? get("https://api.tvmaze.com/lookup/shows?imdb=" + id) : null;
            if (body == null) body = get("https://api.tvmaze.com/singlesearch/shows?q=" + URLEncoder.encode(val(f, "name"), "UTF-8"));
            if (body != null) {
                int sid = new JSONObject(body).optInt("id", 0);
                if (sid > 0) {
                    String full = get("https://api.tvmaze.com/shows/" + sid + "?embed[]=nextepisode&embed[]=previousepisode&embed[]=seasons");
                    if (full != null) tv = new JSONObject(full);
                }
            }
        } catch (Exception ignored) {}

        String net = "";
        if (tv != null) {
            JSONObject n = tv.optJSONObject("network");
            if (n == null) n = tv.optJSONObject("webChannel");
            if (n != null) net = n.optString("name", "");
        }
        if (net.isEmpty() && !val(f, "network").isEmpty()) net = val(f, "network").split("\\|")[0];
        String status = tv != null ? tv.optString("status", "") : "";
        String ended = !val(f, "ended").isEmpty() ? val(f, "ended").substring(0, 4)
                : tv != null && !tv.optString("ended", "").isEmpty() && !"null".equals(tv.optString("ended")) ? tv.optString("ended").substring(0, 4) : "";
        String state = status.equalsIgnoreCase("Running") ? "running" : status.equalsIgnoreCase("To Be Determined") ? "between seasons"
                : status.equalsIgnoreCase("In Development") ? "in development" : !ended.isEmpty() ? "ended " + ended : status.toLowerCase(Locale.US);
        if (!state.isEmpty() || !net.isEmpty())
            a.lines.add("=STATUS|" + state + (!state.isEmpty() && !net.isEmpty() ? " · " : "") + net.toLowerCase(Locale.US));

        int seasons = (int) num(val(f, "seasons")), eps = (int) num(val(f, "episodes"));
        JSONObject emb = tv == null ? null : tv.optJSONObject("_embedded");
        if (emb != null && emb.optJSONArray("seasons") != null) {
            JSONArray ss = emb.optJSONArray("seasons");
            int aired = 0, count = 0;
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            for (int i = 0; i < ss.length(); i++) {
                JSONObject se = ss.optJSONObject(i);
                String pd = se.optString("premiereDate", "");
                if (!pd.isEmpty() && !"null".equals(pd) && pd.compareTo(today) <= 0) { aired++; count += se.optInt("episodeOrder", 0); }
            }
            if (aired > 0) { seasons = aired; if (count > 0) eps = count; }
        }
        if (seasons > 0) a.lines.add("=SEASONS|" + seasons + (eps > 0 ? " · " + eps + " eps" : ""));
        if (!val(f, "creators").isEmpty()) {
            StringBuilder cl = new StringBuilder();
            String[] cs = val(f, "creators").split("\\|");
            for (int i = 0; i < cs.length && i < 3; i++) cl.append(i > 0 ? " · " : "").append(link(cs[i], cs[i]));
            a.lines.add("=" + (cs.length > 1 ? "CREATORS" : "CREATOR") + "|" + cl);
        }
        if (emb != null) {
            JSONObject nx = emb.optJSONObject("nextepisode"), pv = emb.optJSONObject("previousepisode");
            if (nx != null) a.lines.add("=NEXT EP|" + episode(nx) + " · " + airDay(nx));
            if (pv != null) a.lines.add("=LAST EP|" + episode(pv) + " · " + airDay(pv));
        }
        if (tv != null) {
            JSONObject r = tv.optJSONObject("rating");
            if (r != null && r.optDouble("average", 0) > 0) tvRating = "=RATING|★ " + r.optDouble("average") + " / 10";
            tvRuntime = tv.optInt("averageRuntime", 0);
        }
    }

    private static String episode(JSONObject e) {
        return "s" + e.optInt("season") + "e" + e.optInt("number");
    }

    /** "fri 9 jan" (this year or next), else "21 mar 2025". */
    private static String airDay(JSONObject e) {
        String stamp = e.optString("airstamp", ""), d = e.optString("airdate", "");
        try {
            Date when = stamp.length() >= 19
                    ? new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(stamp)
                    : new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d);
            long days = (when.getTime() - System.currentTimeMillis()) / 86400000L;
            if (days >= -1 && days < 300)
                return new SimpleDateFormat("EEE d MMM", Locale.US).format(when).toLowerCase(Locale.US);
            return new SimpleDateFormat("d MMM yyyy", Locale.US).format(when).toLowerCase(Locale.US);
        } catch (Exception x) {
            return d;
        }
    }

    // ------------------------------------------------------------------ places
    private static final String PLACE = "SELECT (SAMPLE(?cl) AS ?country) (SAMPLE(?inl) AS ?in) (SAMPLE(?capl) AS ?capital)"
            + " (SAMPLE(?ar) AS ?area) (SAMPLE(?el) AS ?elev) (SAMPLE(?cul) AS ?currency) (SAMPLE(?c) AS ?cq) WHERE {"
            + " OPTIONAL { wd:QID wdt:P17 ?c } OPTIONAL { wd:QID wdt:P131 ?inn } OPTIONAL { wd:QID wdt:P36 ?cap }"
            + " OPTIONAL { wd:QID p:P2046/psv:P2046 [wikibase:quantityAmount ?ar; wikibase:quantityUnit wd:Q712226] }"
            + " OPTIONAL { wd:QID wdt:P2044 ?el } OPTIONAL { wd:QID wdt:P38 ?cu }"
            + " SERVICE wikibase:label { bd:serviceParam wikibase:language \"en,mul\". ?c rdfs:label ?cl . ?inn rdfs:label ?inl ."
            + " ?cap rdfs:label ?capl . ?cu rdfs:label ?cul . } }";
    private static final String POP = "SELECT ?pop ?pt WHERE { wd:QID p:P1082 ?s . ?s ps:P1082 ?pop ; wikibase:rank ?r ."
            + " FILTER(?r != wikibase:DeprecatedRank) OPTIONAL { ?s pq:P585 ?pt } } ORDER BY DESC(?pt) LIMIT 1";

    private static Ask.Answer place(String qid, JSONObject f, String name) throws Exception {
        Ask.Answer a = new Ask.Answer("PLACE", name);
        if (!val(f, "desc").isEmpty()) a.lines.add("~" + val(f, "desc"));
        JSONArray pb = sparql(POP.replace("QID", qid));
        if (pb != null && pb.length() > 0) {
            double pop = num(val(pb.getJSONObject(0), "pop"));
            String pt = val(pb.getJSONObject(0), "pt");
            if (pop > 0) a.lines.add("=POPULATION|" + people(pop) + (pt.length() >= 4 ? " · " + pt.substring(0, 4) : ""));
        }
        JSONArray ib = sparql(PLACE.replace("QID", qid));
        JSONObject p = ib != null && ib.length() > 0 ? ib.getJSONObject(0) : new JSONObject();
        String country = val(p, "country"), in = val(p, "in");
        boolean isCountry = val(p, "cq").endsWith("/" + qid);
        if (!in.isEmpty() && !in.equals(country) && !isCountry) a.lines.add("=IN|" + link(in, in));
        if (!country.isEmpty() && !isCountry) a.lines.add("=COUNTRY|" + link(country, country));
        if (!val(p, "capital").isEmpty()) a.lines.add("=CAPITAL|" + link(val(p, "capital"), val(p, "capital")));
        double area = num(val(p, "area"));
        if (area > 0) a.lines.add("=AREA|" + (area >= 100 ? String.format(Locale.US, "%,.0f", area) : String.format(Locale.US, "%.1f", area)) + " km²");
        double el = num(val(p, "elev"));
        if (el != 0 && !isCountry) a.lines.add("=ELEVATION|" + String.format(Locale.US, "%,.0f m · %,.0f ft", el, el * 3.28084));
        if (!val(p, "currency").isEmpty() && isCountry) a.lines.add("=CURRENCY|" + val(p, "currency"));
        // right now there: the time and the weather
        Matcher m = Pattern.compile("Point\\(([-0-9.]+) ([-0-9.]+)\\)").matcher(val(f, "coord"));
        if (m.find()) {
            try {
                String body = get("https://api.open-meteo.com/v1/forecast?latitude=" + m.group(2) + "&longitude=" + m.group(1)
                        + "&current=temperature_2m,weather_code&timezone=auto");
                JSONObject cur = body == null ? null : new JSONObject(body).optJSONObject("current");
                if (cur != null) {
                    String t = cur.optString("time", "");
                    String clock = "";
                    if (t.length() >= 16) {
                        int h = Integer.parseInt(t.substring(11, 13));
                        clock = (h % 12 == 0 ? 12 : h % 12) + ":" + t.substring(14, 16) + (h < 12 ? " am" : " pm");
                    }
                    a.lines.add("=RIGHT NOW|" + clock + " · " + Math.round(cur.optDouble("temperature_2m")) + "° "
                            + Weather.condition(cur.optInt("weather_code")));
                }
            } catch (Exception ignored) {}
        }
        return a;
    }

    /** exact under ten million, else "41.8M" */
    private static String people(double n) {
        if (n >= 1e9) return String.format(Locale.US, "%.2fB", n / 1e9);
        if (n >= 1e7) return String.format(Locale.US, "%.1fM", n / 1e6);
        return String.format(Locale.US, "%,.0f", n);
    }

    /** The first few sentences, and the rest behind "more". */
    static void prose(List<String> lines, String text, int n, int max) {
        String shown = sentences(text, n, max);
        lines.add(shown);
        String bare = shown.endsWith("…") ? shown.substring(0, shown.length() - 1) : shown;
        if (text.length() > bare.length() + 20) lines.add("+" + text);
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
        try { readers(a, name, val(f, "authors")); } catch (Exception ignored) {}
        return a;
    }

    /** SYNOPSIS and REVIEWS: the plot and reception parts of the book's Wikipedia article. */
    private static void sections(Ask.Answer a, String title) throws Exception {
        if (title == null || title.isEmpty()) return;
        String body = get("https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1"
                + "&titles=" + URLEncoder.encode(title, "UTF-8") + "&prop=extracts&explaintext=1&exsectionformat=wiki");
        if (body == null) return;
        JSONArray pages = new JSONObject(body).optJSONObject("query").optJSONArray("pages");
        if (pages == null || pages.length() == 0) return;
        String text = pages.getJSONObject(0).optString("extract", "");
        String plot = section(text, "(plot( summary| overview)?|synopsis|summary|story|plot and themes)");
        String rec = section(text, "((critical )?reception( and legacy| and reviews|s)?|critical (response|reaction)|reviews)");
        if (!plot.isEmpty()) {
            a.lines.add("#SYNOPSIS");
            prose(a.lines, plot, 3, 420);
        }
        if (!rec.isEmpty()) {
            a.lines.add("#WHAT CRITICS SAID");
            prose(a.lines, rec, 3, 420);
        }
    }

    /** The text of the first section whose heading is one of these (its sub-sections too), tidied. */
    private static String section(String text, String headings) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?im)^(==+)\\s*" + headings + "\\s*\\1\\s*$").matcher(text);
        if (!m.find()) return "";
        int level = m.group(1).length(), from = m.end();
        java.util.regex.Matcher next = java.util.regex.Pattern.compile("(?m)^(==+)[^=\n]+==+\\s*$").matcher(text);
        int to = text.length();
        while (next.find(from)) {
            if (next.group(1).length() <= level) { to = next.start(); break; }
            from = next.end();
        }
        String out = text.substring(m.end(), to)
                .replaceAll("(?m)^==+[^=\n]+==+\\s*$", " ")        // sub-headings
                .replaceAll("\\s*\\([^()]*\\)", "")
                .replaceAll("\\s+", " ").trim();
        return out.length() > 3000 ? sentences(out, 99, 3000) : out;
    }

    /** Readers' stars: Open Library's, else Google Books' (whichever has more ratings). */
    private static void readers(Ask.Answer a, String title, String authors) throws Exception {
        String author = authors.isEmpty() ? "" : authors.split("\\|")[0];
        double best = 0; int count = 0; String from = "";
        try {
            String body = get("https://openlibrary.org/search.json?title=" + URLEncoder.encode(title, "UTF-8")
                    + (author.isEmpty() ? "" : "&author=" + URLEncoder.encode(author, "UTF-8"))
                    + "&fields=title,ratings_average,ratings_count&limit=5");
            JSONArray docs = body == null ? null : new JSONObject(body).optJSONArray("docs");
            for (int i = 0; docs != null && i < docs.length(); i++) {
                JSONObject d = docs.getJSONObject(i);
                int n = d.optInt("ratings_count", 0);
                if (n > count && looksLike(title, d.optString("title"))) { count = n; best = d.optDouble("ratings_average", 0); from = "OPEN LIBRARY"; }
            }
        } catch (Exception ignored) {}
        try {
            String body = get("https://www.googleapis.com/books/v1/volumes?maxResults=5&q="
                    + URLEncoder.encode("intitle:" + title + (author.isEmpty() ? "" : " inauthor:" + author), "UTF-8")
                    + "&fields=items(volumeInfo(title,averageRating,ratingsCount))");
            JSONArray items = body == null ? null : new JSONObject(body).optJSONArray("items");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject v = items.getJSONObject(i).optJSONObject("volumeInfo");
                int n = v == null ? 0 : v.optInt("ratingsCount", 0);
                if (n > count && looksLike(title, v.optString("title"))) { count = n; best = v.optDouble("averageRating", 0); from = "GOOGLE BOOKS"; }
            }
        } catch (Exception ignored) {}
        if (count < 3 || best <= 0) return;
        StringBuilder stars = new StringBuilder();
        for (int i = 1; i <= 5; i++) stars.append(best >= i - 0.5 ? "★" : "☆");
        a.lines.add("=READERS|" + stars + " " + String.format(Locale.US, "%.1f", best) + " / 5");
        a.lines.add("~" + count + (count == 1 ? " rating" : " ratings") + " on " + from.toLowerCase(Locale.US).replace("open library", "Open Library").replace("google books", "Google Books"));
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

    /** The film's Letterboxd page (it carries the average and the popular reviews), or null. */
    private static String letterboxdPage(String slug) {
        if (slug == null || slug.isEmpty()) return null;
        try { return get("https://letterboxd.com/film/" + slug + "/"); } catch (Exception e) { return null; }
    }

    /** "4.24", or null. */
    private static String letterboxdRating(String html) {
        if (html == null) return null;
        Matcher m = Pattern.compile("twitter:data2\" content=\"([0-9.]+) out of 5").matcher(html);
        return m.find() ? m.group(1) : null;
    }

    /** The page's popular reviews, the first three without spoilers: their words, who wrote them, their stars. */
    static void letterboxdReviews(String html, Ask.Answer a) {
        if (html == null) return;
        int from = html.indexOf("js-popular-reviews");
        if (from < 0) return;
        String[] parts = html.substring(from).split("<article class=\"production-viewing");
        int n = 0;
        for (int i = 1; i < parts.length && n < 3; i++) {
            String x = parts[i];
            if (x.contains("contains spoilers") || x.contains("-spoiler")) continue;
            Matcher who = Pattern.compile("class=\"displayname\">([^<]+)<").matcher(x);
            Matcher st = Pattern.compile("class=\"glyph -rating\"[^>]*aria-label=\"([★½]+)\"").matcher(x);
            Matcher body = Pattern.compile("js-review-body[^>]*>(.*?)</div>", Pattern.DOTALL).matcher(x);
            if (!body.find()) continue;
            String words = unhtml(body.group(1).replaceAll("</p>\\s*<p>", "\n")).trim();
            words = words.replaceAll("\\s*\n+\\s*", " / ");               // one line each: the card keeps lines apart
            if (!words.isEmpty() && "@~=#+>%".indexOf(words.charAt(0)) >= 0) words = " " + words;
            if (words.length() < 25) continue;                             // the one-line jokes say little
            if (words.length() > 320) words = words.substring(0, 320).replaceAll("\\s+\\S*$", "") + "…";
            if (n == 0) a.lines.add("#LETTERBOXD REVIEWS");
            a.lines.add(words);
            a.lines.add("~— " + (who.find() ? unhtml(who.group(1)).trim() : "someone") + (st.find() ? "  " + st.group(1) : ""));
            n++;
        }
    }

    private static String unhtml(String h) {
        return h.replaceAll("<br\\s*/?>", "\n").replaceAll("<[^>]+>", "").replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#039;", "'").replace("&#39;", "'").replace("&rsquo;", "’").replace("&lsquo;", "‘")
                .replace("&ldquo;", "“").replace("&rdquo;", "”").replace("&hellip;", "…").replace("&nbsp;", " ")
                .replace("&lt;", "<").replace("&gt;", ">").replaceAll("&mdash;", "—").replaceAll("&ndash;", "–");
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
    static boolean picture(Context c, String url) {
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
