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

    /** Czy zamrażanie Androida jest wyłączone, wg „dumpsys activity cao" i ustawień: true, false albo null, gdy nie wiadomo. */
    public static Boolean off(String s) {
        if (s.matches("(?s).*cached_apps_freezer=disabled.*")) return true;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("use_freezer=(true|false)").matcher(s);
        Boolean b = null;
        while (m.find()) b = m.group(1).equals("false");
        return b;
    }
}
