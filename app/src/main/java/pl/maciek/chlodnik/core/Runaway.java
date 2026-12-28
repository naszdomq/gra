package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Zryw: coś poza ekranem zajmuje procesor w kilku kolejnych wpisach czarnej skrzynki.
 * Wpis ma średnią z całego odstępu, więc krótki skok nie wystarczy. Nowych pomiarów to nie wymaga.
 */
public final class Runaway {
    private Runaway() {}

    /** Procent jednego rdzenia, najmniejsza liczba wpisów i minut. */
    public static final double CPU = 25;
    private static final int ROWS = 3;
    private static final double MINUTES = 4;

    public static final class Hit { public String name; public double cpu, minutes; }

    /** Wpisy od najstarszego. Zwraca zrywy trwające do ostatniego wpisu, najmocniejszy pierwszy. */
    public static List<Hit> find(List<Detective.Row> rows) {
        List<Hit> out = new ArrayList<>();
        int last = rows.size() - 1;
        if (last < 1) return out;
        for (String name : rows.get(last).cpu.keySet()) {
            double min = 0, sum = 0;
            int n = 0;
            // Wpis opisuje czas od poprzedniego, więc na ekranie apka nie może być na żadnym z obu końców.
            for (int i = last; i > 0; i--) {
                Detective.Row r = rows.get(i), before = rows.get(i - 1);
                double cpu = r.cpu.getOrDefault(name, 0.0), len = (r.t - before.t) / 60_000.0;
                if (cpu < CPU || len <= 0 || name.equals(r.app) || name.equals(before.app)) break;
                min += len;
                sum += cpu * len;
                n++;
            }
            if (n < ROWS || min < MINUTES) continue;
            Hit h = new Hit();
            h.name = name;
            h.minutes = min;
            h.cpu = sum / min;
            out.add(h);
        }
        out.sort((a, b) -> Double.compare(b.cpu, a.cpu));
        return out;
    }
}
