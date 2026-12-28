package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the machine-readable battery statistics: what each uid did since the last charge.
 *
 * Feed it `dumpsys batterystats -c` (live statistics). `--checkin` has the same line format, but it
 * prints the last COMPLETED cycle when one is stored, and deletes it, so it can describe an old day.
 *
 * Line: version,uid,category,type,values... Only category "l" (since charged) is read.
 * "Checked" = seen in AOSP source while writing this; "from memory" = known layout, not re-checked.
 */
public final class Stats {
    public static final class Uid {
        /** Estimated charge used, foreground included. */
        public double mah;
        /** Partial wakelock minutes; background only when the phone reports it. */
        public double wakeMin;
        /** User + system, summed over cores, so it can exceed the elapsed time. */
        public double cpuMin;
        /** Minutes on top of the screen. */
        public double fgMin;
        public double mobileMb, gpsMin;
    }

    /** Time on battery since the last charge; 0 = unknown, so rates must not be computed. */
    public double hours;
    public double screenOnMin;
    /** Usable-looking lines; few of them together with hours = 0 means an empty or cut dump. */
    public int lines;
    /** dumpsys gave up before the end, so the numbers are missing, not zero. */
    public boolean timeout;
    public final Map<Integer, Uid> uids;

    private Stats(Map<Integer, Uid> m) { uids = m; }

    private static final int MAX_LINE = 8192, MAX_UIDS = 20000;
    /** Limit used when the dump does not say how long the phone ran on battery. */
    private static final double FALLBACK_MIN = 7 * 24 * 60, MAX_HOURS = 60 * 24;
    private static final double MAX_CORES = 10, MAX_MAH = 100_000, MAX_MB = 10_000_000;

    private static final class Raw {
        double mah, cpuMs, topMs, fgMs, bytes, gpsMs, wakeMs, aggMs = -1;
    }

    public static Stats parse(String s) {
        Map<Integer, Raw> raw = new LinkedHashMap<>();
        double batteryMs = -1, screenMs = -1;
        int lines = 0;
        int n = s == null ? 0 : s.length();
        for (int a = 0; a < n; ) {
            int b = s.indexOf('\n', a);
            if (b < 0) b = n;
            int from = a, to = b;
            a = b + 1;
            while (to > from && s.charAt(to - 1) <= ' ') to--;
            while (from < to && s.charAt(from) <= ' ') from++;
            if (to - from < 8 || to - from > MAX_LINE) continue;
            // cheap rejection of history lines (9,h,... and 9,hsp,...), which are most of the dump
            int c1 = s.indexOf(',', from);
            if (c1 < 0 || c1 + 1 >= to || !digit(s.charAt(from)) || !digit(s.charAt(c1 + 1))) continue;
            int c2 = s.indexOf(',', c1 + 1);
            if (c2 < 0 || c2 + 2 >= to || s.charAt(c2 + 1) != 'l' || s.charAt(c2 + 2) != ',') continue;
            int uid = uid(s, c1 + 1, c2);
            if (uid < 0) continue;
            lines++;

            List<String> f = split(s, c2 + 3, to); // f[0] = type, f[1..] = values
            String type = f.get(0);
            if (uid == 0 && type.equals("bt")) {
                // from memory: startCount, batteryRealtime ms, batteryUptime, totalRealtime, ...
                if (batteryMs < 0 && f.size() > 3 && num(f, 2) > 0) batteryMs = num(f, 2);
                continue;
            }
            if (uid == 0 && type.equals("m")) {
                // from memory: screenOn ms, phoneOn ms, ...
                if (screenMs < 0) screenMs = num(f, 1);
                continue;
            }
            switch (type) {
                case "pwi": case "wl": case "awl": case "cpu": case "st": case "fg": case "nt": case "sr": break;
                default: continue;
            }
            Raw r = raw.get(uid);
            if (r == null) {
                if (raw.size() >= MAX_UIDS) continue;
                r = new Raw();
            }
            if (read(type, f, r)) raw.put(uid, r);
        }
        Stats st = finish(raw, batteryMs, screenMs);
        st.lines = lines;
        st.timeout = s != null && s.contains("DUMP TIMEOUT");
        return st;
    }

    /** Returns false when the line carried nothing usable. */
    private static boolean read(String type, List<String> f, Raw r) {
        switch (type) {
            case "pwi": { // from memory: "uid", mAh, hide, ... ; other labels (scrn, cell) are not apps
                double v = num(f, 2);
                if (!f.get(1 < f.size() ? 1 : 0).equals("uid") || v < 0 || v > MAX_MAH) return false;
                r.mah = Math.max(r.mah, v);
                return true;
            }
            case "cpu": { // checked: user ms, system ms, 0
                double u = num(f, 1), k = num(f, 2);
                if (u < 0 || k < 0) return false;
                r.cpuMs = Math.max(r.cpuMs, u + k);
                return true;
            }
            case "st": { // from memory: ms per state: top, fg service, foreground, background, ...
                // Only "top": the other two states also cover work the user cannot see.
                double v = num(f, 1);
                if (v < 0 || f.size() < 4) return false;
                r.topMs = Math.max(r.topMs, v);
                return true;
            }
            case "fg": { // from memory: visible activity ms, count
                double v = num(f, 1);
                if (v < 0) return false;
                r.fgMs = Math.max(r.fgMs, v);
                return true;
            }
            case "nt": { // from memory: mobile rx bytes, mobile tx bytes, wifi rx, wifi tx, ...
                double rx = num(f, 1), tx = num(f, 2);
                if (rx < 0 || tx < 0) return false;
                r.bytes = Math.max(r.bytes, rx + tx);
                return true;
            }
            case "sr": { // from memory: handle, shared ms, count, bgCount, actual ms, bgActual ms
                if (f.size() < 3 || !f.get(1).equals("-10000")) return false; // -10000 = GPS
                double v = Math.max(num(f, 2), num(f, 5));
                if (v < 0) return false;
                r.gpsMs = Math.max(r.gpsMs, v);
                return true;
            }
            case "awl": { // from memory: partial ms, background partial ms; overlaps already removed
                double all = num(f, 1), bg = num(f, 2);
                if (all < 0) return false;
                r.aggMs = Math.max(r.aggMs, bg < 0 ? all : Math.min(all, bg));
                return true;
            }
            case "wl": {
                double v = wake(f);
                if (v < 0) return false;
                r.wakeMs += v;
                return true;
            }
            default: return false;
        }
    }

    /**
     * Checked: name, then blocks tagged f, p, bp, w. From memory: a block is ms,tag,count,current,max,total.
     * AOSP turns commas in the name into "_"; vendors may not, so tags are searched from the end.
     */
    private static double wake(List<String> f) {
        double bg = block(f, "bp");
        return bg >= 0 ? bg : block(f, "p");
    }

    private static double block(List<String> f, String tag) {
        for (int i = f.size() - 2; i >= 3; i--)
            if (f.get(i).equals(tag) && num(f, i - 1) >= 0 && num(f, i + 1) >= 0) return num(f, i - 1);
        return -1;
    }

    private static Stats finish(Map<Integer, Raw> raw, double batteryMs, double screenMs) {
        Map<Integer, Uid> out = new LinkedHashMap<>();
        Stats st = new Stats(Collections.unmodifiableMap(out));
        double h = batteryMs / 3_600_000;
        st.hours = h > 0 && h <= MAX_HOURS ? h : 0;
        double cap = st.hours > 0 ? st.hours * 60 : FALLBACK_MIN;
        st.screenOnMin = min(screenMs, cap);
        for (Map.Entry<Integer, Raw> e : raw.entrySet()) {
            Raw r = e.getValue();
            Uid u = new Uid();
            u.mah = r.mah;
            u.wakeMin = min(r.aggMs >= 0 ? r.aggMs : r.wakeMs, cap);
            u.cpuMin = min(r.cpuMs, cap * MAX_CORES);
            // „fg" liczy też apkę zostawioną na wierzchu przy zgaszonym ekranie.
            u.fgMin = min(Math.max(r.topMs, r.fgMs), st.screenOnMin > 0 ? st.screenOnMin : cap);
            u.mobileMb = Math.min(r.bytes / 1e6, MAX_MB);
            u.gpsMin = min(r.gpsMs, cap);
            out.put(e.getKey(), u);
        }
        return st;
    }

    private static double min(double ms, double cap) { return Math.max(0, Math.min(ms / 60_000, cap)); }

    private static boolean digit(char c) { return c >= '0' && c <= '9'; }

    /** Full uid, user included (1010123 = app 10123 of user 10); -1 when it is not one. */
    private static int uid(String s, int a, int b) {
        if (b <= a || b - a > 9) return -1;
        int v = 0;
        for (int i = a; i < b; i++) {
            if (!digit(s.charAt(i))) return -1;
            v = v * 10 + s.charAt(i) - '0';
        }
        return v;
    }

    /** Non-negative finite number or -1; no NaN, hex or suffixes that parseDouble would accept. */
    private static double num(List<String> f, int i) {
        if (i < 0 || i >= f.size()) return -1;
        String t = f.get(i);
        if (t.isEmpty() || t.length() > 24 || !digit(t.charAt(0))) return -1;
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            if (!digit(c) && c != '.' && c != 'E' && c != 'e' && c != '-' && c != '+') return -1;
        }
        try {
            double v = Double.parseDouble(t);
            return v >= 0 && v <= 1e18 ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static List<String> split(String s, int a, int b) {
        List<String> l = new ArrayList<>(28);
        for (int i = a; i <= b; i++)
            if (i == b || s.charAt(i) == ',') {
                l.add(s.substring(a, i));
                a = i + 1;
            }
        return l;
    }
}
