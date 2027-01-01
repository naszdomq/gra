package pl.maciek.chlodnik;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.PowerManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import pl.maciek.chlodnik.core.Pulse;
import pl.maciek.chlodnik.core.Silent;

/** Pulsowanie: przy zgaszonym ekranie grająca apka śpi po ułamku sekundy, a dźwięk leci z zapasu. */
final class Beat extends Unit {
    private static final AtomicInteger TURN = new AtomicInteger();
    private static volatile boolean working;

    Beat() { super("puls", "Pulsowanie", "Próba. Gdy słuchasz TikToka ze zgaszonym ekranem albo pod lokalnym AI, usypiam go wiele razy na sekundę, a dźwięk ma grać dalej. Android może czasem zamknąć przez to TikToka. Wtedy daję mu spokój na 7 dni.", false, true); }

    @Override boolean restore(Context c) {
        TURN.incrementAndGet();
        halt(c);
        return true;
    }

    private static void halt(Context c) {
        if (!working) return;
        working = false;
        try { Link.call(c, 5000, "puls", "stop"); } catch (Exception ignored) { } // bez odnowienia skończy się samo
    }

    @Override void screen(Context c, boolean on) throws Exception {
        int turn = TURN.incrementAndGet();
        if (on) { halt(c); return; }
        long wait = p(c).getInt("puls_czekaj", 45) * 1000L;
        Thread.sleep(wait);
        while (turn == TURN.get() && on(c) && !c.getSystemService(PowerManager.class).isInteractive()) {
            if (Link.ready || Link.ping(c)) for (String pkg : Silent.playing(Link.call(c, 8000, "raport", "dzwiek")))
                if (Feeds.feed(c, pkg) && !banned(c, pkg) && guard(c, pkg, () -> live(c, turn) && on(c))) return;
            Thread.sleep(Math.max(5000, wait));
        }
    }

    private static boolean live(Context c, int turn) { return turn == TURN.get() && !c.getSystemService(PowerManager.class).isInteractive(); }

    private static boolean banned(Context c, String pkg) {
        long d = System.currentTimeMillis() - p(c).getLong("puls_nie_" + pkg, 0);
        return d >= 0 && d < 7 * 24 * 3600_000L;
    }

    private static Pulse track(Context c, int uid) throws Exception { return Pulse.parse(Link.call(c, 8000, "puls", "slad", "" + uid), uid); }

    private interface Live { boolean yes(); }

    /** Ekran włączony, na nim lokalne AI, a pod spodem gra np. TikTok, którego nie widać. Gdy wróci na ekran, moduł sam natychmiast przestaje. */
    static void under(Context c) throws Exception {
        PowerManager pm = c.getSystemService(PowerManager.class);
        int[] miss = new int[1]; // pod obciążeniem odczyt ekranu czasem się nie udaje
        for (String pkg : Silent.playing(Link.call(c, 8000, "raport", "dzwiek")))
            if (Feeds.feed(c, pkg) && !banned(c, pkg) && Feeds.work(c, pkg).adj < 1001)
                ((Beat) Units.get("puls")).guard(c, pkg, () -> pm.isInteractive() && !RecordService.running && Units.get("ai").on(c) && Units.get("puls").on(c) && ai(c, miss));
    }

    private static boolean ai(Context c, int[] miss) {
        String f = Usage.foreground(c);
        if (f == null) return ++miss[0] <= 6;
        if (Ai.app(c, f)) { miss[0] = 0; return true; }
        return false;
    }

    /** Cały czas pilnuje jednej apki. true = na tę noc koniec. */
    private boolean guard(Context c, String pkg, Live live) throws Exception {
        int uid;
        try { uid = c.getPackageManager().getApplicationInfo(pkg, 0).uid; } catch (PackageManager.NameNotFoundException e) { return false; }
        double before = Feeds.work(c, pkg).cpu;
        if (before < p(c).getInt("puls_od", 60) || !live.yes()) return false;
        Pulse a = track(c, uid);
        if (a == null) return false;
        int ms = Pulse.sleep(a.buffer);
        if (ms == 0) { save(c, pkg, before, before, 0, a, 0, "za mały zapas dźwięku, nie ruszam", true); return false; }
        long t0 = System.currentTimeMillis(), gaps = a.gaps;
        double after = Double.NaN;
        String end = "koniec słuchania";
        boolean ban = false;
        working = true;
        try {
            boolean tried = false;
            while (live.yes()) {
                Link.call(c, 5000, "puls", "start", "" + a.pid, pkg, "" + ms);
                Thread.sleep(Double.isNaN(after) ? 5000 : 15_000);
                if (!live.yes()) break;
                String state = Link.call(c, 5000, "puls", "stan");
                if (state.contains("na ekranie")) { end = "wróciła na ekran"; break; }
                if (state.contains("zniknela")) {
                    String why = Link.call(c, 8000, "puls", "powod", pkg).trim();
                    ban = !why.startsWith("LOW"); // brak pamięci to nie wina pulsowania
                    end = "telefon zamknął apkę (" + why + ")";
                    break;
                }
                Pulse b = track(c, uid);
                if (b == null || b.pid != a.pid) break;
                if (b.gaps - gaps > 2 || b.gaps < gaps) {
                    if (tried || ms / 2 < 60) { end = "dźwięk przerywał"; ban = true; break; }
                    tried = true;
                    ms /= 2;
                    gaps = b.gaps;
                    continue;
                }
                gaps = b.gaps;
                if (Double.isNaN(after)) {
                    after = Feeds.work(c, pkg).cpu;
                    if (after > before * 0.75) { end = "nie pomogło"; ban = true; break; }
                }
            }
        } finally {
            halt(c);
            save(c, pkg, before, after, ms, a, Math.round((System.currentTimeMillis() - t0) / 60_000.0), end, ban);
        }
        return ban;
    }

    private static void save(Context c, String pkg, double was, double now, int ms, Pulse a, long min, String end, boolean ban) {
        List<String> l = new ArrayList<>(Arrays.asList(p(c).getString("puls_log", "").split("\n")));
        l.removeIf(String::isEmpty);
        l.add(new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date()) + " " + Engine.label(c, pkg) + ": " + Math.round(was) + "% → " + (Double.isNaN(now) ? "?" : Math.round(now) + "%") + ", sen " + ms + " ms, zapas dźwięku " + a.buffer + " ms, " + min + " min, " + end);
        while (l.size() > 8) l.remove(0);
        p(c).edit().putString("puls_log", String.join("\n", l)).commit();
        if (ban) p(c).edit().putLong("puls_nie_" + pkg, System.currentTimeMillis()).commit();
        Engine.log(c, "Pulsowanie, " + l.get(l.size() - 1).replaceFirst("^\\S+ \\S+ ", ""));
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>(Arrays.asList(p(c).getString("puls_log", "").split("\n")));
        l.removeIf(String::isEmpty);
        java.util.Collections.reverse(l);
        return l;
    }
}
