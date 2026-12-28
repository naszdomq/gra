package pl.maciek.chlodnik;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** Jeden przełącznik na wszystko, co potrafi działać samo. Poprzednie wybory wracają po wyłączeniu. */
final class Autopilot {
    private static final String[] KEYS = {"watch", "autofix", "autocool", "autogame", "shield_game"};
    private static final boolean[] DEF = {false, true, false, true, true};

    static boolean on(Context c) { return Engine.prefs(c).getBoolean("autopilot", false); }

    static void set(Context c, boolean on) {
        SharedPreferences p = Engine.prefs(c);
        if (on == on(c)) return;
        SharedPreferences.Editor e = p.edit().putBoolean("autopilot", on);
        for (int i = 0; i < KEYS.length; i++) {
            if (on) e.putBoolean("was_" + KEYS[i], p.getBoolean(KEYS[i], DEF[i])).putBoolean(KEYS[i], true);
            else e.putBoolean(KEYS[i], p.getBoolean("was_" + KEYS[i], DEF[i])).remove("was_" + KEYS[i]);
        }
        e.commit();
        // Od tej chwili to wybór użytkownika. Łatka, która sama włącza autopilota, zaznacza to zaraz potem.
        c.getSharedPreferences("latka", Context.MODE_PRIVATE).edit().remove("autopilot").commit();
        Engine.log(c, on ? "Autopilot włączony" : "Autopilot wyłączony");
        try { WatchService.start(c); } catch (RuntimeException ignored) { }
    }

    static List<String> parts(Context c) {
        SharedPreferences p = Engine.prefs(c);
        List<String> l = new ArrayList<>();
        l.add("+Pilnuję temperatury i zapisuję, co ją podnosi");
        boolean seen = Usage.granted(c), vpn = Shield.allowed(c) && !Shield.otherVpn(c);
        String shield = Shield.otherVpn(c) ? "działa inny VPN" : "brakuje zgody na tarczę";
        if (p.getBoolean("autogame", true)) {
            boolean back = Shield.allowed(c) || c.getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName());
            l.add(seen && back ? "+Sam wykrywam gry i włączam tryb gry" : "-Nie włączam trybu gry sam: brakuje " + (seen ? "zgody na pracę w tle" : "dostępu do użycia"));
        }
        if (p.getBoolean("shield_game", true)) l.add(seen && (Link.ready || vpn) ? "+W grze odcinam internet zbędnym apkom"
                : "-W grze nie odcinam internetu: " + (seen ? shield : "brakuje dostępu do użycia"));
        if (p.getBoolean("shield_sleep", false)) l.add(vpn ? "+Najwcześniej 5 minut po zgaszeniu ekranu robię ciszę w sieci, poza ładowaniem. Powiadomienia z części apek przyjdą po włączeniu ekranu"
                : "-Nie robię ciszy przy zgaszonym ekranie: " + shield);
        if (p.getBoolean("autocool", false)) l.add(Link.ready ? "+Od 41° sam chłodzę i cofam zmiany, gdy telefon ostygnie" : "-Od 41° mogę tylko ostrzec: chłodzenie wymaga pełnego dostępu");
        if (p.getBoolean("autofix", true)) l.add(Link.ready ? "+Zamykam apki, które grzeją w tle" : "-Nie zamykam apek: to wymaga pełnego dostępu, czyli na chwilę Wi-Fi lub hotspotu");
        return l;
    }
}
