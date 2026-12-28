package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Osobisty model cieplny telefonu: dT/dt = (env + R*P - T) / tau, uczony z dziennika (tylko praca na baterii).
 * W oknach do 45 min temperatura startowa i otoczenie są swobodne, a R i tau wspólne. Dzięki temu
 * zaokrąglenia czujnika i zmiany otoczenia mało psują wynik.
 */
public final class Thermal {
    private Thermal() {}

    private static final double MIN = 60000.0, GAP = 4, WINDOW = 45, HOT = 39, LIMIT = 43, HUBER = 0.5;
    private static final long DAY = 86400000L;

    public static final class Model {
        public boolean ok;
        public double r, tauMin, env, error;
        public int points;
        double maxWatts, rSe;

        public double predict(double temp, double watts, double minutes) {
            double k = Math.exp(-Math.max(0, minutes) / tauMin);
            return (env + r * watts) * (1 - k) + temp * k;
        }

        public double minutesTo(double limit, double temp, double watts) {
            if (temp >= limit) return 0;
            double end = env + r * watts;
            if (!(end > limit) || !(tauMin > 0) || !(temp < limit)) return Double.POSITIVE_INFINITY;
            return tauMin * Math.log((end - temp) / (end - limit));
        }
    }

    public static final class Report {
        public Model model;
        public String forecast = "", body = "", gain = "";
        public double hotToday, hotBefore = Double.NaN;
    }

    /** Ciągły kawałek pracy na baterii. p[i] = średnia moc między i-1 a i. */
    private static final class Win {
        long[] t;
        double[] temp, p;
        int size() { return t.length; }
    }

    private static final class Fit { double r, tau, cost, se; }

    public static Model fit(List<Detective.Row> rows) {
        Model m = new Model();
        m.r = m.tauMin = m.env = m.error = Double.NaN;
        List<Win> all = windows(clean(rows));
        double minutes = 0, sq = 0;
        int n = 0;
        for (Win w : all) {
            minutes += (w.t[w.size() - 1] - w.t[0]) / MIN;
            n += w.size();
            double mean = 0;
            for (int i = 1; i < w.size(); i++) { mean += w.p[i]; m.maxWatts = Math.max(m.maxWatts, w.p[i]); }
            mean /= w.size() - 1;
            for (int i = 1; i < w.size(); i++) sq += (w.p[i] - mean) * (w.p[i] - mean);
        }
        m.points = n;
        if (n == 0) return m;
        boolean varied = Math.sqrt(sq / n) >= 0.3;

        Fit f = varied ? solve(all) : null;
        if (f == null) return m;
        m.r = f.r;
        m.tauMin = f.tau;
        m.rSe = f.se;
        long last = all.get(all.size() - 1).t[all.get(all.size() - 1).size() - 1];
        List<double[]> pairs = envs(all, f);
        m.env = envAt(pairs, last);
        if (minutes < 120 || all.size() < 4) return m;

        // sprawdzian: co trzecie okno odłożone, otoczenie znane tylko z przeszłości
        List<Win> train = new ArrayList<>(), held = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) (i % 3 == 1 ? held : train).add(all.get(i));
        Fit g = solve(train);
        if (g == null) return m;
        List<double[]> past = envs(all, g);
        double err = 0, still = 0;
        int k = 0;
        for (Win w : held) for (int i = 0; i < w.size(); i++) {
            int j = ahead(w, i, 5);
            if (j < 0) continue;
            double env = envAt(past, w.t[i]);
            if (Double.isNaN(env)) continue;
            double q = Math.exp(-(w.t[j] - w.t[i]) / MIN / g.tau);
            double guess = w.temp[i] * q + env * (1 - q) + g.r * heat(w, i, j, g.tau);
            err += Math.abs(guess - w.temp[j]);
            still += Math.abs(w.temp[i] - w.temp[j]);
            k++;
        }
        if (k < 20) return m;
        m.error = err / k;
        m.ok = m.error <= 1.0 && err < still && f.r > 0.5 && f.r < 12 && f.se < 0.3 * f.r
                && m.env >= -10 && m.env <= 50;
        return m;
    }

    private static List<Detective.Row> clean(List<Detective.Row> rows) {
        List<Detective.Row> l = new ArrayList<>();
        if (rows != null) for (Detective.Row r : rows) if (r != null && r.temp > -20 && r.temp < 80) l.add(r);
        l.sort((a, b) -> Long.compare(a.t, b.t));
        return l;
    }

    private static boolean power(double w) { return w >= 0 && w <= 30; }

    private static List<Win> windows(List<Detective.Row> l) {
        List<Win> out = new ArrayList<>();
        List<Detective.Row> cur = new ArrayList<>();
        for (Detective.Row r : l) {
            if (r.charging) { close(cur, out); continue; }
            if (!cur.isEmpty()) {
                Detective.Row q = cur.get(cur.size() - 1);
                double gap = (r.t - q.t) / MIN;
                if (gap < 0.05) continue;
                // skok ponad 8° między wpisami to błąd czujnika albo luka, nie fizyka
                if (gap > GAP || Math.abs(r.temp - q.temp) > 8 || !power(r.watts) && !power(q.watts)) close(cur, out);
                else if ((r.t - cur.get(0).t) / MIN > WINDOW) { close(cur, out); cur.add(q); }
            }
            cur.add(r);
        }
        close(cur, out);
        return out;
    }

    private static void close(List<Detective.Row> c, List<Win> out) {
        int n = c.size();
        if (n >= 8 && (c.get(n - 1).t - c.get(0).t) / MIN >= 8) {
            Win w = new Win();
            w.t = new long[n];
            w.temp = new double[n];
            w.p = new double[n];
            for (int i = 0; i < n; i++) {
                w.t[i] = c.get(i).t;
                w.temp[i] = c.get(i).temp;
                if (i == 0) continue;
                double a = c.get(i - 1).watts, b = c.get(i).watts;
                w.p[i] = !power(a) ? b : !power(b) ? a : (a + b) / 2;
            }
            out.add(w);
        }
        c.clear();
    }

    private static Fit solve(List<Win> ws) {
        Fit best = null;
        for (double tau = 3; tau < 60.01; tau *= Math.pow(20, 1 / 40.0)) {
            Fit f = solve(ws, tau);
            if (f != null && (best == null || f.cost < best.cost)) best = f;
        }
        return best;
    }

    /** Przy danym tau: T = a + b*exp(-t/tau) + R*F(t), a i b osobne dla okna, R wspólne, odporne wagi. */
    private static Fit solve(List<Win> ws, double tau) {
        int n = ws.size();
        double[][] e = new double[n][], h = new double[n][], w = new double[n][];
        for (int k = 0; k < n; k++) {
            Win x = ws.get(k);
            int s = x.size();
            e[k] = new double[s]; h[k] = new double[s]; w[k] = new double[s];
            Arrays.fill(w[k], 1);
            e[k][0] = 1;
            for (int i = 1; i < s; i++) {
                double q = Math.exp(-(x.t[i] - x.t[i - 1]) / MIN / tau);
                e[k][i] = e[k][i - 1] * q;
                h[k][i] = h[k][i - 1] * q + x.p[i] * (1 - q);
            }
        }
        Fit f = new Fit();
        f.tau = tau;
        for (int pass = 0; pass < 5; pass++) {
            double top = 0, low = 0;
            double[][] hr = new double[n][], tr = new double[n][];
            for (int k = 0; k < n; k++) {
                hr[k] = strip(h[k], e[k], w[k]);
                tr[k] = strip(ws.get(k).temp, e[k], w[k]);
                for (int i = 0; i < hr[k].length; i++) {
                    top += w[k][i] * hr[k][i] * tr[k][i];
                    low += w[k][i] * hr[k][i] * hr[k][i];
                }
            }
            if (!(low > 1e-6)) return null;
            f.r = Math.max(0.5, Math.min(12, top / low));
            f.cost = 0;
            double var = 0;
            for (int k = 0; k < n; k++) {
                double sum = 0;
                for (int i = 0; i < hr[k].length; i++) {
                    double d = tr[k][i] - f.r * hr[k][i], a = Math.abs(d);
                    sum += w[k][i] * hr[k][i] * d;
                    f.cost += a <= HUBER ? d * d / 2 : HUBER * (a - HUBER / 2);
                    w[k][i] = a <= HUBER ? 1 : HUBER / a;
                }
                var += sum * sum;
            }
            f.se = Math.sqrt(var) / low;
        }
        return f;
    }

    /** Reszta po ważonym dopasowaniu a + b*e. */
    private static double[] strip(double[] y, double[] e, double[] w) {
        double s = 0, me = 0, my = 0, ee = 0, ey = 0;
        for (int i = 0; i < y.length; i++) { s += w[i]; me += w[i] * e[i]; my += w[i] * y[i]; }
        me /= s;
        my /= s;
        for (int i = 0; i < y.length; i++) { ee += w[i] * (e[i] - me) * (e[i] - me); ey += w[i] * (e[i] - me) * (y[i] - my); }
        double b = ee > 1e-12 ? ey / ee : 0;
        double[] o = new double[y.length];
        for (int i = 0; i < y.length; i++) o[i] = y[i] - my - b * (e[i] - me);
        return o;
    }

    private static double heat(Win w, int from, int to, double tau) {
        double h = 0;
        for (int i = from + 1; i <= to; i++) {
            double q = Math.exp(-(w.t[i] - w.t[i - 1]) / MIN / tau);
            h = h * q + w.p[i] * (1 - q);
        }
        return h;
    }

    /** Pierwszy wpis co najmniej {@code min} minut dalej, lub -1. */
    private static int ahead(Win w, int i, double min) {
        for (int j = i + 1; j < w.size(); j++) {
            double d = (w.t[j] - w.t[i]) / MIN;
            if (d >= min - 0.1) return d <= min + 2.5 ? j : -1;
        }
        return -1;
    }

    /** Pary {czas, otoczenie} policzone z odcinków po ok. 8-12 min. */
    private static List<double[]> envs(List<Win> ws, Fit f) {
        List<double[]> out = new ArrayList<>();
        for (Win w : ws) {
            double step = Math.min(12, (w.t[w.size() - 1] - w.t[0]) / MIN * 0.7);
            for (int i = 0; i < w.size(); i++) {
                int j = ahead(w, i, step);
                if (j < 0) continue;
                double q = Math.exp(-(w.t[j] - w.t[i]) / MIN / f.tau);
                out.add(new double[]{w.t[j], (w.temp[j] - w.temp[i] * q - f.r * heat(w, i, j, f.tau)) / (1 - q)});
            }
        }
        return out;
    }

    /** Mediana z ostatnich 45 odczytów otoczenia sprzed chwili t, nie starszych niż 3 h. */
    private static double envAt(List<double[]> pairs, long t) {
        int lo = 0, hi = pairs.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (pairs.get(mid)[0] <= t) lo = mid + 1; else hi = mid;
        }
        double[] v = new double[45];
        int n = 0;
        for (int i = lo - 1; i >= 0 && n < 45 && t - pairs.get(i)[0] <= 180 * MIN; i--) v[n++] = pairs.get(i)[1];
        if (n < 5) return Double.NaN;
        Arrays.sort(v, 0, n);
        return n % 2 == 1 ? v[n / 2] : (v[n / 2 - 1] + v[n / 2]) / 2;
    }

    public static Report report(List<Detective.Row> rows, long now, double temp, double watts, boolean charging) {
        Report rep = new Report();
        List<Detective.Row> l = clean(rows);
        l.removeIf(r -> r.t > now + 60000 || r.t < now - 8 * DAY);
        Model m = rep.model = fit(l);
        heatTime(rep, l, now);
        if (!m.ok) return rep;

        long lastOff = 0;
        for (Detective.Row r : l) if (!r.charging) lastOff = r.t;
        boolean fresh = now - lastOff <= 60 * MIN; // potem telefon mógł trafić gdzie indziej
        if (fresh && !charging && temp > 0 && temp < 60 && power(watts) && watts <= m.maxWatts * 1.3) rep.forecast = forecast(m, temp, watts);
        rep.body = body(m, l, now, fresh);
        return rep;
    }

    private static String forecast(Model m, double temp, double watts) {
        double end = m.env + m.r * watts, wait = m.minutesTo(LIMIT, temp, watts);
        String s = "Przy takim obciążeniu ";
        if (temp < LIMIT - 0.5 && end >= LIMIT + 0.5 && wait <= 60) {
            if (wait < 2) return s + "za chwilę będzie 43°.";
            long min = wait < 20 ? Math.round(wait) : 5 * Math.round(wait / 5);
            return s + "za około " + min + " min będzie 43°.";
        }
        if (end > 50) return s + "telefon będzie się dalej grzał.";
        if (end < 5) return "";
        if (end < temp - 1.5) return s + "telefon ostygnie do około " + Math.round(end) + "°.";
        return s + "temperatura ustali się koło " + Math.round(end) + "°.";
    }

    private static String body(Model m, List<Detective.Row> l, long now, boolean fresh) {
        if (fresh && m.env >= 34)
            return "Wokół telefonu jest gorąco, około " + Math.round(m.env) + "°. Może leży w słońcu, w kieszeni albo ma grube etui.";
        List<Detective.Row> a = new ArrayList<>(), b = new ArrayList<>();
        for (Detective.Row r : l) (r.t > now - DAY ? a : b).add(r);
        List<Win> wa = windows(a), wb = windows(b);
        if (size(wa) < 90 || size(wb) < 180 || wa.size() < 4 || wb.size() < 4) return "";
        Fit today = solve(wa, m.tauMin), before = solve(wb, m.tauMin);
        if (today == null || before == null) return "";
        double noise = Math.hypot(today.se, before.se), diff = today.r - before.r;
        if (diff > 0.25 * before.r && diff > 2.5 * noise)
            return "Od doby telefon oddaje ciepło gorzej niż w poprzednich dniach. Sprawdź etui i to, na czym leży.";
        if (Math.abs(diff) < 0.2 * before.r && noise < 0.12 * before.r)
            return "Telefon oddaje ciepło tak samo dobrze jak w poprzednich dniach.";
        return "";
    }

    private static int size(List<Win> ws) {
        int n = 0;
        for (Win w : ws) n += w.size();
        return n;
    }

    private static void heatTime(Report rep, List<Detective.Row> l, long now) {
        if (l.isEmpty()) return;
        long cut = now - DAY;
        double before = 0, seenToday = 0, seenBefore = 0;
        for (int i = 0; i < l.size(); i++) {
            Detective.Row r = l.get(i);
            long next = i + 1 < l.size() ? l.get(i + 1).t : now;
            long end = Math.min(Math.min(next, now), r.t + (long) (GAP * MIN)); // w lukach nie zgadujemy
            double old = Math.max(0, Math.min(end, cut) - r.t) / MIN, fresh = Math.max(0, end - Math.max(r.t, cut)) / MIN;
            seenBefore += old;
            seenToday += fresh;
            if (r.temp >= HOT) { before += old; rep.hotToday += fresh; }
        }
        double days = (cut - l.get(0).t) / (double) DAY;
        if (days >= 1) rep.hotBefore = before / days;
        if (seenToday < 60) return;
        String now24 = "W ostatniej dobie telefon był gorący przez " + time(rep.hotToday);
        double usual = seenBefore / days;
        if (Double.isNaN(rep.hotBefore) || usual < 60) { rep.gain = now24 + ". Na porównanie jest jeszcze za wcześnie."; return; }
        if (seenToday < usual / 2 || seenToday > usual * 2) {
            rep.gain = now24 + ". Liczba zapisów mocno się zmieniła, więc nie porównuję z poprzednimi dniami.";
            return;
        }
        double d = rep.hotToday - rep.hotBefore;
        boolean same = Math.abs(d) < Math.max(10, 0.15 * rep.hotBefore);
        rep.gain = now24 + ", wcześniej średnio " + time(rep.hotBefore) + " na dobę. "
                + (same ? "To podobnie." : d < 0 ? "To mniej niż zwykle." : "To więcej niż zwykle.");
    }

    private static String time(double min) {
        long m = Math.round(min);
        return m < 60 ? m + " min" : m % 60 == 0 ? m / 60 + " godz." : m / 60 + " godz. " + m % 60 + " min";
    }
}
