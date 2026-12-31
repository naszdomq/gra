package pl.maciek.chlodnik.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Set;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rozum raportu: progi, oceny, odczyt zrzutów, skracanie. Czego nie zmierzono, jest NaN albo -1 i wychodzi jako BRAK DANYCH. */
public final class Health {
    private Health() {}

    /** Numer układu raportu. Zwiększyć, gdy zmieni się znaczenie kluczy w bloku DANE. */
    public static final int FORMAT = 2;
    public static final int HARD = 12_000, TARGET = 8_000;
    /** Pojemność znamionowa OnePlus 12. */
    public static final double DESIGN = 5400;
    public static final String DATA = "== DANE ==";

    public enum V {
        ZLE("ŹLE"), UWAGA("UWAGA"), BRAK("BRAK DANYCH"), OK("OK");
        public final String text;
        V(String t) { text = t; }
    }

    public static final class Check {
        public final String id, name, value, limit;
        public final V v;
        Check(String id, String name, V v, String value, String limit) { this.id = id; this.name = name; this.v = v; this.value = value; this.limit = limit; }
        public String line() { return v.text + " | " + name + ": " + value + (limit.isEmpty() ? "" : " [" + limit + "]"); }
    }

    /** Wszystko, co zmierzono. Wartość początkowa znaczy „nie zmierzono". */
    public static final class In {
        public double temp = Double.NaN, skin = Double.NaN;
        /** Praca procesora poza ekranem, % jednego rdzenia. */
        public double bgCpu = Double.NaN;
        /** Spadek baterii przy zgaszonym ekranie, %/h; ile godzin obejmuje; skąd. */
        public double offRate = Double.NaN, offHours = Double.NaN;
        public String offFrom = "";
        /** Udział czasu ze zgaszonym ekranem, w którym telefon nie spał, 0-1. */
        public double awake = Double.NaN;
        /** Mediana poboru przy włączonym ekranie bez ładowania. */
        public double onWatts = Double.NaN;
        public int onCount;
        /** Największa blokada uśpienia jednej apki, min na godzinę. */
        public double wake = Double.NaN;
        public String wakeWho = "";
        public boolean netKnown, mobile;
        public int signal = -1;
        public String net = "";
        /** Udział czasu ze słabym zasięgiem, 0-1; minuty pracy radia na godzinę. */
        public double weak = Double.NaN, radioMin = Double.NaN;
        public boolean powerKnown, charging, wireless;
        /** Kod Androida: 2 = dobra, 0 = brak danych. */
        public int health, cycles;
        public double capacity = Double.NaN;
        public int refresh, bright = -1;
        public boolean access, paired, guard, guardOn, recordFresh;
        public boolean patched;
        /** Procesor zużywany przez apki odłożone do pamięci: przy sprawnym zamrażaniu jest to zero. */
        public double cached = Double.NaN;
        /** Znana usterka OnePlusa 12: wątek pakujący pamięć pracuje bez przerwy. */
        public double osense = Double.NaN;
        public int patchKept = -1, patchLost;
        public String patchError = "";
        /** Zasady zapobiegania: działa, nie działa choć powinna, czeka na użytkownika, nieobsługiwane, wyłączone do wyboru, czeka na warunki. */
        public int[] rules;
        public double peak = Double.NaN, hours = Double.NaN;
        public int hot = -1;
    }

    public static List<Check> judge(In i) {
        List<Check> l = new ArrayList<>();
        l.add(over("temp", "Temperatura baterii teraz", i.temp, 38, 42, "°"));
        l.add(over("skin", "Czujnik przy procesorze teraz", i.skin, 55, 65, "°"));
        boolean log = i.hot >= 0 && i.hours >= 1;
        l.add(new Check("hot", "Nagrzania w 48 h", !log ? V.BRAK : i.hot == 0 ? V.OK : i.hot > 3 || i.peak >= 42 ? V.ZLE : V.UWAGA,
                i.hot < 0 ? "nie zmierzono" : i.hot + ", szczyt " + n(i.peak) + "°, zapis obejmuje " + n(i.hours) + " h", "od " + n(HOT_IN) + "°; źle: ponad 3 albo szczyt 42°"));
        l.add(over("osense", "System stale pakuje pamięć (osense.compress)", i.osense, 5, 20, "% rdzenia"));
        l.add(over("cached", "Praca apek, które powinny stać w pamięci", i.cached, 3, 10, "% rdzenia"));
        l.add(over("bgcpu", "Procesor poza ekranem", i.bgCpu, 60, 120, "% rdzenia"));
        if (Double.isNaN(i.offRate) || !(i.offHours >= 1)) l.add(new Check("offdrain", "Spadek baterii przy zgaszonym ekranie", V.BRAK,
                Double.isNaN(i.offRate) ? "nie zmierzono" : "za mało czasu: " + n(i.offHours) + " h", "min. 1 h pomiaru"));
        else l.add(new Check("offdrain", "Spadek baterii przy zgaszonym ekranie", level(i.offRate, 1, 2.5),
                n(i.offRate) + " %/h z " + n(i.offHours) + " h (" + i.offFrom + ")", "uwaga 1, źle 2,5 %/h"));
        l.add(over("awake", "Czuwanie bez snu przy zgaszonym ekranie", i.awake * 100, 10, 30, "% czasu"));
        if (Double.isNaN(i.onWatts) || i.onCount < 5) l.add(new Check("onwatts", "Pobór przy włączonym ekranie", V.BRAK,
                Double.isNaN(i.onWatts) ? "nie zmierzono" : "za mało wpisów: " + i.onCount, "min. 5 wpisów"));
        else l.add(new Check("onwatts", "Pobór przy włączonym ekranie", level(i.onWatts, 3, 5), "mediana " + n(i.onWatts) + " W, wpisów: " + i.onCount, "uwaga 3, źle 5 W"));
        Check w = over("wakelock", "Najdłuższa blokada uśpienia", i.wake, 6, 20, " min/h");
        l.add(i.wakeWho.isEmpty() || w.v == V.BRAK ? w : new Check(w.id, w.name, w.v, w.value + ", " + i.wakeWho, w.limit));
        l.add(radio(i));
        l.add(new Check("charge", "Ładowanie", !i.powerKnown ? V.BRAK : i.charging && (i.wireless || i.temp >= 38) ? V.UWAGA : V.OK,
                !i.powerKnown ? "nie zmierzono" : !i.charging ? "nie ładuje się" : i.wireless ? "bezprzewodowe" : "kabel", "uwaga: bezprzewodowe albo kabel przy 38°"));
        l.add(battery(i));
        l.add(new Check("screen", "Ekran", i.refresh <= 0 && i.bright < 0 ? V.BRAK : V.OK, (i.refresh > 0 ? i.refresh + " Hz" : "odświeżanie: brak")
                + ", jasność " + (i.bright < 0 ? "brak" : i.bright + "%"), "sam fakt, nie oceniam"));
        l.add(new Check("access", "Pełny dostęp", i.access ? V.OK : V.ZLE, i.access ? "działa" : i.paired ? "nie działa, choć był sparowany" : "nigdy nie sparowany", ""));
        l.add(new Check("guard", "Strażnik i zapis temperatury", i.guard && i.recordFresh ? V.OK : i.guard || i.guardOn ? V.UWAGA : V.ZLE,
                i.guard ? i.recordFresh ? "działa" : "działa, ale zapis jest stary" : i.guardOn ? "włączony, ale nie pracuje" : "wyłączony", "zapis młodszy niż 60 min"));
        V p = !i.patched ? V.UWAGA : !i.patchError.isEmpty() ? V.ZLE : i.patchKept == 0 || i.patchLost > 0 ? V.UWAGA : i.patchKept < 0 ? V.BRAK : V.OK;
        l.add(new Check("patch", "Łatka", p, (!i.patched ? "nie założona" : i.patchKept < 0 ? "założona, stanu apek nie sprawdziłem"
                : "założona, trzyma apek: " + i.patchKept + ", puściło: " + i.patchLost) + (i.patchError.isEmpty() ? "" : ", błąd: " + i.patchError), "uwaga: 0 apek albo coś puściło"));
        int[] r = i.rules;
        if (r == null || r.length < 6 || Arrays.stream(r).sum() == 0) l.add(new Check("rules", "Zapobieganie", V.BRAK, "brak listy zasad", ""));
        else l.add(new Check("rules", "Zapobieganie", r[1] + r[2] > 0 ? V.UWAGA : r[0] > 0 ? V.OK : V.BRAK, "działa " + r[0] + ", nie działa choć powinna " + r[1]
                + ", czeka na użytkownika " + r[2] + ", telefon nie obsługuje " + r[3] + ", do wyboru i wyłączone " + r[4] + ", czeka na warunki " + r[5],
                "uwaga: coś nie działa albo czeka na użytkownika"));
        l.sort((a, b) -> a.v.compareTo(b.v));
        return l;
    }

    private static Check radio(In i) {
        String name = "Sieć", limit = "uwaga: zasięg 2/4 lub słaby przez 30% czasu; źle: 0-1/4";
        String more = (Double.isNaN(i.weak) ? "" : ", słaby zasięg " + Math.round(i.weak * 100) + "% czasu")
                + (Double.isNaN(i.radioMin) ? "" : ", modem pracował " + n(i.radioMin) + " min/h");
        if (!i.netKnown) return new Check("radio", name, V.BRAK, "nie zmierzono" + more, limit);
        if (!i.mobile) return new Check("radio", name, i.weak >= 0.3 ? V.UWAGA : V.OK, (i.net.isEmpty() ? "bez sieci" : i.net) + more, limit);
        V v = i.signal < 0 ? V.BRAK : i.signal <= 1 ? V.ZLE : i.signal == 2 || i.weak >= 0.3 ? V.UWAGA : V.OK;
        return new Check("radio", name, v, "komórkowa " + (i.net.isEmpty() ? "(typ nieznany)" : i.net) + ", zasięg " + (i.signal < 0 ? "brak" : i.signal + "/4") + more, limit);
    }

    private static Check battery(In i) {
        double part = i.capacity / DESIGN;
        boolean cap = part >= 0.6 && part <= 1.15;
        String s = "cykle " + (i.cycles > 0 ? "" + i.cycles : "brak") + ", pojemność " + (Double.isNaN(i.capacity) ? "brak" : cap
                ? Math.round(i.capacity) + " mAh = " + Math.round(part * 100) + "% z " + Math.round(DESIGN) + " (szacunek)"
                : "odczyt " + Math.round(i.capacity) + " mAh nie pasuje do " + Math.round(DESIGN) + ", może to jedno z dwóch ogniw")
                + ", stan wg Androida: " + (i.health == 2 ? "dobry" : i.health <= 1 ? "brak" : i.health == 7 ? "zimna" : "problem, kod " + i.health);
        V v = i.health > 2 && i.health != 7 || cap && part < 0.7 ? V.ZLE : i.cycles >= 1000 || cap && part < 0.8 ? V.UWAGA
                : i.cycles <= 0 && !cap && i.health != 2 ? V.BRAK : V.OK;
        return new Check("battery", "Zużycie baterii", v, s, "uwaga 1000 cykli lub 80%, źle 70%");
    }

    private static Check over(String id, String name, double v, double warn, double bad, String unit) {
        return new Check(id, name, level(v, warn, bad), Double.isNaN(v) ? "nie zmierzono" : n(v) + unit, "uwaga " + n(warn) + ", źle " + n(bad));
    }

    static V level(double v, double warn, double bad) { return Double.isNaN(v) ? V.BRAK : v >= bad ? V.ZLE : v >= warn ? V.UWAGA : V.OK; }

    /** Liczba po polsku, najwyżej jedno miejsce po przecinku. */
    public static String n(double d) {
        if (Double.isNaN(d) || Double.isInfinite(d)) return "brak";
        long r = Math.round(d * 10);
        return (r < 0 ? "-" : "") + Math.abs(r) / 10 + (r % 10 == 0 ? "" : "," + Math.abs(r % 10));
    }

    static double median(List<Double> l) {
        List<Double> s = new ArrayList<>();
        for (double d : l) if (!Double.isNaN(d)) s.add(d);
        if (s.isEmpty()) return Double.NaN;
        Collections.sort(s);
        return (s.get((s.size() - 1) / 2) + s.get(s.size() / 2)) / 2;
    }

    // --- statystyki baterii ---

    public static final class Item {
        public final String name;
        public final double value;
        public final int uid;
        Item(int u, String n, double v) { uid = u; name = n; value = v; }
    }

    /** Dane od ostatniego wyzerowania statystyk (zwykle od pełnego naładowania). NaN = telefon tego nie podał. */
    public static final class Batt {
        public double hours = Double.NaN, offHours = Double.NaN, awake = Double.NaN, screenMin = Double.NaN, radioMin = Double.NaN, dozeMin = Double.NaN;
        public double onPct = Double.NaN, offPct = Double.NaN, weak = Double.NaN, lte = Double.NaN, nr = Double.NaN;
        public double estimated = Double.NaN, learned = Double.NaN;
        /** System uciął zrzut w połowie, więc listy mogą być niepełne. */
        public boolean torn;
        /** Blokady apek i jądra (min), powody wybudzeń (razy), zadania (min), budziki (razy). */
        public final List<Item> wake = new ArrayList<>(), kernel = new ArrayList<>(), reasons = new ArrayList<>(), jobs = new ArrayList<>(), alarms = new ArrayList<>();
    }

    private static final Pattern LINE = Pattern.compile("\\d+,(\\d{1,9}),l,([a-z]+),(.*)");
    /** Nazwa blokady może mieć przecinki, więc kotwicą są znaczniki f, p, bp. */
    private static final Pattern LOCK = Pattern.compile("(.*?),\\d+,f,.*?,(\\d{1,15}),p,\\d+(?:,.*?,(\\d{1,15}),bp,\\d+)?.*");

    /** Wynik `dumpsys batterystats -c`, tylko wiersze "l". */
    public static Batt batt(String s) {
        Batt b = new Batt();
        Map<Integer, Double> alarms = new LinkedHashMap<>();
        for (String raw : (s == null ? "" : s).split("\n")) {
            String l = raw.trim();
            if (l.length() > 4000) continue;
            Matcher m = LINE.matcher(l);
            if (!m.matches()) {
                b.torn |= l.contains("DUMP TIMEOUT");
                continue;
            }
            int uid = Integer.parseInt(m.group(1));
            String type = m.group(2), rest = m.group(3);
            String[] f = rest.split(",", -1);
            switch (type) {
                case "bt": {
                    double all = num(f, 1), off = num(f, 6), offUp = num(f, 7);
                    if (uid != 0 || !Double.isNaN(b.hours) || !(all > 0)) break;
                    b.hours = all / 3.6e6;
                    b.offHours = off / 3.6e6;
                    if (off >= 600_000 && offUp <= off * 1.01) b.awake = Math.min(1, offUp / off);
                    b.estimated = mah(num(f, 8));
                    b.learned = mah(num(f, 10));
                    break;
                }
                case "m":
                    if (uid != 0) break;
                    b.screenMin = num(f, 0) / 6e4;
                    b.radioMin = num(f, 4) / 6e4;
                    b.dozeMin = num(f, 11) / 6e4;
                    break;
                case "dc":
                    if (uid == 0) { b.onPct = num(f, 2); b.offPct = num(f, 3); }
                    break;
                case "sgt":
                    if (uid == 0) b.weak = share(f, 0, 1);
                    break;
                case "dct":
                    if (uid == 0) { b.lte = share(f, 13, 19); b.nr = share(f, 20, 20); }
                    break;
                case "wl": {
                    Matcher w = LOCK.matcher(rest);
                    if (!w.matches()) break;
                    double ms = Double.parseDouble(w.group(3) != null ? w.group(3) : w.group(2));
                    if (ms >= 60_000 && ms < 1e10) b.wake.add(new Item(uid, tag(w.group(1)), ms / 6e4));
                    break;
                }
                case "kwl": case "wr": case "jb": case "wua": {
                    int q = rest.startsWith("\"") ? rest.lastIndexOf('"') : -1;
                    int c = q > 0 ? q + 1 : type.equals("wua") ? rest.lastIndexOf(',') : rest.indexOf(',');
                    if (c <= 0 || c >= rest.length()) break;
                    String name = tag(rest.substring(0, c).replace("\"", ""));
                    double x = num(rest.substring(c + 1).split(",", -1), type.equals("wr") ? 1 : 0);
                    if (!(x > 0) || x > 1e10) break;
                    if (type.equals("wr")) b.reasons.add(new Item(uid, name, x));
                    else if (type.equals("wua")) alarms.merge(uid, x, Double::sum);
                    else if (x >= 60_000) (type.equals("kwl") ? b.kernel : b.jobs).add(new Item(uid, name, x / 6e4));
                    break;
                }
                default:
            }
        }
        for (Map.Entry<Integer, Double> a : alarms.entrySet()) b.alarms.add(new Item(a.getKey(), "", a.getValue()));
        for (List<Item> l : Arrays.asList(b.wake, b.kernel, b.reasons, b.jobs, b.alarms)) l.sort((x, y) -> Double.compare(y.value, x.value));
        return b;
    }

    private static double mah(double v) { return !(v > 0) ? Double.NaN : v > 100_000 ? v / 1000 : v; }

    /** Udział dwóch pól w sumie. Tabela krótsza niż pole = nie wiadomo. */
    private static double share(String[] f, int a, int b) {
        double all = 0, x = 0;
        for (int i = 0; i < f.length; i++) {
            double v = num(f, i);
            if (Double.isNaN(v)) return Double.NaN;
            all += v;
            if (i == a || i == b) x += v;
        }
        return f.length <= Math.max(a, b) || all < 600_000 ? Double.NaN : x / all;
    }

    private static double num(String[] f, int i) {
        return i >= f.length || !f[i].matches("\\d{1,18}(\\.\\d{1,9})?") ? Double.NaN : Double.parseDouble(f[i]);
    }

    /** Nazwa blokady bez konta: przy synchronizacji ostatni człon bywa adresem e-mail. */
    static String tag(String s) {
        if (s.startsWith("*sync*")) {
            String[] p = s.split("/");
            s = p.length > 1 ? p[0] + "/" + p[1] : p[0];
        }
        return cut(clean(s), 60);
    }

    private static final Pattern UID = Pattern.compile("^\\s*(?:UID|Uid) (u\\d{1,4}a\\d{1,5}|\\d{1,9}): ([\\d.]{1,12})(.*)");

    /** uid -> {razem, na ekranie, w tle, usługa, uśpiona w pamięci} w mAh; brak podziału = NaN. */
    public static Map<Integer, double[]> split(String usage) {
        Map<Integer, double[]> out = new LinkedHashMap<>();
        int i = usage == null ? -1 : usage.indexOf("Estimated power use");
        if (i < 0) return out;
        for (String l : usage.substring(i).split("\n")) {
            Matcher m = UID.matcher(l);
            if (!m.matches()) continue;
            double[] d = {real(m.group(2)), Double.NaN, Double.NaN, Double.NaN, Double.NaN};
            String[] k = {"fg", "bg", "fgs", "cached"};
            for (int j = 0; j < 4; j++) {
                Matcher x = Pattern.compile("(?:^|\\s)" + k[j] + ": ([\\d.]{1,12})").matcher(m.group(3));
                if (x.find()) d[j + 1] = real(x.group(1));
            }
            // Android pomija w wierszu stany równe zero, więc przy znanym podziale brak wpisu to zero.
            boolean any = false;
            for (int j = 1; j < 5; j++) any |= !Double.isNaN(d[j]);
            for (int j = 1; j < 5; j++) if (any && Double.isNaN(d[j])) d[j] = 0;
            if (!Double.isNaN(d[0])) out.putIfAbsent(Dumps.uid(m.group(1)), d);
        }
        return out;
    }

    private static double real(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // --- sieć ---

    public static final class Radio { public String net = ""; public int dbm; }

    /** Rodzaj sieci i siła sygnału z `telephony.registry`. Identyfikatorów stacji nie czytamy, bo to położenie. */
    public static Radio radio(String s) {
        Radio r = new Radio();
        if (s == null) return r;
        int log = s.toLowerCase(Locale.ROOT).indexOf("local log"); // dalej jest historia
        String now = log > 0 ? s.substring(0, log) : s;
        Matcher m = Pattern.compile("TelephonyDisplayInfo ?\\{network=(\\w+), overrideNetwork=(\\w+)").matcher(now);
        String net = "", over = "";
        while (m.find()) if (net.isEmpty() || net.equals("UNKNOWN")) { net = m.group(1); over = m.group(2); }
        if (net.equals("NR")) r.net = "5G";
        else if (over.startsWith("NR_") || Dumps.fiveG(now)) r.net = "5G z LTE";
        else if (net.startsWith("LTE")) r.net = "LTE";
        else if (!net.equals("UNKNOWN")) r.net = net;
        if (r.net.isEmpty()) {
            m = Pattern.compile("getRilDataRadioTechnology=\\d+\\((\\w+)\\)").matcher(now);
            while (m.find()) if (r.net.isEmpty() && !m.group(1).equals("Unknown")) r.net = m.group(1).startsWith("NR") ? "5G" : m.group(1);
        }
        m = Pattern.compile(r.net.equals("5G") ? "ssRsrp ?= ?(-\\d{2,3})\\b" : "\\brsrp=(-\\d{2,3})\\b").matcher(now);
        if (m.find()) r.dbm = Integer.parseInt(m.group(1));
        return r;
    }

    // --- inne zrzuty ---

    private static final String PKG = "[A-Za-z]\\w*(?:\\.\\w+)+";

    /** `am get-standby-bucket` bez nazwy: apka -> kubełek. */
    public static Map<String, Integer> buckets(String s) {
        Map<String, Integer> out = new LinkedHashMap<>();
        Matcher m = Pattern.compile("(?m)^\\s*(" + PKG + "):[ \\t]*(\\d{1,3})\\s*$").matcher(s == null ? "" : s);
        while (m.find()) out.put(m.group(1), Integer.parseInt(m.group(2)));
        return out;
    }

    public static String bucket(int n) {
        switch (n) {
            case 5: return "zwolniona";
            case 10: return "aktywna";
            case 20: return "częsta";
            case 30: return "średnia";
            case 40: return "rzadka";
            case 45: return "uśpiona";
            case 50: return "nigdy nieużywana";
            default: return "kubełek " + n;
        }
    }

    /** Lista pakietów, po jednym w wierszu. Z `deviceidle whitelist` tylko wpisy użytkownika. */
    public static List<String> packages(String s) {
        List<String> out = new ArrayList<>();
        for (String l : (s == null ? "" : s).split("\n")) {
            String t = l.trim();
            if (t.startsWith("user,")) t = t.split(",", -1)[1];
            if (t.matches(PKG)) out.add(t);
        }
        return out;
    }

    private static final Pattern BUSY = Pattern.compile("\\+?([\\d.]{1,8})% \\d+/(\\S.*?): .*"),
            BUSY_HEAD = Pattern.compile("CPU usage from (\\d{1,12})ms to (\\d{1,12})ms ago.*");

    /** `dumpsys cpuinfo`: najmocniejsze procesy, a w minutes[0] długość okresu (NaN = nie podano). */
    public static List<Item> cpuinfo(String s, double[] minutes) {
        List<Item> out = new ArrayList<>();
        minutes[0] = Double.NaN;
        for (String l : (s == null ? "" : s).split("\n")) {
            Matcher h = BUSY_HEAD.matcher(l.trim()), m = BUSY.matcher(l.trim());
            if (h.matches()) minutes[0] = (Double.parseDouble(h.group(1)) - Double.parseDouble(h.group(2))) / 6e4;
            if (m.matches() && !Double.isNaN(real(m.group(1)))) out.add(new Item(-1, thread(m.group(2)), real(m.group(1))));
        }
        out.sort((a, b) -> Double.compare(b.value, a.value));
        return out;
    }

    /** Jak Dumps.heat, ale uszkodzony odczyt to brak danych, a nie wyjątek. */
    public static double heat(String s, int type) {
        try {
            return Dumps.heat(s, type);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Najcieplejszy czujnik każdego rodzaju oraz działające chłodzenie. */
    public static String sensors(String s) {
        if (s == null || !s.contains("Temperature{")) return "";
        String[] names = {"procesor", "grafika", "bateria", "obudowa", "gniazdo USB", "wzmacniacz modemu", null, null, null, "NPU", null, null, "modem", null, "Wi-Fi", "aparat"};
        List<String> out = new ArrayList<>(), dev = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            double t = names[i] == null ? Double.NaN : heat(s, i);
            if (!Double.isNaN(t)) out.add(names[i] + " " + n(t) + "°");
        }
        int cool = s.indexOf("Current cooling devices");
        Matcher m = Pattern.compile("CoolingDevice\\{mValue=(\\d+), mType=\\d+, mName=([^,}]+)").matcher(cool < 0 ? "" : s.substring(cool));
        while (m.find()) if (!m.group(1).matches("0+") && dev.size() < 5) dev.add(cut(m.group(2), 24) + "=" + m.group(1));
        m = Pattern.compile("Thermal Status: (\\d+)").matcher(s);
        return String.join(", ", out) + (m.find() ? "; stan cieplny Androida " + m.group(1) + " z 6" : "")
                + (s.contains("IsStatusOverride: true") ? " (ustawiony sztucznie, nieprawdziwy)" : "") + (dev.isEmpty() ? "" : "; hamulce: " + String.join(", ", dev));
    }

    private static List<String> block(String s, String name) {
        List<String> l = new ArrayList<>();
        boolean in = false;
        for (String x : s.split("\n")) {
            if (x.matches("#\\w+")) in = x.equals("#" + name);
            else if (in && !x.trim().isEmpty()) l.add(x.trim());
        }
        return l;
    }

    private static String list(Collection<String> l) { return l.isEmpty() ? "brak" : cut(String.join(", ", l), 260); }

    /** Kto zmusza sam system do pracy. Statystyki baterii tego nie pokazują, bo zapisują to na konto Androida. */
    public static List<String> hidden(String raw, java.util.function.IntFunction<String> who) {
        List<String> out = new ArrayList<>();
        if (raw == null || !raw.contains("#okna")) return out;
        Set<String> acc = new TreeSet<>(), over = new TreeSet<>(), small = new TreeSet<>();
        for (String x : block(raw, "dostepnosc")) for (String y : x.split(":")) if (y.contains("/")) acc.add(y.split("/")[0]);
        out.add("Ułatwienia dostępu (dostają każdy ruch na ekranie): " + list(acc));
        String win = "", type = "";
        boolean size = false;
        for (String x : block(raw, "okna")) {
            java.util.regex.Matcher w = java.util.regex.Pattern.compile("^Window #\\d+ Window\\{\\S+ \\S+ (.+?)\\}").matcher(x), t = java.util.regex.Pattern.compile("\\bty=(\\w+)").matcher(x);
            if (w.find()) { win = w.group(1); type = ""; size = false; }
            if (t.find()) { type = t.group(1); size = x.contains("(fillxfill)"); }
            if (x.matches(".*\\b(isVisible|isOnScreen)=true.*") && type.matches("APPLICATION_OVERLAY|ACCESSIBILITY_OVERLAY|SYSTEM_OVERLAY|SYSTEM_ALERT|PHONE|2006|2038|2032")) over.add(win + (size ? " (cały ekran)" : ""));
        }
        out.add("Nakładki na ekranie (ekran składany podwójnie): " + list(over));
        for (String x : block(raw, "okienka")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("A=\\d+:(\\S+).*mode=(\\w+)").matcher(x);
            if (m.find()) small.add(m.group(1) + " " + (m.group(2).equals("pinned") ? "obraz w obrazie" : "pływające okno") + (x.contains("visible=true") ? "" : ", niewidoczne"));
        }
        out.add("Małe okienka: " + list(small));
        Map<String, Integer> sens = new TreeMap<>();
        String now = "";
        for (String x : block(raw, "czujniki")) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\| uid (\\d+)").matcher(x);
            if (m.find()) now = who.apply(Integer.parseInt(m.group(1)));
            else if (!now.isEmpty()) sens.merge(now, 1, Integer::sum);
        }
        List<String> l = new ArrayList<>();
        sens.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(8).forEach(e -> l.add(e.getKey() + " " + e.getValue()));
        out.add("Czujniki włączone teraz (apka i liczba): " + list(l));
        List<String> scan = new ArrayList<>();
        now = "";
        for (String x : block(raw, "bluetooth")) {
            if (x.endsWith("(Registered)")) now = x.replace("(Registered)", "").trim();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("LE scans[^:]*:\\s*(\\d+)").matcher(x);
            if (m.find() && !now.isEmpty() && !m.group(1).equals("0")) { scan.add(now + " " + m.group(1)); now = ""; }
        }
        out.add("Szukanie urządzeń Bluetooth (apka i ile razy): " + list(scan));
        List<String> sf = new ArrayList<>();
        for (String x : block(raw, "skladanie")) sf.add(x.replaceAll("[| ]+", " ").trim());
        out.add("Składanie obrazu (CLIENT = przez grafikę, drożej): " + list(sf));
        if (!block(raw, "pamiec").isEmpty()) out.add("Pamięć: " + cut(String.join(", ", block(raw, "pamiec")).replaceAll("\\s+", " "), 400));
        return out;
    }

    /** Ile zajmuje wątek o tej nazwie w drugim odczycie „top"; 0, gdy go nie ma wśród zajętych, NaN bez odczytu. */
    public static double thread(String top, String name) {
        List<String> l = new ArrayList<>();
        for (String x : (top == null ? "" : top).split("\n")) if (x.trim().matches("[\\d.]+\\s+\\S.*")) l.add(x.trim());
        for (String x : l.subList(l.size() / 2, l.size())) if (x.endsWith(" " + name)) return Double.parseDouble(x.split("\\s+")[0]);
        return l.isEmpty() ? Double.NaN : 0;
    }

    /** Najbardziej zajęte wątki systemu z drugiego odczytu „top". */
    public static String threads(String top) {
        List<String> l = new ArrayList<>();
        for (String x : (top == null ? "" : top).split("\n")) if (x.trim().matches("[\\d.]+\\s+\\S.*")) l.add(x.trim());
        List<String> out = new ArrayList<>();
        for (String x : l.subList(l.size() / 2, l.size())) {
            String[] f = x.split("\\s+", 2);
            if (Double.parseDouble(f[0]) >= 0.6 && out.size() < 8) out.add(cut(f[1], 30) + " " + f[0] + "%");
        }
        return out.isEmpty() ? "" : "Co robi system_server (wątki): " + String.join(", ", out);
    }

    /** Wątki jądra różnią się numerkami, więc łączymy je po nazwie. */
    public static String thread(String name) {
        String s = name.trim();
        if (s.startsWith("kworker") || s.startsWith("[kworker")) return "[kworker]";
        if (s.startsWith("[")) return s.replaceAll("[/:_-]?\\d+(?=[/:\\]]|$)", "");
        String[] p = (s.startsWith("/") ? s.substring(s.lastIndexOf('/') + 1) : s).split(":");
        return p.length > 1 ? p[0] + ":" + p[1] : p.length == 1 ? p[0] : s;
    }

    public static String state(int adj) {
        return adj < 0 ? "system" : adj == 0 ? "na wierzchu" : adj <= 250 ? "widoczna lub usługa" : adj < 900 ? "w tle" : "uśpiona w pamięci";
    }

    public static String system(int uid) {
        switch (uid) {
            case 0: return "root/jądro";
            case 1000: return "system Android";
            case 1001: return "modem i telefon";
            case 1002: return "Bluetooth";
            case 1010: return "Wi-Fi";
            case 1013: return "media";
            case 1021: return "GPS";
            case 1041: return "dźwięk";
            case 1047: return "aparat";
            case 1073: return "stos sieci";
            case 2000: return "powłoka (też moduł Chłodnika)";
            default: return "uid " + uid;
        }
    }

    // --- czarna skrzynka ---

    static final double HOT_IN = 38.5, HOT_OUT = 37.5;
    private static final long GAP = 25 * 60_000L;

    public static final class Episode {
        public long start, end, peakAt;
        public double from, peak, watts = Double.NaN, charging, screen;
        public int signal = -1;
        public String app = "", net = "", cpu = "";
    }

    /** Czas powyżej 38,5° (koniec poniżej 37,5° albo przerwa w zapisie). Okoliczności liczone od 15 minut przed progiem. */
    public static List<Episode> hot(List<Detective.Row> r, long since) {
        List<Episode> out = new ArrayList<>();
        for (int i = 0, last = -1; i < r.size(); i++) {
            if (r.get(i).t < since || !(r.get(i).temp >= HOT_IN)) continue;
            int a = i, b = i;
            while (b + 1 < r.size() && r.get(b + 1).temp >= HOT_OUT && r.get(b + 1).t - r.get(b).t <= GAP) b++;
            while (a - 1 > last && r.get(i).t - r.get(a - 1).t <= 15 * 60_000L) a--;
            out.add(episode(r, a, i, b));
            i = last = b;
        }
        return out;
    }

    private static Episode episode(List<Detective.Row> r, int a, int i, int b) {
        Episode e = new Episode();
        e.start = r.get(i).t;
        e.end = r.get(b).t;
        e.from = r.get(a).temp;
        double all = 0, sig = 0, sigT = 0, cpuT = 0;
        List<Double> w = new ArrayList<>();
        Map<String, Double> apps = new HashMap<>(), nets = new HashMap<>(), cpu = new HashMap<>();
        for (int k = a; k <= b; k++) {
            Detective.Row x = r.get(k);
            double d = k == 0 ? 1 : Math.min(4, Math.max(0.1, (x.t - r.get(k - 1).t) / 60_000.0));
            all += d;
            if (x.temp > e.peak) { e.peak = x.temp; e.peakAt = x.t; }
            if (x.temp < e.from && k < i) e.from = x.temp;
            if (x.charging) e.charging += d;
            if (x.screen) { e.screen += d; if (!x.app.isEmpty()) apps.merge(x.app, d, Double::sum); }
            if (x.mobile && x.signal >= 0) { sig += x.signal * d; sigT += d; }
            nets.merge(!x.net.isEmpty() ? x.net : x.mobile ? "komórkowa" : "bez komórkowej", d, Double::sum);
            if (!x.charging) w.add(x.watts);
            if (!x.cpu.isEmpty()) cpuT += d;
            for (Map.Entry<String, Double> c : x.cpu.entrySet()) cpu.merge(c.getKey(), c.getValue() * d, Double::sum);
        }
        e.charging /= all;
        e.screen /= all;
        if (sigT > 0) e.signal = (int) Math.round(sig / sigT);
        e.watts = median(w);
        e.app = top(apps, all / 100, 2);
        e.net = top(nets, all / 100, 2);
        e.cpu = cpuT == 0 ? "" : top(cpu, cpuT, 4);
        return e;
    }

    private static String top(Map<String, Double> m, double div, int max) {
        List<Map.Entry<String, Double>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> { int c = Double.compare(b.getValue(), a.getValue()); return c != 0 ? c : a.getKey().compareTo(b.getKey()); });
        List<String> s = new ArrayList<>();
        for (Map.Entry<String, Double> e : l.subList(0, Math.min(max, l.size())))
            if (Math.round(e.getValue() / div) >= 1) s.add(e.getKey() + " " + Math.round(e.getValue() / div) + "%");
        return String.join(", ", s);
    }

    public static String line(Episode e, ZoneId z) {
        long min = Math.max(1, Math.round((e.end - e.start) / 6e4));
        return date(e.start, z) + ", " + min + " min, " + n(e.from) + "° → " + n(e.peak) + "° o " + date(e.peakAt, z).split(" ")[1]
                + "; ładowanie " + Math.round(e.charging * 100) + "% czasu, ekran " + Math.round(e.screen * 100) + "%"
                + "; na ekranie: " + (e.app.isEmpty() ? "brak danych" : e.app) + "; sieć: " + e.net + (e.signal < 0 ? "" : ", zasięg " + e.signal + "/4")
                + "; pobór " + (Double.isNaN(e.watts) ? "brak" : n(e.watts) + " W") + "; procesor: " + (e.cpu.isEmpty() ? "brak danych" : e.cpu);
    }

    /** Najwyższa temperatura co pół godziny, w wierszach po 6 godzin. "+" = było ładowanie, "." = brak wpisu. */
    public static List<String> tempLines(List<Detective.Row> r, long now, int hours, ZoneId z) {
        List<String> out = new ArrayList<>();
        if (r.isEmpty()) return out;
        ZonedDateTime t = Instant.ofEpochMilli(Math.max(now - hours * 3600_000L, r.get(0).t)).atZone(z);
        long from = t.toLocalDate().atTime(t.getHour() / 6 * 6, 0).atZone(z).toInstant().toEpochMilli(), step = 1800_000L;
        for (long a = from; a <= now; a += 12 * step) {
            double[] max = new double[12];
            boolean[] plug = new boolean[12];
            boolean any = false;
            for (Detective.Row x : r) if (x.t >= a && x.t < a + 12 * step && x.t <= now) {
                int k = (int) ((x.t - a) / step);
                max[k] = Math.max(max[k], x.temp);
                plug[k] |= x.charging;
                any = true;
            }
            if (!any) continue;
            StringBuilder s = new StringBuilder(date(a, z)).append(" |");
            for (int k = 0; k < 12 && a + k * step <= now; k++) s.append(' ').append(max[k] <= 0 ? "." : Math.round(max[k]) + (plug[k] ? "+" : ""));
            out.add(s.toString());
        }
        return out;
    }

    /** Spadek przy zgaszonym ekranie z zapisu: {%/h, godziny}. Liczą się tylko sąsiednie wpisy bez ekranu i kabla. */
    public static double[] offDrain(List<Detective.Row> r, long since) {
        double h = 0, pct = 0;
        for (int i = 1; i < r.size(); i++) {
            Detective.Row a = r.get(i - 1), b = r.get(i);
            if (a.t < since || a.screen || b.screen || a.charging || b.charging || a.level < 0 || b.level < 0 || b.level > a.level) continue;
            double d = (b.t - a.t) / 3.6e6;
            if (d <= 0 || d > 3) continue;
            h += d;
            pct += a.level - b.level;
        }
        return new double[]{h > 0 ? pct / h : Double.NaN, h};
    }

    /** Pobór przy włączonym ekranie, bez ładowania: {mediana W, liczba wpisów}. */
    public static double[] onWatts(List<Detective.Row> r, long since) {
        List<Double> l = new ArrayList<>();
        for (Detective.Row x : r) if (x.t >= since && x.screen && !x.charging && !Double.isNaN(x.watts)) l.add(x.watts);
        return new double[]{median(l), l.size()};
    }

    public static String date(long t, ZoneId z) { return DateTimeFormatter.ofPattern("d.MM HH:mm").format(Instant.ofEpochMilli(t).atZone(z)); }

    public static String span(long ms) {
        if (ms < 0) return "brak";
        long m = ms / 60_000;
        return m < 60 ? m + " min" : m < 48 * 60 ? m / 60 + " h " + m % 60 + " min" : m / 1440 + " dni " + m / 60 % 24 + " h";
    }

    // --- dziennik łatki ---

    /** Wiersze "pakiet|decyzja|powód": najpierw liczba na każdy powód, potem najwyżej max apek (po 5 na powód): odmowy, zmiany, reszta od najrzadszych powodów. */
    public static List<String> why(String log, int max) {
        Map<String, List<String>> by = new LinkedHashMap<>();
        int n = 0;
        for (String l : (log == null ? "" : log).split("\n")) {
            String[] p = l.trim().split("\\|", 3);
            if (p.length < 3 || p[0].trim().isEmpty()) continue;
            n++;
            // Liczby w powodzie rozbiłyby jedną grupę na dziesiątki.
            by.computeIfAbsent(p[1].trim() + ": " + p[2].trim().replaceAll("\\d+([.,]\\d+)?", "N"), k -> new ArrayList<>())
                    .add(p[0].trim() + " | " + p[1].trim() + " | " + cut(p[2].trim(), 110));
        }
        List<String> out = new ArrayList<>();
        if (n == 0) return out;
        List<Map.Entry<String, List<String>>> l = new ArrayList<>(by.entrySet());
        l.sort((a, b) -> b.getValue().size() - a.getValue().size());
        out.add("Rozpatrzone apki: " + n + ". Ile razy który powód:");
        int left = 0;
        List<String> top = new ArrayList<>();
        for (String x : log.split("\n")) if (top.size() < 8 && x.trim().matches("[^|]+\\|[^|]+\\|.*")) top.add(cut(x.trim().replace("|", " | "), 170));
        for (int i = 0; i < l.size(); i++) if (i < 12) out.add("  " + l.get(i).getValue().size() + " x " + cut(l.get(i).getKey(), 130)); else left += l.get(i).getValue().size();
        if (left > 0) out.add("  " + left + " x inne powody");
        out.add("Apki, które zużyły najwięcej, i co z nimi zrobiłem:");
        for (String x : top) out.add("  " + x);
        Collections.reverse(l);
        l.sort((a, b) -> Integer.compare(rank(a.getKey()), rank(b.getKey())));
        out.add("Apki (pakiet | decyzja | powód), najpierw odmowy i zmiany:");
        int shown = 0;
        for (Map.Entry<String, List<String>> e : l) for (String x : e.getValue().subList(0, Math.min(5, e.getValue().size()))) if (shown < max) { out.add("  " + x); shown++; }
        if (shown < n) out.add("  i jeszcze " + (n - shown));
        return out;
    }

    private static final List<String> FIRST = Arrays.asList("odmowa", "blad", "za_wysoko", "uspiona", "uspiona_lagodnie", "bez_tla", "rzadziej", "bez_zmian");

    private static int rank(String group) {
        int i = FIRST.indexOf(group.substring(0, group.indexOf(':')));
        return i < 0 ? FIRST.size() : i;
    }

    // --- tekst ---

    private static final Pattern PRIVATE = Pattern.compile("(?<![\\w.+-])[\\w.+-]{1,64}@[\\w-]+(\\.[\\w-]+)+"                // e-mail
            + "|\\b(?:[0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}\\b"                                               // adres karty sieciowej
            + "|\\b(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\b"              // IPv4
            + "|\\b(?:[0-9a-fA-F]{1,4}:){4,7}[0-9a-fA-F]{0,4}\\b|\\b[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){0,5}::[0-9a-fA-F:]*" // IPv6
            + "|\\+\\d{1,3}(?:[ -]?\\d{2,4}){2,4}|\\b\\d{3}[ -]\\d{3}[ -]\\d{3}\\b|\\b\\d{9,}\\b");                      // telefon, IMEI

    /** Ostatnie sito przed wklejeniem: konta, telefony, adresy. */
    public static String clean(String s) {
        return s == null ? "" : PRIVATE.matcher(cut(s, 3000).replaceAll("[\\r\\n\\t]+", " ")).replaceAll("[ukryte]").replaceAll("\\s+$", "");
    }

    public static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }

    public static final class Section {
        public final String title;
        /** Ważność: 0 zostaje najdłużej. */
        final int rank, keep;
        public final List<String> lines = new ArrayList<>();
        int dropped;
        /** keep: tylu wierszy nie ruszamy dla samej zwięzłości, dopiero gdy grozi twardy limit. */
        public Section(String title, int rank, int keep) { this.title = title; this.rank = rank; this.keep = keep; }
        public Section add(String s) { if (s != null && !s.isEmpty()) lines.add(cut(clean(s), 420)); return this; }
        int size() {
            int n = title.length() + 8;
            for (String l : lines) n += l.length() + 1;
            return n + 30;
        }
        @Override public String toString() {
            StringBuilder s = new StringBuilder("\n== ").append(title).append(" ==\n");
            for (String l : lines) s.append(l).append('\n');
            if (dropped > 0) s.append("(ucięte wiersze: ").append(dropped).append(")\n");
            return s.toString();
        }
    }

    /** Składa raport. Blok DANE zostaje na końcu, a wynik nigdy nie przekracza HARD znaków. */
    public static String compose(String head, List<Section> all, Map<String, String> data) {
        StringBuilder end = new StringBuilder("\n" + DATA + "\n");
        for (Map.Entry<String, String> e : data.entrySet()) {
            String l = e.getKey() + "=" + cut(e.getValue().replaceAll("[\\s=]+", "_"), 300) + "\n";
            if (end.length() + l.length() <= HARD / 2) end.append(l);
        }
        String top = cut(head, 1500);
        trim(all, TARGET - top.length() - end.length(), false);
        trim(all, HARD - top.length() - end.length(), true);
        StringBuilder s = new StringBuilder(top);
        for (Section x : all) if (!x.lines.isEmpty()) s.append(x);
        return s.append(end).toString();
    }

    private static void trim(List<Section> all, int room, boolean force) {
        while (true) {
            int sum = 0;
            Section worst = null;
            for (Section s : all) if (!s.lines.isEmpty()) {
                sum += s.size();
                if (s.lines.size() > (force ? 0 : s.keep) && (worst == null || s.rank > worst.rank)) worst = s;
            }
            if (sum <= room || worst == null) return;
            worst.lines.remove(worst.lines.size() - 1);
            worst.dropped++;
        }
    }

    /** Blok DANE z gotowego raportu. Zepsuty albo pusty tekst daje pustą mapę. */
    public static Map<String, String> data(String report) {
        Map<String, String> m = new LinkedHashMap<>();
        int i = report == null ? -1 : report.lastIndexOf(DATA);
        if (i < 0) return m;
        for (String l : report.substring(i + DATA.length()).split("\n")) {
            int e = l.indexOf('=');
            if (e > 0) m.put(l.substring(0, e).trim(), l.substring(e + 1).trim());
        }
        return m;
    }

    private static final String[][] MAIN = {{"temp", "bateria teraz", "°"}, {"peak48", "szczyt 48 h", "°"}, {"hot48", "nagrzania 48 h", ""}, {"bgcpu", "procesor poza ekranem", "%"},
            {"offdrain", "spadek bez ekranu", " %/h"}, {"awake", "czuwanie bez ekranu", "%"}, {"onwatts", "pobór z ekranem", " W"}, {"patch_kept", "apki trzymane przez łatkę", ""},
            {"rules_on", "działające zasady", ""}, {"bad", "ocen ŹLE", ""}, {"warn", "ocen UWAGA", ""}};

    /** „poprzednio → teraz" dla głównych liczb. */
    /** Co przybyło od poprzedniego raportu. Średnie od ładowania jeszcze długo pokazują stary problem, a tu widać, czy zniknął. */
    public static String since(Map<String, String> old, Map<String, String> now) {
        double h0 = val(old, "stats_h"), h1 = val(now, "stats_h"), h = h1 - h0;
        // Mniej godzin albo więcej, niż minęło: statystyki zaczęły się od nowa.
        if (!(h >= 0.2) || !(h <= (val(now, "t") - val(old, "t")) / 3600 + 0.3)) return "";
        List<String> l = new ArrayList<>();
        String a = old.getOrDefault("wake_pkg", ""), b = now.getOrDefault("wake_pkg", "");
        double w = val(now, "wake_min_h") * h1 - val(old, "wake_min_h") * h0;
        if (!b.isEmpty() && (a.isEmpty() || a.equals(b)) && !Double.isNaN(w)) l.add("blokada uśpienia " + b + ": +" + Math.max(0, Math.round(w)) + " min");
        double off = val(now, "off_h") - val(old, "off_h"), pct = val(now, "off_pct") - val(old, "off_pct");
        if (off >= 0.2 && pct >= 0) l.add("zgaszony ekran " + n(off) + " h, ubyło " + n(pct) + "%");
        return l.isEmpty() ? "" : "Tylko od poprzedniego raportu (" + n(h) + " h na baterii): " + String.join("; ", l) + ".";
    }

    private static double val(Map<String, String> m, String k) {
        try { return Double.parseDouble(m.getOrDefault(k, "")); } catch (NumberFormatException e) { return Double.NaN; }
    }

    /** Trzy najcieplejsze chwile obudowy, co najmniej 20 minut od siebie, i co wtedy pracowało. */
    public static List<String> skin(List<Detective.Row> rows, long since, java.time.ZoneId zone) {
        List<Detective.Row> l = new ArrayList<>(), top = new ArrayList<>();
        for (Detective.Row r : rows) if (r.t >= since && r.skin > 0) l.add(r);
        l.sort((a, b) -> Double.compare(b.skin, a.skin));
        for (Detective.Row r : l) {
            boolean near = false;
            for (Detective.Row x : top) near |= Math.abs(x.t - r.t) < 20 * 60_000L;
            if (!near && top.size() < 3) top.add(r);
        }
        List<String> out = new ArrayList<>();
        for (Detective.Row r : top) {
            List<String> c = new ArrayList<>();
            r.cpu.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(3).forEach(x -> c.add(x.getKey() + " " + Math.round(x.getValue()) + "%"));
            out.add("* " + date(r.t, zone) + " czujnik przy procesorze " + n(r.skin) + "°, bateria " + n(r.temp) + "°" + (r.charging ? ", ładowanie" : "") + (r.screen ? "" : ", ekran zgaszony")
                    + "; na ekranie: " + (r.app.isEmpty() ? "brak danych" : r.app) + (c.isEmpty() ? "" : "; procesor: " + String.join(", ", c)));
        }
        if (!out.isEmpty()) out.add(0, "Najcieplej przy procesorze:");
        return out;
    }

    public static List<String> compare(Map<String, String> old, Map<String, String> now) {
        List<String> out = new ArrayList<>();
        if (old.isEmpty()) return out;
        for (String[] k : MAIN) {
            String a = shown(old.get(k[0]), k[2]), b = shown(now.get(k[0]), k[2]);
            if (!a.equals("brak") || !b.equals("brak")) out.add(k[1] + " " + a + " → " + b);
        }
        if (!out.isEmpty()) out = new ArrayList<>(Collections.singletonList(String.join("; ", out)));
        List<String> was = Arrays.asList(old.getOrDefault("notok", "").split(",")), is = Arrays.asList(now.getOrDefault("notok", "").split(","));
        String worse = extra(is, was), better = extra(was, is);
        if (!worse.isEmpty()) out.add("Nowe uwagi: " + worse);
        if (!better.isEmpty()) out.add("Zniknęły uwagi: " + better);
        return out;
    }

    private static String extra(List<String> a, List<String> b) {
        List<String> l = new ArrayList<>(a);
        l.removeAll(b);
        l.remove("");
        return String.join(", ", l);
    }

    private static String shown(String v, String unit) {
        double d = v == null || v.isEmpty() ? Double.NaN : real(v);
        return Double.isNaN(d) ? "brak" : n(d) + unit;
    }

    /** Liczba do bloku DANE; pusta wartość = nie zmierzono. */
    public static String raw(double d) {
        return Double.isNaN(d) || Double.isInfinite(d) ? "" : new java.math.BigDecimal(d).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
