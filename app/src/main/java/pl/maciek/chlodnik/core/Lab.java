package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Rachunki dla metod, które nie wymagają pełnego dostępu: waty, próba krok po kroku, nagranie gry. */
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

    static double spread(List<Double> l) {
        double m = median(l);
        List<Double> d = new ArrayList<>();
        for (double x : l) if (!Double.isNaN(x)) d.add(Math.abs(x - m));
        return d.isEmpty() ? 0 : median(d) * 1.4826;
    }

    static String n(double d) { return String.valueOf(Math.round(d * 10) / 10.0).replace('.', ','); }

    /**
     * Próba: ciemny ekran, jasny, ciemny, tryb samolotowy (może być pusty), ciemny.
     * Różnica liczy się tylko wtedy, gdy wystaje ponad szum i ponad rozjazd kroków porównawczych.
     */
    public static List<String> judge(List<Double> a1, List<Double> bright, List<Double> a2, List<Double> air, List<Double> a3) {
        List<String> out = new ArrayList<>();
        double x1 = median(a1), x2 = median(a2), b = median(bright), c = median(air), x3 = median(a3);
        if (Double.isNaN(x1) || Double.isNaN(x2) || Double.isNaN(b)) {
            out.add("!Telefon nie podaje poboru prądu, więc ta próba nic tu nie pokaże. Użyj nagrywania albo pełnego dostępu.");
            return out;
        }
        double base = (x1 + x2) / 2;
        boolean shaky = Math.abs(x1 - x2) > Math.max(0.3, base * 0.25);
        if (shaky) out.add("!Pobór skakał sam z siebie (" + n(x1) + " → " + n(x2) + " W). Coś pracuje zrywami w tle, więc powtórz próbę.");
        double noise = Math.max(0.25, Math.max(Math.abs(x1 - x2), 1.5 * Math.max(spread(a1), spread(bright)) / Math.sqrt(Math.max(1, a1.size() / 5.0))));
        double screen = b - base;
        out.add(screen > noise ? (screen >= 1.5 ? "!" : " ") + "Jasny ekran dokłada około " + n(screen) + " W."
                + (screen >= 1.5 ? " To dużo, więc jasność mocno wpływa na grzanie." : "") : " Jasność ekranu prawie nie zmienia poboru.");
        double rest = base;
        if (!Double.isNaN(c)) {
            double ref = Double.isNaN(x3) ? x2 : (x2 + x3) / 2, radio = ref - c;
            double rn = Math.max(0.25, Double.isNaN(x3) ? 0 : Math.abs(x2 - x3));
            rest = c;
            out.add(radio > rn && radio >= 0.5 ? "!Sieć i apki, które z niej korzystają, dokładają około " + n(radio) + " W. To mocny trop, zwłaszcza na LTE i 5G."
                    : " Tryb samolotowy prawie nic nie zmienił, więc sieć raczej nie jest winna.");
        } else out.add(" Sieci nie sprawdziłem, bo krok z trybem samolotowym został pominięty.");
        out.add(rest > 1.8 ? "!Przy ciemnym ekranie" + (Double.isNaN(c) ? "" : " i bez sieci") + " telefon nadal bierze około " + n(rest)
                + " W. Coś pracuje w środku: apka w tle albo system. Która dokładnie, pokaże pełny dostęp."
                : " Spoczynkowy pobór to około " + n(rest) + " W i wygląda zwyczajnie.");
        boolean any = false;
        for (String s : out) any |= s.startsWith("!");
        if (!any) out.add(" W czasie próby nic się nie wyróżniło. Jeśli grzanie wraca tylko czasem, nagraj chwilę, w której się pojawia.");
        return out;
    }

    /** Wynik porównania metody: ile watów mniej i czy to pewne. */
    public static final class Gain {
        public double before = Double.NaN, watts = Double.NaN, noise;
        /** 1 = działa, 0 = bez pewnej różnicy, -1 = szkodzi, -2 = brak danych */
        public int verdict = -2;
        public int percent() { return before > 0 ? (int) Math.round(100 * watts / before) : 0; }
    }

    /**
     * Każdy pomiar z metodą porównujemy ze średnią pomiaru tuż przed nim i tuż po nim,
     * więc powolne nagrzewanie i rozładowanie baterii się znoszą. Liczy się dopiero różnica ponad szum.
     */
    public static Gain gain(List<List<Double>> pre, List<List<Double>> on, List<List<Double>> post) {
        Gain g = new Gain();
        List<Double> d = new ArrayList<>(), base = new ArrayList<>();
        double drift = 0;
        for (int i = 0; i < on.size(); i++) {
            double a = median(pre.get(i)), b = median(post.get(i)), x = median(on.get(i));
            if (Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(x)) return g;
            d.add((a + b) / 2 - x);
            base.add((a + b) / 2);
            drift = Math.max(drift, Math.abs(a - b));
        }
        if (d.isEmpty()) return g;
        double sum = 0, sb = 0;
        for (double x : d) sum += x;
        for (double x : base) sb += x;
        g.watts = sum / d.size();
        g.before = sb / base.size();
        double dis = 0;
        for (double x : d) dis = Math.max(dis, Math.abs(x - g.watts));
        g.noise = Math.max(Math.max(0.05, g.before * 0.03), Math.max(dis, drift / 2));
        g.verdict = g.watts > g.noise ? 1 : g.watts < -g.noise ? -1 : 0;
        return g;
    }

    /** Stopnie chłodzenia podczas gry: w górę po minucie, w dół dopiero po 3 minutach, żeby nic nie migało. */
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
                o.add("!Najwięcej ciepła idzie z samej gry. Pomoże 60 zamiast 90/120 klatek, niższa rozdzielczość i niższe efekty w ustawieniach gry. Przy dużym upale ustaw 30 klatek.");
            if (peak >= 45) o.add("!45° lub więcej to za dużo dla baterii. Rób przerwy i zdejmij etui.");
            if (status >= 3) o.add("!Android sam zwalniał telefon z powodu temperatury, stąd możliwe przycięcia.");
            if (cpuRounds == 0) o.add(" Bez pełnego dostępu widzę łączny pobór, ale nie to, ile pracuje każda apka w tle.");
            return o;
        }
    }
}
