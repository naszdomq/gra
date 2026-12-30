package pl.maciek.chlodnik.core;

import java.util.*;

/** Oszczędne słuchanie: pomiar pracy apki, kolejność prób, wyrok i pamięć wyników. Bez klas Androida. */
public final class Cure {
    public static final String HEAT = "cieplo", TRIM = "pamiec", SAVER = "oszczedzanie";
    /** Od najbezpieczniejszego. */
    public static final List<String> ORDER = Collections.unmodifiableList(Arrays.asList(HEAT, TRIM, SAVER));
    public static final String GOOD = "pomaga", NONE = "bez różnicy", BROKE = "przerwało granie", CUT = "niedokończona", FADED = "przestało pomagać", REFUSED = "telefon odmówił";
    /** Od tylu procent rdzenia warto cokolwiek robić; o tyle musi spaść praca, żeby lekarstwo zostało. */
    public static final double HEAVY = 50, GAIN = 0.2;
    static final long HOUR = 3600_000L, NIGHT = 16 * HOUR, AGAIN = 14 * 24 * HOUR;
    private static final int MISSES = 3;

    private Cure() { }

    public static String name(String cure) { return cure.equals(HEAT) ? "stan cieplny" : cure.equals(TRIM) ? "zwolnienie pamięci" : "oszczędzanie baterii"; }

    // --- pomiar ---

    /** Jedna odpowiedź modułu na „sluchanie stan”. Liczniki narastają, więc liczy się różnica dwóch. */
    public static final class Shot {
        public double sec, busy;                                   // czas i praca całego telefonu w sekundach
        final Map<String, Long> procs = new HashMap<>();           // pid.start -> ticki
        final Map<String, long[]> threads = new HashMap<>();       // pid.tid -> {ticki, ostatni rdzeń}
        final Map<Integer, double[]> freq = new HashMap<>();       // rdzeń -> {suma kHz*czas, czas, teraz kHz}
        public final Set<Integer> audio = new TreeSet<>();
        public String session = "";                                // numer stanu sesji apki, "" = nie ma sesji
        /** Najwyższy prawdziwy stan cieplny z czujników, -1 = nieznany. */
        public int real = -1;

        public static Shot parse(String s) {
            Shot x = new Shot();
            for (String l : s.split("\n")) {
                String[] f = l.trim().split(" ");
                switch (f[0]) {
                    case "t": x.sec = Double.parseDouble(f[1]) / 1000; x.busy = Double.parseDouble(f[2]) / 100; break;
                    case "p": x.procs.put(f[1], Long.parseLong(f[2])); break;
                    case "w": x.threads.put(f[1], new long[]{Long.parseLong(f[2]), Long.parseLong(f[3])}); break;
                    case "f": for (String c : f[1].split(",")) x.freq.put(Integer.parseInt(c), new double[]{Double.parseDouble(f[2]), Double.parseDouble(f[3]), Double.parseDouble(f[4])}); break;
                    case "a": for (int i = 1; i < f.length; i++) x.audio.add(Integer.parseInt(f[i])); break;
                    case "s": x.session = f[1]; break;
                    case "h": x.real = Integer.parseInt(f[1]); break;
                    default:
                }
            }
            return x;
        }

        public boolean plays(int uid, boolean bySession) { return audio.contains(uid % 100000) || bySession && session.equals("3"); }
        /** 6 buforuje, 8 łączy się: apka sama próbuje grać dalej. */
        public boolean buffers() { return session.equals("6") || session.equals("8"); }
    }

    /** Średnia z okna pomiaru. */
    public static final class Load {
        double sec, ticks, phone, freqTicks, freqSum, wattSum;
        int wattN;

        public void add(Shot a, Shot b) {
            double d = b.sec - a.sec;
            if (d <= 0) return;
            sec += d;
            phone += Math.max(0, b.busy - a.busy);
            for (Map.Entry<String, Long> p : b.procs.entrySet()) ticks += Math.max(0, p.getValue() - a.procs.getOrDefault(p.getKey(), a.procs.isEmpty() ? p.getValue() : 0L));
            for (Map.Entry<String, long[]> t : b.threads.entrySet()) {
                long[] was = a.threads.get(t.getKey());
                double n = t.getValue()[0] - (was == null ? t.getValue()[0] : was[0]), g = ghz(a, b, (int) t.getValue()[1]);
                if (n > 0 && g > 0) { freqTicks += n; freqSum += n * g; }
            }
        }

        public void watts(double w) { if (w > 0) { wattSum += w; wattN++; } }

        private static double ghz(Shot a, Shot b, int cpu) {
            double[] x = a.freq.get(cpu), y = b.freq.get(cpu);
            if (x == null || y == null) return 0;
            double g = (y[1] > x[1] ? (y[0] - x[0]) / (y[1] - x[1]) : (x[2] + y[2]) / 2) / 1e6;
            return g < 0.05 ? 0 : g; // emulator podaje sztuczne 1 kHz
        }

        public double cpu() { return sec > 0 ? ticks / sec : 0; }
        public double phone() { return sec > 0 ? phone / sec * 100 : 0; }
        public double ghz() { return freqTicks > 0 ? freqSum / freqTicks : Double.NaN; }
        /** Miliardy taktów na sekundę: procent razy taktowanie. Mniejsze taktowanie to mniej ciepła przy tym samym procencie. */
        public double work() { return cpu() / 100 * ghz(); }
        public double watts() { return wattN > 0 ? wattSum / wattN : Double.NaN; }
        public double seconds() { return sec; }
    }

    /** O ile spadła praca: 0.6 = o 60%. Bez taktowania liczy się sam procent. */
    public static double drop(double cpu0, double work0, double cpu1, double work1) {
        boolean f = work0 > 0 && !Double.isNaN(work1);
        double a = f ? work0 : cpu0, b = f ? work1 : cpu1;
        return a > 0 ? 1 - b / a : 0;
    }

    // --- pamięć wyników ---

    public static final class Result {
        public String pkg, version, cure, verdict;
        public long t;
        public double cpu0, work0, watt0, cpu1, work1, watt1;
        /** Po ilu sekundach dźwięk wrócił, -1 = nie wrócił. Tylko przy przerwanym graniu. */
        public int back = -1;

        public double drop() { return Cure.drop(cpu0, work0, cpu1, work1); }

        String line() {
            return String.join("|", "R", pkg, version, cure, verdict, "" + t, n(cpu0), n(work0), n(watt0), n(cpu1), n(work1), n(watt1), "" + back);
        }

        static Result parse(String[] f) {
            Result r = new Result();
            r.pkg = f[1]; r.version = f[2]; r.cure = f[3]; r.verdict = f[4]; r.t = Long.parseLong(f[5]);
            r.cpu0 = d(f[6]); r.work0 = d(f[7]); r.watt0 = d(f[8]); r.cpu1 = d(f[9]); r.work1 = d(f[10]); r.watt1 = d(f[11]);
            r.back = Integer.parseInt(f[12]);
            return r;
        }

        public String report() {
            String nums = Math.round(cpu0) + "% → " + Math.round(cpu1) + "% rdzenia" + pair(", praca ", work0, work1, " mld taktów/s") + pair(", pobór ", watt0, watt1, " W");
            String what = pkg + ", " + name(cure) + ": ";
            switch (verdict) {
                case GOOD: return what + nums + ", grało dalej, ZOSTAJE";
                case BROKE: return "NIE ZADZIAŁAŁO: " + what + "granie stanęło, cofnięte" + (back < 0 ? ", dźwięk sam nie wrócił" : ", dźwięk wrócił po " + back + " s") + ", nie użyję go więcej";
                case CUT: return what + "próba niedokończona (ekran, koniec grania albo pauza)";
                case REFUSED: return "NIE ZADZIAŁAŁO: " + what + REFUSED;
                default: return "NIE ZADZIAŁAŁO: " + what + nums + ", grało dalej, " + verdict;
            }
        }
    }

    /** Ostatnia noc: ile minut słuchania i jak ciężko pracowała apka. */
    public static final class Night {
        public String pkg = "", cures = "";
        public long from, to;
        public double min, cpuMin, before;

        public double cpu() { return min > 0 ? cpuMin / min : 0; }
        public String report() {
            return "ostatnie słuchanie: " + pkg + ", " + Math.round(min) + " min, " + Math.round(before) + "% → średnio " + Math.round(cpu()) + "% rdzenia, "
                    + (cures.isEmpty() ? "bez lekarstw" : "z: " + cures);
        }
    }

    public static final class Memory {
        private final Map<String, Result> all = new LinkedHashMap<>();
        private final Map<String, Integer> miss = new TreeMap<>();
        private final List<Long> starts = new ArrayList<>();
        public Night night = new Night();
        /** Ile razy sprawdzone lekarstwa weszły od razu. */
        public int uses;

        public static Memory parse(String s) {
            Memory m = new Memory();
            for (String l : s.split("\n")) try {
                String[] f = l.split("\\|", -1);
                if (f[0].equals("R")) { Result r = Result.parse(f); m.all.put(r.pkg + "|" + r.cure, r); }
                if (f[0].equals("M")) m.miss.put(f[1], Integer.parseInt(f[2]));
                if (f[0].equals("S")) m.starts.add(Long.parseLong(f[1]));
                if (f[0].equals("U")) m.uses = Integer.parseInt(f[1]);
                if (f[0].equals("N")) {
                    Night n = m.night;
                    n.pkg = f[1]; n.from = Long.parseLong(f[2]); n.to = Long.parseLong(f[3]); n.min = d(f[4]); n.cpuMin = d(f[5]); n.before = d(f[6]); n.cures = f[7];
                }
            } catch (RuntimeException ignored) { } // uszkodzony wiersz znaczy tylko nową próbę
            return m;
        }

        public String text() {
            List<String> l = new ArrayList<>();
            for (Result r : all.values()) l.add(r.line());
            for (Map.Entry<String, Integer> x : miss.entrySet()) l.add("M|" + x.getKey() + "|" + x.getValue());
            for (long t : starts) l.add("S|" + t);
            l.add("U|" + uses);
            if (!night.pkg.isEmpty()) l.add(String.join("|", "N", night.pkg, "" + night.from, "" + night.to, n(night.min), n(night.cpuMin), n(night.before), night.cures));
            return String.join("\n", l);
        }

        /** Najnowsze pierwsze. */
        public List<Result> results() {
            List<Result> l = new ArrayList<>(all.values());
            l.sort((a, b) -> Long.compare(b.t, a.t));
            return l;
        }

        /** Sprawdzone lekarstwa wchodzą od razu, bez prób. */
        public List<String> good(String pkg) {
            List<String> l = new ArrayList<>();
            for (String c : ORDER) if (all.containsKey(pkg + "|" + c) && all.get(pkg + "|" + c).verdict.equals(GOOD)) l.add(c);
            return l;
        }

        /** Co teraz wypróbować, null = nic. Każde najwyżej raz na noc i raz na 14 dni, a to, które przerwało granie, nigdy. */
        public String next(String pkg, String version, long now, Collection<String> allowed) {
            int tonight = 0;
            for (long t : starts) if (Math.abs(now - t) < NIGHT) tonight++;
            if (tonight >= ORDER.size()) return null;
            for (String c : ORDER) {
                Result r = all.get(pkg + "|" + c);
                if (allowed.contains(c) && (r == null || r.verdict.equals(CUT) && Math.abs(now - r.t) >= NIGHT
                        || !r.verdict.equals(CUT) && !r.verdict.equals(GOOD) && !r.verdict.equals(BROKE) && (now - r.t >= AGAIN || !r.version.equals(version)))) return c;
            }
            return null;
        }

        /** Zapis przed zmianą: gdyby apka zginęła, próba i tak liczy się do tej nocy. */
        public Result begin(String pkg, String version, String cure, long now, Load before) {
            Result r = new Result();
            r.pkg = pkg; r.version = version; r.cure = cure; r.verdict = CUT; r.t = now;
            r.cpu0 = before.cpu(); r.work0 = before.work(); r.watt0 = before.watts();
            r.cpu1 = r.work1 = r.watt1 = Double.NaN;
            all.put(pkg + "|" + cure, r);
            starts.removeIf(t -> Math.abs(now - t) >= NIGHT);
            starts.add(now);
            return r;
        }

        public boolean finish(Result r, Load after) {
            r.cpu1 = after.cpu(); r.work1 = after.work(); r.watt1 = after.watts();
            r.verdict = r.drop() >= GAIN ? GOOD : NONE;
            return r.verdict.equals(GOOD);
        }

        /** Granie stanęło: tego lekarstwa już nie będzie, a tej nocy nie próbujemy niczego więcej. */
        public void broke(String pkg, String version, String cure, long now, int back) {
            Result r = all.get(pkg + "|" + cure);
            if (r == null) return;
            r.verdict = BROKE; r.t = now; r.back = back;
            while (starts.size() < ORDER.size()) starts.add(now);
            for (int i = 0; i < starts.size(); i++) starts.set(i, now);
        }

        /** Sprawdzone lekarstwa mierzymy każdej nocy. Gdy trzy noce z rzędu nic nie dały, przestają być używane. */
        public void confirm(String pkg, Load before, Load after) {
            uses++;
            boolean ok = after.cpu() < HEAVY || Cure.drop(before.cpu(), before.work(), after.cpu(), after.work()) >= GAIN;
            int n = ok ? 0 : miss.getOrDefault(pkg, 0) + 1;
            miss.put(pkg, n);
            if (n < MISSES) return;
            miss.remove(pkg);
            for (String c : good(pkg)) all.get(pkg + "|" + c).verdict = FADED;
        }

        /** Wszystko sprawdzone i nic nie zostało. */
        public boolean useless(String pkg) {
            int n = 0;
            for (Result r : all.values()) if (r.pkg.equals(pkg) && !r.verdict.equals(CUT)) n++;
            return n >= 2 && good(pkg).isEmpty();
        }

        /** Krótkie przerwy (ktoś zapalił ekran) to nadal ta sama noc. */
        public void listen(String pkg, long now, double min, double cpu, double before, String cures) {
            Night n = night;
            if (!n.pkg.equals(pkg) || now - n.to > 4 * HOUR || now < n.to) { night = n = new Night(); n.pkg = pkg; n.from = now; n.before = before; }
            n.to = now; n.min += min; n.cpuMin += cpu * min;
            if (!cures.isEmpty()) n.cures = cures;
        }
    }

    /** Czy przypomnieć o samym dźwięku w TikToku: przy zgaszonym ekranie pracował ciężko albo nic mu nie pomogło. */
    public static boolean tip(List<Detective.Row> rows, long now, String pkg, Memory m) {
        int heavy = 0;
        for (Detective.Row r : rows) if (!r.screen && now - r.t < 48 * HOUR && r.cpu.getOrDefault(pkg, 0.0) >= 60) heavy++;
        return heavy >= 2 || m.useless(pkg);
    }

    /** Czy przycisk play trafi do tej apki i czy ona mówi, że go obsługuje. Tylko wtedy umiemy przywrócić dźwięk. */
    public static boolean answers(String media, String pkg) {
        java.util.regex.Matcher b = java.util.regex.Pattern.compile("Media button session is ([\\w.]+)/").matcher(media);
        if (!b.find() || !b.group(1).equals(pkg)) return false;
        String who = null;
        for (String l : media.split("\n")) {
            java.util.regex.Matcher p = java.util.regex.Pattern.compile("^\\s*package=([\\w.]+)").matcher(l), a = java.util.regex.Pattern.compile("PlaybackState .*\\bactions=(\\d+)").matcher(l);
            if (p.find()) who = p.group(1);
            if (pkg.equals(who) && a.find() && (Long.parseLong(a.group(1)) & (4 | 512)) != 0) return true; // PLAY albo PLAY_PAUSE
        }
        return false;
    }

    /** Czy użytkownik sam zatrzymał granie: przycisk pauzy z „logcat -v epoch” od podanej chwili (sekundy). */
    public static boolean paused(String log, double since) {
        for (String l : log.split("\n")) {
            if (!l.matches(".*Sending KeyEvent.*KEYCODE_(MEDIA_PAUSE|MEDIA_STOP|MEDIA_PLAY_PAUSE|HEADSETHOOK)\\b.*")) continue;
            try { if (Double.parseDouble(l.trim().split("\\s+")[0]) >= since) return true; } catch (NumberFormatException ignored) { }
        }
        return false;
    }

    private static String pair(String what, double a, double b, String unit) {
        return a > 0 && b >= 0 ? what + String.format(new Locale("pl"), "%.1f → %.1f", a, b) + unit : "";
    }
    private static String n(double d) { return Double.isNaN(d) ? "" : String.format(Locale.ROOT, "%.2f", d); }
    private static double d(String s) { return s.isEmpty() ? Double.NaN : Double.parseDouble(s); }
}
