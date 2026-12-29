package pl.maciek.chlodnik;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Objects;

import pl.maciek.chlodnik.core.Fleeting;

/**
 * Zmiany ustawień na chwilę. Stara wartość jest zapisana przed zmianą, więc wraca także po restarcie telefonu:
 * apka cofa ją sama, a gdy zginie, robi to strażnik modułu.
 */
final class Temp {
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("chwilowe", Context.MODE_PRIVATE); }

    private static String get(Context c, String key) { return Settings.Global.getString(c.getContentResolver(), key); }

    static boolean active(Context c, String key) { return p(c).contains(key); }

    /** true, gdy telefon przyjął wartość. Pracuje w wątku roboczym, trwa ułamek sekundy. */
    static synchronized boolean set(Context c, String key, String value) {
        if (!Fleeting.ok(key, value)) return false;
        String old = get(c, key);
        if (!p(c).contains(key) && !p(c).edit().putString(key, old == null ? "null" : old).commit()) return false;
        try {
            // Moduł pierwszy, bo zapamięta starą wartość także na wypadek śmierci apki.
            if (Link.ready) Link.call(c, 6000, "chwilowe", key, value, p(c).getString(key, "null"));
        } catch (Exception ignored) { }
        if (!value.equals(get(c, key)) && Link.canSwitch(c)) try { Settings.Global.putString(c.getContentResolver(), key, value); } catch (RuntimeException ignored) { }
        boolean ok = value.equals(get(c, key));
        if (!ok) back(c, key);
        return ok;
    }

    /** true, gdy wróciła stara wartość albo nie było czego cofać. */
    static synchronized boolean back(Context c, String key) {
        String old = p(c).getString(key, null);
        if (old == null) return true;
        String want = old.equals("null") ? null : old;
        if (Link.canSwitch(c)) try { Settings.Global.putString(c.getContentResolver(), key, want); } catch (RuntimeException ignored) { }
        try { if (Link.ready || !same(get(c, key), want)) Link.call(c, 6000, "chwilowe", key, old, "koniec"); } catch (Exception ignored) { }
        if (!same(get(c, key), want)) return false;
        p(c).edit().remove(key).commit();
        return true;
    }

    private static boolean same(String a, String b) { return Objects.equals(a == null || a.equals("null") ? null : a, b); }

    /** Start usługi, restart telefonu, aktualizacja apki, zapalenie ekranu po awarii. */
    static boolean all(Context c) {
        boolean ok = true;
        for (String k : new ArrayList<>(p(c).getAll().keySet())) ok &= back(c, k);
        return ok;
    }
}
