package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Context app = c.getApplicationContext();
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
        if (Engine.prefs(c).getBoolean("watch", false) || Engine.prefs(c).getBoolean("saver", false)) WatchService.start(c);
    }
}
