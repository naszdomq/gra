package pl.test.hog;
public class Work extends android.app.Service {
    @Override public android.os.IBinder onBind(android.content.Intent i) { return null; }
    @Override public int onStartCommand(android.content.Intent i, int f, int id) { return START_NOT_STICKY; }
}
