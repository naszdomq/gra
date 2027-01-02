package pl.maciek.chlodnik;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.TrafficStats;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Dumps;
import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Health;
import pl.maciek.chlodnik.core.Outlook;

/**
 * Czarna skrzynka: mały wpis przy zmianie stanu baterii, najwyżej raz na minutę. Sama nie budzi telefonu.
 * Zapis zostaje w telefonie, nigdzie nie jest wysyłany.
 */
final class BlackBox {
    private static final long KEEP = 7 * 24 * 3600_000L;
    private static long lastT, lastBytes, ticksT;
    private static Map<String, long[]> ticks = new HashMap<>();
    private static final List<Detective.Row> RECENT = new ArrayList<>();

    /** Ostatnie wpisy z tego uruchomienia, od najstarszego. Tylko wątek Link.WORK. */
    /** Świeża temperatura obudowy albo NaN. */
    static double skin() {
        List<Detective.Row> l = recent();
        Detective.Row r = l.isEmpty() ? null : l.get(l.size() - 1);
        return r == null || System.currentTimeMillis() - r.t > 3 * 60_000L ? Double.NaN : r.skin;
    }

    static synchronized List<Detective.Row> recent() { return new ArrayList<>(RECENT); }

    private static File file(Context c) { return new File(c.getFilesDir(), "zapis.csv"); }

    /** Wołać z wątku roboczego. Zwraca true, gdy za 10 minut byłoby 40° albo Android zapowiada zwalnianie. */
    static boolean record(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastT < 55_000 && now >= lastT) return false;
        Diagnoser.Env e = Engine.env(c);
        Detective.Row r = new Detective.Row();
        r.t = now;
        r.temp = e.temp;
        r.watts = e.watts;
        r.screen = c.getSystemService(PowerManager.class).isInteractive();
        r.charging = e.charging;
        r.wireless = e.wireless;
        r.mobile = e.mobile;
        r.signal = e.signal;
        r.bright = e.brightness;
        r.level = c.getSystemService(android.os.BatteryManager.class).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (r.level < 0 || r.level > 100) r.level = -1;
        r.net = net(c, r);
        long bytes = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes();
        if (lastT > 0 && bytes >= lastBytes && now > lastT) r.mbMin = (bytes - lastBytes) / 1048576.0 / ((now - lastT) / 60_000.0);
        String fg = r.screen ? Usage.foreground(c) : null;
        r.app = fg == null || fg.equals(c.getPackageName()) ? "" : fg;
        lastBytes = bytes;
        lastT = now;
        if (Link.ready) cpu(c, r);
        if (Link.ready) try { r.skin = Dumps.heat(Link.call(c, 8000, "dump", "thermalservice"), 3); } catch (Exception ignored) { }
        try (FileOutputStream o = new FileOutputStream(file(c), true)) {
            o.write((r.line() + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
        if (file(c).length() > 1_500_000) trim(c);
        keep(r);
        return Outlook.act(r.temp, Outlook.slope(recent(), now), Engine.headroom(c, r.temp));
    }

    static synchronized void keep(Detective.Row r) {
        RECENT.add(r);
        while (RECENT.size() > 20) RECENT.remove(0);
    }

    private static long netT;
    private static String cell = "";

    /** O rodzaj sieci komórkowej pytamy tylko ciepły telefon i najwyżej co 5 minut, żeby nie dokładać mu pracy. */
    private static String net(Context c, Detective.Row r) {
        if (!r.mobile) return Link.onWifi(c) ? "Wi-Fi" : "";
        if (!Link.ready || r.temp < 37) return "";
        if (r.t - netT > 5 * 60_000L || r.t < netT) try {
            netT = r.t;
            cell = Health.radio(Link.call(c, 8000, "dump", "telephony.registry")).net;
        } catch (Exception e) {
            cell = "";
        }
        return cell;
    }

    /** Zużycie procesora od poprzedniego wpisu: bez czekania, z liczników systemu. */
    private static void cpu(Context c, Detective.Row r) {
        try {
            Map<String, long[]> now = new HashMap<>();
            Map<String, Double> sum = new HashMap<>();
            double sec = (r.t - ticksT) / 1000.0;
            for (String l : Link.call(c, 15_000, "ticks").split("\n")) {
                String[] p = l.split("\t", 4); // pid+start, uid, ticki, nazwa
                if (p.length < 4) continue;
                long t = Long.parseLong(p[2]);
                now.put(p[0], new long[]{t});
                long[] old = ticks.get(p[0]);
                long d = old != null ? t - old[0] : 0;
                if (d > 0 && sec > 20) sum.merge(owner(c, Integer.parseInt(p[1]), p[3]), d / sec, Double::sum);
            }
            boolean fresh = !ticks.isEmpty() && sec < 1800;
            ticks = now;
            ticksT = r.t;
            Feeds.load = fresh ? sum : new HashMap<>(); // pełna lista, bo wpis ma tylko sześć najcięższych
            if (fresh) sum.entrySet().stream().filter(x -> x.getValue() >= 5 && !x.getKey().equals(c.getPackageName()))
                    .sorted((a, b) -> Double.compare(b.getValue(), a.getValue())).limit(6).forEach(x -> r.cpu.put(x.getKey(), x.getValue()));
        } catch (Exception ex) {
            Link.ping(c);
        }
    }

    static String owner(Context c, int uid, String name) {
        if (name.startsWith("[")) return "jądro systemu";
        String base = name.split(":")[0];
        PackageManager pm = c.getPackageManager();
        try {
            pm.getApplicationInfo(base, 0);
            return base;
        } catch (PackageManager.NameNotFoundException ignored) { }
        String[] p = uid % 100000 >= 10000 ? Engine.packages(pm, uid) : null;
        return p != null && p.length == 1 ? p[0] : base.substring(base.lastIndexOf('/') + 1).replace('.', '-');
    }

    private static synchronized List<Detective.Row> read(Context c) {
        List<Detective.Row> l = new ArrayList<>();
        long from = System.currentTimeMillis() - KEEP;
        try (BufferedReader b = new BufferedReader(new InputStreamReader(new FileInputStream(file(c)), StandardCharsets.UTF_8))) {
            for (String s; (s = b.readLine()) != null; ) {
                Detective.Row r = Detective.Row.parse(s);
                if (r != null && r.t >= from && (l.isEmpty() || r.t >= l.get(l.size() - 1).t)) l.add(r);
            }
        } catch (Exception ignored) { }
        return l;
    }

    private static void trim(Context c) {
        List<Detective.Row> l = read(c);
        l = l.subList(Math.max(0, l.size() - 9000), l.size());
        StringBuilder s = new StringBuilder();
        for (Detective.Row r : l) s.append(r.line()).append('\n');
        File t = new File(c.getFilesDir(), "zapis.tmp");
        try (FileOutputStream o = new FileOutputStream(t)) {
            o.write(s.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return;
        }
        t.renameTo(file(c));
    }

    static List<Detective.Row> rows(Context c) { return read(c); }

    static Detective.Report report(Context c) {
        Detective.Report r = Detective.analyze(read(c), System.currentTimeMillis(), p -> Engine.label(c, p));
        for (Detective.Suspect s : r.suspects) if (s.pkg != null && (s.fix == Diagnoser.Fix.STOP) && Engine.protectedApp(c, s.pkg)) {
            s.fix = Diagnoser.Fix.NONE;
            s.advice = "Tej apki potrzebuje system. Sprawdź jej aktualizację i uruchom telefon ponownie.";
        }
        return r;
    }

    /** Prognoza z osobistego modelu cieplnego telefonu. */
    static void thermal(Context c, Consumer<pl.maciek.chlodnik.core.Thermal.Report> cb) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            Diagnoser.Env e = Engine.env(app);
            pl.maciek.chlodnik.core.Thermal.Report r = pl.maciek.chlodnik.core.Thermal.report(read(app), System.currentTimeMillis(), e.temp, e.watts, e.charging);
            new Handler(Looper.getMainLooper()).post(() -> cb.accept(r));
        }).start();
    }

    static void load(Context c, Consumer<Detective.Report> cb) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            Detective.Report r = report(app);
            new Handler(Looper.getMainLooper()).post(() -> cb.accept(r));
        }).start();
    }
}
