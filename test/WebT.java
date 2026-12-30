import pl.maciek.chlodnik.core.*;
import java.util.*;

public class WebT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static final long M = 60_000, NOW = 500 * 3600_000L;
  static final String C = Web.CHROME;
  static Detective.Row row(double ago, String app, double temp, double skin, Object... cpu) {
    var r = new Detective.Row(); r.t = NOW - (long) (ago * M); r.app = app; r.screen = true; r.temp = temp; r.skin = skin;
    for (int i = 0; i < cpu.length; i += 2) r.cpu.put((String) cpu[i], ((Number) cpu[i + 1]).doubleValue());
    return r;
  }
  static ProcSampler.Proc proc(String n, double c) { var p = new ProcSampler.Proc(); p.name = n; p.cpu = c; return p; }
  static String busy(Detective.Row... r) { return Web.busy(List.of(r), Set.of(C, "org.mozilla.firefox"), NOW); }

  public static void main(String[] x) throws Exception {
    ok(C.equals(busy(row(1.5, C, 30, 40, C, 60), row(.5, C, 30, 40, C, 180))), "dwa wiersze po 60% i więcej");
    ok(busy(row(.5, C, 30, 40, C, 180)) == null, "jeden wiersz to za mało");
    ok(busy(row(1.5, C, 30, 40, C, 59), row(.5, C, 30, 40, C, 180)) == null, "pierwszy za słaby");
    ok(busy(row(1.5, "org.mozilla.firefox", 30, 40, C, 90), row(.5, C, 30, 40, C, 90)) == null, "zmiana apki");
    ok(busy(row(4, C, 30, 40, C, 90), row(3, C, 30, 40, C, 90)) == null, "stare wiersze");
    ok(busy(row(8, C, 30, 40, C, 90), row(.5, C, 30, 40, C, 90)) == null, "duża przerwa między wierszami");
    ok(busy(row(1.5, "gra", 30, 40, "gra", 90), row(.5, "gra", 30, 40, "gra", 90)) == null, "nie przeglądarka");
    ok(Web.load(List.of(proc(C, 5), proc(C + ":privileged_process0", 80), proc("/system/bin/surfaceflinger", 30), proc("system_server", 50), proc("com.android.chromecast", 9)), C) == 115, "tylko przeglądarka i ekran");
    ok(Web.helped(100, 80) && !Web.helped(100, 81) && !Web.helped(0, 0), "próg 20%");
    ok(Web.normal(null) && Web.normal("null") && Web.normal("1") && Web.normal("1.0") && !Web.normal("0") && !Web.normal("0.5") && !Web.normal("x"), "skala użytkownika");
    var hot = new ArrayList<>(List.of(row(300, C, 34.6, 57.9, C, 185, "system_server", 33), row(290, C, 34.6, 57, C, 185), row(10, C, 37.6, 58.3, C, 180)));
    ok(Web.hot(hot, NOW) == 2, "raport użytkownika: 14:00 i 18:49 to dwie chwile, a sąsiedni wiersz to ta sama");
    ok(Web.hot(List.of(row(300, C, 34, 45, C, 185), row(200, C, 39, Double.NaN, C, 80, "tt", 200), row(3000, C, 39, 58, C, 180), row(5, C, 39, 58, C, 40)), NOW) == 0, "chłodno, inna apka mocniejsza, za dawno, za słabo");
    ok(Web.kind(null).equals("brak") && Web.kind(Web.LINE + "\n").equals("nasz") && Web.kind("chlodnik --stara").equals("stary") && Web.kind("chrome --x").equals("obcy") && Web.kind("").equals("obcy") && Web.kind("chlodnikowy --x").equals("obcy"), "czyj plik");
    ok(!Web.LINE.matches(".*(sandbox|site|security|certificate|isolat|automation|test-intents).*"), "bez flag osłabiających zabezpieczenia");
    ok(Web.proof("I cr_CommandLine: [..] (from /data/local/tmp/chrome-command-line)", 0, 0).equals("tak") && Web.proof("", 100.5, 100).equals("nie") && Web.proof("", 900, 100).equals("?") && Web.proof("", 0, 0).equals("?"), "dowód z dziennika");
    var h = Daemon.class.getDeclaredMethod("handle", String[].class); h.setAccessible(true);
    try { h.invoke(null, (Object) new String[]{"web", "rm -rf /"}); ok(false, "odmowa"); } catch (java.lang.reflect.InvocationTargetException e) { ok("niedozwolone".equals(e.getCause().getMessage()), "moduł odrzuca obce polecenia"); }
    System.exit(bad > 0 ? 1 : 0);
  }
}
