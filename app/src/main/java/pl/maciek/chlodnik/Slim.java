package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import pl.maciek.chlodnik.core.Web;

/**
 * Łatka na Chrome: plik z flagami, który Chrome czyta przy każdym starcie, także po restarcie telefonu i po aktualizacji.
 * Klucze: chrome_jest (założona), chrome_pid (proces z zakładania), chrome_dowod (zadziałała po zwykłym starcie), chrome_zle (przestała).
 */
final class Slim extends Unit {
    private static final String COST = "Chrome raz uruchomi się od nowa: karty wrócą, ale karty incognito mogą zniknąć. "
            + "Potem przy każdej nowej karcie przez kilkanaście sekund pokaże na dole ostrzeżenie o flagach. To skutek tej zmiany.";
    private static volatile boolean busy;

    Slim() { super("chrome", "Lekki Chrome", "Ruchome obrazki na stronach odtwarzają się raz i stają, a ozdoby się nie ruszają. Filmy działają.", false, true); }

    static boolean works(Context c) { return p(c).getBoolean("chrome_jest", false) && !p(c).contains("chrome_zle"); }

    /** Wersja Chrome albo null, gdy go nie ma lub jest wyłączony. */
    private static String version(Context c) {
        try {
            android.content.pm.PackageInfo i = c.getPackageManager().getPackageInfo(Web.CHROME, 0);
            return i.applicationInfo.enabled ? i.versionName : null;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    @Override void state(Context c, Prevent.Rule r, boolean ready) {
        boolean on = r.ours = p(c).getBoolean("chrome_jest", false); // działa też bez pilnowania w tle
        if (!on && version(c) == null) { r.state = Prevent.State.UNSUPPORTED; return; }
        r.state = on ? Prevent.State.ON : Prevent.State.OFF;
        r.detail = !ready ? "Do zmiany potrzebny jest pełny dostęp." : !on ? COST : p(c).contains("chrome_zle") ? p(c).getString("chrome_zle", "") : "";
    }

    @Override boolean apply(Context c) throws Exception {
        if (works(c)) return true;
        if (version(c) == null) return Prevent.fail(c, id, "Nie ma tu Chrome.");
        if (!Link.ping(c)) return Prevent.fail(c, id, "Do zmiany potrzebny jest pełny dostęp.");
        busy = true;
        try {
            undoOld(c);
            long now = System.currentTimeMillis();
            boolean agreed = now - p(c).getLong("chrome_pytanie", 0) < 10 * 60_000L;
            p(c).edit().putString("chrome_stare", call(c, 8000, "web", "stare")).commit();
            String[] s = call(c, 70_000, "web", "zaloz", agreed ? "zgoda" : "pytaj").split(" ");
            p(c).edit().remove("chrome_stare").commit(); // moduł odpowiedział, więc przywrócił je sam
            switch (s[0]) {
                case "ok":
                    p(c).edit().putBoolean(id, true).putBoolean("chrome_jest", true).putString("chrome_pid", s[1]).putString("chrome_wersja", version(c))
                            .putLong("chrome_spr", now).remove("chrome_zle").remove("chrome_dowod").remove("chrome_odmowa").remove("chrome_pytanie").remove("chrome_nie").commit();
                    Engine.log(c, "Włączyłem Lekkiego Chrome");
                    return true;
                case "incognito":
                    p(c).edit().putLong("chrome_pytanie", now).commit();
                    return Prevent.fail(c, id, "Masz otwarte karty incognito i mogą zniknąć. Jeśli się zgadzasz, włącz jeszcze raz.");
                case "zajety": return Prevent.fail(c, id, "Chrome jest na ekranie, coś odtwarza albo pobiera. Włącz to, gdy skończy.");
                case "obcy": p(c).edit().putString("chrome_odmowa", "Chrome ma już plik flag od kogoś innego").commit();
                    return Prevent.fail(c, id, "Chrome ma już własne ustawienia od innego programu, więc ich nie ruszam.");
                default: p(c).edit().putString("chrome_odmowa", s[0] + ", Chrome " + version(c)).putLong("chrome_odmowa_t", now).commit();
                    return Prevent.fail(c, id, "Chrome nie przyjął tej zmiany, więc wszystko zostało po staremu.");
            }
        } finally {
            busy = false;
        }
    }

    /** Przywraca ustawienia zostawione przez próbę, którą przerwał restart telefonu. */
    private static void undoOld(Context c) {
        String[] old = p(c).getString("chrome_stare", "").split(" ");
        if (old.length != 2) return;
        String[] key = {"debug_app", "adb_enabled"};
        // Zwykle zrobił to już strażnik modułu; ponowny zapis nie szkodzi. Odczytu z apki Android 17 nie podaje prawdziwego.
        if (!Link.canSwitch(c)) return;
        for (int i = 0; i < 2; i++) Settings.Global.putString(c.getContentResolver(), key[i], old[i].equals("null") ? null : old[i]);
        p(c).edit().remove("chrome_stare").commit();
    }

    @Override boolean undo(Context c) throws Exception {
        p(c).edit().putBoolean("chrome_nie", true).commit(); // sam już tego nie zaproponuję
        return restore(c);
    }

    /** Założona łatka i włączony przełącznik to jedno, więc znikają razem. */
    @Override boolean restore(Context c) throws Exception {
        if (!p(c).getBoolean("chrome_jest", false)) { p(c).edit().putBoolean(id, false).commit(); return true; }
        if (!Link.ping(c)) return Prevent.fail(c, id, "Nie udało się cofnąć. Sprawdź, czy pełny dostęp działa.");
        String s = call(c, 8000, "web", "usun");
        if (!s.equals("brak") && !s.equals("obcy")) return false;
        p(c).edit().putBoolean(id, false).remove("chrome_jest").remove("chrome_zle").remove("chrome_dowod").remove("chrome_pid").commit();
        Engine.log(c, "Wyłączyłem Lekkiego Chrome. Wróci do zwykłego wyglądu, gdy uruchomi się od nowa");
        return true;
    }

    @Override void screen(Context c, boolean on) { if (on && !busy) undoOld(c); }

    /** Raz na dobę, a dopóki nie wiem, czy działa po zwykłym starcie, co pół godziny. */
    @Override void look(Context c, boolean screen, long now) throws Exception {
        SharedPreferences p = p(c);
        if (busy || !Link.ready || !p.getBoolean("chrome_jest", false)) return;
        String v = version(c);
        if (v == null) return;
        if (!v.equals(p.getString("chrome_wersja", ""))) p.edit().putString("chrome_wersja", v).remove("chrome_dowod").remove("chrome_spr").commit();
        long t = System.currentTimeMillis(), last = p.getLong("chrome_spr", 0);
        if (t >= last && t - last < (p.contains("chrome_dowod") ? 24 * 3600_000L : 30 * 60_000L)) return;
        String[] s = call(c, 9000, "web", "stan").split(" ");
        SharedPreferences.Editor e = p.edit().putLong("chrome_spr", t);
        if (s[0].equals("obcy")) e.putString("chrome_zle", "Inny program podmienił ustawienia Chrome.");
        else if (!s[0].equals("nasz")) {
            // Chrome, który raz wystartował bez pliku, zapomina go czytać. Pokaże to następne sprawdzenie.
            e.remove("chrome_dowod");
            Engine.log(c, "Plik Lekkiego Chrome zniknął, " + (call(c, 8000, "web", "napraw").equals("nasz") ? "zapisałem go od nowa" : "nie udało się go zapisać"));
        } else if (!s[2].equals(p.getString("chrome_pid", ""))) {
            if (s[1].equals("tak")) e.putBoolean("chrome_dowod", true).remove("chrome_zle");
            if (s[1].equals("nie")) e.putString("chrome_zle", "Chrome przestał z tego korzystać, na przykład po awarii albo wyczyszczeniu danych.").remove("chrome_dowod");
        }
        e.commit();
    }

    @Override void act(Context c, String action, Intent i) {
        if (!"wlacz".equals(action)) return;
        boolean ok = Prevent.apply(c, id);
        String msg = ok ? "Lekki Chrome działa." : Prevent.message(c, id);
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(c, msg, Toast.LENGTH_LONG).show());
    }

    @Override List<Tip> tips(Context c) {
        List<Tip> l = new ArrayList<>();
        SharedPreferences p = p(c);
        if (!Link.ready || version(c) == null) return l;
        if (p.getBoolean("chrome_jest", false)) {
            if (p.contains("chrome_zle")) l.add(new Tip("chrome_znowu", "Lekki Chrome przestał działać", p.getString("chrome_zle", "") + " Włączyć jeszcze raz? " + COST, "Włącz", null, "wlacz"));
            return l;
        }
        if (p.getBoolean("chrome_nie", false) || System.currentTimeMillis() - p.getLong("chrome_odmowa_t", 0) < 7 * 24 * 3600_000L) return l;
        int n = Web.hot(BlackBox.rows(c), System.currentTimeMillis());
        if (n >= 2) l.add(new Tip("chrome_goraco", "Chrome mocno grzeje", "W 2 dni najmocniej grzał telefon " + n + " razy. Mogę zatrzymać ruchome obrazki i ozdoby na stronach. " + COST, "Włącz", null, "wlacz"));
        return l;
    }

    @Override List<String> report(Context c) {
        SharedPreferences p = p(c);
        List<String> l = new ArrayList<>();
        boolean on = p.getBoolean("chrome_jest", false);
        if (on) l.add("Chrome " + version(c) + ", łatka założona, " + (p.contains("chrome_dowod") ? "potwierdzona po zwykłym starcie" : "po zwykłym starcie jeszcze niesprawdzona"));
        if (on && p.contains("chrome_zle")) l.add("NIE ZADZIAŁAŁO: " + p.getString("chrome_zle", ""));
        if (!on && p.contains("chrome_odmowa")) l.add("NIE ZADZIAŁAŁO: " + p.getString("chrome_odmowa", ""));
        if (p.contains("chrome_stare")) l.add("NIE ZADZIAŁAŁO: zakładanie przerwane, ustawienia debugowania czekają na przywrócenie");
        return l;
    }

    @Override List<String[]> data(Context c) {
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{"chrome_wersja", "" + version(c)});
        l.add(new String[]{"chrome_latka", !p(c).getBoolean("chrome_jest", false) ? "0" : works(c) ? "1" : "zepsuta"});
        return l;
    }
}
