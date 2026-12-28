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
    /** manual = kod podany razem z portem, czyli telefon nie ogłasza okienka i pole musi zostać. */
    private boolean busy, manual;
    /** Okienko zamknięto: stary port już nie działa, a nowe okienko dostanie inny. */
    private final Runnable gone = () -> {
        if (busy || port == 0) return; // komunikat o nieudanej próbie ma zostać
        port = 0;
        show(note("Czekam na okienko z kodem", "Okienko się zamknęło. Wybierz jeszcze raz „Sparuj urządzenie za pomocą kodu”.", false));
        hintLater();
    };
    private final Runnable hint = () -> {
        if (!busy && port == 0) show(note("Nie widzisz tu pola na kod?", "Otwórz okienko z kodem i wpisz tu port oraz kod, np. 37123 123456. Port to liczba po dwukropku.", true));
    };
    private final Runnable quit = new Runnable() {
        @Override public void run() { if (busy) ui.postDelayed(this, 60_000L); else stopSelf(); }
    };

    static void start(Context c) { c.startForegroundService(new Intent(c, PairService.class)); }

    @Override
    public void onCreate() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("pair", "Łączenie", NotificationManager.IMPORTANCE_HIGH));
        for (int old : new int[]{2, 4, 6, 7}) getSystemService(NotificationManager.class).cancel(old); // nic nie może zasłonić pola na kod
        try {
            startForeground(3, note("Czekam na okienko z kodem", "W Debugowaniu bezprzewodowym wybierz „Sparuj urządzenie za pomocą kodu”.", false));
        } catch (IllegalStateException e) { // system nie pozwolił wystartować z tła
            stopSelf();
            return;
        }
        mdns = new AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING, (h, p) -> ui.post(() -> {
            ui.removeCallbacks(gone);
            if (p <= 0) { // chwila zwłoki, bo ogłoszenie potrafi zniknąć i zaraz wrócić
                ui.postDelayed(gone, 2000);
                return;
            }
            if (h == null) return;
            boolean same = port == p;
            host = h.getHostAddress();
            port = p;
            manual = false;
            ui.removeCallbacks(hint);
            if (busy || same) return; // ten sam port: nie zamykamy pola, w którym ktoś już pisze
            show(note("Wpisz kod parowania", "6 cyfr z okienka w ustawieniach. Nie zamykaj go.", true));
        }));
        try {
            mdns.start();
        } catch (RuntimeException e) { // zostaje wpisanie portu i kodu ręcznie
            android.util.Log.w("Chlodnik", "szukanie okienka", e);
        }
        ui.postDelayed(quit, 10 * 60_000L);
        hintLater();
    }

    private void hintLater() {
        ui.removeCallbacks(hint);
        ui.postDelayed(hint, 60_000L);
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        Bundle b = i == null ? null : RemoteInput.getResultsFromIntent(i);
        if (b == null) return START_NOT_STICKY;
        String raw = String.valueOf(b.getCharSequence("code")).trim();
        java.util.regex.Matcher both = java.util.regex.Pattern.compile("(\\d{4,5})\\D+(\\d{3}\\D?\\d{3})").matcher(raw);
        if (busy) return START_NOT_STICKY;
        if (both.find()) { // telefon nie ogłosił okienka w sieci, więc użytkownik podał też port
            host = "127.0.0.1";
            port = Integer.parseInt(both.group(1));
            manual = true;
            raw = both.group(2);
        }
        String code = raw.replaceAll("\\D", "");
        ui.removeCallbacks(hint); // podpowiedź nie może podmienić pola w trakcie pisania
        if (code.length() != 6 || port == 0) {
            show(note("Kod ma 6 cyfr", port == 0 ? "Wpisz port i kod, np. 37123 123456." : "Wpisz go jeszcze raz.", true));
            return START_NOT_STICKY;
        }
        busy = true;
        show(note("Łączę…", "To potrwa kilka sekund.", false));
        String to = host;
        int at = port;
        port = 0; // każde okienko działa tylko raz
        ui.removeCallbacks(gone);
        Link.WORK.execute(() -> {
            String err = null;
            boolean joined = false; // Link.paired pamięta też poprzednie parowanie, więc tu nie wystarczy
            try {
                Link.pair(this, to, at, code);
                joined = true;
            } catch (Throwable e) {
                android.util.Log.e("Chlodnik", "parowanie", e);
                err = "Kod nie zadziałał. Otwórz okienko z kodem jeszcze raz.";
            }
            if (err == null) try {
                Link.startModule(this);
            } catch (Throwable e) {
                android.util.Log.e("Chlodnik", "start modułu", e);
                err = "Sparowano, ale pełny dostęp nie ruszył. Otwórz Chłodnika i włącz go jeszcze raz.";
            }
            String msg = err;
            boolean ok = joined;
            ui.post(() -> {
                busy = false;
                if (!ok) {
                    // Nowe okienko mogło się już pojawić w trakcie próby, wtedy pole na kod musi być od razu.
                    show(note("Nie udało się połączyć", msg + (manual ? " Wpisz nowy port i kod." : ""), manual || port != 0));
                    if (port == 0 && !manual) hintLater();
                    return;
                }
                stopForeground(STOP_FOREGROUND_REMOVE);
                getSystemService(NotificationManager.class).notify(4, note(msg == null ? "Połączone. Stuknij, a uleczę telefon" : "Prawie gotowe",
                        msg == null ? "Reszta zrobi się sama." : msg, false, msg == null));
                stopSelf();
            });
        });
        return START_NOT_STICKY;
    }

    private void show(Notification n) { getSystemService(NotificationManager.class).notify(3, n); }

    private Notification note(String title, String text, boolean input) { return note(title, text, input, false); }

    private Notification note(String title, String text, boolean input, boolean heal) {
        Notification.Builder b = new Notification.Builder(this, "pair").setSmallIcon(R.drawable.ic_stat).setGroup("laczenie")
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true);
        // Stuknięcie w treść zamknęłoby okienko z kodem, więc przy wpisywaniu nic nie otwiera.
        // Wracamy do tego samego kreatora, a nie do jego kopii nad ustawieniami.
        if (!input) b.setContentIntent(PendingIntent.getActivity(this, heal ? 4 : 3, new Intent(this, HomeActivity.class).putExtra("heal", heal)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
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
