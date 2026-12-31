package pl.maciek.chlodnik.core;

import java.io.File;

/** Pomiar klatek w grze. Raz na minutę i tylko na życzenie. */
final class GameCmd {
    private GameCmd() { }

    static String run(String[] c) throws Exception {
        String sf = "dumpsys SurfaceFlinger --timestats ";
        switch (c[1]) {
            case "start":
                Daemon.promise("klatki", sf + "-disable");
                return Daemon.exec("sh", "-c", sf + "-clear -enable");
            case "minuta": {
                int f = Fps.frames(Daemon.exec("sh", "-c", sf + "-dump -maxlayers 40"), Daemon.pkg(c[2]));
                Daemon.exec("sh", "-c", sf + "-clear");
                return f + ";" + cap();
            }
            case "koniec": {
                String s = Daemon.exec("sh", "-c", sf + "-disable");
                Daemon.kept("klatki");
                return s;
            }
            case "wierzch": { // bez dumpsys, żeby nie przeszkadzać grze: 0 = apka jest na ekranie
                String pid = Daemon.exec("pidof", Daemon.pkg(c[2])).trim().split(" ")[0];
                return pid.matches("\\d+") ? Daemon.read("/proc/" + pid + "/oom_score_adj").trim() : "1001";
            }
            default: throw new Exception("niedozwolone");
        }
    }

    /** Najmocniej przyhamowana grupa rdzeni w procentach pełnej szybkości; 0 = telefon tego nie pokazuje. */
    private static int cap() {
        int low = 101;
        File[] all = new File("/sys/devices/system/cpu/cpufreq").listFiles((d, n) -> n.startsWith("policy"));
        if (all != null) for (File p : all) try {
            low = (int) Math.min(low, 100 * Long.parseLong(Daemon.read(p + "/scaling_max_freq").trim()) / Long.parseLong(Daemon.read(p + "/cpuinfo_max_freq").trim()));
        } catch (RuntimeException ignored) { }
        return low == 101 ? 0 : low;
    }
}
