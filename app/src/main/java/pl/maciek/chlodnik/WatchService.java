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
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    /** started: było już polecenie; starting: chłodzenie właśnie się zaczyna i usługa nie może zniknąć. */
    private boolean started, starting;

    /** Działa tylko podczas chłodzenia. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (!Cool.active(WatchService.this)) {
                // Strażnik wyłączony, a usługa żyła tylko na czas chłodzenia.
                if (started && !starting && !Engine.prefs(WatchService.this).getBoolean("watch", false) && !Engine.prefs(WatchService.this).getBoolean("saver", false)) stopSelf();
                return;
            }
            Link.WORK.execute(() -> Cool.tick(WatchService.this));
            ui.postDelayed(this, 30_000);
        }
    };

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) Shield.drop(c, "sen");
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

    /** Cisza przy zgaszonym ekranie. Bez budzenia telefonu: liczy się czas, gdy i tak nie śpi. */
    private final Runnable sleep = () -> {
        if (getSystemService(PowerManager.class).isInteractive() || !Engine.prefs(this).getBoolean("shield_sleep", false)) return;
        if (!getSystemService(android.os.BatteryManager.class).isCharging()) Shield.raise(this, "sen");
    };
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            ui.removeCallbacks(sleep);
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) ui.postDelayed(sleep, Engine.prefs(c).getInt("sleep_after_s", 300) * 1000L);
            else {
                Shield.drop(c, "sen");
                ui.postDelayed(play, 4000);
            }
        }
    };

    /** Gra uruchomiona zwykłą ikoną też dostaje tryb gry. */
    private final Runnable play = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            if (!Engine.prefs(WatchService.this).getBoolean("watch", false) || !Engine.prefs(WatchService.this).getBoolean("autogame", true)
                    || !getSystemService(PowerManager.class).isInteractive()) return;
            ui.postDelayed(this, 30_000);
            if (RecordService.running || !Usage.granted(WatchService.this)) return;
            Link.POOL.execute(() -> {
                String f = Usage.foreground(WatchService.this);
                if (f == null) return;
                if (!f.equals(RecordService.skip)) RecordService.skip = null; else return;
                if (!game(f)) return;
                ui.post(() -> {
                    if (RecordService.running) return;
                    try { RecordService.start(WatchService.this, f); } catch (RuntimeException e) { android.util.Log.w("Chlodnik", "samoczynny tryb gry: " + e); }
                });
            });
        }
    };

    private boolean game(String pkg) {
        try {
            return pkg.startsWith("com.riotgames.") || getPackageManager().getApplicationInfo(pkg, 0).category == android.content.pm.ApplicationInfo.CATEGORY_GAME;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static void start(Context c) { c.startForegroundService(new Intent(c, WatchService.class)); }

    @Override
    public void onCreate() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel quiet = new NotificationChannel("watch", "Strażnik temperatury", NotificationManager.IMPORTANCE_MIN);
        nm.createNotificationChannel(quiet);
        nm.createNotificationChannel(new NotificationChannel("alert", "Przegrzanie", NotificationManager.IMPORTANCE_DEFAULT));
        try {
            startForeground(1, note("watch", "Pilnuję temperatury", "", null));
        } catch (IllegalStateException e) {
            stopSelf(); // system nie pozwolił wrócić z tła
        }
        getSystemService(PowerManager.class).addThermalStatusListener(getMainExecutor(), thermal);
        Link.refresh(this, () -> shown = Integer.MIN_VALUE);
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screen, f);
        // Po restarcie telefonu moduł wraca sam, gdy tylko pojawi się znajome Wi-Fi.
        getSystemService(ConnectivityManager.class).registerNetworkCallback(
                new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        started = true;
        ui.removeCallbacks(tick);
        ui.post(play);
        ui.post(tick);
        if (Cool.active(this)) {
            // Zegar usługi staje, gdy telefon śpi, więc koniec chłodzenia pilnuje też budzik systemu.
            long at = Cool.since(this) + Cool.LIMIT + 5000;
            if (at > System.currentTimeMillis()) getSystemService(android.app.AlarmManager.class).setAndAllowWhileIdle(
                    android.app.AlarmManager.RTC_WAKEUP, at, PendingIntent.getBroadcast(this, 11,
                            new Intent(this, CoolWidget.Stop.class), PendingIntent.FLAG_IMMUTABLE));
        }
        if (i != null && i.getBooleanExtra("cool", false)) {
            getSystemService(NotificationManager.class).cancel(2);
            starting = true;
            Cool.start(this, () -> {
                starting = false;
                ui.post(tick);
            });
        }
        String pkg = i == null ? null : i.getStringExtra("stop");
        if (pkg != null) Engine.fix(this, Diagnoser.Fix.STOP, pkg,
                r -> getSystemService(NotificationManager.class).notify(2, note("alert", "Gotowe", r.note, null)));
        return START_STICKY;
    }

    private void onTemp(double t) {
        ui.post(tick);
        Engine.saverOffIfCool(this);
        if (Engine.prefs(this).getBoolean("watch", false)) Link.WORK.execute(() -> {
            if (BlackBox.record(this)) ui.post(this::soon);
        });
        if (Math.round(t) != shown) {
            shown = (int) Math.round(t);
            CoolWidget.refresh(this);
            getSystemService(NotificationManager.class).notify(1, note("watch",
                    String.format(new Locale("pl"), "Bateria %.0f°", t), Link.ready ? "" : "Bez pełnego dostępu: widzę temperaturę, ale nie apki", null));
        }
        boolean hot = t >= Diagnoser.WARM
                || !Tweaks.active(this, "goraczka") && getSystemService(PowerManager.class).getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE;
        if (!hot) {
            alerted = "";
            return;
        }
        long now = SystemClock.elapsedRealtime();
        // Podczas nagrywania i gry nie dokładamy pracy: pilnuje tego RecordService.
        if (busy || RecordService.running || now - lastCheck < GAP) return;
        lastCheck = now;
        if (t >= 41 && Cool.rested(this) && Engine.prefs(this).getBoolean("autocool", false) && !Cool.active(this)) Cool.start(this, null);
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

    private long warned;

    /** Ostrzeżenie z wyprzedzeniem: temperatura rośnie tak szybko, że za kilka minut będzie za wysoka. */
    private void soon() {
        long now = SystemClock.elapsedRealtime();
        if (Cool.active(this) || RecordService.running || (warned > 0 && now - warned < 30 * 60_000L)) return;
        warned = now;
        if (Cool.rested(this) && Engine.prefs(this).getBoolean("autocool", false)) { Cool.start(this, null); return; }
        Notification.Builder b = Notification.Builder.recoverBuilder(this, note("alert", "Telefon szybko się nagrzewa",
                "Za kilka minut może przekroczyć 43°. Mogę go teraz przychłodzić.", null));
        b.addAction(new Notification.Action.Builder(null, "Schłodź teraz", PendingIntent.getService(this, 9,
                new Intent(this, WatchService.class).putExtra("cool", true), PendingIntent.FLAG_IMMUTABLE)).build());
        getSystemService(NotificationManager.class).notify(2, b.build());
    }

    private Notification note(String ch, String title, String text, String stop) {
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, HomeActivity.class), PendingIntent.FLAG_IMMUTABLE);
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
        ui.removeCallbacksAndMessages(null);
        unregisterReceiver(battery);
        unregisterReceiver(screen);
        Shield.drop(this, "sen");
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(wifi);
        getSystemService(PowerManager.class).removeThermalStatusListener(thermal);
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
