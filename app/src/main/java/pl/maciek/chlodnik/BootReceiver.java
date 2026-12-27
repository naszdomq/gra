package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Context app = c.getApplicationContext();
        if (Restore.pending(app)) Link.WORK.execute(() -> Restore.all(app));
        if (Engine.prefs(c).getBoolean("watch", false)) WatchService.start(c);
    }
}
