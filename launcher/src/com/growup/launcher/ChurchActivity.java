package com.growup.launcher;

import android.content.Context;
import android.os.Bundle;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * CHURCH YEAR: where we are in the year (the season, its colour, what it's for), today's saint or festival,
 * and what's coming in the next weeks. OK on a saint opens a short page about them. All offline.
 */
public class ChurchActivity extends ToolActivity {

    static final class Saint {
        final String md, name, what, blurb;
        Saint(String md, String name, String what, String blurb) { this.md = md; this.name = name; this.what = what; this.blurb = blurb; }
    }

    private static List<Saint> all;

    static synchronized List<Saint> saints(Context c) {
        if (all != null) return all;
        List<Saint> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("church/saints.txt"), StandardCharsets.UTF_8))) {
            for (String l; (l = r.readLine()) != null; ) {
                if (l.startsWith("#") || l.trim().isEmpty()) continue;
                String[] f = l.split("\\|", 4);
                if (f.length == 4) out.add(new Saint(f[0], f[1], f[2], f[3]));
            }
        } catch (Exception ignored) {}
        return all = out;
    }

    /** Today's saint or lesser festival, or null. */
    static Saint today(Context c) { return on(c, Calendar.getInstance()); }

    static Saint on(Context c, Calendar k) {
        String md = new SimpleDateFormat("MM-dd", Locale.US).format(k.getTime());
        for (Saint s : saints(c)) if (s.md.equals(md)) return s;
        return null;
    }

    /** What each season is for, in a few lines. */
    static String about(String season) {
        switch (season) {
            case "ADVENT": return "Four weeks of waiting and getting ready: for Christmas, and for Christ's coming again. "
                    + "Violet (or blue) for watchfulness and repentance. The old prayer of the season: Come, Lord Jesus.";
            case "CHRISTMAS": return "Twelve days, not one: from Christmas Day to the eve of Epiphany. "
                    + "White and gold for joy. The Word became flesh and dwelt among us (John 1:14).";
            case "EPIPHANY": return "The wise men find the child: Christ shown to the nations, to all of us who aren't Israel. "
                    + "White for the feast.";
            case "AFTER EPIPHANY": return "Green weeks of Jesus made known: his baptism, the first signs, the calling of disciples, "
                    + "ending on the mountain at the Transfiguration, before the turn to Lent.";
            case "LENT": return "Forty days (Sundays aren't counted: each is a little Easter) from Ash Wednesday, following Jesus "
                    + "into the wilderness: prayer, fasting and giving. Violet. Remember that you are dust, and to dust you shall return.";
            case "HOLY WEEK": return "The last week: the entry into Jerusalem, the supper and the washing of feet, the cross, "
                    + "the silence of the tomb. The heart of the whole year.";
            case "EASTER": return "Not a day but fifty: the Great Fifty Days from the empty tomb to Pentecost, the oldest season "
                    + "of all. White and gold. Christ is risen, he is risen indeed.";
            case "PENTECOST": return "The Spirit poured out on the disciples, fifty days after Easter: the birthday of the church. "
                    + "Red, for fire.";
            default: return "The long green season after Pentecost, the church's 'ordinary' (counted) time: growing in the life "
                    + "of faith, week by week, until the Reign of Christ and Advent again.";
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String md = getIntent().getStringExtra("saint");
        if (md != null) { for (Saint s : saints(this)) if (s.md.equals(md)) { saint(s); return; } }
        home();
    }

    private void home() {
        Calendar now = Calendar.getInstance();
        Liturgy.Day l = Liturgy.on(now);
        top("Church year", l.line.toLowerCase(Locale.US) + " · " + l.colourName);
        label(l.season);
        para(about(l.season), INK, 11);

        Saint s = today(this);
        if (s != null) {
            label("TODAY");
            row(s.name, s.what + " ▸", true, v -> saint(s), "today");
        }

        label("COMING UP");
        Calendar k = (Calendar) now.clone();
        String lastSeason = l.season;
        for (int i = 1; i <= 30; i++) {
            k.add(Calendar.DAY_OF_YEAR, 1);
            String when = new SimpleDateFormat("EEE d MMM", Locale.US).format(k.getTime()).toLowerCase(Locale.US);
            Liturgy.Day x = Liturgy.on(k);
            if (!x.season.equals(lastSeason) || x.feast) {
                row(x.line.toLowerCase(Locale.US), when, x.feast, null, null);
                lastSeason = x.season;
            }
            final Saint t = on(this, k);
            if (t != null) row(t.name, when + " ▸", false, v -> saint(t), "s:" + t.md);
        }
        label("ALL THE SAINTS' DAYS");
        for (final Saint t : saints(this)) {
            String when;
            try { when = new SimpleDateFormat("d MMM", Locale.US).format(new SimpleDateFormat("MM-dd", Locale.US).parse(t.md)).toLowerCase(Locale.US); }
            catch (Exception e) { when = t.md; }
            row(t.name, when + " ▸", false, v -> saint(t), "a:" + t.md);
        }
        View0.focusFirst(body, "today", "s:");
    }

    private void saint(Saint s) {
        top(s.name, s.what);
        para(s.blurb, INK, 12);
        button("BACK TO THE YEAR", v -> home(), "back-year");
    }

    @Override
    public void onBackPressed() {
        if (body.findViewWithTag("back-year") != null && getIntent().getStringExtra("saint") == null) { home(); return; }
        super.onBackPressed();
    }

    /** Small focus helper: the first of these tags that's there. */
    static final class View0 {
        static void focusFirst(android.view.ViewGroup root, String... tags) {
            for (String t : tags) {
                for (int i = 0; i < root.getChildCount(); i++) {
                    Object g = root.getChildAt(i).getTag();
                    if (g instanceof String && ((String) g).startsWith(t)) { root.getChildAt(i).requestFocus(); return; }
                }
            }
        }
    }
}
