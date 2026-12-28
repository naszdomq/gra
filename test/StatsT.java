import pl.maciek.chlodnik.core.Stats;
import java.util.*;

public class StatsT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static void eq(double a, double b, String m) { ok(Math.abs(a - b) < 1e-6, m + " = " + a + " (ma być " + b + ")"); }
  static final long H = 3_600_000, M = 60_000;
  static String wl(int uid, String name, long p, long bp) {
    return "9," + uid + ",l,wl," + name + ",0,f,0,0,0,0," + p + ",p,12,0,900," + p + "," + bp + ",bp,7,0,900," + bp + ",0,w,0,0,0,0\n";
  }
  static final String HEAD = "9,0,i,vers,36,213,UKQ1,UKQ1\n9,hsp,0,10123,\"*job*/com.fb\"\n9,h,0:RESET:TIME:1766900000000\n9,h,1200,Bl=88,+r,wr=0\n"
      + "9,0,i,uid,10123,com.fb\n9,0,l,bt,0," + 10 * H + "," + 4 * H + "," + 12 * H + "," + 5 * H + ",1766900000000," + 8 * H + "," + 2 * H + ",5400,5300,5450,0\n"
      + "9,0,l,gn,1,2,3,4,5,6,7,8,9,10\n9,0,l,m," + 120 * M + ",0,0," + 60 * M + ",1,2,3,4,0,0\n"
      + "9,0,l,pws,5400,812,700,900\n9,0,l,pwi,scrn,310,0,0,0\n9,0,l,pwi,cell,90,1,0,0\n";
  static final String FB = "9,10123,l,pwi,uid,123.4,0,0,0\n9,10123,l,nt,4000000,1000000,90000000,5,10,20,30,40,777,3,0,0\n"
      + wl(10123, "*job*/com.fb/.Sync", 50 * M, 40 * M) + wl(10123, "Audio\"Mix", 10 * M, 5 * M)
      + "9,10123,l,sr,-10000," + 6 * M + ",4,2," + 9 * M + "," + 3 * M + "\n9,10123,l,sr,1," + 99 * M + ",4,2,1,1\n"
      + "9,10123,l,fg," + 14 * M + ",9\n9,10123,l,fgs," + 200 * M + ",9\n9,10123,l,st," + 15 * M + "," + 200 * M + ",3000," + 60 * M + ",0,0,100\n"
      + "9,10123,l,cpu," + 20 * M + "," + 10 * M + ",0\n9,10123,l,pr,\"com.fb\",1,2,3,4,0,0\n";

  public static void main(String[] x) {
    Stats s = Stats.parse(HEAD + FB + "9,1010123,l,pwi,uid,7.5,0,0,0\n9,1010123,l,cpu,60000,0,0\n9,1000,l,pwi,uid,40,1,0,0\n");
    eq(s.hours, 10, "czas na baterii"); eq(s.screenOnMin, 120, "ekran");
    ok(s.uids.keySet().equals(Set.of(10123, 1010123, 1000)), "uidy, bez ekranu i sieci " + s.uids.keySet());
    var u = s.uids.get(10123);
    eq(u.mah, 123.4, "mAh"); eq(u.wakeMin, 45, "wakelocki w tle"); eq(u.cpuMin, 30, "cpu"); eq(u.fgMin, 15, "na ekranie");
    ok(s.lines > 15 && !s.timeout, "liczba linii " + s.lines);
    ok(Stats.parse("*** SERVICE 'batterystats' DUMP TIMEOUT (40000ms) EXPIRED ***").timeout, "przerwany zrzut");
    eq(u.mobileMb, 5, "dane komorkowe"); eq(u.gpsMin, 9, "gps");
    eq(s.uids.get(1010123).mah, 7.5, "drugi uzytkownik osobno"); eq(s.uids.get(1010123).cpuMin, 1, "drugi uzytkownik cpu");

    eq(Stats.parse(HEAD + FB + "9,10123,l,awl," + 55 * M + "," + 42 * M + "\n").uids.get(10123).wakeMin, 42, "awl ma pierwszenstwo");
    eq(Stats.parse(HEAD + wl(5, "a,7,p,3,b", 9 * M, 8 * M)).uids.get(5).wakeMin, 8, "przecinki w nazwie");
    eq(Stats.parse(HEAD + "9,5,l,wl,x,0,f,0,0,0," + 3 * M + ",p,4,0,0,0,w,0,0,0\n").uids.get(5).wakeMin, 3, "stary format bez bp");
    eq(Stats.parse((HEAD + FB).replace("\n", "\r\n")).uids.get(10123).cpuMin, 30, "CRLF");

    var c = Stats.parse(HEAD + wl(5, "a", 9 * H, 9 * H) + wl(5, "b", 9 * H, 9 * H) + "9,5,l,cpu,999999999999999,1,0\n9,5,l,fg,999999999999999,1\n9,5,l,pwi,uid,1e15,0\n").uids.get(5);
    eq(c.wakeMin, 600, "suma wakelockow ucieta"); eq(c.fgMin, 120, "fg uciete do czasu ekranu"); eq(c.cpuMin, 6000, "cpu uciete"); eq(c.mah, 0, "absurdalne mAh pominiete");

    for (String e : new String[]{"", "\n\n", null, "Can't find service: batterystats", "9,0,l", "9,0,l,", "9,,l,wl,a", "9,5,l,pwi", "9,5,l,wl,p,p,p,p", "9,5,l,cpu,NaN,1", "9,5,l,cpu,-5,1", "9,99999999999,l,cpu,1,1", "9,5,l,cpu,1-2,1", "9,5,l,sr,-10000", "9,5,l,nt,0x1p3,1"}) {
      Stats z = Stats.parse(e); ok(z.uids.isEmpty() && z.hours == 0 && z.screenOnMin == 0, "nic z: " + (e == null ? null : e.trim()));
    }

    s = Stats.parse("9,0,l,bt,1,63720000,60000000,63720000\n9,0,l,m,18480000,0\n9,10200,l,fg,53040000,3\n");
    eq(s.uids.get(10200).fgMin, 308, "gra na wierzchu przy zgaszonym ekranie nie jest na ekranie");

    String full = HEAD + FB; boolean good = true;
    for (int i = 0; i <= full.length(); i++) good &= sane(full.substring(0, i)) & sane(full.substring(i));
    ok(good, "uciety w kazdym miejscu, z obu stron");
    var rnd = new Random(7); good = true;
    for (int k = 0; k < 20000; k++) {
      var b = new StringBuilder(full);
      for (int j = 0; j < 12; j++) b.setCharAt(rnd.nextInt(b.length()), "0129,,,\n.-epl\"\u0142".charAt(rnd.nextInt(15)));
      good &= sane(b.toString());
    }
    ok(good, "20000 uszkodzonych zrzutow");

    var big = new StringBuilder(HEAD);
    for (int i = 0; big.length() < 1_500_000; i++) big.append("9,h,").append(i).append(",+w=12,-wl=3,Bt=310\n");
    for (int i = 0; big.length() < 3_100_000; i++) big.append(wl(10000 + i % 400, "tag" + i, 1000, 1000));
    long t = System.nanoTime(); s = Stats.parse(big.toString()); long ms = (System.nanoTime() - t) / 1_000_000;
    ok(ms < 1000 && s.uids.size() == 400, "3 MB w " + ms + " ms");
    t = System.nanoTime(); Stats.parse("9,5,l,wl,".repeat(400_000)); Stats.parse("x".repeat(3_000_000)); ms = (System.nanoTime() - t) / 1_000_000;
    ok(ms < 1000, "3 MB w jednej linii w " + ms + " ms");
    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }

  static boolean in(double v, double max) { return v >= 0 && v <= max; }
  static boolean sane(String d) {
    try {
      Stats s = Stats.parse(d); double cap = s.hours > 0 ? s.hours * 60 + 1e-6 : 7 * 24 * 60;
      if (!in(s.hours, 1440) || !in(s.screenOnMin, cap)) return false;
      for (var u : s.uids.values())
        if (!in(u.wakeMin, cap) || !in(u.fgMin, cap) || !in(u.gpsMin, cap) || !in(u.cpuMin, cap * 10) || !in(u.mah, 1e5) || !in(u.mobileMb, 1e7)) return false;
      return true;
    } catch (Throwable e) { System.out.println(e); return false; }
  }
}
