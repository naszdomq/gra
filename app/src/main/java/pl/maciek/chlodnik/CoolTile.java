package pl.maciek.chlodnik;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Kafelek w szybkich ustawieniach. Nasłuchuje tylko wtedy, gdy panel jest otwarty. */
public class CoolTile extends TileService {
    private boolean listening;
    /** Chwilowy opis po stuknięciu, dopóki stan chłodzenia się nie zmieni. */
    private String pending;

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { show(); }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener state = (p, key) -> {
        if (!"on".equals(key)) return;
        pending = null;
        show();
    };

    private SharedPreferences prefs() { return getSharedPreferences("chlodzenie", MODE_PRIVATE); }

    @Override
    public void onStartListening() {
        pending = null;
        if (!listening) {
            listening = true;
            prefs().registerOnSharedPreferenceChangeListener(state);
            registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        }
        show();
    }

    @Override
    public void onStopListening() { release(); }

    @Override
    public void onDestroy() {
        release();
        super.onDestroy();
    }

    private void release() {
        if (!listening) return;
        listening = false;
        prefs().unregisterOnSharedPreferenceChangeListener(state);
        unregisterReceiver(battery);
    }

    @Override
    public void onClick() {
        if (pending != null) return; // drugie stuknięcie, zanim pierwsze zadziałało
        if (Cool.active(this)) {
            pending = "Kończę…";
            show();
            Cool.stop(this, this::settle);
            return;
        }
        if (MethodsActivity.measuring) { // w trakcie pomiaru chłodzenie i tak by nie ruszyło
            pending = "Trwa pomiar";
            show();
            return;
        }
        try {
            startForegroundService(new Intent(this, WatchService.class).putExtra("cool", true));
            pending = "Zaczynam…";
            show();
        } catch (RuntimeException e) { // system nie pozwolił wystartować z tła
            open();
        }
    }

    private void settle() {
        pending = null;
        show();
    }

    private void show() {
        Tile t = getQsTile();
        if (!listening || t == null) return;
        boolean on = Cool.active(this);
        String deg = Ui.deg(Engine.temp(this));
        t.setLabel("Schłodź teraz");
        t.setSubtitle(pending != null ? pending : deg);
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setContentDescription("Schłodź teraz, temperatura baterii " + deg);
        t.setStateDescription(pending != null ? pending : on ? MainActivity.changed(Cool.steps(this)) ? "Chłodzenie trwa" : "Tylko mierzę" : "Wyłączone");
        t.updateTile();
    }

    private void open() {
        if (isLocked()) unlockAndRun(this::launch);
        else launch();
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @SuppressWarnings("deprecation")
    private void launch() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 23, i, PendingIntent.FLAG_IMMUTABLE));
            else startActivityAndCollapse(i);
        } catch (RuntimeException ignored) { }
    }
}
