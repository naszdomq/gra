package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Context app = c.getApplicationContext();
        app.getSharedPreferences("chlodzenie", Context.MODE_PRIVATE).edit().putBoolean("on", false).apply();
        if (Restore.pending(app)) Link.WORK.execute(() -> Restore.all(app));
        if (Engine.prefs(c).getBoolean("watch", false) || Engine.prefs(c).getBoolean("saver", false)) WatchService.start(c);
    }
}
