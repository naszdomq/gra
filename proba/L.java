import java.lang.reflect.*;
import android.os.*;
public class L {
  static int op=1;
  public static void main(String[] a) throws Exception {
    System.out.println("uid="+android.os.Process.myUid()+" typ="+Build.TYPE);
    Object b=Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"usb");
    Class<?> I=Class.forName("android.hardware.usb.IUsbManager");
    Object u=Class.forName("android.hardware.usb.IUsbManager$Stub").getMethod("asInterface",IBinder.class).invoke(null,b);
    for(Method m:I.getMethods()) if(m.getName().matches(".*([Ll]imit|[Pp]ort).*")) System.out.println("M "+m);
    java.util.List<?> ports=null;
    try { ports=(java.util.List<?>)I.getMethod("getPorts").invoke(u); System.out.println("porty="+ports.size()); } catch(InvocationTargetException e){System.out.println("getPorts "+e.getCause());}
    String id="port0";
    if(ports!=null) for(Object p:ports) for(Field f:p.getClass().getDeclaredFields()){f.setAccessible(true); if(!Modifier.isStatic(f.getModifiers())){Object v=f.get(p);System.out.println("  "+f.getName()+"="+v); if(f.getName().toLowerCase().endsWith("id"))id=(String)v;}}
    Class<?> C=Class.forName("android.hardware.usb.IUsbOperationInternal");
    final Binder cb=new Binder(){ protected boolean onTransact(int c,Parcel d,Parcel r,int f) throws RemoteException { if(c==1){d.enforceInterface("android.hardware.usb.IUsbOperationInternal");System.out.println("  WYNIK_HAL="+d.readInt()+" (0 ok, 1 blad, 2 nieobslugiwane)");return true;} return super.onTransact(c,d,r,f);} };
    Object cbp=Proxy.newProxyInstance(L.class.getClassLoader(),new Class<?>[]{C},(p,m,x)->m.getName().equals("asBinder")?cb:null);
    for(boolean on:new boolean[]{true,false}) for(Method m:I.getMethods()) if(m.getName().equals("enableLimitPowerTransfer")) {
      try{ m.invoke(u,id,on,op++,cbp); System.out.println("limit="+on+" "+id+" przyjete, bez SecurityException"); }catch(InvocationTargetException e){System.out.println("limit="+on+" "+e.getCause());}
      Thread.sleep(3000);
    }
    System.exit(0);
  }
}
