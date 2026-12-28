package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Rachunki, które nie wymagają pełnego dostępu: waty i nagranie gry. */
public final class Lab {
    /** Jednostka prądu: 1 = mikroampery, 2 = miliampery, 0 = nie wiadomo. Wołać tylko przy włączonym ekranie. */
    public static int unit(double raw) {
        raw = Math.abs(raw);
        return raw >= 40_000 ? 1 : raw >= 50 && raw <= 15_000 ? 2 : 0;
    }

    public static double watts(double raw, int unit, double volt) {
        if (unit == 0 || raw == 0 || volt < 2 || volt > 10) return Double.NaN;
        double w = Math.abs(raw) / (unit == 1 ? 1e6 : 1e3) * volt;
        return w > 40 ? Double.NaN : w;
    }

    public static double median(List<Double> l) {
        List<Double> s = new ArrayList<>();
        for (double d : l) if (!Double.isNaN(d)) s.add(d);
        if (s.isEmpty()) return Double.NaN;
        Collections.sort(s);
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }

    static String n(double d) { return String.valueOf(Math.round(d * 10) / 10.0).replace('.', ','); }

    /** Stopnie ostrzeżeń podczas gry: w górę po minucie, w dół dopiero po 3 minutach, żeby nic nie migało. */
    public static final class Ladder {
        static final double[] UP = {39, 41, 43, 45};
        public int level;
        private long upSince = -1, downSince = -1;

        public int step(double t, long now) {
            int want = 0;
            for (double u : UP) if (t >= u) want++;
            if (want >= 4) { level = 4; upSince = downSince = -1; return level; }
            if (want > level) {
                downSince = -1;
                if (upSince < 0) upSince = now;
                if (now - upSince >= 60_000) { level++; upSince = -1; }
            } else if (level > 0 && t <= UP[level - 1] - 1.5) {
                upSince = -1;
                if (downSince < 0) downSince = now;
                if (now - downSince >= 180_000) { level--; downSince = -1; }
            } else upSince = downSince = -1;
            return level;
        }
    }

    /** Nagranie z używania telefonu. */
    public static final class Rec {
        public double startTemp = Double.NaN, peak = Double.NaN, lastTemp, headroom = Double.NaN;
        public int samples, charging, weak, mobile, bright, brightN, cpuRounds, gpuSum, gpuN, status;
        public long start, end, warmAt = -1, hotAt = -1;
        public final Map<String, List<Double>> watts = new LinkedHashMap<>();
        public final Map<String, Double> cpu = new LinkedHashMap<>();

        public void add(long now, double t, double w, String app, boolean chg, boolean mob, int signal, int brightness) {
            if (samples++ == 0) { start = now; startTemp = peak = t; }
            end = now;
            lastTemp = t;
            peak = Math.max(peak, t);
            if (t >= 39 && warmAt < 0) warmAt = now;
            if (t >= 43 && hotAt < 0) hotAt = now;
            if (chg) charging++;
            if (mob) { mobile++; if (signal >= 0 && signal <= 1) weak++; }
            if (brightness >= 0) { bright += brightness; brightN++; }
            if (!chg && !Double.isNaN(w) && app != null) watts.computeIfAbsent(app, k -> new ArrayList<>()).add(w);
        }

        public double minutes() { return (end - start) / 60_000.0; }

        /** Wnioski. "!" na początku = rzecz do zmiany. game może być null. */
        public List<String> verdict(String game) {
            List<String> o = new ArrayList<>();
            double min = minutes();
            if (samples < 12) { o.add(" Nagranie było za krótkie. Potrzeba przynajmniej minuty, a najlepiej 10."); return o; }
            o.add(" Czas: " + Math.round(min) + " min. Bateria: " + n(startTemp) + "° na początku, najwyżej " + n(peak) + "°."
                    + (warmAt >= 0 && startTemp < 39 ? " 39° po " + Math.max(1, Math.round((warmAt - start) / 60_000.0)) + " min." : ""));
            if (charging > samples * 0.2) o.add("!Telefon był ładowany podczas używania. To jedna z najmocniejszych przyczyn, więc graj bez kabla.");
            if (mobile > 0 && weak > mobile * 0.3) o.add("!Słaby zasięg przez " + Math.round(100.0 * weak / mobile) + "% czasu z siecią komórkową. Modem grzeje wtedy dodatkowo. Zmień miejsce albo użyj Wi-Fi.");
            if (brightN > 0 && bright / brightN >= 75) o.add("!Jasność była wysoka, średnio " + bright / brightN + "%. Zmniejsz ją.");
            double others = 0, own = 0;
            String worst = null;
            if (cpuRounds > 0) {
                for (Map.Entry<String, Double> e : cpu.entrySet()) {
                    double v = e.getValue() / cpuRounds;
                    if (e.getKey().equals(game)) own = v;
                    else { others += v; if (worst == null || e.getValue() > cpu.get(worst)) worst = e.getKey(); }
                }
                if (game != null) o.add(" Średnio: " + game + " " + Math.round(own) + "% rdzenia, reszta razem " + Math.round(others) + "%."
                        + (gpuN > 0 ? " Grafika: " + gpuSum / gpuN + "%." : ""));
                if (worst != null && cpu.get(worst) / cpuRounds >= 25)
                    o.add("!Poza tym najmocniej pracowało: " + worst + " (" + Math.round(cpu.get(worst) / cpuRounds) + "% rdzenia).");
            }
            String top = null;
            double tw = 0;
            for (Map.Entry<String, List<Double>> e : watts.entrySet())
                if (e.getValue().size() >= 12) {
                    double w = median(e.getValue());
                    o.add(" " + e.getKey() + ": około " + n(w) + " W.");
                    if (w > tw) { tw = w; top = e.getKey(); }
                }
            if (game != null && peak >= 39 && (cpuRounds > 0 ? own > others * 1.5 : game.equals(top)))
                o.add("!Najwięcej ciepła idzie z samej gry, a nie z apek w tle.");
            if (peak >= 45) o.add("!45° lub więcej to za dużo dla baterii. Rób przerwy i zdejmij etui.");
            if (status >= 3) o.add("!Android sam zwalniał telefon z powodu temperatury, stąd możliwe przycięcia.");
            if (cpuRounds == 0) o.add(" Bez pełnego dostępu widzę łączny pobór, ale nie to, ile pracuje każda apka w tle.");
            return o;
        }
    }
}
