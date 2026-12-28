package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Lab;

/** Rusza sam, gdy wykryjemy grę: odcina internet zbędnym apkom, ostrzega przed upałem i mówi po grze, co grzało. */
public class RecordService extends Service {
    static volatile boolean running;
    static volatile String game;
    private static final long STEP = 5000;

    private HandlerThread thread;
    private Handler h;
    private final Lab.Rec rec = new Lab.Rec();
    private final Lab.Ladder ladder = new Lab.Ladder();
    private String label = "Gra";
    private int tick, level;
    private long away = -1, tried;
    private final long began = SystemClock.elapsedRealtime();
    private volatile boolean done;
    private boolean front;
    /** Gra, przy której użytkownik sam zakończył pilnowanie. Nie zaczynamy od nowa, dopóki z niej nie wyjdzie. */
    static volatile String skip;

    static void start(Context c, String game) {
        c.startForegroundService(new Intent(c, RecordService.class).putExtra("game", game));
    }

    @Override
    public void onCreate() {
        running = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("rec", "Pilnowanie w grze", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel("hot", "Ostrzeżenie w grze", NotificationManager.IMPORTANCE_HIGH));
        try {
            startForeground(5, note("rec", "Pilnuję telefonu w grze", "Graj normalnie."));
        } catch (IllegalStateException e) {
            done = true;
            clean();
            stopSelf();
        }
        thread = new HandlerThread("gra");
        thread.start();
        h = new Handler(thread.getLooper());
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i == null) { // system ubił usługę: tylko sprzątamy
            clean();
            stopSelf();
            return START_STICKY;
        }
        if (i.getBooleanExtra("stop", false)) {
            skip = game;
            h.post(this::finish);
            return START_STICKY;
        }
        if (!done && rec.samples == 0 && tick == 0) {
            game = i.getStringExtra("game");
            label = Engine.label(this, game);
            h.removeCallbacksAndMessages(null);
            h.post(this::prepare);
            h.post(loop);
        }
        return START_STICKY;
    }

    private void clean() {
        running = false;
        Context app = getApplicationContext();
        Link.WORK.execute(() -> {
            if (!running) Tweaks.off(app, "cisza"); // internet wraca od razu, nawet gdy trwa chłodzenie
            Restore.guarded(app);
        });
    }

    /** Gra uruchamia się tu tylko przy dostępie do użycia, więc zawsze wiem, kiedy z niej wychodzisz. */
    private void prepare() {
        if (Link.ping(this)) for (String id : new String[]{"cisza", "skany"}) if (Tweaks.useful(this, id)) Tweaks.on(this, id);
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (done) return;
            h.postDelayed(this, STEP);
            boolean on = getSystemService(PowerManager.class).isInteractive();
            long now = SystemClock.elapsedRealtime();
            String pkg = Usage.foreground(RecordService.this);
            boolean gone = !on || pkg != null && !pkg.equals(game);
            if (!gone) away = -1; else if (away < 0) away = now;
            if (!gone && pkg != null) front = true;
            boolean quiet = Tweaks.active(RecordService.this, "cisza");
            // Wyjście z gry choć na chwilę, np. do banku: internet dla wszystkich wraca od razu.
            if (gone && quiet && (front || now - began > 20_000)) Tweaks.off(RecordService.this, "cisza");
            else if (!gone && pkg != null && Link.ready && tick > 3 && !quiet && now - tried > 60_000 && Tweaks.useful(RecordService.this, "cisza")) {
                tried = now;
                Tweaks.on(RecordService.this, "cisza");
            }
            if (gone && now - away > 180_000 || now - rec.start > 3 * 3600_000L && rec.samples > 0) {
                finish();
                return;
            }
            if (!on) return;
            Diagnoser.Env e = Engine.env(RecordService.this);
            if (!gone) {
                rec.add(now, e.temp, e.watts, label, e.charging, e.mobile, e.signal, e.brightness);
                rec.status = Math.max(rec.status, e.thermal);
                if (tick % 12 == 6 && Link.ready || tick % 24 == 3 && Tweaks.active(RecordService.this, "cisza") && Link.ping(RecordService.this)) Engine.sampleInto(RecordService.this, rec);
            }
            tick++;
            warn(e, now);
            if (tick % 6 == 1) nm().notify(5, note("rec", String.format(new Locale("pl"), "%s: %.0f°", label, e.temp), level == 0 ? "Temperatura w normie." : "Telefon się nagrzewa. Po meczu zrób przerwę."));
        }
    };

    private void warn(Diagnoser.Env e, long now) {
        int l = ladder.step(e.temp, now);
        boolean up = l > level;
        level = l;
        if (!up) return;
        String plug = e.charging ? "Odłącz ładowarkę. " : "";
        if (l == 4) nm().notify(6, note("hot", "Przerwij grę, bateria ma " + Math.round(e.temp) + "°", plug + "Odłóż telefon w cień i zdejmij etui."));
        else if (l == 3) nm().notify(6, note("hot", "Bateria ma " + Math.round(e.temp) + "°", plug + "Dokończ mecz i zrób 10 minut przerwy."));
        else if (l == 2 || e.charging) nm().notify(6, note("hot", "Telefon się nagrzewa", plug + "Po meczu zrób przerwę i zdejmij etui."));
    }

    private void finish() {
        if (done) return;
        done = true;
        h.removeCallbacksAndMessages(null);
        clean();
        List<String> v = rec.verdict(label);
        String when = new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date());
        boolean enough = rec.samples >= 12; // gra otwarta na chwilę nie zasługuje na wynik ani powiadomienie
        if (enough || !Engine.prefs(this).contains("session")) Engine.prefs(this).edit().putString("session", when + "  " + label + "\n" + String.join("\n", v)).apply();
        if (enough) Engine.log(this, String.format(new Locale("pl"), "%s %.0f min, najwyżej %.1f°", label, rec.minutes(), rec.peak));
        StringBuilder text = new StringBuilder();
        for (String s : v) if (s.startsWith("!")) text.append(text.length() > 0 ? "\n" : "").append(s.substring(1));
        if (enough) nm().notify(7, note("hot", "Po grze: " + label, text.length() > 0 ? text.toString() : v.get(0).substring(1)));
        stopSelf();
    }

    private NotificationManager nm() { return getSystemService(NotificationManager.class); }

    private Notification note(String ch, String title, String text) {
        boolean live = ch.equals("rec");
        Notification.Builder b = new Notification.Builder(this, ch).setSmallIcon(R.drawable.ic_stat).setGroup(ch).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setOngoing(live).setAutoCancel(!live)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, live ? HomeActivity.class : HeatActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (live) b.addAction(new Notification.Action.Builder(null, "Zakończ pilnowanie",
                PendingIntent.getService(this, 8, new Intent(this, RecordService.class).putExtra("stop", true), PendingIntent.FLAG_IMMUTABLE)).build());
        return b.build();
    }

    @Override
    public void onDestroy() {
        done = true;
        running = false;
        game = null;
        thread.quitSafely();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
