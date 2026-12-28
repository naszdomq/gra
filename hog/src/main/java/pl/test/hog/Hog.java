package pl.test.hog;
public class Hog extends android.app.Activity {
    static volatile long x;
    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        // --ez net true: tylko sprawdza internet, bez grzania. Tryb trwa do zatrzymania apki, także po starcie zwykłą ikoną.
        if (Net.on || getIntent().getBooleanExtra("net", false)) {
            startForegroundService(new android.content.Intent(this, Net.class));
            return;
        }
        Thread t = new Thread(() -> { while (true) x++; });
        t.setDaemon(true);
        t.start();
        startService(new android.content.Intent(this, Work.class));
    }
    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("net", false)) startForegroundService(new android.content.Intent(this, Net.class));
    }
}
