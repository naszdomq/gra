import pl.maciek.chlodnik.core.*;
import java.util.*;
public class HeatT {
    static int bad;
    static void ok(String n, boolean b) { System.out.println((b ? "OK " : "FAIL ") + n); if (!b) bad++; }
    static Detective.Row r(long t, Object... kv) { Detective.Row r = new Detective.Row(); r.t = t; for (int i = 0; i < kv.length; i += 2) r.cpu.put((String) kv[i], ((Number) kv[i + 1]).doubleValue()); return r; }
    public static void main(String[] x) {
        long n = 1_000_000_000L; List<Detective.Row> l = Arrays.asList(r(n - 70_000, "ai.app", 520, "kswapd0", 300), r(n - 10_000, "ai.app", 560, "kswapd0", 700, "a.b", 130));
        ok("ciężka praca", Heat.heavy(l, n)); ok("stare wpisy nie liczą się", !Heat.heavy(l, n + 300_000)); ok("jeden skok to za mało", !Heat.heavy(l.subList(1, 2), n));
        ok("winna apka, nie system", "ai.app".equals(Heat.winner(l, n))); ok("krótki skok nie jest winny", Heat.winner(Arrays.asList(r(n - 70_000, "c.d", 10), r(n - 9000, "c.d", 600)), n) == null);
        ok("gra bez zmian", !Heat.pace(true, 44, true, true)); ok("histereza", Heat.pace(true, 36, false, false) && !Heat.pace(false, 36, false, false) && !Heat.pace(true, 34.9, false, false)); ok("praca przed ciepłem", Heat.pace(false, 30, true, false));
        ok("wynik próby", Heat.effect("true 100 80 90 70") == 1 && Heat.effect("true 100 100 90 88") == 0 && Heat.effect("false 100 100 90 88") == 2 && Heat.effect("") == 2 && Heat.effect("true 0 0 0 0") == 0);
        ok("dawka rośnie z ciepłem", Heat.rest(false, 37.9) == 0 && Heat.rest(false, 38) == 500 && Heat.rest(true, 37) == 500 && Heat.rest(true, 36.4) == 0 && Heat.rest(true, 39.5) == 1000 && Heat.rest(true, 42) == 1500);
        Detective.Row a = r(n - 240_000), b = r(n - 60_000); a.temp = 33; b.temp = 35;
        ok("prognoza", Math.abs(Heat.soon(Arrays.asList(a, b), 36, n) - 38.25) < .01 && Heat.soon(Arrays.asList(b), 36, n) == 36 && Heat.soon(new ArrayList<>(), 36, n) == 36);
        ok("AI hamowane wcześniej", Heat.restAi(false, 37) == 500 && Heat.restAi(true, 36) == 500 && Heat.restAi(true, 35.4) == 0 && Heat.restAi(false, 40.5) == 2500);
        if (bad > 0) System.exit(1);
    }
}
