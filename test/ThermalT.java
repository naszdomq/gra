import pl.maciek.chlodnik.core.*;
import java.util.*;

public class ThermalT {
  static boolean bad;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad = true; }
  static final long T0 = 1_800_000_000_000L, DAY = 86400000L;

  /** Sztuczny telefon, krok 5 s. rNew: R w ostatniej dobie. */
  static List<Detective.Row> sim(long seed, double days, double r, double rNew, double tau, double envBase, double envLast,
                                 double quant, boolean constant, boolean withCharging) {
    Random g = new Random(seed);
    List<Detective.Row> l = new ArrayList<>();
    double temp = envBase + 4, w = 1.5, env = envBase; long next = 0, left = 0; boolean ch = false;
    long total = (long) (days * DAY);
    for (long t = 0; t < total; t += 5000) {
      if (left <= 0) { // nowa czynność
        left = (long) ((3 + g.nextDouble() * 25) * 60000);
        w = constant ? 2 : g.nextInt(3) == 0 ? 0.4 + g.nextDouble() * 0.4 : 1 + g.nextDouble() * 5;
        ch = withCharging && g.nextInt(6) == 0;
        if (g.nextInt(8) == 0) env = envBase + g.nextGaussian() * 3;
      }
      left -= 5000;
      if (total - t < 4 * 3600000L && !Double.isNaN(envLast)) env = envLast;
      double p = Math.max(0.1, w + g.nextGaussian() * w * 0.15), heat = ch ? p + 6 : p;
      temp += ((env + (total - t < DAY ? rNew : r) * heat) - temp) / tau * (5 / 60.0);
      if (t < next) continue;
      next = t + (long) ((g.nextInt(40) == 0 ? 5 + g.nextDouble() * 30 : 0.7 + g.nextDouble() * 0.8) * 60000);
      Detective.Row x = new Detective.Row();
      x.t = T0 + t; x.charging = ch; x.app = "a";
      x.temp = Math.round((temp + g.nextGaussian() * 0.1) / quant) * quant;
      x.watts = g.nextInt(30) == 0 ? Double.NaN : p;
      l.add(x);
    }
    return l;
  }

  static void recover(String name, double quant, double r, double tau, double tol, double maxErr, boolean ch) {
    int good = 0; double worst = 0, wr = 0, wt = 0, we = 0;
    for (int s = 0; s < 10; s++) {
      Thermal.Model m = Thermal.fit(sim(s, 3, r, r, tau, 24, 25, quant, false, ch));
      double a = Math.abs(m.r / r - 1), b = Math.abs(m.tauMin / tau - 1), c = Math.abs(m.env - 25);
      if (m.ok && a < tol && b < tol * 1.5 && c < 2.5) good++;
      worst = Math.max(worst, m.error); wr = Math.max(wr, a); wt = Math.max(wt, b); we = Math.max(we, c);
    }
    ok(good == 10 && worst <= maxErr, String.format(Locale.ROOT, "%s: %d/10, najgorzej R %.0f%%, tau %.0f%%, otoczenie %.1f, blad 5 min %.2f", name, good, wr * 100, wt * 100, we, worst));
  }

  public static void main(String[] a) {
    recover("skok 0.1", 0.1, 3, 14, 0.15, 0.8, false);
    recover("skok 0.5, wolny telefon", 0.5, 4, 28, 0.2, 0.7, false);
    recover("skok 1", 1, 3, 14, 0.25, 1.0, false);
    recover("z ladowaniem", 0.1, 3, 14, 0.15, 0.8, true);

    Thermal.Model m = Thermal.fit(sim(1, 0.06, 3, 3, 14, 24, 24, 0.1, false, false));
    ok(!m.ok, "za malo danych, punktow " + m.points);
    int no = 0; for (int s = 0; s < 10; s++) if (!Thermal.fit(sim(s, 2, 3, 3, 14, 24, 24, 0.1, true, false)).ok) no++;
    ok(no == 10, "stala moc odrzucona " + no + "/10");
    List<Detective.Row> l = sim(3, 2, 3, 3, 14, 24, 24, 0.1, false, false);
    for (Detective.Row r : l) r.charging = true;
    ok(Thermal.fit(l).points == 0 && !Thermal.fit(l).ok, "samo ladowanie = brak modelu");
    l = sim(3, 2, 3, 3, 14, 24, 24, 0.1, false, false);
    Random g = new Random(5); for (Detective.Row r : l) r.temp = 25 + g.nextInt(15);
    ok(!Thermal.fit(l).ok, "losowe temperatury odrzucone");
    l = sim(3, 2, 3, 3, 14, 24, 24, 0.1, false, false);
    for (Detective.Row r : l) if (g.nextInt(50) == 0) r.temp += 6;
    m = Thermal.fit(l); ok(m.ok && Math.abs(m.r - 3) < 0.6, "bledne odczyty nie psuja, R=" + m.r);

    Thermal.Report e = Thermal.report(new ArrayList<>(), T0, 40, 3, false);
    ok(!e.model.ok && e.forecast.isEmpty() && e.body.isEmpty() && e.gain.isEmpty() && Double.isNaN(e.hotBefore) && e.hotToday == 0, "pusta lista");
    ok(!Thermal.fit(null).ok, "null");

    m = new Thermal.Model(); m.r = 3; m.tauMin = 14; m.env = 25;
    double k = m.minutesTo(43, 35, 8);
    ok(Math.abs(m.predict(35, 8, k) - 43) < 1e-9 && m.minutesTo(43, 35, 2) == Double.POSITIVE_INFINITY && m.minutesTo(43, 44, 2) == 0, "minutesTo zgodne z predict");

    long now = T0 + 4 * DAY;
    l = sim(7, 4, 3, 3, 14, 24, 25, 0.1, false, false);
    Thermal.Report p = Thermal.report(l, now, 36, 6.3, false);
    System.out.println("     " + p.forecast + " | " + p.body + " | " + p.gain);
    ok(p.forecast.matches("Przy takim obciążeniu za około \\d+ min będzie 43°\\."), "prognoza progu");
    ok(p.hotToday > 0 && p.hotBefore > 0, "minuty goraca " + Math.round(p.hotToday) + " / " + Math.round(p.hotBefore));
    p = Thermal.report(l, now, 36, 4, false);
    ok(p.forecast.matches(".*(koło) 3[5-9]°\\."), "prognoza spokojna: " + p.forecast);
    ok(Thermal.report(l, now, 36, 4, true).forecast.isEmpty(), "ladowanie = bez prognozy");
    ok(Thermal.report(l, now, 36, Double.NaN, false).forecast.isEmpty(), "brak mocy = bez prognozy");
    ok(Thermal.report(l, now + DAY / 4, 36, 4, false).forecast.isEmpty(), "stare dane = bez prognozy");
    int worse = 0, hot = 0, falsely = 0;
    for (int s = 0; s < 10; s++) {
      if (Thermal.report(sim(s, 4, 2.5, 4.2, 14, 24, 25, 0.1, false, false), now, 36, 3, false).body.contains("gorzej")) worse++;
      if (Thermal.report(sim(s, 4, 3, 3, 14, 24, 38, 0.1, false, false), now, 40, 1, false).body.contains("gorąco")) hot++;
      String b = Thermal.report(sim(s, 4, 3, 3, 14, 24, 25, 0.5, false, false), now, 36, 3, false).body;
      if (b.contains("gorzej") || b.contains("gorąco")) falsely++;
    }
    ok(worse >= 8, "gorsze oddawanie wykryte " + worse + "/10");
    ok(hot >= 9, "gorace otoczenie wykryte " + hot + "/10");
    ok(falsely == 0, "falszywe alarmy " + falsely + "/10");
    if (bad) System.exit(1);
  }
}
