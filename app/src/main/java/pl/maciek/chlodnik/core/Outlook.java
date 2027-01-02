package pl.maciek.chlodnik.core;

import java.util.List;

/** Dokąd zmierza temperatura. Łączy tempo wzrostu baterii z prognozą samego Androida. */
public final class Outlook {
    private Outlook() { }

    public static final int COOL = 0, SOON = 1, HOT = 2;
    public static final String[] NAME = {"Chłodny", "Zaraz się nagrzeje", "Gorący"};
    /** Próg, do którego nie chcemy dojść, i na ile minut naprzód patrzymy. */
    public static final double LIMIT = 40, AHEAD = 10;

    /** Stopnie na minutę z ostatnich 3-12 minut; NaN = za mało wpisów. */
    public static double slope(List<Detective.Row> l, long now) {
        if (l.isEmpty() || now - l.get(l.size() - 1).t > 5 * 60_000L) return Double.NaN;
        Detective.Row b = l.get(l.size() - 1);
        for (Detective.Row a : l) {
            double min = (b.t - a.t) / 60_000.0;
            if (min <= 12 && min >= 3) return (b.temp - a.temp) / min;
        }
        return Double.NaN;
    }

    /** Ile będzie za 10 minut przy tym samym tempie. Bez zapisu: tyle, co teraz. */
    public static double ahead(double temp, double slope) { return Double.isNaN(slope) ? temp : temp + Math.max(0, slope) * AHEAD; }

    /** headroom: 1,0 = Android zacznie mocno zwalniać telefon; NaN = nie wiadomo. status: stan cieplny Androida 0-6. */
    public static int of(double temp, double slope, double headroom, int status) {
        if (temp >= Diagnoser.WARM || status >= 3) return HOT;
        return temp >= 34 && ahead(temp, slope) >= 38 && slope > 0.1 || headroom >= 0.85 || status >= 2 || temp >= 38 ? SOON : COOL;
    }

    /** Czy działać teraz, zanim będzie gorąco. */
    public static boolean act(double temp, double slope, double headroom) {
        return temp >= 36 && slope > 0.15 && ahead(temp, slope) >= LIMIT || temp >= 36 && headroom >= 0.95;
    }

    /** Ile razy telefon sam się nagrzał, choć nic w nim nie pracowało: zgaszony ekran, bez ładowarki, mało procesora. */
    public static int faults(List<Detective.Row> l) {
        int n = 0, from = -1;
        for (int i = 0; i <= l.size(); i++) {
            Detective.Row r = i < l.size() ? l.get(i) : null;
            boolean quiet = r != null && !r.screen && !r.charging && !r.cpu.isEmpty() && Heat.load(r) < 40 && !(r.mbMin >= 8)
                    && (from < 0 || r.t - l.get(i - 1).t < 25 * 60_000L);
            if (quiet) { if (from < 0) from = i; continue; }
            if (from >= 0) {
                Detective.Row a = l.get(from);
                for (int k = from; k < i; k++) {
                    Detective.Row b = l.get(k);
                    if (b.temp < a.temp) a = b;
                    if (b.temp >= 37 && b.temp - a.temp >= 3 && b.t - a.t >= 10 * 60_000L) { n++; break; }
                }
            }
            from = -1;
        }
        return n;
    }

    /** Słaby zasięg albo skakanie między rodzajami sieci w ostatnich wpisach. */
    public static String modem(List<Detective.Row> l) {
        int weak = 0, jumps = 0, n = 0;
        String net = "";
        for (Detective.Row r : l.subList(Math.max(0, l.size() - 10), l.size())) {
            if (!r.mobile) { weak = jumps = n = 0; net = ""; continue; }
            n++;
            if (r.signal >= 0 && r.signal <= 1) weak++;
            if (!r.net.isEmpty()) { if (!net.isEmpty() && !net.equals(r.net)) jumps++; net = r.net; }
        }
        return n >= 5 && weak >= 5 ? "słaby zasięg" : jumps >= 3 ? "skakanie między sieciami" : "";
    }
}
