package pl.maciek.sluchacz;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Co wiemy o twórcy i jego live'ie. */
final class Info {
    String user = "", nick = "", title = "", cover = "", avatar = "", room = "";
    long viewers, since;
    final long checked = System.nanoTime();
    boolean live, error, secret;
    /** Nadaje, ale TikTok nie oddał strumienia: 18+, prywatny albo tylko dla wybranych. */
    boolean locked;
    /** Adresy dźwięku od najlepszego i lekkiego obrazu do podglądu. Tylko w pamięci. */
    List<String> audio = new ArrayList<>(), video = new ArrayList<>();

    long age() { return (System.nanoTime() - checked) / 1_000_000; }
    String name() { return nick.isEmpty() ? "@" + user : nick; }
    String art() { return cover.isEmpty() ? avatar : cover; }

    static String plural(long n, String one, String few, String many) {
        if (n == 1) return one;
        long d = n % 10, h = n % 100;
        return d >= 2 && d <= 4 && (h < 12 || h > 14) ? few : many;
    }
    static String count(long n) {
        if (n >= 1_000_000) return String.format(Locale.ROOT, "%.1f mln", n / 1e6).replace('.', ',') + " widzów";
        if (n >= 10_000) return n / 1000 + " tys. widzów";
        return n + " " + plural(n, "widz", "widzów", "widzów");
    }
    String people() { return viewers > 0 ? count(viewers) : ""; }
    String time() {
        long min = (System.currentTimeMillis() / 1000 - since) / 60;
        if (since <= 0 || min < 0 || min > 60 * 24 * 60) return "";
        if (min < 1) return "od przed chwilą";
        if (min < 60) return "od " + min + " " + plural(min, "minuty", "minut", "minut");
        if (min < 48 * 60) return "od " + min / 60 + " " + plural(min / 60, "godziny", "godzin", "godzin");
        return "od " + min / 1440 + " dni";
    }
    String meta() {
        if (error) return "Nie udało się sprawdzić";
        if (!live) return "Teraz nie nadaje";
        if (locked) return "Live z ograniczeniem (18+ lub prywatny)";
        String p = people(), t = time().replace("od przed chwilą", "od chwili");
        return p + (p.isEmpty() || t.isEmpty() ? "" : " · ") + t;
    }
}
