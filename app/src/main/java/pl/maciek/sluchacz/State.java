package pl.maciek.sluchacz;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Wspólny stan: okno aplikacji i odtwarzacz działają w jednym procesie. */
final class State {
    static volatile String status = "", user = "", skip = "", own = "";
    static volatile Info info, ready;
    static volatile boolean active, playing, paused, sawVideo, bad;
    /** Dźwięk już choć raz popłynął, więc przerwy przeczekujemy zamiast się poddawać. */
    static volatile boolean heard;
    static volatile long sleepAt, startedAt, saidAt;
    static volatile int sleepMin;
    static volatile boolean relogin, held, echo;
    static volatile List<String> favs = Collections.emptyList();
    static long minute = 60_000; // skracane w testach
    static final AtomicLong bytes = new AtomicLong();
    /** Numer bieżącego odtwarzania; stare połączenia po nim poznają, że mają zamilknąć. */
    static final AtomicInteger gen = new AtomicInteger();
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    static void say(String s, boolean isError) { status = s; bad = isError; saidAt = System.nanoTime() / 1_000_000; }
    static synchronized void log(String s) {
        // w raporcie zostaje tylko nazwa serwera: żadnych ścieżek, podpisów ani numerów IP
        s = s.replaceAll("(?i)(https?://[^/\\s?]+)\\S*", "$1/…").replaceAll("(?i)https?%3a\\S+", "…").replaceAll(" from /\\S+.*", "");
        if (echo) System.out.println("SLUCHACZ " + s);
        LOG.add(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " " + s);
        while (LOG.size() > 200) LOG.poll();
    }
    static synchronized String report() { return String.join("\n", LOG); }
    private State() {}
}
