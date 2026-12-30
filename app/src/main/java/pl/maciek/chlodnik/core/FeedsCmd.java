package pl.maciek.chlodnik.core;

import java.io.File;
import java.util.*;

/** Łagodne zatrzymanie apki w tle i odczyty, które mówią, czy ona coś dla kogoś robi. */
final class FeedsCmd {
    private FeedsCmd() { }

    static String run(String[] c) throws Exception {
        switch (c[1]) {
            case "stan": { // wszystko o jednej apce, trwa ok. 3,5 s
                String p = Daemon.pkg(c[2]), net = "dumpsys netstats | grep -E '^ +[0-9]+ [0-9]+ [0-9]+ [0-9]+ [0-9]+$'";
                String net0 = Daemon.exec("sh", "-c", net), work = work(3000, p);
                String s = Daemon.exec("sh", "-c", "echo '#am'; dumpsys activity processes " + p + " | grep -E 'lastInvisibleTime=|hasOverlayUi=|^ +Proc ?#.*[(].*[)]$|<=Proc'; echo '#uslugi'; dumpsys activity services " + p
                        + " | grep -oE 'isForeground=true.* types=0x[0-9A-Fa-f]+'; echo '#gra'; dumpsys audio | grep -E 'AudioPlaybackConfiguration.* state:started' | sed 's/ attr:.* mutedState:/ mutedState:/'; echo '#tor'; dumpsys power | grep \"'Audio\""
                        + "; echo '#start'; dumpsys activity start-info " + p + " | grep -m1 -oE ' reason=[A-Z_ ]+ ' | sed 's/ reason=//'");
                Set<String> play = Silent.playing(Daemon.exec("sh", "-c", "dumpsys media_session | grep -oE 'package=[A-Za-z0-9_.]+|PlaybackState .state=[A-Z_]*[(]?[0-9]+'"));
                return work + s + "\n#sesje\n" + String.join("\n", play) + "\n#siec0\n" + net0 + "\n#siec1\n" + Daemon.exec("sh", "-c", net)
                        + "\n#przod\n" + Leave.opener(Daemon.exec("dumpsys", "activity", "activities"));
            }
            case "praca": return work(Math.min(5000, Long.parseLong(c[2])), Daemon.pkg(c[3]));
            case "stop": { // „mimo" = tak chce użytkownik albo ekran jest zgaszony; bez tego apki, która właśnie wróciła, nie ruszamy
                String p = Daemon.pkg(c[2]);
                boolean force = c.length > 3 && c[3].equals("mimo");
                Set<Integer> users = new TreeSet<>();
                for (int pid : pids(p)) {
                    int adj = adj(pid);
                    if (!force && adj < Leave.VISIBLE) return "wróciła " + adj;
                    users.add(uid(pid) / 100000);
                }
                StringBuilder s = new StringBuilder("ok");
                for (int u : users) s.append(' ').append(Daemon.exec("am", "stop-app", "--user", "" + u, p).trim());
                return s.toString().trim();
            }
            case "zimne": { // procesy odłożone do pamięci: nazwa, pid ze startem, liczba setnych sekundy pracy
                StringBuilder s = new StringBuilder();
                for (int pid : pids(null)) {
                    if (adj(pid) < Frost.CACHED) continue;
                    long[] t = ProcSampler.parseStat(Daemon.read("/proc/" + pid + "/stat"));
                    if (t != null && uid(pid) % 100000 >= 10000) s.append(name(pid)).append('\t').append(pid).append('.').append(t[1]).append('\t').append(t[0]).append('\n');
                }
                return s.toString();
            }
            default: throw new Exception("niedozwolone");
        }
    }

    private static String name(int pid) { return Daemon.read("/proc/" + pid + "/cmdline").split("\0")[0].trim(); }

    private static int adj(int pid) {
        try { return Integer.parseInt(Daemon.read("/proc/" + pid + "/oom_score_adj")); } catch (NumberFormatException e) { return 1001; }
    }

    private static int uid(int pid) {
        for (String l : Daemon.read("/proc/" + pid + "/status").split("\n")) if (l.startsWith("Uid:")) return Integer.parseInt(l.substring(4).trim().split("\\s+")[0]);
        return 0;
    }

    /** Procesy jednej apki, a dla null wszystkie. */
    private static List<Integer> pids(String pkg) {
        List<Integer> l = new ArrayList<>();
        String[] all = new File("/proc").list();
        if (all != null) for (String n : all) if (n.matches("\\d+")) {
            int pid = Integer.parseInt(n);
            if (pkg == null || name(pid).split(":")[0].equals(pkg)) l.add(pid);
        }
        return l;
    }

    private static String work(long ms, String pkg) throws Exception {
        Map<Integer, long[]> a = new LinkedHashMap<>();
        for (int pid : pids(pkg)) a.put(pid, ProcSampler.parseStat(Daemon.read("/proc/" + pid + "/stat")));
        if (a.isEmpty()) return "";
        long t0 = System.nanoTime();
        Thread.sleep(ms);
        double sec = (System.nanoTime() - t0) / 1e9;
        StringBuilder s = new StringBuilder();
        for (Map.Entry<Integer, long[]> x : a.entrySet()) {
            long[] b = ProcSampler.parseStat(Daemon.read("/proc/" + x.getKey() + "/stat"));
            if (b == null || x.getValue() == null || b[1] != x.getValue()[1]) continue;
            s.append(x.getKey()).append('\t').append(uid(x.getKey())).append('\t').append(adj(x.getKey())).append('\t')
             .append(String.format(Locale.ROOT, "%.1f", (b[0] - x.getValue()[0]) / sec)).append('\t').append(name(x.getKey())).append('\n');
        }
        return s.toString();
    }
}
