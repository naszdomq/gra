import pl.maciek.chlodnik.core.*;
import java.util.*;
public class T {
  static Diagnoser.App a(String p,double c,int adj,boolean fg,boolean br,boolean g){var a=new Diagnoser.App();a.pkg=p;a.label=p;a.cpu=c;a.adj=adj;a.foreground=fg;a.browser=br;a.guarded=g;return a;}
  static void ok(boolean b,String m){System.out.println((b?"OK   ":"FAIL ")+m); if(!b) System.exit(1);}
  public static void main(String[] x) throws Exception{
    Thread t=new Thread(()->{while(true);});t.setDaemon(true);t.start();
    var l=ProcSampler.decode(ProcSampler.encode(ProcSampler.sample(2000)));
    double me=l.stream().filter(p->p.name.contains("java")).mapToDouble(p->p.cpu).sum();
    ok(me>75&&me<140,"pomiar petli 1 rdzen = "+me+"%");
    var e=new Diagnoser.Env();e.temp=41;e.measured=true;
    var d=Diagnoser.diagnose(e,List.of(a("chrome",70,0,true,true,false),a("fb",60,900,false,false,false)));
    ok(d.get(0).pkg.equals("fb")&&d.get(0).auto,"winny w tle przed przegladarka");
    d=Diagnoser.diagnose(e,List.of(a("chrome",180,0,true,true,false)));
    ok(d.get(0).fix==Diagnoser.Fix.RESTART_APP&&!d.get(0).auto,"ciezka strona, bez auto");
    d=Diagnoser.diagnose(e,List.of(a("spotify",40,200,false,false,false)));
    ok(!d.get(0).auto,"muzyki nie zamyka sam");
    d=Diagnoser.diagnose(e,List.of(a("system",90,900,false,false,true)));
    ok(d.get(0).fix==Diagnoser.Fix.NONE&&!d.get(0).auto,"systemu nie rusza");
    e.mobile=true;e.signal=1; d=Diagnoser.diagnose(e,List.of());
    ok(d.get(0).title.equals("Słaby zasięg"),"slaby zasieg");
    e.mobile=false; d=Diagnoser.diagnose(e,List.of()); ok(d.size()==1&&d.get(0).fix==Diagnoser.Fix.SAVER,"brak winnego");
    e.temp=30; ok(Diagnoser.diagnose(e,List.of()).isEmpty(),"chlodny = brak przyczyn");

    // moduł uprawnień: poprawny klucz, zły klucz, polecenie spoza listy
    byte[] key=new byte[32]; key[3]=7; byte[] bad=new byte[32]; int port=47999;
    var pb=new ProcessBuilder("java","-cp",System.getProperty("java.class.path"),"pl.maciek.chlodnik.core.Daemon",""+port,"/tmp/t").inheritIO();
    pb.environment().put("CHLODNIK_KEY",Wire.hex(key)); var pr=pb.start();
    try{ Thread.sleep(1500);
      ok(Wire.call(port,key,5000,"ping").equals(Daemon.VERSION),"modul odpowiada");
      ok(!Wire.call(port,key,9000,"sample","1000").isEmpty(),"modul mierzy");
      for(String[] c:new String[][]{{"sh","id"},{"dump","package"},{"stop","a.b;reboot"},{"stop","-a"}}){boolean t2=false;try{Wire.call(port,key,5000,c);}catch(Exception q){t2=true;}ok(t2,"odrzuca "+String.join(" ",c));}
      boolean t3=false;try{Wire.call(port,bad,5000,"ping");}catch(Exception q){t3=true;}ok(t3,"odrzuca zly klucz");
      Wire.call(port,key,5000,"quit"); ok(pr.waitFor(5,java.util.concurrent.TimeUnit.SECONDS),"zamyka sie");
    } finally{pr.destroy();}
    ok(Dumps.gps("  gps provider:\n    service: ProviderRequest[@+1s0ms, HIGH_ACCURACY, WorkSource{10123 com.a.b}]\n  network provider:\n").contains("com.a.b"),"gps wlaczony");
    ok(Dumps.gps("  gps provider:\n    service: ProviderRequest[OFF]\n").isEmpty()&&Dumps.gps("x")==null,"gps wylaczony / brak danych");
    ok(Dumps.wakeLocks("  PARTIAL_WAKE_LOCK  'x' ACQ=-5m3s1ms (uid=10050 pid=3)").get(10050)==303,"blokada uspienia");
    var g=new Diagnoser.Env();g.temp=41;g.measured=true;g.gps=List.of(a("mapa",0,900,false,false,false));g.hotspot=true;
    d=Diagnoser.diagnose(g,List.of()); ok(d.size()==2&&d.get(0).title.contains("hotspot"),"przyczyny bez otwartych apek");
    for(var c:Diagnoser.checks(g,List.of())) System.out.println("   "+c.state+" "+c.name+": "+c.value);
  }
}
