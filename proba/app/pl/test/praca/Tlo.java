package pl.test.praca;
public class Tlo extends android.app.Service {
  public android.os.IBinder onBind(android.content.Intent i){return null;}
  public int onStartCommand(android.content.Intent i,int f,int d){return START_NOT_STICKY;}
}
