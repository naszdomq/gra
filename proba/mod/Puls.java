import android.os.*;import android.view.*;import java.io.*;import java.lang.reflect.*;import java.nio.file.*;
/** pid praca_ms sen_ms sekundy dotyk_co_ms tryb(binder|exec|nic) budz_ms */
public class Puls {
  static IBinder am;static Method sh;static FileDescriptor nul;static Object wait=new Object();static volatile long free;
  static void am(boolean ex,String... a)throws Exception{
    if(ex){String[] c=new String[a.length+2];c[0]="cmd";c[1]="activity";System.arraycopy(a,0,c,2,a.length);java.lang.Process p=new ProcessBuilder(c).redirectErrorStream(true).start();p.getInputStream().readAllBytes();p.waitFor();return;}
    sh.invoke(am,nul,nul,nul,a,null,new ResultReceiver(null));}
  static long cpu(String pid){try{String s=new String(Files.readAllBytes(Paths.get("/proc/"+pid+"/stat")));String[] f=s.substring(s.lastIndexOf(')')+2).split(" ");return (Long.parseLong(f[11])+Long.parseLong(f[12]))*10;}catch(Exception e){return -1;}}
  static long[] all()throws Exception{String[] f=Files.readAllLines(Paths.get("/proc/stat")).get(0).trim().split("\\s+");long s=0;for(int i=1;i<9;i++)s+=Long.parseLong(f[i]);return new long[]{s,s-Long.parseLong(f[4])-Long.parseLong(f[5])};}
  public static void main(String[] x)throws Exception{
    String pid=x[0];int run=Integer.parseInt(x[1]),sleep=Integer.parseInt(x[2]),tap=Integer.parseInt(x[4]),wake=Integer.parseInt(x[6]);boolean ex=x[5].equals("exec"),no=x[5].equals("nic");
    am=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"activity");
    for(Method m:IBinder.class.getMethods())if(m.getName().equals("shellCommand"))sh=m;
    nul=new FileOutputStream("/dev/null").getFD();
    String ss=x[7];long end=SystemClock.uptimeMillis()+Integer.parseInt(x[3])*1000L,t0=SystemClock.uptimeMillis();
    long a0=cpu(pid),s0=cpu(ss),m0=android.os.Process.getElapsedCpuTime();long[] g0=all();
    if(tap>0){Thread t=new Thread(()->{try{
      Object im;Class<?> k;try{k=Class.forName("android.hardware.input.InputManagerGlobal");im=k.getMethod("getInstance").invoke(null);}catch(Throwable e){k=Class.forName("android.hardware.input.InputManager");im=k.getMethod("getInstance").invoke(null);}
      Method inj=k.getMethod("injectInputEvent",InputEvent.class,int.class);
      while(SystemClock.uptimeMillis()<end-600){Thread.sleep(tap+(long)(Math.random()*200));long n=SystemClock.uptimeMillis();
        MotionEvent d=MotionEvent.obtain(n,n,0,500,1200,0);d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        if(wake>0)synchronized(wait){free=n+wake;wait.notifyAll();}
        inj.invoke(im,d,0);MotionEvent u=MotionEvent.obtain(n,n+30,1,500,1200,0);u.setSource(InputDevice.SOURCE_TOUCHSCREEN);inj.invoke(im,u,0);}
      }catch(Throwable e){System.out.println("dotyk BLAD "+(e.getCause()!=null?e.getCause():e));}});t.setDaemon(true);t.start();}
    int n=0;long call=0,frozen=0;File p=new File("/proc/"+pid);String kon="ok";
    try{while(SystemClock.uptimeMillis()<end){
      if(!p.exists()){kon="ZNIKNELA po "+(SystemClock.uptimeMillis()-t0)+" ms";break;}
      if(no){Thread.sleep(100);continue;}
      long f=free-SystemClock.uptimeMillis();if(f>0){Thread.sleep(f);continue;}
      long c0=System.nanoTime();am(ex,"freeze",pid);long c1=System.nanoTime();
      synchronized(wait){if(free<=SystemClock.uptimeMillis())wait.wait(sleep);}
      long c2=System.nanoTime();am(ex,"unfreeze",pid);long c3=System.nanoTime();
      call+=c1-c0+c3-c2;frozen+=c3-c1;n++;
      Thread.sleep(run);}}
    finally{if(p.exists()&&!no)am(ex,"unfreeze",pid);}
    double d=SystemClock.uptimeMillis()-t0;long[] g=all();
    System.out.printf(java.util.Locale.ROOT,"  modul: %s cykli=%d apka=%.0f%% system_server=%.1f%% modul=%.1f%% caly_procesor=%.0f%%z400 polecenie=%.1fms zamrozona=%.0f%%czasu%n",kon,n,100*(cpu(pid)-a0)/d,100*(cpu(ss)-s0)/d,100*(android.os.Process.getElapsedCpuTime()-m0)/d,400.0*(g[1]-g0[1])/(g[0]-g0[0]),n==0?0:call/1e6/n/2,100*frozen/1e6/d);
    System.out.flush();Runtime.getRuntime().halt(0);
  }
}
