package pl.maciek.chlodnik.core;

import java.util.List;
import java.util.Set;

/** Decyzje o przeglądarce: kiedy uspokajać strony i w jakim stanie jest łatka Chrome. */
public final class Web {
    private Web() { }

    public static final String CHROME = "com.android.chrome";
    /** Chrome pomija pierwsze słowo, więc służy za podpis. Żadna z flag nie dotyka zabezpieczeń ani wyglądu stron. */
    public static final String LINE = "chlodnik --force-prefers-reduced-motion --blink-settings=imageAnimationPolicy=1 --enable-features=CommandLineOnNonRooted";

    /** Procent rdzenia, od którego strona grzeje. */
    static final double HOT = 60;

    /** Przeglądarka z ekranu, zajęta w dwóch ostatnich wierszach, albo null. */
    public static String busy(List<Detective.Row> rows, Set<String> browsers, long now) {
        int n = rows.size();
        if (n < 2) return null;
        Detective.Row a = rows.get(n - 2), b = rows.get(n - 1);
        if (!b.screen || !a.screen || !a.app.equals(b.app) || !browsers.contains(b.app)) return null;
        if (now - b.t > 2 * 60_000L || b.t - a.t > 5 * 60_000L || b.t > now + 60_000L) return null;
        return a.cpu.getOrDefault(b.app, 0.0) >= HOT && b.cpu.getOrDefault(b.app, 0.0) >= HOT ? b.app : null;
    }

    /** Zużycie samej przeglądarki (wszystkie jej procesy) i rysowania ekranu. */
    public static double load(List<ProcSampler.Proc> l, String pkg) {
        double s = 0;
        for (ProcSampler.Proc p : l)
            if (p.name.equals(pkg) || p.name.startsWith(pkg + ":") || p.name.startsWith(pkg + "_") || p.name.endsWith("/surfaceflinger")) s += p.cpu;
        return s;
    }

    public static boolean helped(double before, double after) { return before > 0 && after <= before * 0.8; }

    /** Skala animacji: 1 = zwykła. Brak wpisu znaczy 1, a śmieci traktujemy jak wybór użytkownika. */
    public static boolean normal(String scale) {
        if (scale == null || scale.isEmpty() || scale.equals("null")) return true;
        try { return Float.parseFloat(scale) == 1f; } catch (NumberFormatException e) { return false; }
    }

    /** Ile gorących chwil z ostatnich 48 godzin, co najmniej 20 minut od siebie, było głównie przez Chrome. */
    public static int hot(List<Detective.Row> rows, long now) {
        int n = 0;
        long last = 0;
        for (Detective.Row r : rows) {
            if (now - r.t > 48 * 3600_000L || r.t > now || !(r.temp >= 38.5 || r.skin >= 50)) continue;
            double c = r.cpu.getOrDefault(CHROME, 0.0);
            if (c < HOT) continue;
            boolean top = true;
            for (double x : r.cpu.values()) top &= x <= c;
            if (!top || n > 0 && r.t - last < 20 * 60_000L) continue;
            last = r.t;
            n++;
        }
        return n;
    }

    /** brak, nasz, stary (nasz, ale zmieniony albo z innej wersji), obcy. */
    public static String kind(String file) {
        if (file == null) return "brak";
        String s = file.trim();
        return s.equals(LINE) ? "nasz" : s.equals("chlodnik") || s.startsWith("chlodnik ") ? "stary" : "obcy";
    }

    /** Czy działający Chrome wczytał plik: tak, nie albo ? (dziennik nie sięga już jego startu). Czasy w sekundach. */
    public static String proof(String flags, double firstLog, double start) {
        if (flags.contains("/data/local/tmp/chrome-command-line")) return "tak";
        return firstLog > 0 && start > 0 && Math.abs(firstLog - start) < 3 ? "nie" : "?";
    }
}
