package pl.maciek.chlodnik.core;

/**
 * Dawkowanie: ciężka apka liczy przez sekundę i odpoczywa, więc ciepło rozkłada się w czasie.
 * Cykl jest długi, bo za szybkie zamrażanie apki na ekranie system ją zabija. Bez odnowienia samo się kończy.
 */
final class DoseCmd {
    private DoseCmd() { }

    static final int WORK = 1000;
    private static volatile long until;
    private static volatile int sleep, pid;
    private static volatile String end = "";
    private static Thread loop;

    static synchronized String run(String[] c) throws Exception {
        switch (c[1]) {
            case "start": { // pakiet, ms odpoczynku
                int ms = Integer.parseInt(c[3]);
                if (ms < 500 || ms > 2500) throw new Exception("niedozwolone");
                sleep = ms;
                until = System.nanoTime() + 150_000_000_000L;
                if (loop != null && loop.isAlive()) return "trwa";
                int p = busiest(Daemon.pkg(c[2]));
                if (p == 0 && c.length > 4 && c[4].equals("grafika")) { // liczy układ graficzny, więc procesor prawie stoi: główny proces
                    for (int x : FeedsCmd.pids(c[2])) if (Daemon.read("/proc/" + x + "/cmdline").split("\0")[0].trim().equals(c[2])) p = x;
                }
                if (p == 0) return "nie pracuje";
                int one = p;
                end = "";
                pid = one;
                Daemon.promise("dawka", "cmd activity unfreeze " + one);
                loop = new Thread(() -> beat(one));
                loop.start();
                return "trwa";
            }
            case "stan": return loop != null && loop.isAlive() ? "trwa" : "koniec " + end;
            case "stop": {
                until = 0;
                Thread t = loop;
                if (t != null) { t.interrupt(); t.join(4000); }
                return "ok";
            }
            default: throw new Exception("niedozwolone");
        }
    }

    /** Proces apki, który teraz najwięcej liczy; 0 = żaden nie liczy mocno. */
    private static int busiest(String pkg) throws Exception {
        java.util.Map<Integer, Long> a = new java.util.HashMap<>();
        for (int p : FeedsCmd.pids(pkg)) a.put(p, ticks(p));
        Thread.sleep(1000);
        int best = 0; long most = 60; // setne sekundy, czyli 60% rdzenia
        for (int p : a.keySet()) { long d = ticks(p) - a.get(p); if (d > most) { most = d; best = p; } }
        return best;
    }

    private static long ticks(int p) {
        long[] t = ProcSampler.parseStat(Daemon.read("/proc/" + p + "/stat"));
        return t == null ? 0 : t[0];
    }

    private static void beat(int p) {
        java.io.File f = new java.io.File("/proc/" + p);
        try {
            while (System.nanoTime() < until) {
                Daemon.exec("cmd", "activity", "freeze", "" + p);
                Thread.sleep(sleep);
                Daemon.exec("cmd", "activity", "unfreeze", "" + p);
                Thread.sleep(WORK);
                if (!f.exists()) { end = "zniknela"; break; }
            }
        } catch (Exception e) {
            end = "przerwane";
        } finally {
            Thread.interrupted(); // przerwanie nie może zatrzymać obudzenia apki
            try {
                if (f.exists()) Daemon.exec("cmd", "activity", "unfreeze", "" + p);
                Daemon.kept("dawka");
            } catch (Exception ignored) { }
        }
    }
}
