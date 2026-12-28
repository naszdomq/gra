package pl.maciek.sluchacz;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/** Wspólny stan: okno aplikacji i odtwarzacz działają w jednym procesie. */
final class State {
    static volatile String status = "";
    static volatile String user = "";
    static volatile boolean active, playing, sawVideo;
    static final AtomicLong bytes = new AtomicLong();
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    static synchronized void log(String s) {
        // adresy bez parametrów, żeby w raporcie nie było żadnych tokenów
        s = s.replaceAll("(https?://[^\\s?]+)\\?\\S*", "$1?...");
        System.out.println("SLUCHACZ " + s);
        LOG.add(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " " + s);
        while (LOG.size() > 150) LOG.poll();
    }
    static synchronized String report() { return String.join("\n", LOG); }
    private State() {}
}
