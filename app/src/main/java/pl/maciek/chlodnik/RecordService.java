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

/** Nagrywa, co się dzieje podczas gry lub zwykłego używania, a w grze stopniowo chłodzi telefon. */
public class RecordService extends Service {
    static volatile boolean running;
    static volatile String gameLabel, game;
    private static final long STEP = 5000;

    private HandlerThread thread;
    private Handler h;
    private final Lab.Rec rec = new Lab.Rec();
    private final Lab.Ladder ladder = new Lab.Ladder();
    private int tick, level;
    private long away = -1, tried;
    private final long began = SystemClock.elapsedRealtime();
    private volatile boolean done;
    private boolean front;
    /** Gra, której nagranie użytkownik sam zakończył. Nie zaczynamy od nowa, dopóki z niej nie wyjdzie. */
    static volatile String skip;

    static void start(Context c, String game) {
        c.startForegroundService(new Intent(c, RecordService.class).putExtra("game", game));
    }

    @Override
    public void onCreate() {
        running = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("rec", "Nagrywanie i tryb gry", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel("hot", "Ostrzeżenie w grze", NotificationManager.IMPORTANCE_HIGH));
        try {
            startForeground(5, note("rec", "Nagrywam, co grzeje telefon", "Używaj telefonu normalnie."));
        } catch (IllegalStateException e) {
            done = true;
            clean();
            stopSelf();
        }
        thread = new HandlerThread("nagrywanie");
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
            gameLabel = game == null ? null : Engine.label(this, game);
            h.removeCallbacksAndMessages(null);
            h.post(() -> {
                if (game != null) prepare();
                h.post(loop);
            });
        }
        return START_STICKY;
    }

    private void shield() {
        if (Usage.granted(this) && Engine.prefs(this).getBoolean("shield_game", true) && !done) Shield.raise(this, "gra");
        if (done) Shield.drop(this, "gra");
    }

    private void clean() {
        Shield.drop(this, "gra");
        running = false;
        Context app = getApplicationContext();
        Link.WORK.execute(() -> {
            if (!running) Tweaks.off(app, "cisza"); // internet wraca od razu, nawet gdy trwa chłodzenie
            Restore.guarded(app);
        });
    }

    private void prepare() {
        Restore.dim(this, Cool.active(this) ? 0.5 : 0.8);
        // Z pełnym dostępem odcina internet moduł, bez niego robi to lokalna tarcza.
        if (!Link.ping(this)) { shield(); return; }
        try { Link.call(this, 15_000, "killall"); } catch (Exception ignored) { }
        Tweaks.off(this, "goraczka"); // gra nie może dostać sztucznego sygnału przegrzania
        // Bez dostępu do użycia nie wiem, kiedy wychodzisz z gry, więc nie odcinam wtedy internetu.
        for (String id : Usage.granted(this) ? new String[]{"cisza", "skany"} : new String[]{"skany"}) if (Tweaks.useful(this, id)) Tweaks.on(this, id);
    }

    /** Musi zadziałać przed uruchomieniem gry, więc woła to ekran główny. Wątek roboczy. */
    static String strong(Context c, String game) {
        if (!Engine.prefs(c).getBoolean("strong", false) || !Link.ping(c)) return "";
        Restore.p(c).edit().putString("game", game).commit();
        try {
            String r = Link.call(c, 15_000, "gameset", game);
            return r.contains("60") ? "" : "Telefon nie przyjął limitu 60 klatek.";
        } catch (Exception e) {
            return "Telefon nie przyjął limitu 60 klatek.";
        }
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (done) return;
            h.postDelayed(this, STEP);
            boolean on = getSystemService(PowerManager.class).isInteractive();
            long now = SystemClock.elapsedRealtime();
            String pkg = Usage.foreground(RecordService.this);
            boolean gone = !on || (game != null && pkg != null && !pkg.equals(game));
            if (!gone) away = -1; else if (away < 0) away = now;
            // Wyjście z gry choć na chwilę, np. do banku: internet dla wszystkich wraca od razu.
            if (game != null && !gone && pkg != null) front = true;
            if (game != null) {
                // Zanim gra się wczyta, na ekranie jest jeszcze Chłodnik, więc "wyjście" liczy się dopiero potem.
                if (gone && (front || now - began > 20_000) || Tweaks.active(RecordService.this, "cisza")) Shield.drop(RecordService.this, "gra");
                else if (!gone && pkg != null && !Link.ready) shield();
            }
            if (game != null && gone && (front || now - began > 20_000) && Tweaks.active(RecordService.this, "cisza")) Tweaks.off(RecordService.this, "cisza");
            else if (game != null && !gone && pkg != null && Link.ready && tick > 3 && !Tweaks.active(RecordService.this, "cisza")
                    && now - tried > 60_000 && Tweaks.useful(RecordService.this, "cisza")) {
                tried = now;
                Tweaks.on(RecordService.this, "cisza");
            }
            if ((gone && now - away > (game != null ? 180_000 : 900_000)) || now - rec.start > 3 * 3600_000L && rec.samples > 0) {
                finish();
                return;
            }
            if (!on) return;
            Diagnoser.Env e = Engine.env(RecordService.this);
            if (game == null || !gone) {
                String name = pkg != null ? Engine.label(RecordService.this, pkg) : game != null ? gameLabel : "Telefon ogółem";
                rec.add(now, e.temp, e.watts, name, e.charging, e.mobile, e.signal, e.brightness);
                rec.status = Math.max(rec.status, e.thermal);
                if (tick % 12 == 6 && Link.ready || tick % 24 == 3 && Tweaks.active(RecordService.this, "cisza") && Link.ping(RecordService.this)) Engine.sampleInto(RecordService.this, rec);
            }
            tick++;
            if (game != null) cool(e, now);
            if (tick % 6 == 1) nm().notify(5, note("rec", String.format(new Locale("pl"), "%s: %.0f°", game != null ? gameLabel : "Nagrywam", e.temp),
                    game == null ? "Używaj telefonu normalnie." : !Link.ready && !Shield.running() && !Engine.prefs(RecordService.this).getBoolean("dim", false) ? "Tylko mierzę. Chłodzenie wymaga pełnego dostępu." : level == 0 ? "Temperatura w normie." : level >= 3 && Link.ready || Engine.prefs(RecordService.this).getBoolean("dim", false) ? "Chłodzenie, stopień " + level + "."
                            : "Bateria się nagrzewa. Po meczu ustaw w grze mniej klatek."));
        }
    };

    private void cool(Diagnoser.Env e, long now) {
        int l = ladder.step(e.temp, now);
        if (l == level) return;
        boolean up = l > level;
        level = l;
        Restore.dim(this, Math.min(Cool.active(this) ? 0.5 : 1, new double[]{0.8, 0.7, 0.55, 0.45, 0.35}[l]));
        if (!up) return;
        if (l >= 3 && !e.charging && !e.saver && Link.ready) Engine.fix(this, Diagnoser.Fix.SAVER, null, null);
        String plug = e.charging ? "Odłącz ładowarkę. " : "";
        if (l == 4) nm().notify(6, note("hot", "Przerwij grę, bateria ma " + Math.round(e.temp) + "°", plug + "Odłóż telefon w cień i zdejmij etui."));
        else if (l == 3) nm().notify(6, note("hot", "Bateria ma " + Math.round(e.temp) + "°", plug + "Dokończ mecz i zrób 10 minut przerwy."));
        else if (l == 2 || e.charging) nm().notify(6, note("hot", "Telefon się nagrzewa", plug + "Po meczu ustaw w grze mniej klatek i niższe efekty."));
    }

    private void finish() {
        if (done) return;
        done = true;
        h.removeCallbacksAndMessages(null);
        clean();
        List<String> v = rec.verdict(gameLabel);
        String when = new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date());
        Engine.prefs(this).edit().putString("session", when + (gameLabel != null ? "  " + gameLabel : "") + "\n" + String.join("\n", v)).apply();
        if (rec.samples >= 12) Engine.log(this, String.format(new Locale("pl"), "%s %.0f min, najwyżej %.1f°", gameLabel != null ? gameLabel : "Nagranie", rec.minutes(), rec.peak));
        String first = v.get(0).substring(1);
        for (String s : v) if (s.startsWith("!")) { first = s.substring(1); break; }
        nm().notify(7, note("hot", "Raport gotowy", first));
        stopSelf();
    }

    private NotificationManager nm() { return getSystemService(NotificationManager.class); }

    private Notification note(String ch, String title, String text) {
        boolean live = ch.equals("rec");
        Notification.Builder b = new Notification.Builder(this, ch).setSmallIcon(R.drawable.ic_stat).setGroup(ch).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setOngoing(live).setAutoCancel(!live)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (live) b.addAction(new Notification.Action.Builder(null, "Zakończ i pokaż raport",
                PendingIntent.getService(this, 8, new Intent(this, RecordService.class).putExtra("stop", true), PendingIntent.FLAG_IMMUTABLE)).build());
        return b.build();
    }

    @Override
    public void onDestroy() {
        done = true;
        Shield.drop(this, "gra");
        running = false;
        gameLabel = game = null;
        thread.quitSafely();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
