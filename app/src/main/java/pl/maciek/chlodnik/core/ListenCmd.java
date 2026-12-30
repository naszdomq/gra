package pl.maciek.chlodnik.core;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Oszczędne słuchanie przy zgaszonym ekranie. */
final class ListenCmd {
    private static final String HEAT = "sluchanie_cieplo", SAVER = "sluchanie_oszczedzanie";
    private ListenCmd() { }

    static String run(String[] c) throws Exception {
        switch (c[1]) {
            case "stan": return shot(Daemon.pkg(c[2]), Integer.parseInt(c[3]) % 100000);
            case "cieplo": {
                if (!c[2].equals("1")) { Daemon.fulfil(HEAT); return ""; }
                if (real(Daemon.exec("dumpsys", "thermalservice")) >= 3) return "gorący"; // apki i tak już zwalniają
                Daemon.promise(HEAT, "cmd thermalservice reset || true");
                Daemon.exec("cmd", "thermalservice", "override-status", "3");
                if (Daemon.exec("dumpsys", "thermalservice").contains("IsStatusOverride: true")) return "ok";
                Daemon.fulfil(HEAT);
                return "odmowa";
            }
            case "pamiec": {
                String out = "odmowa";
                for (int pid : pids(Daemon.pkg(c[2]), Integer.parseInt(c[3]) % 100000)) if (Daemon.exec("am", "send-trim-memory", "" + pid, "RUNNING_CRITICAL").trim().isEmpty()) out = "ok";
                return out;
            }
            case "oszczedzanie": {
                if (!c[2].equals("1")) { Daemon.fulfil(SAVER); return ""; }
                if (!Daemon.exec("settings", "get", "global", "low_power").trim().matches("0|null")) return "włączone"; // to wybór użytkownika
                Daemon.promise(SAVER, "cmd power set-mode 0 || true");
                Daemon.exec("cmd", "power", "set-mode", "1");
                // Bez tego oszczędzanie wróciłoby samo po odłączeniu kabla albo po restarcie telefonu.
                Daemon.exec("settings", "put", "global", "low_power_sticky", "0");
                if (Daemon.exec("settings", "get", "global", "low_power").trim().equals("1")) return "ok";
                Daemon.fulfil(SAVER);
                return "odmowa";
            }
            // Przycisk play tylko wtedy, gdy trafi do tej apki. Inaczej mogłaby ruszyć zupełnie inna muzyka.
            case "przycisk": return Cure.answers(Daemon.exec("dumpsys", "media_session"), Daemon.pkg(c[2])) ? "tak" : "nie";
            case "graj": {
                if (!Cure.answers(Daemon.exec("dumpsys", "media_session"), Daemon.pkg(c[2]))) return "nie ta apka";
                Daemon.exec("cmd", "media_session", "dispatch", "play");
                return "ok";
            }
            case "pauza": { // czy od tylu sekund ktoś wcisnął pauzę, np. na słuchawkach
                double since = System.currentTimeMillis() / 1000.0 - Integer.parseInt(c[2]);
                return Cure.paused(Daemon.exec("logcat", "-d", "-v", "epoch", "-T", String.format(Locale.ROOT, "%.3f", since), "-s", "MediaSessionService:D"), since) ? "tak" : "nie";
            }
            case "pilnuj": guard(Integer.parseInt(c[2])); return "";
            default: throw new Exception("niedozwolone");
        }
    }

    // --- pomiar ---

    private static List<Integer> pids(String pkg, int uid) {
        List<Integer> l = new ArrayList<>();
        String[] names = new File("/proc").list();
        if (names != null) for (String n : names) if (Character.isDigit(n.charAt(0))) try {
            // Karty przeglądarki mają osobne numery użytkownika, ale nazwę swojej apki.
            boolean own = (Integer) Files.getAttribute(new File("/proc/" + n).toPath(), "unix:uid") % 100000 == uid;
            if (own || Daemon.read("/proc/" + n + "/cmdline").split("[\0:]")[0].equals(pkg)) l.add(Integer.parseInt(n));
        } catch (Exception ignored) { } // proces właśnie zniknął
        return l;
    }

    private static String shot(String pkg, int uid) throws Exception {
        StringBuilder s = new StringBuilder();
        String[] cpu = Daemon.read("/proc/stat").split("\n")[0].trim().split("\\s+");
        long busy = 0;
        for (int i = 1; i < 8 && i < cpu.length; i++) if (i != 4 && i != 5) busy += Long.parseLong(cpu[i]);
        s.append("t ").append(System.nanoTime() / 1_000_000).append(' ').append(busy).append('\n');
        for (int pid : pids(pkg, uid)) {
            long[] p = ProcSampler.parseStat(Daemon.read("/proc/" + pid + "/stat"));
            if (p == null) continue;
            s.append("p ").append(pid).append('.').append(p[1]).append(' ').append(p[0]).append('\n');
            String[] tids = p[0] < 50 ? null : new File("/proc/" + pid + "/task").list();
            if (tids != null) for (String t : tids) {
                String x = Daemon.read("/proc/" + pid + "/task/" + t + "/stat");
                String[] f = x.substring(x.lastIndexOf(')') + 1).trim().split("\\s+");
                if (f.length > 36) s.append("w ").append(pid).append('.').append(t).append(' ').append(Long.parseLong(f[11]) + Long.parseLong(f[12])).append(' ').append(f[36]).append('\n');
            }
        }
        File[] pol = new File("/sys/devices/system/cpu/cpufreq").listFiles((d, n) -> n.startsWith("policy"));
        if (pol != null) for (File p : pol) {
            double sum = 0, time = 0;
            for (String l : Daemon.read(p + "/stats/time_in_state").split("\n")) if (l.matches("\\d+ \\d+")) {
                String[] f = l.split(" ");
                sum += Double.parseDouble(f[0]) * Double.parseDouble(f[1]);
                time += Double.parseDouble(f[1]);
            }
            String cpus = Daemon.read(p + "/related_cpus").trim().replaceAll("\\s+", ","), cur = Daemon.read(p + "/scaling_cur_freq");
            if (cpus.matches("[\\d,]+")) s.append("f ").append(cpus).append(' ').append((long) sum).append(' ').append((long) time).append(' ').append(cur.matches("\\d+") ? cur : "0").append('\n');
        }
        s.append('a');
        for (int u : Silent.uids(Daemon.exec("sh", "-c", "dumpsys power | grep \"'Audio\""))) s.append(' ').append(u % 100000);
        s.append('\n');
        String own = "";
        String who = null;
        for (String l : Daemon.exec("sh", "-c", "dumpsys media_session | grep -oE 'package=[A-Za-z0-9_.]+|PlaybackState .state=[A-Z_]*[(]?[0-9]+'").split("\n")) {
            if (l.startsWith("package=")) who = l.substring(8);
            else if (pkg.equals(who) && !own.equals("3")) own = l.replaceAll(".*\\D", "");
        }
        if (!own.isEmpty()) s.append("s ").append(own).append('\n');
        if (Daemon.promised(HEAT)) s.append("h ").append(real(Daemon.exec("dumpsys", "thermalservice"))).append('\n');
        return s.toString();
    }

    /** Stan z samych czujników: nasza podmieniona wartość go nie zmienia. */
    static int real(String dump) {
        int max = -1;
        Matcher m = Pattern.compile("mStatus=(\\d)").matcher(dump);
        while (m.find()) max = Math.max(max, Integer.parseInt(m.group(1)));
        return max;
    }

    // --- druga para oczu ---

    private static volatile int app;
    private static Thread eye;

    /** Zapalił się ekran albo apka zginęła: moduł cofa w sekundę sam, nie czekając na nią. Działa tylko, gdy jest co cofać. */
    private static synchronized void guard(int pid) {
        boolean screen = !state().equals("2"); // gdy telefon podaje stan ekranu źle, wierzymy tylko apce
        app = pid;
        if (eye != null && eye.isAlive()) return;
        eye = new Thread(() -> {
            for (int empty = 0; empty < 600; ) try {
                Thread.sleep(1000);
                if (!Daemon.promised(HEAT) && !Daemon.promised(SAVER)) { empty++; continue; }
                empty = 0;
                boolean dead = !Daemon.read("/proc/" + app + "/cmdline").startsWith("pl.maciek.chlodnik");
                if (dead || screen && state().equals("2")) { Daemon.fulfil(HEAT); Daemon.fulfil(SAVER); }
            } catch (Exception ignored) { }
        });
        eye.start();
    }

    /** 1 zgaszony, 2 świeci, 3 i 4 zegar na zgaszonym ekranie, "" nieznany. */
    private static String state() {
        try {
            return String.valueOf(Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "debug.tracing.screen_state"));
        } catch (Exception | LinkageError e) {
            return "";
        }
    }
}
