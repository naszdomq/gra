package pl.maciek.chlodnik;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.provider.Settings;

/** Każda zmiana ustawień jest najpierw zapisana, więc da się ją cofnąć także po awarii i restarcie. */
final class Restore {
    static SharedPreferences p(Context c) { return c.getSharedPreferences("cofnij", Context.MODE_PRIVATE); }

    static int maxBrightness() {
        int id = Resources.getSystem().getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android");
        int m = id == 0 ? 255 : Resources.getSystem().getInteger(id);
        return m > 0 ? m : 255;
    }

    static int brightness(Context c) {
        return Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
    }

    /** Ustawia jasność na ułamek tej sprzed gry. Nigdy nie rozjaśnia i nie walczy z użytkownikiem. */
    static void dim(Context c, double factor) {
        if (!Settings.System.canWrite(c)) return;
        SharedPreferences p = p(c);
        ContentResolver r = c.getContentResolver();
        int now = brightness(c);
        if (now <= 0 || p.getBoolean("hands", false)) return;
        if (!p.contains("b")) p.edit().putInt("b", now).putInt("ours", now)
                .putInt("mode", Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)).commit();
        else if (Math.abs(now - p.getInt("ours", now)) > 2 && Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 0) {
            p.edit().putBoolean("hands", true).commit(); // użytkownik sam zmienił jasność
            return;
        }
        int base = p.getInt("b", now), v = Math.max(Math.min(base, maxBrightness() / 12), (int) Math.round(base * factor));
        p.edit().putInt("ours", v).commit();
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, v);
    }

    /** Wołać z wątku roboczego. */
    static void all(Context c) {
        SharedPreferences p = p(c);
        if (p.contains("b") && Settings.System.canWrite(c)) {
            ContentResolver r = c.getContentResolver();
            if (!p.getBoolean("hands", false)) Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, p.getInt("b", 100));
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, p.getInt("mode", 0));
            p.edit().remove("b").remove("ours").remove("mode").remove("hands").commit();
        }
        String g = p.getString("game", null);
        if (g != null && Link.ping(c)) try {
            Link.call(c, 15_000, "gamereset", g);
            p.edit().remove("game").commit();
        } catch (Exception ignored) { }
    }

    static boolean pending(Context c) { return p(c).contains("b") || p(c).contains("game"); }
}
