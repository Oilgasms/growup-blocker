package com.growup.launcher;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Letterboxd member's public RSS feed (letterboxd.com/name/rss/): their latest diary entries and
 * reviews. Lists in the feed are skipped. Plain Java, so it can be checked away from the phone.
 */
final class LbFeed {
    private LbFeed() {}

    static final class Entry {
        String user, title, year = "", watched = "", review = "", link = "";
        double rating = -1;                  // -1: no stars given
        long at;                             // when it was logged
        boolean rewatch, like, spoilers;
    }

    private static final Pattern ITEM = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL);

    static List<Entry> parse(String xml, String user) {
        List<Entry> out = new ArrayList<>();
        if (xml == null) return out;
        Matcher m = ITEM.matcher(xml);
        while (m.find()) {
            String it = m.group(1);
            String title = tag(it, "letterboxd:filmTitle");
            if (title.isEmpty()) continue;                                  // a list, not a film
            Entry e = new Entry();
            e.user = user;
            e.title = unhtml(title);
            e.year = tag(it, "letterboxd:filmYear");
            e.watched = tag(it, "letterboxd:watchedDate");
            e.link = tag(it, "link");
            e.rewatch = "Yes".equalsIgnoreCase(tag(it, "letterboxd:rewatch"));
            e.like = "Yes".equalsIgnoreCase(tag(it, "letterboxd:memberLike"));
            try { e.rating = Double.parseDouble(tag(it, "letterboxd:memberRating")); } catch (Exception ignored) {}
            e.at = date(tag(it, "pubDate"));
            String d = tag(it, "description");
            d = d.replaceAll("(?s)^\\s*<!\\[CDATA\\[|\\]\\]>\\s*$", "");
            e.spoilers = d.contains("may contain spoilers");
            d = d.replaceAll("(?s)<p>\\s*<img[^>]*>\\s*</p>", "")
                    .replaceAll("(?s)<p>\\s*<em>This review may contain spoilers\\.?</em>\\s*</p>", "")
                    .replaceAll("(?i)<br\\s*/?>", "\n")
                    .replaceAll("(?i)</p>\\s*<p>", "\n\n")
                    .replaceAll("(?s)<[^>]+>", "");
            d = unhtml(d).trim();
            if (d.matches("(?s)Watched on [A-Za-z]+ [A-Za-z]+ \\d+, \\d{4}\\.?")) d = "";   // a diary entry, no words
            e.review = d;
            out.add(e);
        }
        return out;
    }

    private static String tag(String s, String name) {
        int a = s.indexOf("<" + name + ">");
        if (a < 0) return "";
        a += name.length() + 2;
        int b = s.indexOf("</" + name + ">", a);
        return b < 0 ? "" : s.substring(a, b).trim();
    }

    private static long date(String s) {
        try { return new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).parse(s).getTime(); }
        catch (Exception e) { return 0; }
    }

    static String unhtml(String s) {
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]+);").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            int cp;
            try { cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16); } catch (Exception e) { cp = '?'; }
            if (!Character.isValidCodePoint(cp)) cp = '?';
            m.appendReplacement(b, Matcher.quoteReplacement(new String(Character.toChars(cp))));
        }
        m.appendTail(b);
        return b.toString().replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").replace("&amp;", "&");
    }

    /** "★★★½" for 3.5; "" for none. */
    static String stars(double r) {
        if (r < 0) return "";
        StringBuilder s = new StringBuilder();
        for (int i = 1; i <= (int) r; i++) s.append('★');
        if (r - (int) r >= 0.5) s.append('½');
        return s.toString();
    }

    /** Same film, whatever the punctuation. */
    static String key(String t) { return t.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); }
}
