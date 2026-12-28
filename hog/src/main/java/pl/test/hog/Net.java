package pl.test.hog;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

import java.net.InetSocketAddress;
import java.net.Socket;

/** Co 2 sekundy naprawdę łączy się z internetem i zapisuje w logcacie "HOGNET: ok|fail pakiet". */
public class Net extends Service {
    static volatile boolean on;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("net", "Test sieci", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "net").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Test sieci").build());
        if (!on) {
            on = true;
            Thread t = new Thread(() -> {
                while (on) {
                    // Same adresy IP: zapytanie o nazwę mogłoby odpowiedzieć z pamięci albo długo wisieć.
                    boolean ok = open("8.8.8.8", 53) || open("1.1.1.1", 443);
                    Log.i("HOGNET", (ok ? "ok " : "fail ") + getPackageName());
                    try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                }
            });
            t.setDaemon(true);
            t.start();
        }
        return START_STICKY;
    }

    private static boolean open(String host, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 1500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override public void onDestroy() { on = false; }
}
