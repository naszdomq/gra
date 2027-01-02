package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Szuka przyczyny w zapisie z wielu godzin. Porównuje, co działo się w chwilach nagrzewania,
 * z tym, co działo się w spokojnym czasie. Dzięki temu nie oskarża apki tylko dlatego, że jest często używana.
 */
public final class Detective {
    public static final class Row {
        public long t;
        public double temp, watts = Double.NaN, mbMin;
        public boolean screen, charging, wireless, mobile;
        public int signal = -1, bright = -1;
        public String app = "";
        /** Rodzaj sieci (LTE, 5G, Wi-Fi), pusty = nieznany; poziom baterii w %, -1 = nieznany. */
        public String net = "";
        public int level = -1;
        /** Czujnik obudowy: rośnie dużo szybciej niż bateria. NaN = nieznany. */
        public double skin = Double.NaN;
        /** pkg lub nazwa procesu -> % rdzenia od poprzedniego wpisu */
        public Map<String, Double> cpu = new HashMap<>();

        public String line() {
            StringBuilder s = new StringBuilder();
            s.append(t / 1000).append(';').append(f(temp)).append(';').append(Double.isNaN(watts) ? "" : f(watts)).append(';').append(f(mbMin)).append(';')
             .append(screen ? 1 : 0).append(charging ? 1 : 0).append(wireless ? 1 : 0).append(mobile ? 1 : 0).append(';')
             .append(signal).append(';').append(bright).append(';').append(app).append(';');
            for (Map.Entry<String, Double> e : cpu.entrySet()) s.append(e.getKey().replaceAll("[;=,\n]", " ")).append('=').append(Math.round(e.getValue())).append(',');
            return s.append(';').append(net).append(';').append(level).append(';').append(Double.isNaN(skin) ? "" : f(skin)).toString();
        }

        public static Row parse(String l) {
            try {
                String[] p = l.split(";", -1);
                Row r = new Row();
                r.t = Long.parseLong(p[0]) * 1000;
                r.temp = Double.parseDouble(p[1]);
                r.watts = p[2].isEmpty() ? Double.NaN : Double.parseDouble(p[2]);
                r.mbMin = Double.parseDouble(p[3]);
                r.screen = p[4].charAt(0) == '1';
                r.charging = p[4].charAt(1) == '1';
                r.wireless = p[4].charAt(2) == '1';
                r.mobile = p[4].charAt(3) == '1';
                r.signal = Integer.parseInt(p[5]);
                r.bright = Integer.parseInt(p[6]);
                r.app = p[7];
                for (String x : p[8].split(",")) {
                    int i = x.lastIndexOf('=');
                    if (i > 0) r.cpu.put(x.substring(0, i), Double.parseDouble(x.substring(i + 1)));
                }
                if (p.length > 10) { // starsze wpisy kończą się na procesorze
                    r.net = p[9];
                    r.level = Integer.parseInt(p[10]);
                    if (p.length > 11 && !p[11].isEmpty()) r.skin = Double.parseDouble(p[11]);
                }
                return r;
            } catch (RuntimeException e) {
                return null; // ucięta linia po nagłym wyłączeniu
            }
        }

        private static String f(double d) { return String.format(Locale.ROOT, "%.2f", d); }
    }

    public static final class Suspect {
        public String title, why, advice, pkg;
        public int confidence;
        public Diagnoser.Fix fix = Diagnoser.Fix.NONE;
        double score;
        /** Jak bardzo jesteśmy tego pewni. */
        public String sure() { return confidence >= 3 ? "pewne" : confidence == 2 ? "prawdopodobne" : "nie wiem na pewno"; }
    }

    public static final class Report {
        public List<Suspect> suspects = new ArrayList<>();
        public double[] temps = new double[96];
        public int episodes;
        public double hours;
        public String status = "";
    }

    public interface Names { String label(String pkg); }

    /** Przedziały nagrzewania: wzrost o co najmniej 2,5° zakończony na 38,5° lub wyżej. */
    static List<int[]> episodes(List<Row> r) {
        List<int[]> out = new ArrayList<>();
        int lo = 0, hi = 0;
        for (int i = 1; i <= r.size(); i++) {
            boolean gap = i == r.size() || r.get(i).t - r.get(i - 1).t > 25 * 60_000L;
            if (!gap && r.get(i).temp > r.get(hi).temp) hi = i;
            if (gap || r.get(i).temp < r.get(hi).temp - 1.2) {
                if (r.get(hi).temp >= 38.5 && r.get(hi).temp - r.get(lo).temp >= 2.5 && r.get(hi).t > r.get(lo).t) out.add(new int[]{lo, hi});
                if (i == r.size()) break;
                lo = hi = i;
            } else if (r.get(i).temp < r.get(lo).temp || (hi == lo && r.get(i).temp <= r.get(lo).temp)) lo = hi = i;
        }
        return out;
    }

    private static final class Factor { double in, out; int hits; double rise; }

    /** Udział każdego czynnika w czasie wiersza (0-1). */
    private static Map<String, Double> factors(Row r, Row prev) {
        Map<String, Double> m = new HashMap<>();
        if (r.charging) m.put(r.wireless ? "#bezprz" : r.screen ? "#lad-ekran" : "#lad", 1.0);
        if (r.mobile && r.signal >= 0 && r.signal <= 1) m.put("#zasieg", 1.0);
        if (r.mbMin >= 8) m.put("#dane", 1.0);
        if (r.screen && r.bright >= 80) m.put("#jasno", 1.0);
        if (r.screen && !r.app.isEmpty()) m.put("a:" + r.app, 1.0);
        double cpu = 0;
        for (Map.Entry<String, Double> e : r.cpu.entrySet()) {
            cpu += e.getValue();
            // Pomiar obejmuje czas od poprzedniego wpisu, więc apka z ekranu przed chwilą też nie jest "w tle".
            boolean front = r.screen && (r.app.isEmpty() || e.getKey().equals(r.app))
                    || prev.screen && (prev.app.isEmpty() || e.getKey().equals(prev.app));
            boolean system = !e.getKey().contains(".");
            if (e.getValue() >= (system && r.screen ? 60 : 20) && !front) m.put("b:" + e.getKey(), 1.0);
        }
        if (!r.charging && !Double.isNaN(r.watts) && r.watts < 0.9 && cpu < 40) m.put("#otoczenie", 1.0);
        else if (!r.screen && !r.charging) m.put("#uspiony", 1.0);
        return m;
    }

    public static Report analyze(List<Row> rows, long now, Names names) {
        Report rep = new Report();
        java.util.Arrays.fill(rep.temps, Double.NaN);
        double ms = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            long q = (now - r.t) / 900_000L;
            if (q >= 0 && q < 96) { int k = 95 - (int) q; rep.temps[k] = Double.isNaN(rep.temps[k]) ? r.temp : Math.max(rep.temps[k], r.temp); }
            if (i > 0) ms += Math.min(25 * 60_000L, Math.max(0, r.t - rows.get(i - 1).t));
        }
        rep.hours = ms / 3600_000.0;
        List<int[]> eps = episodes(rows);
        rep.episodes = eps.size();
        String h = rep.hours < 1 ? "mniej niż godzinę" : Math.round(rep.hours) + " godz";
        rep.status = rows.isEmpty() ? "Czarna skrzynka jest jeszcze pusta."
                : "Zapis obejmuje " + h + ". Nagrzań: " + eps.size() + ".";
        if (eps.isEmpty()) return rep;

        Map<String, Factor> all = new HashMap<>();
        boolean[] inside = new boolean[rows.size()];
        double inTime = 0, outTime = 0;
        for (int[] e : eps) {
            Map<String, Double> share = new HashMap<>();
            double len = 0;
            for (int i = e[0] + 1; i <= e[1]; i++) {
                inside[i] = true;
                double d = dt(rows, i);
                len += d;
                for (String k : factors(rows.get(i), rows.get(i - 1)).keySet()) share.merge(k, d, Double::sum);
            }
            if (len <= 0) continue;
            inTime += len;
            double rise = rows.get(e[1]).temp - rows.get(e[0]).temp;
            for (Map.Entry<String, Double> s : share.entrySet()) {
                Factor f = all.computeIfAbsent(s.getKey(), x -> new Factor());
                f.in += s.getValue();
                if (s.getValue() / len >= 0.45) { f.hits++; f.rise += rise; }
            }
        }
        for (int i = 1; i < rows.size(); i++) if (!inside[i]) {
            double d = dt(rows, i);
            outTime += d;
            for (String k : factors(rows.get(i), rows.get(i - 1)).keySet()) if (all.containsKey(k)) all.get(k).out += d;
        }
        for (Map.Entry<String, Factor> x : all.entrySet()) {
            Factor f = x.getValue();
            if (f.hits == 0) continue;
            double pIn = f.in / inTime, pOut = outTime < 1 ? 0 : f.out / outTime;
            double lift = (pIn + 0.02) / (pOut + 0.02);
            if (lift < 1.3) continue; // w spokojnym czasie było tak samo często
            Suspect s = new Suspect();
            s.confidence = f.hits >= 4 && lift >= 2 && outTime >= 120 ? 3 : f.hits >= 2 && lift >= 1.5 && outTime >= 60 ? 2 : 1;
            s.score = s.confidence * 10 + f.hits / (double) eps.size() * Math.min(lift, 6) * f.rise / f.hits;
            describe(s, x.getKey(), names);
            s.why = "Przy " + f.hits + " z " + eps.size() + (eps.size() == 1 ? " nagrzania" : " nagrzań") + ", średnio +"
                    + String.format(Locale.ROOT, "%.1f", f.rise / f.hits).replace('.', ',') + "°. "
                    + (outTime < 60 ? "Mam jeszcze mało spokojnego czasu do porównania." : "Podczas nagrzewania " + pct(pIn) + " czasu, poza nim " + pct(pOut) + ".");
            rep.suspects.add(s);
        }
        rep.suspects.sort((a, b) -> Double.compare(b.score, a.score));
        if (rep.suspects.size() > 6) rep.suspects = new ArrayList<>(rep.suspects.subList(0, 6));
        if (rep.suspects.isEmpty()) rep.status += " Żaden czynnik się nie wyróżnia, zbieram dalej.";
        return rep;
    }

    private static double dt(List<Row> r, int i) { return Math.min(4, Math.max(0, (r.get(i).t - r.get(i - 1).t) / 60_000.0)); }

    private static String pct(double p) { return Math.round(Math.min(1, p) * 100) + "%"; }

    private static void describe(Suspect s, String k, Names n) {
        switch (k) {
            case "#bezprz": s.title = "Ładowanie bezprzewodowe"; s.advice = "Ładuj kablem i bez etui."; return;
            case "#lad-ekran": s.title = "Używanie telefonu podczas ładowania"; s.advice = "Najpierw naładuj, potem używaj. Do grania odłącz kabel."; return;
            case "#lad": s.title = "Samo ładowanie"; s.advice = "Sprawdź inny kabel i ładowarkę, zdejmij etui. Jeśli bez zmian, pokaż baterię w serwisie."; return;
            case "#zasieg": s.title = "Słaby zasięg"; s.advice = "W takich miejscach używaj Wi-Fi albo ustaw LTE zamiast 5G."; s.fix = Diagnoser.Fix.NETWORK; return;
            case "#dane": s.title = "Duże pobieranie lub wysyłanie"; s.advice = "Sprawdź kopię zdjęć, aktualizacje i wideo. Ustaw je tylko na Wi-Fi."; return;
            case "#jasno": s.title = "Bardzo jasny ekran"; s.advice = "Telefon sam rozjaśnia ekran na słońcu. Poszukaj cienia."; return;
            case "#otoczenie": s.title = "Ciepło z zewnątrz"; s.advice = "Telefon brał mało prądu, a mimo to się grzał. Zwykle to słońce, kieszeń, etui albo nawiew w aucie."; return;
            case "#uspiony": s.title = "Grzeje się ze zgaszonym ekranem"; s.advice = "Coś pracuje, gdy nie używasz telefonu. Z pełnym dostępem pokażę, która to apka."; return;
            default:
                String p = k.substring(2);
                boolean pkg = p.contains(".") && !p.contains("/") && !p.contains(" ");
                s.pkg = pkg ? p : null;
                String name = n.label(p);
                if (k.startsWith("a:")) {
                    s.title = "Używanie: " + name;
                    s.advice = "Grzeje, gdy jest na ekranie. Nie ładuj wtedy telefonu i sprawdź, czy apka nie ma aktualizacji.";
                } else {
                    s.title = name + " pracuje w tle";
                    s.advice = pkg ? "Zatrzymaj ją albo ogranicz w tle." : "To część systemu. Pomaga restart i aktualizacja telefonu.";
                    if (pkg) s.fix = Diagnoser.Fix.STOP;
                }
        }
    }

    /** Czy przy obecnym tempie bateria dojdzie do progu w ciągu podanych minut. */
    public static boolean willReach(List<Row> last, double limit, double minutes) {
        if (last.size() < 3) return false;
        Row b = last.get(last.size() - 1), a = null;
        for (Row r : last) if (b.t - r.t <= 10 * 60_000L && b.t - r.t >= 3 * 60_000L) { a = r; break; }
        if (a == null || b.temp < 36) return false;
        double slope = (b.temp - a.temp) / ((b.t - a.t) / 60_000.0);
        return slope > 0.15 && b.temp + slope * minutes >= limit;
    }
}
