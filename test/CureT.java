import pl.maciek.chlodnik.core.*;
import java.util.*;

public class CureT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static final long H = 3600_000L, D = 24 * H;
  static final String T = "com.zhiliaoapp.musically";

  /** Apka o danym obciążeniu i taktowaniu przez 20 s. */
  static Cure.Load load(double cpu, double ghz) {
    var l = new Cure.Load();
    long f = (long) (ghz * 1e6);
    String s = "t %d %d\np 5.9 %d\nw 5.6 %d 7\nf 0,1 0 0 0\nf 7 %d %d %d\na 10234\ns 3";
    long n = Math.round(cpu * 20);
    l.add(Cure.Shot.parse(s.formatted(1000, 100, 1000, 500, 0, 0, f)), Cure.Shot.parse(s.formatted(21000, 100 + n, 1000 + n, 500 + n, f * 2000, 2000, f)));
    return l;
  }
  static Cure.Result trial(Cure.Memory m, String cure, long t, double a, double b) {
    var r = m.begin(T, "1", cure, t, load(a, 2)); m.finish(r, load(b, 2)); return r;
  }

  public static void main(String[] x) throws Exception {
    var l = load(200, 2);
    ok(Math.abs(l.cpu() - 200) < .1 && Math.abs(l.ghz() - 2) < .01 && Math.abs(l.work() - 4) < .05, "200% przy 2 GHz to praca 4: " + l.cpu() + " " + l.work());
    ok(Double.isNaN(load(200, 0.000001).ghz()), "sztuczne taktowanie emulatora się nie liczy");
    ok(Cure.drop(200, 4, 200, 2) == .5, "ten sam procent, połowa taktowania: praca mniejsza o połowę");
    ok(Cure.drop(200, Double.NaN, 100, Double.NaN) == .5 && Cure.drop(0, 0, 5, 5) == 0, "bez taktowania liczy się procent");
    var g = Cure.Shot.parse("a 10234 10300\ns 6\nh 2\nśmieci\n");
    ok(g.plays(1010234, false) && !g.plays(10235, true) && g.buffers() && g.real == 2, "kto gra");
    ok(Cure.Shot.parse("a\ns 3").plays(10234, true) && !Cure.Shot.parse("a\ns 2").plays(10234, true), "granie znane tylko z sesji");

    var all = Cure.ORDER; long t = 100 * D;
    var m = Cure.Memory.parse("");
    ok(m.next(T, "1", t, all).equals("cieplo"), "zaczyna od najbezpieczniejszego");
    ok(trial(m, "cieplo", t, 198, 190).verdict.equals(Cure.NONE) && m.next(T, "1", t, all).equals("pamiec"), "4% to za mało, następne");
    trial(m, "pamiec", t, 198, 197);
    ok(m.next(T, "1", t, List.of("cieplo", "pamiec")) == null && m.next(T, "1", t, all).equals("oszczedzanie"), "z kablem ostatnie odpada");
    ok(trial(m, "oszczedzanie", t, 198, 80).verdict.equals(Cure.GOOD) && m.good(T).equals(List.of("oszczedzanie")), "60% mniej zostaje");
    m = Cure.Memory.parse(m.text());
    ok(m.good(T).equals(List.of("oszczedzanie")) && m.results().size() == 3 && !m.useless(T), "pamięć przeżywa zapis");
    ok(m.next("com.b", "1", t + H, all) == null && m.next("com.b", "1", t + 20 * H, all) != null, "druga apka dopiero następnej nocy");
    ok(m.next(T, "1", t + 13 * D, all) == null && "cieplo".equals(m.next(T, "1", t + 14 * D, all)), "ponowna próba po 14 dniach");
    ok("cieplo".equals(m.next(T, "2", t + D, all)), "albo po aktualizacji apki");

    m.begin("com.c", "1", "cieplo", t + D, l);
    ok("pamiec".equals(m.next("com.c", "1", t + D + H, all)) && "cieplo".equals(m.next("com.c", "1", t + 2 * D, all)), "przerwana próba wraca następnej nocy, nie tej samej");
    m.begin("com.d", "1", "cieplo", t + 3 * D, l); m.broke("com.d", "1", "cieplo", t + 3 * D, 4);
    ok(m.next("com.d", "1", t + 3 * D + H, all) == null, "po przerwaniu grania koniec prób tej nocy");
    ok("pamiec".equals(m.next("com.d", "2", t + 60 * D, all)), "to, co przerwało granie, nigdy nie wraca");
    ok(Cure.Memory.parse(m.text()).results().stream().anyMatch(r -> r.report().startsWith("NIE ZADZIAŁAŁO: com.d") && r.report().contains("wrócił po 4 s")), "raport mówi o przerwie");

    for (int i = 0; i < 2; i++) m.confirm(T, load(200, 2), load(195, 2));
    ok(!m.good(T).isEmpty(), "dwie słabe noce to za mało");
    m.confirm(T, load(200, 2), load(70, 2));
    for (int i = 0; i < 2; i++) m.confirm(T, load(200, 2), load(195, 2));
    ok(!m.good(T).isEmpty(), "dobra noc zeruje licznik");
    m.confirm(T, load(200, 2), load(195, 2));
    ok(m.good(T).isEmpty() && m.next(T, "1", t + D, List.of("oszczedzanie")) == null && m.useless(T), "trzy słabe noce z rzędu: nie używamy, próba dopiero po 14 dniach");

    m.listen(T, t, 100, 60, 198, "stan cieplny"); m.listen(T, t + H, 50, 90, 70, "");
    m = Cure.Memory.parse(m.text());
    ok(m.night.min == 150 && m.night.cpu() == 70 && m.night.before == 198 && m.night.cures.equals("stan cieplny"), "jedna noc mimo zapalenia ekranu: " + m.night.report());
    m.listen(T, t + D, 5, 60, 100, ""); ok(m.night.min == 5, "nowa noc od zera");
    ok(Cure.Memory.parse("R|x\nN|\nS|abc\nM|a").results().isEmpty(), "uszkodzony zapis nie psuje reszty");

    var rows = new ArrayList<Detective.Row>();
    for (int i = 0; i < 3; i++) { var r = new Detective.Row(); r.t = t - i * H; r.screen = i == 2; r.cpu.put(T, 200.0); rows.add(r); }
    var none = Cure.Memory.parse("");
    ok(Cure.tip(rows, t, T, none) && !Cure.tip(rows.subList(1, 3), t, T, none) && !Cure.tip(rows, t + 3 * D, T, none), "podpowiedź: dwa ciężkie wpisy przy zgaszonym ekranie z 48 h");
    ok(!Cure.tip(rows, t, "com.b", none), "inna apka nie daje podpowiedzi o TikToku");

    String ms = "  Media button session is com.a/x/2 (userId=0)\n      package=com.b\n      state=PlaybackState {state=PLAYING(3), actions=4, x}\n      package=com.a\n      state=PlaybackState {state=PLAYING(3), buffered position=0, actions=%d, custom actions=[]}";
    ok(Cure.answers(ms.formatted(518), "com.a") && Cure.answers(ms.formatted(512), "com.a"), "play trafi do apki");
    ok(!Cure.answers(ms.formatted(2), "com.a") && !Cure.answers(ms.formatted(518), "com.b") && !Cure.answers("Media button session is null", "com.a"), "nie trafi albo jej to nie obchodzi");
    String log = "         1798573901.685   652  2502 D MediaSessionService: Sending KeyEvent { action=ACTION_DOWN, keyCode=KEYCODE_MEDIA_PAUSE, scanCode=0 } to a/b";
    ok(Cure.paused(log, 1798573900) && !Cure.paused(log, 1798573902) && !Cure.paused(log.replace("PAUSE", "PLAY"), 0) && !Cure.paused("", 0), "pauza użytkownika w logu");
    System.out.println(bad == 0 ? "OK" : "FAIL " + bad); if (bad > 0) System.exit(1);
  }
}
