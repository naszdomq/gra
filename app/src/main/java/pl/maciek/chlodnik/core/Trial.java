package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Próba z dowodem: sesje gry na zmianę z przygotowaniem i bez. Porównuje tylko podobne: ta sama gra, ładowanie, sieć i zbliżony start. */
public final class Trial {
    private Trial() { }

    public static final int KEEP = 40, NEED = 3;

    public static final class Run {
        public long t;
        public boolean on, charging, mobile;
        public String game = "";
        public double from, rise, min;
        /** Stopnie na 10 minut. */
        public double rate() { return rise / min * 10; }
        public String line() { return String.format(Locale.ROOT, "%d;%d;%d;%d;%s;%.1f;%.1f;%.1f", t, on ? 1 : 0, charging ? 1 : 0, mobile ? 1 : 0, game, from, rise, min); }
        boolean like(Run o) { return game.equals(o.game) && charging == o.charging && mobile == o.mobile && Math.abs(from - o.from) <= 3; }
    }

    public static List<Run> parse(String s) {
        List<Run> l = new ArrayList<>();
        for (String x : (s == null ? "" : s).split("\n")) try {
            String[] p = x.split(";");
            Run r = new Run();
            r.t = Long.parseLong(p[0]); r.on = p[1].equals("1"); r.charging = p[2].equals("1"); r.mobile = p[3].equals("1"); r.game = p[4];
            r.from = Double.parseDouble(p[5]); r.rise = Double.parseDouble(p[6]); r.min = Double.parseDouble(p[7]);
            if (r.min >= 8) l.add(r); // krótka sesja nic nie mówi o cieple
        } catch (RuntimeException ignored) { }
        return l;
    }

    public static String text(List<Run> l) {
        StringBuilder s = new StringBuilder();
        for (Run r : l.subList(Math.max(0, l.size() - KEEP), l.size())) s.append(r.line()).append('\n');
        return s.toString();
    }

    public static final class Result { public int with, without; public double diff = Double.NaN; /** 0 nie wiadomo, 1 pomaga, 2 nie pomaga */ public int state; }

    /** Każda sesja z przygotowaniem porównana ze średnią podobnych bez niego. */
    public static Result result(List<Run> l) {
        Result o = new Result();
        List<Double> d = new ArrayList<>();
        java.util.Set<Run> base = new java.util.HashSet<>();
        for (Run a : l) if (a.on) {
            double s = 0; int n = 0;
            for (Run b : l) if (!b.on && a.like(b)) { s += b.rate(); n++; base.add(b); }
            if (n > 0) d.add(a.rate() - s / n);
        }
        o.with = d.size(); o.without = base.size();
        if (d.isEmpty()) return o;
        double m = 0, v = 0;
        for (double x : d) m += x / d.size();
        for (double x : d) v += (x - m) * (x - m);
        o.diff = m;
        if (Math.min(o.with, o.without) < NEED) return o;
        double err = Math.sqrt(v / (d.size() - 1) / d.size());
        if (m < -0.3 && m < -2 * Math.max(0.1, err)) o.state = 1;
        else if (m > 0.3 && m > 2 * Math.max(0.1, err) || Math.min(o.with, o.without) >= 6) o.state = 2;
        return o;
    }

    /** Czy następna sesja ma mieć przygotowanie. Po werdykcie zostaje to, co pomaga; co piąta sesja sprawdza to od nowa. */
    public static boolean next(List<Run> l) {
        Result r = result(l);
        if (r.state == 1) return l.size() % 5 != 4;
        if (r.state == 2) return false;
        int on = 0;
        for (Run x : l) if (x.on) on++;
        return on * 2 <= l.size();
    }
}
