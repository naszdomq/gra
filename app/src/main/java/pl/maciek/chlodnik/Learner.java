package pl.maciek.chlodnik;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import pl.maciek.chlodnik.core.Night;
import pl.maciek.chlodnik.core.Silent;

/** Samouk baterii: gdy telefon leży, na zmianę włącza i wyłącza sztuczki, mierzy ubytek i zostawia tylko te, które oszczędzają. */
final class Learner extends Unit {
    private static final String[] NAME = {"", "Szybszy głęboki sen", "Internet w paczkach"};
    /** Apki, którym opóźnienie o 5 minut nie szkodzi. Nigdy komunikatory, banki, zegarek ani usługi Google. */
    private static final String[] LATE = {"com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.facebook.katana", "com.instagram.android", "de.bmw.connected.mobile20.row"};
    private static final AtomicLong TURN = new AtomicLong();

    /** Trwające okno; mix = -1, gdy żadnego nie ma. Pola pod blokadą klasy. */
    private static int mix = -1;
    private static long since, awake, offAt, steps;
    private static double charge;
    private static volatile boolean breathing;

    Learner() { super("samouk", "Samouk baterii", "Gdy telefon leży, sam testuje sztuczki na baterię, raz z nimi, raz bez. Zostawia tylko te, które u Ciebie oszczędzają. TikTok, Facebook, Instagram i BMW mogą wtedy dać znać do 5 minut później.", false, true); }

    private static int sec(Context c, String key, int normal) { return p(c).getInt(key, normal); }

    @Override boolean restore(Context c) {
        synchronized (Learner.class) { mix = -1; offAt = 0; }
        return open(c);
    }

    /** Zdejmuje blokadę internetu. */
    private static boolean open(Context c) {
        long turn = TURN.getAndUpdate(x -> x + 1);
        if (!breathing) return true;
        try { if (Link.call(c, 8000, "noc", "koniec", "" + turn).trim().equals("ok")) { breathing = false; return true; } } catch (Exception ignored) { }
        if (Link.ping(c)) return false;
        breathing = false; // modułu już nie ma, a jego strażnik cofa blokadę sam
        return true;
    }

    @Override void screen(Context c, boolean on) throws Exception {
        if (!on) return;
        boolean ok = open(c); // najpierw internet, potem liczenie
        for (int i = 0; !ok && i < 3; i++) { Thread.sleep(1000); ok = open(c); }
        close(c);
        synchronized (Learner.class) { offAt = 0; }
    }

    private static final Pattern MAH = Pattern.compile("Charge counter: (\\d+)");

    /** Ładunek w mAh; NaN, gdy telefon się ładuje albo nie podaje. */
    private static double charge(String s) {
        Matcher m = MAH.matcher(s);
        return s.contains("powered: true") || !m.find() || m.group(1).equals("0") ? Double.NaN : Double.parseDouble(m.group(1)) / 1000;
    }

    private static void close(Context c) throws Exception {
        synchronized (Learner.class) {
            if (mix < 0) return;
            int m = mix;
            mix = -1;
            double h = (SystemClock.elapsedRealtime() - since) / 3600_000.0, up = (SystemClock.uptimeMillis() - awake) / 3600_000.0;
            if (h * 3600 < sec(c, "samouk_okno", 1800) * 0.65) return;
            double used = charge - charge(Link.call(c, 8000, "noc", "stan"));
            if (Double.isNaN(used) || used < 0) return; // w trakcie było ładowanie
            List<Night.Win> l = Night.parse(p(c).getString("samouk_okna", ""));
            int[] was = {0, Night.verdict(l, 1).state, Night.verdict(l, 2).state};
            l.add(new Night.Win(m, h, used, Math.min(1, up / h)));
            p(c).edit().putString("samouk_okna", Night.text(l)).putInt("samouk_ile", p(c).getInt("samouk_ile", 0) + 1).commit();
            for (int bit = 1; bit <= 2; bit++) {
                Night.Verdict v = Night.verdict(l, bit);
                if (v.state != was[bit] && v.state > 0) Engine.log(c, "Samouk baterii, " + NAME[bit] + ": " + word(v));
            }
        }
    }

    @Override void look(Context c, boolean screen, long now) throws Exception {
        if (screen || RecordService.running || Cool.active(c) || !Link.ready) { if (mix >= 0) { open(c); synchronized (Learner.class) { mix = -1; } } return; }
        if (offAt == 0) { offAt = now; return; }
        if (now - offAt < sec(c, "samouk_czekaj", 180) * 1000L) return;
        Set<String> playing = Silent.playing(Link.call(c, 8000, "raport", "dzwiek"));
        if (!playing.isEmpty()) { open(c); synchronized (Learner.class) { mix = -1; } return; } // przy muzyce telefon i tak nie śpi
        if (mix >= 0 && now - since >= sec(c, "samouk_okno", 1800) * 1000L) { open(c); close(c); }
        if (mix < 0) begin(c, now);
        if (mix > 0 && (mix & Night.STEPS) != 0 && now - steps >= 10 * 60_000L) {
            steps = now;
            Link.call(c, 9000, "noc", "schodki");
        }
    }

    private void begin(Context c, long now) throws Exception {
        double q = charge(Link.call(c, 8000, "noc", "stan"));
        if (Double.isNaN(q)) return;
        List<String> late = late(c);
        int m = Night.next(Night.parse(p(c).getString("samouk_okna", "")), late.isEmpty() ? Night.STEPS : Night.STEPS | Night.BREATH, p(c).getInt("samouk_ile", 0) * 7 + 3);
        synchronized (Learner.class) {
            if (c.getSystemService(PowerManager.class).isInteractive()) return;
            mix = m; since = now; awake = SystemClock.uptimeMillis(); charge = q; steps = -3600_000L;
        }
        if ((m & Night.BREATH) != 0) {
            long turn = TURN.updateAndGet(x -> Math.max(x + 1, SystemClock.elapsedRealtime())); // rośnie także po ponownym starcie apki
            breathing = true;
            Link.POOL.execute(() -> breathe(c, late, turn));
        }
    }

    private static List<String> late(Context c) {
        List<String> l = new ArrayList<>();
        for (String x : (String.join(",", LATE) + "," + p(c).getString("wyjscie_tez", "")).split(",")) try {
            if (!x.isEmpty() && c.getPackageManager().getApplicationInfo(x, 0).enabled) l.add(x);
        } catch (PackageManager.NameNotFoundException ignored) { }
        return l;
    }

    private static boolean live(Context c, long turn) { return turn == TURN.get() && !c.getSystemService(PowerManager.class).isInteractive(); }

    /** 5 minut ciszy, 15 sekund na wszystko naraz. Ten zegar stoi, gdy telefon śpi, więc sam go nie budzi. */
    private static void breathe(Context c, List<String> late, long turn) {
        try {
            List<String> cmd = new ArrayList<>(List.of("noc", "zamknij", "" + turn));
            cmd.addAll(late);
            while (live(c, turn)) {
                if (!Link.call(c, 8000, cmd.toArray(new String[0])).trim().equals("ok")) { if (turn == TURN.get()) synchronized (Learner.class) { mix = -1; } break; }
                if (!live(c, turn)) break;
                rest(c, turn, sec(c, "samouk_cisza", 300));
                if (!live(c, turn)) break;
                Link.call(c, 8000, "noc", "otworz");
                rest(c, turn, sec(c, "samouk_otwarte", 15));
            }
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "samouk: " + e);
        }
        if (turn == TURN.get()) open(c);
    }

    private static void rest(Context c, long turn, int s) throws InterruptedException {
        for (long end = SystemClock.uptimeMillis() + s * 1000L; turn == TURN.get() && SystemClock.uptimeMillis() < end; ) Thread.sleep(Math.max(1, Math.min(5000, end - SystemClock.uptimeMillis())));
    }

    private static String word(Night.Verdict v) {
        String d = Double.isNaN(v.diff) ? "" : String.format(new Locale("pl"), "%.0f mAh na godzinę", Math.abs(v.diff));
        return v.state == 1 ? "oszczędza " + d + ", zostaje" : v.state == 2 ? "bez różnicy, wyłączony" : v.state == 3 ? "zużywa " + d + " więcej, wyłączony"
                : "sprawdzam, próby " + v.with + " z, " + v.without + " bez";
    }

    /** Wynik dla użytkownika. */
    static List<String> result(Context c) {
        List<Night.Win> l = Night.parse(p(c).getString("samouk_okna", ""));
        List<String> o = new ArrayList<>();
        if (l.isEmpty()) return o;
        for (int bit = 1; bit <= 2; bit++) o.add(NAME[bit] + ": " + word(Night.verdict(l, bit)));
        return o;
    }

    @Override List<String> report(Context c) {
        List<String> o = result(c);
        List<Night.Win> l = Night.parse(p(c).getString("samouk_okna", ""));
        for (int m = 0; m <= 3; m++) {
            double h = 0, q = 0, up = 0; int n = 0;
            for (Night.Win w : l) if (w.mix == m) { h += w.h; q += w.mah; up += w.awake * w.h; n++; }
            if (n > 0) o.add(String.format(new Locale("pl"), "%s: %d prób, %.1f h, %.0f mAh/h, telefon czuwał %.0f%% czasu", new String[]{"bez sztuczek", "szybszy sen", "paczki", "obie"}[m], n, h, q / h, 100 * up / h));
        }
        return o;
    }
}
