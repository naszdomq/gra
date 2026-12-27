package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;

/** Czysta logika bez Androida: z pomiarów robi listę przyczyn od najbardziej prawdopodobnej. */
public final class Diagnoser {
    public static final double WARM = 39, HOT = 43, COOL = 36.5;

    public enum Fix { NONE, STOP, RESTART_APP, SAVER, WIFI, BRIGHTNESS, LOCATION, HOTSPOT, NETWORK, BATTERY }

    public static final class App {
        public String pkg, label;
        public double cpu;
        public int adj = 1000;
        public boolean foreground, browser, guarded, game;
        /** Nic ważnego nie robi dla użytkownika (muzyka, nawigacja i rozmowa mają adj <= 250). */
        public boolean idle() { return !foreground && adj > 250; }
    }

    public static final class Env {
        public double temp;
        public int thermal;
        public boolean charging, mobile, measured, saver;
        public int signal = -1, brightness = -1;
        public boolean wireless, hotspot, fiveG, screenOn = true, deep;
        /** Stan baterii wg Androida: 2 = dobry, 0 = brak danych. */
        public int health, cycles, refresh, gpu = -1;
        public double kbps = -1, watts = Double.NaN;
        public double cpuTemp = Double.NaN, gpuTemp = Double.NaN, skinTemp = Double.NaN;
        /** null = system nie podał danych */
        public List<App> gps, camera, jobs, awake;
        public boolean hot() { return temp >= WARM || thermal >= 2; }
    }

    public static final class Cause {
        public String title, why, pkg;
        public Fix fix = Fix.NONE;
        public double score;
        /** Można zamknąć samemu, bez pytania. */
        public boolean auto;
        /** Świeżo opuszczona: zamknąć samemu dopiero, gdy grzeje także przy następnym sprawdzeniu. */
        public boolean later;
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
                c = new Cause(Math.min(70, a.cpu * 0.6), a.label + " mocno pracuje", load + ". " + systemHint(a));
            } else if (a.foreground && a.browser) {
                c = new Cause(Math.min(75, a.cpu * 0.8), "Ciężka strona w: " + a.label,
                        load + ". Zwykle winne są reklamy, wideo albo dużo otwartych kart. "
                        + "Ponowne uruchomienie zwalnia karty z pamięci. Niewysłane formularze przepadną.");
                c.fix = Fix.RESTART_APP;
            } else if (a.foreground) {
                c = new Cause(Math.min(75, a.cpu * 0.7), a.label + " obciąża telefon",
                        load + ". To apka, której teraz używasz.");
                c.fix = e.charging || e.saver ? Fix.NONE : Fix.SAVER;
            } else if (a.idle()) {
                c = new Cause(Math.min(90, a.cpu * 1.5), a.label + (a.game ? " pracuje, choć jest zminimalizowana" : " grzeje w tle"),
                        load + (a.game ? ". Jeśli trwa mecz, nie zatrzymuj jej." : ", choć nie ma jej na ekranie."));
                c.fix = Fix.STOP;
                // 700 = apka, z której właśnie wyszedłeś; możesz chcieć do niej wrócić.
                c.auto = !a.game && a.adj != 700;
                c.later = !a.game && a.adj == 700;
            } else {
                c = new Cause(Math.min(80, a.cpu), a.label + " działa w tle",
                        load + ". Może właśnie grać muzykę, nawigować albo coś pobierać, więc sam jej nie zamknę.");
                c.fix = Fix.STOP;
            }
            c.pkg = a.pkg;
            out.add(c);
        }
        extra(e, out, sum);
        if (e.charging && e.wireless && e.temp >= 37)
            out.add(new Cause(e.hot() ? 62 : 30, "Ładowanie bezprzewodowe",
                    "Grzeje dużo mocniej niż kabel. Zdejmij telefon z ładowarki albo użyj kabla."));
        else if (e.charging && e.temp >= 37)
            out.add(new Cause(e.hot() ? 55 : 25, "Ładowanie",
                    "Szybkie ładowanie samo grzeje baterię. Odłącz kabel albo odłóż telefon na czas ładowania."));
        if (e.mobile && e.signal >= 0 && e.signal <= 1) {
            Cause c = new Cause(e.hot() ? 50 : 15, "Słaby zasięg",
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
                    ? new Cause(1, "Nie widzę jeszcze winnego", "Tu sprawdzam tylko podstawy. Zrób test 5 minut albo nagraj chwilę, w której telefon się grzeje.")
                    : new Cause(1, "Żadna apka nie wygląda na winną",
                        "Procesor pracuje na " + Math.round(sum) + "% jednego rdzenia. Możliwe: słońce, etui, albo ciepło, które jeszcze nie zeszło. "
                        + "Jeśli to wraca bez powodu, sprawdź stan baterii w ustawieniach.");
            if (e.measured && !e.charging && !e.saver) c.fix = Fix.SAVER;
            out.add(c);
        }
        out.sort((x, y) -> Double.compare(y.score, x.score));
        return out;
    }

    /** Przyczyny, których nie widać po samych apkach. */
    private static void extra(Env e, List<Cause> out, double cpu) {
        if (e.gps != null) for (App a : e.gps) {
            Cause c = new Cause(e.hot() ? 48 : 18, "GPS pracuje dla: " + a.label,
                    "Ciągłe ustalanie położenia grzeje telefon nawet przy zgaszonym ekranie.");
            own(c, a, Fix.LOCATION, out);
        }
        if (e.camera != null) for (App a : e.camera)
            own(new Cause(65, "Aparat jest włączony przez: " + a.label, "Kamera to jeden z najgorętszych podzespołów."), a, Fix.NONE, out);
        if (e.awake != null) for (App a : e.awake)
            own(new Cause(a.idle() ? 42 : 20, a.label + " nie daje telefonowi zasnąć",
                    "Trzyma procesor obudzony od " + Math.max(1, Math.round(a.cpu / 60)) + " min."), a, Fix.NONE, out);
        if (e.hotspot) {
            Cause c = new Cause(58, "Włączony hotspot", "Telefon udostępnia internet innym urządzeniom. Modem i Wi-Fi pracują wtedy bez przerwy.");
            c.fix = Fix.HOTSPOT;
            out.add(c);
        }
        if (e.kbps >= 800) {
            String jobs = "";
            if (e.jobs != null) for (App a : e.jobs) jobs += (jobs.isEmpty() ? "" : ", ") + a.label;
            out.add(new Cause(e.mobile ? 52 : 34, "Trwa duże pobieranie lub wysyłanie",
                    "Teraz leci około " + num(e.kbps / 1024) + " MB na sekundę."
                    + (jobs.isEmpty() ? " Zwykle to aktualizacje, kopia zdjęć albo wideo." : " W tle działają teraz: " + jobs + ".")));
        }
        if (e.gpu >= 60 || (e.gpuTemp >= 60 && !(e.cpuTemp > e.gpuTemp + 3)))
            out.add(new Cause(46, "Mocno pracuje układ graficzny",
                    (e.gpu >= 0 ? "Obciążenie grafiki: " + e.gpu + "%. " : "") + "Winna jest zwykle gra, wideo, animowana tapeta albo wysokie odświeżanie ekranu."));
        if (e.mobile && e.fiveG && e.signal > 1 && e.hot()) {
            Cause c = new Cause(28, "Internet przez 5G", "5G potrafi grzać bardziej niż LTE. Jeśli to się powtarza, ustaw preferowany typ sieci na LTE i porównaj.");
            c.fix = Fix.NETWORK;
            out.add(c);
        }
        if (e.health == 3 || e.health == 4 || e.health == 5 || e.health == 6) {
            Cause c = new Cause(95, "Android zgłasza problem z baterią",
                    e.health == 3 ? "Bateria się przegrzewa. Odłącz ładowarkę i odłóż telefon w chłodne miejsce."
                            : "Tego nie naprawi żadna apka. Pokaż telefon w serwisie.");
            c.fix = Fix.BATTERY;
            out.add(c);
        }
        if (e.measured && !e.charging && e.hot() && cpu < 60 && e.watts >= 3)
        {
            Cause c = new Cause(20, "Prąd ucieka poza procesorem", "Telefon pobiera około " + num(e.watts)
                    + " W, choć apki prawie nic nie liczą. Wtedy grzeje ekran, modem albo grafika, a nie otwarte apki.");
            if (!e.saver) c.fix = Fix.SAVER;
            out.add(c);
        }
    }

    private static void own(Cause c, App a, Fix system, List<Cause> out) {
        c.pkg = a.pkg;
        c.fix = a.pkg == null || a.guarded || a.foreground ? system : Fix.STOP;
        out.add(c);
    }

    public static final class Check {
        public final String name, value;
        /** 1 dobrze, 0 podejrzane, -1 brak danych */
        public final int state;
        Check(String n, String v, int s) { name = n; value = v; state = s; }
    }

    /** Lista wszystkiego, co zostało sprawdzone, razem z tym, czego telefon nie udostępnił. */
    public static List<Check> checks(Env e, List<App> apps) {
        List<Check> l = new ArrayList<>();
        double sum = 0, bg = 0, sys = 0;
        for (App a : apps) {
            sum += a.cpu;
            if (a.pkg == null || a.guarded) sys += a.cpu; else if (!a.foreground) bg += a.cpu;
        }
        l.add(e.measured ? new Check("Apki w tle", Math.round(bg) + "% rdzenia", bg < 12 ? 1 : 0) : none("Apki w tle"));
        l.add(e.measured ? new Check("Procesy systemu", Math.round(sys) + "% rdzenia", sys < 60 ? 1 : 0) : none("Procesy systemu"));
        l.add(heat("Temperatura procesora", e.cpuTemp, 70));
        l.add(heat("Temperatura grafiki", e.gpuTemp, 60));
        l.add(heat("Temperatura obudowy", e.skinTemp, 40));
        l.add(e.gpu < 0 ? none("Obciążenie grafiki") : new Check("Obciążenie grafiki", e.gpu + "%", e.gpu < 60 ? 1 : 0));
        l.add(names("GPS", e.gps));
        l.add(names("Aparat", e.camera));
        l.add(names("Blokowanie uśpienia", e.awake));
        l.add(e.jobs == null ? none("Zadania w tle") : new Check("Zadania w tle", e.jobs.isEmpty() ? "brak" : list(e.jobs), 1));
        l.add(!e.deep ? none("Hotspot") : new Check("Hotspot", e.hotspot ? "włączony" : "wyłączony", e.hotspot ? 0 : 1));
        l.add(e.kbps < 0 ? none("Ruch w sieci") : new Check("Ruch w sieci", Math.round(e.kbps) + " KB/s", e.kbps < 800 ? 1 : 0));
        l.add(new Check("Sieć", !e.mobile ? "nie komórkowa" : (e.fiveG ? "5G" : "komórkowa")
                + (e.signal < 0 ? "" : ", zasięg " + e.signal + "/4"), e.mobile && e.signal >= 0 && e.signal <= 1 ? 0 : 1));
        l.add(new Check("Ładowanie", !e.charging ? "nie" : e.wireless ? "bezprzewodowe" : "kabel", e.charging && e.temp >= 37 ? 0 : 1));
        l.add(new Check("Ekran", (e.brightness < 0 ? "" : "jasność " + e.brightness + "%, ") + e.refresh + " Hz", e.brightness >= 85 ? 0 : 1));
        l.add(Double.isNaN(e.watts) || e.charging ? none("Pobór prądu")
                : new Check("Pobór prądu", "ok. " + num(e.watts) + " W", e.watts < 4 ? 1 : 0));
        l.add(e.health == 0 || e.health == 1 ? none("Stan baterii") : new Check("Stan baterii",
                (e.health == 2 ? "bez zgłoszonych usterek" : "zgłoszony problem") + (e.cycles > 0 ? ", cykle: " + e.cycles : ""),
                e.health == 2 && e.cycles < 1000 ? 1 : 0));
        if (!e.measured) l.removeIf(k -> k.state == -1);
        return l;
    }

    private static String num(double d) { return String.valueOf(Math.round(d * 10) / 10.0).replace('.', ','); }

    private static Check none(String n) { return new Check(n, "brak danych", -1); }

    private static Check heat(String n, double t, double limit) {
        return Double.isNaN(t) ? none(n) : new Check(n, Math.round(t) + "°", t < limit ? 1 : 0);
    }

    private static Check names(String n, List<App> l) {
        return l == null ? none(n) : new Check(n, l.isEmpty() ? "nie" : list(l), l.isEmpty() ? 1 : 0);
    }

    private static String list(List<App> l) {
        StringBuilder s = new StringBuilder();
        for (App a : l) s.append(s.length() > 0 ? ", " : "").append(a.label);
        return s.toString();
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
