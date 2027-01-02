import pl.maciek.chlodnik.core.*;
import java.util.*;
public class OutlookT {
    static int bad;
    static void ok(String n, boolean b, Object x) { System.out.println((b ? "OK " : "FAIL ") + n + " " + x); if (!b) bad++; }
    static Detective.Row r(double min, double temp, double cpu) { Detective.Row r = new Detective.Row(); r.t = (long) (min * 60_000); r.temp = temp; r.cpu.put("a.b", cpu); return r; }
    static Trial.Run g(boolean on, double from, double rise, boolean chg) { Trial.Run x = new Trial.Run(); x.on = on; x.game = "g"; x.from = from; x.rise = rise; x.min = 20; x.charging = chg; return x; }
    public static void main(String[] a) {
        List<Detective.Row> l = new ArrayList<>(); for (int i = 0; i <= 5; i++) l.add(r(i, 35 + i * .5, 200));
        double s = Outlook.slope(l, 5 * 60_000L); ok("tempo", Math.abs(s - .5) < .01, s); ok("stary zapis", Double.isNaN(Outlook.slope(l, 11 * 60_000L)), "");
        ok("działa przed 40", Outlook.act(37.5, s, Double.NaN) && !Outlook.act(35, .1, Double.NaN) && Outlook.act(36, 0, .97) && !Outlook.act(30, 0, .97), "");
        ok("stany", Outlook.of(32, 0, .5, 0) == 0 && Outlook.of(35, .4, Double.NaN, 0) == 1 && Outlook.of(40, 0, .2, 0) == 2 && Outlook.of(30, .5, Double.NaN, 0) == 0 && Outlook.of(33, Double.NaN, Double.NaN, 0) == 0, "");
        l.clear(); for (int k = 0; k < 3; k++) for (int i = 0; i < 20; i++) { Detective.Row x = r(k * 200 + i, 30 + i * .5, 5); l.add(x); }
        ok("usterka", Outlook.faults(l) == 3, Outlook.faults(l)); for (Detective.Row x : l) x.cpu.put("c.d", 90.0); ok("praca to nie usterka", Outlook.faults(l) == 0, "");
        l.clear(); for (int i = 0; i < 8; i++) { Detective.Row x = r(i, 37, 5); x.mobile = true; x.signal = 3; x.net = i % 2 == 0 ? "5G" : "LTE"; l.add(x); }
        ok("skakanie", Outlook.modem(l).startsWith("skakanie"), ""); for (Detective.Row x : l) { x.net = "LTE"; x.signal = 1; } ok("słaby zasięg", Outlook.modem(l).startsWith("słaby"), ""); for (Detective.Row x : l) x.mobile = false; ok("Wi-Fi", Outlook.modem(l).isEmpty(), "");
        List<Trial.Run> t = new ArrayList<>(); ok("pierwsza z", Trial.next(t), ""); t.add(g(true, 32, 4, false)); ok("druga bez", !Trial.next(t), "");
        for (int i = 0; i < 3; i++) { t.add(g(true, 32, 4 + i * .1, false)); t.add(g(false, 33, 7 - i * .1, false)); } t.add(g(false, 32, 1, true));
        Trial.Result o = Trial.result(t); ok("pomaga", o.state == 1 && o.with == 4 && o.without == 3, o.diff); ok("zapis", Trial.parse(Trial.text(t)).size() == t.size(), "");
        t.clear(); for (int i = 0; i < 6; i++) { t.add(g(true, 32, 5 + i % 2, false)); t.add(g(false, 32, 5 + i % 2, false)); } ok("nie pomaga", Trial.result(t).state == 2 && !Trial.next(t), "");
        t.clear(); for (int i = 0; i < 5; i++) { t.add(g(true, 28, 4, false)); t.add(g(false, 36, 4, false)); } ok("niepodobnych nie porównuje", Trial.result(t).state == 0, "");
        if (bad > 0) System.exit(1);
    }
}
