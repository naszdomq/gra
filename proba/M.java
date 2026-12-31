import java.lang.reflect.*;
public class M {
  public static void main(String[] a) throws Exception {
    String[] n={"DOUBLE_TAP","LOW_POWER","SUSTAINED","FIXED","VR","LAUNCH","EXPENSIVE_RENDERING","INTERACTIVE","DEVICE_IDLE","DISPLAY_INACTIVE","AUDIO_LOW_LAT","CAM_SEC","CAM_MID","CAM_HIGH","GAME","GAME_LOADING"};
    Object b=Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"power");
    Object p=Class.forName("android.os.IPowerManager$Stub").getMethod("asInterface",Class.forName("android.os.IBinder")).invoke(null,b);
    Class<?> h=p.getClass();
    for (Method m:h.getMethods()) if(m.getName().matches("(?i).*(powermode|boost|perf|thermal).*")) System.out.println("METODA "+m);
    int[] ms = a.length>0?new int[]{Integer.parseInt(a[0])}:new int[]{1,2,3};
    Method s=h.getMethod("setPowerModeChecked",int.class,boolean.class);
    for(int m:ms) for(boolean on:a.length>1?new boolean[]{a[1].equals("1")}:new boolean[]{true,false})
      try { System.out.println(n[m]+" "+on+" -> "+s.invoke(p,m,on)); } catch(InvocationTargetException e){System.out.println(n[m]+" "+on+" BLAD "+e.getCause());}
  }
}
