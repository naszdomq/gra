package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;

/** Ładowanie z włączonym ekranem: przewiduje przekroczenie 38°, zanim telefon będzie gorący. Najwyżej raz na ładowanie. */
public final class Charge {
    public static final double LIMIT = 38;
    /** Od tylu watów to szybkie ładowanie, które samo wyraźnie grzeje. */
    private static final double FAST = 7;
    private static final double MIN = 60_000, AHEAD = 10;
    private static final long PAUSE = 5 * 60_000L; // poruszony kabel to nadal to samo ładowanie

    private final List<double[]> s = new ArrayList<>(); // {czas, temperatura, waty}
    private long off = -1;
    public boolean told;

    public Charge(boolean told) { this.told = told; }

    /** Za ile minut będzie 38° albo -1, gdy nie ma o czym mówić. */
    public double step(long now, boolean plugged, boolean screen, double temp, double watts) {
        if (!plugged) {
            if (off < 0) off = now;
            s.clear();
            return -1;
        }
        if (off >= 0 && now - off >= PAUSE) told = false;
        off = -1;
        if (!screen || !s.isEmpty() && now < s.get(s.size() - 1)[0]) { s.clear(); if (!screen) return -1; }
        s.add(new double[]{now, temp, watts});
        while (now - s.get(0)[0] > 10 * MIN) s.remove(0);
        double[] a = s.get(0);
        double min = (now - a[0]) / MIN, sum = 0;
        if (told || s.size() < 3 || min < 3 || temp >= LIMIT) return -1;
        for (double[] x : s) {
            if (Double.isNaN(x[2])) return -1;
            sum += x[2];
        }
        double slope = (temp - a[1]) / min;
        if (sum / s.size() < FAST || slope < 0.15 || temp + slope * AHEAD < LIMIT) return -1;
        told = true;
        return (LIMIT - temp) / slope;
    }
}
