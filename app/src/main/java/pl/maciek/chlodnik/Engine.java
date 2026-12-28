package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Dumps;
import pl.maciek.chlodnik.core.Lab;
import pl.maciek.chlodnik.core.ProcSampler;

/** Pomiar -> diagnoza -> naprawa -> ponowny pomiar, czy pomogło. */
final class Engine {
    static final class Report {
        Diagnoser.Env env;
        List<Diagnoser.App> apps = new ArrayList<>();
        List<Diagnoser.Cause> causes = new ArrayList<>();
        List<Diagnoser.Check> checks = new ArrayList<>();
        List<String> usage = new ArrayList<>();
        String note = "", top = "";
        long time = System.currentTimeMillis();
    }

    interface Done { void done(Report r); }

    private static final Pattern PKG = Pattern.compile("[A-Za-z][\\w]*(\\.[\\w]+)+");
    private static final Pattern TOP = Pattern.compile("ResumedActivity.*? ([\\w.]+)/");
    private static final ExecutorService WORK = Link.WORK;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    static volatile Report last;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("chlodnik", Context.MODE_PRIVATE); }

    static void check(Context c, boolean auto, Done cb) {
        Context app = c.getApplicationContext();
        WORK.execute(() -> post(run(app, auto), cb));
    }

    static void fix(Context c, Diagnoser.Fix f, String pkg, Done cb) {
        Context app = c.getApplicationContext();
        WORK.execute(() -> post(apply(app, f, pkg), cb));
    }

    private static void post(Report r, Done cb) {
        if (r.env != null) r.checks = Diagnoser.checks(r.env, r.apps);
        last = r;
        if (cb != null) UI.post(() -> cb.done(r));
    }

    static double temp(Context c) {
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0;
    }

    static Diagnoser.Env env(Context c) {
        Diagnoser.Env e = new Diagnoser.Env();
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            e.temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0;
            int plug = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            e.charging = plug != 0;
            e.wireless = plug == BatteryManager.BATTERY_PLUGGED_WIRELESS;
            e.health = b.getIntExtra(BatteryManager.EXTRA_HEALTH, 0);
            e.cycles = b.getIntExtra("android.os.extra.CYCLE_COUNT", 0);
            double amp = Math.abs((double) c.getSystemService(BatteryManager.class).getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));
            // Telefony podają mikro- albo miliampery. Pewnie da się to rozpoznać tylko przy włączonym ekranie.
            int unit = prefs(c).getInt("unit", 0);
            if (unit == 0 && !e.charging && c.getSystemService(PowerManager.class).isInteractive()) {
                unit = Lab.unit(amp);
                if (unit != 0) prefs(c).edit().putInt("unit", unit).apply();
            }
            e.watts = Lab.watts(amp, unit, b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000.0);
        }
        try {
            e.refresh = Math.round(c.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0).getRefreshRate());
        } catch (RuntimeException ignored) { }
        PowerManager pm = c.getSystemService(PowerManager.class);
        e.thermal = Tweaks.active(c, "goraczka") ? 0 : pm.getCurrentThermalStatus(); // nasz wczesny alarm to nie prawdziwy stan
        e.saver = Settings.Global.getInt(c.getContentResolver(), "low_power", 0) == 1;
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities n = cm.getNetworkCapabilities(cm.getActiveNetwork());
            e.mobile = n != null && n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            SignalStrength s = c.getSystemService(TelephonyManager.class).getSignalStrength();
            if (s != null) e.signal = s.getLevel();
        } catch (RuntimeException ignored) { }
        if (pm.isInteractive()) try {
            int v = Restore.brightness(c), max = Restore.maxBrightness();
            if (v >= 0 && v <= max) e.brightness = v * 100 / max;
        } catch (Exception ignored) { }
        return e;
    }

    private static String call(Context c, String... cmd) throws Exception { return Link.call(c, 40_000, cmd); }

    private static String dump(Context c, String what) {
        try {
            return call(c, "dump", what);
        } catch (Exception e) {
            return "";
        }
    }

    private static Report run(Context c, boolean auto) {
        Report r = new Report();
        r.env = env(c);
        Link.ping(c);
        if (Link.ready) {
            try {
                deep(c, r, auto ? 4000 : 9000);
                r.causes = Diagnoser.diagnose(r.env, r.apps);
                if (auto && r.env.hot() && prefs(c).getBoolean("autofix", true)) autofix(c, r);
                return r;
            } catch (Exception e) {
                r.note = "Nie udało się zmierzyć apek: " + e.getMessage();
            }
        }
        r.usage = Usage.suspects(c);
        r.causes = Diagnoser.diagnose(r.env, r.apps);
        return r;
    }

    /** Pełne badanie: procesor, temperatury podzespołów, GPS, aparat, uśpienie, sieć, prąd i bateria. */
    private static void deep(Context c, Report r, long ms) throws Exception {
        Diagnoser.Env e = r.env;
        long b0 = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes(), t0 = System.nanoTime();
        measure(c, r, ms);
        long b1 = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes();
        if (b0 > 0) e.kbps = Math.max(0, (b1 - b0) / 1024.0 / ((System.nanoTime() - t0) / 1e9));
        String thermal = dump(c, "thermalservice");
        e.cpuTemp = Dumps.heat(thermal, 0);
        e.gpuTemp = Dumps.heat(thermal, 1);
        e.skinTemp = Dumps.heat(thermal, 3);
        try {
            e.gpu = Integer.parseInt(call(c, "gpu").replaceAll("\\D", ""));
        } catch (Exception ignored) { }
        e.gps = apps(c, Dumps.gps(dump(c, "location")), r);
        String cam = dump(c, "media.camera"), jobs = dump(c, "jobscheduler"), power = dump(c, "power"), tether = dump(c, "tethering");
        if (!cam.isEmpty()) e.camera = apps(c, Dumps.camera(cam), r);
        if (!jobs.isEmpty()) e.jobs = apps(c, Dumps.jobs(jobs), r);
        if (power.contains("Wake Locks")) {
            e.awake = new ArrayList<>();
            for (Map.Entry<Integer, Long> w : Dumps.wakeLocks(power).entrySet()) {
                String[] p = w.getKey() < 10000 || w.getValue() < 120 ? null : c.getPackageManager().getPackagesForUid(w.getKey());
                if (p == null || p[0].equals(c.getPackageName())) continue;
                Diagnoser.App a = app(c, p[0], r);
                a.cpu = w.getValue(); // tutaj: sekundy
                e.awake.add(a);
            }
        }
        e.deep = !tether.isEmpty();
        e.hotspot = Dumps.hotspot(tether);
        e.fiveG = Dumps.fiveG(dump(c, "telephony.registry"));
        if (ms <= 4000) return; // w automacie nie dokładamy pracy gorącemu telefonowi
        try { prefs(c).edit().putString("rentgen", call(c, "rentgen")).apply(); } catch (Exception ignored) { }
        String use = dump(c, "batterystats --usage");
        if (!use.contains("Estimated power use")) use = dump(c, "batterystats");
        usage(c, Dumps.usage(use), r);
    }

    private static List<Diagnoser.App> apps(Context c, Set<String> pkgs, Report r) {
        if (pkgs == null) return null;
        List<Diagnoser.App> l = new ArrayList<>();
        for (String p : pkgs) l.add(app(c, p, r));
        return l;
    }

    private static Diagnoser.App app(Context c, String pkg, Report r) {
        Diagnoser.App a = new Diagnoser.App();
        boolean exists = info(c.getPackageManager(), pkg) != null;
        a.pkg = exists ? pkg : null;
        a.label = exists ? label(c, pkg) : pkg.equals("?") ? "system" : pkg;
        a.guarded = !exists || guards(c).contains(pkg) || systemOnly(c.getPackageManager(), pkg);
        a.adj = 200; // stan nieznany: nie zakładamy, że apka jest bezczynna
        a.foreground = pkg.equals(r.top);
        for (Diagnoser.App k : r.apps) if (pkg.equals(k.pkg)) a.adj = k.adj;
        return a;
    }

    private static final Map<String, String> PARTS = new HashMap<>();
    static {
        String[][] n = {{"screen", "Ekran"}, {"cpu", "Procesor"}, {"mobile_radio", "Sieć komórkowa"}, {"cell", "Sieć komórkowa"},
                {"wifi", "Wi-Fi"}, {"bluetooth", "Bluetooth"}, {"gnss", "GPS"}, {"gps", "GPS"}, {"camera", "Aparat"}, {"video", "Wideo"},
                {"audio", "Dźwięk"}, {"phone", "Rozmowy"}, {"flashlight", "Latarka"}, {"sensors", "Czujniki"},
                {"ambient_display", "Ekran w spoczynku"}, {"idle", "Czuwanie"}, {"wakelock", "Blokady uśpienia"}, {"gpu", "Grafika"}};
        for (String[] x : n) PARTS.put(x[0], x[1]);
    }

    private static void usage(Context c, Dumps.Usage u, Report r) {
        List<Map.Entry<String, Double>> l = new ArrayList<>();
        for (Map.Entry<String, Double> x : u.parts.entrySet())
            if (PARTS.containsKey(x.getKey())) l.add(new java.util.AbstractMap.SimpleEntry<>("Podzespół: " + PARTS.get(x.getKey()), x.getValue()));
        l.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        l = new ArrayList<>(l.subList(0, Math.min(4, l.size())));
        List<Map.Entry<String, Double>> a = new ArrayList<>();
        for (Map.Entry<Integer, Double> x : u.uids.entrySet()) {
            String[] p = x.getKey() % 100000 < 10000 ? null : c.getPackageManager().getPackagesForUid(x.getKey());
            if (p != null) a.add(new java.util.AbstractMap.SimpleEntry<>(label(c, p[0]), x.getValue()));
        }
        a.sort((x, y) -> Double.compare(y.getValue(), x.getValue()));
        l.addAll(a.subList(0, Math.min(5, a.size())));
        for (Map.Entry<String, Double> x : l)
            if (x.getValue() >= 1) r.usage.add(x.getKey() + ": " + Math.round(x.getValue()) + " mAh");
    }

    static void killAll(Context c, Done cb) {
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            String note;
            try {
                call(app, "killall");
                note = "Zamknąłem apki w tle, które nic teraz nie robią.";
                log(app, note);
            } catch (Exception e) {
                note = "Nie udało się: " + e.getMessage();
            }
            Report r = run(app, false);
            r.note = note;
            post(r, cb);
        });
    }

    private static void measure(Context c, Report r, long ms) throws Exception {
        String top = "";
        Matcher m = TOP.matcher(call(c, "dump", "activity activities"));
        if (m.find()) top = m.group(1);
        r.top = top;
        r.apps = group(c, ProcSampler.decode(call(c, "sample", "" + ms)), top);
        r.env.measured = true;
    }

    /** Łagodne zamknięcie (powiadomienia nadal przychodzą) i sprawdzenie, czy naprawdę pomogło. */
    private static void autofix(Context c, Report r) throws Exception {
        Map<String, Double> before = new HashMap<>();
        long now0 = android.os.SystemClock.elapsedRealtime();
        SEEN.values().removeIf(t -> now0 - t > 20 * 60_000L);
        for (Diagnoser.Cause x : r.causes) {
            boolean again = false;
            if (x.later) {
                Long t = SEEN.putIfAbsent(x.pkg, now0);
                again = t != null && now0 - t >= 150_000;
            }
            if (!(x.auto || again) || before.size() == 3) continue;
            SEEN.remove(x.pkg);
            before.put(x.pkg, load(r, x.pkg));
            call(c, "kill", x.pkg);
        }
        if (before.isEmpty()) return;
        Thread.sleep(6000);
        measure(c, r, 3000);
        StringBuilder ok = new StringBuilder();
        for (Map.Entry<String, Double> x : before.entrySet()) {
            double now = load(r, x.getKey());
            String name = label(c, x.getKey());
            String nums = " (" + Math.round(x.getValue()) + "% → " + Math.round(now) + "%)";
            if (now < x.getValue() * 0.4) {
                if (ok.length() > 0) ok.append(", ");
                ok.append(name).append(nums);
                log(c, "Uspokoiłem: " + name + nums);
            } else {
                log(c, name + " nie odpuszcza" + nums);
            }
            SharedPreferences p = prefs(c);
            p.edit().putInt("n:" + x.getKey(), p.getInt("n:" + x.getKey(), 0) + 1).apply();
        }
        if (ok.length() > 0) r.note = "Uspokoiłem: " + ok;
        r.causes = Diagnoser.diagnose(r.env, r.apps);
    }

    /** Szybki pomiar samych apek, bez raportów systemu. */
    static Report quick(Context c) throws Exception {
        Report r = new Report();
        r.env = env(c);
        measure(c, r, 2000);
        r.causes = Diagnoser.diagnose(r.env, r.apps);
        return r;
    }

    static boolean protectedApp(Context c, String pkg) { return guards(c).contains(pkg) || systemOnly(c.getPackageManager(), pkg); }

    /** Lekki pomiar w trakcie gry: tylko procesor i grafika. */
    static void sampleInto(Context c, Lab.Rec rec) {
        try {
            List<Diagnoser.App> l = group(c, ProcSampler.decode(call(c, "sample", "2000")), "");
            rec.cpuRounds++;
            for (Diagnoser.App a : l) rec.cpu.merge(a.label, a.cpu, Double::sum);
            String g = call(c, "gpu").replaceAll("\\D", "");
            if (!g.isEmpty()) { rec.gpuSum += Integer.parseInt(g); rec.gpuN++; }
        } catch (Exception e) {
            Link.ping(c);
        }
    }

    private static final Map<String, Long> SEEN = new HashMap<>();

    private static double load(Report r, String pkg) {
        for (Diagnoser.App a : r.apps) if (pkg.equals(a.pkg)) return a.cpu;
        return 0;
    }

    private static Report apply(Context c, Diagnoser.Fix f, String pkg) {
        Report r = new Report();
        r.env = env(c);
        boolean app = f == Diagnoser.Fix.STOP || f == Diagnoser.Fix.RESTART_APP;
        if (!Link.ready) {
            r.note = "Najpierw włącz pełny dostęp.";
        } else if (app && (pkg == null || !PKG.matcher(pkg).matches() || guards(c).contains(pkg))) {
            r.note = "Tej apki nie ruszam, bo jest potrzebna systemowi.";
        } else try {
            if (f == Diagnoser.Fix.SAVER) {
                call(c, "saver", "1");
                Thread.sleep(500);
                boolean on = c.getSystemService(PowerManager.class).isPowerSaveMode();
                if (on) {
                    prefs(c).edit().putBoolean("saver", true).putBoolean("watch", true).apply();
                    try { WatchService.start(c); } catch (RuntimeException ignored) { } // pilnuje, żeby to potem wyłączyć
                }
                r.note = on ? "Tryb chłodzenia włączony. Wyłączę go, gdy bateria spadnie do 36,5°."
                            : "Telefon nie pozwolił włączyć oszczędzania. Podczas ładowania to normalne.";
            } else {
                call(c, "stop", pkg);
                if (f == Diagnoser.Fix.RESTART_APP) {
                    Thread.sleep(700);
                    Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
                    if (i != null && i.getComponent() != null)
                        call(c, "start", i.getComponent().flattenToString());
                    r.note = label(c, pkg) + ": uruchomiona na nowo.";
                } else {
                    r.note = label(c, pkg) + ": zatrzymana. Do ponownego otwarcia nie będzie wysyłać powiadomień.";
                }
            }
            log(c, r.note);
            Thread.sleep(2500);
            r.env = env(c);
            deep(c, r, 3000);
            if (f == Diagnoser.Fix.STOP && load(r, pkg) > 5) r.note = label(c, pkg) + " dalej działa mimo zatrzymania. Zwykle uruchamia ją inna apka albo system.";
        } catch (Exception e) {
            r.note = "Nie udało się: " + e.getMessage();
        }
        r.causes = Diagnoser.diagnose(r.env, r.apps);
        return r;
    }

    /** Stałe ograniczenie pracy w tle. Można cofnąć w apce. */
    static void restrict(Context c, String pkg, boolean on, Done cb) {
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            Report r = last == null ? new Report() : last;
            if (r.env == null) r.env = env(app);
            if (!PKG.matcher(pkg).matches() || (on && guards(app).contains(pkg))) {
                r.note = "Tej apki nie ograniczam, bo jest potrzebna systemowi.";
                post(r, cb);
                return;
            }
            try {
                String now = call(app, "background", pkg, on ? "0" : "1");
                boolean ok = now.contains("ignore") == on;
                if (ok) {
                    Set<String> s = new HashSet<>(prefs(app).getStringSet("restricted", new HashSet<>()));
                    if (on) s.add(pkg); else s.remove(pkg);
                    prefs(app).edit().putStringSet("restricted", s).apply();
                }
                r.note = !ok ? "Telefon nie przyjął tej zmiany."
                        : label(app, pkg) + (on ? ": ograniczona w tle. Powiadomienia mogą się spóźniać." : ": ograniczenie zdjęte.");
                log(app, r.note);
            } catch (Exception e) {
                r.note = "Nie udało się: " + e.getMessage();
            }
            post(r, cb);
        });
    }

    /** Działa także bez modułu: zgoda z parowania pozwala cofnąć tę jedną zmianę. */
    static void saverOff(Context c) throws Exception {
        try {
            call(c, "saver", "0");
        } catch (Exception e) {
            if (!Link.canSwitch(c)) throw e;
            Settings.Global.putInt(c.getContentResolver(), "low_power", 0);
        }
        prefs(c).edit().putBoolean("saver", false).commit();
    }

    /** Wyłącza oszczędzanie, ale tylko jeśli włączyła je ta apka. */
    static void saverOffIfCool(Context c) {
        if (Cool.active(c) || !prefs(c).getBoolean("saver", false) || temp(c) > Diagnoser.COOL) return;
        prefs(c).edit().putBoolean("saver", false).apply();
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            try {
                saverOff(app);
                log(app, "Telefon ostygł, wyłączam tryb chłodzenia.");
            } catch (Exception e) {
                prefs(app).edit().putBoolean("saver", true).apply();
            }
        });
    }

    private static List<Diagnoser.App> group(Context c, List<ProcSampler.Proc> procs, String top) {
        PackageManager pm = c.getPackageManager();
        Set<String> guard = guards(c), web = browsers(c);
        Map<String, Diagnoser.App> m = new HashMap<>();
        for (ProcSampler.Proc p : procs) {
            String base = p.name.startsWith("[") ? "jądro systemu" : p.name.split(":")[0], pkg = null;
            ApplicationInfo ai = info(pm, base);
            if (ai != null && p.uid % 100000 >= 10000) {
                pkg = base;
            } else if (p.uid % 100000 >= 10000) {
                String[] byUid = pm.getPackagesForUid(p.uid);
                if (byUid != null && byUid.length == 1) pkg = byUid[0];
            }
            String key = pkg != null ? pkg : base;
            Diagnoser.App a = m.get(key);
            if (a == null) {
                a = new Diagnoser.App();
                a.pkg = pkg;
                a.label = pkg != null ? label(c, pkg) : shortName(base);
                a.foreground = key.equals(top);
                a.browser = web.contains(key);
                a.game = ai != null && ai.category == ApplicationInfo.CATEGORY_GAME;
                a.guarded = pkg == null || guard.contains(pkg) || systemOnly(pm, pkg);
                m.put(key, a);
            }
            a.cpu += p.cpu;
            a.adj = Math.min(a.adj, p.adj);
        }
        m.remove(c.getPackageName());
        m.remove("chlodnik_modul");
        List<Diagnoser.App> out = new ArrayList<>(m.values());
        out.sort((x, y) -> Double.compare(y.cpu, x.cpu));
        return out;
    }

    private static String shortName(String s) {
        String n = s.substring(s.lastIndexOf('/') + 1);
        return n.length() < 3 ? s : n;
    }

    private static ApplicationInfo info(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Składnik systemu bez ikony na pulpicie. */
    private static boolean systemOnly(PackageManager pm, String pkg) {
        ApplicationInfo ai = info(pm, pkg);
        return ai == null || ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && pm.getLaunchIntentForPackage(pkg) == null);
    }

    private static Set<String> browsers(Context c) {
        Set<String> s = new HashSet<>();
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE);
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(i, PackageManager.MATCH_ALL))
            s.add(r.activityInfo.packageName);
        return s;
    }

    /** Nietykalne: telefon, SMS, pulpit, klawiatura, budzik, ułatwienia dostępu, usługi Google. */
    static Set<String> guards(Context c) {
        Set<String> s = new HashSet<>();
        s.add(c.getPackageName());
        s.add("com.android.shell");
        s.add("com.google.android.gms");
        s.add("com.google.android.gsf");
        s.add("com.android.vending");
        s.add("com.android.systemui");
        s.add("com.android.settings");
        PackageManager pm = c.getPackageManager();
        String[] actions = {Intent.ACTION_DIAL, "android.intent.action.SET_ALARM"};
        for (String a : actions) {
            Intent i = new Intent(a);
            for (ResolveInfo r : pm.queryIntentActivities(i, PackageManager.MATCH_ALL)) s.add(r.activityInfo.packageName);
        }
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL))
            s.add(r.activityInfo.packageName);
        String sms = android.provider.Telephony.Sms.getDefaultSmsPackage(c);
        if (sms != null) s.add(sms);
        for (String key : new String[]{"default_input_method", "enabled_accessibility_services", "enabled_notification_listeners"}) {
            String v = null;
            try {
                v = Settings.Secure.getString(c.getContentResolver(), key);
            } catch (SecurityException ignored) { }
            if (v != null) for (String x : v.split(":")) s.add(x.split("/")[0]);
        }
        return s;
    }

    static String label(Context c, String pkg) {
        ApplicationInfo ai = info(c.getPackageManager(), pkg);
        return ai == null ? pkg : c.getPackageManager().getApplicationLabel(ai).toString();
    }

    static synchronized void log(Context c, String s) {
        String line = new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date()) + "  " + s;
        String[] old = prefs(c).getString("log", "").split("\n");
        StringBuilder b = new StringBuilder(line);
        for (int i = 0; i < Math.min(old.length, 29); i++) if (!old[i].isEmpty()) b.append('\n').append(old[i]);
        prefs(c).edit().putString("log", b.toString()).apply();
    }
}
