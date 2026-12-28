package pl.maciek.chlodnik.core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Mierzy prawdziwe zużycie procesora z /proc: dwa odczyty i różnica. 100% = jeden pełny rdzeń. */
public final class ProcSampler {
    public static final class Proc {
        public int uid, adj;
        public double cpu;
        public String name;
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    /** pid -> {ticki procesora, czas startu} */
    private static Map<Integer, long[]> snapshot() {
        Map<Integer, long[]> out = new HashMap<>();
        String[] names = new File("/proc").list();
        if (names == null) return out;
        for (String n : names) {
            if (n.isEmpty() || !Character.isDigit(n.charAt(0))) continue;
            long[] t = parseStat(read("/proc/" + n + "/stat"));
            if (t != null) out.put(Integer.parseInt(n), t);
        }
        return out;
    }

    /** Nazwa procesu jest w nawiasie i może zawierać spacje, więc liczymy pola od ostatniego ")". */
    static long[] parseStat(String s) {
        int end = s.lastIndexOf(')');
        if (end < 0) return null;
        String[] f = s.substring(end + 1).trim().split("\\s+");
        if (f.length < 20) return null;
        return new long[]{Long.parseLong(f[11]) + Long.parseLong(f[12]), Long.parseLong(f[19])};
    }

    public static List<Proc> sample(long ms) throws InterruptedException {
        Map<Integer, long[]> a = snapshot();
        long t0 = System.nanoTime();
        Thread.sleep(ms);
        Map<Integer, long[]> b = snapshot();
        double sec = (System.nanoTime() - t0) / 1e9;
        List<Proc> out = new ArrayList<>();
        for (Map.Entry<Integer, long[]> e : b.entrySet()) {
            long[] now = e.getValue(), old = a.get(e.getKey());
            long d = old != null && old[1] == now[1] ? now[0] - old[0] : old == null ? now[0] : 0;
            double cpu = d / sec; // 100 ticków na sekundę = 100%
            if (cpu < 0.5) continue;
            String dir = "/proc/" + e.getKey();
            Proc p = new Proc();
            p.cpu = cpu;
            String cmd = read(dir + "/cmdline");
            int z = cmd.indexOf('\0');
            p.name = (z >= 0 ? cmd.substring(0, z) : cmd).trim();
            if (p.name.isEmpty()) p.name = "[" + read(dir + "/comm").trim() + "]";
            p.uid = -1;
            for (String l : read(dir + "/status").split("\n"))
                if (l.startsWith("Uid:")) p.uid = Integer.parseInt(l.substring(4).trim().split("\\s+")[0]);
            try {
                p.adj = Integer.parseInt(read(dir + "/oom_score_adj").trim());
            } catch (NumberFormatException x) {
                p.adj = 0;
            }
            out.add(p);
        }
        return out;
    }

    /** Liczniki wszystkich procesów w jednym odczycie, bez czekania. */
    public static String ticks() {
        StringBuilder s = new StringBuilder();
        for (Map.Entry<Integer, long[]> e : snapshot().entrySet()) {
            if (e.getValue()[0] < 50) continue; // poniżej pół sekundy pracy od startu
            String dir = "/proc/" + e.getKey(), cmd = read(dir + "/cmdline");
            int z = cmd.indexOf('\0');
            String name = (z >= 0 ? cmd.substring(0, z) : cmd).trim();
            if (name.isEmpty()) name = "[jądro]";
            String uid = "-1";
            for (String l : read(dir + "/status").split("\n")) if (l.startsWith("Uid:")) uid = l.substring(4).trim().split("\\s+")[0];
            s.append(e.getKey()).append('.').append(e.getValue()[1]).append('\t').append(uid).append('\t').append(e.getValue()[0])
             .append('\t').append(name.replaceAll("[\t\n]", " ")).append('\n');
        }
        return s.toString();
    }

    public static String encode(List<Proc> l) {
        StringBuilder s = new StringBuilder();
        for (Proc p : l)
            s.append(p.uid).append('\t').append(p.adj).append('\t')
             .append(String.format(Locale.ROOT, "%.1f", p.cpu)).append('\t')
             .append(p.name.replaceAll("[\t\n]", " ")).append('\n');
        return s.toString();
    }

    public static List<Proc> decode(String s) {
        List<Proc> out = new ArrayList<>();
        for (String l : s.split("\n")) {
            String[] f = l.split("\t", 4);
            if (f.length < 4) continue;
            Proc p = new Proc();
            p.uid = Integer.parseInt(f[0]);
            p.adj = Integer.parseInt(f[1]);
            p.cpu = Double.parseDouble(f[2]);
            p.name = f[3];
            out.add(p);
        }
        return out;
    }
}
