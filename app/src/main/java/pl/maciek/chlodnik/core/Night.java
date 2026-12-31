package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Samouk baterii: porównuje okna czuwania ze sztuczkami i bez, i mówi, które naprawdę oszczędzają na tym telefonie. */
public final class Night {
    /** Sztuczki są bitami układu: 1 = szybszy głęboki sen, 2 = internet w tle zbierany w paczki. */
    public static final int STEPS = 1, BREATH = 2;
    public static final int KEEP = 48, MIN = 4, MAX = 12;
    /** mAh na godzinę: mniejsza różnica nie jest warta ruszania telefonu (ok. 0,25% na godzinę). */
    private static final double WORTH = 12;

    public static final class Win {
        public final int mix;
        public final double h, mah, awake;
        public Win(int mix, double h, double mah, double awake) { this.mix = mix; this.h = h; this.mah = mah; this.awake = awake; }
        public String line() { return String.format(Locale.ROOT, "%d;%.3f;%.1f;%.3f", mix, h, mah, awake); }
        double rate() { return mah / h; }
        double weight() { return Math.min(h, 2); }
    }

    public static List<Win> parse(String s) {
        List<Win> l = new ArrayList<>();
        for (String x : (s == null ? "" : s).split("\n")) try {
            String[] p = x.split(";");
            Win w = new Win(Integer.parseInt(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]));
            if (w.mix >= 0 && w.mix <= 3 && w.h > 0) l.add(w);
        } catch (RuntimeException ignored) { }
        return l;
    }

    public static String text(List<Win> l) {
        StringBuilder s = new StringBuilder();
        for (Win w : l.subList(Math.max(0, l.size() - KEEP), l.size())) s.append(w.line()).append('\n');
        return s.toString();
    }

    /** Wynik jednej sztuczki. diff < 0 = oszczędza tyle mAh na godzinę. */
    public static final class Verdict {
        public int with, without;
        public double diff = Double.NaN;
        /** 0 jeszcze nie wiadomo, 1 pomaga, 2 bez różnicy, 3 szkodzi */
        public int state;
    }

    /** Druga sztuczka jest w obu grupach po równo, bo układy są losowane po kolei; różnicę liczymy osobno dla każdego jej stanu. */
    public static Verdict verdict(List<Win> l, int bit) {
        Verdict v = new Verdict();
        double sum = 0, var = 0, all = 0;
        for (int other = 0; other <= 3; other++) {
            if ((other & bit) != 0) continue;
            double[] a = mean(l, other | bit), b = mean(l, other);
            v.with += (int) a[2]; v.without += (int) b[2];
            if (a[2] < 2 || b[2] < 2) continue;
            double w = Math.min(a[2], b[2]);
            sum += w * (a[0] - b[0]); var += w * w * (a[1] + b[1]); all += w;
        }
        if (all == 0) return v;
        v.diff = sum / all;
        double t = v.diff / Math.max(1, Math.sqrt(var) / all);
        int n = Math.min(v.with, v.without);
        if (n < MIN) return v;
        if (v.diff < -WORTH && t < -2.5) v.state = 1;
        else if (v.diff > WORTH && t > 2.5) v.state = 3;
        else if (n >= MAX) v.state = 2;
        return v;
    }

    /** {średnia, kwadrat jej błędu, liczba okien} */
    private static double[] mean(List<Win> l, int mix) {
        double w = 0, s = 0, q = 0; int n = 0;
        for (Win x : l) if (x.mix == mix) { w += x.weight(); s += x.weight() * x.rate(); n++; }
        if (n == 0) return new double[3];
        double m = s / w;
        for (Win x : l) if (x.mix == mix) q += x.weight() * (x.rate() - m) * (x.rate() - m) / w;
        return new double[]{m, n < 2 ? 0 : q / (n - 1), n};
    }

    /**
     * Następny układ. allowed = sztuczki możliwe teraz. Dopóki nie wiadomo, najrzadziej próbowany układ;
     * gdy wiadomo, zostaje to, co pomaga, a co szóste okno jest bez sztuczek, żeby wynik był nadal sprawdzany.
     */
    public static int next(List<Win> l, int allowed, int seed) {
        int open = 0, good = 0;
        for (int bit : new int[]{STEPS, BREATH}) {
            if ((allowed & bit) == 0) continue;
            int s = verdict(l, bit).state;
            if (s == 0) open |= bit; else if (s == 1) good |= bit;
        }
        if (open == 0) return Math.floorMod(seed, 6) == 5 ? 0 : good;
        int best = 0; double least = Double.MAX_VALUE;
        for (int i = 0; i <= 3; i++) {
            int m = i ^ Math.floorMod(seed, 4); // kolejność przy remisie za każdym razem inna
            if ((m & ~open) != 0) continue;
            int n = 0;
            for (Win w : l) if (w.mix == (m | good)) n++;
            if (n < least) { least = n; best = m | good; }
        }
        return best;
    }
}
