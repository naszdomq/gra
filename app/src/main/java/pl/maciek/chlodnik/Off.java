package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.widget.Toast;

/** Całkowite wyłączenie: cofa zmiany na chwilę, kończy moduł i apkę. Nic nie wraca samo, dopóki użytkownik nie otworzy Chłodnika. */
final class Off {
    private Off() { }

    static boolean on(Context c) { return Engine.prefs(c).getBoolean("wylaczony", false); }

    static void ask(Activity a) {
        if (Patch.running()) { Toast.makeText(a, "Poczekaj, aż skończę leczenie.", Toast.LENGTH_LONG).show(); return; }
        new AlertDialog.Builder(a).setTitle("Wyłączyć Chłodnika?")
                .setMessage("Nic nie będzie działać w tle, także po ponownym uruchomieniu telefonu. Zmiany z leczenia zostają.\n\nGdy otworzysz Chłodnika, znów zacznie działać. Pełny dostęp będzie wtedy wymagał Wi-Fi, ale bez nowego kodu.")
                .setPositiveButton("Wyłącz", (d, w) -> {
                    Toast.makeText(a.getApplicationContext(), "Wyłączam Chłodnika…", Toast.LENGTH_LONG).show();
                    run(a.getApplicationContext());
                    a.finishAndRemoveTask();
                })
                .setNegativeButton("Anuluj", null).show();
    }

    static void run(Context c) {
        SharedPreferences s = Engine.prefs(c);
        if (!on(c)) s.edit().putBoolean("wylaczony", true).putBoolean("watch_byl", s.getBoolean("watch", false)).putBoolean("watch", false).commit();
        Link.WORK.execute(() -> {
            try {
                c.stopService(new Intent(c, RecordService.class));
                Cool.cancel(c);
                Units.screen(c, true); // cofa to, co trwa przy zgaszonym ekranie
                Temp.all(c);
                if (Restore.pending(c)) Restore.all(c);
                Prevent.dnsPause(c);
                Engine.log(c, "Chłodnik całkiem wyłączony");
            } catch (RuntimeException e) {
                android.util.Log.w("Chlodnik", "wyłączanie: " + e);
            }
            c.stopService(new Intent(c, WatchService.class));
            c.getSystemService(NotificationManager.class).cancelAll();
            // Moduł zatrzymuje apkę tak, że Android nie uruchomi jej sam, a potem kończy siebie.
            try { if (Link.ping(c)) Link.call(c, 6000, "zamknij"); } catch (Exception ignored) { }
            new Handler(Looper.getMainLooper()).postDelayed(() -> { if (on(c)) Process.killProcess(Process.myPid()); }, 4000); // chyba że już ją znów otwarto
        });
    }

    /** Telefon obudził apkę mimo wyłączenia, np. po restarcie: zamyka się, chyba że użytkownik zdążył ją otworzyć. */
    static void sleep(Context c) { new Handler(Looper.getMainLooper()).postDelayed(() -> { if (on(c)) Process.killProcess(Process.myPid()); }, 3000); }

    /** Użytkownik otworzył apkę, więc wszystko wraca jak przed wyłączeniem. */
    static void wake(Context c) {
        SharedPreferences s = Engine.prefs(c);
        if (!on(c)) return;
        s.edit().putBoolean("watch", s.getBoolean("watch_byl", false)).remove("watch_byl").remove("wylaczony").commit();
        Context app = c.getApplicationContext();
        Link.WORK.execute(() -> Prevent.dnsResume(app));
    }
}
