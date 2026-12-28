package pl.maciek.chlodnik;

import android.content.Context;
import android.content.SharedPreferences;

/** Włącza naraz wszystko, co potrafi działać samo. Poprzednie wybory wracają po wyłączeniu. */
final class Autopilot {
    private static final String[] KEYS = {"watch", "autofix", "autocool", "autogame"};
    private static final boolean[] DEF = {false, true, false, true};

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
        // Od tej chwili to wybór użytkownika. Łatka, która sama to włącza, zaznacza to zaraz potem.
        c.getSharedPreferences("latka", Context.MODE_PRIVATE).edit().remove("autopilot").commit();
        Engine.log(c, on ? "Pilnowanie włączone" : "Pilnowanie wyłączone");
        try { WatchService.start(c); } catch (RuntimeException ignored) { }
    }
}
