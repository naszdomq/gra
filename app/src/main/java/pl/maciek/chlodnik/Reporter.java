package pl.maciek.chlodnik;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Dumps;
import pl.maciek.chlodnik.core.Frost;
import pl.maciek.chlodnik.core.Health;
import pl.maciek.chlodnik.core.Lab;
import pl.maciek.chlodnik.core.Outlook;
import pl.maciek.chlodnik.core.ProcSampler;
import pl.maciek.chlodnik.core.Stats;

/** Raport do wklejenia w rozmowie: zbiera wszystko i ocenia, co jest OK, a co nie. */
final class Reporter {
    static final class Result { String text = ""; int bad, warn, ok; long time; }

    static volatile boolean running;
    /** Etap po polsku, np. „Mierzę apki". */
    static volatile String stage = "";

    private static final List<Consumer<Result>> WAITING = new ArrayList<>();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ZoneId ZONE = ZoneId.systemDefault();

    /** Można wołać z głównego wątku; done wraca na główny wątek. Drugie wołanie w trakcie pracy dostaje ten sam raport. */
    static void make(Context c, Consumer<Result> done) {
        synchronized (WAITING) {
            if (done != null) WAITING.add(done);
            if (running) return;
            running = true;
        }
        stage = "Zaczynam";
        Context app = c.getApplicationContext();
        Link.POOL.execute(() -> {
            Result r;
            try {
                r = new Reporter(app).build();
            } catch (Throwable e) {
                android.util.Log.w("Chlodnik", "raport", e);
                r = new Result();
                r.time = System.currentTimeMillis();
                r.text = "RAPORT CHŁODNIKA\nNie udało się złożyć raportu: " + say(e) + "\n";
            }
            Result out = r;
            List<Consumer<Result>> all;
            synchronized (WAITING) {
                all = new ArrayList<>(WAITING);
                WAITING.clear();
                running = false;
            }
            stage = "";
            UI.post(() -> { for (Consumer<Result> d : all) d.accept(out); });
        });
    }

    /** Ostatni raport z pliku albo null. */
    static Result last(Context c) {
        try {
            Result r = new Result();
            r.text = new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8);
            Map<String, String> d = Health.data(r.text);
            r.bad = Integer.parseInt(d.get("bad"));
            r.warn = Integer.parseInt(d.get("warn"));
            r.ok = Integer.parseInt(d.get("ok"));
            r.time = Long.parseLong(d.get("t")) * 1000;
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "raport.txt"); }

    private static String say(Throwable e) {
        if (e instanceof java.util.concurrent.ExecutionException && e.getCause() != null) e = e.getCause();
        if (e instanceof TimeoutException || e instanceof java.net.SocketTimeoutException) return "za długo trwało";
        return e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + Health.cut(e.getMessage(), 160));
    }

    // --- jeden raport ---

    private final Context c;
    private final PackageManager pm;
    private final Health.In in = new Health.In();
    private final Map<String, String> data = new LinkedHashMap<>();
    private final List<String> errors = new ArrayList<>();
    private long end = SystemClock.elapsedRealtime() + 12_000;

    private Reporter(Context c) { this.c = c; pm = c.getPackageManager(); }

    private int left() { return (int) (end - SystemClock.elapsedRealtime()); }

    /** Każdy krok osobno: gdy zawiedzie albo trwa za długo, raport idzie dalej i mówi, czego brakuje. */
    private <T> T get(String name, int sec, T none, Callable<T> work) {
        Future<T> f = Link.POOL.submit(work);
        try {
            T r = f.get(Math.max(300, Math.min(sec * 1000, left())), TimeUnit.MILLISECONDS);
            return r == null ? none : r;
        } catch (Throwable e) {
            f.cancel(true);
            errors.add("[" + name + "] " + say(e));
            return none;
        }
    }

    /** Odczyt z modułu; bez pełnego dostępu pusty, bez wpisu o błędzie. */
    private String ice = "";

    private String ask(String name, int sec, String... cmd) {
        if (!in.access) return "";
        String s = get(name, sec, "", () -> Link.call(c, Math.max(300, Math.min(sec * 1000, left())), cmd));
        if (s.contains("Can't find service") || s.startsWith("Error:") || s.contains("Unknown command")) {
            errors.add("[" + name + "] telefon odpowiedział: " + Health.cut(s.trim(), 120));
            return "";
        }
        return s;
    }

    private void section(Health.Section s, Runnable fill) {
        try {
            fill.run();
        } catch (Throwable e) {
            errors.add("[" + s.title + "] " + say(e));
        }
    }

    private Result build() {
        long now = System.currentTimeMillis(), since = now - 48 * 3600_000L, t0 = SystemClock.elapsedRealtime();
        Map<String, String> old = get("poprzedni raport", 2, new HashMap<>(), () -> {
            Result p = last(c);
            return p == null ? new HashMap<>() : Health.data(p.text);
        });
        stage = "Sprawdzam pełny dostęp";
        in.access = get("pełny dostęp", 9, false, () -> Link.ping(c));
        in.paired = Link.paired(c);
        end = t0 + (in.access ? 48_000 : 13_000);
        Diagnoser.Env env = get("bateria i ekran", 4, null, () -> Engine.env(c));
        if (env != null) {
            if (env.temp > 0) in.temp = env.temp;
            in.powerKnown = in.netKnown = true;
            in.charging = env.charging;
            in.wireless = env.wireless;
            in.health = env.health;
            in.cycles = env.cycles;
            in.mobile = env.mobile;
            in.signal = env.signal;
            in.refresh = env.refresh;
            in.bright = env.brightness;
        }

        stage = in.access ? "Mierzę przez 10 sekund, co pracuje" : "Mierzę pobór prądu";
        Future<String> sample = in.access ? Link.POOL.submit(() -> Link.call(c, 20_000, "sample", "10000")) : null;
        List<Double> watts = new ArrayList<>();
        get("pobór prądu", 13, null, () -> {
            for (int i = 0; i < (in.access ? 9 : 4); i++) {
                Thread.sleep(1000);
                double w = Engine.env(c).watts;
                synchronized (watts) { if (!Double.isNaN(w)) watts.add(w); }
            }
            return null;
        });
        List<ProcSampler.Proc> procs = sample == null ? new ArrayList<>()
                : get("pomiar procesora", 14, new ArrayList<>(), () -> ProcSampler.decode(sample.get(13, TimeUnit.SECONDS)));

        stage = "Sprawdzam temperatury i sieć";
        String thermal = ask("czujniki", 4, "dump", "thermalservice");
        Health.Radio radio = Health.radio(ask("sieć", 4, "dump", "telephony.registry"));
        String recent = ask("procesor z ostatnich minut", 4, "dump", "cpuinfo");
        stage = "Sprawdzam, co zrobiła łatka";
        Map<String, Integer> buckets = Health.buckets(ask("kubełki apek", 5, "raport", "kubelki"));
        String heldText = ask("wstrzymane apki", 4, "raport", "wstrzymane");
        Set<String> held = new HashSet<>(Health.packages(heldText));
        List<String> spared = Health.packages(ask("apki zwolnione z oszczędzania", 4, "raport", "zwolnione"));
        List<Prevent.Rule> rules = get("zapobieganie", 8, new ArrayList<>(), () -> Prevent.rules(c));
        stage = "Czytam historię baterii";
        String secret = ask("ukryte obciążenie", 8, "raport", "ukryte"), inside = ask("wątki systemu", 9, "raport", "watki");
        in.osense = Health.thread(inside, "osense.compress");
        ice = ask("zamrażanie apek", 8, "raport", "zamrazanie");
        String batText = ask("statystyki baterii", 22, "raport", "bateria");
        String usage = ask("zużycie apek", 10, "dump", "batterystats --usage");
        Health.Batt bat = get("odczyt statystyk", 4, new Health.Batt(), () -> Health.batt(batText));
        if (bat.torn) errors.add("[statystyki baterii] telefon uciął odczyt w połowie, listy mogą być niepełne");
        Stats stats = get("statystyki apek", 4, Stats.parse(""), () -> Stats.parse(batText));
        stage = "Czytam zapis temperatury";
        List<Detective.Row> rows = get("czarna skrzynka", 5, new ArrayList<>(), () -> BlackBox.rows(c));

        stage = "Składam raport";
        Health.Section verdict = new Health.Section("OCENA", 0, 99), change = new Health.Section("ZMIANA: poprzednio → teraz", 1, 5),
                cpu = new Health.Section("PROCESOR TERAZ", 4, 10), power = new Health.Section("ZUŻYCIE OD OSTATNIEGO NAŁADOWANIA", 6, 10),
                heat = new Health.Section("NAGRZANIA 48 H", 3, 16), patch = new Health.Section("ŁATKA", 7, 19),
                prevent = new Health.Section("ZAPOBIEGANIE", 2, 17), hidden = new Health.Section("UKRYTE OBCIĄŻENIE", 1, 9), log = new Health.Section("BŁĘDY I DZIENNIK", 2, 12);

        in.skin = Health.heat(thermal, 3);
        // Zapis patrzy, czy sieć jest komórkowa; przy Wi-Fi rodzaj komórkowej nie ma znaczenia.
        in.net = in.mobile ? radio.net : Link.onWifi(c) ? "Wi-Fi" : "";
        in.weak = bat.weak;
        if (bat.hours >= 1) in.radioMin = bat.radioMin / bat.hours;
        in.awake = bat.awake;
        section(cpu, () -> busy(cpu, procs, recent));
        section(power, () -> consumers(power, bat, stats, usage));
        section(heat, () -> history(heat, rows, since, now, bat));
        section(cpu, () -> { synchronized (watts) { power(cpu, watts, thermal, radio); } });
        section(patch, () -> patch(patch, buckets, held, !heldText.isEmpty(), spared));
        section(prevent, () -> prevent(prevent, rules));
        section(hidden, () -> {
            for (String x : Health.hidden(secret, u -> who(u))) hidden.add(x);
            String t = Health.threads(inside);
            if (!t.isEmpty()) hidden.add(t);
            if (hidden.lines.isEmpty()) hidden.add("brak danych" + (in.access ? "" : ", wymaga pełnego dostępu"));
        });
        Health.Section fresh9 = new Health.Section("NOWE METODY", 2, 40);
        for (Unit u : Units.ALL) {
            for (String x : get(u.id, 6, new ArrayList<String>(), () -> u.report(c))) fresh9.add(u.id + ": " + x);
            for (String[] x : get(u.id + " dane", 3, new ArrayList<String[]>(), () -> u.data(c))) data.put(x[0], x[1]);
        }
        section(verdict, () -> {
            double t = Engine.temp(c), sl = Outlook.slope(BlackBox.recent(), System.currentTimeMillis()), hr = Engine.headroom(c, t);
            verdict.add(String.format(new java.util.Locale("pl"), "Prognoza: %s; tempo %s; za 10 min %.1f°; zapas wg Androida %s (1,0 = mocne zwalnianie)", Outlook.NAME[Engine.outlook(c, t)].toLowerCase(),
                    Double.isNaN(sl) ? "brak danych" : String.format(new java.util.Locale("pl"), "%+.2f°/min", sl), Outlook.ahead(t, sl), Double.isNaN(hr) ? "brak danych" : String.format(new java.util.Locale("pl"), "%.2f", hr)));
            Detective.Report d = BlackBox.report(c);
            List<String> w = new ArrayList<>();
            for (Detective.Suspect x : d.suspects) if (w.size() < 4) w.add(x.title + " [" + x.sure() + "]");
            verdict.add("Przyczyny z 7 dni: " + (w.isEmpty() ? "nie wiem, nic się nie powtarza" : String.join("; ", w)));
            verdict.add(own());
        });
        section(verdict, () -> {
            in.capacity = capacity(bat);
            in.guardOn = Engine.prefs(c).getBoolean("watch", false);
            for (ActivityManager.RunningServiceInfo s : c.getSystemService(ActivityManager.class).getRunningServices(200))
                in.guard |= s.service.getClassName().equals(WatchService.class.getName()) && s.pid > 0;
            in.recordFresh = !rows.isEmpty() && now - rows.get(rows.size() - 1).t < 3600_000L;
        });

        Result r = new Result();
        r.time = now;
        List<Health.Check> checks = Health.judge(in);
        for (Health.Check x : checks) {
            if (x.v == Health.V.ZLE) r.bad++;
            if (x.v == Health.V.UWAGA) r.warn++;
            if (x.v == Health.V.OK) r.ok++;
            verdict.add(x.line());
        }
        section(verdict, () -> {
            Set<String> skip = new java.util.TreeSet<>(Engine.prefs(c).getStringSet("pomin", new HashSet<>()));
            data.put("skipped", String.join(",", skip));
            if (!skip.isEmpty()) verdict.add("Pominięte świadomie przez użytkownika (nie proponować ponownie): " + String.join(", ", skip));
        });
        keys(now, bat, checks, r);
        String was = old.get("t"), fresh = Health.since(old, data);
        if (!fresh.isEmpty()) change.add(fresh);
        for (String s : Health.compare(old, data)) change.add(s);
        if (was != null && was.matches("\\d{1,11}")) change.lines.add(0, "Poprzedni raport: " + Health.date(Long.parseLong(was) * 1000, ZONE) + ", wersja " + old.get("app"));
        section(log, () -> diary(log));
        List<Health.Section> all = new ArrayList<>(java.util.Arrays.asList(verdict, change, cpu, fresh9, hidden, power, heat, patch, prevent, log));
        long took = (SystemClock.elapsedRealtime() - t0) / 1000;
        r.text = Health.compose(head(now, rows, bat, took), all, data);
        try {
            File tmp = new File(c.getFilesDir(), "raport.tmp");
            Files.write(tmp.toPath(), r.text.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), file(c).toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "zapis raportu: " + e);
        }
        return r;
    }

    private String version() {
        try {
            return pm.getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "brak";
        }
    }

    private String head(long now, List<Detective.Row> rows, Health.Batt bat, long took) {
        long plug = -1;
        for (Detective.Row x : rows) if (x.charging) plug = x.t;
        return "RAPORT CHŁODNIKA, wersja " + version() + ", format " + Health.FORMAT + "\n"
                + "W środku: pomiary telefonu, nazwy pakietów apek i dziennik Chłodnika. Bez kont, nazw sieci, numerów, położenia i treści powiadomień.\n"
                + "Dla Claude'a: „brak” znaczy, że nie zmierzono, a nie zero. Procent procesora: 100% = jeden rdzeń. Progi OCENY są przyjęte z doświadczenia, nie z danych producenta. Waty pochodzą z licznika baterii i przy dwóch ogniwach mogą być zaniżone.\n"
                + "Data: " + Health.date(now, ZONE) + " (pomiar " + took + " s)\n"
                + "Telefon: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", " + Build.DISPLAY + ", poprawki zabezpieczeń " + Build.VERSION.SECURITY_PATCH + "\n"
                + "Od włączenia telefonu: " + Health.span(SystemClock.elapsedRealtime()) + ". Od ostatniego wpisu z ładowaniem: "
                + (in.charging ? "ładuje się teraz" : plug < 0 ? "brak w zapisie" : Health.span(now - plug))
                + ". Statystyki baterii obejmują: " + (Double.isNaN(bat.hours) ? "brak" : Health.n(bat.hours) + " h na baterii") + (bat.hours < 1 ? " (za mało na wnioski)" : "") + "\n"
                + "Pełny dostęp: " + (in.access ? "tak, moduł " + pl.maciek.chlodnik.core.Daemon.VERSION : "nie, więc brakuje procesora, blokad i stanu apek")
                + (Patch.running() ? "\nUwaga: w trakcie pomiaru pracowała łatka, więc procesor jest zawyżony." : "") + "\n";
    }

    // --- sekcje ---

    private static final class Load { double cpu; int uid, adj = 1001; }

    private void busy(Health.Section s, List<ProcSampler.Proc> procs, String recent) {
        if (procs.isEmpty()) {
            s.add("Pomiar procesora: brak" + (in.access ? "" : ", wymaga pełnego dostępu"));
            for (String x : get("ślady użycia", 5, new ArrayList<String>(), () -> Usage.suspects(c))) s.add("Ostatnia doba: " + x);
            return;
        }
        String front = get("apka na ekranie", 3, "", () -> Usage.foreground(c));
        Map<String, Load> by = new HashMap<>();
        double own = 0, screen = 0, apps = 0, sys = 0, core = 0;
        for (ProcSampler.Proc p : procs) {
            String name = Health.thread(p.name), pkg = name.split(":")[0];
            if (pkg.equals(c.getPackageName()) || pkg.equals("chlodnik_modul")) { own += p.cpu; continue; }
            if (pkg.equals(front)) screen += p.cpu;
            else if (name.startsWith("[")) core += p.cpu;
            else if (p.uid % 100000 < 10000) sys += p.cpu;
            else apps += p.cpu;
            Load l = by.computeIfAbsent(name, k -> new Load());
            l.cpu += p.cpu;
            l.uid = p.uid;
            l.adj = Math.min(l.adj, p.adj);
        }
        in.cached = Frost.load(Frost.awake(procs));
        in.bgCpu = apps + sys + core;
        s.add("Próbka 10 s przy otwartym Chłodniku. Poza ekranem " + Math.round(in.bgCpu) + "%: apki " + Math.round(apps) + "%, system " + Math.round(sys)
                + "%, jądro " + Math.round(core) + "%. Apka na ekranie: " + (front.isEmpty() ? "nieznana" : front) + (screen > 0 ? " " + Math.round(screen) + "%" : "")
                + ". Sam Chłodnik z modułem: " + Math.round(own) + "% (nie wliczam).");
        List<Map.Entry<String, Load>> l = new ArrayList<>(by.entrySet());
        l.sort((a, b) -> Double.compare(b.getValue().cpu, a.getValue().cpu));
        for (Map.Entry<String, Load> x : l.subList(0, Math.min(14, l.size()))) {
            Load v = x.getValue();
            boolean kernel = x.getKey().startsWith("[");
            s.add(Health.n(v.cpu) + "% " + x.getKey() + " (" + (kernel ? "jądro" : x.getKey().split(":")[0].equals(front) ? "na ekranie"
                    : v.uid % 100000 < 10000 ? Health.system(v.uid % 100000) : Health.state(v.adj) + ", " + v.adj) + ")");
        }
        double[] min = new double[1];
        List<Health.Item> r = Health.cpuinfo(recent, min);
        List<String> top = new ArrayList<>();
        for (Health.Item x : r.subList(0, Math.min(6, r.size()))) top.add(x.name + " " + Health.n(x.value) + "%");
        if (!top.isEmpty()) s.lines.add(1, Health.clean("Wcześniej wg Androida" + (Double.isNaN(min[0]) ? "" : " (średnia z " + Health.n(min[0]) + " min)") + ": " + String.join(", ", top)));
    }

    private void power(Health.Section s, List<Double> watts, String thermal, Health.Radio radio) {
        double w = Lab.median(watts);
        data.put("watts_now", Health.raw(w));
        String heat = Health.sensors(thermal);
        int at = Math.min(1, s.lines.size());
        s.lines.add(at, Health.clean("Pobór teraz: " + (Double.isNaN(w) ? "brak" : Health.n(w) + " W") + (in.charging ? " (to prąd ładowania, nie zużycie)" : "")
                + ". Czujniki: " + (heat.isEmpty() ? "brak" : heat) + ". Sygnał komórkowy: " + (radio.net.isEmpty() ? "typ nieznany" : radio.net)
                + (radio.dbm == 0 ? "" : ", " + radio.dbm + " dBm")));
    }

    private String who(int uid) {
        if (uid % 100000 < 10000) return Health.system(uid % 100000);
        String[] p = Engine.packages(pm, uid);
        return p == null || p.length == 0 ? "uid " + uid : p[0] + (p.length > 1 ? " (+" + (p.length - 1) + " wspólne)" : "");
    }

    private void consumers(Health.Section s, Health.Batt b, Stats st, String usage) {
        double h = b.hours;
        if (Double.isNaN(h) && usage.isEmpty()) {
            s.add("Brak statystyk baterii" + (in.access ? "" : ", wymagają pełnego dostępu") + ".");
            return;
        }
        s.add("Ekran włączony " + min(b.screenMin) + ", głęboki sen " + min(b.dozeMin) + ", ubyło: z ekranem " + pct(b.onPct) + ", bez ekranu " + pct(b.offPct)
                + (b.lte + b.nr > 0 ? ". Czas w sieci: LTE " + part(b.lte) + ", 5G " + part(b.nr) + " (5G z LTE bywa liczone jako LTE)." : ". Czas w LTE i 5G: brak danych."));
        List<String> parts = new ArrayList<>();
        Dumps.usage(usage).parts.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue(), x.getValue())).limit(7)
                .forEach(x -> { if (x.getValue() >= 1) parts.add(x.getKey() + " " + Math.round(x.getValue())); });
        if (!parts.isEmpty()) s.add("Podzespoły, mAh wg Androida: " + String.join(", ", parts));
        Map<Integer, double[]> split = Health.split(usage);
        if (split.isEmpty()) for (Map.Entry<Integer, Stats.Uid> x : st.uids.entrySet())
            split.put(x.getKey(), new double[]{x.getValue().mah, Double.NaN, Double.NaN, Double.NaN, Double.NaN});
        split.entrySet().stream().filter(x -> x.getValue()[0] >= 1).sorted((x, y) -> Double.compare(y.getValue()[0], x.getValue()[0])).limit(10).forEach(x -> {
            double[] v = x.getValue();
            Stats.Uid u = st.uids.get(x.getKey());
            boolean no = Double.isNaN(v[1]) && Double.isNaN(v[2]) && Double.isNaN(v[3]) && Double.isNaN(v[4]);
            s.add(Math.round(v[0]) + " mAh " + who(x.getKey()) + (no ? "" : ": ekran " + Health.n(v[1]) + ", tło " + Health.n(v[2]) + ", usługa " + Health.n(v[3]) + ", uśpiona " + Health.n(v[4]))
                    + (u == null ? "" : "; na ekranie " + Math.round(u.fgMin) + " min, procesor " + Math.round(u.cpuMin) + " min"));
        });
        if (!(h >= 1)) return;
        List<String> wake = new ArrayList<>(), tags = new ArrayList<>(), core = new ArrayList<>(), why = new ArrayList<>(), alarm = new ArrayList<>(), jobs = new ArrayList<>();
        in.wake = 0;
        st.uids.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue().wakeMin, x.getValue().wakeMin)).limit(5).forEach(x -> {
            double v = x.getValue().wakeMin / h;
            if (v < 0.1) return;
            if (wake.isEmpty()) { in.wake = v; in.wakeWho = who(x.getKey()); }
            wake.add(who(x.getKey()) + " " + Health.n(v));
        });
        if (st.uids.isEmpty()) in.wake = Double.NaN;
        for (Health.Item x : b.wake) if (tags.size() < 4) tags.add(x.name + " (" + who(x.uid) + ") " + Health.n(x.value / h));
        for (Health.Item x : b.kernel) if (core.size() < 4) core.add(x.name + " " + Health.n(x.value / h));
        for (Health.Item x : b.reasons) if (why.size() < 4) why.add(x.name + " " + Health.n(x.value / h));
        for (Health.Item x : b.alarms) if (alarm.size() < 4) alarm.add(who(x.uid) + " " + Health.n(x.value / h));
        for (Health.Item x : b.jobs) if (jobs.size() < 4) jobs.add(x.name + " " + Health.n(x.value / h));
        s.lines.add(1, Health.cut(Health.clean("Blokady uśpienia, min/h: " + list(wake)), 420));
        s.lines.add(2, Health.cut(Health.clean("Nazwy blokad, min/h: " + list(tags)), 420));
        s.lines.add(3, Health.cut(Health.clean("Blokady jądra, min/h: " + list(core) + ". Wybudzenia na godzinę: " + list(why)), 420));
        s.lines.add(4, Health.cut(Health.clean("Budziki na godzinę: " + list(alarm) + ". Zadania, min/h: " + list(jobs)), 420));
    }

    private static String list(List<String> l) { return l.isEmpty() ? "brak" : String.join(", ", l); }
    private static String min(double m) { return Double.isNaN(m) ? "brak" : Health.span((long) (m * 60_000)); }
    private static String pct(double p) { return Double.isNaN(p) ? "brak" : Math.round(p) + "%"; }
    private static String part(double p) { return Double.isNaN(p) ? "brak" : Math.round(p * 100) + "%"; }

    private void history(Health.Section s, List<Detective.Row> rows, long since, long now, Health.Batt bat) {
        double[] off = Health.offDrain(rows, since), on = Health.onWatts(rows, since);
        if (bat.offHours >= 1 && !Double.isNaN(bat.offPct)) {
            in.offRate = bat.offPct / bat.offHours;
            in.offHours = bat.offHours;
            in.offFrom = "statystyki Androida";
        } else {
            in.offRate = off[0];
            in.offHours = off[1];
            in.offFrom = "czarna skrzynka";
        }
        in.onWatts = on[0];
        in.onCount = (int) on[1];
        List<Detective.Row> two = new ArrayList<>();
        for (Detective.Row x : rows) if (x.t >= since) two.add(x);
        double ms = 0, peak = Double.NaN;
        for (int i = 0; i < two.size(); i++) {
            if (i > 0) ms += Math.min(25 * 60_000L, two.get(i).t - two.get(i - 1).t);
            if (!(two.get(i).temp <= peak)) peak = two.get(i).temp;
        }
        in.hours = ms / 3.6e6;
        if (two.isEmpty()) {
            s.add("Czarna skrzynka jest pusta" + (Engine.prefs(c).getBoolean("watch", false) ? "." : ", bo strażnik jest wyłączony."));
            return;
        }
        in.peak = peak;
        List<Health.Episode> eps = Health.hot(rows, since);
        in.hot = eps.size();
        // Najgorętsze zostają, ale w kolejności od najnowszego, bo ucinamy od końca.
        List<Health.Episode> show = new ArrayList<>(eps);
        show.sort((a, b) -> Double.compare(b.peak, a.peak));
        show = new ArrayList<>(show.subList(0, Math.min(8, show.size())));
        show.sort((a, b) -> Long.compare(b.start, a.start));
        for (String x : Health.skin(rows, since, ZONE)) s.add(x);
        s.add("Najwyższa temperatura baterii co 30 min. „+” ładowanie, „.” brak wpisu (zwykle telefon spał):");
        for (String x : Health.tempLines(rows, now, 48, ZONE)) s.add(x);
        s.add(eps.isEmpty() ? "Nie było chwili powyżej 38,5°." : "Chwil powyżej 38,5°: " + eps.size() + (eps.size() > show.size() ? ", pokazuję 8 najgorętszych" : "") + ", od najnowszej. Procesor i ekran liczone od 15 min przed progiem:");
        for (Health.Episode e : show) s.add("* " + Health.line(e, ZONE));
    }

    private double capacity(Health.Batt b) {
        BatteryManager m = c.getSystemService(BatteryManager.class);
        double now = m.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        int level = m.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        // Przy skrajnych poziomach dzielenie zbyt mocno powiększa błąd.
        double est = now > 0 && level >= 40 && level <= 90 ? now / 1000 / level * 100 : Double.NaN;
        data.put("cap_counter", Health.raw(est));
        data.put("cap_learned", Health.raw(b.learned));
        return Double.isNaN(est) ? b.learned : est;
    }

    private void patch(Health.Section s, Map<String, Integer> buckets, Set<String> held, boolean heldKnown, List<String> spared) {
        SharedPreferences p = c.getSharedPreferences("latka", Context.MODE_PRIVATE);
        in.patched = Patch.applied(c);
        Patch.Result r = Patch.last(c);
        if (r != null) {
            if (r.error != null) in.patchError = r.error;
            s.add("Ostatnie uruchomienie: " + Health.date(r.time, ZONE) + ". Procesor poza ekranem " + pct(r.cpuBefore) + " → " + pct(r.cpuAfter)
                    + " (krótkie pomiary, sam spadek nie dowodzi, że to zasługa łatki).");
            List<String> done = new ArrayList<>(), left = new ArrayList<>();
            for (String[] x : r.done) done.add(x[0]);
            for (String[] x : r.left) left.add(x[0]);
            if (!r.headline.isEmpty()) s.add(r.headline + ". " + String.join(" ", r.info));
            s.add("Weszło: " + list(done) + ". Zostało: " + list(left));
        } else s.add("Łatka nie była jeszcze uruchomiona.");
        if (p.getBoolean("again", false)) s.add("Przy ostatnim planie było za mało statystyk baterii. Strażnik powtórzy plan sam, gdy zbierze 3 h.");

        int ours = 0, kept = 0, lost = 0;
        List<String> state = new ArrayList<>();
        Set<String> mine = new HashSet<>();
        for (Map.Entry<String, ?> x : p.getAll().entrySet()) if (x.getKey().startsWith("a_")) {
            String pkg = x.getKey().substring(2);
            mine.add(pkg);
            ours++;
            boolean sleep = !String.valueOf(x.getValue()).endsWith(" W");
            int b = buckets.getOrDefault(pkg, -1);
            if (b < 0 && !held.contains(pkg)) { state.add(pkg + ": stan nieznany"); continue; }
            // Rzadszy kubełek system sam podnosi po otwarciu apki, więc to nie jest usterka.
            boolean ok = sleep ? held.contains(pkg) || b == 45 : b >= 40;
            if (ok || !sleep) kept++; else lost++;
            state.add(pkg + (sleep ? ": zakaz pracy w tle, " + (ok ? "trzyma" : "PUŚCIŁA") : ": rzadsza praca") + (b < 0 ? "" : ", kubełek " + Health.bucket(b)));
        }
        if (ours == 0) in.patchKept = 0;
        else if (kept + lost > 0) { in.patchKept = kept; in.patchLost = lost; }
        s.add(ours == 0 ? "Apki ograniczone przez łatkę: żadna." : "Apki ograniczone przez łatkę (" + ours + "): " + String.join("; ", state.subList(0, Math.min(12, state.size()))));

        if (!buckets.isEmpty()) {
            Map<Integer, Integer> n = new java.util.TreeMap<>();
            int all = 0, slept = 0;
            for (Map.Entry<String, Integer> x : buckets.entrySet()) if (user(x.getKey())) {
                all++;
                n.merge(x.getValue(), 1, Integer::sum);
                if (x.getValue() == 45 && !mine.contains(x.getKey())) slept++;
            }
            List<String> l = new ArrayList<>();
            for (Map.Entry<Integer, Integer> x : n.entrySet()) l.add(Health.bucket(x.getKey()) + " " + x.getValue());
            int h = 0, w = 0;
            for (String x : held) if (user(x)) h++;
            for (String x : spared) if (user(x)) w++;
            s.add("Kubełki " + all + " zainstalowanych apek: " + String.join(", ", l) + ". Uśpione bez udziału łatki (przez system lub użytkownika): " + slept
                    + ". Z zakazem pracy w tle: " + (heldKnown ? h : "brak") + ". Zwolnione z oszczędzania: " + w + ".");
            data.put("bucket45_system", "" + slept);
            data.put("bg_blocked", heldKnown ? "" + h : "");
        }
        String diag = p.getString("diag", "").trim().replace("\n", "; ");
        if (!diag.isEmpty()) s.add("Liczniki z planowania: " + diag);
        List<String> why = Health.why(p.getString("why", ""), 25);
        if (why.isEmpty()) s.add("Dziennik decyzji łatki: brak. Powstanie przy następnym uruchomieniu łatki.");
        for (String x : why) s.add(x);
    }

    private boolean user(String pkg) {
        try {
            return (pm.getApplicationInfo(pkg, 0).flags & ApplicationInfo.FLAG_SYSTEM) == 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void prevent(Health.Section s, List<Prevent.Rule> rules) {
        if (!rules.isEmpty()) in.rules = new int[6];
        for (Prevent.Rule x : rules) {
            boolean off = x.state == Prevent.State.OFF, waits = off && x.detail.startsWith("Czeka");
            int k = x.state == Prevent.State.ON ? 0 : x.state == Prevent.State.NEEDS_USER ? 2 : x.state == Prevent.State.UNSUPPORTED ? 3
                    : waits ? 5 : off && (!x.refusal.isEmpty() || x.auto && in.patched) ? 1 : 4;
            in.rules[k]++;
            // W nawiasie bywa adres prywatnego DNS, który potrafi wskazywać konto.
            String more = x.id.equals("dns") ? x.detail.replaceAll(" ?\\([^)]*\\)", "") : x.detail;
            s.add(new String[]{"W PORZĄDKU", "NIE DZIAŁA, CHOĆ POWINNA", "CZEKA NA UŻYTKOWNIKA", "TELEFON NIE OBSŁUGUJE", "WYŁĄCZONA (do wyboru)", "CZEKA NA WARUNKI"}[k]
                    + " | " + x.id + " | " + x.title + (x.ours ? " | zmienił to Chłodnik" : "") + (more.isEmpty() ? "" : " | " + more)
                    + (x.refusal.isEmpty() ? "" : " | telefon odpowiedział: " + Health.cut(x.refusal, 140)));
            data.put("rule_" + x.id, x.state.name());
        }
        if (rules.isEmpty()) s.add("Lista zasad jest pusta.");
        String bad = c.getSharedPreferences("zapobieganie", Context.MODE_PRIVATE).getString("komp_fail", "");
        if (!bad.isEmpty()) s.add("Odmowy przy przygotowaniu apek: " + Health.cut(bad, 200));
        List<String> hits = new ArrayList<>();
        for (String x : Prevent.bursts(c)) { // czas|apka|% rdzenia|minuty|co zrobiłem
            String[] f = x.split("\\|", 5);
            if (f.length == 5 && f[0].matches("\\d{1,15}") && hits.size() < 5)
                hits.add(Health.date(Long.parseLong(f[0]), ZONE) + " " + f[1] + " " + f[2] + "% przez " + f[3] + " min: " + f[4]);
        }
        s.add("Zrywy w tle złapane przez strażnika: " + (hits.isEmpty() ? "żadnych." : String.join("; ", hits)));
        List<String> cold = new ArrayList<>();
        for (String x : Prevent.frozen(c)) {
            String[] f = x.split("\\|", 4);
            if (f.length == 4 && f[0].matches("\\d{1,15}") && cold.size() < 6) cold.add(Health.date(Long.parseLong(f[0]), ZONE) + " " + f[1] + " " + f[2] + "% → " + f[3] + "%");
        }
        Boolean off = Frost.off(ice);
        s.add("Zamrażarka: " + (cold.isEmpty() ? "jeszcze nic nie zamroziła" : String.join("; ", cold)) + ". Zamrażanie w samym Androidzie: " + (off == null ? "brak danych" : off ? "WYŁĄCZONE" : "włączone")
                + (Prevent.frostSaid(c).isEmpty() ? "" : ". Ostatnia odpowiedź telefonu: " + Health.cut(Prevent.frostSaid(c), 80)));
        if (!ice.trim().isEmpty()) s.add("Szczegóły zamrażania: " + Health.cut(ice.trim().replaceAll("\\s*\n\\s*", ", "), 260));
        List<String> l = new ArrayList<>();
        for (Tweaks.Tweak t : Tweaks.ALL) {
            String[] r = Tweaks.result(c, t.id);
            if (r == null || r.length < 2) continue;
            String v = r[0].equals("1") ? "pomaga" : r[0].equals("0") ? "bez pewnej różnicy" : r[0].equals("-1") ? "szkodzi" : r[0].equals("-3") ? "nie przyjęta przez telefon" : "nie zmierzona, brak danych o prądzie";
            double w;
            try { w = Double.parseDouble(r[1]); } catch (NumberFormatException e) { w = Double.NaN; }
            l.add(t.id + ": " + v + (Double.isNaN(w) || v.startsWith("nie") ? "" : ", zysk " + (w < 0 ? "-" : "") + raw2(w) + " W"));
        }
        if (!l.isEmpty()) s.add("Zmierzone kiedyś na tym telefonie: " + String.join("; ", l));
        // Ten odczyt robi przed chwilą zasada o wydajności; bez dostępu byłby nieaktualny.
        String keys = in.access ? Engine.prefs(c).getString("rentgen", "") : "";
        String dns = null;
        try { dns = android.provider.Settings.Global.getString(c.getContentResolver(), "private_dns_mode"); } catch (SecurityException ignored) { }
        s.add("Prywatny DNS: " + (dns == null ? "brak odczytu" : dns) + ". Ustawienia producenta związane z wydajnością: "
                + (keys.trim().isEmpty() ? "brak" : keys.trim().replace("\n", ", ")));
    }

    /** Ile pracuje sam Chłodnik. Procenty doby są szacunkiem, bo Android nie mierzy prądu pojedynczej apki. */
    private String own() {
        double app = android.os.Process.getElapsedCpuTime() / 1000.0, h = (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 3600_000.0, mod = 0, mh = 0;
        if (Link.ready) try {
            String[] s = Link.call(c, 5000, "raport", "wlasne").trim().split(" ");
            mod = Double.parseDouble(s[0]) / 100; mh = Double.parseDouble(s[1]) / 3600;
        } catch (Exception ignored) { }
        if (h < 1) return "Własne zużycie: za krótko działam, żeby to uczciwie policzyć.";
        double day = app / h * 24 + (mh > 0.5 ? mod / mh * 24 : 0);
        data.put("own_cpu_day", Health.raw(day));
        // Założenie: 0,5 W za pracę jednego rdzenia przy lekkich zadaniach i bateria około 18 Wh.
        return String.format(new java.util.Locale("pl"), "Własne zużycie: %.0f s procesora na dobę razem z modułem, czyli szacunkowo %.2f%% baterii (cel poniżej 1%%)", day, day * 0.5 / 3600 / 18 * 100);
    }

    private static String raw2(double w) { return Health.raw(Math.abs(w)).replace('.', ','); }

    private void diary(Health.Section s) {
        for (String x : errors) s.add("BŁĄD RAPORTU " + x);
        if (errors.isEmpty()) s.add("Błędy przy zbieraniu raportu: brak.");
        try {
            for (ApplicationExitInfo x : c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 3))
                s.add("Chłodnik zakończony " + Health.date(x.getTimestamp(), ZONE) + ": " + exit(x.getReason()) + (x.getDescription() == null ? "" : ", " + Health.cut(x.getDescription(), 80)));
        } catch (RuntimeException e) {
            s.add("Powody zamknięcia Chłodnika: " + say(e));
        }
        String log = Engine.prefs(c).getString("log", "");
        int n = 0;
        for (String x : log.split("\n")) if (!x.trim().isEmpty() && n++ < 15) s.add(Health.cut(x.trim(), 160));
        if (n == 0) s.add("Dziennik apki jest pusty.");
    }

    private static String exit(int r) {
        switch (r) {
            case ApplicationExitInfo.REASON_CRASH: case ApplicationExitInfo.REASON_CRASH_NATIVE: return "awaria apki";
            case ApplicationExitInfo.REASON_ANR: return "apka się zawiesiła";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "brak pamięci";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "system uznał, że zużywa za dużo";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "zamknięta przez użytkownika lub aktualizację";
            case ApplicationExitInfo.REASON_SIGNALED: return "zabita przez system";
            default: return "powód Androida nr " + r;
        }
    }

    /** Blok dla maszyny: te same klucze w każdym raporcie, pusta wartość = nie zmierzono. */
    private void keys(long now, Health.Batt b, List<Health.Check> checks, Result r) {
        Map<String, String> d = new LinkedHashMap<>();
        d.put("fmt", "" + Health.FORMAT);
        d.put("app", version());
        d.put("t", "" + now / 1000);
        d.put("android", Build.VERSION.RELEASE);
        d.put("access", in.access ? "1" : "0");
        d.put("bad", "" + r.bad);
        d.put("warn", "" + r.warn);
        d.put("ok", "" + r.ok);
        d.put("temp", Health.raw(in.temp));
        d.put("skin", Health.raw(in.skin));
        d.put("peak48", Health.raw(in.peak));
        d.put("hot48", in.hot < 0 ? "" : "" + in.hot);
        d.put("log_h", Health.raw(in.hours));
        d.put("bgcpu", Health.raw(in.bgCpu));
        d.put("offdrain", in.offHours >= 1 ? Health.raw(in.offRate) : "");
        d.put("awake", Health.raw(in.awake * 100));
        d.put("onwatts", Health.raw(in.onWatts));
        d.put("osense", Health.raw(in.osense));
        d.put("cached", Health.raw(in.cached));
        d.put("wake_min_h", Health.raw(in.wake));
        d.put("wake_pkg", in.wakeWho == null ? "" : in.wakeWho);
        d.put("off_h", Health.raw(b.offHours));
        d.put("off_pct", Health.raw(b.offPct));
        d.put("mobile", in.netKnown ? in.mobile ? "1" : "0" : "");
        d.put("net", in.net);
        d.put("signal", in.signal < 0 ? "" : "" + in.signal);
        d.put("weak_pct", Health.raw(in.weak * 100));
        d.put("radio_min_h", Health.raw(in.radioMin));
        d.put("charging", in.powerKnown ? in.charging ? "1" : "0" : "");
        d.put("cycles", in.cycles > 0 ? "" + in.cycles : "");
        d.put("stats_h", Health.raw(b.hours));
        d.put("hz", in.refresh > 0 ? "" + in.refresh : "");
        d.put("guard", in.guard ? "1" : "0");
        d.put("patch", in.patched ? "1" : "0");
        d.put("patch_kept", in.patchKept < 0 ? "" : "" + in.patchKept);
        d.put("patch_lost", in.patchKept < 0 ? "" : "" + in.patchLost);
        d.put("rules_on", in.rules == null ? "" : "" + in.rules[0]);
        d.put("rules_failed", in.rules == null ? "" : "" + in.rules[1]);
        d.putAll(data);
        StringBuilder not = new StringBuilder();
        for (Health.Check x : checks) if (x.v != Health.V.OK) not.append(not.length() > 0 ? "," : "").append(x.id).append(':').append(x.v.name());
        d.put("notok", not.toString());
        data.clear();
        data.putAll(d);
    }
}
