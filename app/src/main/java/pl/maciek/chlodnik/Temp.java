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

    /**
     * true, gdy telefon przyjął wartość. Pracuje w wątku roboczym, trwa ułamek sekundy.
     * Zmiana wchodzi tylko wtedy, gdy umieją ją cofnąć obie strony: apka po restarcie telefonu (własna zgoda na ustawienia)
     * i moduł po śmierci apki. Dlatego zmienia moduł, a gdy go nie ma albo nie ma zgody, nic się nie dzieje.
     */
    static synchronized boolean set(Context c, String key, String value) {
        if (!Fleeting.ok(key, value) || !Link.canSwitch(c)) return false;
        String old = get(c, key);
        if (!p(c).contains(key) && !p(c).edit().putString(key, old == null ? "null" : old).commit()) return false;
        try {
            Link.call(c, 6000, "chwilowe", key, value, p(c).getString(key, "null"));
            if (value.equals(get(c, key))) return true;
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "zmiana na chwilę " + key + ": " + e);
        }
        back(c, key);
        return false;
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
