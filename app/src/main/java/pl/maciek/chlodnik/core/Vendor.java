package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rozum metod właściwych OnePlusowi: ładowanie obok baterii, pakowanie pamięci, czujniki, usługi producenta. */
public final class Vendor {
    private Vendor() { }

    /** Wiersze „nazwa=wartość", „Nazwa : wartość" i „[nazwa]: [wartość]"; pierwszy wygrywa. */
    public static Map<String, String> fields(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher x = Pattern.compile("(?m)^\\s*\\[?([A-Za-z][\\w. ]*?)\\]?\\s*[:=]\\s*\\[?([\\w.,-]*)\\]?\\s*$").matcher(s == null ? "" : s);
        while (x.find()) m.putIfAbsent(x.group(1), x.group(2));
        return m;
    }

    public static double num(Map<String, String> m, String k) {
        String v = m.getOrDefault(k, "");
        return v.matches("-?\\d{1,12}(\\.\\d+)?") ? Double.parseDouble(v) : Double.NaN;
    }

    // --- ładowanie obok baterii ---

    /** Od ilu procent baterii wolno zacząć, poniżej ilu trzeba skończyć i od ilu mA jest co omijać. */
    public static final int FROM = 30, FLOOR = 25, MIN = 300;

    /** Telefon w chwili decyzji. busy: gra, wideo albo mocna praca procesora. */
    public static final class Now {
        public boolean cable, screen, charging, busy;
        public int level = -1;
        public double temp = Double.NaN;
    }

    /** Dlaczego teraz nie zaczynać; pusty napis = można. */
    public static String notNow(Now n) {
        return !n.cable ? "bez kabla" : !n.screen ? "ekran zgaszony" : n.level < FROM ? "bateria poniżej " + FROM + "%"
                : !n.charging ? "bateria się nie ładuje" : n.temp >= 34 || n.busy ? "" : "telefon jest chłodny i mało pracuje";
    }

    /** Dlaczego skończyć; pusty napis = niech trwa. start = poziom baterii przy włączeniu. */
    public static String enough(Now n, int start) {
        return !n.cable ? "kabel odłączony" : !n.screen ? "ekran zgaszony" : n.level < FLOOR ? "bateria poniżej " + FLOOR + "%"
                : n.level <= start - 5 ? "bateria ubywała mimo kabla" : n.temp < 32 && !n.busy ? "telefon ostygł" : "";
    }

    public enum Verdict { DZIALA, NIE, UBYWA, NIEPEWNE }

    /**
     * Wyrok z prądu baterii w mA (plus = ładowanie). use = zwykłe zużycie na baterii, NaN = nieznane.
     * Działa dopiero, gdy ładowanie spadło co najmniej o 70%, a telefon naprawdę je z kabla, nie z baterii.
     */
    public static Verdict verdict(double before, double after, double use) {
        if (!(before >= MIN) || Double.isNaN(after)) return Verdict.NIEPEWNE;
        if (after > before * 0.3) return Verdict.NIE;
        return after < -0.5 * (use > 0 ? Math.max(200, Math.min(1500, use)) : 600) ? Verdict.UBYWA : Verdict.DZIALA;
    }

    /** Surowy odczyt na mA. unit jak w Lab.unit; plus = znak ładowania na tym telefonie (1 albo -1). */
    public static double milliamps(double raw, int unit, int plus) { return unit == 0 || plus == 0 ? Double.NaN : raw * plus / (unit == 1 ? 1000 : 1); }

    /**
     * Które progi sprawdzić po kolei: „-" = bez ruszania progu, „20" = próg na chwilę w dół.
     * ColorOS omija baterię dopiero od progu bypass_charge_value, więc próg wyższy niż poziom baterii nic by nie dał.
     */
    public static List<String> marks(String value, int level, List<Try> l) {
        if (value != null && value.matches("\\d{1,3}")) return Collections.singletonList(Integer.parseInt(value) <= level ? "-" : "20");
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).v == Verdict.DZIALA) return Collections.singletonList(l.get(i).mark);
        return Arrays.asList("-", "20");
    }

    /** Rodzaj ładowarki: numer podany przez ColorOS, a bez niego typ gniazda. */
    public static String kind(Map<String, String> m, boolean usb) {
        double t = num(m, "ChargerTechnology");
        return t >= 0 ? "" + (int) t : usb ? "usb" : "ac";
    }

    /** Znaczenie numerów jest na tym telefonie niesprawdzone, stąd znak zapytania. */
    public static String label(String kind) {
        String[] n = {"zwykła", "VOOC", "SUPERVOOC", "USB PD", "QC", "PPS", "UFCS"};
        return kind.equals("usb") ? "port USB" : kind.equals("ac") ? "sieciowa" : "rodzaj " + kind + (kind.matches("[0-6]") ? " (" + n[kind.charAt(0) - '0'] + "?)" : "");
    }

    /** Jedna próba: czas|rodzaj ładowarki|poziom|próg|przed mA|po mA|wyrok. */
    public static final class Try {
        public final long t;
        public final String kind, mark;
        public final int level;
        public final double before, after;
        public final Verdict v;

        public Try(long t, String kind, int level, String mark, double before, double after, Verdict v) {
            this.t = t; this.kind = kind; this.level = level; this.mark = mark; this.before = before; this.after = after; this.v = v;
        }

        public String line() { return t + "|" + kind + "|" + level + "|" + mark + "|" + Math.round(before) + "|" + (Double.isNaN(after) ? "" : Math.round(after)) + "|" + v; }
    }

    /** Próby od podanej chwili, od najstarszej. Uszkodzone wiersze pomija. */
    public static List<Try> tries(String s, long since) {
        List<Try> l = new ArrayList<>();
        for (String x : (s == null ? "" : s).split("\n")) try {
            String[] f = x.split("\\|", -1);
            Try t = new Try(Long.parseLong(f[0]), f[1], Integer.parseInt(f[2]), f[3], Double.parseDouble(f[4]), f[5].isEmpty() ? Double.NaN : Double.parseDouble(f[5]), Verdict.valueOf(f[6]));
            if (t.t >= since) l.add(t);
        } catch (RuntimeException ignored) { }
        return l;
    }

    /** Trzy ostatnie próby z tą ładowarką nic nie dały. Każda była w innych warunkach, bo tego pilnuje again(). */
    public static boolean given(List<Try> l, String kind) {
        int bad = 0;
        for (Try t : l) if (t.kind.equals(kind)) bad = t.v == Verdict.DZIALA ? 0 : bad + 1;
        return bad >= 3;
    }

    /** Ładowarki, z którymi się nie udało. */
    public static List<String> lost(List<Try> l) {
        List<String> out = new ArrayList<>();
        for (Try t : l) if (!out.contains(t.kind) && given(l, t.kind)) out.add(t.kind);
        return out;
    }

    /** Metoda się wycofała: co najmniej jedna ładowarka odpadła, a żadna inna nie działa. Nowy rodzaj ładowarki i tak dostanie próbę. */
    public static boolean quit(List<Try> l) {
        for (Try t : l) if (t.v == Verdict.DZIALA && !given(l, t.kind)) return false;
        return !lost(l).isEmpty();
    }

    /** Po nieudanej próbie w tym samym ładowaniu wracamy dopiero przy wyraźnie innym poziomie baterii. block -1 = dopiero po odłączeniu kabla, -2 = bez blokady. */
    public static boolean again(int block, int level) { return block == -2 || block >= 0 && Math.abs(level - block) >= 15; }

    /** {średnio przed, średnio po, ile razy} z udanych prób, w mA. */
    public static double[] effect(List<Try> l) {
        double a = 0, b = 0;
        int n = 0;
        for (Try t : l) if (t.v == Verdict.DZIALA) { a += t.before; b += Math.max(0, t.after); n++; }
        return new double[]{n == 0 ? Double.NaN : a / n, n == 0 ? Double.NaN : b / n, n};
    }

    // --- pamięć ---

    /** Rozszerzenie pamięci RAM i wątek, który ją pakuje. */
    public static final class Memory {
        /** GB: pamięć tak, jak pisze ją producent (24), i dołożona z rozszerzenia. */
        public int ram, extra;
        /** GB całego obszaru wymiany. */
        public double swap = Double.NaN;
        /** null = telefon tego nie podał. */
        public Boolean on;
        /** Setne sekundy pracy wątku osense.compress od startu telefonu, -1 = nie ma go. */
        public long ticks = -1;
    }

    public static Memory memory(String s) {
        Memory r = new Memory();
        Matcher x = Pattern.compile("(?m)^(MemTotal|SwapTotal):\\s*(\\d+) kB").matcher(s == null ? "" : s);
        while (x.find()) {
            double gb = Long.parseLong(x.group(2)) / 1048576.0;
            if (x.group(1).equals("SwapTotal")) r.swap = gb;
            else for (int n : new int[]{2, 3, 4, 6, 8, 12, 16, 18, 24, 32}) if (r.ram == 0 && gb <= n) r.ram = n;
        }
        Map<String, String> m = fields(s);
        String k = "persist.sys.oplus.nandswap", v = m.getOrDefault(k, "");
        double now = num(m, k + ".swapsize.curr"), size = Double.isNaN(now) ? num(m, k + ".swapsize") : now;
        if (v.matches("true|1")) r.on = true;
        else if (v.matches("false|0")) r.on = false;
        else if (size >= 0) r.on = size > 0 && !m.getOrDefault(k + ".condition", "").equals("false");
        if (Boolean.TRUE.equals(r.on) && size > 0) r.extra = (int) size;
        double t = num(m, "osense");
        if (t >= 0) r.ticks = (long) t;
        return r;
    }

    /** Pomiar pakowania pamięci: czas|numer uruchomienia|sekundy bez snu|setne sekundy pracy|rozszerzenie 1/0|% w tej chwili. */
    public static final class Pack {
        public long t, up, ticks;
        public int boot;
        public boolean on;
        public double now = Double.NaN;

        public String line() { return t + "|" + boot + "|" + up + "|" + ticks + "|" + (on ? 1 : 0) + "|" + (Double.isNaN(now) ? "" : Math.round(now * 10) / 10.0); }

        /** Średnio % rdzenia od startu telefonu, liczone tylko z czasu, gdy telefon nie spał. */
        public double average() { return up > 0 ? ticks / (double) up : Double.NaN; }
        public double hours() { return up / 3600.0; }
        /** Średnia od startu gubi świeży kłopot, a pojedyncza chwila stary, więc liczy się większa. */
        public double worst() { return Double.isNaN(now) ? average() : Math.max(now, average()); }
    }

    public static List<Pack> packs(String s) {
        List<Pack> l = new ArrayList<>();
        for (String x : (s == null ? "" : s).split("\n")) try {
            String[] f = x.split("\\|", -1);
            Pack p = new Pack();
            p.t = Long.parseLong(f[0]); p.boot = Integer.parseInt(f[1]); p.up = Long.parseLong(f[2]); p.ticks = Long.parseLong(f[3]);
            p.on = f[4].equals("1");
            if (!f[5].isEmpty()) p.now = Double.parseDouble(f[5]);
            l.add(p);
        } catch (RuntimeException ignored) { }
        return l;
    }

    /** {ostatni pomiar z rozszerzeniem, najnowszy bez niego z późniejszego uruchomienia, po co najmniej godzinie} albo null. */
    public static Pack[] change(List<Pack> l) {
        Pack a = null, b = null;
        for (Pack p : l) {
            if (p.on) { a = p; b = null; }
            else if (a != null && p.boot != a.boot && p.up >= 3600) b = p;
        }
        return b == null ? null : new Pack[]{a, b};
    }

    /** Rozszerzenie wyłączone w ustawieniach, ale telefon nie był jeszcze uruchomiony ponownie. */
    public static boolean waitsForRestart(List<Pack> l, int boot, Boolean on) {
        for (Pack p : l) if (p.boot == boot && p.on) return Boolean.FALSE.equals(on);
        return false;
    }

    // --- czujniki ---

    public static final class Sensor {
        public final String name;
        public final int type;
        public final double temp;
        Sensor(String name, int type, double temp) { this.name = name; this.type = type; this.temp = temp; }
    }

    private static final Pattern TEMP = Pattern.compile("Temperature\\{mValue=(-?[\\d.]+), mType=(-?\\d+), mName=([^,}]*)");

    static List<Sensor> list(String thermal) {
        String s = thermal == null ? "" : thermal;
        int i = s.indexOf("Current temperatures from HAL"), end = s.indexOf("Current cooling devices", Math.max(0, i));
        String now = i < 0 ? s : end > i ? s.substring(i, end) : s.substring(i);
        List<Sensor> l = new ArrayList<>();
        for (Matcher m = TEMP.matcher(now); m.find(); ) try {
            double v = Double.parseDouble(m.group(1));
            int t = Integer.parseInt(m.group(2));
            if (v > 0 && v < 130 && (t < 6 || t > 8)) l.add(new Sensor(m.group(3).trim(), t, v)); // 6-8 to napięcie i prąd, nie stopnie
        } catch (NumberFormatException ignored) { }
        return l;
    }

    private static final String[] KINDS = {"procesor", "grafika", "bateria", "obudowa", "USB", "wzmacniacz", "", "", "", "NPU", "TPU", "ekran", "modem", "układ", "Wi-Fi", "aparat", "latarka", "głośnik", "otoczenie", "złącze"};

    /** Wszystkie czujniki w jednym wierszu, obudowa pierwsza, procesor ostatni. Numerowane łączy w grupę „cpu-*-* ×8 48-61". */
    public static String sensors(String thermal) {
        Map<Integer, Map<String, List<Sensor>>> by = new TreeMap<>((a, b) -> rank(a) - rank(b));
        for (Sensor s : list(thermal)) by.computeIfAbsent(s.type, k -> new LinkedHashMap<>()).computeIfAbsent(s.name.replaceAll("\\d+", "*"), k -> new ArrayList<>()).add(s);
        List<String> out = new ArrayList<>();
        by.forEach((t, groups) -> {
            List<String> one = new ArrayList<>();
            groups.forEach((name, l) -> {
                if (l.size() < 3) { for (Sensor s : l) one.add(s.name + " " + Health.n(s.temp)); return; }
                double lo = 999, hi = 0;
                for (Sensor s : l) { lo = Math.min(lo, s.temp); hi = Math.max(hi, s.temp); }
                one.add(name + " ×" + l.size() + " " + Math.round(lo) + "-" + Math.round(hi));
            });
            out.add((t >= 0 && t < KINDS.length ? KINDS[t] : "typ " + t) + ": " + String.join(", ", one));
        });
        return String.join("; ", out);
    }

    private static int rank(int type) { return type == 3 ? -10 : type == 18 ? -9 : type == 2 ? -8 : type == 1 ? 100 : type == 9 ? 101 : type == 0 ? 102 : type; }

    /**
     * Czujnik najbliższy temu, co czuje ręka, albo null. Najpierw PhoneTemp z `dumpsys battery` (podaje go ColorOS),
     * potem najchłodniejszy sensowny czujnik typu SKIN, najchętniej o nazwie związanej z obudową.
     * Obudowa nie bywa dużo cieplejsza niż bateria, więc 50-58° przy baterii 37° to czujnik koło procesora i odpada.
     */
    public static Sensor skin(String thermal, String battery, double batt) {
        double phone = num(fields(battery), "PhoneTemp") / 10;
        if (sane(phone, batt)) return new Sensor("PhoneTemp", 3, phone);
        Sensor best = null;
        boolean named = false;
        for (Sensor s : list(thermal)) {
            if (s.type != 3 || !sane(s.temp, batt)) continue;
            boolean n = s.name.toLowerCase(Locale.ROOT).matches(".*(shell|case|back|front|frame|quiet|skin).*");
            if (best == null || n && !named || n == named && s.temp < best.temp) { best = s; named = n; }
        }
        return best;
    }

    private static boolean sane(double t, double batt) { return t > 5 && t < 60 && (Double.isNaN(batt) || t >= batt - 10 && t <= batt + 8); }

    // --- usługi producenta ---

    /** Same nazwy usług z `cmd -l`, które dokłada producent. */
    public static String services(String s) {
        TreeSet<String> l = new TreeSet<>();
        for (String x : (s == null ? "" : s).split("\n"))
            if (x.trim().matches("(?i)[\\w./-]*(oplus|osense|horae|hans|athena|cosa|oiface|cabc|gameopt)[\\w./-]*")) l.add(x.trim());
        return String.join(", ", l);
    }
}
