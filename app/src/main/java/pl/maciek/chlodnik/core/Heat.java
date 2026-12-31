package pl.maciek.chlodnik.core;

import java.util.List;

/** Decyzje termostatu, bez Androida, żeby dało się je sprawdzić. */
public final class Heat {
    private Heat() { }

    public static final double PACE = 37, REST = 35, WARN = 42, STOP = 43;
    /** Procent jednego rdzenia. 800 = wszystkie rdzenie na pełnej szybkości. */
    public static final double HEAVY = 200, WINNER = 120;

    public static double load(Detective.Row r) {
        double s = 0;
        for (double x : r.cpu.values()) s += x;
        return s;
    }

    /** Czy trwa ciężka praca: dwa ostatnie wpisy, świeże. */
    public static boolean heavy(List<Detective.Row> l, long now) {
        int n = l.size();
        return n >= 2 && now - l.get(n - 1).t < 3 * 60_000L && load(l.get(n - 1)) >= HEAVY && load(l.get(n - 2)) >= HEAVY;
    }

    /** Czy chłodny takt ma działać. on = działa teraz. */
    public static boolean pace(boolean on, double temp, boolean heavy, boolean game) { return !game && (heavy || temp >= (on ? REST : PACE)); }

    /** Apka, która w dwóch ostatnich wpisach pracuje najmocniej i to ona grzeje; null = nie wiadomo. */
    public static String winner(List<Detective.Row> l, long now) {
        int n = l.size();
        if (n < 2 || now - l.get(n - 1).t > 3 * 60_000L) return null;
        String best = null;
        for (String p : l.get(n - 1).cpu.keySet()) {
            if (!p.contains(".")) continue;
            double a = l.get(n - 1).cpu.get(p), b = l.get(n - 2).cpu.getOrDefault(p, 0.0);
            if (Math.min(a, b) >= WINNER && (best == null || a > l.get(n - 1).cpu.get(best))) best = p;
        }
        return best;
    }

    /** Dawkować wolno tylko apkę, która liczy na kilku rdzeniach naraz; przeglądarka czy mapy tyle nie biorą. */
    public static final double DOSE = 38, FREE = 36.5, MANY = 250;

    /** Ile ms odpoczynku po każdej sekundzie pracy; 0 = pełna szybkość. */
    public static int rest(boolean on, double temp) {
        if (temp < (on ? FREE : DOSE)) return 0;
        return temp >= 40 ? 1500 : temp >= 39 ? 1000 : 500;
    }

    /** Lokalne AI: hamowanie zaczyna się wcześniej i sięga dalej, bo to praca, która sama nie ustaje. temp to prognoza na 3 minuty. */
    public static int restAi(boolean on, double temp) {
        if (temp < (on ? 35.5 : 37)) return 0;
        return temp >= 40 ? 2500 : temp >= 39 ? 1800 : temp >= 38 ? 1000 : 500;
    }

    /** Dokąd dojdzie temperatura za 3 minuty, gdy będzie rosła tak jak ostatnio. */
    public static double soon(List<Detective.Row> l, double temp, long now) {
        for (int i = 0; i < l.size(); i++) {
            double min = (now - l.get(i).t) / 60_000.0;
            if (min > 6) continue;
            return min < 2 ? temp : temp + Math.min(3, Math.max(0, (temp - l.get(i).temp) / min * 3));
        }
        return temp;
    }

    /** Wynik próby taktu: 1 pomaga, 2 telefon tego nie obsługuje, 0 nie widać różnicy. */
    public static int effect(String out) {
        String[] p = (out == null ? "" : out.trim()).split(" ");
        if (p.length != 5 || !p[0].equals("true")) return 2;
        double a = Double.parseDouble(p[1]), b = Double.parseDouble(p[2]), x = Double.parseDouble(p[3]), y = Double.parseDouble(p[4]);
        return a > 0 && b <= a * 0.95 || x > 0 && y <= x * 0.9 ? 1 : 0;
    }
}
