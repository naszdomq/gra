package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import io.github.muntashirakon.adb.android.AdbMdns;

/** Prowadzi parowanie: czeka na okienko z kodem w ustawieniach i przyjmuje kod w powiadomieniu. */
public class PairService extends Service {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private AdbMdns mdns;
    private volatile String host;
    private volatile int port;
    private boolean busy;

    static void start(Context c) { c.startForegroundService(new Intent(c, PairService.class)); }

    @Override
    public void onCreate() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("pair", "Łączenie", NotificationManager.IMPORTANCE_HIGH));
        for (int old : new int[]{2, 4, 6, 7}) getSystemService(NotificationManager.class).cancel(old); // nic nie może zasłonić pola na kod
        startForeground(3, note("Czekam na okienko z kodem", "W Debugowaniu bezprzewodowym wybierz „Sparuj urządzenie za pomocą kodu”.", false));
        mdns = new AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING, (h, p) -> ui.post(() -> {
            if (busy || h == null || p <= 0) return;
            host = h.getHostAddress();
            port = p;
            show(note("Wpisz kod parowania", "6 cyfr z okienka w ustawieniach. Nie zamykaj go.", true));
        }));
        mdns.start();
        ui.postDelayed(() -> { if (!busy) stopSelf(); }, 10 * 60_000L);
        ui.postDelayed(() -> {
            if (!busy && port == 0) show(note("Nie widzisz tu pola na kod?", "Otwórz okienko z kodem i wpisz tu port oraz kod, np. 37123 123456. Port to liczba po dwukropku.", true));
        }, 60_000L);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        Bundle b = i == null ? null : RemoteInput.getResultsFromIntent(i);
        if (b == null) return START_NOT_STICKY;
        String raw = String.valueOf(b.getCharSequence("code")).trim();
        java.util.regex.Matcher both = java.util.regex.Pattern.compile("(\\d{4,5})\\D+(\\d{3}\\D?\\d{3})").matcher(raw);
        if (both.find()) { // telefon nie ogłosił okienka w sieci, więc użytkownik podał też port
            host = "127.0.0.1";
            port = Integer.parseInt(both.group(1));
            raw = both.group(2);
        }
        String code = raw.replaceAll("\\D", "");
        if (busy) return START_NOT_STICKY;
        if (code.length() != 6 || port == 0) {
            show(note("Kod ma 6 cyfr", port == 0 ? "Wpisz port i kod, np. 37123 123456." : "Wpisz go jeszcze raz.", true));
            return START_NOT_STICKY;
        }
        busy = true;
        show(note("Łączę…", "To potrwa kilka sekund.", false));
        Link.WORK.execute(() -> {
            String err = null;
            try {
                Link.pair(this, host, port, code);
            } catch (Throwable e) {
                android.util.Log.e("Chlodnik", "parowanie", e);
                err = "Kod nie zadziałał. Otwórz okienko z kodem jeszcze raz.";
            }
            if (err == null) try {
                Link.startModule(this);
            } catch (Throwable e) {
                android.util.Log.e("Chlodnik", "start modułu", e);
                err = "Sparowano, ale moduł nie wystartował. Otwórz Chłodnika i naciśnij „Uruchom”.";
            }
            String msg = err;
            ui.post(() -> {
                busy = false;
                if (msg != null && !Link.paired(this)) {
                    show(note("Nie udało się połączyć", msg, false));
                    return;
                }
                stopForeground(STOP_FOREGROUND_REMOVE);
                getSystemService(NotificationManager.class).notify(4, note(msg == null ? "Połączone. Stuknij, a uleczę telefon" : "Prawie gotowe",
                        msg == null ? "Reszta zrobi się sama." : msg, false));
                stopSelf();
            });
        });
        return START_NOT_STICKY;
    }

    private void show(Notification n) { getSystemService(NotificationManager.class).notify(3, n); }

    private Notification note(String title, String text, boolean input) {
        Notification.Builder b = new Notification.Builder(this, "pair").setSmallIcon(R.drawable.ic_stat).setGroup("laczenie")
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                ;
        // Stuknięcie w treść zamknęłoby okienko z kodem, więc przy wpisywaniu nic nie otwiera.
        if (!input) b.setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, HomeActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (input) {
            int f = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pi = PendingIntent.getForegroundService(this, 5, new Intent(this, PairService.class), f);
            b.addAction(new Notification.Action.Builder(null, "Wpisz kod", pi)
                    .addRemoteInput(new RemoteInput.Builder("code").setLabel("Kod parowania").build()).build());
        }
        return b.build();
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        try { mdns.stop(); } catch (RuntimeException ignored) { }
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
