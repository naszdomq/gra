package pl.maciek.chlodnik.core;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wyciąga fakty z raportów systemu. Nieznany format daje pusty wynik, nigdy zgadywanie. */
public final class Dumps {
    /** Najwyższa temperatura danego typu: 0 procesor, 1 grafika, 3 obudowa. NaN = brak danych. */
    public static double heat(String s, int type) {
        int i = s.indexOf("Current temperatures from HAL");
        if (i < 0) i = 0;
        int end = s.indexOf("Current cooling devices", i);
        String part = end > i ? s.substring(i, end) : s.substring(i);
        Matcher m = Pattern.compile("Temperature\\{mValue=([-\\d.]+), mType=(\\d+)").matcher(part);
        double best = Double.NaN;
        while (m.find()) {
            double v = Double.parseDouble(m.group(1));
            if (Integer.parseInt(m.group(2)) == type && v > 0 && v < 130 && !(v <= best)) best = v;
        }
        return best;
    }

    /** uid -> od ilu sekund trzyma telefon obudzony. */
    public static Map<Integer, Long> wakeLocks(String s) {
        Map<Integer, Long> out = new LinkedHashMap<>();
        for (String l : s.split("\n")) {
            if (!l.trim().startsWith("PARTIAL_WAKE_LOCK")) continue;
            Matcher u = Pattern.compile("ws=WorkSource\\{(\\d+)").matcher(l), v = Pattern.compile("\\(uid=(\\d+)").matcher(l);
            int uid = u.find() ? Integer.parseInt(u.group(1)) : v.find() ? Integer.parseInt(v.group(1)) : -1;
            Matcher t = Pattern.compile("ACQ=-(\\S+)").matcher(l);
            if (uid < 0 || !t.find()) continue;
            out.merge(uid, seconds(t.group(1)), Math::max);
        }
        return out;
    }

    /** "1h2m3s456ms" -> sekundy */
    static long seconds(String s) {
        long r = 0;
        Matcher m = Pattern.compile("(\\d+)(ms|d|h|m|s)").matcher(s);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            switch (m.group(2)) {
                case "d": r += n * 86400; break;
                case "h": r += n * 3600; break;
                case "m": r += n * 60; break;
                case "s": r += n; break;
                default:
            }
        }
        return r;
    }

    /** Apki, dla których teraz pracuje GPS. null = brak danych. */
    public static Set<String> gps(String s) {
        int i = s.indexOf("gps provider");
        if (i < 0) return null;
        Matcher end = Pattern.compile("\n {0,4}\\w+ provider").matcher(s);
        String part = end.find(i + 12) ? s.substring(i, end.start()) : s.substring(i);
        Matcher r = Pattern.compile("ProviderRequest\\[([^\n]*)").matcher(part);
        Set<String> out = new LinkedHashSet<>();
        if (!r.find()) return null;
        if (r.group(1).startsWith("OFF")) return out;
        Matcher p = Pattern.compile("\\d+ ([a-zA-Z]\\w*(?:\\.\\w+)+)").matcher(r.group(1));
        while (p.find()) out.add(p.group(1));
        if (out.isEmpty()) out.add("?");
        return out;
    }

    /** Zadania systemowe, które trwają w tej chwili. */
    public static Set<String> jobs(String s) {
        Set<String> out = new LinkedHashSet<>();
        int i = s.indexOf("Active jobs:");
        if (i < 0) return out;
        int end = s.indexOf("\n\n", i);
        Matcher m = Pattern.compile("JobStatus\\{\\S+ \\S+ (?:<[^>]*> |@\\S+@)?([a-zA-Z]\\w*(?:\\.\\w+)+)/").matcher(end > i ? s.substring(i, end) : s.substring(i));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    public static Set<String> camera(String s) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = Pattern.compile("Client [Pp]ackage(?: [Nn]ame)?: ([a-zA-Z]\\w*(?:\\.\\w+)+)").matcher(s);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    public static boolean hotspot(String s) {
        return Pattern.compile("- TetheredState").matcher(s).find();
    }

    public static boolean fiveG(String s) {
        int log = s.toLowerCase().indexOf("local log"); // dalej jest historia, nie stan obecny
        return Pattern.compile("nrState=CONNECTED").matcher(log > 0 ? s.substring(0, log) : s).find();
    }

    public static final class Usage {
        /** podzespół -> mAh */
        public final Map<String, Double> parts = new LinkedHashMap<>();
        /** uid -> mAh */
        public final Map<Integer, Double> uids = new LinkedHashMap<>();
        public double drain;
    }

    /** Zużycie prądu od ostatniego ładowania, liczone przez Androida. */
    public static Usage usage(String s) {
        Usage u = new Usage();
        int i = s.indexOf("Estimated power use");
        if (i < 0) return u;
        boolean global = false;
        for (String l : s.substring(i).split("\n")) {
            String t = l.trim();
            Matcher d = Pattern.compile("Computed drain: ([\\d.]+)").matcher(t);
            if (d.find()) u.drain = Double.parseDouble(d.group(1));
            if (t.startsWith("Global")) { global = true; continue; }
            Matcher m = Pattern.compile("^(?:UID|Uid) (u\\d+a\\d+|\\d+): ([\\d.]+)").matcher(t);
            if (m.find()) {
                global = false;
                u.uids.merge(uid(m.group(1)), Double.parseDouble(m.group(2)), Double::sum);
                continue;
            }
            m = Pattern.compile("^([a-z][a-z_ ]*): ([\\d.]+)").matcher(t);
            if (global && m.find()) u.parts.merge(m.group(1), Double.parseDouble(m.group(2)), Math::max);
        }
        return u;
    }

    static int uid(String s) {
        if (!s.startsWith("u")) return Integer.parseInt(s);
        String[] p = s.substring(1).split("a");
        return Integer.parseInt(p[0]) * 100000 + 10000 + Integer.parseInt(p[1]);
    }
}
