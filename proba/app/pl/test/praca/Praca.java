package pl.test.praca;
import android.app.Activity;import android.content.*;import android.graphics.*;import android.os.*;import android.view.*;import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
public class Praca extends Activity {
  static final AtomicLong units=new AtomicLong(); static volatile double sink; static boolean on;
  final ArrayList<Long> gaps=new ArrayList<>(), lat=new ArrayList<>(); long last,t0;
  static String q(ArrayList<Long> l){if(l.isEmpty())return "brak";Collections.sort(l);int n=l.size();return l.get(n/2)+"/"+l.get(n*95/100)+"/"+l.get(n-1);}
  protected void onCreate(Bundle b){super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if(getIntent().hasExtra("rys")){
      TextureView v=new TextureView(this);setContentView(v);
      v.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
        public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){s.setDefaultBufferSize(320,320);startService(new Intent(Praca.this,Rys.class).putExtra("s",new Surface(s)));}
        public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){} public boolean onSurfaceTextureDestroyed(SurfaceTexture s){return true;} public void onSurfaceTextureUpdated(SurfaceTexture s){}});
    } else {
      View v=new View(this){float a;Paint p=new Paint();protected void onDraw(Canvas c){long n=SystemClock.uptimeMillis();if(last>0)gaps.add(n-last);last=n;c.drawColor(-1);p.setColor(0xff3366cc);a=(a+9)%getWidth();c.drawCircle(a,600,80,p);postInvalidateOnAnimation();}};
      setContentView(v);
    }
    if(!on){on=true;for(int i=0;i<getIntent().getIntExtra("w",3);i++){Thread t=new Thread(()->{double[] x=new double[4096];Arrays.fill(x,1.1);while(true){double s=0;for(int k=0;k<25;k++)for(int j=0;j<4096;j++)s+=x[j]*x[(j*7)&4095];sink=s;units.incrementAndGet();}},"silnik"+i);t.start();}}
    startService(new Intent(this,Tlo.class));t0=SystemClock.uptimeMillis();
    registerReceiver(new BroadcastReceiver(){public void onReceive(Context c,Intent i){long n=SystemClock.uptimeMillis(),d=n-t0;
      android.util.Log.i("PRACA",i.getStringExtra("n")+" pid="+android.os.Process.myPid()+" s="+d/1000.0+" praca/s="+units.getAndSet(0)*1000/Math.max(1,d)+" klatki/s="+gaps.size()*1000/Math.max(1,d)+" przerwa_klatek="+q(gaps)+" dotkniec="+lat.size()+" opoznienie_dotyku="+q(lat));
      gaps.clear();lat.clear();last=0;t0=n;}},new IntentFilter("pl.test.praca.D"),Context.RECEIVER_EXPORTED);
  }
  public boolean dispatchTouchEvent(MotionEvent e){if(e.getActionMasked()==0)lat.add(SystemClock.uptimeMillis()-e.getEventTime());return true;}
}
