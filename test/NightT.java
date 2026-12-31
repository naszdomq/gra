import pl.maciek.chlodnik.core.Night;
import java.util.*;
public class NightT {
    static int bad;
    static void ok(String n, boolean b, Object x) { System.out.println((b ? "OK " : "FAIL ") + n + " " + x); if (!b) bad++; }
    /** Ułamek nocy, w których werdykt po n oknach był want. s, b = prawdziwy wpływ sztuczek w mAh/h. */
    static double[] sim(double s, double b, int n, int bit) {
        Random r = new Random(5); double[] c = new double[4];
        for (int k = 0; k < 400; k++) {
            List<Night.Win> l = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int m = Night.next(l, 3, i * 7 + 3); double h = .5 + r.nextDouble() * .2;
                double q = Math.max(0, h * (130 + ((m & 1) != 0 ? s : 0) + ((m & 2) != 0 ? b : 0) + r.nextGaussian() * 25));
                l.add(new Night.Win(m, h, Math.round(q / 5) * 5, .9));
                l = Night.parse(Night.text(l));
            }
            c[Night.verdict(l, bit).state] += 1 / 400.0;
        }
        return c;
    }
    public static void main(String[] a) {
        double[] x = sim(-60, 0, 32, 1); ok("duża oszczędność wykryta", x[1] > .95, Arrays.toString(x));
        x = sim(-60, 0, 32, 2); ok("druga nie dostaje cudzej zasługi", x[1] < .05, Arrays.toString(x));
        x = sim(0, 0, 48, 1); ok("bez wpływu rzadko chwalona", x[1] < .05 && x[3] < .05, Arrays.toString(x));
        x = sim(50, -50, 32, 1); ok("szkodliwa wykryta", x[3] > .9, Arrays.toString(x));
        x = sim(50, -50, 32, 2); ok("pomocna obok szkodliwej", x[1] > .9, Arrays.toString(x));
        ok("tylko dozwolone", Night.next(new ArrayList<>(), 1, 2) < 2, ""); ok("śmieci pomijane", Night.parse("x\n1;2\n9;1;1;1\n1;0.5;60;0.9").size() == 1, "");
        Set<Integer> s = new HashSet<>(); List<Night.Win> l = new ArrayList<>();
        for (int i = 0; i < 4; i++) { int m = Night.next(l, 3, i * 7 + 3); s.add(m); l.add(new Night.Win(m, .5, 60, .9)); }
        ok("cztery różne układy na początek", s.size() == 4, s);
        if (bad > 0) System.exit(1);
    }
}
