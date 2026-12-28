package pl.maciek.chlodnik;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.PatchPlan;
import pl.maciek.chlodnik.core.Stats;

/**
 * Łatka: jednorazowy zestaw zmian w systemie, który działa dalej bez otwartej apki i po restarcie telefonu.
 * Stary stan każdej rzeczy zapisujemy przed zmianą, więc całość można cofnąć.
 */
final class Patch {
    static final class Result {
        long time;
        /** {nazwa, dlaczego} */
        final List<String[]> done = new ArrayList<>();
        /** {problem, co zrobić} */
        final List<String[]> left = new ArrayList<>();
        double cpuBefore = Double.NaN, cpuAfter = Double.NaN, wattsBefore = Double.NaN, wattsAfter = Double.NaN;
        boolean wattsSure;
        String error;
        String headline = "";
        /** Zwykłe zdania pod nagłówkiem. To nie są zmiany. */
        final List<String> info = new ArrayList<>();
        /** Apki ograniczone teraz przez łatkę i uśpione wcześniej przez sam telefon. */
        int limited, already;
    }

    private static volatile boolean running;
    private static volatile String stage = "";
    private static volatile int percent;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("latka", Context.MODE_PRIVATE); }

    static boolean applied(Context c) { return p(c).getBoolean("applied", false); }
    static int count(Context c) { return p(c).getInt("count", 0); }
    static boolean running() { return running; }
    static String stage() { return stage; }
    static int percent() { return percent; }

    private static volatile long tried;

    /** Nowa wersja apki umie więcej, więc raz powtarza leczenie, na które użytkownik już się zgodził. Lekkie, można wołać często. */
    static void renew(Context c) {
        if (running || !Link.ready || !applied(c) || RecordService.running) return;
        long updated = 0;
        try { updated = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime; } catch (PackageManager.NameNotFoundException ignored) { }
        if (tried == updated || p(c).getLong("renewed", 0) == updated) return;
        tried = updated;
        Result r = last(c);
        p(c).edit().putLong("renewed", updated).apply();
        if (r != null && r.time >= updated) return;
        Engine.log(c, "Nowa wersja Chłodnika, powtarzam leczenie");
        run(c);
    }

    private static void at(String s, int n) { stage = s; percent = n; }

    private static String call(Context c, String... cmd) throws Exception { return Link.call(c, 60_000, cmd).trim(); }

    static synchronized void run(Context c) {
        if (running) return;
        running = true;
        at("Sprawdzam połączenie z telefonem", 2);
        Context a = c.getApplicationContext();
        Link.WORK.execute(() -> {
            Result r = new Result();
            r.time = System.currentTimeMillis();
            try {
                if (!Link.ping(a)) throw new Exception("Pełny dostęp jest wyłączony. Potrzebne będzie Wi-Fi na chwilę.");
                heal(a, r);
                summary(a, r);
                p(a).edit().putBoolean("applied", true).commit();
                Engine.log(a, "Łatka założona, zmian: " + recount(a));
            } catch (Exception | Error e) {
                android.util.Log.w("Chlodnik", "łatka", e);
                r.error = e.getMessage() == null ? "Coś przerwało pracę. Spróbuj jeszcze raz." : e.getMessage();
                recount(a);
            } finally {
                try { save(a, r); } finally {
                    at("Gotowe", 100);
                    running = false;
                }
            }
        });
    }

    /** Ile zmian w telefonie działa teraz razem, a nie tylko z ostatniego uruchomienia. */
    private static int recount(Context c) {
        int n = limited(c) + Prevent.changes(c);
        p(c).edit().putInt("count", n).commit();
        return n;
    }

    private static int limited(Context c) {
        int n = 0;
        for (String k : p(c).getAll().keySet()) if (k.startsWith("a_") && installed(c, k.substring(2))) n++;
        return n;
    }

    private static void heal(Context c, Result r) throws Exception {
        at("Nadaję sobie zgody, żebyś nie musiał klikać", 6);
        if (!p(c).contains("own")) {
            // Przy cofaniu zabieramy tylko te zgody, których wcześniej nie było.
            List<String> own = new ArrayList<>();
            if (!Usage.granted(c)) own.add("GET_USAGE_STATS");
            if (!android.provider.Settings.System.canWrite(c)) own.add("WRITE_SETTINGS");
            if (!c.getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(c.getPackageName())) own.add("idle");
            p(c).edit().putString("own", String.join(",", own)).commit();
        }
        // Przed pierwszą zmianą: praca przerwana w połowie, także śmiercią apki, musi dać się cofnąć.
        p(c).edit().putBoolean("applied", true).commit();
        call(c, "grant");
        if (!Usage.granted(c)) r.left.add(new String[]{"Telefon odrzuca część zmian", "W Opcjach programisty włącz „Wyłącz monitorowanie uprawnień” i uruchom leczenie ponownie. Potem możesz to wyłączyć."});

        at("Włączam pilnowanie w tle", 10);
        // Na początku, żeby strażnik utrzymał apkę przy życiu, gdy wyjdziesz z ekranu w trakcie.
        if (!Autopilot.on(c)) {
            Autopilot.set(c, true);
            p(c).edit().putBoolean("autopilot", true).commit(); // po set(), bo ono kasuje ten znacznik
        }

        at("Mierzę, co pracuje w tle", 15);
        Engine.Report before = Engine.quick(c);
        r.cpuBefore = background(before);

        at("Czytam dowody z baterii", 30);
        limit(c, r, before, 1);

        at("Wyłączam ukryte skanowanie", 80);
        Prevent.applyAll(c);
        if (Tweaks.active(c, "skany") && Tweaks.kept(c, "skany")) r.done.add(new String[]{"Ukryte skanowanie Wi-Fi i Bluetooth", "działało nawet przy wyłączonych przełącznikach"});

        at("Sprawdzam, czy pomogło", 92);
        Thread.sleep(6000);
        try {
            Engine.Report after = Engine.quick(c);
            r.cpuAfter = background(after);
            left(c, after, r);
        } catch (Exception e) { // zmiany już działają, brakuje tylko pomiaru
            android.util.Log.w("Chlodnik", "pomiar po łatce: " + e);
        }
    }

    /** Plan z dowodów i jego wykonanie. Bez {@code min} godzin statystyk plan opiera się tylko na czasie użycia i wróci później. */
    private static boolean limit(Context c, Result r, Engine.Report now, double min) {
        String dump = "";
        try { dump = call(c, "dump", "batterystats -c"); } catch (Exception ignored) { } // bez statystyk zostaje czas użycia i pomiar
        Stats st = Stats.parse(dump);
        boolean enough = st.hours >= min && !st.timeout, first = min <= 1;
        if (!enough && !first) return false;
        p(c).edit().putBoolean("again", !enough).putLong("againT", System.currentTimeMillis()).commit();

        List<PatchPlan.App> apps = apps(c, st, now);
        // Dziennik zaczyna się od tych, które zużyły najwięcej.
        apps.sort((a, b) -> Double.compare(b.mah + b.wakeMin + b.cpuMin, a.mah + a.wakeMin + a.cpuMin));
        Map<String, String> why = new TreeMap<>(), code = new HashMap<>();
        List<PatchPlan.Step> plan = PatchPlan.plan(apps, st.hours, why);
        if (first) hot(c, now, plan, why);
        int i = 0, slow = 0;
        Map<String, Integer> sum = new TreeMap<>();
        for (PatchPlan.Step s : plan) {
            if (first) at("Sprawdzam: " + s.label, 35 + 45 * i++ / plan.size());
            String[] x = tame(c, s);
            code.put(s.pkg, x[0]);
            why.put(s.pkg, x[1].isEmpty() ? s.why : x[1] + " (" + s.why + ")");
            sum.merge(x[0], 1, Integer::sum);
            if (s.action == PatchPlan.Action.SLOW) slow++;
            boolean listed = false;
            for (String[] d : r.done) listed |= d[0].equals(s.label);
            if (x[1].isEmpty() && !listed) r.done.add(new String[]{s.label, s.why + (x[0].equals("rzadziej") ? ". Rzadziej pracuje w tle, dopóki jej nie otworzysz" : x[0].equals("uspiona_lagodnie") ? ". Telefon mocno ogranicza teraz jej pracę w tle" : ". Pracuje teraz tylko, gdy ją otworzysz")});
            if (x[0].equals("za_wysoko") && s.heavy && !PatchPlan.careful(s.pkg, s.label) && r.left.size() < 4)
                r.left.add(new String[]{s.label + " dużo pracuje w tle", "Telefon nie pozwala mi jej ograniczyć. Możesz to zrobić w ustawieniach tej apki, w części o baterii."});
        }

        // Co telefon zrobił sam, bez nas.
        Map<String, Integer> buckets = new TreeMap<>();
        Map<String, String> bucket = new HashMap<>();
        try {
            for (String l : call(c, "raport", "kubelki").split("\n")) {
                String[] x = l.trim().split(":\\s*");
                if (x.length == 2 && x[1].matches("\\d+")) bucket.put(x[0], x[1]);
            }
        } catch (Exception ignored) { }
        int plain = 0, safe = 0, asleep = 0;
        StringBuilder log = new StringBuilder();
        for (PatchPlan.App a : apps) {
            boolean shield = a.guarded || a.talk || a.keep || a.active;
            if (!a.system) {
                plain++;
                if (shield) safe++;
                String b = bucket.get(a.pkg);
                if (b != null) buckets.merge(b, 1, Integer::sum);
                if ("45".equals(b) && !p(c).contains("a_" + a.pkg)) asleep++;
            }
            if (a.system && !code.containsKey(a.pkg)) continue; // o setkach części systemu nie ma co pisać
            log.append(a.pkg).append('|').append(code.getOrDefault(a.pkg, shield ? "chroniona" : "bez_zmian")).append('|').append(clean(why.getOrDefault(a.pkg, "")).replace('|', '/')).append('\n');
        }
        r.already = Math.max(asleep, sum.getOrDefault("juz_uspiona", 0));
        p(c).edit().putString("why", log.toString().trim()).putString("diag", String.format(java.util.Locale.ROOT,
                "apki: zwykle=%d chronione=%d uzycie=%s\nstatystyki: godz=%.1f linie=%d uid=%d przerwane=%s\nplan: uspij=%d rzadziej=%d\nwynik: %s\nkubelki zwyklych: %s",
                plain, safe, Usage.granted(c) ? "tak" : "nie", st.hours, st.lines, st.uids.size(), st.timeout ? "tak" : "nie", plan.size() - slow, slow, sum, buckets)).commit();
        return true;
    }

    /** To, co grzeje w tej chwili, dokładamy niezależnie od historii. */
    private static void hot(Context c, Engine.Report before, List<PatchPlan.Step> plan, Map<String, String> why) {
        Set<String> need = Tweaks.needed(c);
        need.addAll(Engine.guards(c));
        need.addAll(Tweaks.keep(c));
        Set<String> hot = new HashSet<>();
        for (Diagnoser.Cause x : before.causes) if ((x.auto || x.later) && x.pkg != null && !need.contains(x.pkg) && !Tweaks.social(x.pkg)) hot.add(x.pkg);
        if (hot.isEmpty()) return;
        // Ograniczenie jest trwałe, więc jeden krótki zryw to za mało: apka musi grzać także w drugim pomiarze.
        Set<String> still = new HashSet<>();
        try {
            for (Diagnoser.Cause x : Engine.quick(c).causes) if ((x.auto || x.later) && x.pkg != null) still.add(x.pkg);
        } catch (Exception ignored) { }
        hot.retainAll(still);
        for (String pkg : hot) {
            String label = Engine.label(c, pkg);
            PatchPlan.Step s = null;
            for (PatchPlan.Step k : plan) if (k.pkg.equals(pkg)) s = k;
            if (s == null) {
                s = new PatchPlan.Step();
                s.pkg = pkg;
                s.label = label;
                s.why = "mocno obciąża procesor w tle";
                s.action = PatchPlan.Action.SLOW;
                plan.add(0, s);
                why.remove(pkg);
            }
            s.any = s.heavy = true;
            if (!PatchPlan.careful(pkg, label)) s.action = PatchPlan.Action.SLEEP;
        }
    }

    /** Nagłówek mówi tylko o tym, co naprawdę się stało. */
    private static void summary(Context c, Result r) {
        r.info.clear();
        r.limited = limited(c);
        r.headline = r.limited > 0 ? "Ograniczone apki w tle: " + r.limited : "Nie ograniczyłem żadnej apki";
        if (r.already > 0) r.info.add("Telefon sam uśpił wcześniej nieużywane apki: " + r.already + ".");
        if (p(c).getBoolean("again", false)) r.info.add("Od ostatniego ładowania jest za mało danych o pracy apek. Sprawdzę je jeszcze raz sam, gdy się zbiorą.");
        else if (r.limited == 0) r.info.add("Żadna apka, którą wolno ruszyć, nie pracowała w tle na tyle dużo, żeby ją ograniczać.");
        List<String> on = Prevent.working(c);
        if (!on.isEmpty()) r.info.add("Działa teraz: " + String.join(", ", on) + ".");
        if (Prevent.compiling(c)) r.info.add("Najczęściej używane apki przygotuję, gdy zgasisz ekran.");
    }

    /** Woła strażnik: gdy przy leczeniu brakowało danych z baterii, kończymy pracę, kiedy już są. Wątek roboczy. */
    static void later(Context c, Diagnoser.Env e) {
        if (running || !p(c).getBoolean("again", false) || !applied(c) || e.charging || e.temp >= 35 || !Link.ready || RecordService.running) return;
        long now = System.currentTimeMillis(), t = p(c).getLong("againT", 0);
        if (now >= t && now - t < 3 * 3600_000L) return;
        p(c).edit().putLong("againT", now).commit();
        Result r = last(c);
        if (r == null) return;
        try {
            int had = limited(c);
            if (!limit(c, r, Engine.quick(c), 3)) return;
            summary(c, r);
            save(c, r);
            recount(c);
            Engine.log(c, "Sprawdziłem apki z pełnych danych baterii, nowe ograniczenia: " + Math.max(0, r.limited - had));
        } catch (Exception x) {
            android.util.Log.w("Chlodnik", "dokończenie łatki: " + x);
        }
    }

    /** Suma pracy wszystkiego poza ekranem, w procentach jednego rdzenia. */
    private static double background(Engine.Report r) {
        double s = 0;
        for (Diagnoser.App a : r.apps) if (!a.foreground) s += a.cpu;
        return s;
    }

    private static List<PatchPlan.App> apps(Context c, Stats st, Engine.Report now) {
        PackageManager pm = c.getPackageManager();
        long t = System.currentTimeMillis(), day = 24 * 3600_000L;
        UsageStatsManager um = c.getSystemService(UsageStatsManager.class);
        // Tydzień z dziennych zapisów: zbiorcze zapytanie potrafi oddać dane z całego miesiąca.
        Map<String, Double> week = new HashMap<>();
        List<UsageStats> days = um.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, t - 7 * day, t);
        if (days != null) for (UsageStats u : days) week.merge(u.getPackageName(), u.getTotalTimeInForeground() / 60_000.0, Double::sum);
        Map<String, UsageStats> all = um.queryAndAggregateUsageStats(t - 90 * day, t);
        boolean usage = Usage.granted(c) && !all.isEmpty();
        Map<String, Diagnoser.App> live = new HashMap<>();
        for (Diagnoser.App a : now.apps) if (a.pkg != null) live.put(a.pkg, a);
        Map<String, String> need = Tweaks.needs(c);
        Set<String> guard = Engine.guards(c), keep = Tweaks.keep(c);
        // Bez żadnych czasów ekranu w statystykach zero nie znaczy „nie była na ekranie".
        boolean timed = false;
        for (Stats.Uid x : st.uids.values()) timed |= x.fgMin > 0;
        List<PatchPlan.App> out = new ArrayList<>();
        for (ApplicationInfo i : pm.getInstalledApplications(0)) {
            if (i.uid % 100000 < 10000 || !i.enabled) continue;
            PatchPlan.App a = new PatchPlan.App();
            a.pkg = i.packageName;
            a.label = pm.getApplicationLabel(i).toString();
            a.system = (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            String[] same = pm.getPackagesForUid(i.uid);
            boolean inner = Engine.systemOnly(pm, a.pkg), shared = same == null || same.length > 1;
            a.guarded = guard.contains(a.pkg) || inner || shared;
            a.talk = Tweaks.social(a.pkg) || need.containsKey(a.pkg);
            a.feed = Tweaks.feed(a.pkg);
            a.keep = keep.contains(a.pkg);
            a.game = i.category == ApplicationInfo.CATEGORY_GAME;
            Diagnoser.App l = live.get(a.pkg);
            a.active = a.pkg.equals(now.top) || l != null && l.adj <= 250 && l.cpu < 30;
            a.shield = inner ? "część systemu" : guard.contains(a.pkg) ? "telefon, SMS, klawiatura, pulpit albo powiadomienia" : shared ? "wspólne konto z inną apką"
                    : a.keep ? "wybrana przez Ciebie" : Tweaks.social(a.pkg) ? "komunikator, poczta, muzyka, mapy albo zdrowie"
                    : need.containsKey(a.pkg) ? need.get(a.pkg) : a.active ? "teraz działa dla Ciebie" : null;
            UsageStats u = all.get(a.pkg);
            if (usage) {
                long last = u == null ? 0 : u.getLastTimeUsed();
                try { last = Math.max(last, pm.getPackageInfo(a.pkg, 0).firstInstallTime); } catch (PackageManager.NameNotFoundException ignored) { }
                a.unusedDays = (int) Math.min(90, Math.max(0, (t - last) / day));
            }
            a.screenMin7 = !usage ? Double.NaN : week.getOrDefault(a.pkg, 0.0);
            Stats.Uid s = st.uids.get(i.uid);
            if (s != null) { a.mah = s.mah; a.wakeMin = s.wakeMin; a.cpuMin = s.cpuMin; if (timed) a.fgMin = s.fgMin; }
            out.add(a);
        }
        return out;
    }

    /**
     * Najpierw zapis starego stanu, potem zmiana i sprawdzenie. Zwraca {wynik, powód}, pusty powód = ograniczenie działa.
     * Zapis "kubełek tryb rodzaj": S uśpiona, W rzadsza praca, B zabroniona praca w tle bez ruszania kubełka.
     */
    private static String[] tame(Context c, PatchPlan.Step s) {
        String key = "a_" + s.pkg, saved = p(c).getString(key, null);
        // Uśpionej wcześniej apki kolejne uruchomienie nie budzi.
        if (saved != null && saved.endsWith(" S")) s.action = PatchPlan.Action.SLEEP;
        boolean sleep = s.action == PatchPlan.Action.SLEEP;
        String kind = saved != null && saved.endsWith(" B") ? "B" : sleep ? "S" : "W";
        boolean mild = false;
        try {
            String old = saved;
            if (saved == null) {
                old = call(c, "patchread", s.pkg);
                if (old.endsWith("ignore")) return new String[]{"juz_ograniczona", "praca w tle była już zabroniona"};
                if (old.startsWith("exempted")) return new String[]{"zwolniona", "telefon uznaje ją za ważną"};
                if (old.startsWith("restricted")) {
                    // Od Androida 13 telefon sam usypia nieużywane apki. Dokładamy coś tylko, gdy mimo to pracowała.
                    if (!sleep || !s.any) return new String[]{"juz_uspiona", "telefon sam już ją uśpił"};
                    kind = "B";
                } else if (!sleep && old.startsWith("rare")) return new String[]{"juz_rzadko", "telefon sam już ogranicza jej pracę"};
            }
            // Pierwszy stan zostaje na zawsze, zmienia się tylko rodzaj ograniczenia.
            String[] o = old.split(" ");
            if (!p(c).edit().putString(key, o[0] + " " + (o.length > 1 ? o[1] : "default") + " " + kind).commit()) return new String[]{"blad", "nie mogę zapisać starego stanu"};
            String[] now = call(c, "patchset", s.pkg, kind.equals("B") ? "keep" : sleep ? "restricted" : "rare", kind.equals("W") ? "keep" : "ignore").split("\n", 2);
            // Część telefonów broni samego zakazu pracy w tle, ale przyjmuje kubełek. To słabsze, ale działa.
            mild = kind.equals("S") && now[0].startsWith("restricted") && !now[0].endsWith("ignore");
            if (!mild && (kind.equals("W") ? !now[0].startsWith("rare") && !now[0].startsWith("restricted") : !now[0].endsWith("ignore"))) {
                // Telefon nie przyjął: nie zostawiamy połowy zmiany ani wpisu, który udaje, że działa.
                if (saved == null) {
                    call(c, "patchset", s.pkg, kind.equals("B") ? "keep" : o[0], "keep");
                    p(c).edit().remove(key).commit();
                } else {
                    if (saved.endsWith(" W")) call(c, "patchset", s.pkg, "rare", "keep");
                    p(c).edit().putString(key, saved).commit();
                }
                String said = now.length > 1 && !now[1].trim().isEmpty() ? now[1].trim() : "telefon nie przyjął zmiany";
                return kind.equals("W") && !said.contains("Exception") ? new String[]{"za_wysoko", "telefon trzyma ją w grupie " + now[0].split(" ")[0] + ", zwykle przez widżet, lokalizację albo budzik"}
                        : new String[]{"odmowa", said};
            }
        } catch (Exception e) {
            return new String[]{"blad", String.valueOf(e.getMessage())}; // wpis zostaje, bo nie wiadomo, czy zmiana weszła
        }
        if (!kind.equals("W")) try { call(c, "kill", s.pkg); } catch (Exception ignored) { }
        return new String[]{kind.equals("W") ? "rzadziej" : kind.equals("B") ? "bez_tla" : mild ? "uspiona_lagodnie" : "uspiona", ""};
    }

    /** Rzeczy, których żadna apka nie zmieni sama. Bez zgadywania: tylko to, co widać w pomiarach. */
    private static void left(Context c, Engine.Report r, Result out) {
        Diagnoser.Env e = r.env;
        if (e.health > 2 && e.health != 7) out.left.add(new String[]{"Android zgłasza problem z baterią", "Pokaż telefon w serwisie. Tego nie naprawi żadna apka."});
        else if (e.cycles >= 1000) out.left.add(new String[]{"Bateria ma już " + e.cycles + " cykli", "Zużyta bateria grzeje się bardziej. Jeśli łatka nie pomoże, sprawdź ją w serwisie."});
        if (e.mobile && e.signal >= 0 && e.signal <= 1) out.left.add(new String[]{"Słaby zasięg w tym miejscu", "Modem grzeje wtedy najmocniej. Pomaga Wi-Fi albo inne miejsce."});
        if (e.charging) out.left.add(new String[]{"Telefon się ładuje", "Samo ładowanie grzeje. Zdejmij etui i nie używaj telefonu przy ładowaniu."});
        for (Diagnoser.App a : r.apps) if (!a.foreground && a.cpu >= 40) {
            out.left.add(new String[]{a.label + " nadal mocno pracuje", a.guarded ? "To część systemu. Uruchom telefon ponownie, a jeśli wróci, zaktualizuj system." : "Odinstaluj ją albo zaktualizuj."});
            break;
        }
    }

    static void undo(Context c, Runnable done) {
        Context a = c.getApplicationContext();
        Link.WORK.execute(() -> {
            try {
                if (Link.ping(a)) revert(a);
            } catch (RuntimeException e) {
                android.util.Log.w("Chlodnik", "cofanie łatki", e);
            } finally {
                if (done != null) new Handler(Looper.getMainLooper()).post(done);
            }
        });
    }

    /** Zdejmuje ograniczenie łatki z jednej apki. Wpis znika dopiero po przywróceniu, więc przerwane cofanie można dokończyć. */
    static boolean release(Context c, String pkg) {
        String saved = p(c).getString("a_" + pkg, null);
        if (saved == null) return true;
        try {
            if (installed(c, pkg)) { // odinstalowanej apki nie ma czego przywracać
                String[] old = saved.split(" ");
                String now = call(c, "patchread", pkg), mode = old.length > 1 ? old[1] : "default", kind = old.length > 2 ? old[2] : "S";
                // Jeśli użytkownik albo system sam to potem zmienił, zostawiamy ten nowszy stan.
                String bucket = !kind.equals("B") && now.startsWith(kind.equals("W") ? "rare" : "restricted") ? old[0] : "keep";
                boolean ours = !kind.equals("W") && now.endsWith("ignore");
                String end = call(c, "patchset", pkg, bucket, ours ? mode : "keep").split("\n", 2)[0];
                if (ours && end.endsWith("ignore")) return false; // telefon odrzucił zmianę
                if (bucket.matches("active|working_set|frequent") && end.startsWith(kind.equals("W") ? "rare" : "restricted")
                        || bucket.equals("rare") && end.startsWith("restricted")) return false;
            }
            p(c).edit().remove("a_" + pkg).commit();
            recount(c);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void revert(Context a) {
        boolean all = true;
        for (String k : new HashMap<>(p(a).getAll()).keySet()) if (k.startsWith("a_")) all &= release(a, k.substring(2));
        all &= Prevent.undoAll(a);
        // Znacznik kasuje samo set(), także wtedy, gdy użytkownik przełączył autopilota po swojemu.
        if (p(a).getBoolean("autopilot", false)) Autopilot.set(a, false);
        List<String> own = new ArrayList<>(java.util.Arrays.asList("ungrant"));
        own.addAll(java.util.Arrays.asList(p(a).getString("own", "").split(",")));
        try { call(a, own.toArray(new String[0])); } catch (Exception e) { all = false; }
        if (all) {
            p(a).edit().clear().commit();
            Engine.log(a, "Łatka cofnięta");
        } else recount(a);
    }

    private static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // --- wynik zapisany na dysku, żeby przeżył zamknięcie apki ---

    private static void save(Context c, Result r) {
        StringBuilder s = new StringBuilder();
        s.append(r.time).append(';').append(r.cpuBefore).append(';').append(r.cpuAfter).append(';').append(r.wattsBefore).append(';').append(r.wattsAfter).append(';').append(r.wattsSure)
                .append(';').append(r.limited).append(';').append(r.already);
        if (!r.headline.isEmpty()) s.append("\n#").append(clean(r.headline));
        for (String x : r.info) s.append("\n*").append(clean(x));
        for (String[] x : r.done) s.append("\n+").append(clean(x[0])).append('\t').append(clean(x[1]));
        for (String[] x : r.left) s.append("\n-").append(clean(x[0])).append('\t').append(clean(x[1]));
        if (r.error != null) s.append("\n!").append(clean(r.error));
        p(c).edit().putString("result", s.toString()).commit();
    }

    private static String clean(String s) { return s.replace('\n', ' ').replace('\t', ' '); }

    static Result last(Context c) {
        String s = p(c).getString("result", null);
        if (s == null) return null;
        try {
            Result r = new Result();
            String[] l = s.split("\n"), h = l[0].split(";");
            r.time = Long.parseLong(h[0]);
            r.cpuBefore = Double.parseDouble(h[1]);
            r.cpuAfter = Double.parseDouble(h[2]);
            r.wattsBefore = Double.parseDouble(h[3]);
            r.wattsAfter = Double.parseDouble(h[4]);
            r.wattsSure = Boolean.parseBoolean(h[5]);
            if (h.length > 7) { // tego wersja 7 nie zapisywała
                r.limited = Integer.parseInt(h[6]);
                r.already = Integer.parseInt(h[7]);
            }
            for (int i = 1; i < l.length; i++) {
                if (l[i].startsWith("!")) r.error = l[i].substring(1);
                else if (l[i].startsWith("#")) r.headline = l[i].substring(1);
                else if (l[i].startsWith("*")) r.info.add(l[i].substring(1));
                else (l[i].startsWith("+") ? r.done : r.left).add(l[i].substring(1).split("\t", 2));
            }
            return r;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
