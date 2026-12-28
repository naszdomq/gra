package pl.maciek.chlodnik.core;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ciche granie: apka w tle trzyma otwarty dźwięk, choć nic nie odtwarza, i telefon nie może przez nią zasnąć. */
public final class Silent {
    private static final Pattern UID = Pattern.compile("(?<![\\w.])\\d{5,8}(?![\\w.])");
    private static final long LONG = 3 * 60_000L, GAP = 15 * 60_000L;

    /** Uidy apek, dla których telefon trzyma teraz tor dźwięku: wiersze blokad AudioMix z „dumpsys power". */
    public static Set<Integer> uids(String power) {
        Set<Integer> out = new TreeSet<>();
        for (String l : (power == null ? "" : power).split("\n")) {
            int ws = l.indexOf("ws=");
            if (!l.trim().startsWith("PARTIAL_WAKE_LOCK") || !l.contains("'Audio") || l.contains("'AudioIn'") || ws < 0) continue;
            Matcher m = UID.matcher(l.substring(ws));
            while (m.find()) if (Integer.parseInt(m.group()) % 100000 >= 10000) out.add(Integer.parseInt(m.group()));
        }
        return out;
    }

    /** Pakiety, które naprawdę odtwarzają: sesje w stanie PLAYING albo buforowania z „dumpsys media_session". */
    public static Set<String> playing(String media) {
        Set<String> out = new HashSet<>();
        String pkg = null;
        for (String l : (media == null ? "" : media).split("\n")) {
            Matcher p = Pattern.compile("\\bpackage=([\\w.]+)").matcher(l), s = Pattern.compile("PlaybackState \\{state=(?:\\w+\\()?(\\d+)").matcher(l);
            if (p.find()) pkg = p.group(1);
            // 3 gra, 4 i 5 przewija, 6 buforuje, 8 łączy się
            if (pkg != null && s.find() && "34568".contains(s.group(1))) out.add(pkg);
        }
        return out;
    }

    private final Map<String, long[]> since = new HashMap<>(); // apka -> {początek, ostatnio, ile razy}

    /** Kolejne spostrzeżenie. Zwraca apki, które trzymają dźwięk bez przerwy od co najmniej 3 minut, z liczbą minut. */
    public Map<String, Long> step(long now, Set<String> quiet) {
        since.keySet().retainAll(quiet);
        Map<String, Long> out = new TreeMap<>();
        for (String p : quiet) {
            long[] x = since.get(p);
            if (x == null || now - x[1] > GAP || now < x[1]) since.put(p, x = new long[]{now, now, 0});
            x[1] = now;
            if (++x[2] >= 3 && now - x[0] >= LONG) out.put(p, (now - x[0]) / 60_000);
        }
        return out;
    }

    public void forget(String pkg) { since.remove(pkg); }
}
