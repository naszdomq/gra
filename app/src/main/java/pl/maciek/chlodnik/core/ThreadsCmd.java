package pl.maciek.chlodnik.core;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * „watki nazwa ms": co dokładnie pracuje w tej apce albo procesie systemu. Dwa szybkie odczyty wszystkich wątków,
 * a potem krótkie zbliżenie na najmocniejsze: na których rdzeniach, z jakim taktowaniem i czy na coś czekają.
 */
final class ThreadsCmd {
    private ThreadsCmd() { }

    private static final int TOP = 14, ZOOM = 400;
    private static final String CPUS = "/sys/devices/system/cpu/cpufreq";

    private static final class One { String path, proc; int pid, tid; byte[] raw; int n; long at; long[] v; }

    static String run(String[] c) throws Exception {
        String want = c[1];
        boolean kernel = want.equals("jądro systemu");
        if (!kernel && !want.matches("[\\w.@+-]{2,120}") || !c[2].matches("\\d{3,4}")) throw new Exception("niedozwolone");
        long c0 = cost();
        byte[] buf = new byte[8192];
        Threads.Shot s = new Threads.Shot();
        Map<Integer, String> procs = find(want, kernel, buf);
        List<Threads.Cluster> cl = clusters();
        Map<Integer, long[]> whole = whole(procs, kernel, buf);
        long t0 = System.nanoTime();
        Map<Integer, One> a = all(procs, buf);
        double[] freq = new double[cl.size()];
        int slices = 4;
        for (int i = 0; i < slices; i++) {
            Thread.sleep(Math.max(300, Math.min(6000, Integer.parseInt(c[2]))) / slices);
            for (int k = 0; k < freq.length; k++) freq[k] += num(CPUS + "/policy" + cl.get(k).cores.first() + "/scaling_cur_freq") / slices;
        }
        Map<Integer, long[]> whole2 = whole(procs, kernel, buf);
        double all = (System.nanoTime() - t0) / 1e7;
        Map<Integer, One> b = all(procs, buf);

        List<Threads.T> list = new ArrayList<>();
        Map<Threads.T, One> src = new HashMap<>();
        double sum = 0;
        for (One x : b.values()) {
            One o = a.get(x.tid);
            boolean known = o != null && o.v[2] == x.v[2];
            double len = (x.at - (known ? o.at : t0)) / 1e7; // takty po 10 ms, czyli od razu procent
            double u = (x.v[0] - (known ? o.v[0] : 0)) / len * 100, k = (x.v[1] - (known ? o.v[1] : 0)) / len * 100;
            sum += u + k;
            if (u + k < 0.3) continue;
            Threads.T t = new Threads.T();
            t.cpu = u + k;
            t.sys = k;
            t.core = (int) x.v[3];
            t.main = x.tid == x.pid && !kernel;
            t.proc = x.proc.length() > 70 ? x.proc.substring(0, 70) : x.proc;
            t.name = Threads.safe(Threads.name(x.raw, x.n), t.main || kernel);
            list.add(t);
            src.put(t, x);
        }
        list.sort((p, q) -> Double.compare(q.cpu, p.cpu));
        s.list = new ArrayList<>(list.subList(0, Math.min(TOP, list.size())));
        s.count = b.size();
        s.procs = procs.size();
        s.cpu = sum;
        // Różnica to wątki, które powstały i zniknęły w trakcie pomiaru.
        double group = 0;
        for (Map.Entry<Integer, long[]> x : whole2.entrySet()) {
            long[] o = whole.get(x.getKey());
            if (o != null) group += (x.getValue()[0] + x.getValue()[1] - o[0] - o[1]) / all * 100;
        }
        if (group > sum + 3) s.cpu = group;
        for (int pid : procs.keySet()) {
            String x = Daemon.read("/proc/" + pid + "/oom_score_adj");
            if (x.matches("-?\\d{1,4}")) s.adj = Math.min(s.adj, Integer.parseInt(x));
        }
        zoom(s.list, src, cl, freq, buf);
        s.app = want;
        s.cost = (cost() - c0) / 1e6;
        return Threads.encode(s);
    }

    /** Czas procesora zużyty przez ten wątek, w nanosekundach. */
    private static long cost() {
        String x = Daemon.read("/proc/thread-self/schedstat");
        return x.isEmpty() ? 0 : Long.parseLong(x.split(" ")[0]);
    }

    private static double num(String f) { String x = Daemon.read(f); return x.matches("\\d{1,9}") ? Double.parseDouble(x) : 0; }

    private static int read(String f, byte[] buf) {
        try (FileInputStream in = new FileInputStream(f)) {
            return in.read(buf); // pliki /proc tej wielkości przychodzą w jednym odczycie
        } catch (Exception e) {
            return -1; // proces albo wątek zdążył się skończyć
        }
    }

    private static int uid(int pid) {
        try { return (Integer) Files.getAttribute(new File("/proc/" + pid).toPath(), "unix:uid"); } catch (Exception e) { return -1; }
    }

    /** Procesy o tej nazwie (także :push i :sandboxed_process) oraz inne procesy tej samej apki. */
    private static Map<Integer, String> find(String want, boolean kernel, byte[] buf) {
        Map<Integer, String> out = new LinkedHashMap<>(), rest = new LinkedHashMap<>();
        String[] dirs = new File("/proc").list();
        if (dirs == null) return out;
        int app = -1;
        for (String d : dirs) {
            if (d.charAt(0) < '0' || d.charAt(0) > '9') continue;
            int pid = Integer.parseInt(d), n = read("/proc/" + d + "/cmdline", buf);
            String name = n <= 0 ? "" : Threads.proc(new String(buf, 0, Math.min(n, 300), StandardCharsets.UTF_8));
            if (kernel ? n <= 0 : Threads.same(want, name)) {
                out.put(pid, kernel ? "jądro" : name);
                if (!kernel && !name.contains(":")) app = uid(pid);
            } else if (n > 0) rest.put(pid, name);
        }
        if (app % 100000 >= 10000) for (Map.Entry<Integer, String> x : rest.entrySet()) if (uid(x.getKey()) == app) out.put(x.getKey(), x.getValue());
        return out;
    }

    private static Map<Integer, long[]> whole(Map<Integer, String> procs, boolean kernel, byte[] buf) {
        Map<Integer, long[]> m = new HashMap<>();
        if (!kernel) for (int pid : procs.keySet()) {
            int n = read("/proc/" + pid + "/stat", buf);
            long[] v = n > 0 ? Threads.stat(buf, n) : null;
            if (v != null) m.put(pid, v);
        }
        return m;
    }

    private static Map<Integer, One> all(Map<Integer, String> procs, byte[] buf) {
        Map<Integer, One> m = new HashMap<>();
        for (Map.Entry<Integer, String> p : procs.entrySet()) {
            String dir = "/proc/" + p.getKey() + "/task/";
            String[] tids = new File(dir).list();
            if (tids != null) for (String t : tids) {
                int n = read(dir + t + "/stat", buf);
                long[] v = n > 0 ? Threads.stat(buf, n) : null;
                if (v == null) continue;
                One o = new One();
                o.at = System.nanoTime();
                o.v = v;
                o.pid = p.getKey();
                o.tid = Integer.parseInt(t);
                o.proc = p.getValue();
                o.path = dir + t;
                o.n = Math.min(n, 100); // dalej potrzebna jest już tylko nazwa
                o.raw = java.util.Arrays.copyOf(buf, o.n);
                m.put(o.tid, o);
            }
        }
        return m;
    }

    private static List<Threads.Cluster> clusters() {
        List<String> cores = new ArrayList<>();
        List<Long> max = new ArrayList<>();
        String[] l = new File(CPUS).list();
        if (l != null) for (String p : l) if (p.matches("policy\\d+")) {
            String r = Daemon.read(CPUS + "/" + p + "/related_cpus");
            if (!r.matches("\\d.*")) continue;
            cores.add(r);
            max.add((long) num(CPUS + "/" + p + "/cpuinfo_max_freq"));
        }
        return Threads.clusters(cores, max);
    }

    private static long waits(String path) {
        for (String l : Daemon.read(path + "/status").split("\n")) if (l.startsWith("voluntary_ctxt_switches:")) return Long.parseLong(l.substring(24).trim());
        return -1;
    }

    /** Jądro liczy każdemu wątkowi czas na każdym taktowaniu, więc wiemy dokładnie, gdzie i jak szybko pracował. Bez tego licznika: ostatni rdzeń i próbki. */
    private static void zoom(List<Threads.T> list, Map<Threads.T, One> src, List<Threads.Cluster> cl, double[] freq, byte[] buf) throws Exception {
        List<Threads.T> top = new ArrayList<>();
        for (Threads.T t : list) if (t.cpu >= 5 && top.size() < 8) top.add(t);
        List<Map<Integer, double[]>> was = new ArrayList<>();
        long[] w = new long[top.size()];
        long t0 = System.nanoTime();
        for (int i = 0; i < w.length; i++) {
            was.add(Threads.freqs(Daemon.read(src.get(top.get(i)).path + "/time_in_state")));
            w[i] = waits(src.get(top.get(i)).path);
        }
        if (w.length > 0) Thread.sleep(ZOOM);
        for (Threads.T t : list) {
            One o = src.get(t);
            int i = top.indexOf(t), best = -1;
            double khz = 0, most = 0;
            if (i >= 0) {
                long now = waits(o.path);
                if (now >= 0 && w[i] >= 0) t.waits = (int) Math.round((now - w[i]) / ((System.nanoTime() - t0) / 1e9));
                for (Map.Entry<Integer, double[]> x : Threads.freqs(Daemon.read(o.path + "/time_in_state")).entrySet()) {
                    double[] old = was.get(i).get(x.getKey());
                    double d = old == null ? 0 : x.getValue()[0] - old[0];
                    if (d > most) { most = d; best = x.getKey(); khz = (x.getValue()[1] - old[1]) / d; }
                }
                int n = read(o.path + "/stat", buf);
                long[] v = n > 0 ? Threads.stat(buf, n) : null;
                if (v != null && (best < 0 || in(cl, best, (int) v[3]))) t.core = (int) v[3];
            }
            for (int k = 0; k < cl.size(); k++) {
                Threads.Cluster x = cl.get(k);
                if (!x.cores.contains(best >= 0 ? best : t.core)) continue;
                if (best >= 0 && !x.cores.contains(t.core)) t.core = -1; // na koniec był gdzie indziej niż przez większość czasu
                t.cluster = x.name;
                double f = best >= 0 ? khz : freq[k];
                if (f >= 100_000) t.ghz = f / 1e6; // emulator podaje 1 kHz
            }
        }
    }

    private static boolean in(List<Threads.Cluster> cl, int a, int b) {
        for (Threads.Cluster x : cl) if (x.cores.contains(a)) return x.cores.contains(b);
        return false;
    }
}
