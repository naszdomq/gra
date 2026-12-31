package pl.test.hog;
import android.app.*;
import android.content.*;
import android.media.*;
import android.os.*;
import android.util.Log;
/** Próba snu: gadatliwa apka w tle (budziki + sieć) albo muzyka w usłudze (dźwięk + sieć). */
public class Sen extends Activity {
    static void set(Context c, String k, long ms) {
        AlarmManager a = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, k.hashCode(), new Intent(c, B.class).setAction(k), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long t = SystemClock.elapsedRealtime() + ms;
        if (k.equals("clock")) a.setAlarmClock(new AlarmManager.AlarmClockInfo(System.currentTimeMillis() + ms, null), p);
        else if (k.equals("awi")) a.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, p);
        else a.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, p);
    }
    static String net() {
        try (java.net.Socket s = new java.net.Socket()) { s.connect(new java.net.InetSocketAddress("10.0.2.2", 8899), 3000); return "ok"; }
        catch (Exception e) { return "brak"; }
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getIntent().getBooleanExtra("muzyka", false)) startForegroundService(new Intent(this, M.class));
        else { set(this, "exact", 20_000); set(this, "awi", 60_000); }
        long k = getIntent().getIntExtra("clock", 0);
        if (k > 0) set(this, "clock", k * 1000L);
        finish();
    }
    public static class B extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            String k = i.getAction();
            if (k.equals("exact")) set(c, k, 20_000);
            if (k.equals("awi")) set(c, k, 60_000);
            PendingResult r = goAsync();
            new Thread(() -> { Log.i("SEN", "budzik " + k + " siec " + net()); r.finish(); }).start();
        }
    }
    public static class M extends Service {
        volatile boolean on = true;
        @Override public IBinder onBind(Intent i) { return null; }
        @Override public void onDestroy() { on = false; }
        @Override public int onStartCommand(Intent i, int f, int id) {
            getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("m", "m", NotificationManager.IMPORTANCE_LOW));
            startForeground(5, new Notification.Builder(this, "m").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("m").build());
            getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sen:muzyka").acquire();
            new Handler(Looper.getMainLooper()).postDelayed(() -> { set(this, "clock", 40_000); Log.i("SEN", "ustawiony clock"); }, 130_000);
            new Thread(() -> {
                int r = 48000; AudioTrack t = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(r).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(r).build();
                t.play(); short[] s = new short[r / 10]; for (int j = 0; j < s.length; j++) s[j] = (short) (800 * Math.sin(j * .06));
                long n = SystemClock.elapsedRealtime();
                while (on) { t.write(s, 0, s.length); if (SystemClock.elapsedRealtime() - n > 10_000) { n = SystemClock.elapsedRealtime(); int h = t.getPlaybackHeadPosition() / r; int u = t.getUnderrunCount(); new Thread(() -> Log.i("SEN", "muzyka " + h + " s, zaciecia " + u + ", siec " + net())).start(); } }
            }).start();
            return START_NOT_STICKY;
        }
    }
}
