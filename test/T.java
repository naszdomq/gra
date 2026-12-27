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

    ok(Lab.unit(900000)==1&&Lab.unit(420)==2&&Lab.unit(20000)==0,"jednostka pradu");
    ok(Math.abs(Lab.watts(3000,1,4)-0.012)<1e-9,"maly prad to nie 12 W");
    var A=Collections.nCopies(30,1.0);var B=Collections.nCopies(30,3.0);var C=Collections.nCopies(30,0.4);
    var j=Lab.judge(A,B,A,C,A); ok(j.get(0).startsWith("!")&&j.get(1).startsWith("!")&&!j.get(2).startsWith("!"),"proba: ekran i siec "+j);
    j=Lab.judge(A,A,A,A,A); ok(j.stream().noneMatch(q->q.startsWith("!")),"proba: nic nie odstaje");
    j=Lab.judge(B,B,B,List.of(),List.of()); ok(j.stream().anyMatch(q->q.contains("pracuje w środku")),"proba: praca w srodku");
    var ld=new Lab.Ladder(); ok(ld.step(39.5,0)==0&&ld.step(39.5,61000)==1&&ld.step(38.5,70000)==1&&ld.step(37,80000)==1&&ld.step(37,261000)==0,"stopnie chlodzenia");
    ok(new Lab.Ladder().step(45.2,0)==4,"45 stopni od razu");
    var rc=new Lab.Rec(); for(int k=0;k<200;k++) rc.add(k*5000L,36+k*0.03,5,"WR",false,true,1,50);
    ok(rc.verdict("WR").toString().contains("samej gry")&&rc.verdict("WR").toString().contains("Słaby zasięg"),"raport z gry "+rc.verdict("WR"));
    var gm=a("gra",150,700,false,false,false);gm.game=true; e.temp=41; ok(!Diagnoser.diagnose(e,List.of(gm)).get(0).auto,"gry nie zamyka sam");
    ok(!Diagnoser.diagnose(e,List.of(a("x",60,700,false,false,false))).get(0).auto,"swiezo opuszczonej nie zamyka sam");
    var cy=new Diagnoser.Env();cy.temp=41;cy.cycles=1500;cy.health=2; ok(Diagnoser.diagnose(cy,List.of()).get(0).title.contains("Nie widzę"),"cykle nie sa wina");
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
