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

    /** Raz po aktualizacji z wersji 7: znikają opcje bez ekranu, a ich zmiany cofnie all(). */
    static void upgrade(Context c) {
        SharedPreferences s = Engine.prefs(c);
        if (s.getInt("schema", 0) >= 8) return; // bez blokady: woła to główny wątek, a all() potrafi trwać długo
        SharedPreferences.Editor e = s.edit().putInt("schema", 8);
        for (String k : new String[]{"dim", "strong", "game", "test", "shield_game", "was_shield_game", "shield_sleep", "sleep_after_s", "vpn_no", "keep_ukryty", "keep_dane"}) e.remove(k);
        if (!Patch.applied(c)) e.remove("keep_skany");
        e.commit();
        // Nie ma już osobnego przełącznika skanowania, więc odtąd cofa je łatka.
        c.getSharedPreferences("latka", Context.MODE_PRIVATE).edit().remove("skany_user").commit();
    }

    /** Wołać z wątku roboczego. Jasność, limit klatek i 60 Hz zmieniała tylko wersja 7, tu już tylko wracają. */
    static synchronized void all(Context c) {
        SharedPreferences p = p(c);
        if (p.contains("b") && Settings.System.canWrite(c)) {
            ContentResolver r = c.getContentResolver();
            if (!p.getBoolean("hands", false) && Math.abs(brightness(c) - p.getInt("ours", -1)) <= 2) Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, p.getInt("b", 100));
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, p.getInt("mode", 0));
            p.edit().remove("b").remove("ours").remove("mode").remove("hands").commit();
        }
        if (p.contains("sync")) {
            ContentResolver.setMasterSyncAutomatically(true);
            p.edit().remove("sync").commit();
        }
        if (Engine.prefs(c).getBoolean("saver", false)) try { Engine.saverOff(c); } catch (Exception ignored) { }
        Tweaks.release(c);
        if (p.contains("idle")) idle(c);
        if (p.contains("hz")) hz(c);
        String g = p.getString("game", null);
        if (g != null && Link.ping(c)) try {
            Link.call(c, 15_000, "gamereset", g);
            p.edit().remove("game").commit();
        } catch (Exception ignored) { }
    }

    /** Cofa zmiany, o ile nie trwa chłodzenie ani gra. */
    static void guarded(Context c) { if (!Cool.active(c) && !RecordService.running && pending(c)) all(c); }

    static void idle(Context c) {
        if (Link.ping(c)) try {
            Link.call(c, 15_000, "idle", "0");
            p(c).edit().remove("idle").commit();
        } catch (Exception ignored) { }
    }

    static void hz(Context c) {
        String[] old = p(c).getString("hz", "").split(" ");
        if (old.length == 2 && Link.ping(c)) try {
            Link.call(c, 15_000, "refresh", old[0], "keep");
            p(c).edit().remove("hz").commit();
        } catch (Exception ignored) { }
    }

    static boolean pending(Context c) {
        SharedPreferences p = p(c);
        return p.contains("b") || p.contains("game") || p.contains("sync") || p.contains("idle") || p.contains("hz")
                || Engine.prefs(c).getBoolean("saver", false) || Tweaks.pending(c);
    }
}
