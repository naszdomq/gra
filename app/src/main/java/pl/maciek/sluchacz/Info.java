package pl.maciek.sluchacz;

/** Co wiemy o twórcy i jego live'ie. */
final class Info {
    String user = "", nick = "", title = "", cover = "", avatar = "", video = "";
    long viewers, since, checked = System.currentTimeMillis();
    boolean live, error;

    static String count(long n) {
        if (n >= 1_000_000) return String.format(java.util.Locale.ROOT, "%.1f mln", n / 1e6).replace('.', ',');
        if (n >= 10_000) return n / 1000 + " tys.";
        return String.valueOf(n);
    }
    String meta() {
        if (error) return "Nie udało się sprawdzić";
        if (!live) return "Teraz nie nadaje";
        StringBuilder b = new StringBuilder("NA ŻYWO");
        if (viewers > 0) b.append(" · ").append(count(viewers)).append(" ogląda");
        long min = (System.currentTimeMillis() / 1000 - since) / 60;
        if (since > 0 && min >= 0 && min < 60 * 24 * 60)
            b.append(" · od ").append(min < 60 ? min + " min" : min < 48 * 60 ? min / 60 + " godz." : min / 1440 + " dni");
        return b.toString();
    }
}
