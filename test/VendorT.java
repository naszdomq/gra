import pl.maciek.chlodnik.core.*;
import pl.maciek.chlodnik.core.Vendor.*;
import java.util.*;

public class VendorT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static Now now(boolean cable, boolean screen, boolean chg, int level, double temp, boolean busy) {
    var n = new Now(); n.cable = cable; n.screen = screen; n.charging = chg; n.level = level; n.temp = temp; n.busy = busy; return n;
  }
  static Try t(String kind, int level, Verdict v) { return new Try(1000, kind, level, "-", 3000, v == Verdict.DZIALA ? 40 : 2900, v); }
  static boolean refused(String... c) throws Exception {
    var h = Daemon.class.getDeclaredMethod("handle", String[].class); h.setAccessible(true);
    try { h.invoke(null, (Object) c); return false; }
    catch (java.lang.reflect.InvocationTargetException e) { return String.valueOf(e.getCause().getMessage()).matches("niedozwolone|zła wartość"); }
  }

  public static void main(String[] x) throws Exception {
    // prawdziwy zrzut z ColorOS 17 (OPPO PMX110), skrócony
    var bat = "Current OPLUS Battery Service state:\n  Charger voltage : 4909\n  Battery current : -1357\n  ChargerTechnology: 3\n  ChargeFastCharger: true\n  PlugType: 1\n  PhoneTemp: 320\nCurrent Battery Service state:\n  AC powered: true\n  temperature: 281\n";
    var f = Vendor.fields("bypass_charge_state=0\nregular_charge_protection_open_power_level=80\nobietnica=1\n" + bat);
    ok("0".equals(f.get("bypass_charge_state")) && "80".equals(f.get("regular_charge_protection_open_power_level")) && f.containsKey("obietnica"), "klucze ładowania " + f);
    ok("4909".equals(f.get("Charger voltage")) && Vendor.kind(f, false).equals("3") && Vendor.kind(Map.of(), true).equals("usb") && Vendor.kind(Map.of(), false).equals("ac"), "rodzaj ładowarki");

    ok(Vendor.notNow(now(true, true, true, 60, 36, false)).isEmpty() && Vendor.notNow(now(true, true, true, 60, 30, true)).isEmpty(), "ciepły albo zajęty: wolno");
    for (Now n : List.of(now(false, true, true, 60, 36, true), now(true, false, true, 60, 36, true), now(true, true, true, 29, 36, true), now(true, true, false, 60, 36, true), now(true, true, true, 60, 33, false)))
      ok(!Vendor.notNow(n).isEmpty(), "nie zaczyna: " + Vendor.notNow(n));
    ok(Vendor.enough(now(true, true, false, 60, 36, false), 60).isEmpty() && Vendor.enough(now(true, true, false, 26, 30, true), 30).isEmpty(), "trwa");
    for (Now n : List.of(now(false, true, true, 60, 36, true), now(true, false, true, 60, 36, true), now(true, true, true, 24, 36, true), now(true, true, true, 55, 36, true), now(true, true, true, 60, 31, false)))
      ok(!Vendor.enough(n, 60).isEmpty(), "kończy: " + Vendor.enough(n, 60));

    ok(Vendor.verdict(3000, 900, 400) == Verdict.DZIALA && Vendor.verdict(3000, 901, 400) == Verdict.NIE, "próg 70%");
    ok(Vendor.verdict(3000, -150, 400) == Verdict.DZIALA && Vendor.verdict(3000, -250, 400) == Verdict.UBYWA && Vendor.verdict(3000, -299, 0) == Verdict.DZIALA && Vendor.verdict(3000, -400, Double.NaN) == Verdict.UBYWA, "bateria zasila telefon mimo kabla");
    ok(Vendor.verdict(299, 0, 400) == Verdict.NIEPEWNE && Vendor.verdict(Double.NaN, 0, 0) == Verdict.NIEPEWNE && Vendor.verdict(3000, Double.NaN, 0) == Verdict.NIEPEWNE, "bez pomiaru nie ma wyroku");
    ok(Vendor.milliamps(-1357, Lab.unit(-1357), -1) == 1357 && Vendor.milliamps(3_000_000, Lab.unit(3_000_000), 1) == 3000 && Double.isNaN(Vendor.milliamps(5, 0, 1)), "miliampery, mikroampery i znak");

    ok(Vendor.marks("20", 60, List.of()).equals(List.of("-")) && Vendor.marks("80", 60, List.of()).equals(List.of("20")) && Vendor.marks(null, 60, List.of()).equals(List.of("-", "20")), "progi");
    ok(Vendor.marks(null, 60, List.of(new Try(1, "3", 50, "20", 3000, 0, Verdict.DZIALA))).equals(List.of("20")), "powtarza to, co zadziałało");
    var no = Verdict.NIE; var yes = Verdict.DZIALA;
    ok(!Vendor.given(List.of(t("2", 40, no), t("2", 60, no)), "2") && Vendor.given(List.of(t("2", 40, no), t("2", 60, Verdict.UBYWA), t("2", 80, no)), "2"), "trzy nieudane próby");
    ok(!Vendor.given(List.of(t("2", 40, no), t("2", 60, no), t("2", 60, yes), t("2", 80, no)), "2"), "udana próba kasuje licznik");
    var three = new ArrayList<>(List.of(t("2", 40, no), t("2", 60, no), t("2", 80, no)));
    ok(Vendor.quit(three) && Vendor.lost(three).equals(List.of("2")) && !Vendor.given(three, "3"), "wycofuje się, ale nowa ładowarka dostaje próbę");
    three.add(t("3", 50, yes));
    ok(!Vendor.quit(three) && Vendor.lost(three).equals(List.of("2")) && !Vendor.quit(List.of()), "jedna ładowarka działa: metoda zostaje");
    ok(Vendor.again(-2, 50) && !Vendor.again(-1, 90) && !Vendor.again(50, 60) && Vendor.again(50, 65), "kolejna próba tylko w innych warunkach");
    var a = Vendor.tries("śmieci\n" + t("2", 40, no).line() + "\n" + new Try(5, "ac", 1, "20", 10, Double.NaN, no).line() + "\n1|2", 0);
    ok(a.size() == 2 && a.get(0).level == 40 && Double.isNaN(a.get(1).after) && Vendor.tries(t("2", 40, no).line(), 1001).isEmpty(), "zapis prób");
    ok(Vendor.effect(three)[0] == 3000 && Vendor.effect(three)[1] == 40 && Vendor.effect(three)[2] == 1 && Double.isNaN(Vendor.effect(List.of())[0]), "średni efekt");
    for (String[] c : new String[][]{{"producent"}, {"producent", "x"}, {"producent", "ladowanie"}, {"producent", "ladowanie", "wlacz", "20;id", "-"}, {"producent", "ladowanie", "wlacz", "30", "-"}, {"producent", "ladowanie", "wlacz", "20", "$(id)"},
        {"producent", "ladowanie", "wlacz", "20"}, {"producent", "ladowanie", "koniec", "0"}, {"producent", "ladowanie", "koniec", "101"}, {"producent", "ladowanie", "koniec"}}) ok(refused(c), "moduł odmawia: " + String.join(" ", c));

    // pamięć
    String k = "[persist.sys.oplus.nandswap";
    var m = Vendor.memory("MemTotal:       23456789 kB\nSwapTotal:      16777212 kB\n" + k + "]: [true]\n" + k + ".condition]: [true]\n" + k + ".swapsize]: [4]\n" + k + ".swapsize.curr]: [4]\nosense=1234\nwatki=300\n");
    ok(m.ram == 24 && m.extra == 4 && m.on && m.ticks == 1234 && Math.abs(m.swap - 16) < 0.01, "24 + 4 GB");
    m = Vendor.memory("MemTotal: 2023456 kB\nosense=-1"); ok(m.ram == 2 && m.on == null && m.ticks == -1, "telefon bez rozszerzenia");
    ok(!Vendor.memory(k + "]: [false]\n" + k + ".swapsize.curr]: [4]").on && Vendor.memory(k + ".swapsize.curr]: [4]").on && !Vendor.memory(k + ".swapsize]: [4]\n" + k + ".condition]: [false]").on, "włączone czy nie");
    var p = Vendor.packs("1|7|100000|9100|1|17.3\n2|7|110000|10000|1|\nx\n3|8|1800|10|0|0.0\n");
    ok(p.size() == 3 && Math.abs(p.get(0).average() - 0.091) < 1e-9 && p.get(0).worst() == 17.3 && p.get(0).line().equals("1|7|100000|9100|1|17.3"), "zapis pakowania");
    ok(Vendor.change(p) == null, "pół godziny po restarcie to za mało");
    p = Vendor.packs("1|7|100000|900000|1|\n3|8|7200|7200|0|\n4|8|90000|180000|0|");
    ok(Vendor.change(p) != null && Vendor.change(p)[0].average() == 9 && Vendor.change(p)[1].average() == 2, "przed i po restarcie");
    ok(Vendor.waitsForRestart(p, 7, false) && !Vendor.waitsForRestart(p, 8, false) && !Vendor.waitsForRestart(p, 7, true), "czeka na restart");

    // czujniki
    java.util.function.BiFunction<String, String, String> s = (n, v) -> "\tTemperature{mValue=" + v.split("/")[0] + ", mType=" + v.split("/")[1] + ", mName=" + n + ", mStatus=0}\n";
    String th = "Cached temperatures:\n" + s.apply("stary", "99/3") + "Current temperatures from HAL:\n" + s.apply("cpu-0-0", "60.1/0") + s.apply("cpu-1-0", "48/0") + s.apply("cpu-1-1", "55/0") + s.apply("skin-msm", "50.5/3")
        + s.apply("shell_back", "38.4/3") + s.apply("shell_front", "37.2/3") + s.apply("inny", "36/3") + s.apply("vbat", "3900/6") + s.apply("battery", "37.6/2") + s.apply("zepsuty", "NaN/3") + "Current cooling devices from HAL:\n";
    ok(Vendor.sensors(th).equals("obudowa: skin-msm 50,5, shell_back 38,4, shell_front 37,2, inny 36; bateria: battery 37,6; procesor: cpu-*-* ×3 48-60"), "spis: " + Vendor.sensors(th));
    ok(Vendor.skin(th, "", 37.6).name.equals("shell_front") && Vendor.skin(th, bat, 28.1).name.equals("PhoneTemp") && Vendor.skin(th, bat, 28.1).temp == 32, "obudowa: najchłodniejszy sensowny");
    ok(Vendor.skin("Current temperatures from HAL:\n" + s.apply("skin", "58.3/3"), "PhoneTemp: 0", 37.6) == null && Vendor.skin(null, null, Double.NaN) == null && Vendor.sensors("").isEmpty(), "czujnik przy procesorze to nie obudowa");
    ok(Vendor.services("Currently running services:\n  oplusdevicepolicy\n  battery\n  osensemanager\n  vendor.oplus.hardware.cabc.ICabc/default\n").equals("oplusdevicepolicy, osensemanager, vendor.oplus.hardware.cabc.ICabc/default"), "usługi");
    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }
}
