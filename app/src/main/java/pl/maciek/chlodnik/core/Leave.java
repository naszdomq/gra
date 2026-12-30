package pl.maciek.chlodnik.core;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wyjście z apki: czy apka poza ekranem robi coś dla użytkownika, czy tylko grzeje telefon. */
public final class Leave {
    private Leave() { }

    /** Od tylu procent rdzenia uznajemy, że apka do przewijania naprawdę pracuje. */
    public static final double CPU = 8;
    /** Sekundy od zejścia z ekranu: zwykle i wtedy, gdy powrót jest prawdopodobny. */
    public static final int SOON = 120, LONG = 600;
    /** Od tego stopnia „am kill" zatrzymuje apkę; poniżej VISIBLE apka jest widoczna. */
    public static final int KILL = 500, VISIBLE = 200;
    private static final long H = 3600_000L;
    private static final int DATA = 1 | 0x800 | 0x1000 | 0x2000, MEDIA = 2, LIVE = 4 | 0x20 | 0x40 | 0x80;

    public static final class Facts {
        public double cpu, sent = Double.NaN;       // % rdzenia; wysłane kB na sekundę
        public int adj = 1001, services;            // najważniejszy proces; suma typów usług pierwszoplanowych
        public boolean service, sound, overlay, sleeping, link;
        /** Sekundy od zejścia z ekranu. NaN = od startu procesu nie była na ekranie, czyli wstała sama. */
        public double off = Double.NaN;
        public String type = "", client = "", start = "";
        public Set<Integer> uids = new TreeSet<>();
    }

    /** Odpowiedź modułu: wiersze procesów (pid, uid, stopień, %, nazwa) i sekcje zaczynające się od #. */
    public static Facts parse(String pkg, String s) {
        Facts f = new Facts();
        String at = "";
        boolean playing = false, lock = false, muted = false, session = false;
        long tx0 = -1;
        for (String l : s.split("\n")) {
            String t = l.trim();
            if (t.startsWith("#")) { at = t; continue; }
            Matcher m;
            switch (at) {
                case "":
                    String[] p = l.split("\t");
                    if (p.length < 5) break;
                    f.uids.add(Integer.parseInt(p[1]));
                    f.adj = Math.min(f.adj, Integer.parseInt(p[2]));
                    f.cpu += Double.parseDouble(p[3]);
                    break;
                case "#am":
                    if ((m = Pattern.compile("lastInvisibleTime=.*\\(-([^)]+)\\)").matcher(t)).find()) {
                        double sec = seconds(m.group(1));
                        if (!(f.off <= sec)) f.off = sec; // najpóźniej widoczny proces
                    }
                    f.overlay |= t.contains("hasOverlayUi=true");
                    if ((m = Pattern.compile("^(?:Proc|PERS) ?#.*\\(([\\w-]+)\\)$").matcher(t)).find()) {
                        if (f.type.isEmpty()) f.type = m.group(1);
                        f.sleeping |= m.group(1).equals("top-sleeping");
                    }
                    if ((m = Pattern.compile("<=Proc\\{\\d+:([\\w.]+)").matcher(t)).find() && !m.group(1).equals(pkg) && !m.group(1).equals("system")) f.client = m.group(1);
                    break;
                case "#uslugi":
                    if ((m = Pattern.compile("types=0x([0-9A-Fa-f]+)").matcher(t)).find()) { f.service = true; f.services |= (int) Long.parseLong(m.group(1), 16); }
                    break;
                case "#gra":
                    if (!(m = Pattern.compile("u/pid:(\\d+)/\\d+ state:started").matcher(t)).find() || !f.uids.contains(Integer.parseInt(m.group(1)))) break;
                    // Tylko gdy sama apka dała głośność zero, na pewno nic nie słychać.
                    if (t.matches(".*mutedState:\\S*clientVolume.*")) muted = true; else playing = true;
                    break;
                case "#tor":
                    for (int u : Silent.uids(t)) lock |= f.uids.contains(u);
                    break;
                case "#sesje":
                    session |= t.equals(pkg);
                    break;
                case "#siec0": tx0 = Math.max(tx0, sent(t, f.uids)); break;
                case "#siec1":
                    long tx1 = sent(t, f.uids);
                    if (tx0 >= 0 && tx1 >= tx0) f.sent = (tx1 - tx0) / 1024.0 / 3;
                    break;
                case "#przod": f.link = t.equals(pkg); break;
                case "#start": if (f.start.isEmpty()) f.start = t; break;
                default:
            }
        }
        f.sound = playing || session || lock && !muted;
        return f;
    }

    /** Wiersz liczników sieci: uid, odebrane bajty i pakiety, wysłane bajty i pakiety. */
    private static long sent(String l, Set<Integer> uids) {
        String[] p = l.split("\\s+");
        return p.length == 5 && l.matches("[\\d ]+") && uids.contains(Integer.parseInt(p[0])) ? Long.parseLong(p[3]) : -1;
    }

    /** Która apka otworzyła to, co jest teraz na ekranie, wg „dumpsys activity activities". */
    public static String opener(String s) {
        Matcher m = Pattern.compile("topResumedActivity=ActivityRecord\\{(\\w+)").matcher(s);
        if (!m.find()) return "";
        Matcher h = Pattern.compile("Hist +#\\d+: ActivityRecord\\{" + m.group(1)).matcher(s);
        if (!h.find()) return "";
        Matcher p = Pattern.compile("launchedFromPackage=([\\w.]+)").matcher(s);
        return p.find(h.end()) && !p.group(1).equals("null") ? p.group(1) : "";
    }

    /** "1h2m3s456ms" na sekundy. */
    static double seconds(String s) { return Dumps.seconds(s); }

    /** Co apka robi dla użytkownika; null = nic. feed: apka do przewijania, której wstrzymany odtwarzacz nie jest potrzebny. */
    public static String busy(Facts f, boolean feed) {
        // Przez minutę po wyjściu apka z usługą ma stopień 50, choć już jej nie widać.
        if (f.adj < VISIBLE && !f.sleeping && !f.type.startsWith("fg-service") || f.overlay) return "jest na ekranie albo w okienku";
        if (f.sound) return "gra";
        if ((f.services & LIVE) != 0) return "nagrywa albo rozmawia";
        if ((f.services & DATA) != 0 || f.sent >= 50) return "wysyła albo pobiera plik";
        if (f.service && !(feed && f.services == MEDIA)) return "ma włączoną usługę";
        return !feed && !f.client.isEmpty() ? "pracuje dla innej apki" : null;
    }

    /** Czy minęło dość czasu od zejścia z ekranu. back: użytkownik zwykle szybko do niej wraca. */
    public static boolean gone(Facts f, boolean back) {
        return Double.isNaN(f.off) ? !f.sleeping : f.off >= (back || f.link || f.sleeping || f.service ? LONG : SOON);
    }

    // --- dziennik zatrzymań: czas|apka|stopień|przed|po 5 s|po 60 s|stan po minucie|sama|minuty do powrotu użytkownika ---

    public static final class Stop {
        public long t;
        public String pkg, state = "";
        public int adj;
        public double before, after = -1, later = -1;
        /** Zatrzymana po tym, jak wstała sama. */
        public boolean self;
        public int user = -1;

        public String line() {
            return String.join("|", "" + t, pkg, "" + adj, "" + Math.round(before), "" + Math.round(after), "" + Math.round(later), state.replace('|', '/'), self ? "1" : "0", "" + user);
        }

        public static List<Stop> parse(String s) {
            List<Stop> l = new ArrayList<>();
            for (String x : s.split("\n")) try {
                String[] f = x.split("\\|", -1);
                Stop a = new Stop();
                a.t = Long.parseLong(f[0]); a.pkg = f[1]; a.adj = Integer.parseInt(f[2]);
                a.before = Double.parseDouble(f[3]); a.after = Double.parseDouble(f[4]); a.later = Double.parseDouble(f[5]);
                a.state = f[6]; a.self = f[7].equals("1"); a.user = Integer.parseInt(f[8]);
                l.add(a);
            } catch (RuntimeException ignored) { }
            return l;
        }
    }

    /** Ile razy w 6 godzin wstała sama i znów pracowała. */
    public static int returns(List<Stop> l, String pkg, long now) {
        int n = 0;
        for (Stop s : l) if (s.pkg.equals(pkg) && s.self && now - s.t < 6 * H) n++;
        return n;
    }

    /** Dwa razy w dwa dni użytkownik wrócił w ciągu 10 minut: takiej apce dajemy więcej czasu. */
    public static boolean quick(List<Stop> l, String pkg, long now) {
        int n = 0;
        for (Stop s : l) if (s.pkg.equals(pkg) && s.user >= 0 && s.user <= 10 && now - s.t < 48 * H) n++;
        return n >= 2;
    }

    /** Wiersze do raportu: jedna apka, jeden wiersz, najwięcej zatrzymań pierwsze. */
    public static List<String> summary(List<Stop> all, long now) {
        Map<String, List<Stop>> by = new LinkedHashMap<>();
        for (Stop s : all) if (now - s.t < 48 * H && s.after >= 0) by.computeIfAbsent(s.pkg, k -> new ArrayList<>()).add(s);
        List<List<Stop>> l = new ArrayList<>(by.values());
        l.sort((a, b) -> b.size() - a.size());
        List<String> out = new ArrayList<>();
        for (List<Stop> x : l) {
            double a = 0, b = 0, c = 0;
            int n = 0, self = 0, user = 0, bad = 0;
            for (Stop s : x) {
                a += s.before; b += s.after;
                if (s.later >= 0) { c += s.later; n++; }
                if (s.self) self++;
                if (s.user >= 0 && s.user <= 10) user++;
                if (s.after > s.before * 0.4) bad++;
            }
            Stop last = x.get(0);
            out.add((bad * 2 > x.size() ? "NIE ZADZIAŁAŁO: " : "") + last.pkg + " " + Math.round(a / x.size()) + "% → " + Math.round(b / x.size()) + "%" + (n > 0 ? ", po minucie " + Math.round(c / n) + "%" : "")
                    + " (" + x.size() + " raz(y), stopień " + last.adj + "). " + (self > 0 ? "Wstała sama i znów pracowała: " + self + ". " : "Sama nie wróciła do pracy. ")
                    + (user > 0 ? "Użytkownik wrócił do 10 min: " + user + ". " : "") + (last.state.isEmpty() ? "" : "Ostatnio po minucie: " + last.state + "."));
        }
        return out;
    }
}
