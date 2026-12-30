package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Health;
import pl.maciek.chlodnik.core.ProcSampler;
import pl.maciek.chlodnik.core.Threads;

/** Rentgen: gdy coś mocno pracuje, robi krótkie zdjęcie jego wątków. Dzięki temu wiadomo nie tylko kto, ale co dokładnie grzeje. */
final class Xray extends Unit {
    private static final int KEEP = 25, HOUR = 6;
    private static final long SAME = 20 * 60_000L, FRESH = 48 * 3600_000L;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    /** Nieudane próby: apka zdążyła ucichnąć albo zniknęła. Przez 5 minut nie pytamy o nią znowu. */
    private static final Map<String, Long> MISS = new HashMap<>();
    private static Runnable night;
    private static long nightT;

    Xray() { super("rentgen", "Rentgen", "", true, false); }

    // --- dla innych metod i ekranów ---

    /** Świeży pomiar, trwa około 2 sekund. Wątek roboczy. Pusta lista bez pełnego dostępu. Najmocniejsze pierwsze. */
    static List<Threads.T> now(Context c, String pkg) {
        Threads.Shot s = null;
        try { if (Link.ready) s = measure(c, pkg, 1500); } catch (Exception ignored) { }
        return s == null ? new ArrayList<>() : s.list;
    }

    /** Jedno krótkie zdanie z najmocniejszego zdjęcia z 48 godzin albo pusty napis. Czyta tylko z pamięci apki. */
    static String say(Context c, String pkg) {
        Threads.Shot best = null;
        for (Threads.Shot s : recent(c)) if (s.app.equals(pkg) && (best == null || s.cpu > best.cpu)) best = s;
        return best == null ? "" : Threads.say(best);
    }

    /** Czy apka zużywa procesor na przygotowywanie własnego kodu, więc pomoże jej wcześniejsza kompilacja. */
    static boolean jit(Context c, String pkg) {
        for (Threads.Shot s : recent(c)) if (s.app.equals(pkg) && Threads.kinds(s.list).getOrDefault(Threads.Kind.JIT, 0.0) >= 15) return true;
        return false;
    }

    // --- strażnik ---

    @Override void look(Context c, boolean screen, long now) throws Exception {
        if (!Link.ready) return;
        List<Detective.Row> rows = BlackBox.recent();
        Detective.Row r = rows.isEmpty() ? null : rows.get(rows.size() - 1);
        if (r == null || Math.abs(System.currentTimeMillis() - r.t) > 3 * 60_000L) return;
        pick(c, r.cpu, r.app, screen && r.screen, screen);
    }

    /** Wybiera najmocniejszy proces, który zasługuje na zdjęcie i nie miał go przed chwilą. */
    private static synchronized void pick(Context c, Map<String, Double> cpu, String front, boolean lit, boolean screen) throws Exception {
        List<Map.Entry<String, Double>> l = new ArrayList<>(cpu.entrySet());
        l.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        for (Map.Entry<String, Double> x : l) {
            String app = x.getKey();
            double v = x.getValue();
            if (app.equals(c.getPackageName()) || app.startsWith("chlodnik")) continue;
            boolean sys = app.equals("system_server") || app.equals("surfaceflinger");
            if (!(v >= 80 || v >= 40 && (!lit || !app.equals(front)) || sys && v >= 25)) continue;
            Long miss = MISS.get(app);
            if (miss != null && SystemClock.elapsedRealtime() - miss < 5 * 60_000L) continue;
            if (!allowed(c, app, state(app, front, screen, 1001))) continue;
            shoot(c, app, front, screen);
            return; // jedno zdjęcie na przebieg
        }
    }

    private static boolean allowed(Context c, String app, String state) {
        long now = System.currentTimeMillis();
        int n = 0;
        for (Threads.Shot s : load(c)) {
            long ago = now - s.t;
            if (ago < 0) continue; // przestawiony zegar
            // Sam proces nie wie, czy jest widoczny w okienku, więc „na ekranie" i „niewidoczna" rozstrzyga dopiero zdjęcie.
            if (ago < SAME && s.app.equals(app) && s.state.equals(Threads.OFF) == state.equals(Threads.OFF)
                    && (s.state.equals(state) || state.equals(Threads.HIDDEN) && s.adj > 0 && s.adj < 200)) return false;
            if (ago < 3600_000L) n++;
        }
        return n < HOUR;
    }

    private static String state(String app, String front, boolean screen, int adj) {
        if (!screen) return Threads.OFF;
        // Poniżej 200 apka jest widoczna, np. jako małe okienko, choć na wierzchu jest inna.
        return !app.contains(".") ? Threads.SYS : app.equals(front) || adj >= 0 && adj < 200 ? Threads.FRONT : Threads.HIDDEN;
    }

    private static Threads.Shot measure(Context c, String app, int ms) throws Exception {
        List<Threads.Shot> l = Threads.decode(call(c, 12_000, "watki", app, "" + ms));
        return l.isEmpty() ? null : l.get(0);
    }

    private static void shoot(Context c, String app, String front, boolean screen) throws Exception {
        Threads.Shot s;
        try {
            s = measure(c, app, 2000);
        } catch (Exception e) {
            MISS.put(app, SystemClock.elapsedRealtime());
            throw e;
        }
        if (s == null || s.count == 0 || s.cpu < 20) { MISS.put(app, SystemClock.elapsedRealtime()); return; }
        s.t = System.currentTimeMillis();
        s.state = state(app, front, screen, s.adj);
        s.temp = Engine.temp(c);
        s.skin = BlackBox.skin();
        List<Threads.Shot> all = load(c);
        all.add(s);
        save(c, all.subList(Math.max(0, all.size() - KEEP), all.size()));
    }

    // --- 90 sekund po zgaszeniu ekranu ---

    @Override void screen(Context c, boolean on) {
        synchronized (Xray.class) {
            if (night != null) UI.removeCallbacks(night);
            night = null;
            if (on || !Link.ready) return;
            long off = SystemClock.elapsedRealtime();
            night = () -> {
                // Jeśli zegar stał, telefon w tym czasie spał, a śpiący telefon nie grzeje.
                if (SystemClock.elapsedRealtime() - off < 150_000) Link.WORK.execute(() -> {
                    try { dark(c); } catch (Exception e) { android.util.Log.w("Chlodnik", "rentgen: " + e); }
                });
            };
            UI.postDelayed(night, 90_000);
        }
    }

    private static void dark(Context c) throws Exception {
        long now = SystemClock.elapsedRealtime();
        if (c.getSystemService(PowerManager.class).isInteractive() || !Link.ready || nightT > 0 && now - nightT < 10 * 60_000L) return;
        nightT = now;
        Map<String, Double> cpu = new HashMap<>();
        for (ProcSampler.Proc p : ProcSampler.decode(call(c, 8000, "sample", "1500"))) cpu.merge(BlackBox.owner(c, p.uid, p.name), p.cpu, Double::sum);
        pick(c, cpu, "", false, false);
    }

    @Override void act(Context c, String action, Intent i) throws Exception {
        if ("noc".equals(action)) { nightT = 0; dark(c); } // test: bez czekania 90 sekund
    }

    // --- zapis i raport ---

    private static File file(Context c) { return new File(c.getFilesDir(), "rentgen.txt"); }

    private static synchronized List<Threads.Shot> load(Context c) {
        try { return Threads.decode(new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8)); } catch (Exception e) { return new ArrayList<>(); }
    }

    private static synchronized void save(Context c, List<Threads.Shot> l) throws Exception {
        StringBuilder b = new StringBuilder();
        for (Threads.Shot s : l) b.append(Threads.encode(s));
        File t = new File(c.getFilesDir(), "rentgen.tmp");
        Files.write(t.toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(t.toPath(), file(c).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static List<Threads.Shot> recent(Context c) {
        List<Threads.Shot> l = load(c);
        l.removeIf(s -> System.currentTimeMillis() - s.t > FRESH);
        return l;
    }

    /** Najmocniejsze zdjęcie każdej apki w każdym stanie. */
    private static List<Threads.Shot> best(Context c) {
        Map<String, Threads.Shot> m = new HashMap<>();
        for (Threads.Shot s : recent(c)) m.merge(s.app + "|" + s.state, s, (a, b) -> b.cpu >= a.cpu ? b : a);
        List<Threads.Shot> l = new ArrayList<>(m.values());
        l.sort((a, b) -> Double.compare(b.cpu, a.cpu));
        return l;
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        for (Threads.Shot s : best(c)) if (l.size() < 7) l.add(Threads.line(s, Health.date(s.t, ZoneId.systemDefault()), 400));
        return l;
    }

    @Override List<String[]> data(Context c) {
        List<String[]> l = new ArrayList<>();
        List<Threads.Shot> all = recent(c), top = best(c);
        if (all.isEmpty()) return l;
        double cost = 0;
        for (Threads.Shot s : all) if (s.cost > cost) cost = s.cost;
        l.add(new String[]{"rentgen_ile", "" + all.size()});
        l.add(new String[]{"rentgen_koszt_ms", Health.raw(cost)});
        Threads.Shot s = top.get(0);
        l.add(new String[]{"rentgen_top", s.app + "/" + s.state + "/" + Math.round(s.cpu) + "/" + Threads.cause(s)});
        return l;
    }
}
