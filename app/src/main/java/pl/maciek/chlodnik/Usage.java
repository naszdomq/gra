package pl.maciek.chlodnik;

import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Process;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Dane z "Dostępu do użycia": bez Wi-Fi i bez pełnego dostępu. */
final class Usage {
    static boolean granted(Context c) {
        return c.getSystemService(AppOpsManager.class).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), c.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    private static String front;
    private static long asked;

    /** Czy umiem powiedzieć, co jest na ekranie: przez dostęp do użycia albo przez pełny dostęp. */
    static boolean able(Context c) { return Link.ready || granted(c); }

    private static final java.util.regex.Pattern TOP = java.util.regex.Pattern.compile(" u\\d+ ([\\w.]+)/");
    private static long shell;

    /** Apka na ekranie albo null. Wołać z wątku roboczego. */
    static synchronized String foreground(Context c) {
        if (!granted(c)) {
            if (!Link.ready) return null;
            long t = android.os.SystemClock.elapsedRealtime();
            if (shell == 0 || t - shell > 4000) try {
                java.util.regex.Matcher m = TOP.matcher(Link.call(c, 6000, "raport", "przod"));
                front = m.find() ? m.group(1) : null;
                shell = t;
            } catch (Exception e) {
                return null;
            }
            return front;
        }
        long now = System.currentTimeMillis();
        UsageEvents ev = c.getSystemService(UsageStatsManager.class).queryEvents(asked == 0 ? now - 3 * 3600_000L : asked - 2000, now);
        asked = now;
        UsageEvents.Event e = new UsageEvents.Event();
        while (ev != null && ev.getNextEvent(e))
            if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) front = e.getPackageName();
        return front;
    }

    /** Co działało w tle i wysyłało dane przez ostatnią dobę. Wołać z wątku roboczego. */
    static List<String> suspects(Context c) {
        List<String> out = new ArrayList<>();
        if (!granted(c)) return out;
        long now = System.currentTimeMillis(), from = now - 24 * 3600_000L;
        Map<String, Long> open = new HashMap<>(), sum = new HashMap<>();
        UsageEvents ev = c.getSystemService(UsageStatsManager.class).queryEvents(from, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (ev != null && ev.getNextEvent(e)) {
            String k = e.getPackageName() + "/" + e.getClassName();
            if (e.getEventType() == UsageEvents.Event.FOREGROUND_SERVICE_START) open.putIfAbsent(k, e.getTimeStamp());
            if (e.getEventType() == UsageEvents.Event.FOREGROUND_SERVICE_STOP) {
                Long s = open.remove(k);
                if (s != null) sum.merge(e.getPackageName(), e.getTimeStamp() - s, Math::max);
            }
        }
        for (Map.Entry<String, Long> x : open.entrySet()) sum.merge(x.getKey().split("/")[0], now - x.getValue(), Math::max);
        sum.remove(c.getPackageName());
        sum.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).limit(5).forEach(x -> {
            if (x.getValue() >= 20 * 60_000L) out.add(Engine.label(c, x.getKey()) + ": usługa w tle przez " + time(x.getValue()));
        });
        Map<Integer, Long> net = new HashMap<>();
        try {
            NetworkStats s = c.getSystemService(NetworkStatsManager.class).querySummary(ConnectivityManager.TYPE_MOBILE, null, from, now);
            NetworkStats.Bucket b = new NetworkStats.Bucket();
            while (s.hasNextBucket()) {
                s.getNextBucket(b);
                if (b.getState() != NetworkStats.Bucket.STATE_FOREGROUND) net.merge(b.getUid(), b.getRxBytes() + b.getTxBytes(), Long::sum);
            }
            s.close();
        } catch (Exception ignored) { }
        net.entrySet().stream().filter(x -> x.getKey() >= 10000).sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).limit(4).forEach(x -> {
            String[] p = Engine.packages(c.getPackageManager(), x.getKey());
            if (p != null && x.getValue() >= 20 << 20) out.add(Engine.label(c, p[0]) + ": " + (x.getValue() >> 20) + " MB przez LTE w tle");
        });
        return out;
    }

    private static String time(long ms) {
        long m = ms / 60_000;
        return m < 60 ? m + " min" : m / 60 + " godz. " + m % 60 + " min";
    }
}
