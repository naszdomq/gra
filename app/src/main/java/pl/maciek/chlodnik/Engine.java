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
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.ProcSampler;

/** Pomiar -> diagnoza -> naprawa -> ponowny pomiar, czy pomogło. */
final class Engine {
    static final class Report {
        Diagnoser.Env env;
        List<Diagnoser.App> apps = new ArrayList<>();
        List<Diagnoser.Cause> causes = new ArrayList<>();
        String note = "";
    }

    interface Done { void done(Report r); }

    private static final Pattern PKG = Pattern.compile("[A-Za-z][\\w]*(\\.[\\w]+)+");
    private static final Pattern TOP = Pattern.compile("ResumedActivity.*? ([\\w.]+)/");
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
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
            e.charging = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        }
        PowerManager pm = c.getSystemService(PowerManager.class);
        e.thermal = pm.getCurrentThermalStatus();
        e.saver = pm.isPowerSaveMode();
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities n = cm.getNetworkCapabilities(cm.getActiveNetwork());
            e.mobile = n != null && n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            SignalStrength s = c.getSystemService(TelephonyManager.class).getSignalStrength();
            if (s != null) e.signal = s.getLevel();
        } catch (RuntimeException ignored) { }
        if (pm.isInteractive()) try {
            // Suwak jasności: 0-255 na większości telefonów, na części OnePlusów więcej.
            int v = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS);
            if (v <= 255) e.brightness = v * 100 / 255;
        } catch (Exception ignored) { }
        return e;
    }

    private static Report run(Context c, boolean auto) {
        Report r = new Report();
        r.env = env(c);
        if (Shell.ready()) {
            try (Shell sh = new Shell(c)) {
                measure(c, sh, r, 3000);
                r.causes = Diagnoser.diagnose(r.env, r.apps);
                if (auto && r.env.hot() && prefs(c).getBoolean("autofix", true)) autofix(c, sh, r);
                return r;
            } catch (Exception e) {
                r.note = "Nie udało się zmierzyć apek: " + e.getMessage();
            }
        }
        r.causes = Diagnoser.diagnose(r.env, r.apps);
        return r;
    }

    private static void measure(Context c, Shell sh, Report r, long ms) throws Exception {
        String top = "";
        Matcher m = TOP.matcher(sh.exec("dumpsys", "activity", "activities"));
        if (m.find()) top = m.group(1);
        r.apps = group(c, ProcSampler.decode(sh.sample(ms)), top);
        r.env.measured = true;
    }

    /** Łagodne zamknięcie (powiadomienia nadal przychodzą) i sprawdzenie, czy naprawdę pomogło. */
    private static void autofix(Context c, Shell sh, Report r) throws Exception {
        Map<String, Double> before = new HashMap<>();
        for (Diagnoser.Cause x : r.causes) {
            if (!x.auto || before.size() == 3) continue;
            before.put(x.pkg, load(r, x.pkg));
            sh.exec("am", "kill", x.pkg);
        }
        if (before.isEmpty()) return;
        Thread.sleep(6000);
        measure(c, sh, r, 3000);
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

    private static double load(Report r, String pkg) {
        for (Diagnoser.App a : r.apps) if (pkg.equals(a.pkg)) return a.cpu;
        return 0;
    }

    private static Report apply(Context c, Diagnoser.Fix f, String pkg) {
        Report r = new Report();
        r.env = env(c);
        boolean app = f == Diagnoser.Fix.STOP || f == Diagnoser.Fix.RESTART_APP;
        if (!Shell.ready()) {
            r.note = "Najpierw włącz pełny dostęp (Shizuku).";
        } else if (app && (pkg == null || !PKG.matcher(pkg).matches() || guards(c).contains(pkg))) {
            r.note = "Tej apki nie ruszam, bo jest potrzebna systemowi.";
        } else try (Shell sh = new Shell(c)) {
            if (f == Diagnoser.Fix.SAVER) {
                sh.exec("cmd", "power", "set-mode", "1");
                Thread.sleep(500);
                boolean on = c.getSystemService(PowerManager.class).isPowerSaveMode();
                if (on) prefs(c).edit().putBoolean("saver", true).apply();
                r.note = on ? "Tryb chłodzenia włączony. Wyłączę go, gdy bateria spadnie do 36,5°."
                            : "Telefon nie pozwolił włączyć oszczędzania. Podczas ładowania to normalne.";
            } else {
                sh.exec("am", "force-stop", pkg);
                if (f == Diagnoser.Fix.RESTART_APP) {
                    Thread.sleep(700);
                    Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
                    if (i != null && i.getComponent() != null)
                        sh.exec("am", "start", "-n", i.getComponent().flattenToString());
                    r.note = label(c, pkg) + ": uruchomiona na nowo.";
                } else {
                    r.note = label(c, pkg) + ": zatrzymana. Do ponownego otwarcia nie będzie wysyłać powiadomień.";
                }
            }
            log(c, r.note);
            Thread.sleep(2500);
            r.env = env(c);
            measure(c, sh, r, 2500);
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
            if (!PKG.matcher(pkg).matches() || (on && guards(app).contains(pkg))) return;
            try (Shell sh = new Shell(app)) {
                sh.exec("cmd", "appops", "set", pkg, "RUN_ANY_IN_BACKGROUND", on ? "ignore" : "allow");
                String now = sh.exec("cmd", "appops", "get", pkg, "RUN_ANY_IN_BACKGROUND");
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

    /** Wyłącza oszczędzanie, ale tylko jeśli włączyła je ta apka. */
    static void saverOffIfCool(Context c) {
        if (!prefs(c).getBoolean("saver", false) || temp(c) > Diagnoser.COOL || !Shell.ready()) return;
        prefs(c).edit().putBoolean("saver", false).apply();
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            try (Shell sh = new Shell(app)) {
                sh.exec("cmd", "power", "set-mode", "0");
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
            String base = p.name.split(":")[0], pkg = null;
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
                a.label = pkg != null ? label(c, pkg) : base.substring(base.lastIndexOf('/') + 1);
                a.foreground = key.equals(top);
                a.browser = web.contains(key);
                a.guarded = pkg == null || guard.contains(pkg) || systemOnly(pm, pkg);
                m.put(key, a);
            }
            a.cpu += p.cpu;
            a.adj = Math.min(a.adj, p.adj);
        }
        m.remove(c.getPackageName());
        List<Diagnoser.App> out = new ArrayList<>(m.values());
        out.sort((x, y) -> Double.compare(y.cpu, x.cpu));
        return out;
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

    /** Nietykalne: telefon, SMS, pulpit, klawiatura, budzik, ułatwienia dostępu, Shizuku, usługi Google. */
    static Set<String> guards(Context c) {
        Set<String> s = new HashSet<>();
        s.add(c.getPackageName());
        s.add("moe.shizuku.privileged.api");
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
