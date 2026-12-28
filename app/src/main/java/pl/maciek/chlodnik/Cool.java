package pl.maciek.chlodnik;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import pl.maciek.chlodnik.core.Diagnoser;

/** Chłodzenie jednym przyciskiem: wszystko, co da się bezpiecznie przyciąć, i pełny powrót po ostygnięciu. */
final class Cool {
    static final long LIMIT = 25 * 60_000L;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("chlodzenie", Context.MODE_PRIVATE); }

    static boolean active(Context c) { return p(c).getBoolean("on", false); }
    static double startTemp(Context c) { return p(c).getFloat("temp", 0); }
    static long since(Context c) { return p(c).getLong("since", 0); }
    static long endedAt(Context c) { return p(c).getLong("ended", System.currentTimeMillis()); }
    static double endTemp(Context c) { return p(c).getFloat("endTemp", 0); }
    static List<String> steps(Context c) {
        String s = p(c).getString("steps", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    /** Automat nie zaczyna od nowa zaraz po końcu ani wbrew użytkownikowi. */
    static boolean rested(Context c) { return System.currentTimeMillis() - p(c).getLong("ended", 0) > 30 * 60_000L; }

    static void start(Context c, Runnable done) {
        Context a = c.getApplicationContext();
        Link.WORK.execute(() -> {
            if (!active(a) && !MethodsActivity.measuring) run(a);
            finish(a, done);
        });
    }

    static void stop(Context c, Runnable done) {
        Context a = c.getApplicationContext();
        Link.WORK.execute(() -> {
            end(a, "Zakończone ręcznie");
            finish(a, done);
        });
    }

    private static void finish(Context c, Runnable done) {
        CoolWidget.refresh(c);
        if (done != null) new Handler(Looper.getMainLooper()).post(done);
    }

    private static void run(Context c) {
        List<String> s = new ArrayList<>();
        boolean full = Link.ping(c), game = RecordService.running;
        Diagnoser.Env e = Engine.env(c);
        // Najpierw znacznik: po awarii apka będzie wiedziała, że ma co cofać.
        p(c).edit().putBoolean("on", true).putFloat("temp", (float) e.temp).putLong("since", System.currentTimeMillis()).putString("steps", "").commit();
        CoolWidget.refresh(c);
        // Od razu, póki apka jest na ekranie: to strażnik kończy chłodzenie i wszystko cofa.
        try { WatchService.start(c); } catch (RuntimeException ignored) { }
        if (!game && Engine.prefs(c).getBoolean("dim", false) && android.provider.Settings.System.canWrite(c)) {
            Restore.dim(c, 0.5);
            s.add("Ściemniłem ekran o połowę");
        }
        if (ContentResolver.getMasterSyncAutomatically()) {
            Restore.p(c).edit().putBoolean("sync", true).commit();
            ContentResolver.setMasterSyncAutomatically(false);
            s.add("Wstrzymałem synchronizację kont");
        }
        if (full) {
            try {
                Engine.Report r = Engine.quick(c);
                int n = 0;
                for (Diagnoser.Cause x : r.causes) if (x.auto && n++ < 3) {
                    Link.call(c, 15_000, "kill", x.pkg);
                    s.add("Zamknąłem: " + Engine.label(c, x.pkg));
                }
                Link.call(c, 15_000, "killall");
                s.add("Zwolniłem pamięć z nieużywanych apek");
            } catch (Exception ignored) { }
            for (String id : new String[]{"ukryty", "dane", "skany", "goraczka"}) {
                // Wczesny alarm mógłby kazać grze obniżyć jakość, więc w grze go nie używamy.
                if (Tweaks.active(c, id) || !Tweaks.useful(c, id) || game && id.equals("goraczka")) continue;
                if (Tweaks.on(c, id)) s.add(Tweaks.get(id).name + ": włączone");
            }
            if (!e.charging && !e.saver) try {
                Engine.prefs(c).edit().putBoolean("saver", true).commit();
                Link.call(c, 15_000, "saver", "1");
                Thread.sleep(400);
                if (c.getSystemService(PowerManager.class).isPowerSaveMode()) s.add("Zwolniłem procesor oszczędzaniem energii");
                else Engine.saverOff(c);
            } catch (Exception ignored) { }
            if (!game) try {
                Restore.p(c).edit().putBoolean("idle", true).commit();
                if (Link.call(c, 15_000, "idle", "1").toLowerCase().contains("forced")) s.add("Uśpiłem pracę apek w tle");
                else Restore.idle(c);
            } catch (Exception ignored) { }
            if (!game && e.refresh > 61) try {
                String old = Link.call(c, 15_000, "refresh").trim();
                Restore.p(c).edit().putString("hz", old).commit();
                Link.call(c, 15_000, "refresh", "60.0", "keep");
                Thread.sleep(1200);
                if (Engine.env(c).refresh <= 61) s.add("Zmniejszyłem odświeżanie ekranu do 60 Hz");
                else Restore.hz(c); // telefon tego nie słucha, więc nie zostawiamy śladu
            } catch (Exception ignored) { }
        }
        if (e.charging) s.add("Odłącz ładowarkę, bo ładowanie dalej grzeje");
        if (e.mobile && e.signal >= 0 && e.signal <= 1) s.add("Masz słaby zasięg: tryb samolotowy na kilka minut ochłodzi najszybciej");
        if (s.isEmpty()) s.add("Bez zgód i pełnego dostępu nie mogę nic zmienić. Odłóż telefon w cień i zdejmij etui");
        p(c).edit().putString("steps", String.join("\n", s)).commit();
        Engine.log(c, String.format(new java.util.Locale("pl"), "Chłodzenie od %.1f°", e.temp));
    }

    /** Woła strażnik co pół minuty. Wątek roboczy. */
    static void tick(Context c) {
        if (!active(c)) return;
        Link.ping(c); // moduł wie wtedy, że apka żyje
        // Przy prawdziwym upale system musi znać prawdziwy stan.
        if (Engine.temp(c) >= 43) Tweaks.off(c, "goraczka");
        if (Engine.temp(c) <= Diagnoser.COOL && System.currentTimeMillis() - since(c) > 60_000) end(c, "Telefon ostygł");
        else if (System.currentTimeMillis() - since(c) > LIMIT) end(c, "Minęło 25 minut");
    }

    static void cancel(Context c) { end(c, "Przerwane"); }

    private static void end(Context c, String why) {
        if (!active(c)) return;
        double from = startTemp(c), now = Engine.temp(c);
        long min = Math.max(1, (System.currentTimeMillis() - since(c)) / 60_000);
        p(c).edit().putBoolean("on", false).putLong("ended", System.currentTimeMillis()).putFloat("endTemp", (float) now).commit();
        if (Engine.prefs(c).getBoolean("saver", false)) try { Engine.saverOff(c); } catch (Exception ignored) { }
        if (RecordService.running) Restore.rest(c); else Restore.all(c);
        Engine.log(c, String.format(new java.util.Locale("pl"), "Chłodzenie: %.1f° → %.1f° w %d min. %s.", from, now, min, why));
        CoolWidget.refresh(c);
    }
}
