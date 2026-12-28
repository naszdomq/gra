package pl.maciek.chlodnik;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Ukryte ustawienia Androida, które zmniejszają pobór prądu, a nie ma ich w zwykłych menu.
 * Każda metoda zapamiętuje stan sprzed zmiany, sprawdza, czy telefon ją przyjął, i umie się cofnąć.
 */
final class Levers {
    static final class Lever {
        final String id, name, what, warning;
        final boolean needsAccess, measurable;
        Lever(String id, String name, String what, boolean measurable, String warning) {
            this.id = id;
            this.name = name;
            this.what = what;
            this.measurable = measurable;
            this.warning = warning;
            needsAccess = true;
        }
    }

    /** Oszczędzanie energii bez ściemniania i bez zmiany motywu: zostaje samo hamowanie procesora i pracy w tle. */
    private static final String BRAKE = "adjust_brightness_disabled=true,enable_brightness_adjustment=false,enable_night_mode=false,"
            + "launch_boost_disabled=true,disable_launch_boost=true,vibration_disabled=false,disable_vibration=false,"
            + "force_all_apps_standby=true,force_background_check=true";

    private static final List<Lever> ALL = new ArrayList<>();
    static {
        ALL.add(new Lever("hamulec", "Hamulec procesora", "Wyłącza chwilowe podbicia procesora i hamuje apki w tle. Nie ściemnia ekranu.", true,
                "Powiadomienia części apek mogą przychodzić później. Podczas ładowania Android sam to wyłącza."));
        ALL.add(new Lever("modem", "Uśpienie modemu przy Wi-Fi", "Android trzyma internet komórkowy włączony nawet na Wi-Fi. To go usypia.", true, null));
        ALL.add(new Lever("skan", "Koniec ukrytego skanowania", "Telefon szuka sieci Wi-Fi i Bluetooth nawet wtedy, gdy są wyłączone. To zatrzymuje skanowanie.", true,
                "Lokalizacja w budynkach może być mniej dokładna."));
        ALL.add(new Lever("rozmycie", "Bez rozmycia tła", "Zdejmuje z grafiki liczenie rozmytych teł w menu i powiadomieniach.", true, null));
    }

    private static final String[][] KEYS = {{"modem", "mobile_data_always_on", "0"}, {"skan", "wifi_scan_always_enabled", "0"},
            {"skan", "ble_scan_always_enabled", "0"}, {"rozmycie", "disable_window_blurs", "1"}, {"hamulec", "battery_saver_constants", BRAKE}};

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("metody", Context.MODE_PRIVATE); }

    static List<Lever> all(Context c) { return ALL; }

    static boolean active(Context c, String id) { return p(c).getBoolean("on:" + id, false); }

    /** Wątek roboczy. true = telefon przyjął zmianę. */
    static synchronized boolean set(Context c, String id, boolean on) {
        if (on == active(c, id)) return true;
        if (!Link.canSwitch(c)) return false;
        ContentResolver r = c.getContentResolver();
        SharedPreferences p = p(c);
        boolean ok = true;
        try {
            // Najpierw zapis starego stanu, dopiero potem zmiana.
            if (on) p.edit().putBoolean("on:" + id, true).commit();
            for (String[] k : KEYS) if (k[0].equals(id)) {
                String now = Settings.Global.getString(r, k[1]);
                if (on) {
                    p.edit().putString("old:" + k[1], now == null ? "\0" : now).commit();
                    Settings.Global.putString(r, k[1], k[2]);
                    ok &= k[2].equals(Settings.Global.getString(r, k[1]));
                } else if (p.contains("old:" + k[1])) {
                    String old = p.getString("old:" + k[1], "\0");
                    // Jeśli ktoś zmienił to w międzyczasie, nie nadpisujemy.
                    if (k[2].equals(now)) Settings.Global.putString(r, k[1], old.equals("\0") ? null : old);
                    p.edit().remove("old:" + k[1]).commit();
                }
            }
            if (id.equals("hamulec") && !saver(c, on) && on) ok = false;
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!on || !ok) p.edit().putBoolean("on:" + id, false).commit();
        if (on && !ok) for (String[] k : KEYS) if (k[0].equals(id) && p.contains("old:" + k[1])) try {
            String old = p.getString("old:" + k[1], "\0");
            Settings.Global.putString(r, k[1], old.equals("\0") ? null : old);
            p.edit().remove("old:" + k[1]).commit();
        } catch (RuntimeException ignored) { }
        return ok;
    }

    private static boolean saver(Context c, boolean on) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (!on && Engine.prefs(c).getBoolean("saver", false)) return true; // trwa chłodzenie, ono to potem wyłączy
        try {
            if (Link.ready) Link.call(c, 15_000, "saver", on ? "1" : "0");
            else Settings.Global.putInt(c.getContentResolver(), "low_power", on ? 1 : 0);
            Thread.sleep(500);
        } catch (Exception e) {
            return false;
        }
        return pm.isPowerSaveMode() == on;
    }

    /** Na czas chłodzenia: to samo hamowanie bez ściemniania i bez ciemnego motywu. */
    static void brakeOnly(Context c, boolean on) {
        if (active(c, "hamulec") || !Link.canSwitch(c)) return;
        ContentResolver r = c.getContentResolver();
        SharedPreferences p = p(c);
        try {
            if (on && !p.contains("old:cool")) {
                String now = Settings.Global.getString(r, "battery_saver_constants");
                p.edit().putString("old:cool", now == null ? "\0" : now).commit();
                Settings.Global.putString(r, "battery_saver_constants", BRAKE);
            } else if (!on && p.contains("old:cool")) {
                String old = p.getString("old:cool", "\0");
                Settings.Global.putString(r, "battery_saver_constants", old.equals("\0") ? null : old);
                p.edit().remove("old:cool").commit();
            }
        } catch (RuntimeException ignored) { }
    }

    static void save(Context c, String id, double watts) {
        p(c).edit().putFloat("w:" + id, Double.isNaN(watts) ? Float.NaN : (float) watts).apply();
    }

    static boolean measured(Context c, String id) { return p(c).contains("w:" + id); }

    static double saved(Context c, String id) { return p(c).getFloat("w:" + id, Float.NaN); }
}
