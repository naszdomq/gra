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
import java.util.List;
import java.util.Map;
import java.util.Set;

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
                if (!Link.ping(a)) throw new Exception("Pełny dostęp nie działa. Połącz się na chwilę z Wi-Fi i naciśnij Uruchom.");
                heal(a, r);
                p(a).edit().putBoolean("applied", true).putInt("count", r.done.size()).commit();
                Engine.log(a, "Łatka założona, zmian: " + r.done.size());
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "łatka", e);
                r.error = e.getMessage() == null ? "Coś przerwało pracę. Spróbuj jeszcze raz." : e.getMessage();
            }
            save(a, r);
            at("Gotowe", 100);
            running = false;
        });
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
        call(c, "grant");
        if (Usage.granted(c)) {
            if (!p(c).getString("own", "").isEmpty()) r.done.add(new String[]{"Zgody Chłodnika", "dostęp do użycia i praca w tle, bez klikania w ustawieniach"});
        } else r.left.add(new String[]{"Telefon odrzuca część zmian", "W Opcjach programisty włącz „Wyłącz monitorowanie uprawnień” i uruchom leczenie ponownie. Potem możesz to wyłączyć."});

        at("Włączam autopilota", 10);
        // Na początku, żeby strażnik utrzymał apkę przy życiu, gdy wyjdziesz z ekranu w trakcie.
        if (!Autopilot.on(c)) {
            p(c).edit().putBoolean("autopilot", true).commit();
            Autopilot.set(c, true);
        }

        at("Mierzę, co pracuje w tle", 15);
        Engine.Report before = Engine.quick(c);
        r.cpuBefore = background(before);

        at("Czytam dowody z baterii", 30);
        Stats st = Stats.parse(call(c, "dump", "batterystats -c"));
        List<PatchPlan.Step> plan = PatchPlan.plan(apps(c, st, before), st.hours);
        // To, co grzeje w tej chwili, dokładamy niezależnie od historii.
        Set<String> need = Tweaks.needed(c);
        for (Diagnoser.Cause x : before.causes) if ((x.auto || x.later) && x.pkg != null && !need.contains(x.pkg) && !Tweaks.social(x.pkg)) {
            boolean known = false;
            for (PatchPlan.Step s : plan) if (s.pkg.equals(x.pkg)) { s.action = PatchPlan.Action.SLEEP; known = true; }
            if (known) continue;
            PatchPlan.Step s = new PatchPlan.Step();
            s.pkg = x.pkg;
            s.label = Engine.label(c, x.pkg);
            s.why = "mocno obciąża procesor w tle";
            s.action = PatchPlan.Action.SLEEP;
            plan.add(0, s);
        }
        int i = 0;
        for (PatchPlan.Step s : plan) {
            at("Usypiam: " + s.label, 35 + 30 * i++ / Math.max(1, plan.size()));
            if (tame(c, s)) r.done.add(new String[]{s.label, s.why + (s.action == PatchPlan.Action.SLEEP ? ". Pracuje teraz tylko, gdy ją otworzysz" : ". Rzadziej pracuje w tle, dopóki jej nie otworzysz")});
        }

        at("Wyłączam ukryte skanowanie", 68);
        Engine.prefs(c).edit().putBoolean("keep_skany", true).commit();
        if (Tweaks.on(c, "skany")) r.done.add(new String[]{"Ukryte skanowanie Wi-Fi i Bluetooth", "działało nawet przy wyłączonych przełącznikach"});
        else Engine.prefs(c).edit().putBoolean("keep_skany", false).commit();

        if (Engine.temp(c) < 38) {
            List<String> fav = Tweaks.favourites(c);
            int n = 0, k = 0;
            for (String f : fav.subList(0, Math.min(5, fav.size()))) {
                at("Przygotowuję: " + Engine.label(c, f), 72 + 3 * k++);
                try { if (Link.call(c, 120_000, "compile", f).contains("Success")) n++; } catch (Exception ignored) { }
            }
            if (n > 0) r.done.add(new String[]{"Najczęściej używane apki (" + n + ")", "ich kod jest gotowy z góry, więc procesor ma mniej pracy"});
        }

        r.done.add(new String[]{"Autopilot", "sam pilnuje temperatury, wykrywa gry i zamyka apki, które grzeją"});

        at("Sprawdzam, czy pomogło", 92);
        Thread.sleep(6000);
        Engine.Report after = Engine.quick(c);
        r.cpuAfter = background(after);
        left(c, after, r);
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
        Map<String, UsageStats> week = um.queryAndAggregateUsageStats(t - 7 * day, t), all = um.queryAndAggregateUsageStats(t - 90 * day, t);
        boolean usage = Usage.granted(c) && !all.isEmpty();
        Map<String, Diagnoser.App> live = new HashMap<>();
        for (Diagnoser.App a : now.apps) if (a.pkg != null) live.put(a.pkg, a);
        Set<String> need = Tweaks.needed(c);
        Set<String> guard = Engine.guards(c), keep = Engine.prefs(c).getStringSet("shield_keep", new java.util.HashSet<>());
        List<PatchPlan.App> out = new ArrayList<>();
        for (ApplicationInfo i : pm.getInstalledApplications(0)) {
            if (i.uid % 100000 < 10000 || !i.enabled) continue;
            PatchPlan.App a = new PatchPlan.App();
            a.pkg = i.packageName;
            a.label = pm.getApplicationLabel(i).toString();
            a.system = (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            String[] same = pm.getPackagesForUid(i.uid);
            a.guarded = guard.contains(a.pkg) || Engine.protectedApp(c, a.pkg) || same == null || same.length > 1;
            a.talk = Tweaks.social(a.pkg) || need.contains(a.pkg);
            a.keep = keep.contains(a.pkg);
            a.game = i.category == ApplicationInfo.CATEGORY_GAME;
            Diagnoser.App l = live.get(a.pkg);
            a.active = a.pkg.equals(now.top) || l != null && l.adj <= 250 && l.cpu < 30;
            UsageStats u = all.get(a.pkg), w = week.get(a.pkg);
            if (usage) {
                long last = u == null ? 0 : u.getLastTimeUsed();
                try { last = Math.max(last, pm.getPackageInfo(a.pkg, 0).firstInstallTime); } catch (PackageManager.NameNotFoundException ignored) { }
                a.unusedDays = (int) Math.min(90, Math.max(0, (t - last) / day));
            }
            a.screenMin7 = !usage ? Double.NaN : w == null ? 0 : w.getTotalTimeInForeground() / 60_000.0;
            Stats.Uid s = st.uids.get(i.uid);
            if (s != null) { a.mah = s.mah; a.wakeMin = s.wakeMin; a.cpuMin = s.cpuMin; }
            out.add(a);
        }
        return out;
    }

    /** Najpierw zapis starego stanu, potem zmiana i sprawdzenie. */
    private static boolean tame(Context c, PatchPlan.Step s) {
        boolean sleep = s.action == PatchPlan.Action.SLEEP;
        try {
            String old = call(c, "patchread", s.pkg);
            if (!p(c).contains("a_" + s.pkg)) {
                // Już ograniczone przez użytkownika albo celowo zwolnione przez system: nie nasza sprawa.
                if (old.endsWith("ignore") || old.startsWith("restricted") || old.startsWith("exempted")) return false;
                if (!p(c).edit().putString("a_" + s.pkg, old + (sleep ? " S" : " W")).commit()) return false;
            }
            String now = call(c, "patchset", s.pkg, sleep ? "restricted" : "rare", sleep ? "ignore" : "keep");
            if (sleep && !now.endsWith("ignore")) return false;
            if (sleep) call(c, "kill", s.pkg);
            return true;
        } catch (Exception e) {
            return false;
        }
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
            if (Link.ping(a)) {
                boolean all = true;
                for (Map.Entry<String, ?> x : new HashMap<>(p(a).getAll()).entrySet()) if (x.getKey().startsWith("a_")) try {
                    String[] old = String.valueOf(x.getValue()).split(" ");
                    String pkg = x.getKey().substring(2), now = call(a, "patchread", pkg);
                    // Jeśli użytkownik sam to potem zmienił, zostawiamy jego wybór.
                    if (old.length < 3 || old[2].equals("W") || now.endsWith("ignore")) call(a, "patchset", pkg, old[0], old.length > 1 ? old[1] : "default");
                    p(a).edit().remove(x.getKey()).commit();
                } catch (Exception e) {
                    // Odinstalowanej apki nie ma czego przywracać.
                    if (!installed(a, x.getKey().substring(2))) p(a).edit().remove(x.getKey()).commit(); else all = false;
                }
                Engine.prefs(a).edit().putBoolean("keep_skany", false).commit();
                all &= Tweaks.off(a, "skany");
                if (p(a).getBoolean("autopilot", false)) Autopilot.set(a, false);
                List<String> own = new ArrayList<>(java.util.Arrays.asList("ungrant"));
                own.addAll(java.util.Arrays.asList(p(a).getString("own", "").split(",")));
                try { call(a, own.toArray(new String[0])); } catch (Exception e) { all = false; }
                if (all) {
                    p(a).edit().clear().commit();
                    Engine.log(a, "Łatka cofnięta");
                }
            }
            if (done != null) new Handler(Looper.getMainLooper()).post(done);
        });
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
        s.append(r.time).append(';').append(r.cpuBefore).append(';').append(r.cpuAfter).append(';').append(r.wattsBefore).append(';').append(r.wattsAfter).append(';').append(r.wattsSure);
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
            for (int i = 1; i < l.length; i++) {
                if (l[i].startsWith("!")) r.error = l[i].substring(1);
                else (l[i].startsWith("+") ? r.done : r.left).add(l[i].substring(1).split("\t", 2));
            }
            return r;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
