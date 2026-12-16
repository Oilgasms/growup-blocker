package com.growup.launcher;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * OpenStreetMap opening_hours, the common forms: "24/7", "Mo-Fr 07:00-18:00; Sa 08:00-17:00; Su off",
 * "Mo-Th,Su 11:00-22:00; Fr,Sa 11:00-02:00" (past midnight), lists of times, PH ignored.
 * Later rules win for their days, as in OSM. Anything fancier (months, weeks, sunset) -> null.
 */
final class Hours {
    boolean always;
    /** per weekday (0 = Monday): [open, close) in minutes; close may pass 24:00. */
    final List<List<int[]>> week = new ArrayList<List<int[]>>();

    private Hours() {
        for (int i = 0; i < 7; i++) week.add(new ArrayList<int[]>());
    }

    static final class State {
        boolean open, always;
        String when = "";       // closes at / opens at
    }

    private static final String[] DAY = {"Mo", "Tu", "We", "Th", "Fr", "Sa", "Su"};

    static Hours parse(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.isEmpty()) return null;
        Hours h = new Hours();
        if (s.equals("24/7") || s.equalsIgnoreCase("mo-su 00:00-24:00")) { h.always = true; return h; }
        try {
            for (String rule : s.split(";")) {
                rule = rule.trim();
                if (rule.isEmpty()) continue;
                if (rule.startsWith("PH") || rule.startsWith("SH")) continue;            // holidays: skip
                String days = "", times = rule;
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("^((?:(?:Mo|Tu|We|Th|Fr|Sa|Su|PH)(?:-(?:Mo|Tu|We|Th|Fr|Sa|Su))?,?\\s*)+)\\s*(.*)$").matcher(rule);
                if (m.find()) { days = m.group(1).trim(); times = m.group(2).trim(); }
                boolean[] on = new boolean[7];
                if (days.isEmpty()) java.util.Arrays.fill(on, true);
                else for (String part : days.split(",")) {
                    part = part.trim();
                    if (part.isEmpty() || part.equals("PH")) continue;
                    String[] ab = part.split("-");
                    int a = idx(ab[0]), b = ab.length > 1 ? idx(ab[1]) : a;
                    if (a < 0 || b < 0) return null;
                    for (int i = a; ; i = (i + 1) % 7) { on[i] = true; if (i == b) break; }
                }
                List<int[]> spans = new ArrayList<int[]>();
                if (!(times.equals("off") || times.equals("closed"))) {
                    if (times.isEmpty()) return null;
                    for (String t : times.split(",")) {
                        t = t.trim().replace("+", "");
                        java.util.regex.Matcher tm = java.util.regex.Pattern.compile("^(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})$").matcher(t);
                        if (!tm.find()) return null;
                        int o = Integer.parseInt(tm.group(1)) * 60 + Integer.parseInt(tm.group(2));
                        int c = Integer.parseInt(tm.group(3)) * 60 + Integer.parseInt(tm.group(4));
                        if (c <= o) c += 24 * 60;                                       // past midnight
                        spans.add(new int[]{o, c});
                    }
                }
                for (int i = 0; i < 7; i++) if (on[i]) h.week.set(i, new ArrayList<int[]>(spans));
            }
        } catch (Exception e) {
            return null;
        }
        return h;
    }

    private static int idx(String d) {
        for (int i = 0; i < 7; i++) if (DAY[i].equals(d.trim())) return i;
        return -1;
    }

    State state(Calendar now) {
        State st = new State();
        if (always) { st.open = st.always = true; return st; }
        int today = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7;                    // Monday = 0
        int min = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int yest = (today + 6) % 7;
        for (int[] s : week.get(yest)) {                                         // still open from last night
            if (s[1] > 1440 && min < s[1] - 1440) { st.open = true; st.when = clock(s[1] - 1440); return st; }
        }
        for (int[] s : week.get(today)) {
            if (min >= s[0] && min < s[1]) {
                st.open = true;
                st.when = s[1] >= 1440 && s[1] - 1440 < 1 ? "midnight" : clock(s[1] % 1440);
                return st;
            }
        }
        for (int k = 0; k < 7; k++) {                                            // when it opens next
            int day = (today + k) % 7;
            int best = Integer.MAX_VALUE;
            for (int[] s : week.get(day)) if ((k > 0 || s[0] > min) && s[0] < best) best = s[0];
            if (best != Integer.MAX_VALUE) {
                String d = k == 0 ? "" : k == 1 ? "tmrw " : new String[]{"mon ", "tue ", "wed ", "thu ", "fri ", "sat ", "sun "}[day];
                st.when = d + clock(best);
                return st;
            }
        }
        return st;
    }

    static String clock(int m) {
        m = ((m % 1440) + 1440) % 1440;
        if (Config.CLOCK_24H) return String.format(Locale.US, "%d:%02d", m / 60, m % 60);
        int h = m / 60, mm = m % 60;
        String ap = h < 12 ? "am" : "pm";
        h = h % 12 == 0 ? 12 : h % 12;
        if (m == 0) return "midnight";
        if (m == 720) return "noon";
        return mm == 0 ? h + " " + ap : String.format(Locale.US, "%d:%02d %s", h, mm, ap);
    }
}
