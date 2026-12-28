package pl.maciek.sluchacz;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Wspólny stan: okno aplikacji i odtwarzacz działają w jednym procesie. */
final class State {
    static volatile String status = "", user = "", skip = "";
    static volatile Info info;
    static volatile boolean active, playing, paused, sawVideo, bad;
    /** Dźwięk już choć raz popłynął, więc przerwy przeczekujemy zamiast się poddawać. */
    static volatile boolean heard;
    static volatile long sleepAt, startedAt;
    static volatile List<String> favs = Collections.emptyList();
    static long minute = 60_000; // skracane w testach
    static final AtomicLong bytes = new AtomicLong();
    /** Numer bieżącego odtwarzania; stare połączenia po nim poznają, że mają zamilknąć. */
    static final AtomicInteger gen = new AtomicInteger();
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    static void say(String s, boolean isError) { status = s; bad = isError; }
    static synchronized void log(String s) {
        // adresy bez parametrów, żeby w raporcie nie było żadnych tokenów
        s = s.replaceAll("(https?://[^\\s?]+)\\?\\S*", "$1?...");
        System.out.println("SLUCHACZ " + s);
        LOG.add(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " " + s);
        while (LOG.size() > 200) LOG.poll();
    }
    static synchronized String report() { return String.join("\n", LOG); }
    private State() {}
}
