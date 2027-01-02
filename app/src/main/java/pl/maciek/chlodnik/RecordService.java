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

/** Rusza sam, gdy wykryjemy grę, i trzyma Chłodnika z dala od niej: czyta tylko temperaturę, niczego nie zmienia. */
public class RecordService extends Service {
    static volatile boolean running;
    static volatile String game;
    private static final long STEP = 15_000;

    private HandlerThread thread;
    private Handler h;
    private final Lab.Rec rec = new Lab.Rec();
    private final Lab.Ladder ladder = new Lab.Ladder();
    private String label = "Gra";
    private int tick, level;
    private long away = -1, minute;
    private boolean gone, measuring, prepared;
    private final java.util.List<pl.maciek.chlodnik.core.Fps.Min> fps = new java.util.ArrayList<>();
    private volatile boolean done;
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

    private void prepare() {
        Game.release(this);
        prepared = Game.prepare(this);
        if (!Game.measure(this) || !Link.ping(this)) return;
        try {
            Link.call(this, 6000, "gra", "start");
            minute = SystemClock.elapsedRealtime();
            measuring = true;
        } catch (Exception ignored) { }
    }

    /** Czy gra zeszła z ekranu. Pytanie do modułu to odczyt jednego małego pliku, najwyżej raz na minutę. */
    private boolean left() {
        if (Usage.granted(this)) {
            String pkg = Usage.foreground(this);
            return pkg != null && !pkg.equals(game);
        }
        if (tick % 4 == 1 && Link.ready) try { gone = !Link.call(this, 4000, "gra", "wierzch", game).trim().equals("0"); } catch (Exception ignored) { }
        return gone;
    }

    private void frames(Diagnoser.Env e, long now) {
        if (!measuring || now - minute < 59_000) return;
        try {
            String[] r = Link.call(this, 8000, "gra", "minuta", game).trim().split(";");
            double sec = (now - minute) / 1000.0;
            minute = now;
            if (!r[0].equals("-1") && away < 0) fps.add(new pl.maciek.chlodnik.core.Fps.Min(Integer.parseInt(r[0]) / sec, e.temp, Integer.parseInt(r[1]), e.thermal));
        } catch (Exception x) {
            minute = now;
        }
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (done) return;
            h.postDelayed(this, STEP);
            boolean on = getSystemService(PowerManager.class).isInteractive();
            long now = SystemClock.elapsedRealtime();
            tick++;
            boolean out = !on || left();
            if (!out) away = -1; else if (away < 0) away = now;
            if (out && now - away > 180_000 || now - rec.start > 3 * 3600_000L && rec.samples > 0) {
                finish();
                return;
            }
            if (!on) return;
            Diagnoser.Env e = Engine.env(RecordService.this);
            if (!out) {
                rec.add(now, e.temp, e.watts, label, e.charging, e.mobile, e.signal, e.brightness);
                rec.status = Math.max(rec.status, e.thermal);
            }
            frames(e, now);
            warn(e, now);
        }
    };

    private void warn(Diagnoser.Env e, long now) {
        int l = ladder.step(e.temp, now);
        boolean up = l > level;
        level = l;
        if (!up) return;
        String plug = e.charging ? "Odłącz ładowarkę. " : "";
        if (l == 4) nm().notify(6, note("hot", "Przerwij grę, bateria ma " + Math.round(e.temp) + "°", plug + "Odłóż telefon w cień i zdejmij etui."));
    }

    private void finish() {
        if (done) return;
        done = true;
        h.removeCallbacksAndMessages(null);
        clean();
        if (measuring) try { Link.call(this, 6000, "gra", "koniec"); } catch (Exception ignored) { }
        if (!fps.isEmpty()) Game.save(this, label, fps);
        pl.maciek.chlodnik.core.Trial.Run t = new pl.maciek.chlodnik.core.Trial.Run();
        t.t = System.currentTimeMillis() / 1000; t.on = prepared; t.game = game == null ? "" : game; t.min = rec.minutes();
        t.charging = rec.charging > rec.samples * 0.2; t.mobile = rec.mobile > rec.samples / 2; t.from = rec.startTemp; t.rise = rec.peak - rec.startTemp;
        if (rec.samples > 0) Game.done(this, t);
        List<String> v = rec.verdict(label);
        String when = new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date());
        boolean enough = rec.samples >= 12; // gra otwarta na chwilę nie zasługuje na wynik ani powiadomienie
        if (enough || !Engine.prefs(this).contains("session")) Engine.prefs(this).edit().putString("session", when + "  " + label + "\n" + String.join("\n", v)).apply();
        if (enough) Engine.log(this, String.format(new Locale("pl"), "%s %.0f min, najwyżej %.1f°", label, rec.minutes(), rec.peak));
        StringBuilder text = new StringBuilder();
        for (String s : fps.size() < 4 ? v : Game.result(this)) if (s.startsWith("!") || fps.size() >= 4) text.append(text.length() > 0 ? "\n" : "").append(s.startsWith("!") ? s.substring(1) : s);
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
