package pl.maciek.chlodnik.core;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Podsumowania dni z czarnej skrzynki. Porównuje tylko pełne dni, z których jest dość zapisu,
 * i mówi o poprawie dopiero wtedy, gdy różnica jest większa niż zwykłe wahania między dniami.
 */
public final class Days {
    private Days() { }

    /** Tyle godzin zapisu musi mieć dzień, żeby wolno go było porównywać. */
    public static final double ENOUGH = 6;
    private static final int KEEP = 60, LAST = 3, BEFORE = 2;
    /** Od tylu procent rdzenia apka uchodzi za zapracowaną, a cały system dopiero od stu, bo zwykle pracuje na czyjeś zlecenie. */
    private static final double BUSY = 25, SYSTEM = 100;
    /** Dłuższa przerwa między wpisami to brak zapisu. Procesor skrzynka uśrednia najwyżej z pół godziny. Minuty. */
    private static final double GAP = 25, CPU_GAP = 30;
    /** Nazwa wspólna dla wszystkich części systemu. */
    public static final String ANDROID = "system";

    public static final class Day {
        public LocalDate date;
        /** Godziny zapisu, w tym z włączonym ekranem; najwyższa temperatura baterii; minuty od 38,5°, w tym na kablu. */
        public double hours, screen, max = Double.NaN, hot, plug;
        /** Średnia praca procesora poza apką na ekranie (% rdzenia); spadek baterii przy zgaszonym ekranie (%/h). NaN = nie wiadomo. */
        public double back = Double.NaN, drain = Double.NaN;
        /** Najbardziej zapracowana apka i wersja Chłodnika; pusta wersja = starsza, niezapisana. */
        public String who = "", app = "";

        public boolean good() { return hours >= ENOUGH && !Double.isNaN(max); }

        public String line() {
            StringBuilder s = new StringBuilder(date.toString());
            for (double v : new double[]{hours, screen, max, hot, plug, back, drain}) s.append(';').append(Health.raw(v));
            return s.append(';').append(who).append(';').append(app).toString();
        }

        public static Day parse(String l) {
            try {
                String[] f = l.split(";", -1);
                double[] v = new double[7];
                for (int i = 0; i < v.length; i++) v[i] = f[i + 1].isEmpty() ? Double.NaN : Double.parseDouble(f[i + 1]);
                Day d = new Day();
                d.date = LocalDate.parse(f[0]);
                d.hours = v[0]; d.screen = v[1]; d.max = v[2]; d.hot = v[3]; d.plug = v[4]; d.back = v[5]; d.drain = v[6];
                d.who = f[8];
                d.app = f[9];
                return d;
            } catch (RuntimeException e) {
                return null; // uszkodzony wiersz
            }
        }
    }

    /** Praca jednej apki w wybranym czasie. */
    public static final class Load {
        public final String name;
        /** Minuty mocnej pracy, procentominuty rdzenia i ich część poza ekranem. */
        public double minutes, work, back;
        Load(String n) { name = n; }
        /** Średnie zajęcie rdzenia w tych minutach. */
        public double cpu() { return minutes > 0 ? work / minutes : 0; }
    }

    // --- jeden dzień ---

    public static Day sum(List<Detective.Row> rows, LocalDate date, ZoneId z) {
        long from = start(date, z), to = start(date.plusDays(1), z);
        Day d = new Day();
        d.date = date;
        List<Detective.Row> own = new ArrayList<>();
        double cpu = 0, cpuMin = 0;
        for (int i = 0; i < rows.size(); i++) {
            Detective.Row r = rows.get(i), p = i > 0 ? rows.get(i - 1) : r;
            if (r.t < from || r.t >= to) continue;
            own.add(r);
            if (!Double.isNaN(r.temp) && !(r.temp <= d.max)) d.max = r.temp;
            double min = Math.max(0, (r.t - p.t) / 60_000.0);
            d.hours += Math.min(GAP, min) / 60;
            if (min <= GAP) {
                double hot = min * over(p.temp, r.temp);
                d.hot += hot;
                if (p.charging || r.charging) d.plug += hot;
                if (p.screen && r.screen) d.screen += min / 60;
            }
            double back = min <= CPU_GAP ? back(p, r) : Double.NaN;
            if (Double.isNaN(back)) continue;
            cpu += back * min;
            cpuMin += min;
        }
        if (cpuMin >= 30) d.back = cpu / cpuMin;
        double[] off = Health.offDrain(own, 0);
        if (off[1] >= 1) d.drain = off[0];
        List<Load> l = loads(rows, from, to);
        if (!l.isEmpty()) d.who = l.get(0).name;
        return d;
    }

    private static long start(LocalDate d, ZoneId z) { return d.atStartOfDay(z).toInstant().toEpochMilli(); }

    /** Jaka część czasu między dwoma wpisami minęła powyżej progu, gdy temperatura zmieniała się równo. */
    private static double over(double a, double b) {
        double lo = Math.min(a, b), hi = Math.max(a, b);
        return !(hi >= Health.HOT_IN) ? 0 : lo >= Health.HOT_IN ? 1 : (hi - Health.HOT_IN) / (hi - lo);
    }

    /** Praca poza ekranem. Pusty pomiar bez czujnika znaczy, że nie było pełnego dostępu, a nie, że panował spokój. */
    private static double back(Detective.Row p, Detective.Row r) {
        if (r.cpu.isEmpty() && Double.isNaN(r.skin) || r.screen && r.app.isEmpty()) return Double.NaN;
        double s = 0;
        for (Map.Entry<String, Double> e : r.cpu.entrySet()) if (!front(e.getKey(), p, r)) s += e.getValue();
        return s;
    }

    /** Wpis obejmuje czas od poprzedniego, więc apka z ekranu na którymkolwiek końcu nie jest „w tle”. */
    private static boolean front(String name, Detective.Row p, Detective.Row r) { return name.equals(r.app) || name.equals(p.app); }

    /** Kto pracował między from a to, od największej pracy. Krótkie skoki się nie liczą. */
    public static List<Load> loads(List<Detective.Row> rows, long from, long to) {
        Map<String, Load> m = new HashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            Detective.Row p = rows.get(i - 1), r = rows.get(i);
            double min = (r.t - p.t) / 60_000.0, sys = 0;
            if (r.t < from || r.t >= to || min <= 0 || min > CPU_GAP) continue;
            for (Map.Entry<String, Double> e : r.cpu.entrySet()) {
                if (!e.getKey().contains(".")) sys += e.getValue();
                else if (e.getValue() >= BUSY) add(m, e.getKey(), min, e.getValue(), !front(e.getKey(), p, r));
            }
            if (sys >= SYSTEM) add(m, ANDROID, min, sys, true);
        }
        List<Load> l = new ArrayList<>(m.values());
        l.removeIf(x -> x.minutes < 5);
        l.sort((a, b) -> Double.compare(b.work, a.work));
        return l;
    }

    private static void add(Map<String, Load> m, String name, double min, double cpu, boolean back) {
        Load l = m.computeIfAbsent(name, Load::new);
        l.minutes += min;
        l.work += cpu * min;
        if (back) l.back += cpu * min;
    }

    /** Apka, która mocno pracowała w ostatnich minutach, także na ekranie, zanim otworzono Chłodnika. null = żadna. */
    public static Load lately(List<Detective.Row> rows, long now) {
        Load best = null;
        for (int i = rows.size() - 1; i >= 0 && now - rows.get(i).t <= 4 * 60_000L; i--)
            for (Map.Entry<String, Double> e : rows.get(i).cpu.entrySet()) if (e.getKey().contains(".") && e.getValue() >= 60 && (best == null || e.getValue() > best.work)) {
                best = new Load(e.getKey());
                best.minutes = 1;
                best.work = e.getValue();
            }
        return best;
    }

    // --- wiele dni ---

    public static List<Day> read(String s) {
        TreeMap<LocalDate, Day> m = new TreeMap<>();
        for (String l : (s == null ? "" : s).split("\n")) {
            Day d = Day.parse(l);
            if (d != null) m.put(d.date, d);
        }
        return new ArrayList<>(m.values());
    }

    public static String write(List<Day> l) {
        StringBuilder s = new StringBuilder();
        for (Day d : l) s.append(d.line()).append('\n');
        return s.toString();
    }

    /**
     * Dopisuje zakończone dni, których jeszcze nie ma. Zapisanego dnia nie liczy od nowa, bo skrzynka mogła już zgubić jego część.
     * since = dzień instalacji tej wersji apki; dla wcześniejszych dni wersja jest nieznana.
     */
    public static List<Day> fill(List<Day> had, List<Detective.Row> rows, LocalDate today, ZoneId z, String app, LocalDate since) {
        TreeMap<LocalDate, Day> m = new TreeMap<>();
        for (Day d : had) m.put(d.date, d);
        LocalDate done = null;
        for (Detective.Row r : rows) {
            LocalDate at = Instant.ofEpochMilli(r.t).atZone(z).toLocalDate();
            if (at.equals(done) || !at.isBefore(today)) continue;
            done = at;
            if (m.containsKey(at)) continue;
            Day d = sum(rows, at, z);
            if (!at.isBefore(since)) d.app = app;
            m.put(at, d);
        }
        List<Day> l = new ArrayList<>(m.headMap(today).values()); // po cofnięciu zegara zapis z przyszłości przepada
        return new ArrayList<>(l.subList(Math.max(0, l.size() - KEEP), l.size()));
    }

    /** Średnia z najwyższych temperatur dobrych dni z ostatnich siedmiu i liczba tych dni. */
    public static double[] week(List<Day> full, LocalDate today) {
        double s = 0;
        int n = 0;
        for (Day d : full) if (d.good() && d.date.isBefore(today) && !d.date.isBefore(today.minusDays(7))) { s += d.max; n++; }
        return new double[]{n == 0 ? Double.NaN : s / n, n};
    }

    /** Zdanie na ekran główny. max = najwyższa temperatura dzisiaj, NaN = jeszcze nieznana. */
    public static String say(double max, List<Day> full, LocalDate today) {
        if (Double.isNaN(max)) return "";
        double[] w = week(full, today);
        String s = "Dziś najwyżej " + deg(max);
        if (w[1] == 0) return s + ". Do porównania za mało danych, wróć jutro.";
        Day last = full.get(full.size() - 1);
        if (w[1] == 1 && last.good() && last.date.equals(today.minusDays(1))) return s + ", wczoraj " + deg(w[0]) + ".";
        return s + ". Średnio w " + (w[1] >= 5 ? "zeszłym tygodniu " : "poprzednich dniach ") + deg(w[0]) + ".";
    }

    // --- czy jest lepiej ---

    public static final class Verdict {
        /** Ile dobrych dni jeszcze brakuje. 0 = można porównać. */
        public int need;
        /** Ostatnie dni i wcześniejsze, od najnowszego. */
        public final List<Day> last = new ArrayList<>(), before = new ArrayList<>();
        /** 1 lepiej, 0 bez wyraźnej różnicy, -1 gorzej. */
        public int better;
    }

    /** Trzy ostatnie pełne dni wobec najwyżej czternastu wcześniejszych. */
    public static Verdict compare(List<Day> full, LocalDate today) {
        Verdict v = new Verdict();
        for (int i = full.size() - 1; i >= 0; i--) {
            Day d = full.get(i);
            if (!d.good() || !d.date.isBefore(today)) continue;
            // Trzy dni sprzed miesiąca to nie „ostatnio”, więc po przerwie w zapisie trzeba poczekać na nowe.
            if (v.last.size() < LAST && !d.date.isBefore(today.minusDays(5))) v.last.add(d);
            else if (v.before.size() < 14) v.before.add(d);
        }
        v.need = LAST - v.last.size() + Math.max(0, BEFORE - v.before.size());
        if (v.need > 0) return v;
        double diff = mean(v.last, 0) - mean(v.before, 0), noise = 1.5 * Math.sqrt(spread(v.last) + spread(v.before)),
                a = mean(v.last, 1), b = mean(v.before, 1);
        v.better = Math.abs(diff) >= Math.max(0.7, noise) ? diff < 0 ? 1 : -1
                : Math.abs(a - b) >= 10 && Math.min(a, b) <= Math.max(a, b) / 2 ? a < b ? 1 : -1 : 0;
        return v;
    }

    /** 0 szczyt baterii, 1 minuty gorąca, 2 praca w tle, 3 spadek bez ekranu, 4 godziny ekranu. Dni bez danych pomijam. */
    static double mean(List<Day> l, int what) {
        double s = 0;
        int n = 0;
        for (Day d : l) {
            double v = what == 0 ? d.max : what == 1 ? d.hot : what == 2 ? d.back : what == 3 ? d.drain : d.screen;
            if (!Double.isNaN(v)) { s += v; n++; }
        }
        return n == 0 ? Double.NaN : s / n;
    }

    /** Kwadrat błędu średniej z najwyższych temperatur. */
    private static double spread(List<Day> l) {
        double m = mean(l, 0), s = 0;
        for (Day d : l) s += (d.max - m) * (d.max - m);
        return l.size() < 2 ? 0 : s / (l.size() - 1) / l.size();
    }

    private static final String[] WORD = {"Jest gorzej.", "Wyraźnej różnicy nie ma.", "Jest lepiej."};

    /** Zdanie dla użytkownika. */
    public static String text(Verdict v) {
        if (v.need > 0) return "Żeby ocenić, czy jest lepiej, mam za mało danych. " + (v.need == 1 ? "Wróć jutro." : "Wróć za " + v.need + " dni.");
        return "Najwyższa temperatura dnia: ostatnio średnio " + deg(mean(v.last, 0)) + ", wcześniej " + deg(mean(v.before, 0)) + ". " + WORD[v.better + 1];
    }

    private static final String[] NAME = {"szczyt", "od 38,5°", "tło", "bez ekranu", "ekran"}, UNIT = {"°", " min", "% rdzenia", " %/h", " h"};

    /** Do raportu: ocena, a pod nią dni od najnowszego. */
    public static List<String> report(List<Day> full, Day today) {
        List<String> out = new ArrayList<>();
        Verdict v = compare(full, today.date);
        if (v.need > 0) out.add("Za mało danych, żeby ocenić, czy jest lepiej: brakuje dni z zapisem od " + Health.n(ENOUGH) + " h: " + v.need + ".");
        else {
            StringBuilder s = new StringBuilder(WORD[v.better + 1] + " Ostatnie 3 pełne dni wobec " + v.before.size() + " wcześniejszych, średnio na dzień: ");
            for (int i = 0; i < NAME.length; i++) s.append(i > 0 ? ", " : "").append(NAME[i]).append(' ').append(Health.n(mean(v.before, i))).append(" → ").append(Health.n(mean(v.last, i))).append(UNIT[i]);
            String a = v.before.get(0).app, b = v.last.get(0).app;
            out.add(s + "." + (a.equals(b) ? "" : " W tym czasie zmieniła się wersja apki: " + version(a) + " → " + version(b) + "."));
        }
        List<Day> l = new ArrayList<>(full);
        l.add(today);
        out.add("Dzień | zapis | szczyt baterii | od 38,5° | ekran | praca w tle | spadek bez ekranu | najwięcej pracowała | wersja apki");
        for (int i = l.size() - 1; i >= Math.max(0, l.size() - 8); i--) {
            Day d = l.get(i);
            out.add(DateTimeFormatter.ofPattern("d.MM").format(d.date) + (d == today ? " (dziś)" : "") + " | " + Health.n(d.hours) + " h | " + unit(d.max, "°")
                    + " | " + Math.round(d.hot) + " min" + (d.plug >= 1 ? ", na kablu " + Math.round(d.plug) : "") + " | " + Health.n(d.screen) + " h | " + unit(d.back, "%")
                    + " | " + unit(d.drain, " %/h") + " | " + (d.who.isEmpty() ? "nikt" : d.who) + " | " + version(d.app) + (i > 0 && !l.get(i - 1).app.equals(d.app) ? " (nowa)" : ""));
        }
        return out;
    }

    private static String unit(double v, String u) { return Health.n(v) + (Double.isNaN(v) ? "" : u); }

    private static String version(String app) { return app.isEmpty() ? "starsza" : app; }

    static String deg(double t) { return String.format(new Locale("pl"), "%.1f°", t); }

    /** „3 godz. 20 min”. */
    public static String time(double minutes) {
        long m = Math.max(1, Math.round(minutes));
        return m < 60 ? m + " min" : m / 60 + " godz." + (m % 60 == 0 ? "" : " " + m % 60 + " min");
    }
}
