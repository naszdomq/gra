import pl.maciek.chlodnik.core.*;
import pl.maciek.chlodnik.core.PatchPlan.*;
import java.util.*;
import java.util.function.Consumer;

public class PatchPlanT {
  static boolean bad;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad = true; }
  static final Action SLOW = Action.SLOW, SLEEP = Action.SLEEP;
  static final double NAN = Double.NaN, INF = Double.POSITIVE_INFINITY;

  static App app(String pkg, int unused, double screen, double wake, double cpu, double mah) {
    App a = new App(); a.pkg = pkg; a.label = "Apka"; a.unusedDays = unused; a.screenMin7 = screen;
    a.wakeMin = wake; a.cpuMin = cpu; a.mah = mah; return a;
  }
  static Step one(App a, double h) { List<Step> l = PatchPlan.plan(Arrays.asList(a), h); return l.isEmpty() ? null : l.get(0); }
  static void is(Action want, App a, double h, String m) {
    Step s = one(a, h); Action got = s == null ? null : s.action;
    ok(got == want, m + " -> " + got + (s == null ? "" : " (" + s.why + ")"));
  }
  static App with(App a, Consumer<App> c) { c.accept(a); return a; }

  public static void main(String[] x) {
    // ochrona
    List<Consumer<App>> prot = Arrays.asList(a -> a.guarded = true, a -> a.talk = true, a -> a.keep = true, a -> a.active = true);
    for (int i = 0; i < 4; i++) is(null, with(app("a.b", 90, 0, 500, 300, 900), prot.get(i)), 10, "chroniona nr " + i);
    ok(PatchPlan.plan(Arrays.asList(app("a.b", 90, 0, 0, 0, 0), with(app("a.b", 90, 0, 0, 0, 0), a -> a.keep = true)), 10).isEmpty(), "duplikat: ochrona wygrywa");

    // Facebook z raportu z prawdziwego telefonu: 590 min blokady uśpienia, 70 min na ekranie, brak dostępu do użycia
    is(SLEEP, with(app("com.facebook.katana", -1, NAN, 590, 207, 342), a -> a.fgMin = 70), 17.7, "Facebook z raportu");
    is(SLEEP, with(app("com.facebook.katana", -1, NAN, 590, 207, 342), a -> { a.fgMin = 70; a.system = a.feed = true; }), 17.7, "Facebook wgrany fabrycznie");
    is(SLOW, with(app("a.b", -1, NAN, 590, 207, 342), a -> { a.fgMin = 70; a.system = true; }), 17.7, "część systemu najwyżej rzadziej");
    is(SLOW, with(app("pl.bank.x", 0, 100, 590, 0, 0), a -> a.fgMin = 5), 17.7, "bank najwyżej rzadziej");
    is(SLOW, app("a.b", -1, NAN, 590, 0, 0), 17.7, "bez czasu na ekranie ostrożnie");

    // nieużywane
    is(SLEEP, app("a.b", 34, 0, 5, 0, 0), 10, "34 dni i tło");
    ok("nieużywana od 34 dni, a pracowała w tle".equals(one(app("a.b", 34, 0, 5, 0, 0), 10).why), "tekst z tłem");
    ok("nieużywana od 34 dni".equals(one(app("a.b", 34, 0, 0, 0, 0), 10).why), "tekst bez dowodu nie zmyśla tła");
    is(SLEEP, app("a.b", 30, 0, 0, 0, 0), 10, "30 dni bez dowodu");
    is(SLEEP, app("a.b", 14, 0, 0, 0, 4), 10, "14 dni i ślad pracy");
    is(SLEEP, with(app("a.g", 14, 0, 2, 0, 0), a -> a.game = true), 10, "gra 14 dni i ślad pracy");
    is(SLOW, app("a.b", 29, 0, 0, 0, 0), 10, "29 dni bez dowodu");
    is(SLOW, app("a.b", 13, 0, 2, 0, 0), 10, "13 dni, słaby dowód");
    is(SLOW, app("a.b", 7, 0, 0, 0, 0), 10, "7 dni");
    is(null, app("a.b", 6, 0, 0, 0, 0), 10, "6 dni bez dowodu");

    // dowody wobec ekranu
    is(SLEEP, app("a.b", 1, 5, 120, 0, 0), 10, "dużo czuwania, mało ekranu");
    is(SLEEP, app("a.b", 1, 5, 0, 60, 0), 10, "dużo procesora, mało ekranu");
    is(SLEEP, app("a.b", 1, 5, 0, 0, 400), 10, "dużo baterii, mało ekranu");
    is(SLOW, app("a.b", 1, 5, 25, 0, 0), 10, "umiarkowane czuwanie");
    is(SLOW, app("a.b", 1, 5, 0, 20, 0), 10, "umiarkowany procesor");
    is(SLOW, app("a.b", 1, 5, 0, 0, 100), 10, "umiarkowana bateria");
    is(null, app("a.b", 0, 200, 150, 200, 900), 10, "zużycie tłumaczy ekran");
    is(null, with(app("a.g", 0, 45, 45, 150, 700), a -> a.game = true), 10, "gra: zużycie tłumaczy granie");
    is(SLOW, app("a.b", 0, 200, 500, 0, 0), 10, "często używana, dużo tła: tylko rzadziej");
    is(null, app("a.b", 1, 5, 25, 0, 0), 48, "to samo zużycie w 48 h to mało");

    // dokładny czas na ekranie w okresie statystyk
    is(null, app("a.b", 0, 300, 200, 400, 900), 8, "ekran z tygodnia zasłania pracę w tle");
    is(SLOW, with(app("a.b", 0, 300, 200, 400, 900), a -> a.fgMin = 0), 8, "ale w tym czasie nie była na ekranie, a jest często używana");
    is(SLEEP, with(app("a.b", 0, 50, 200, 400, 900), a -> a.fgMin = 0), 8, "to samo, mało używana");
    is(null, with(app("a.b", 0, 300, 100, 200, 900), a -> a.fgMin = 120), 8, "dokładny ekran tłumaczy zużycie");
    is(null, with(app("a.b", 0, 200, 150, 200, 900), a -> a.fgMin = NAN), 10, "nieznany dokładny czas: jak dawniej");

    // dziennik powodów
    Map<String, String> why = new HashMap<>();
    List<Step> done = PatchPlan.plan(Arrays.asList(app("a.sen", 40, 0, 5, 0, 0), app("a.nic", 2, 0, 0, 1, 0), with(app("a.moja", 90, 0, 0, 0, 0), a -> a.keep = true),
        with(app("a.sys", 90, 0, 0, 0, 0), a -> { a.guarded = true; a.shield = "ważna"; })), 10, why);
    ok(done.size() == 1 && done.get(0).any && !done.get(0).heavy && !why.containsKey("a.sen"), "krok mówi, czy są dowody");
    ok(why.get("a.nic").equals("mało pracy w tle: na godzinę 0.1 min procesora, 0.0 min czuwania, 0.0 mAh, ostatnio używana 2 dni temu"), "powód: " + why.get("a.nic"));
    ok(why.get("a.moja").equals("wybrana przez Ciebie") && why.get("a.sys").equals("ważna"), "powód ochrony");
    why.clear(); PatchPlan.plan(Arrays.asList(app("a.nic", 0, 0, 9, 9, 9)), 0.4, why);
    ok(why.get("a.nic").equals("za mało danych z baterii, ostatnio używana dziś"), "powód: " + why.get("a.nic"));

    // systemowe
    is(null, with(app("a.s", 90, 0, 20, 0, 0), a -> a.system = true), 10, "systemowa bez mocnego dowodu");
    is(SLOW, with(app("a.s", 90, 0, 300, 0, 0), a -> a.system = true), 10, "systemowa z mocnym dowodem");
    is(null, with(app("a.s", 90, 0, 300, 0, 0), a -> a.system = true), 0.5, "systemowa, krótkie statystyki");

    // brak danych o użyciu
    is(null, app("a.b", -1, 0, 25, 0, 0), 10, "nieznane użycie, umiarkowany dowód");
    is(SLOW, app("a.b", -1, 0, 300, 0, 0), 10, "nieznane użycie, mocny dowód");
    is(null, app("a.b", 40, 30, 0, 0, 0), 10, "40 dni, ale ekran w tym tygodniu: sprzeczne");
    is(null, app("a.b", 1, NAN, 25, 0, 0), 10, "ekran NaN, umiarkowany dowód");
    is(SLOW, app("a.b", 1, NAN, 300, 0, 0), 10, "ekran NaN, mocny dowód");
    is(SLEEP, app("a.b", 40, NAN, 0, 0, 0), 10, "ekran NaN, 40 dni");

    // krótkie statystyki
    for (double h : new double[]{0.9, 0, -3, NAN, INF}) {
      is(null, app("a.b", 1, 0, 50, 50, 500), h, "statystyki " + h + ": dowody pominięte");
      is(SLOW, app("a.b", 20, 0, 50, 0, 0), h, "statystyki " + h + ": 20 dni");
      is(SLEEP, app("a.b", 31, 0, 50, 0, 0), h, "statystyki " + h + ": 31 dni");
    }
    is(SLEEP, app("a.b", 1, 0, 30, 0, 0), 1, "statystyki równo 1 h");

    // delikatne
    String[][] care = {{"pl.mbank", "mBank"}, {"pl.pkobp.iko", "IKO"}, {"pl.ing.mojeing", "Moje ING"}, {"com.azure.authenticator", "Auth"},
      {"pl.gov.mobywatel", "mObywatel"}, {"x.y", "Zdrowie"}, {"x.y", "Budzik"}, {"com.tuya.smart", "Tuya"}, {"com.citynav.jakdojade.pl.android", "Jakdojade"},
      {"pl.x", "Bilety PKP"}, {"com.spotify.music", "Spotify"}, {"x.y", "Podróżnik"}};
    for (String[] c : care) {
      is(SLOW, with(app(c[0], 45, 0, 300, 0, 0), a -> a.label = c[1]), 10, c[1] + " 45 dni");
      is(SLOW, with(app(c[0], 1, 0, 300, 0, 0), a -> a.label = c[1]), 10, c[1] + " mocny dowód");
      is(SLOW, with(app(c[0], 90, 0, 300, 0, 0), a -> a.label = c[1]), 10, c[1] + " 90 dni: nigdy nie usypiam");
    }
    is(SLEEP, with(app("com.fishing.game", 45, 0, 0, 0, 0), a -> a.label = "Fishing"), 10, "\"ing\" w środku słowa to nie bank");

    // kolejność i limit
    List<App> many = new ArrayList<>();
    for (int i = 0; i < 60; i++) many.add(app("p." + i, 1, 0, 100 + i, 0, 0));
    many.add(app("z.idle", 300, 0, 0, 0, 0));
    List<Step> l = PatchPlan.plan(many, 10);
    ok(l.size() == 40, "limit 40");
    why.clear(); PatchPlan.plan(many, 10, why);
    ok(why.size() == 21 && why.get("p.0").contains("limit"), "ponad limit też ma powód");
    ok(l.get(0).pkg.equals("p.59") && l.get(39).pkg.equals("p.20"), "najmocniejsze dowody pierwsze");
    Collections.shuffle(many, new Random(1));
    List<Step> l2 = PatchPlan.plan(many, 10); boolean same = true;
    for (int i = 0; i < 40; i++) same &= l.get(i).pkg.equals(l2.get(i).pkg);
    ok(same, "wynik nie zależy od kolejności danych");
    l = PatchPlan.plan(Arrays.asList(app("a", 40, 0, 0, 0, 0), app("b", 90, 0, 0, 0, 0), app("c", 8, 0, 9, 0, 0)), 10);
    ok(l.get(0).pkg.equals("c") && l.get(1).pkg.equals("b"), "dowód przed samym nieużywaniem, potem dłużej nieużywane");
    ok(PatchPlan.plan(Arrays.asList(app("a", 40, 0, 0, 0, 0), app("a", 40, 0, 0, 0, 0)), 10).size() == 1, "duplikat raz");

    // śmieci na wejściu
    ok(PatchPlan.plan(null, 10).isEmpty(), "null");
    ok(PatchPlan.plan(new ArrayList<>(), 10).isEmpty(), "pusta lista");
    ok(PatchPlan.plan(Arrays.asList(null, new App(), app(" ", 90, 0, 0, 0, 0)), 10).isEmpty(), "null, pusta aplikacja, pusty pakiet");
    is(null, app("a.b", 1, 0, NAN, NAN, NAN), 10, "NaN w dowodach");
    is(null, app("a.b", 1, 0, INF, -5, -INF), 10, "nieskończoność i ujemne");
    is(SLEEP, app("a.b", 1, 0, NAN, 60, NAN), 10, "NaN nie zasłania dobrego dowodu");
    Step s = one(with(app("a.b", 40, 0, 0, 0, 0), a -> a.label = null), 10);
    ok(s != null && "a.b".equals(s.label), "brak nazwy -> pakiet");
    if (bad) System.exit(1);
  }
}
