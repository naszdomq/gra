package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Karty przeglądarki: gniazda, port debugowania i czas od ostatniego dotknięcia. Same odczyty. */
public final class TabsCmd {
    private TabsCmd() { }

    static String run(String[] c) throws Exception {
        switch (c[1]) {
            case "gniazda": return String.join("\n", sockets(Daemon.read("/proc/net/unix")));
            case "porty": return String.join("\n", ports(Daemon.read("/proc/net/tcp6") + "\n" + Daemon.read("/proc/net/tcp")));
            case "debugowanie": return Daemon.exec("settings", "get", "global", "adb_wifi_enabled").trim(); // Android 17 pokazuje apce zero
            case "dotyk": return "" + touched(Daemon.exec("sh", "-c", "dumpsys power | grep -i lastUserActivityTime="));
            default: throw new Exception("niedozwolone");
        }
    }

    private static final Pattern SOCKET = Pattern.compile("(?m) @([\\w.-]{0,80}_devtools_remote(?:_\\d+)?)$");

    public static List<String> sockets(String unix) {
        List<String> l = new ArrayList<>();
        Matcher m = SOCKET.matcher(unix);
        while (m.find()) if (!l.contains(m.group(1))) l.add(m.group(1));
        return l;
    }

    /** Porty, na których słucha system albo powłoka, poza samym telefonem (127.0.0.1). */
    public static List<String> ports(String tcp) {
        List<String> l = new ArrayList<>();
        for (String x : tcp.split("\n")) {
            String[] f = x.trim().split("\\s+");
            if (f.length < 8 || !f[3].equals("0A") || !f[7].matches("0|2000") || !f[1].matches("0+:[0-9A-F]{4}")) continue;
            String p = "" + Integer.parseInt(f[1].substring(f[1].indexOf(':') + 1), 16);
            if (!l.contains(p)) l.add(p);
        }
        return l;
    }

    /** Milisekundy od ostatniego dotknięcia ekranu, -1 = nieznane. */
    public static long touched(String power) {
        Matcher m = Pattern.compile("lastUserActivityTime=\\d+ \\((\\d+) ms ago\\)").matcher(power);
        long best = -1;
        while (m.find()) { long v = Long.parseLong(m.group(1)); if (best < 0 || v < best) best = v; }
        return best;
    }
}
