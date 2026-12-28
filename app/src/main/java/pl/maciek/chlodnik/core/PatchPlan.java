package pl.maciek.chlodnik.core;

import java.text.Normalizer;
import java.util.*;

/** Plan „łatki": którym aplikacjom ograniczyć pracę w tle. Najpierw dowody; w razie wątpliwości łagodniej albo wcale. */
public final class PatchPlan {
  private PatchPlan() {}

  public enum Action { SLOW /* rzadsza praca w tle */, SLEEP /* brak pracy w tle do otwarcia */ }

  public static final class App {
    public String pkg, label;
    public int unusedDays = -1;                       // dni od ostatniego użycia, -1 = nie wiadomo
    public double screenMin7, mah, wakeMin, cpuMin;   // ekran: 7 dni; reszta: od ładowania
    public double fgMin = Double.NaN;                 // ekran w tym samym czasie co statystyki, NaN = nie wiadomo
    public boolean guarded, talk, keep, active, game, system;
    public boolean feed;                              // Facebook, TikTok i podobne: nic pilnego, a często pracują w tle
    public String shield;                             // dlaczego jest chroniona, do dziennika
  }

  public static final class Step {
    public String pkg, label, why;
    public Action action;
    /** Statystyki pokazują jakąkolwiek lub dużą pracę w tle, a nie samo nieużywanie. */
    public boolean any, heavy;
  }

  static final int MAX = 40;
  /** Progi na godzinę statystyk, już po odjęciu pracy, którą tłumaczy ekran: {czuwanie min, procesor min, mAh}. */
  private static final double[] EXTREME = {15, 9, 45}, HEAVY = {6, 3, 15}, MODERATE = {1.5, 0.75, 4}, ANY = {0.1, 0.05, 0.3};
  /** Ile {czuwania, procesora (suma rdzeni), mAh} może uczciwie zużyć minuta na ekranie. */
  private static final double[] PER_SCREEN = {1, 2, 10}, PER_SCREEN_GAME = {1, 4, 18};
  /** Do tylu minut na ekranie w tygodniu aplikacja jest „mało używana". */
  private static final double LOW_SCREEN = 60;

  /** Fragmenty nazw (bez polskich znaków): tu uśpienie może zaszkodzić. */
  private static final String[] CARE = {
    // banki, płatności, logowanie, dokumenty
    "bank", "santander", "millennium", "pekao", "peopay", "revolut", "paypal", "wallet", "portfel", "walletnfcrel",
    "authenticator", "authy", "uwierzytelni", "obywatel",
    // zdrowie
    "health", "zdrowi", "internetowe konto pacjenta", "medic", "medyc", "glucose", "glukoz", "dexcom", "freestylelibre",
    "librelink", "cukrzyc", "diabet", "mysugr", "garmin", "fitbit",
    // budziki
    "alarm", "budzik", "zegar", "clock",
    // inteligentny dom
    "smarthome", "smart home", "smartthings", "smartlife", "smart life", "tuya", "homeassistant", "home assistant",
    "chromecast.app", "google home", "ewelink", "coolkit", "supla", "fibaro", "tahoma", "philips.lighting",
    // bilety i przejazdy
    "bilet", "ticket", "jakdojade", "koleo", "bilkom", "skycash", "mobilet", "mpay", "intercity", "moovit",
    "podroznik", "flixbus", "autopay", "anypark",
    // muzyka przy zgaszonym ekranie, VPN, klawiatury, zegarki
    "spotify", "music", "muzyk", "podcast", "audiobook", "vpn", "keyboard", "klawiatur", "wearable",
  };
  /** Krótkie nazwy — tylko jako całe słowo. */
  private static final Set<String> CARE_WORDS = new HashSet<>(Arrays.asList(
    "ing", "pko", "iko", "bnp", "bnpparibas", "blik", "otp", "2fa", "totp", "ikp", "hue", "pkp", "mpk", "ztm", "etoll"));

  private static final class Hit { Step s; double score; int unused; }

  public static List<Step> plan(List<App> apps, double hours) { return plan(apps, hours, new HashMap<>()); }

  /** skipped: pakiet -> dlaczego nic z nim nie robimy. */
  public static List<Step> plan(List<App> apps, double hours, Map<String, String> skipped) {
    List<Step> out = new ArrayList<>();
    if (apps == null) return out;
    // ta sama aplikacja dwa razy: ochrona jednego wpisu chroni wszystkie
    Set<String> off = new HashSet<>();
    for (App a : apps) if (a != null && a.pkg != null && (a.guarded || a.talk || a.keep || a.active)) {
      off.add(a.pkg);
      skipped.put(a.pkg, a.shield != null ? a.shield : a.guarded ? "część systemu" : a.keep ? "wybrana przez Ciebie" : a.talk ? "potrzebna" : "teraz w użyciu");
    }
    Map<String, Hit> best = new HashMap<>();
    for (App a : apps) {
      if (a == null || a.pkg == null || a.pkg.trim().isEmpty() || off.contains(a.pkg)) continue;
      double[] x = new double[3];
      Hit h = judge(a, hours, x);
      if (h == null) { skipped.put(a.pkg, idle(a, hours, x)); continue; }
      Hit old = best.get(a.pkg);
      if (old == null || ORDER.compare(h, old) < 0) best.put(a.pkg, h);
    }
    List<Hit> l = new ArrayList<>(best.values());
    l.sort(ORDER);
    for (Hit h : l) if (out.size() < MAX) out.add(h.s); else skipped.put(h.s.pkg, "ponad limit " + MAX + " apek naraz");
    for (Step s : out) skipped.remove(s.pkg);
    return out;
  }

  private static final Comparator<Hit> ORDER = (a, b) -> {
    int c = Double.compare(b.score, a.score);
    if (c == 0) c = Integer.compare(b.unused, a.unused);
    return c != 0 ? c : a.s.pkg.compareTo(b.s.pkg);
  };

  /** Od tylu godzin statystyk liczymy cokolwiek na godzinę. */
  public static boolean enough(double hours) { return hours >= 1 && !Double.isInfinite(hours); } // NaN też odpada

  private static String idle(App a, double hours, double[] x) {
    String s = a.unusedDays >= 0 ? ", ostatnio używana " + (a.unusedDays == 0 ? "dziś" : a.unusedDays + " dni temu") : "";
    return (enough(hours) ? String.format(Locale.ROOT, "mało pracy w tle: na godzinę %.1f min procesora, %.1f min czuwania, %.1f mAh", x[1], x[0], x[2])
                          : "za mało danych z baterii") + s;
  }

  /** x: praca w tle na godzinę {czuwanie, procesor, mAh}. */
  private static Hit judge(App a, double hours, double[] x) {
    boolean stats = enough(hours);
    boolean screenKnown = a.screenMin7 >= 0 && !Double.isInfinite(a.screenMin7);
    double screen = screenKnown ? a.screenMin7 : 0;
    int unused = a.unusedDays < 0 ? -1 : a.unusedDays;
    if (unused > 7 && screen >= 1) unused = -1;                // dane sobie przeczą
    boolean known = unused >= 0 && screenKnown;

    double[] raw = {a.wakeMin, a.cpuMin, a.mah};
    double score = 0; int top = 0;
    if (stats) {
      // Bez dokładnego czasu zakładamy na korzyść aplikacji, że cały ekran z tygodnia przypadł na okres statystyk.
      double fg = Math.min(a.fgMin >= 0 ? a.fgMin : screen, hours * 60);
      double[] per = a.game ? PER_SCREEN_GAME : PER_SCREEN;
      for (int i = 0; i < 3; i++) {
        double v = raw[i] > 0 && !Double.isInfinite(raw[i]) ? raw[i] : 0;
        x[i] = Math.max(0, v - fg * per[i]) / hours;
        score += x[i] / HEAVY[i];
        if (x[i] / HEAVY[i] > x[top] / HEAVY[top]) top = i;
      }
    }
    boolean heavy = over(x, HEAVY), extreme = over(x, EXTREME), moderate = over(x, MODERATE), any = over(x, ANY);

    Action act = null;
    // Skrajną pracę w tle widać wprost w statystykach, więc nie trzeba wiedzieć, kiedy apka była używana.
    if (extreme && a.fgMin >= 0 && (a.feed || !known && !a.system)) act = Action.SLEEP;
    else if (a.system || !known) { if (heavy) act = Action.SLOW; }
    else if (unused >= 30 || unused >= 14 && any || heavy && screen <= LOW_SCREEN) act = Action.SLEEP;
    else if (moderate || unused >= 7) act = Action.SLOW;
    // nieznany czas na ekranie nie przekreśla pewnej liczby dni bez użycia
    if (act == null && !a.system && !screenKnown && unused >= 7) act = unused >= 30 ? Action.SLEEP : Action.SLOW;
    if (act == null) return null;
    if (act == Action.SLEEP && careful(a.pkg, a.label)) act = Action.SLOW; // bank albo budzik leży miesiącami i nadal jest potrzebny

    Hit h = new Hit();
    h.score = any ? score : 0; h.unused = unused;
    h.s = new Step();
    h.s.pkg = a.pkg; h.s.action = act; h.s.any = any; h.s.heavy = heavy;
    h.s.label = a.label == null || a.label.trim().isEmpty() ? a.pkg : a.label;
    h.s.why = why(unused, known, any, top, x[top] * (stats ? hours : 0));
    return h;
  }

  private static boolean over(double[] x, double[] limit) {
    for (int i = 0; i < x.length; i++) if (x[i] >= limit[i]) return true;
    return false;
  }

  private static String why(int unused, boolean known, boolean any, int top, double amount) {
    if (unused >= 7) return "nieużywana od " + unused + " dni" + (any ? ", a pracowała w tle" : "");
    long n = Math.max(1, Math.round(amount));
    String s = top == 0 ? "przez ok. " + n + " min nie dawała telefonowi zasnąć"
             : top == 1 ? "zajmowała procesor przez ok. " + n + " min" : "zużyła ok. " + n + " mAh baterii";
    return s + (known ? " poza czasem na ekranie" : ", a nie wiadomo, kiedy była używana");
  }

  /** Uśpienie tej apki może zaszkodzić, więc najwyżej rzadsza praca w tle. */
  public static boolean careful(String pkg, String label) {
    String s = plain(pkg) + " " + plain(label);
    for (String k : CARE) if (s.contains(k)) return true;
    for (String w : s.split("[^a-z0-9]+")) if (CARE_WORDS.contains(w)) return true;
    return false;
  }

  private static String plain(String s) {
    if (s == null) return "";
    return Normalizer.normalize(s.toLowerCase(Locale.ROOT).replace('ł', 'l'), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
  }
}
