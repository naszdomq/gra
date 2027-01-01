package pl.maciek.chlodnik.core;

/** Usypianie jednej grającej apki na ułamki sekundy. Bez odnowienia co chwilę samo się kończy i budzi apkę. */
final class PulseCmd {
    private PulseCmd() { }

    private static volatile long until;
    private static volatile int sleep;
    private static volatile String end = "";
    private static Thread loop;

    static String run(String[] c) throws Exception {
        switch (c[1]) {
            case "slad": {
                if (!c[2].matches("\\d{4,8}")) throw new Exception("niedozwolone");
                return Daemon.exec("sh", "-c", "dumpsys media.audio_flinger | grep -E 'yes +[0-9]+ */ *" + c[2] + " '");
            }
            case "start": synchronized (PulseCmd.class) { // pid, pakiet, ms snu
                int pid = Integer.parseInt(c[2]), ms = Integer.parseInt(c[4]);
                if (ms < 60 || ms > 330 || !Daemon.read("/proc/" + pid + "/cmdline").split("\0")[0].trim().split(":")[0].equals(Daemon.pkg(c[3]))) throw new Exception("niedozwolone");
                until = System.nanoTime() + 60_000_000_000L;
                sleep = ms;
                if (loop != null && loop.isAlive()) return "ok";
                end = "";
                Daemon.promise("puls", "cmd activity unfreeze " + pid);
                loop = new Thread(() -> beat(pid));
                loop.start();
                return "ok";
            }
            case "powod": { // dlaczego Android ostatnio zamknął apkę
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("reason=\\d+ \\(([^)]*)\\) subreason=\\d+ \\(([^)]*)\\)").matcher(Daemon.exec("dumpsys", "activity", "exit-info", Daemon.pkg(c[2])));
                return m.find() ? m.group(1) + ", " + m.group(2) : "nieznany";
            }
            case "stan": return loop != null && loop.isAlive() ? "trwa" : "koniec " + end;
            case "stop": {
                until = 0;
                Thread t = loop;
                if (t != null) t.join(3000);
                return "ok";
            }
            default: throw new Exception("niedozwolone");
        }
    }

    private static void beat(int pid) {
        java.io.File p = new java.io.File("/proc/" + pid);
        try {
            while (System.nanoTime() < until) {
                if (!p.exists()) { end = "zniknela"; break; }
                int adj = Integer.parseInt(Daemon.read(p + "/oom_score_adj").trim());
                if (adj == 0 || adj >= 100 && adj < Leave.VISIBLE) { end = "na ekranie"; break; } // widać ją, także w małym okienku, a wtedy system zabiłby ją za zamrożenie
                Daemon.exec("cmd", "activity", "freeze", "" + pid);
                Thread.sleep(sleep);
                Daemon.exec("cmd", "activity", "unfreeze", "" + pid);
                Thread.sleep(Math.max(40, sleep / 4));
            }
        } catch (Exception e) {
            end = "blad";
        } finally {
            try {
                if (p.exists()) Daemon.exec("cmd", "activity", "unfreeze", "" + pid);
                Daemon.kept("puls");
            } catch (Exception ignored) { }
        }
    }
}
