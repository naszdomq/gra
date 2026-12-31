package pl.maciek.chlodnik.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pulsowanie: apka śpi krócej, niż wystarcza jej zapas dźwięku. Tu są same rachunki. */
public final class Pulse {
    /** Odtwarzana ścieżka: kto gra, ile ma zapasu w ms i ile było dziur w dźwięku. */
    public int pid, buffer;
    public long gaps;

    private static final Pattern WHO = Pattern.compile("\\byes\\s+(\\d+)\\s*/\\s*(\\d+)\\s"), RATE = Pattern.compile("\\s(8000|11025|16000|22050|24000|32000|44100|48000|88200|96000|176400|192000)\\s"),
            TAIL = Pattern.compile("\\s[0-9A-F]{8}\\s+(\\d+)\\S?\\s+(\\d+)\\s+[A-Za-z?]\\s+(\\d+)");

    /** Z "dumpsys media.audio_flinger"; null = apka teraz nie gra albo gra drogą, której nie widać. Przy kilku ścieżkach liczy się najmniejszy zapas. */
    public static Pulse parse(String dump, int uid) {
        Pulse best = null;
        long gaps = 0;
        for (String l : dump.split("\n")) {
            Matcher w = WHO.matcher(l), r = RATE.matcher(l), t = TAIL.matcher(l);
            if (!w.find() || Integer.parseInt(w.group(2)) != uid || !r.find()) continue;
            Pulse p = null;
            while (t.find()) {
                p = new Pulse();
                p.pid = Integer.parseInt(w.group(1));
                p.buffer = (int) (Long.parseLong(t.group(1)) * 1000 / Integer.parseInt(r.group(1)));
                p.gaps = Long.parseLong(t.group(3));
            }
            if (p == null) continue;
            gaps += p.gaps;
            if (best == null || p.buffer < best.buffer) best = p;
        }
        if (best != null) best.gaps = gaps;
        return best;
    }

    /** Ile ms wolno spać: jedna trzecia zapasu, najwyżej 250. 0 = za mały zapas, nie ruszać. */
    public static int sleep(int buffer) {
        int ms = Math.min(250, buffer / 3);
        return ms < 60 ? 0 : ms;
    }
}
