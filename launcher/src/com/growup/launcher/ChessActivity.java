package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CHESS: your chess.com daily games (whose move it is, and a board of each) and the chess.com daily puzzle,
 * played right here with the d-pad. Moves in your games are made in the chess.com app: its public API only
 * reads. Your username lives on the phone.
 */
public class ChessActivity extends ToolActivity {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("chess", MODE_PRIVATE); }

    static String user(Context c) { return prefs(c).getString("user", "").trim(); }

    static String status(Context c) {
        if (user(c).isEmpty()) return "set up";
        int n = prefs(c).getInt("yourmove", 0);
        return n > 0 ? "your move ×" + n : "puzzle";
    }

    /** Re-reads the games list at most every 15 minutes, for the TOOLS row. */
    static void refreshIfStale(final Context c, final Runnable done) {
        final String u = user(c);
        if (u.isEmpty() || System.currentTimeMillis() - prefs(c).getLong("at", 0) < 15 * 60000L) return;
        prefs(c).edit().putLong("at", System.currentTimeMillis()).apply();
        new Thread(() -> { if (fetchGames(c, u) != null && done != null) done.run(); }).start();
    }

    /** The daily games, cached; also counts the ones waiting on you. */
    static JSONArray fetchGames(Context c, String u) {
        try {
            String s = Ask.get("https://api.chess.com/pub/player/" + Uri.encode(u.toLowerCase(Locale.US)) + "/games");
            if (s == null) return null;
            JSONArray g = new JSONObject(s).optJSONArray("games");
            if (g == null) g = new JSONArray();
            int n = 0;
            for (int i = 0; i < g.length(); i++) if (myMove(g.optJSONObject(i), u)) n++;
            prefs(c).edit().putString("games", g.toString()).putInt("yourmove", n).putLong("at", System.currentTimeMillis()).apply();
            return g;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean amWhite(JSONObject g, String u) {
        return g.optString("white").toLowerCase(Locale.US).endsWith("/" + u.toLowerCase(Locale.US));
    }

    static boolean myMove(JSONObject g, String u) {
        return g != null && g.optString("turn").equals(amWhite(g, u) ? "white" : "black");
    }

    static String opponent(JSONObject g, String u) {
        String o = amWhite(g, u) ? g.optString("black") : g.optString("white");
        return o.substring(o.lastIndexOf('/') + 1);
    }

    private JSONObject puzzle;
    private int screen;                                    // 0 list · 1 a game · 2 the puzzle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (user(this).isEmpty()) askUser();
        else home();
    }

    @Override
    public void onBackPressed() {
        if (screen != 0) { home(); return; }
        super.onBackPressed();
    }

    private void askUser() {
        screen = 0;
        top("Chess", "your chess.com username");
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTypeface(Fonts.mono(this));
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        e.setTextColor(INK);
        e.setHint("username");
        e.setText(user(this));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setStroke(Math.max(1, (int) (2 * d)), INK);
        e.setBackground(g);
        int pp = (int) (10 * d);
        e.setPadding(pp, pp, pp, pp);
        body.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        button("SAVE", v -> {
            String u = e.getText().toString().trim().replaceFirst("^@", "");
            if (u.isEmpty()) { toast("Type your username"); return; }
            prefs(this).edit().putString("user", u).putLong("at", 0).apply();
            home();
        }, "save");
        e.requestFocus();
    }

    // ---------------------------------------------------------------- list
    private void home() {
        pgen++;
        screen = 0;
        final String u = user(this);
        top("Chess", "@" + u + " · daily games + puzzle");
        JSONArray cached = null;
        try { cached = new JSONArray(prefs(this).getString("games", "[]")); } catch (Exception ignored) {}
        drawGames(cached, true);
        new Thread(() -> {
            final JSONArray g = fetchGames(this, u);
            JSONObject pz = null;
            try { String s = Ask.get("https://api.chess.com/pub/puzzle"); if (s != null) pz = new JSONObject(s); } catch (Exception ignored) {}
            final JSONObject fpz = pz;
            h.post(() -> {
                if (screen != 0 || isFinishing()) return;
                puzzle = fpz;
                top("Chess", "@" + u + " · daily games + puzzle");
                drawGames(g != null ? g : prefsGames(), false);
                if (g == null) para("Couldn't reach chess.com, showing the last list.", FADE, 9);
            });
        }).start();
    }

    private JSONArray prefsGames() {
        try { return new JSONArray(prefs(this).getString("games", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void drawGames(JSONArray g, boolean loading) {
        String u = user(this);
        List<JSONObject> mine = new ArrayList<>(), theirs = new ArrayList<>();
        for (int i = 0; g != null && i < g.length(); i++) {
            JSONObject o = g.optJSONObject(i);
            if (o == null) continue;
            (myMove(o, u) ? mine : theirs).add(o);
        }
        label("YOUR MOVE");
        if (mine.isEmpty()) para(loading ? "checking…" : "Nothing waiting on you.", FADE, 10);
        for (final JSONObject o : mine) row("vs " + opponent(o, u), left(o), true, v -> game(o), "g:" + o.optString("url"));
        if (!theirs.isEmpty()) {
            label("THEIR MOVE");
            for (final JSONObject o : theirs) row("vs " + opponent(o, u), "waiting", false, v -> game(o), "g:" + o.optString("url"));
        }
        label("PUZZLES");
        boolean solvedToday = today().equals(prefs(this).getString("daily_solved", ""));
        if (puzzle != null) row("daily · " + puzzle.optString("title", "today's puzzle"), solvedToday ? "✓ solved" : "play ▸",
                !solvedToday, v -> puzzle(puzzle, true), "puzzle");
        else para(loading ? "fetching the daily…" : "Couldn't get today's puzzle.", FADE, 10);
        row("another puzzle", streakLine(), false, v -> randomPuzzle(), "random");
        button("OPEN CHESS.COM", v -> openChess(null), "app");
        row("change username", "@" + u, false, v -> askUser(), "user");
        View f = body.findViewWithTag(mine.isEmpty() ? (solvedToday || puzzle == null ? "random" : "puzzle") : "g:" + mine.get(0).optString("url"));
        if (f != null) f.requestFocus();
    }

    /** "2d left" from move_by (seconds). */
    private static String left(JSONObject o) {
        long by = o.optLong("move_by", 0) * 1000L - System.currentTimeMillis();
        if (by <= 0) return "your move";
        long hrs = by / 3600000L;
        return hrs >= 24 ? hrs / 24 + "d left" : Math.max(1, hrs) + "h left";
    }

    private void openChess(String url) {
        Intent i = url != null ? new Intent(Intent.ACTION_VIEW, Uri.parse(url)) : getPackageManager().getLaunchIntentForPackage("com.chess");
        if (i == null) i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.chess.com/home"));
        try { startActivity(i); } catch (Exception e) { toast("Nothing can open chess.com"); }
    }

    // ---------------------------------------------------------------- a game
    private void game(final JSONObject o) {
        screen = 1;
        String u = user(this);
        boolean white = amWhite(o, u);
        top("vs " + opponent(o, u), (myMove(o, u) ? "your move · " + left(o) : "their move") + " · you're " + (white ? "white" : "black"));
        Pos p = Pos.fen(o.optString("fen"));
        Board bd = new Board(this, d, p, !white);
        bd.readOnly = true;
        body.addView(bd, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView go = button("MOVE IN CHESS.COM", v -> openChess(o.optString("url")), "open");
        go.requestFocus();
    }

    // ---------------------------------------------------------------- the puzzle
    private Pos pz;
    private List<String> line;
    private int ply, tries;
    private boolean me, done;
    private Board board;
    private TextView say;

    private JSONObject shown;                             // the puzzle on the board
    private boolean daily;

    static String today() { return new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date()); }

    private String streakLine() {
        SharedPreferences p = prefs(this);
        int st = p.getInt("streak", 0), best = p.getInt("best", 0);
        return st == 0 && best == 0 ? "random ▸" : "streak " + st + " · best " + best;
    }

    /** A random chess.com puzzle (their API caches for a few seconds, so ask again if it's a repeat). */
    private void randomPuzzle() {
        toast("Finding a puzzle…");
        final String last = shown == null ? "" : shown.optString("fen");
        new Thread(() -> {
            JSONObject got = null;
            for (int i = 0; i < 3; i++) {
                try {
                    String r = Ask.get("https://api.chess.com/pub/puzzle/random");
                    if (r != null) got = new JSONObject(r);
                } catch (Exception ignored) {}
                if (got == null || !got.optString("fen").equals(last)) break;
                try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
            }
            final JSONObject g = got;
            h.post(() -> {
                if (isFinishing()) return;
                if (g == null) toast("Couldn't reach chess.com");
                else puzzle(g, false);
            });
        }).start();
    }

    private void puzzle(JSONObject pzl, boolean isDaily) {
        if (pzl == null) return;
        pgen++;                                           // moves still waiting from the last puzzle are dropped
        shown = pzl;
        daily = isDaily;
        screen = 2;
        pz = Pos.fen(pzl.optString("fen"));
        me = pz.white;
        line = sanList(pzl.optString("pgn"));
        ply = 0;
        tries = 3;
        done = false;
        int st = prefs(this).getInt("streak", 0);
        top(pzl.optString("title", isDaily ? "Daily puzzle" : "Puzzle"), (me ? "white" : "black") + " to move"
                + (isDaily ? " · daily" : "") + (st > 0 ? " · streak " + st : ""));
        board = new Board(this, d, pz, !me);
        board.onMove = this::tried;
        body.addView(board, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        say = text(11, INK, false);
        say.setPadding(0, (int) (10 * d), 0, 0);
        body.addView(say);
        say("OK picks a piece, OK again puts it down. 3 tries.");
        row("on chess.com", "open ▸", false, v -> openChess(pzl.optString("url")), "web");
        board.requestFocus();
    }

    private void say(String s) { say.setText(s); }

    private int pgen;

    private void tried(int from, int to) {
        if (done || ply >= line.size()) return;
        Move want = pz.san(line.get(ply));
        if (want == null) { say("This puzzle's moves didn't read right. Try it on chess.com."); done = true; return; }
        if (want.from == from && want.to == to) {
            play(want);
            if (ply >= line.size()) { win(); return; }
            say("✓ " + line.get(ply - 1) + "  …");
            final int g = pgen;
            h.postDelayed(() -> {                          // their reply
                if (g != pgen || screen != 2 || isFinishing() || ply >= line.size()) return;
                Move r = pz.san(line.get(ply));
                if (r == null) { win(); return; }
                play(r);
                if (ply >= line.size()) win();
                else say("✓ they answer " + line.get(ply - 1) + ". Your move.");
            }, 700);
        } else {
            tries--;
            board.flash = to;
            board.invalidate();
            if (tries <= 0) {
                int st = prefs(this).getInt("streak", 0);
                say("The move was " + line.get(ply) + "." + (st > 0 ? " Streak ended at " + st + "." : ""));
                done = true;
                prefs(this).edit().putInt("streak", 0).apply();
                next();
                final int g = pgen;
                h.postDelayed(() -> playOut(g), 900);
            } else say("✗ not that one · " + tries + (tries == 1 ? " try" : " tries") + " left");
        }
    }

    private void play(Move m) {
        pz = pz.apply(m);
        ply++;
        board.pos = pz;
        board.last = m;
        board.flash = -1;
        board.sel = -1;
        board.invalidate();
    }

    private void playOut(final int g) {
        if (g != pgen || screen != 2 || isFinishing() || ply >= line.size()) return;
        Move m = pz.san(line.get(ply));
        if (m == null) return;
        play(m);
        h.postDelayed(() -> playOut(g), 900);
    }

    private void win() {
        if (done) return;
        done = true;
        SharedPreferences p = prefs(this);
        int st = p.getInt("streak", 0) + 1, best = Math.max(st, p.getInt("best", 0));
        SharedPreferences.Editor e = p.edit().putInt("streak", st).putInt("best", best).putInt("solved", p.getInt("solved", 0) + 1);
        if (daily) e.putString("daily_solved", today());
        e.apply();
        say("★ SOLVED" + (tries < 3 ? " · " + (3 - tries) + " miss" + (tries == 1 ? "es" : "") : " · first go")
                + " · streak " + st + (st == best && st > 1 ? " (best)" : ""));
        next();
    }

    /** After a puzzle: one press to the next. */
    private void next() {
        View b = button("NEXT PUZZLE ▸", v -> randomPuzzle(), "next");
        body.removeView(b);
        body.addView(b, body.indexOfChild(say) + 1);
        b.requestFocus();
    }

    static List<String> sanList(String pgn) {
        String s = pgn.replaceAll("(?s)\\[[^\\]]*\\]", " ").replaceAll("(?s)\\{[^}]*\\}", " ").replaceAll("\\([^)]*\\)", " ");
        List<String> out = new ArrayList<>();
        for (String t : s.trim().split("\\s+")) {
            t = t.replaceFirst("^\\d+\\.+", "");
            if (t.isEmpty() || t.matches("1-0|0-1|1/2-1/2|\\*") || t.startsWith("$")) continue;
            out.add(t);
        }
        return out;
    }

    // ================================================================ rules
    static final class Move {
        final int from, to;
        final char promo;
        Move(int f, int t, char p) { from = f; to = t; promo = p; }
    }

    /** A position. sq = rank*8 + file, rank 0 is the 1st rank. Upper case is white. */
    static final class Pos {
        final char[] b = new char[64];
        boolean white = true;
        String castle = "";
        int ep = -1;

        static Pos fen(String f) {
            Pos p = new Pos();
            java.util.Arrays.fill(p.b, '.');
            String[] parts = f.trim().split("\\s+");
            int r = 7, file = 0;
            for (char ch : parts[0].toCharArray()) {
                if (ch == '/') { r--; file = 0; }
                else if (Character.isDigit(ch)) file += ch - '0';
                else if (r >= 0 && file < 8) p.b[r * 8 + file++] = ch;
            }
            p.white = parts.length < 2 || parts[1].equals("w");
            p.castle = parts.length > 2 ? parts[2] : "-";
            p.ep = parts.length > 3 && !parts[3].equals("-") ? sq(parts[3]) : -1;
            return p;
        }

        static int sq(String s) { return (s.charAt(1) - '1') * 8 + (s.charAt(0) - 'a'); }

        static boolean isWhite(char c) { return Character.isUpperCase(c); }

        Pos copy() {
            Pos p = new Pos();
            System.arraycopy(b, 0, p.b, 0, 64);
            p.white = white; p.castle = castle; p.ep = ep;
            return p;
        }

        /** Can the piece on f attack t (path clear)? */
        boolean attacks(int f, int t) {
            char c = Character.toLowerCase(b[f]);
            int fr = f / 8, ff = f % 8, tr = t / 8, tf = t % 8, dr = tr - fr, df = tf - ff;
            switch (c) {
                case 'p': return Math.abs(df) == 1 && dr == (isWhite(b[f]) ? 1 : -1);
                case 'n': return Math.abs(dr * df) == 2;
                case 'k': return Math.max(Math.abs(dr), Math.abs(df)) == 1;
                case 'b': return Math.abs(dr) == Math.abs(df) && dr != 0 && clear(f, t);
                case 'r': return (dr == 0) != (df == 0) && clear(f, t);
                case 'q': return ((Math.abs(dr) == Math.abs(df) && dr != 0) || ((dr == 0) != (df == 0))) && clear(f, t);
            }
            return false;
        }

        private boolean clear(int f, int t) {
            int sr = Integer.signum(t / 8 - f / 8), sf = Integer.signum(t % 8 - f % 8);
            int r = f / 8 + sr, fl = f % 8 + sf;
            while (r * 8 + fl != t) {
                if (b[r * 8 + fl] != '.') return false;
                r += sr; fl += sf;
            }
            return true;
        }

        boolean attacked(int s, boolean byWhite) {
            for (int i = 0; i < 64; i++) if (b[i] != '.' && isWhite(b[i]) == byWhite && attacks(i, s)) return true;
            return false;
        }

        boolean inCheck(boolean whiteKing) {
            char k = whiteKing ? 'K' : 'k';
            for (int i = 0; i < 64; i++) if (b[i] == k) return attacked(i, !whiteKing);
            return false;
        }

        /** A legal move for the side to move? */
        boolean legal(int f, int t) {
            char c = b[f];
            if (c == '.' || isWhite(c) != white || f == t) return false;
            if (b[t] != '.' && isWhite(b[t]) == white) return false;
            char l = Character.toLowerCase(c);
            int dir = white ? 1 : -1, fr = f / 8;
            boolean ok;
            if (l == 'p') {
                int df = t % 8 - f % 8, dr = t / 8 - fr;
                if (df == 0) ok = b[t] == '.' && (dr == dir || (dr == 2 * dir && fr == (white ? 1 : 6) && b[f + 8 * dir] == '.'));
                else ok = Math.abs(df) == 1 && dr == dir && (b[t] != '.' || t == ep);
            } else if (l == 'k' && Math.abs(t % 8 - f % 8) == 2 && t / 8 == fr) {
                boolean kside = t % 8 == 6;
                int rook = fr * 8 + (kside ? 7 : 0);
                ok = castle.indexOf(white ? (kside ? 'K' : 'Q') : (kside ? 'k' : 'q')) >= 0
                        && Character.toLowerCase(b[rook]) == 'r' && clear(f, rook)
                        && !inCheck(white) && !attacked((f + t) / 2, !white);
            } else ok = attacks(f, t);
            if (!ok) return false;
            Pos n = apply(new Move(f, t, 'q'));
            return !n.inCheck(white);
        }

        Pos apply(Move m) {
            Pos n = copy();
            char c = b[m.from], l = Character.toLowerCase(c);
            n.b[m.to] = c;
            n.b[m.from] = '.';
            if (l == 'p' && m.to == ep) n.b[m.to - (white ? 8 : -8)] = '.';
            if (l == 'p' && (m.to / 8 == 7 || m.to / 8 == 0)) n.b[m.to] = white ? Character.toUpperCase(m.promo) : Character.toLowerCase(m.promo);
            if (l == 'k' && Math.abs(m.to % 8 - m.from % 8) == 2) {
                boolean kside = m.to % 8 == 6;
                int r = m.from / 8 * 8;
                n.b[r + (kside ? 5 : 3)] = n.b[r + (kside ? 7 : 0)];
                n.b[r + (kside ? 7 : 0)] = '.';
            }
            n.ep = l == 'p' && Math.abs(m.to - m.from) == 16 ? (m.to + m.from) / 2 : -1;
            if (l == 'k') n.castle = n.castle.replace(white ? "K" : "k", "").replace(white ? "Q" : "q", "");
            for (int s : new int[]{m.from, m.to}) {
                if (s == 0) n.castle = n.castle.replace("Q", "");
                if (s == 7) n.castle = n.castle.replace("K", "");
                if (s == 56) n.castle = n.castle.replace("q", "");
                if (s == 63) n.castle = n.castle.replace("k", "");
            }
            n.white = !white;
            return n;
        }

        private static final Pattern SAN = Pattern.compile("([KQRBN])?([a-h])?([1-8])?x?([a-h][1-8])(?:=?([QRBNqrbn]))?");

        /** The move a bit of SAN ("Nbd7", "exd6", "O-O", "e8=Q+") means here, or null. */
        Move san(String s) {
            s = s.replaceAll("[+#!?]", "");
            if (s.startsWith("O-O") || s.startsWith("0-0")) {
                int r = white ? 0 : 56;
                boolean q = s.startsWith("O-O-O") || s.startsWith("0-0-0");
                return new Move(r + 4, r + (q ? 2 : 6), 'q');
            }
            Matcher m = SAN.matcher(s);
            if (!m.matches()) return null;
            char piece = m.group(1) == null ? 'P' : m.group(1).charAt(0);
            int to = sq(m.group(4));
            char promo = m.group(5) == null ? 'q' : Character.toLowerCase(m.group(5).charAt(0));
            for (int f = 0; f < 64; f++) {
                if (b[f] == '.' || isWhite(b[f]) != white || Character.toUpperCase(b[f]) != piece) continue;
                if (m.group(2) != null && f % 8 != m.group(2).charAt(0) - 'a') continue;
                if (m.group(3) != null && f / 8 != m.group(3).charAt(0) - '1') continue;
                if (legal(f, to)) return new Move(f, to, promo);
            }
            return null;
        }
    }

    // ================================================================ the board
    /** 8×8 in ink: hatched dark squares, a box cursor that the d-pad moves, OK to pick and to drop. */
    static final class Board extends View {
        Pos pos;
        final boolean flip;
        boolean readOnly;
        int cur = 12, sel = -1, flash = -1;
        Move last;
        interface OnMove { void move(int from, int to); }
        OnMove onMove;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), g = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Board(Context c, float d, Pos pos, boolean flip) {
            super(c);
            this.d = d;
            this.pos = pos;
            this.flip = flip;
            cur = flip ? 52 : 12;
            setFocusable(true);
            g.setTypeface(Typeface.DEFAULT);
            g.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        protected void onMeasure(int w, int h) {
            int s = MeasureSpec.getSize(w);
            setMeasuredDimension(s, s);
        }

        private int at(int col, int row) {                  // screen col,row → square
            return flip ? row * 8 + (7 - col) : (7 - row) * 8 + col;
        }

        @Override
        protected void onDraw(Canvas c) {
            float sz = getWidth() / 8f;
            for (int row = 0; row < 8; row++)
                for (int col = 0; col < 8; col++) {
                    int s = at(col, row);
                    float x = col * sz, y = row * sz;
                    boolean dark = (s / 8 + s % 8) % 2 == 0;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(PAPER);
                    c.drawRect(x, y, x + sz, y + sz, p);
                    if (dark) {                                   // engraved: fine 45° lines, no grey to ghost on e-ink
                        c.save();
                        c.clipRect(x, y, x + sz, y + sz);
                        p.setStyle(Paint.Style.STROKE);
                        p.setColor(INK);
                        p.setStrokeWidth(Math.max(1f, d));
                        float gap = 3.5f * d;
                        for (float k = -sz; k < sz; k += gap) c.drawLine(x + k, y + sz, x + k + sz, y, p);
                        c.restore();
                    }
                    if (last != null && (s == last.from || s == last.to)) {   // the last move: corner marks
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(INK);
                        float t = 2.5f * d, l = sz * 0.28f;
                        c.drawRect(x, y, x + l, y + t, p); c.drawRect(x, y, x + t, y + l, p);
                        c.drawRect(x + sz - l, y, x + sz, y + t, p); c.drawRect(x + sz - t, y, x + sz, y + l, p);
                        c.drawRect(x, y + sz - t, x + l, y + sz, p); c.drawRect(x, y + sz - l, x + t, y + sz, p);
                        c.drawRect(x + sz - l, y + sz - t, x + sz, y + sz, p); c.drawRect(x + sz - t, y + sz - l, x + sz, y + sz, p);
                    }
                    char pc = pos.b[s];
                    if (pc != '.') {
                        g.setTextSize(sz * 0.82f);
                        g.setColor(PAPER);                        // the piece's solid shape in white first, so the
                        c.drawText(glyph(Character.toLowerCase(pc)), x + sz / 2, y + sz * 0.8f, g);   // lines stop at it
                        g.setColor(INK);
                        c.drawText(glyph(pc), x + sz / 2, y + sz * 0.8f, g);
                    }
                    if (s == flash) {
                        p.setStyle(Paint.Style.STROKE);
                        p.setColor(RED);
                        p.setStrokeWidth(2 * d);
                        c.drawLine(x + sz * 0.2f, y + sz * 0.2f, x + sz * 0.8f, y + sz * 0.8f, p);
                        c.drawLine(x + sz * 0.8f, y + sz * 0.2f, x + sz * 0.2f, y + sz * 0.8f, p);
                    }
                    if (s == sel) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(INK);
                        c.drawRect(x, y, x + sz, y + 3 * d, p);
                        c.drawRect(x, y + sz - 3 * d, x + sz, y + sz, p);
                        c.drawRect(x, y, x + 3 * d, y + sz, p);
                        c.drawRect(x + sz - 3 * d, y, x + sz, y + sz, p);
                    }
                    if (s == cur && isFocused() && !readOnly) {
                        p.setStyle(Paint.Style.STROKE);
                        p.setColor(INK);
                        p.setStrokeWidth(2 * d);
                        float in = 5 * d;
                        c.drawRect(x + in, y + in, x + sz - in, y + sz - in, p);
                    }
                }
            p.setStyle(Paint.Style.STROKE);
            p.setColor(INK);
            p.setStrokeWidth(2 * d);
            c.drawRect(d, d, getWidth() - d, getHeight() - d, p);
            // file letters along the bottom
            g.setTextSize(8 * d);
            g.setColor(FADE);
            for (int col = 0; col < 8; col++)
                c.drawText(String.valueOf((char) ('a' + at(col, 7) % 8)), col * sz + sz - 5 * d, getHeight() - 3 * d, g);
        }

        static String glyph(char c) {                       // outline = white, solid = black; FE0E keeps them text, not emoji
            int i = "KQRBNPkqrbnp".indexOf(c);
            return i < 0 ? "" : new String(Character.toChars(0x2654 + i)) + "\uFE0E";
        }

        @Override
        protected void onFocusChanged(boolean f, int dir, android.graphics.Rect r) {
            super.onFocusChanged(f, dir, r);
            invalidate();
        }

        @Override
        public boolean onKeyDown(int k, KeyEvent e) {
            if (readOnly) return super.onKeyDown(k, e);
            int col = flip ? 7 - cur % 8 : cur % 8, row = flip ? cur / 8 : 7 - cur / 8;
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (col == 0) return false; col--; break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (col == 7) return false; col++; break;
                case KeyEvent.KEYCODE_DPAD_UP: if (row == 0) return false; row--; break;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (row == 7) return false; row++; break;
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: press(cur); return true;
                default: return super.onKeyDown(k, e);
            }
            cur = at(col, row);
            invalidate();
            return true;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (readOnly) return false;
            if (e.getAction() == MotionEvent.ACTION_UP) {
                float sz = getWidth() / 8f;
                int col = Math.min(7, (int) (e.getX() / sz)), row = Math.min(7, (int) (e.getY() / sz));
                cur = at(col, row);
                press(cur);
            }
            return true;
        }

        private void press(int s) {
            char pc = pos.b[s];
            if (pc != '.' && Pos.isWhite(pc) == pos.white) { sel = s; flash = -1; invalidate(); return; }
            if (sel >= 0 && onMove != null) {
                int from = sel;
                sel = -1;
                invalidate();
                onMove.move(from, s);
            }
        }
    }
}
