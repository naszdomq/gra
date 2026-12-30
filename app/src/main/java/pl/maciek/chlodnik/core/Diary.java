package pl.maciek.chlodnik.core;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dziennik po ludzku: wybiera z niego to, co Chłodnik naprawdę zrobił, i skleja powtórki z jednego dnia. */
public final class Diary {
    private Diary() { }

    public static final class Deed {
        /** Ostatni raz. */
        public LocalDateTime at;
        public String text;
        public int times = 1;
        private String key;
        private LocalDateTime first;

        Deed(LocalDateTime t, String s) {
            at = first = t;
            text = s;
            // Ta sama rzecz z innymi liczbami to powtórka, a zapis bez liczb to ta sama rzecz co z liczbami.
            key = s.replaceAll("\\d+([.,]\\d+)?", "#").replaceAll(", #% → #%$", "");
        }
    }

    private static final Pattern LINE = Pattern.compile("(\\d{1,2})\\.(\\d{2}) (\\d{2}):(\\d{2}) {1,2}(\\S.*)");

    /** Zapiski o samym Chłodniku i same pomiary: przydają się w raporcie, ale to nie są działania. */
    private static final Pattern SKIP = Pattern.compile("[\\d,]+°: .*|Chłodzenie od .*|Pilnowanie w.*|Łatka .*|Nowa wersja Chłodnika.*|Strażnik nie .*|Sprawdziłem apki z .*");

    /** Wzór i krótsze zdanie. Pozostałe wpisy są już zdaniami, więc idą bez zmian. */
    private static final String[][] SAY = {
            {"Uspokoiłem: (.+) \\((\\d+%) → (\\d+%)\\)", "Uspokoiłem: $1, $2 → $3"},
            {"(.+) nie odpuszcza \\((\\d+%) → (\\d+%)\\)", "Nie udało się uspokoić: $1, $2 → $3"},
            {"Zatrzymałem zryw w tle: (.+) zajmowała (\\d+%) rdzenia przez \\d+ min, teraz (\\d+%).*", "Zatrzymałem w tle: $1, $2 → $3"},
            {"Zryw w tle nie ustąpił: (.+) zajmowała (\\d+%) rdzenia przez \\d+ min, teraz (\\d+%).*", "Nie udało się zatrzymać: $1, $2 → $3"},
            {"(.+): zatrzymana\\. Do ponownego otwarcia .*", "Zatrzymałem na Twoją prośbę: $1"},
            {"(.+): zatrzymana, bo od \\d+ min po cichu .*", "Zatrzymałem: $1, bo po cichu trzymała włączony dźwięk"},
            {"(.+): nie dała się zatrzymać, a od \\d+ min po cichu .*", "Nie udało się zatrzymać: $1, dalej po cichu trzyma włączony dźwięk"},
            {"Chłodzenie: (\\S+°) → (\\S+°) w (\\d+) min\\..*", "Chłodziłem telefon: $1 → $2 w $3 min"},
    };

    /** Działania od najnowszego. */
    public static List<Deed> deeds(String log, LocalDateTime now) {
        List<Deed> out = new ArrayList<>();
        for (String l : (log == null ? "" : log).split("\n")) {
            Matcher m = LINE.matcher(l.trim());
            if (!m.matches() || SKIP.matcher(m.group(5)).matches()) continue;
            LocalDateTime t;
            try {
                t = LocalDateTime.of(now.getYear(), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
            } catch (RuntimeException e) { // np. 29 lutego z zeszłego roku
                continue;
            }
            if (t.isAfter(now.plusDays(1))) t = t.minusYears(1); // dziennik nie zapisuje roku
            String s = m.group(5);
            for (String[] x : SAY) if (s.matches(x[0])) { s = s.replaceAll("^" + x[0] + "$", x[1]); break; }
            add(out, new Deed(t, s.replaceAll("\\.$", "")));
        }
        out.sort((a, b) -> b.at.compareTo(a.at));
        return out;
    }

    private static void add(List<Deed> out, Deed d) {
        for (Deed o : out) if (o.key.equals(d.key) && o.at.toLocalDate().equals(d.at.toLocalDate())) {
            if (ChronoUnit.MINUTES.between(d.first, o.first) > 1) o.times++; // dwa wpisy o jednym zatrzymaniu to nie dwa razy
            if (d.first.isBefore(o.first)) o.first = d.first;
            return;
        }
        out.add(d);
    }

    /** Zamrażarka ma własny zapis „czas|proces|% przed|% po”, od najnowszego. Zwraca jedno działanie z ostatniego dnia albo null. */
    public static Deed frozen(List<String> log, ZoneId z, UnaryOperator<String> label) {
        Deed d = null;
        for (String l : log) {
            String[] f = l.split("\\|", 4);
            if (f.length < 4 || !f[0].matches("\\d{1,15}") || !(f[2] + " " + f[3]).matches("\\d+(\\.\\d+)? \\d+(\\.\\d+)?")) continue;
            LocalDateTime t = LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(f[0])), z);
            if (d == null) d = new Deed(t, "Zamroziłem w pamięci: " + label.apply(Frost.pkg(f[1])) + ", " + Math.round(Double.parseDouble(f[2])) + "% → " + Math.round(Double.parseDouble(f[3])) + "%");
            else if (t.toLocalDate().equals(d.at.toLocalDate())) d.times++;
        }
        return d;
    }

    /** „dziś 14:05”, „wczoraj 22:10”, „27.12 9:03”. */
    public static String when(LocalDateTime t, LocalDateTime now) {
        String h = t.getHour() + ":" + (t.getMinute() < 10 ? "0" : "") + t.getMinute();
        long days = ChronoUnit.DAYS.between(t.toLocalDate(), now.toLocalDate());
        return (days == 0 ? "dziś " : days == 1 ? "wczoraj " : t.getDayOfMonth() + "." + (t.getMonthValue() < 10 ? "0" : "") + t.getMonthValue() + " ") + h;
    }
}
