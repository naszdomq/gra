package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Klatki gry i odpowiedź, dlaczego ich ubyło. */
public final class Fps {
    private Fps() { }

    private static final Pattern NAME = Pattern.compile("(?m)^layerName = (.*)$"), FRAMES = Pattern.compile("(?m)^totalFrames = (\\d+)$");

    /** Najwięcej klatek wśród warstw apki, -1 = nie ma jej na liście. */
    public static int frames(String dump, String pkg) {
        int best = -1;
        Matcher n = NAME.matcher(dump), f = FRAMES.matcher(dump);
        while (n.find()) if (n.group(1).contains(pkg + "/") && f.find(n.end())) best = Math.max(best, Integer.parseInt(f.group(1)));
        return best;
    }

    /** Jedna minuta gry. cap: ile % pełnej szybkości procesora dopuszcza telefon. */
    public static final class Min {
        public double fps, temp;
        public int cap, status;
        public Min(double fps, double temp, int cap, int status) { this.fps = fps; this.temp = temp; this.cap = cap; this.status = status; }
        public String line() { return Math.round(fps) + ";" + Math.round(temp * 10) / 10.0 + ";" + cap + ";" + status; }
    }

    public static List<Min> parse(String s) {
        List<Min> l = new ArrayList<>();
        for (String x : s.split("\n")) try {
            String[] p = x.split(";");
            l.add(new Min(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])));
        } catch (RuntimeException ignored) { }
        return l;
    }

    /** Zdania dla użytkownika. Pierwsza minuta to wczytywanie, więc jej nie liczymy. */
    public static List<String> verdict(List<Min> all) {
        List<String> o = new ArrayList<>();
        if (all.size() < 4) { o.add("Za krótko. Zagraj co najmniej 5 minut."); return o; }
        List<Min> l = all.subList(1, all.size());
        double top = 0, sum = 0;
        for (Min m : l) { top = Math.max(top, m.fps); sum += m.fps; }
        Min low = l.get(0);
        for (Min m : l) if (m.fps < low.fps) low = m;
        o.add("Klatki na sekundę: średnio " + Math.round(sum / l.size()) + ", najwyżej " + Math.round(top) + ", najgorsza minuta " + Math.round(low.fps) + ".");
        if (low.fps >= top * 0.7) { o.add("Gra szła równo."); return o; }
        String at = " Bateria miała wtedy " + Math.round(low.temp) + "°.";
        if (low.status >= 2 || low.cap > 0 && low.cap < 75) o.add("Spadek zrobił telefon: był gorący i sam zwolnił"
                + (low.cap > 0 && low.cap < 100 ? ", procesor do " + low.cap + "% szybkości" : "") + "." + at);
        else o.add("Telefon nie zwalniał procesora, więc spadek nie wziął się z jego temperatury. To mogło być menu gry, wczytywanie, limit klatek albo tryb oszczędny." + at);
        return o;
    }
}
