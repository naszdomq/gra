package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import pl.maciek.chlodnik.core.Health;
import pl.maciek.chlodnik.core.Vendor;

/** Rzeczy właściwe temu telefonowi: rozszerzenie pamięci RAM, czujniki, usługi i tryb gry producenta. Tylko odczyt i podpowiedzi. */
final class Phone extends Unit {
    private static final long GAP = 20 * 3600_000L;
    /** Tyle % rdzenia na samo pakowanie pamięci to już kłopot. */
    private static final double MUCH = 5;
    private static final String TIKTOK = "com.zhiliaoapp.musically";
    private static final String GAME = "game_mode_status";
    private static int outside;
    private static long tried = -3600_000L;

    Phone() { super("telefon", "Ten telefon", "", true, false); }

    private static List<Vendor.Pack> packs(Context c) { return Vendor.packs(p(c).getString("telefon_pamiec", "")); }

    private static Vendor.Pack last(Context c) {
        List<Vendor.Pack> l = packs(c);
        return l.isEmpty() ? null : l.get(l.size() - 1);
    }

    private static Vendor.Memory memory(Context c) throws Exception { return Vendor.memory(call(c, 8000, "producent", "pamiec")); }

    @Override void look(Context c, boolean screen, long now) {
        if (screen) outside = "1".equals(game(c)) && !playing(c) ? outside + 1 : 0;
        if (!Link.ready || !screen || SystemClock.uptimeMillis() < 30 * 60_000L || now - tried < 3600_000L) return; // tuż po starcie system i tak porządkuje pamięć
        Vendor.Pack p = last(c);
        if (p != null && p.boot == Tweaks.boots(c) && System.currentTimeMillis() - p.t < GAP) return;
        tried = now;
        Link.POOL.execute(() -> {
            try { sample(c); } catch (Exception e) { android.util.Log.w("Chlodnik", "pamięć: " + e); }
        });
    }

    /** Raz na dobę i raz po każdym uruchomieniu telefonu, stąd wiadomo, co dało wyłączenie rozszerzenia. */
    private static void sample(Context c) throws Exception {
        Vendor.Memory m = memory(c);
        if (m.on == null || m.ticks < 0) return;
        Vendor.Pack p = new Vendor.Pack();
        p.t = System.currentTimeMillis();
        p.boot = Tweaks.boots(c);
        p.up = SystemClock.uptimeMillis() / 1000;
        p.ticks = m.ticks;
        List<Vendor.Pack> l = packs(c);
        p.on = m.on || Vendor.waitsForRestart(l, p.boot, m.on); // do restartu rozszerzenie działa dalej
        p.now = Health.thread(call(c, 9000, "raport", "watki"), "osense.compress");
        boolean known = Vendor.change(l) != null;
        l.add(p);
        List<String> s = new ArrayList<>();
        for (Vendor.Pack x : l.subList(Math.max(0, l.size() - 20), l.size())) s.add(x.line());
        p(c).edit().putString("telefon_pamiec", String.join("\n", s)).commit();
        Vendor.Pack[] d = Vendor.change(l);
        if (d != null && !known) Engine.log(c, "Po wyłączeniu rozszerzenia pamięci RAM jej pakowanie zajmuje " + pct(d[1]) + " rdzenia, a zajmowało " + pct(d[0]));
    }

    private static String pct(Vendor.Pack p) { return Health.n(p.average()) + "%"; }

    // --- tryb gry producenta ---

    private static String game(Context c) {
        try { return Settings.System.getString(c.getContentResolver(), GAME); } catch (SecurityException e) { return null; }
    }

    private static boolean playing(Context c) {
        String f = Usage.foreground(c);
        try {
            return f == null || c.getPackageManager().getApplicationInfo(f, 0).category == ApplicationInfo.CATEGORY_GAME;
        } catch (PackageManager.NameNotFoundException e) {
            return true;
        }
    }

    @Override List<Tip> tips(Context c) throws Exception {
        List<Tip> l = new ArrayList<>();
        if (outside >= 15 && "1".equals(game(c))) {
            Intent i = c.getPackageManager().getLaunchIntentForPackage("com.oplus.games");
            l.add(new Tip("telefon_gra", "Tryb gry działa poza grą", "Procesor pracuje wtedy szybciej i mocniej grzeje. Wyłącz ten tryb.", "Otwórz", i != null ? i : new Intent(Intent.ACTION_POWER_USAGE_SUMMARY), null));
        }
        long from = System.currentTimeMillis() - 48 * 3600_000L;
        int plugged = 0;
        for (pl.maciek.chlodnik.core.Detective.Row r : BlackBox.rows(c)) if (r.t > from && r.charging && r.screen && r.temp >= 37) plugged++;
        if (plugged >= 10) l.add(new Tip("telefon_kabel", "Telefon grzeje się na kablu", "Używasz go podczas ładowania. W ustawieniach ładowania włącz zasilanie z pominięciem baterii, jeśli telefon je pokazuje.", "Otwórz",
                new Intent(Intent.ACTION_POWER_USAGE_SUMMARY), null));
        int odd = pl.maciek.chlodnik.core.Outlook.faults(BlackBox.rows(c));
        if (odd >= 3) l.add(new Tip("telefon_usterka", "Telefon grzeje się, choć nic nie robi", "Zdarzyło się to " + odd + " razy w tygodniu. Jeśli nie leżał na słońcu ani w ciasnej kieszeni, to może być bateria lub inna część. Pokaż go w serwisie.", null, null, null));
        for (pl.maciek.chlodnik.core.Detective.Row r : BlackBox.rows(c)) {
            Double x = r.cpu.get(TIKTOK);
            if (r.t < from || r.screen || x == null || x < 60) continue;
            l.add(new Tip("telefon_tiktok", "TikTok pracuje po zgaszeniu ekranu", "Podczas live'a wybierz: Udostępnij, Odtwarzacz w tle, Tylko dźwięk. Nie każdy telefon to ma.", "Otwórz",
                    c.getPackageManager().getLaunchIntentForPackage(TIKTOK), null));
            break;
        }
        Vendor.Pack p = last(c);
        if (!Link.ready || p == null || p.boot != Tweaks.boots(c)) return l;
        Vendor.Memory m = memory(c);
        if (Vendor.waitsForRestart(packs(c), p.boot, m.on))
            l.add(new Tip("telefon_restart", "Uruchom telefon ponownie", "Dopiero wtedy rozszerzenie pamięci RAM naprawdę się wyłączy.", null, null, null));
        else if (Boolean.TRUE.equals(m.on) && m.ram >= 12 && p.worst() >= MUCH)
            l.add(new Tip("telefon_ram", "System stale pakuje pamięć", "Przy " + m.ram + " GB rozszerzenie pamięci jest zbędne. Dotknij RAM, wyłącz je i uruchom telefon ponownie.",
                    "Otwórz", new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), null));
        return l;
    }

    // --- raport ---

    @Override List<String> report(Context c) throws Exception {
        List<String> l = new ArrayList<>();
        l.add("nagrzania bez żadnej pracy w 7 dni (podejrzenie baterii lub sprzętu od 3): " + pl.maciek.chlodnik.core.Outlook.faults(BlackBox.rows(c)));
        Vendor.Pack[] d = Vendor.change(packs(c));
        if (d != null) l.add((d[1].average() < d[0].average() * 0.7 ? "" : "NIE ZADZIAŁAŁO: ") + "pakowanie pamięci po wyłączeniu rozszerzenia RAM " + pct(d[0]) + " → " + pct(d[1])
                + " rdzenia (" + Math.round(d[0].hours()) + " h i " + Math.round(d[1].hours()) + " h pracy)");
        if (!Link.ready) return l;
        Vendor.Memory m = memory(c);
        double up = SystemClock.uptimeMillis() / 1000.0;
        l.add("RAM " + m.ram + " GB, rozszerzenie " + (m.on == null ? "nieznane" : m.on ? "WŁĄCZONE" + (m.extra > 0 ? " +" + m.extra + " GB" : "") : "wyłączone") + ", wymiana " + Health.n(m.swap)
                + " GB, osense.compress " + (m.ticks < 0 ? "brak" : "średnio " + Health.n(m.ticks / up) + "% rdzenia od startu"));
        Map<String, String> k = Vendor.fields(call(c, 6000, "producent", "ladowanie", "czytaj"));
        List<String> s = new ArrayList<>();
        k.forEach((a, b) -> s.add(a + "=" + b));
        l.add("ładowanie: " + (s.isEmpty() ? "brak kluczy producenta" : String.join(", ", s)));
        String t = Vendor.sensors(call(c, 6000, "dump", "thermalservice"));
        while (!t.isEmpty()) { // wiersz raportu mieści 420 znaków
            int cut = t.length() <= 380 ? t.length() : Math.max(200, t.lastIndexOf(", ", 380));
            l.add("czujniki: " + t.substring(0, cut));
            t = t.substring(cut).replaceFirst("^, ", "");
        }
        String u = Vendor.services(call(c, 6000, "producent", "uslugi"));
        if (!u.isEmpty()) l.add("usługi producenta: " + Health.cut(u, 380));
        return l;
    }

    @Override List<String[]> data(Context c) {
        Vendor.Pack[] d = Vendor.change(packs(c));
        return d == null ? new ArrayList<>() : Arrays.asList(new String[]{"telefon_przed", Health.raw(d[0].average())}, new String[]{"telefon_po", Health.raw(d[1].average())}, new String[]{"telefon_ile", "1"});
    }
}
