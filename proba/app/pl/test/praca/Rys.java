package pl.test.praca;
import android.view.Surface;
/** Inny proces rysuje do TextureView apki, jak aparat albo dekoder filmu. */
public class Rys extends android.app.Service {
  public android.os.IBinder onBind(android.content.Intent i){return null;}
  public int onStartCommand(android.content.Intent i,int f,int d){
    Surface s=i.getParcelableExtra("s",Surface.class);
    new Thread(()->{int n=0;while(true)try{android.graphics.Canvas c=s.lockCanvas(null);c.drawColor(0xff000000|n*999);s.unlockCanvasAndPost(c);if(++n%60==0)android.util.Log.i("PRACA","rys "+n);Thread.sleep(33);}catch(Throwable t){android.util.Log.i("PRACA","rys BLAD po "+n+" "+t);return;}}).start();
    return START_NOT_STICKY;}
}
