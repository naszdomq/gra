package pl.test.hog;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.Service;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;
import android.widget.TextView;

import java.io.OutputStream;
import java.net.Socket;

/**
 * Praca w tle na różne sposoby: am start -n pl.test.hog/.Tlo --es tryb zwykla --ei ile 40 [--ei mb 150] [--ez znak true] [--ez pozniej true]
 * zwykla: sam wątek, bez usługi. zadanie: zadanie systemowe (stopień 250, więc „am kill" go nie rusza). lepka: usługa, którą system wznawia.
 * dane: usługa pierwszoplanowa dataSync. dzwiek: usługa z muzyką i sesją. gra: słychać ją, ale nie ma usługi ani sesji. wyciszona: dźwięk z głośnością zero.
 * budzik: wstaje sama co 20 s. wysyla: wysyła dane bez usługi. okienko: małe okienko. Każdy krok zapisuje w logcacie „HOGTLO: …".
 */
public class Tlo extends Activity {
    static volatile long x, koniec;
    static volatile int ile;
    private static Thread praca;
    private static byte[][] pamiec = new byte[0][];
    private static MediaSession sesja;

    static void log(Context c, String s) { Log.i("HOGTLO", s + " " + c.getPackageName() + " " + android.os.Process.myPid()); }

    /** Tyle procent rdzenia; ms = 0 oznacza bez końca. */
    static synchronized void pracuj(int procent, long ms) {
        ile = procent;
        koniec = ms == 0 ? Long.MAX_VALUE : SystemClock.uptimeMillis() + ms;
        if (praca != null) return;
        praca = new Thread(() -> {
            for (int n = 0; ; n++) {
                boolean on = SystemClock.uptimeMillis() < koniec;
                long t = System.nanoTime() + (on ? ile : 0) * 1_000_000L; // na każde 100 ms
                while (System.nanoTime() < t) x++;
                byte[][] p = pamiec;
                if (on && p.length > 0) { byte[] b = p[n % p.length]; for (int i = 0; i < b.length; i += 4096) b[i]++; } // cała pamięć jest w użyciu, jak w prawdziwej apce
                SystemClock.sleep(on ? Math.max(1, 100 - ile) : 200);
            }
        });
        praca.setDaemon(true);
        praca.start();
    }

    /** Pamięć, którą da się spakować mniej więcej o połowę. */
    static void zajmij(int mb) {
        byte[][] p = new byte[mb][1 << 20];
        java.util.Random r = new java.util.Random(7);
        byte[] half = new byte[2048];
        for (byte[] b : p) for (int i = 0; i < b.length; i += 4096) { r.nextBytes(half); System.arraycopy(half, 0, b, i, 2048); }
        pamiec = p;
    }

    static Notification znak(Context c, String t) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("tlo", "Praca w tle", NotificationManager.IMPORTANCE_LOW));
        return new Notification.Builder(c, "tlo").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle(t).build();
    }

    private static void dzwiek(Context c, float glosnosc, boolean media) {
        AudioTrack a = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setBufferSizeInBytes(88200).setAudioFormat(new AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
        a.setVolume(glosnosc);
        a.play();
        new Thread(() -> { // ile naprawdę zagrało: pozycja głośnika i liczba dziur
            while (true) {
                android.util.Log.i("DZWIEK", SystemClock.elapsedRealtime() + " " + (a.getPlaybackHeadPosition() & 0xffffffffL) + " " + a.getUnderrunCount());
                SystemClock.sleep(50);
            }
        }).start();
        if (media) {
            sesja = new MediaSession(c.getApplicationContext(), "tło");
            sesja.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PAUSE).setState(PlaybackState.STATE_PLAYING, 0, 1).build());
            sesja.setActive(true);
        }
        Thread t = new Thread(() -> {
            short[] s = new short[4410];
            for (int i = 0; i < s.length; i++) s[i] = (short) (2000 * Math.sin(i * 2 * Math.PI * 440 / 44100));
            while (true) if (a.write(s, 0, s.length) <= 0) SystemClock.sleep(100);
        });
        t.setDaemon(true);
        t.start();
    }

    private static void wysylaj(String host, int port) {
        Thread t = new Thread(() -> {
            byte[] b = new byte[32_768];
            while (true) try (Socket s = new Socket(host, port)) {
                OutputStream o = s.getOutputStream();
                while (true) { o.write(b); SystemClock.sleep(100); }
            } catch (Exception e) {
                SystemClock.sleep(1000);
            }
        });
        t.setDaemon(true);
        t.start();
    }

    static void budzik(Context c, int procent) {
        Intent i = new Intent(c, Budzik.class).putExtra("ile", procent);
        c.getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 20_000,
                PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    static void zadanie(Context c, int id, long za) {
        c.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(id, new ComponentName(c, Zadanie.class)).setMinimumLatency(za).setOverrideDeadline(za + 1000)
                .setExtras(new android.os.PersistableBundle()).build());
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String tryb = String.valueOf(getIntent().getStringExtra("tryb"));
        int procent = getIntent().getIntExtra("ile", 40), mb = getIntent().getIntExtra("mb", 0);
        log(this, "start " + tryb + (b == null ? " od nowa" : " z zapisanym stanem"));
        TextView v = new TextView(this);
        v.setText("Tryb: " + tryb);
        v.setTextSize(24);
        v.setPadding(60, 300, 60, 60);
        setContentView(v);
        getSharedPreferences("tlo", 0).edit().putInt("ile", procent).commit();
        if (b != null) return;
        if (mb > 0) zajmij(mb);
        if (getIntent().getBooleanExtra("znak", false)) getSystemService(NotificationManager.class).notify(5, znak(this, "Zostań"));
        if (getIntent().getBooleanExtra("pozniej", false)) zadanie(this, 8, 30_000);
        switch (tryb) {
            case "zadanie": zadanie(this, 7, 0); break;
            case "lepka": startService(new Intent(this, Lepka.class).putExtra("ile", procent)); break;
            case "dane": startForegroundService(new Intent(this, Dane.class)); pracuj(procent, 0); break;
            case "dzwiek": startForegroundService(new Intent(this, Muzyka.class)); pracuj(procent, 0); break;
            case "gra": dzwiek(this, 1, false); pracuj(procent, 0); break;
            case "wyciszona": dzwiek(this, 0, false); pracuj(procent, 0); break;
            case "budzik": budzik(this, procent); break;
            case "wysyla": wysylaj(getIntent().getStringExtra("host"), getIntent().getIntExtra("port", 9009)); pracuj(procent, 0); break;
            case "okienko": v.postDelayed(() -> enterPictureInPictureMode(new PictureInPictureParams.Builder().build()), 1500); pracuj(procent, 0); break;
            default: pracuj(procent, 0);
        }
    }

    public static class Dane extends Service {
        @Override public IBinder onBind(Intent i) { return null; }
        int typ() { return ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC; }
        @Override public int onStartCommand(Intent i, int f, int id) {
            if (Build.VERSION.SDK_INT >= 29) startForeground(6, znak(this, "Usługa"), typ());
            return START_STICKY;
        }
    }

    public static class Muzyka extends Dane {
        @Override int typ() { return ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK; }
        @Override public int onStartCommand(Intent i, int f, int id) {
            if (sesja == null) dzwiek(this, 1, true);
            return super.onStartCommand(i, f, id);
        }
    }

    public static class Lepka extends Service {
        @Override public IBinder onBind(Intent i) { return null; }
        @Override public int onStartCommand(Intent i, int f, int id) {
            log(this, i == null ? "usluga wznowiona" : "usluga");
            pracuj(getSharedPreferences("tlo", 0).getInt("ile", 40), 0);
            return START_STICKY;
        }
    }

    public static class Budzik extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            log(c, "budzik");
            int n = i.getIntExtra("ile", 40);
            pracuj(n, 15_000);
            budzik(c, n);
        }
    }

    /** Jak wiadomość z internetu: adresowany wprost do apki. Dodatki: mb = zajmij pamięć, ile i ms = pracuj. */
    public static class Odbior extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            log(c, "odbior");
            if (i.getIntExtra("mb", 0) > 0 && pamiec.length == 0) zajmij(i.getIntExtra("mb", 0));
            if (i.getIntExtra("ile", 0) > 0) pracuj(i.getIntExtra("ile", 0), i.getIntExtra("ms", 0));
        }
    }

    public static class Zadanie extends JobService {
        @Override public boolean onStartJob(JobParameters p) {
            log(this, "zadanie " + p.getJobId());
            if (p.getJobId() != 7) return false;
            pracuj(getSharedPreferences("tlo", 0).getInt("ile", 40), 0);
            return true;
        }
        @Override public boolean onStopJob(JobParameters p) {
            log(this, "zadanie przerwane " + p.getJobId());
            koniec = 0;
            return false;
        }
    }
}
