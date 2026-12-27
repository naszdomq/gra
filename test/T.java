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
  }
}
