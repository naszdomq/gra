import pl.maciek.chlodnik.core.*;
import java.util.*;

public class PreventT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static final long M = 60_000;

  static Detective.Row row(double min, String app, Object... cpu) {
    var r = new Detective.Row(); r.t = 1_000_000 + (long) (min * M); r.app = app;
    for (int i = 0; i < cpu.length; i += 2) r.cpu.put((String) cpu[i], ((Number) cpu[i + 1]).doubleValue());
    return r;
  }
  /** Od początku co 30 s; zwraca minutę ostrzeżenia albo -1. */
  static double run(Charge c, double from, double min, double t0, double slope, double watts, boolean screen) {
    for (double m = 0; m <= min; m += 0.5) if (c.step((long) ((from + m) * M), true, screen, Math.round((t0 + slope * m) * 10) / 10.0, watts) >= 0) return m;
    return -1;
  }

  /** Moduł sprawdza polecenie, zanim cokolwiek uruchomi, więc odmowę widać też na komputerze. */
  static boolean refused(String... c) throws Exception {
    var h = Daemon.class.getDeclaredMethod("handle", String[].class);
    h.setAccessible(true);
    try { h.invoke(null, (Object) c); return false; }
    catch (java.lang.reflect.InvocationTargetException e) { return String.valueOf(e.getCause().getMessage()).matches("niedozwolone|zła (nazwa|wartość|karta)"); }
  }

  public static void main(String[] x) throws Exception {
    // --- typy sieci ---
    String play = "GPRS|EDGE|UMTS|HSDPA|HSUPA|HSPA|LTE|HSPA+|GSM|LTE_CA|NR";
    long m = NetTypes.parse(play + "\n"), w = NetTypes.withoutNr(m);
    ok(NetTypes.parse("GPRS|EDGE|UMTS|HSDPA|HSUPA|HSPA|HSPA+|GSM") == 50055, "zgodne z wartością z emulatora: 50055");
    ok(m == (50055 | 1 << 12 | 1 << 18 | 1 << 19), "nazwy na bity");
    ok(w == (m ^ 1 << 19) && w == NetTypes.parse(play.replace("|NR", "")), "znika tylko 5G");
    ok(NetTypes.bits(NetTypes.LTE).equals("1000000000000") && Long.parseLong(NetTypes.bits(m), 2) == m, "zapis dwójkowy");
    ok(NetTypes.withoutNr(w) == w, "bez 5G nic się nie zmienia");
    for (String s : new String[]{null, "", " ", "UNKNOWN", "GSM|LTE|NB_IOT_NTN", "GSM|LTE|", "|GSM", "GSM|GSM", "gsm|lte", "GSM | LTE", "GSM|LTE\nWarning: x",
        "No valid subscription found.", "java.lang.SecurityException: denied", "906119"}) ok(NetTypes.parse(s) == -1, "odrzucone: " + s);
    ok(NetTypes.withoutNr(NetTypes.parse("NR")) == -1 && NetTypes.withoutNr(NetTypes.parse("LTE|NR")) == -1 && NetTypes.withoutNr(NetTypes.parse("GSM|UMTS|NR")) == -1 && NetTypes.withoutNr(-1) == -1, "bez LTE albo bez 2G i 3G nie ruszamy");
    ok(NetTypes.safeBits(NetTypes.bits(m)) && NetTypes.safeBits(NetTypes.bits(w)), "moduł przyjmuje starą i nową wartość");
    for (String b : new String[]{"", "0", "1000000000000", "10000000000000000000", "1".repeat(21), "12", "1;reboot", "-1"}) ok(!NetTypes.safeBits(b), "moduł odrzuca: " + b);

    // --- lista poleceń modułu ---
    for (String[] c : new String[][]{{"sh", "id"}, {"start", "a.b/.C"}, {"killall"}, {"dump", "window"}, {"dump", "battery; id"}, {"raport", "x"}, {"tw", "x", "on"},
        {"kill", "a.b;id"}, {"stop", "-a"}, {"kill", "--user"}, {"compile", "a.b c.d"}, {"cisza", "1", "a.b", "$(id).x"}, {"patchread", "a"}, {"patchset", "a.b|id", "rare", "keep"}, {"gamereset", "`id`"},
        {"siec", "czytaj", "4"}, {"siec", "czytaj", "0;id"}, {"siec", "ustaw", "0", "1000000000000"}, {"siec", "kasuj", "0", w + ""},
        {"dns", "mode", "on"}, {"dns", "specifier", "a.b;id"}, {"dns", "specifier", "-x"}, {"dns", "specifier", ""}, {"dns", "adb_enabled", "1"},
        {"tlo", "stan", "a.b;id"}, {"tlo", "stop", "--user"}, {"tlo", "praca", "3000", "$(id).x"}, {"tlo", "usun", "a.b"}}) ok(refused(c), "moduł odmawia: " + String.join(" ", c));

    // --- ładowanie ---
    ok(run(new Charge(false), 0, 30, 32, 0.4, 20, true) == 5, "szybkie ładowanie i 0,4° na minutę: ostrzeżenie w 5. minucie, przy 34°");
    ok(run(new Charge(false), 0, 30, 29, 0.05, 20, true) < 0, "wolny wzrost: cisza");
    ok(run(new Charge(false), 0, 30, 32, 0.4, 3, true) < 0, "słaby prąd: cisza");
    ok(run(new Charge(false), 0, 30, 32, 0.4, Double.NaN, true) < 0, "nieznany prąd: cisza");
    ok(run(new Charge(false), 0, 30, 32, 0.4, 20, false) < 0, "zgaszony ekran: cisza");
    ok(run(new Charge(false), 0, 30, 38.2, 0.4, 20, true) < 0, "już gorący: od tego są inne ostrzeżenia");
    ok(run(new Charge(false), 0, 30, 36, -0.1, 20, true) < 0, "stygnie: cisza");
    var c = new Charge(false);
    ok(run(c, 0, 10, 32, 0.4, 20, true) > 0 && c.told && run(c, 11, 10, 32, 0.4, 20, true) < 0, "raz na ładowanie");
    c.step(22 * M, false, true, 30, 0);
    ok(run(c, 23, 10, 32, 0.4, 20, true) < 0, "kabel poruszony na minutę: to samo ładowanie");
    c.step(40 * M, false, true, 30, 0); c.step(44 * M, false, true, 30, 0);
    ok(run(c, 46, 10, 32, 0.4, 20, true) > 0, "nowe ładowanie: wolno ostrzec znowu");
    ok(run(new Charge(true), 0, 10, 32, 0.4, 20, true) < 0, "po śmierci procesu pamięta, że już ostrzegł");
    ok(new Charge(false).step(0, true, true, 37.9, 30) < 0, "jeden odczyt to nie trend");

    // --- zrywy ---
    var l = new ArrayList<>(List.of(row(0, "chrome"), row(2, "chrome", "fb", 60, "chrome", 90), row(4, "", "fb", 40), row(6, "", "fb", 50, "sys", 30)));
    var h = Runaway.find(l);
    ok(h.size() == 1 && h.get(0).name.equals("fb") && Math.abs(h.get(0).cpu - 50) < 1e-9 && Math.abs(h.get(0).minutes - 6) < 1e-9, "zryw: średnia i czas");
    ok(Runaway.find(l.subList(0, 3)).isEmpty(), "dwa wpisy to za mało");
    ok(Runaway.find(List.of(row(0, ""), row(1, "", "fb", 90), row(2, "", "fb", 90), row(3, "", "fb", 90))).isEmpty(), "trzy minuty to za mało");
    ok(Runaway.find(List.of(row(0, ""), row(2, "", "fb", 90), row(4, "", "fb", 10), row(6, "", "fb", 90), row(8, "", "fb", 90))).isEmpty(), "przerwa kasuje zryw");
    ok(Runaway.find(List.of(row(0, ""), row(2, "", "fb", 90), row(4, "", "fb", 90), row(6, "", "fb", 90), row(8, ""))).isEmpty(), "zakończony zryw się nie liczy");
    ok(Runaway.find(List.of(row(0, ""), row(2, "", "fb", 90), row(4, "fb", "fb", 90), row(6, "", "fb", 90), row(8, "", "fb", 90))).isEmpty(), "była na ekranie: to używanie, nie zryw");
    h = Runaway.find(List.of(row(0, ""), row(2, "", "a", 30, "b", 80), row(4, "", "a", 30, "b", 80), row(6, "", "a", 30, "b", 80)));
    ok(h.size() == 2 && h.get(0).name.equals("b"), "najmocniejszy pierwszy");
    ok(Runaway.find(List.of()).isEmpty() && Runaway.find(List.of(row(0, "", "a", 99))).isEmpty(), "pusto i jeden wpis");
    ok(Runaway.find(List.of(row(5, ""), row(4, "", "a", 99), row(3, "", "a", 99), row(2, "", "a", 99))).isEmpty(), "cofnięty zegar nie tworzy zrywu");

    // --- ciche granie ---
    var p = "Wake Locks: size=2\n  PARTIAL_WAKE_LOCK              'AudioMix' ACQ=-3m2s1ms LONG (uid=1041 ws=WorkSource{10234, 1010250 com.b})\n"
        + "  PARTIAL_WAKE_LOCK              'AudioIn' ACQ=-3s (uid=1041 ws=WorkSource{10111})\n  PARTIAL_WAKE_LOCK 'inny' (uid=10999 ws=WorkSource{10998})\n";
    ok(Silent.uids(p).equals(Set.of(10234, 1010250)), "uidy z dźwiękiem " + Silent.uids(p));
    ok(Silent.uids("  PARTIAL_WAKE_LOCK 'AudioMix' ACQ=-1s (uid=1041 pid=123456 ws=WorkSource{1041 audioserver})").isEmpty() && Silent.uids(null).isEmpty(), "sam system się nie liczy");
    ok(Silent.playing("package=com.a\nPlaybackState {state=PAUSED(2\npackage=com.b\nPlaybackState {state=PLAYING(3\npackage=com.c\nPlaybackState {state=3\npackage=com.d\nPlaybackState {state=NONE(0").equals(Set.of("com.b", "com.c")), "kto naprawdę gra");
    var q = new Silent(); var fb = Set.of("fb");
    ok(q.step(0, fb).isEmpty() && q.step(M, fb).isEmpty() && q.step(2 * M, fb).isEmpty() && q.step(3 * M, fb).get("fb") == 3, "trzy minuty ciszy");
    ok(q.step(4 * M, Set.of()).isEmpty() && q.step(5 * M, fb).isEmpty(), "przerwa zaczyna od nowa");
    ok(q.step(60 * M, fb).isEmpty() && q.step(61 * M, fb).isEmpty(), "po długiej dziurze zaczyna od nowa");
    q = new Silent(); q.step(0, fb); ok(q.step(10 * M, fb).isEmpty() && q.step(12 * M, fb).get("fb") == 12, "dwa spostrzeżenia to za mało");

    // --- zamrażarka ---
    var ps = ProcSampler.decode("10234\t905\t6.9\tcom.facebook.katana\n10234\t950\t2.0\tcom.facebook.katana:videoplayer\n10235\t200\t54\tcom.zhiliaoapp.musically\n1000\t-900\t14\tsystem_server\n10236\t700\t9\tcom.poprzednia\n10237\t990\t0.6\tcom.cicha\n0\t0\t9\t[kworker]\n1010250\t999\t1.5\tcom.klon\n");
    var fr = Frost.awake(ps);
    ok(fr.size() == 3 && fr.get(0).name.equals("com.facebook.katana") && Math.abs(Frost.load(fr) - 10.4) < 0.01, "kogo zamrozić " + fr.size());
    ok(Frost.pkg("com.a:b").equals("com.a") && Frost.name("com.a.b:c_1") && !Frost.name("system_server") && !Frost.name("com.a; reboot") && !Frost.name("--sticky") && !Frost.name("com.a\nx.y"), "nazwy procesów");
    ok(Boolean.TRUE.equals(Frost.off("cached_apps_freezer=disabled\nuse_freezer=true")) && Boolean.FALSE.equals(Frost.off("cached_apps_freezer=null\n  use_freezer=true")) && Frost.off("") == null, "stan zamrażania");
    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }
}
