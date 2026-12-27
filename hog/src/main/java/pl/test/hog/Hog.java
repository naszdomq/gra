package pl.test.hog;
public class Hog extends android.app.Activity {
    static volatile long x;
    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        Thread t = new Thread(() -> { while (true) x++; });
        t.setDaemon(true);
        t.start();
        startService(new android.content.Intent(this, Work.class));
    }
}
