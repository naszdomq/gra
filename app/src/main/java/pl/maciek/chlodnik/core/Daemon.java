package pl.maciek.chlodnik.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Wbudowany moduł uprawnień: mały proces z prawami powłoki (jak Shizuku, ale tylko dla tej apki).
 * Przyjmuje wyłącznie polecenia z listy poniżej, nie dowolne komendy.
 */
public final class Daemon {
    public static final String VERSION = "4";
    private static final Pattern PKG = Pattern.compile("[A-Za-z]\\w*(\\.\\w+)+");
    private static final Pattern COMPONENT = Pattern.compile("[\\w.]+/[\\w.$]+");
    private static final Set<String> DUMPS = new HashSet<>(Arrays.asList(
            "activity activities", "thermalservice", "power", "location", "jobscheduler", "media.camera",
            "tethering", "batterystats --usage", "batterystats", "telephony.registry"));

    public static void main(String[] a) throws Exception {
        byte[] key = Wire.unhex(System.getenv("CHLODNIK_KEY"));
        int port = Integer.parseInt(a[0]);
        File apk = new File(a[1]);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try (ServerSocket ss = new ServerSocket(port, 8, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
            ss.setSoTimeout(600_000);
            while (true) {
                try {
                    Socket s = ss.accept();
                    pool.execute(() -> {
                        try (Socket c = s) {
                            Wire.serve(c, key, Daemon::handle);
                        } catch (Exception ignored) { }
                    });
                } catch (SocketTimeoutException ignored) { }
                if (!apk.exists()) System.exit(0); // apkę odinstalowano lub zaktualizowano
            }
        }
    }

    static String handle(String[] c) throws Exception {
        switch (c[0]) {
            case "ping": return VERSION;
            case "sample": return ProcSampler.encode(ProcSampler.sample(Math.min(20_000, Long.parseLong(c[1]))));
            case "ticks": return ProcSampler.ticks();
            case "idle":
                return c[1].equals("1") ? exec("cmd", "deviceidle", "force-idle", "deep") : exec("cmd", "deviceidle", "unforce");
            case "refresh": {
                // Bez argumentów: odczyt "szczyt minimum". Z dwoma: zapis, "keep" = nie ruszaj, "null" = usuń.
                String[] k = {"peak_refresh_rate", "min_refresh_rate"};
                if (c.length < 3) return exec("settings", "get", "system", k[0]).trim() + " " + exec("settings", "get", "system", k[1]).trim();
                for (int i = 0; i < 2; i++) {
                    String v = c[i + 1];
                    if (v.equals("null")) exec("settings", "delete", "system", k[i]);
                    else if (v.matches("\\d{1,3}(\\.\\d+)?|Infinity")) exec("settings", "put", "system", k[i], v);
                }
                return "";
            }
            case "dump":
                if (!DUMPS.contains(c[1])) throw new Exception("niedozwolone");
                return exec(("dumpsys " + c[1]).split(" "));
            case "gpu": return read("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
            case "kill": return exec("am", "kill", pkg(c[1]));
            case "killall": return exec("am", "kill-all");
            case "stop": return exec("am", "force-stop", pkg(c[1]));
            case "start":
                if (!COMPONENT.matcher(c[1]).matches()) throw new Exception("zła nazwa");
                return exec("am", "start", "-n", c[1]);
            case "gameset": {
                // Oficjalny tryb gier Androida: 60 klatek i 80% rozdzielczości. Nie dotyka samej gry.
                String help = exec("cmd", "game", "help"), p = pkg(c[1]);
                boolean custom = help.contains("custom");
                exec("cmd", "game", "set", "--mode", custom ? "4" : "2", "--downscale", "0.8", "--fps", "60", p);
                exec("cmd", "game", "mode", custom ? "custom" : "performance", p);
                return exec("cmd", "game", "list-configs", p);
            }
            case "gamereset":
                exec("cmd", "game", "mode", "standard", pkg(c[1]));
                return exec("cmd", "game", "reset", c[1]);
            case "saver": return exec("cmd", "power", "set-mode", c[1].equals("1") ? "1" : "0");
            case "background":
                exec("cmd", "appops", "set", pkg(c[1]), "RUN_ANY_IN_BACKGROUND", c[2].equals("1") ? "allow" : "ignore");
                return exec("cmd", "appops", "get", pkg(c[1]), "RUN_ANY_IN_BACKGROUND");
            case "quit":
                new Thread(() -> {
                    try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                    System.exit(0);
                }).start();
                return "";
            default: throw new Exception("niedozwolone");
        }
    }

    private static String pkg(String p) throws Exception {
        if (!PKG.matcher(p).matches()) throw new Exception("zła nazwa");
        return p;
    }

    private static String read(String f) {
        try {
            return new String(Files.readAllBytes(new File(f).toPath())).trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String exec(String... argv) throws Exception {
        Process p = new ProcessBuilder(argv).redirectErrorStream(true).start();
        p.getOutputStream().close();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) if (b.size() < 3_000_000) b.write(buf, 0, n);
        }
        if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroy();
        return b.toString("UTF-8");
    }
}
