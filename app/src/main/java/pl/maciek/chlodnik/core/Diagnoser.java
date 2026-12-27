package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;

/** Czysta logika bez Androida: z pomiarów robi listę przyczyn od najbardziej prawdopodobnej. */
public final class Diagnoser {
    public static final double WARM = 39, HOT = 43, COOL = 36.5;

    public enum Fix { NONE, STOP, RESTART_APP, SAVER, WIFI, BRIGHTNESS }

    public static final class App {
        public String pkg, label;
        public double cpu;
        public int adj = 1000;
        public boolean foreground, browser, guarded;
        /** Nic ważnego nie robi dla użytkownika (muzyka, nawigacja i rozmowa mają adj <= 250). */
        public boolean idle() { return !foreground && adj > 250; }
    }

    public static final class Env {
        public double temp;
        public int thermal;
        public boolean charging, mobile, measured, saver;
        public int signal = -1, brightness = -1;
        public boolean hot() { return temp >= WARM || thermal >= 2; }
    }

    public static final class Cause {
        public String title, why, pkg;
        public Fix fix = Fix.NONE;
        public double score;
        /** Można zamknąć samemu, bez pytania. */
        public boolean auto;
        Cause(double score, String title, String why) { this.score = score; this.title = title; this.why = why; }
    }

    public static List<Cause> diagnose(Env e, List<App> apps) {
        List<Cause> out = new ArrayList<>();
        double sum = 0;
        for (App a : apps) {
            sum += a.cpu;
            double min = a.foreground ? 60 : a.idle() ? 12 : 30;
            if (a.cpu < min) continue;
            String load = "Zajmuje " + Math.round(a.cpu) + "% jednego rdzenia procesora";
            Cause c;
            if (a.pkg == null || a.guarded) {
                c = new Cause(a.cpu * 0.6, a.label + " mocno pracuje", load + ". " + systemHint(a));
            } else if (a.foreground && a.browser) {
                c = new Cause(a.cpu * 0.8, "Ciężka strona w: " + a.label,
                        load + ". Zwykle winne są reklamy, wideo albo dużo otwartych kart. "
                        + "Ponowne uruchomienie zwalnia karty z pamięci. Niewysłane formularze przepadną.");
                c.fix = Fix.RESTART_APP;
            } else if (a.foreground) {
                c = new Cause(a.cpu * 0.7, a.label + " obciąża telefon",
                        load + ". To apka, której teraz używasz.");
                c.fix = e.charging || e.saver ? Fix.NONE : Fix.SAVER;
            } else if (a.idle()) {
                c = new Cause(a.cpu * 1.5, a.label + " grzeje w tle", load + ", choć jej nie używasz.");
                c.fix = Fix.STOP;
                c.auto = true;
            } else {
                c = new Cause(a.cpu, a.label + " działa w tle",
                        load + ". Może właśnie grać muzykę, nawigować albo coś pobierać, więc sam jej nie zamknę.");
                c.fix = Fix.STOP;
            }
            c.pkg = a.pkg;
            out.add(c);
        }
        if (e.charging && e.temp >= 37)
            out.add(new Cause(e.hot() ? 55 : 25, "Ładowanie",
                    "Szybkie ładowanie samo grzeje baterię. Odłącz kabel albo odłóż telefon na czas ładowania."));
        if (e.mobile && e.signal >= 0 && e.signal <= 1) {
            Cause c = new Cause(50, "Słaby zasięg",
                    "Internet idzie przez sieć komórkową, a zasięg jest słaby. Modem nadaje wtedy z dużą mocą i grzeje nawet przy zwykłej przeglądarce.");
            c.fix = Fix.WIFI;
            out.add(c);
        }
        if (e.brightness >= 85) {
            Cause c = new Cause(22, "Bardzo jasny ekran", "Jasność to około " + e.brightness + "%.");
            c.fix = Fix.BRIGHTNESS;
            out.add(c);
        }
        if (out.isEmpty() && e.hot()) {
            Cause c = !e.measured
                    ? new Cause(1, "Nie widzę jeszcze winnego", "Włącz pełny dostęp poniżej, żebym mógł sprawdzić inne apki.")
                    : new Cause(1, "Żadna apka nie wygląda na winną",
                        "Procesor pracuje na " + Math.round(sum) + "% jednego rdzenia. Możliwe: słońce, etui, albo ciepło, które jeszcze nie zeszło. "
                        + "Jeśli to wraca bez powodu, sprawdź stan baterii w ustawieniach.");
            if (e.measured && !e.charging && !e.saver) c.fix = Fix.SAVER;
            out.add(c);
        }
        out.sort((x, y) -> Double.compare(y.score, x.score));
        return out;
    }

    static String systemHint(App a) {
        String n = a.label.toLowerCase();
        if (n.contains("dex2oat") || n.contains("odrefresh"))
            return "Android optymalizuje apki po aktualizacji. Samo minie, najszybciej na ładowarce w nocy.";
        if (n.contains("kswapd") || n.contains("lmkd"))
            return "Brakuje pamięci RAM. Zamknij nieużywane apki i karty.";
        if (n.contains("media"))
            return "System przetwarza zdjęcia lub wideo. Zwykle kończy sam.";
        if (n.contains("surfaceflinger") || n.contains("composer"))
            return "To rysowanie ekranu: animacje, wideo i wysokie odświeżanie.";
        return "To część systemu, więc jej nie zamykam. Jeśli trwa to długo, uruchom telefon ponownie.";
    }
}
