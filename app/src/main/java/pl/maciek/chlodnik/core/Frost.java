package pl.maciek.chlodnik.core;

import java.util.*;

/** Zamrażarka: apki odłożone do pamięci powinny stać w miejscu. Niektóre telefony zostawiają je włączone i one po cichu grzeją. */
public final class Frost {
    /** Od tej wartości Android uważa apkę za odłożoną do pamięci: nie gra, nie jest widoczna, nic dla nikogo nie robi. */
    public static final int CACHED = 900;

    public static boolean name(String s) { return s.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+(:[A-Za-z0-9_.]+)?"); }

    public static String pkg(String process) { return process.split(":")[0]; }

    /** Procesy apek z pamięci, które mimo to pracują, od najcięższego. */
    public static List<ProcSampler.Proc> awake(List<ProcSampler.Proc> all) {
        List<ProcSampler.Proc> l = new ArrayList<>();
        for (ProcSampler.Proc p : all) if (p.adj >= CACHED && p.uid % 100000 >= 10000 && p.cpu >= 1 && name(p.name)) l.add(p);
        l.sort((a, b) -> Double.compare(b.cpu, a.cpu));
        return l;
    }

    public static double load(List<ProcSampler.Proc> l) {
        double d = 0;
        for (ProcSampler.Proc p : l) d += p.cpu;
        return d;
    }

    /** Czy zamrażanie Androida jest wyłączone, wg „dumpsys activity" i ustawień: true, false albo null, gdy nie wiadomo. */
    public static Boolean off(String s) {
        if (s.matches("(?s).*cached_apps_freezer=disabled.*")) return true;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("use_freezer=(true|false)").matcher(s);
        Boolean b = null;
        while (m.find()) b = m.group(1).equals("false");
        return b;
    }

    public enum Act { FREEZE, KILL }

    /**
     * Kogo z pamięci ruszyć. Zamrożenie kosztuje 20-40 ms procesora i więcej u dużych apek, tyle co drobna pobudka,
     * więc liczy się średnia z całej przerwy między spojrzeniami i to, czy apka robi to znowu.
     */
    public static final class Watch {
        /** Średnio tyle procent rdzenia to już praca; od STRONG nie czekamy na powtórkę. */
        public static final double WORK = 2, STRONG = 10;
        private static final long HOUR = 3600_000L;
        private Map<String, long[]> last = new HashMap<>();
        private long at;
        private final Map<String, List<Long>> hits = new HashMap<>();
        /** Średnie z ostatniego spojrzenia. */
        public final Map<String, Double> cpu = new HashMap<>();

        /** Wiersze modułu: nazwa, proces, setne sekundy pracy. Zwraca {proces -> co zrobić}. */
        public Map<String, Act> step(long now, String rows) {
            Map<String, long[]> next = new HashMap<>();
            Map<String, Act> out = new TreeMap<>();
            double sec = (now - at) / 1000.0;
            cpu.clear();
            for (List<Long> l : hits.values()) l.removeIf(t -> now - t > HOUR || t > now);
            hits.values().removeIf(List::isEmpty);
            for (String r : rows.split("\n")) {
                String[] f = r.split("\t");
                if (f.length != 3 || !name(f[0])) continue;
                long t = Long.parseLong(f[2]);
                next.put(f[1], new long[]{t});
                long[] old = last.get(f[1]);
                if (old == null || sec < 60 || sec > 1800) continue; // w pamięci musi być na obu końcach
                double c = (t - old[0]) / sec;
                if (c < WORK) continue;
                cpu.merge(f[0], c, Math::max);
                List<Long> l = hits.computeIfAbsent(f[0], k -> new ArrayList<>());
                if (l.isEmpty() || l.get(l.size() - 1) != now) l.add(now);
                if (l.size() >= 4) out.put(f[0], Act.KILL);
                else if (l.size() >= 2 || c >= STRONG) out.put(f[0], Act.FREEZE);
            }
            last = next;
            at = now;
            return out;
        }

        public void forget(String pkg) { hits.keySet().removeIf(n -> pkg(n).equals(pkg)); }
    }
}
