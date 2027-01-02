package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.DexState;

/** Po aktualizacji systemu albo apki przygotowuje kod tych apek, które najmocniej obciążają procesor. */
final class Dex extends Unit {
    private static final int MAX = 12;
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static long offSince;

    Dex() { super("kompilacja", "Porządek po aktualizacji", "Po aktualizacji przygotowuję apki przy zgaszonym ekranie, a nie wtedy, gdy ich używasz.", true, true); }

    private static SharedPreferences s(Context c) { return c.getSharedPreferences("dex", Context.MODE_PRIVATE); }

    // Przełącznik zostaje tam, gdzie był w starszych wersjach.
    private static SharedPreferences old(Context c) { return c.getSharedPreferences("zapobieganie", Context.MODE_PRIVATE); }

    static boolean waiting(Context c) { return !old(c).getBoolean("komp_off", false) && s(c).getInt("czeka", 1) > 0; }

    @Override boolean on(Context c) { return Engine.prefs(c).getBoolean("watch", false) && !old(c).getBoolean("komp_off", false); }

    @Override boolean apply(Context c) { return old(c).edit().remove("komp_off").commit(); }

    /** Przygotowanym kodem i tak zarządza Android, więc nie ma czego cofać. */
    @Override boolean undo(Context c) { return old(c).edit().putBoolean("komp_off", true).commit(); }

    @Override void state(Context c, Prevent.Rule r, boolean ready) {
        r.state = old(c).getBoolean("komp_off", false) ? Prevent.State.OFF : Prevent.State.ON;
        if (r.state == Prevent.State.OFF) return;
        int all = s(c).getInt("razem", -1), wait = s(c).getInt("czeka", 0), no = s(c).getInt("odmowy", 0);
        r.detail = all < 0 || wait > 0 && all == wait ? "Czeka na zgaszony ekran i chłodną baterię." : "Gotowe: " + (all - wait - no) + " z " + all + "." + (wait > 0 ? " Reszta przy zgaszonym ekranie." : "");
        if (!ready) r.detail += " Potrzebny jest pełny dostęp.";
    }

    @Override void look(Context c, boolean screen, long now) {
        if (screen) { offSince = 0; return; }
        if (offSince == 0) offSince = now;
        if (now - offSince < 120_000 || !calm(c) || !due(c)) return;
        Link.POOL.execute(() -> work(c));
    }

    /** Raz na dobę tani przegląd; od razu po nowej wersji systemu i gdy coś zostało. */
    private static boolean due(Context c) {
        long t = s(c).getLong("przeglad", 0), age = System.currentTimeMillis() - t;
        return age < 0 || age > 24 * 3600_000L || !Build.VERSION.INCREMENTAL.equals(s(c).getString("system", "")) || s(c).getInt("czeka", 0) > 0 && age > 10 * 60_000L;
    }

    private static boolean calm(Context c) {
        return !c.getSystemService(PowerManager.class).isInteractive() && !RecordService.running && !Cool.active(c) && Engine.temp(c) < 33
                && !c.getSystemService(AudioManager.class).isMusicActive()
                && c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) > 40;
    }

    /** Każda apka osobno, więc przerwane dokończy się przy następnym zgaszeniu ekranu. */
    private static void work(Context c) {
        if (!BUSY.compareAndSet(false, true)) return;
        try {
            if (!Link.ping(c)) return;
            List<String> apps = heavy(c);
            if (apps.isEmpty()) return;
            Map<String, String> was = status(c, apps);
            List<String> todo = new ArrayList<>();
            int no = 0;
            for (String p : apps) if (DexState.raw(was.get(p))) {
                if (mark(c, p).equals(s(c).getString("proba_" + p, ""))) no++; // telefon odmówił tej samej wersji
                else todo.add(p);
            }
            s(c).edit().putLong("przeglad", System.currentTimeMillis()).putString("system", Build.VERSION.INCREMENTAL)
                    .putInt("razem", apps.size()).putInt("czeka", todo.size()).putInt("odmowy", no).commit();
            int done = 0;
            while (!todo.isEmpty() && calm(c)) {
                String p = todo.remove(0), now = null;
                // Zapisane przed próbą: apka, na której coś się wiesza, nie zablokuje reszty.
                s(c).edit().putString("proba_" + p, mark(c, p)).commit();
                for (String filter : new String[]{"speed-profile", "speed"}) { // bez profilu pierwszy sposób nic nie daje
                    if (filter.equals("speed") && c.getFilesDir().getUsableSpace() < 3_000_000_000L) break;
                    try {
                        Link.call(c, 300_000, "dex", "przygotuj", p, filter);
                        now = status(c, List.of(p)).get(p);
                    } catch (Exception e) {
                        if (!Link.ping(c)) { // zniknął moduł, apka nie zawiniła
                            s(c).edit().remove("proba_" + p).commit();
                            return;
                        }
                        break;
                    }
                    if (!DexState.raw(now)) break;
                    if (!calm(c)) { // ekran się zapalił: drugi sposób następnym razem
                        s(c).edit().remove("proba_" + p).commit();
                        return;
                    }
                }
                if (now != null && !DexState.raw(now)) done++; else no++;
                s(c).edit().putString("zmiana_" + p, was.get(p) + " → " + (now == null ? "brak odpowiedzi" : now)).putLong("kiedy_" + p, System.currentTimeMillis()).putInt("czeka", todo.size()).putInt("odmowy", no).commit();
            }
            if (done > 0) Engine.log(c, "Przygotowałem po aktualizacji apki: " + done);
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "przygotowanie apek", e);
        } finally {
            BUSY.set(false);
        }
    }

    private static Map<String, String> status(Context c, List<String> apps) throws Exception {
        List<String> a = new ArrayList<>(List.of("dex", "stan"));
        a.addAll(apps);
        Map<String, String> m = new HashMap<>();
        for (String l : call(c, 30_000, a.toArray(new String[0])).split("\n")) if (l.indexOf(' ') > 0) m.put(l.split(" ")[0], l.split(" ")[1]);
        return m;
    }

    private static String mark(Context c, String pkg) {
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(pkg, 0);
            return i.lastUpdateTime + "@" + Build.VERSION.INCREMENTAL;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** Najcięższe z tygodnia według czarnej skrzynki, potem przeglądarka i ulubione. Bez gier: ich praca idzie poza tym kodem. */
    private static List<String> heavy(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, Double> sum = new HashMap<>();
        for (Detective.Row r : BlackBox.rows(c)) r.cpu.forEach((k, v) -> sum.merge(k, v, Double::sum));
        List<String> all = new ArrayList<>(sum.keySet());
        all.sort((a, b) -> Double.compare(sum.get(b), sum.get(a)));
        ResolveInfo web = pm.resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY);
        if (web != null) all.add(web.activityInfo.packageName);
        all.addAll(Tweaks.favourites(c));
        Set<String> seen = new HashSet<>(Set.of("android", "com.android.systemui", c.getPackageName()));
        List<String> l = new ArrayList<>();
        for (String x : all) try {
            ApplicationInfo i = pm.getApplicationInfo(x, 0);
            if (l.size() < MAX && seen.add(x) && i.category != ApplicationInfo.CATEGORY_GAME && (i.flags & ApplicationInfo.FLAG_HAS_CODE) != 0) l.add(x);
        } catch (PackageManager.NameNotFoundException ignored) { }
        return l;
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        int all = s(c).getInt("razem", -1);
        if (all < 0) return l;
        l.add("sprawdzone apki: " + all + ", czeka: " + s(c).getInt("czeka", 0) + ", telefon odmówił: " + s(c).getInt("odmowy", 0));
        List<String> ch = new ArrayList<>();
        s(c).getAll().forEach((k, v) -> { if (k.startsWith("zmiana_")) ch.add(k.substring(7) + " " + v); });
        if (!ch.isEmpty()) l.add("przed → po: " + String.join("; ", ch));
        List<Detective.Row> rows = BlackBox.rows(c);
        s(c).getAll().forEach((k, v) -> {
            if (!k.startsWith("kiedy_")) return;
            String p = k.substring(6);
            double[] sum = new double[2]; int[] n = new int[2];
            for (Detective.Row r : rows) if (r.screen && p.equals(r.app) && r.cpu.containsKey(p)) { int i = r.t < (Long) v ? 0 : 1; sum[i] += r.cpu.get(p); n[i]++; }
            if (n[0] >= 15 && n[1] >= 15) l.add(String.format(new java.util.Locale("pl"), "%s na ekranie: %.0f%% → %.0f%% rdzenia (%d i %d min)", p, sum[0] / n[0], sum[1] / n[1], n[0], n[1]));
        });
        return l;
    }

    @Override List<String[]> data(Context c) {
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{"kompilacja_czeka", "" + s(c).getInt("czeka", -1)});
        return l;
    }
}
