package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.atomic.AtomicBoolean;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        // Odbiornik jest dostępny z zewnątrz, więc obcej apce nie wolno nim przerwać chłodzenia.
        if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) return;
        Context app = c.getApplicationContext();
        if (Off.on(app)) { Off.sleep(app); return; } // użytkownik wyłączył Chłodnika, więc nic nie rusza samo
        Restore.upgrade(app);
        // Prawdziwy restart zdejmuje te zmiany sam. Android 15 wysyła ten sygnał także po wymuszonym zatrzymaniu apki.
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) && Restore.p(app).getInt("boot", -1) != Tweaks.boots(app))
            Restore.p(app).edit().remove("t_cisza").remove("t_goraczka").remove("idle").commit();
        PendingResult wait = goAsync();
        AtomicBoolean done = new AtomicBoolean();
        Runnable end = () -> { if (done.compareAndSet(false, true)) wait.finish(); };
        // Cofanie może czekać za łączeniem z modułem, a system zabija apkę, której odbiornik trwa minutę.
        new Handler(Looper.getMainLooper()).postDelayed(end, 50_000);
        Link.WORK.execute(() -> {
            try {
                Temp.all(app); // najpierw, bo nie czeka na moduł
                Link.tidy(app); // telefon zgasł w trakcie łączenia, a Android pamięta włączone debugowanie bezprzewodowe
                Cool.cancel(app);
                Restore.guarded(app);
            } finally {
                end.run();
            }
        });
        CoolWidget.refresh(app); // stary widżet wskazuje ekran, którego już nie ma
        if (Engine.prefs(c).getBoolean("watch", false)) try {
            WatchService.start(c);
        } catch (RuntimeException e) { // telefon może zabronić startu w tle
            Engine.log(app, "Strażnik nie wystartował po uruchomieniu telefonu: " + e.getClass().getSimpleName());
        }
    }
}
