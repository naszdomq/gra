package pl.test.hog;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.net.*;
/** Proba oddechu: krotkie polaczenia, stale polaczenie i zadania sieciowe. */
public class Net extends Service {
    static volatile boolean on;
    @Override public IBinder onBind(Intent i) { return null; }
    static void log(String s) { Log.i("HOGNET", s); }
    static boolean send(Context c, String kind, int n) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new InetSocketAddress("10.0.2.2", 9000), 1500); s.setSoTimeout(1500);
            s.getOutputStream().write((c.getPackageName() + " " + kind + " " + n + "\n").getBytes());
            return s.getInputStream().read() >= 0;
        } catch (Exception e) { return false; }
    }
    interface R { void run(int n) throws Exception; }
    static void every(long ms, R r) {
        Thread t = new Thread(() -> { for (int n = 0; ; n++) { try { r.run(n); } catch (Exception e) { log("blad " + e); } SystemClock.sleep(ms); } });
        t.setDaemon(true); t.start();
    }
    @Override public int onStartCommand(Intent i, int f, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("net", "Test sieci", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "net").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Test sieci").build());
        if (on) return START_STICKY;
        on = true;
        boolean g = getPackageName().endsWith("gra");
        Context c = getApplicationContext();
        every(g ? 11000 : 7000, n -> { if (!send(c, "krotkie", n)) log("fail krotkie"); });
        // stale polaczenie: serwer potwierdza kazda linie
        Thread t = new Thread(() -> { int n = 0; while (true) {
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new InetSocketAddress("10.0.2.2", 9001), 1500);
                log("stale POLACZONE");
                s.getOutputStream().write((getPackageName() + " stale-nowe 0\n").getBytes());
                while (true) { s.getOutputStream().write((getPackageName() + " stale " + n++ + "\n").getBytes()); SystemClock.sleep(g ? 13000 : 9000); }
            } catch (Exception e) { log("stale ZERWANE " + e); SystemClock.sleep(2000); }
        } });
        t.setDaemon(true); t.start();
        JobScheduler js = c.getSystemService(JobScheduler.class);
        every(20000, n -> { if (js.getPendingJob(77) == null) js.schedule(new JobInfo.Builder(77, new ComponentName(c, Zad.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build()); });
        c.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            @Override public void onBlockedStatusChanged(Network x, boolean b) { log("zablokowana=" + b); }
        });
        return START_STICKY;
    }
    public static class Zad extends JobService {
        static int n;
        @Override public boolean onStartJob(JobParameters p) {
            new Thread(() -> { boolean ok = send(this, "zadanie", n++); if (!ok) log("fail zadanie"); jobFinished(p, false); }).start();
            return true;
        }
        @Override public boolean onStopJob(JobParameters p) { return false; }
    }
}
