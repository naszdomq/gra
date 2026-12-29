package pl.maciek.sluchacz;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Po restarcie telefonu (lub aktualizacji apki) znów włącza zaglądanie do ulubionych, bez otwierania aplikacji. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i == null ? "" : String.valueOf(i.getAction());
        if (Intent.ACTION_BOOT_COMPLETED.equals(a) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            Store.init(c);
            FavJob.plan(c);
        }
    }
}
