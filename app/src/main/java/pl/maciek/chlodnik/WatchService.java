package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.Locale;

import pl.maciek.chlodnik.core.Diagnoser;

/** Strażnik. Nie odpytuje telefonu: czeka, aż system sam zgłosi zmianę temperatury. */
public class WatchService extends Service {
    private static final long GAP = 3 * 60_000L;
    private long lastCheck = -GAP;
    private boolean busy;
    private int shown = Integer.MIN_VALUE;
    private String alerted = "";

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            onTemp(i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        }
    };
    private final PowerManager.OnThermalStatusChangedListener thermal = s -> {
        if (s >= PowerManager.THERMAL_STATUS_MODERATE) onTemp(Engine.temp(this));
    };

    private final ConnectivityManager.NetworkCallback wifi = new ConnectivityManager.NetworkCallback() {
        @Override public void onLinkPropertiesChanged(Network n, LinkProperties l) {
            if (!Link.ready) Link.auto(WatchService.this, null);
        }
    };

    static void start(Context c) { c.startForegroundService(new Intent(c, WatchService.class)); }

    @Override
    public void onCreate() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel quiet = new NotificationChannel("watch", "Strażnik temperatury", NotificationManager.IMPORTANCE_MIN);
        nm.createNotificationChannel(quiet);
        nm.createNotificationChannel(new NotificationChannel("alert", "Przegrzanie", NotificationManager.IMPORTANCE_DEFAULT));
        startForeground(1, note("watch", "Pilnuję temperatury", "", null));
        getSystemService(PowerManager.class).addThermalStatusListener(getMainExecutor(), thermal);
        Link.refresh(this, () -> shown = Integer.MIN_VALUE);
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        // Po restarcie telefonu moduł wraca sam, gdy tylko pojawi się znajome Wi-Fi.
        getSystemService(ConnectivityManager.class).registerNetworkCallback(
                new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        String pkg = i == null ? null : i.getStringExtra("stop");
        if (pkg != null) Engine.fix(this, Diagnoser.Fix.STOP, pkg,
                r -> getSystemService(NotificationManager.class).notify(2, note("alert", "Gotowe", r.note, null)));
        return START_STICKY;
    }

    private void onTemp(double t) {
        Engine.saverOffIfCool(this);
        if ((int) t != shown) {
            shown = (int) t;
            getSystemService(NotificationManager.class).notify(1, note("watch",
                    String.format(new Locale("pl"), "Bateria %.0f°", t), Link.ready ? "" : "Bez pełnego dostępu: widzę temperaturę, ale nie apki", null));
        }
        boolean hot = t >= Diagnoser.WARM
                || getSystemService(PowerManager.class).getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE;
        if (!hot) {
            alerted = "";
            return;
        }
        long now = SystemClock.elapsedRealtime();
        // Podczas nagrywania i gry nie dokładamy pracy: pilnuje tego RecordService.
        if (busy || RecordService.running || now - lastCheck < GAP) return;
        lastCheck = now;
        busy = true;
        Engine.check(this, true, r -> {
            busy = false;
            String title, text, stop = null;
            if (!r.note.isEmpty()) {
                title = "Telefon się grzał";
                text = r.note;
            } else if (!r.causes.isEmpty()) {
                title = r.env.measured ? r.causes.get(0).title : "Telefon jest ciepły";
                text = r.env.measured ? "" : "Możliwy trop: " + r.causes.get(0).title + ". ";
                text += r.causes.get(0).why;
                if (r.causes.get(0).fix == Diagnoser.Fix.STOP) stop = r.causes.get(0).pkg;
            } else return;
            if (title.equals(alerted)) return; // jedna przyczyna = jedno powiadomienie
            alerted = title;
            if (r.note.isEmpty()) Engine.log(this, String.format(new Locale("pl"), "%.1f°: %s", r.env.temp, title));
            getSystemService(NotificationManager.class).notify(2, note("alert", title, text, stop));
        });
    }

    private Notification note(String ch, String title, String text, String stop) {
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, ch).setSmallIcon(R.drawable.ic_stat).setGroup("straznik-" + ch)
                .setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(pi).setOngoing(ch.equals("watch")).setAutoCancel(ch.equals("alert"))
                .setOnlyAlertOnce(ch.equals("watch"));
        if (stop != null) b.addAction(new Notification.Action.Builder(null, "Zatrzymaj",
                PendingIntent.getService(this, 1, new Intent(this, WatchService.class).putExtra("stop", stop),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
        return b.build();
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(battery);
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(wifi);
        getSystemService(PowerManager.class).removeThermalStatusListener(thermal);
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
