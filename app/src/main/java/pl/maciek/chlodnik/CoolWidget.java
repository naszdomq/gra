package pl.maciek.chlodnik;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.RemoteViews;

import java.util.concurrent.atomic.AtomicBoolean;

import pl.maciek.chlodnik.core.Diagnoser;

/** Widżet: temperatura i jeden przycisk. Sam nie odpytuje telefonu, odświeża go strażnik. */
public class CoolWidget extends AppWidgetProvider {
    private static final int KEEP = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { refresh(c); }

    /** Z dowolnego wątku. Bez widżetu na ekranie nic nie robi. */
    static void refresh(Context c) { show(c, null); }

    private static void show(Context c, String line) {
        Context a = c.getApplicationContext();
        // Widżet to dodatek: jego błąd nie może przerwać chłodzenia ani cofania zmian.
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(a);
            if (m == null) return;
            int[] ids = m.getAppWidgetIds(new ComponentName(a, CoolWidget.class));
            if (ids != null && ids.length > 0) m.updateAppWidget(ids, view(a, line));
        } catch (RuntimeException ignored) { }
    }

    private static RemoteViews view(Context c, String line) {
        double t = Engine.temp(c);
        boolean on = Cool.active(c);
        if (line == null) line = on ? MainActivity.changed(Cool.steps(c)) ? "Chłodzenie trwa" : "Tylko mierzę" : t >= Diagnoser.WARM ? "Za ciepło" : "W normie";
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.w_cool);
        v.setTextViewText(R.id.w_temp, Math.round(t) + "°");
        v.setTextColor(R.id.w_temp, Ui.heat(t));
        v.setContentDescription(R.id.w_temp, "Temperatura baterii " + Math.round(t) + "°" + ". Otwórz Chłodnik");
        v.setTextViewText(R.id.w_line, line);
        v.setTextViewText(R.id.w_button, on ? "Zakończ" : "Schłodź");
        v.setTextColor(R.id.w_button, on ? Ui.TEXT : 0xFF2A0B15);
        v.setInt(R.id.w_button, "setBackgroundResource", on ? R.drawable.w_btn_stop : R.drawable.w_btn_start);
        v.setContentDescription(R.id.w_button, on ? "Zakończ chłodzenie" : "Schłodź telefon teraz");
        // Oba polecenia trafiają do składników niedostępnych dla innych apek.
        v.setOnClickPendingIntent(R.id.w_button, on
                ? PendingIntent.getBroadcast(c, 21, new Intent(c, Stop.class), KEEP)
                : PendingIntent.getForegroundService(c, 20, new Intent(c, WatchService.class).putExtra("cool", true), KEEP));
        PendingIntent open = PendingIntent.getActivity(c, 22, new Intent(c, MainActivity.class), KEEP);
        v.setOnClickPendingIntent(R.id.w_temp, open);
        v.setOnClickPendingIntent(R.id.w_line, open);
        return v;
    }

    /** Przycisk „Zakończ”. W manifeście exported=false. */
    public static class Stop extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            show(c, "Kończę…");
            PendingResult r = goAsync();
            AtomicBoolean done = new AtomicBoolean();
            Runnable end = () -> { if (done.compareAndSet(false, true)) r.finish(); };
            // Cofanie może czekać w kolejce, a system daje odbiornikowi najwyżej minutę.
            new Handler(Looper.getMainLooper()).postDelayed(end, 50_000);
            Cool.stop(c, end);
        }
    }
}
