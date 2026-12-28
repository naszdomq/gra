package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Context app = c.getApplicationContext();
        Restore.upgrade(app);
        // Prawdziwy restart zdejmuje te dwie zmiany sam. Android 15 wysyła ten sygnał także po wymuszonym zatrzymaniu apki.
        if (Restore.p(app).getInt("boot", -1) != Tweaks.boots(app))
            Restore.p(app).edit().remove("t_cisza").remove("t_goraczka").commit();
        PendingResult wait = goAsync();
        Link.WORK.execute(() -> {
            try {
                Cool.cancel(app);
                Restore.guarded(app);
            } finally {
                wait.finish();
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
