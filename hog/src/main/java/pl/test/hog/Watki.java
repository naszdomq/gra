package pl.test.hog;

import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;

/** Wątki o podanych nazwach i obciążeniu: --es co "bytevc1_dec_0=100,HeapTask=30" --ei spiace 400. Usługa Push robi to samo w procesie :push. */
public class Watki extends android.app.Activity {
    static volatile long x;

    static void run(String all, int idle) {
        if (all != null) for (String s : all.split(",")) {
            int busy = Integer.parseInt(s.split("=")[1]);
            Thread t = new Thread(() -> {
                while (true) {
                    long end = SystemClock.elapsedRealtime() + busy;
                    while (SystemClock.elapsedRealtime() < end) for (int i = 0; i < 1000; i++) x++;
                    if (busy < 100) SystemClock.sleep(100 - busy);
                }
            }, s.split("=")[0]);
            t.setDaemon(true);
            t.start();
        }
        for (int i = 0; i < idle; i++) {
            Thread t = new Thread(null, () -> SystemClock.sleep(3600_000), "spi " + i, 65536);
            t.setDaemon(true);
            t.start();
        }
    }

    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        run(getIntent().getStringExtra("co"), getIntent().getIntExtra("spiace", 0));
        startService(new Intent(this, Work.class)); // po wyjściu na pulpit dalej pracuje
        if (getIntent().hasExtra("push")) startService(new Intent(this, Push.class).putExtra("co", getIntent().getStringExtra("push")));
    }

    public static class Push extends android.app.Service {
        @Override public IBinder onBind(Intent i) { return null; }
        @Override public int onStartCommand(Intent i, int f, int id) { run(i.getStringExtra("co"), 0); return START_NOT_STICKY; }
    }
}
