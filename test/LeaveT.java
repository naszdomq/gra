import pl.maciek.chlodnik.core.*;
import java.util.*;

/** Wyjście z apki i zamrażarka. Zrzuty przepisane z Androida 17 (wersja user). */
public class LeaveT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static final String P = "com.facebook.katana";
  static final long M = 60_000, H = 60 * M;

  static String dump(int adj, String cpu, String am, String rest) { return "3181\t10238\t" + adj + "\t" + cpu + "\t" + P + "\n#am\n" + am + rest; }
  static String off(String t) { return "    lastInvisibleTime=2026-12-29 19:49:55.521 (-" + t + ")\n"; }
  static String why(String s) { return Leave.busy(Leave.parse(P, s), true); }
  static String player(String state, String mute) { return "#gra\n  AudioPlaybackConfiguration piid:119 deviceIds:[2] type:android.media.AudioTrack u/pid:10238/9397 state:" + state + " mutedState:" + mute + "  FormatInfo{isSpatialized=false}\n"; }
  static final String LOCK = "#tor\nPARTIAL_WAKE_LOCK                 'AudioMix' ACQ=-19s363ms (uid=1041 isFrozen=false isAttributedUidCached=false ws=WorkSource{ chains=WorkChain{(10238), (1041)}} powerGroupId=-1)\n";
  static Leave.Stop stop(long t, boolean self, int user) { var s = new Leave.Stop(); s.t = t; s.pkg = P; s.adj = 430; s.before = 46; s.after = 0; s.later = 0; s.self = self; s.user = user; return s; }

  public static void main(String[] a) {
    var f = Leave.parse(P, dump(430, "14.1", off("2m3s500ms") + off("5m0s1ms") + "    Proc #1: prev     b/ /LAST --------I  t: 0 3181:" + P + "/u0a238 (previous)\n", "3182\t10238\t905\t2\tx"));
    ok(f.cpu == 14.1 && f.adj == 430 && f.off == 123 && f.type.equals("previous"), "stopień 430 bez usługi: " + f.off + " " + f.type);
    ok(Leave.busy(f, true) == null && Leave.busy(f, false) == null && Leave.gone(f, false) && !Leave.gone(f, true), "sam stopień 430 to nie praca dla użytkownika");
    ok(!Leave.gone(Leave.parse(P, dump(700, "40", off("1m50s"), "")), false), "zeszła z ekranu przed chwilą");
    ok(!Leave.gone(Leave.parse(P, dump(700, "40", off("5m0s"), "#przod\n" + P)), false) && Leave.gone(Leave.parse(P, dump(700, "40", off("11m0s"), "#przod\n" + P)), false), "na ekranie jest link z tej apki: dłużej czekamy");
    ok("jest na ekranie albo w okienku".equals(why(dump(101, "40", "", ""))) && "jest na ekranie albo w okienku".equals(why(dump(200, "40", "hasTopUi=false hasOverlayUi=true\n", ""))), "małe okienko i nakładka");
    String fgs = "    Proc #1: fg   +50 F/S/FGS  ---NFUATI  t: 0 8490:x/u0a238 (fg-service-act)\n";
    ok("gra".equals(why(dump(50, "40", off("10s") + fgs, "#uslugi\nisForeground=true foregroundId=6 types=0x00000002\n" + player("started", "none")))), "gra z usługą");
    ok("gra".equals(why(dump(700, "40", "", player("started", "none") + LOCK))) && "gra".equals(why(dump(700, "40", "", LOCK))) && "gra".equals(why(dump(700, "40", "", player("started", "streamVolume") + LOCK)))
        && "gra".equals(why(dump(200, "40", "", "#sesje\n" + P))), "gra bez usługi, bez odtwarzacza na liście, przy ściszonym telefonie i z samą sesją");
    ok(why(dump(700, "40", "", player("started", "clientVolume") + LOCK)) == null && why(dump(700, "40", "", player("paused", "none"))) == null, "głośność zero ustawiona przez apkę i pauza to cisza");
    ok("gra".equals(why(dump(700, "40", "", player("started", "clientVolume") + player("started", "none") + LOCK))), "jeden odtwarzacz niemy, drugi słychać");
    ok(why(dump(700, "40", "", player("started", "none").replace("10238", "10999") + LOCK.replace("10238", "10999"))) == null, "dźwięk innej apki");
    ok("wysyła albo pobiera plik".equals(why(dump(200, "40", "", "#uslugi\nisForeground=true foregroundId=6 types=0x00000001\n"))), "usługa wysyłania");
    ok("nagrywa albo rozmawia".equals(why(dump(200, "40", "", "#uslugi\nisForeground=true types=0x000000C0\n"))) && "nagrywa albo rozmawia".equals(why(dump(200, "40", "", "#uslugi\nisForeground=true types=0x00000020\n"))), "aparat, mikrofon, nagrywanie ekranu");
    f = Leave.parse(P, dump(200, "198", off("5m0s"), "#uslugi\nisForeground=true types=0x00000002\n"));
    ok(Leave.busy(f, true) == null && Leave.busy(f, false) != null && !Leave.gone(f, false), "wstrzymany odtwarzacz: feed dopiero po 10 minutach, zwykłej apki nie ruszamy");
    String net = "#siec0\n    10238 118724 2968 1000000 2970\n    10999 1 1 9 1\n#siec1\n    10238 118724 2968 ";
    ok("wysyła albo pobiera plik".equals(why(dump(700, "40", "", net + "2000000 2970"))) && why(dump(700, "40", "", net + "1020000 2970")) == null, "wysyłanie bez usługi widać po licznikach sieci");
    f = Leave.parse(P, dump(250, "40", "    Proc #1: prcl  F/ /IMPB t: 0 1:x/u0a1 (service)\n        " + P + "/.S<=Proc{99:com.inna.apka/u0a7}\n", ""));
    ok("pracuje dla innej apki".equals(Leave.busy(f, false)) && Leave.busy(f, true) == null, "usługa dla innej apki " + f.client);
    ok(Leave.busy(Leave.parse(P, dump(250, "40", "        " + P + "/.S<=Proc{649:system/1000}\n", "")), false) == null, "zadanie systemowe to nie inna apka");
    f = Leave.parse(P, dump(700, "40", "", "#start\nALARM"));
    ok(Double.isNaN(f.off) && Leave.gone(f, true) && f.start.equals("ALARM"), "wstała sama");
    f = Leave.parse(P, dump(0, "35", off("3m0s") + "    Proc #0: fg     T/A/TPSL  t: 0 1:x/u0a1 (top-sleeping)\n", ""));
    ok(f.sleeping && Leave.busy(f, true) == null && !Leave.gone(f, false), "zgaszony ekran nad apką: czekamy 10 minut");
    ok(Leave.parse(P, "").adj == 1001 && Leave.parse(P, "Can't find service: x\n#am\nbzdura").cpu == 0, "brak procesu i nieznany tekst");
    ok(Leave.opener("  * Hist  #0: ActivityRecord{aa u0 x/.A t1}\n launchedFromUid=1 launchedFromPackage=zle.a\n  * Hist  #0: ActivityRecord{146608452 u0 com.android.chrome/.M t7}\n        launchedFromUid=10238 launchedFromPackage=" + P + " x\n  topResumedActivity=ActivityRecord{146608452 u0 com.android.chrome/.M t7}").equals(P)
        && Leave.opener("").isEmpty(), "kto otworzył to, co jest na ekranie");

    long now = 100 * H;
    var l = new ArrayList<>(List.of(stop(now - H, true, -1), stop(now - 2 * H, true, 4), stop(now - 7 * H, true, 9), stop(now - 3 * H, false, 40)));
    ok(Leave.returns(l, P, now) == 2 && Leave.quick(l, P, now) && !Leave.quick(l.subList(0, 2), P, now), "powroty apki i użytkownika");
    var text = String.join("\n", l.stream().map(Leave.Stop::line).toList()); var back = Leave.Stop.parse(text + "\nśmieci|x\n");
    ok(back.size() == 4 && back.get(1).user == 4 && back.get(0).self && back.get(0).line().equals(l.get(0).line()), "dziennik wraca taki sam");
    ok(Leave.summary(back, now).size() == 1 && Leave.summary(back, now).get(0).startsWith(P + " 46% → 0%, po minucie 0% (4 raz(y), stopień 430)"), Leave.summary(back, now).toString());
    var no = stop(now, false, -1); no.after = 44; ok(Leave.summary(List.of(no), now).get(0).startsWith("NIE ZADZIAŁAŁO: "), "porażka jest nazwana");

    // --- zamrażarka ---
    var w = new Frost.Watch(); String n = "com.ubercab";
    ok(w.step(0, n + "\t5.1\t100").isEmpty() && w.step(2 * M, n + "\t5.1\t220").isEmpty(), "1% to drobnica");
    ok(w.step(4 * M, n + "\t5.1\t820").isEmpty() && w.step(6 * M, n + "\t5.1\t1420").get(n) == Frost.Act.FREEZE, "5%: dopiero powtórka zamraża " + w.cpu);
    ok(w.step(8 * M, n + "\t5.1\t2020").get(n) == Frost.Act.FREEZE && w.step(10 * M, n + "\t5.1\t2620").get(n) == Frost.Act.KILL, "czwarty raz w godzinie: zatrzymać");
    w.forget(n); ok(w.step(12 * M, n + "\t6.1\t9000").isEmpty() && w.step(14 * M, n + "\t6.1\t9600").isEmpty(), "po zatrzymaniu liczymy od nowa, nowy proces nie ma historii");
    ok(w.step(16 * M, n + "\t6.1\t12000").get(n) == Frost.Act.FREEZE && w.step(80 * M, n + "\t6.1\t99000").isEmpty(), "długa przerwa nic nie mówi");
    w = new Frost.Watch(); w.step(0, n + "\t5.1\t0"); ok(w.step(2 * M, n + "\t5.1\t6000").get(n) == Frost.Act.FREEZE, "50%: od razu");
    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }
}
