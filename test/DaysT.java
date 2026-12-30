import pl.maciek.chlodnik.core.*;
import java.time.*;
import java.util.*;

/** Podsumowania dni, zdanie „co teraz” i dziennik po ludzku. */
public class DaysT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static void eq(double a, double b, String m) { ok(Math.abs(a - b) < 0.02 || Double.isNaN(a) && Double.isNaN(b), m + " = " + a + " (ma być " + b + ")"); }
  static void eq(String a, String b, String m) { ok(a.equals(b), m + ": " + a + (a.equals(b) ? "" : " (ma być " + b + ")")); }
  static final ZoneId Z = ZoneId.of("Europe/Warsaw");
  static final LocalDate D = LocalDate.of(2026, 12, 29);

  static Detective.Row row(LocalDate d, double min, double temp, boolean screen, boolean plug, String app, Object... cpu) {
    var r = new Detective.Row();
    r.t = d.atStartOfDay(Z).toInstant().toEpochMilli() + (long) (min * 60_000);
    r.temp = temp; r.screen = screen; r.charging = plug; r.app = app; r.skin = 30;
    for (int i = 0; i < cpu.length; i += 2) r.cpu.put((String) cpu[i], ((Number) cpu[i + 1]).doubleValue());
    return r;
  }
  static Days.Day day(int ago, double hours, double max, double hot, String app) {
    var d = new Days.Day(); d.date = D.minusDays(ago); d.hours = hours; d.max = max; d.hot = hot; d.app = app; return d;
  }
  /** Od najstarszego: szczyty kolejnych dni, ostatni to wczoraj. */
  static List<Days.Day> days(double... max) {
    var l = new ArrayList<Days.Day>();
    for (int i = 0; i < max.length; i++) l.add(day(max.length - i, 12, max[i], 0, "9.0"));
    return l;
  }
  static Diagnoser.App app(String pkg, String label, double cpu, boolean browser, boolean guarded) {
    var a = new Diagnoser.App(); a.pkg = pkg; a.label = label; a.cpu = cpu; a.browser = browser; a.guarded = guarded; return a;
  }

  public static void main(String[] x) {
    // --- jeden dzień ---
    var r = new ArrayList<Detective.Row>();
    for (int m = 0; m <= 600; m += 10) r.add(row(D, m, 30, false, false, ""));
    for (int m = 610; m <= 640; m += 10) r.add(row(D, m, 40.5, true, m > 620, "com.gra", "com.gra", 150, "com.tlo", 60, "system_server", 20));
    r.add(row(D, 650, 36.5, true, false, "com.gra", "com.gra", 10));
    r.add(row(D.plusDays(1), 5, 45, true, false, "com.gra", "com.gra", 100));
    var d = Days.sum(r, D, Z);
    eq(d.max, 40.5, "najwyższa temperatura, jutro się nie liczy"); eq(d.hours, 650 / 60.0, "godziny zapisu"); eq(d.screen, 40 / 60.0, "ekran włączony");
    // 30° → 40,5° w 10 minut: powyżej 38,5° jest 2/10,5 tego czasu; potem 30 minut; potem 40,5° → 36,5° to połowa z 10 minut
    eq(d.hot, 10 * 2 / 10.5 + 30 + 5, "minuty od 38,5° z przejściami"); eq(d.plug, 25, "z tego na kablu"); eq(d.back, 4 * 10 * 80 / 650.0, "praca poza ekranem");
    eq(d.who, "com.gra", "najwięcej pracowała"); ok(Double.isNaN(d.drain), "bez poziomu baterii nie ma spadku");
    ok(d.good() && !Days.sum(r, D.minusDays(1), Z).good() && Double.isNaN(Days.sum(r, D.minusDays(1), Z).max), "dzień bez wpisów niczego nie udaje");
    ok(Days.sum(new ArrayList<>(), D, Z).who.isEmpty(), "pusta skrzynka");
    var q = List.of(row(D, 0, 30, false, false, ""), row(D, 300, 39, false, false, "")); d = Days.sum(q, D, Z);
    eq(d.hours, 25 / 60.0, "długa przerwa to nie zapis"); eq(d.hot, 0, "ani gorąco"); ok(Double.isNaN(d.back), "ani praca w tle");
    var no = row(D, 40, 30, false, false, ""); no.skin = Double.NaN; var no2 = row(D, 80, 30, false, false, ""); no2.skin = Double.NaN;
    ok(Double.isNaN(Days.sum(List.of(row(D, 15, 30, false, false, ""), no, no2), D, Z).back), "bez pełnego dostępu praca w tle jest nieznana, a nie zerowa");
    var hurt = row(D, 5, Double.NaN, false, false, ""); eq(Days.sum(List.of(row(D, 1, 33, false, false, ""), hurt), D, Z).max, 33, "uszkodzona temperatura");
    var lv = new ArrayList<Detective.Row>(); for (int i = 0; i < 4; i++) { var v = row(D, i * 60, 30, false, false, ""); v.level = 80 - i * 2; lv.add(v); }
    eq(Days.sum(lv, D, Z).drain, 2, "spadek bez ekranu"); eq(Days.sum(lv.subList(0, 1), D, Z).drain, Double.NaN, "jeden wpis nie mówi o spadku");

    // --- kto pracował ---
    r.clear(); r.add(row(D, 0, 30, false, false, ""));
    for (int m = 2; m <= 60; m += 2) r.add(row(D, m, 31, false, false, "", "com.tt", 200, "com.maly", 10, "surfaceflinger", 40));
    for (int m = 62; m <= 100; m += 2) r.add(row(D, m, 34, true, false, "com.chrome", "com.chrome", 180, "com.tt", 30, "system_server", 70, "dex2oat64", 90));
    r.add(row(D, 102, 34, true, false, "com.skok", "com.skok", 390));
    var l = Days.loads(r, r.get(0).t, Long.MAX_VALUE);
    ok(l.size() == 3 && l.get(0).name.equals("com.tt") && l.get(1).name.equals("com.chrome") && l.get(2).name.equals(Days.ANDROID), "kolejność: praca, nie sam czas; krótki skok i drobiazgi odpadają " + l.size());
    eq(l.get(0).minutes, 100, "TikTok: minuty"); eq(l.get(0).back / l.get(0).work, 1, "zawsze w tle"); eq(l.get(1).back, 0, "Chrome tylko na ekranie"); eq(l.get(1).cpu(), 180, "Chrome średnio");
    ok(Days.loads(r, r.get(35).t, Long.MAX_VALUE).get(0).name.equals("com.chrome"), "od wybranej chwili"); ok(Days.loads(List.of(), 0, 9).isEmpty(), "nikt");
    long now = r.get(r.size() - 1).t + 30_000;
    eq(Days.lately(r, now).name, "com.skok", "przed chwilą");
    ok(Days.lately(r, now + 10 * 60_000) == null && Days.lately(List.of(), now) == null && Days.lately(r.subList(0, 1), r.get(0).t) == null, "dawno temu to nie przed chwilą");
    eq(Days.time(200), "3 godz. 20 min", "czas"); eq(Days.time(120), "2 godz.", "czas równy"); eq(Days.time(0.2), "1 min", "czas krótki");

    // --- wiele dni ---
    var one = day(1, 11.5, 39.7, 16, "9.0"); one.who = "com.tt"; one.drain = 3.77; one.plug = 10;
    var back = Days.read(Days.write(List.of(one)) + "śmieci\n2026-13-45;1;1;1;1;1;1;1;;\n\n");
    ok(back.size() == 1 && back.get(0).line().equals(one.line()) && Double.isNaN(back.get(0).back), "zapis i odczyt: " + one.line()); ok(Days.read(null).isEmpty() && Days.read("").isEmpty(), "jeszcze nic nie zapisano");
    r.clear(); for (int a = 3; a >= 0; a--) for (int m = 0; m < 24 * 60; m += 20) r.add(row(D.minusDays(a), m, 30 + a, false, false, ""));
    var old = day(2, 9, 50, 0, "8.5");
    var f = Days.fill(List.of(old), r, D, Z, "9.0", D.minusDays(1));
    ok(f.size() == 3 && f.get(0).max == 33 && f.get(0).app.isEmpty() && f.get(1) == old && f.get(2).app.equals("9.0") && f.get(2).max == 31, "dopisuje tylko brakujące, bez dzisiejszego, z wersją");
    ok(Days.fill(f, r, D, Z, "9.1", D).get(2).app.equals("9.0"), "po aktualizacji zapisany dzień zostaje przy swojej wersji");
    var many = new ArrayList<Days.Day>(); for (int a = 90; a > 0; a--) many.add(day(a, 9, 30, 0, "")); many.add(day(-3, 9, 30, 0, ""));
    f = Days.fill(many, List.of(), D, Z, "9.0", D); ok(f.size() == 60 && f.get(59).date.equals(D.minusDays(1)), "trzyma 60 dni, a dni z przyszłości odrzuca");

    // --- zdanie na ekran główny ---
    eq(Days.say(37.2, days(39.4, 39.4, 39.4, 39.4, 39.4), D), "Dziś najwyżej 37,2°. Średnio w zeszłym tygodniu 39,4°.", "wzór"); eq(Days.say(37, days(39, 40), D), "Dziś najwyżej 37,0°. Średnio w poprzednich dniach 39,5°.", "dwa dni");
    eq(Days.say(37.2, days(39.7), D), "Dziś najwyżej 37,2°, wczoraj 39,7°.", "jeden dzień"); eq(Days.say(37.2, List.of(day(1, 3, 40, 0, "")), D), "Dziś najwyżej 37,2°. Do porównania za mało danych, wróć jutro.", "wczoraj było za mało zapisu");
    eq(Days.say(37.2, List.of(day(20, 12, 40, 0, "")), D), "Dziś najwyżej 37,2°. Do porównania za mało danych, wróć jutro.", "sprzed trzech tygodni"); eq(Days.say(Double.NaN, days(39), D), "", "nic nie wiadomo");
    eq(Days.say(37.2, List.of(day(3, 12, 40, 0, ""), day(1, 2, 45, 0, "")), D), "Dziś najwyżej 37,2°. Średnio w poprzednich dniach 40,0°.", "krótki dzień się nie liczy");

    // --- ocena ---
    ok(Days.compare(days(), D).need == 5 && Days.compare(days(39, 39, 39, 39), D).need == 1 && Days.compare(days(39, 39, 39, 39, 39), D).need == 0, "ile dni brakuje");
    eq(Days.text(Days.compare(days(39, 39, 39, 39), D)), "Żeby ocenić, czy jest lepiej, mam za mało danych. Wróć jutro.", "za mało"); ok(Days.text(Days.compare(days(39), D)).endsWith("Wróć za 4 dni."), "za mało: cztery dni");
    eq(Days.text(Days.compare(days(39.5, 39.7, 39.6, 38, 37.9, 37.8), D)), "Najwyższa temperatura dnia: ostatnio średnio 37,9°, wcześniej 39,6°. Jest lepiej.", "lepiej");
    ok(Days.compare(days(37, 37, 37.2, 39, 39, 39.5), D).better == -1, "gorzej"); ok(Days.compare(days(39, 39, 39, 38.6, 38.5, 38.7), D).better == 0, "pół stopnia to nie poprawa");
    ok(Days.compare(days(35, 42, 36, 41, 35, 40, 34), D).better == 0, "przy dużych wahaniach średnia niczego nie dowodzi");
    var h = days(39, 39, 39, 39, 39, 39); for (int i = 0; i < 6; i++) h.get(i).hot = i < 3 ? 40 : 5; ok(Days.compare(h, D).better == 1, "ten sam szczyt, ale dużo krócej"); for (int i = 0; i < 6; i++) h.get(i).hot = i < 3 ? 8 : 1; ok(Days.compare(h, D).better == 0, "kilka minut to za mało");
    var gap = days(39, 39, 39, 39, 39, 39, 36, 36, 36); for (var g : gap) g.date = g.date.minusDays(10); ok(Days.compare(gap, D).need == 3, "po przerwie w zapisie czeka na nowe dni");
    var shorts = days(39, 39, 39, 36, 36, 36); shorts.get(5).hours = 2; ok(Days.compare(shorts, D).need == 0 && Days.compare(shorts, D).last.size() == 3 && Days.compare(shorts, D).before.size() == 2, "dzień z krótkim zapisem się nie liczy");

    // --- raport ---
    var rep = days(39.5, 39.7, 39.6, 39.6, 39.5, 39.7, 38, 37.9, 37.8); for (int i = 0; i < 6; i++) rep.get(i).app = "8.5";
    var t = new Days.Day(); t.date = D; t.hours = 5; t.max = 37.2; t.who = "com.zhiliaoapp.musically"; t.app = "9.0"; t.hot = 12; t.plug = 9; t.back = 88.4; t.drain = 1.1;
    var o = Days.report(rep, t); for (String s : o) System.out.println("     " + s);
    ok(o.size() == 10 && o.get(0).startsWith("Jest lepiej. ") && o.get(0).contains("szczyt 39,6 → 37,9°") && o.get(0).endsWith("wersja apki: 8.5 → 9.0."), "ocena na początku, najwyżej 8 dni");
    eq(o.get(2), "29.12 (dziś) | 5 h | 37,2° | 12 min, na kablu 9 | 0 h | 88,4% | 1,1 %/h | com.zhiliaoapp.musically | 9.0", "wiersz dnia"); ok(o.get(5).startsWith("26.12 ") && o.get(5).endsWith("9.0 (nowa)") && o.get(6).endsWith("| 8.5"), "zmiana wersji zaznaczona");
    for (String s : o) ok(s.length() < 400, "wiersz mieści się w raporcie: " + s.length());
    o = Days.report(days(), Days.sum(List.of(), D, Z)); ok(o.size() == 3 && o.get(0).startsWith("Za mało danych") && o.get(2).contains("| brak |"), "raport pierwszego dnia: " + o);

    // --- co teraz ---
    var chrome = app("com.android.chrome", "Chrome", 183, true, false); var tt = app("com.tt", "TikTok", 198.4, false, false); var gms = app("com.google.android.gms", "Usługi Google Play", 64, false, true); var sys = app(null, "system_server", 60, false, false);
    var n = Now.of(37.2, false, List.of(sys, app("com.a", "A", 12, false, false)), null); ok(n.text.equals("Spokój, nic nie grzeje") && n.act == Now.Act.NONE, n.text);
    n = Now.of(37.2, false, List.of(chrome, sys), null); ok(n.text.equals("Grzeje: Chrome, 180% rdzenia") && n.act == Now.Act.TABS && n.app == chrome, n.text);
    n = Now.of(30, false, List.of(gms, tt, chrome), null); ok(n.text.equals("Grzeje: TikTok, 200% rdzenia") && n.act == Now.Act.STOP && n.app == tt, "najmocniejsza apka: " + n.text);
    n = Now.of(30, false, List.of(gms), chrome); ok(n.text.equals("Grzeje: Usługi Google Play, 65% rdzenia") && n.act == Now.Act.NONE, "tej nie wolno ruszyć: " + n.text); ok(Now.of(39, false, List.of(gms), null).act == Now.Act.COOL, "ciepła bateria: zostaje chłodzenie");
    n = Now.of(37, true, List.of(tt), null); ok(n.text.equals("Grzeje ładowanie i TikTok, 200% rdzenia") && n.act == Now.Act.STOP, n.text); n = Now.of(37, true, List.of(), chrome); ok(n.text.equals("Grzeje ładowanie") && n.act == Now.Act.NONE, n.text); ok(Now.of(36.9, true, List.of(), null).text.startsWith("Spokój"), "chłodne ładowanie to spokój");
    n = Now.of(34, false, List.of(sys), chrome); ok(n.text.equals("Przed chwilą: Chrome, 180% rdzenia") && n.act == Now.Act.TABS, n.text); n = Now.of(34, false, null, tt); ok(n.text.equals("Przed chwilą: TikTok, 200% rdzenia") && n.act == Now.Act.NONE, "już cicho, nie ma czego zatrzymywać: " + n.text);
    ok(Now.of(34, false, null, null).text.equals("Sprawdzam, co grzeje…"), "przed pierwszym pomiarem"); n = Now.of(34, false, List.of(sys, app(null, "dex2oat64", 211, false, false)), null); ok(n.text.equals("Grzeje: system Android, 270% rdzenia") && n.act == Now.Act.NONE, n.text);
    n = Now.of(40, false, List.of(sys), null); ok(n.text.equals("Bateria jest ciepła, ale nic jej teraz nie grzeje") && n.act == Now.Act.COOL, n.text); ok(Now.of(43, false, List.of(), null).text.startsWith("Bateria jest gorąca"), "43°");

    // --- dziennik ---
    var at = LocalDateTime.of(2026, 1, 2, 10, 0);
    String log = "2.01 09:50  Uspokoiłem: Facebook (46% → 3%)\n2.01 09:45  Zatrzymałem na Twoją prośbę: TikTok, 198% → 0%\n2.01 09:44  TikTok: zatrzymana. Do ponownego otwarcia nie będzie wysyłać powiadomień.\n2.01 09:20  39,5°: Facebook grzeje w tle\n"
        + "2.01 09:10  Uspokoiłem: Facebook (51% → 0%)\n2.01 08:00  Uspokoiłem: Facebook (30% → 1%)\n1.01 23:59  Uspokoiłem: Facebook (30% → 1%)\n1.01 20:00  Zatrzymałem zryw w tle: 9GAG zajmowała 34% rdzenia przez 6 min, teraz 0%. Bateria 36,1°\n"
        + "31.12 12:00  Chłodzenie: 39,5° → 36,4° w 12 min. Telefon ostygł.\n31.12 11:48  Chłodzenie od 39,5°\n31.12 10:00  Pilnowanie włączone\n31.12 09:00  Łatka założona, zmian: 1\n31.12 08:59  Nowa wersja Chłodnika, powtarzam leczenie\n"
        + "30.12 07:00  Facebook nie odpuszcza (46% → 40%)\n30.12 06:00  Zryw w tle nie ustąpił: Messenger zajmowała 30% rdzenia przez 5 min, teraz 29%. Bateria 30,0°\n30.12 05:00  Facebook: zatrzymana, bo od 5 min po cichu trzymała włączony dźwięk\n"
        + "30.12 04:00  Wyłącznik do snu: wcisnąłem pauzę\n30.12 03:00  Sprawdziłem apki z pełnych danych baterii, nowe ograniczenia: 0\n30.12 02:00  Strażnik nie wystartował po uruchomieniu telefonu: X\n29.02 01:00  zły dzień\nzły wiersz\n\n";
    var ds = Diary.deeds(log, at); for (var e : ds) System.out.println("     " + Diary.when(e.at, at) + " x" + e.times + " " + e.text);
    ok(ds.size() == 9, "zostają same działania: " + ds.size()); eq(ds.get(0).text, "Uspokoiłem: Facebook, 46% → 3%", "ostatnie liczby"); ok(ds.get(0).times == 3, "trzy razy tego samego dnia"); ok(ds.get(1).text.equals("Zatrzymałem na Twoją prośbę: TikTok, 198% → 0%") && ds.get(1).times == 1, "jedno zatrzymanie, choć dwa wpisy");
    ok(ds.get(2).times == 1 && Diary.when(ds.get(2).at, at).equals("wczoraj 23:59"), "wczorajsze osobno"); eq(ds.get(3).text, "Zatrzymałem w tle: 9GAG, 34% → 0%", "zryw"); eq(ds.get(4).text, "Chłodziłem telefon: 39,5° → 36,4° w 12 min", "chłodzenie"); ok(ds.get(4).at.getYear() == 2025, "grudzień w styczniu to zeszły rok");
    eq(ds.get(5).text, "Nie udało się uspokoić: Facebook, 46% → 40%", "porażki też mówię"); eq(ds.get(6).text, "Nie udało się zatrzymać: Messenger, 30% → 29%", "porażka zrywu"); eq(ds.get(7).text, "Zatrzymałem: Facebook, bo po cichu trzymała włączony dźwięk", "ciche granie"); eq(ds.get(8).text, "Wyłącznik do snu: wcisnąłem pauzę", "nieznany wpis bez zmian");
    ok(Diary.deeds(null, at).isEmpty() && Diary.deeds("", at).isEmpty(), "pusty dziennik"); eq(Diary.when(LocalDateTime.of(2025, 12, 27, 9, 3), at), "27.12 9:03", "dawniej"); eq(Diary.when(at.minusMinutes(5), at), "dziś 9:55", "dzisiaj");
    long ms = D.atTime(18, 53).atZone(Z).toInstant().toEpochMilli();
    var z = Diary.frozen(List.of(ms + "|com.ubercab:svc|4.1|0.0", ms - 60_000 + "|com.b|3.0|0", "zły|a|b|c", ms - 48 * 3600_000L + "|com.c|9|0"), Z, p -> p.equals("com.ubercab") ? "Uber" : p);
    ok(z.text.equals("Zamroziłem w pamięci: Uber, 4% → 0%") && z.times == 2 && z.at.getHour() == 18, "zamrażarka: " + z.text + " x" + z.times); ok(Diary.frozen(List.of(), Z, p -> p) == null, "zamrażarka jeszcze nic nie zrobiła");

    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }
}
