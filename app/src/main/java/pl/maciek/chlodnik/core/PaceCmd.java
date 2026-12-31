package pl.maciek.chlodnik.core;

import java.io.File;
import java.lang.reflect.Method;

/** Chłodny takt: tryb Androida „stała wydajność". Producent ustawia w nim szybkość procesora, którą telefon utrzyma długo bez przegrzania. */
final class PaceCmd {
    private PaceCmd() { }

    private static final int SUSTAINED = 2;
    private static boolean on;

    static synchronized String run(String[] c) throws Exception {
        switch (c[1]) {
            case "wlacz": return "" + set(true);
            case "koniec": {
                boolean ok = set(false);
                if (ok || !on) Daemon.kept("takt");
                on = false;
                return "ok";
            }
            case "proba": { // bez, z, z, bez; wynik: najwyższy dozwolony i prawdziwy takt w procentach, bez i z
                double[] s = new double[4];
                boolean yes = true;
                for (boolean x : new boolean[]{false, true, true, false}) {
                    yes &= set(x);
                    Thread.sleep(900);
                    for (int i = 0; i < 5; i++) {
                        double[] f = clock();
                        s[x ? 1 : 0] += f[0] / 10;
                        s[x ? 3 : 2] += f[1] / 10;
                        Thread.sleep(200);
                    }
                }
                yes &= set(true);
                return yes + " " + Math.round(s[0]) + " " + Math.round(s[1]) + " " + Math.round(s[2]) + " " + Math.round(s[3]);
            }
            default: throw new Exception("niedozwolone");
        }
    }

    private static boolean set(boolean want) throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "power");
        Class<?> stub = Class.forName("android.os.IPowerManager$Stub");
        if (want) {
            java.lang.reflect.Field f = stub.getDeclaredField("TRANSACTION_setPowerModeChecked");
            f.setAccessible(true);
            Daemon.promise("takt", "service call power " + f.getInt(null) + " i32 " + SUSTAINED + " i32 0 >/dev/null"); // działa też po odinstalowaniu apki
        }
        Object p = stub.getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, b);
        Method m = p.getClass().getMethod("setPowerModeChecked", int.class, boolean.class);
        boolean ok;
        try { ok = (Boolean) m.invoke(p, SUSTAINED, want); } catch (java.lang.reflect.InvocationTargetException e) { ok = false; } // telefon odmówił
        if (want) on = ok;
        return ok;
    }

    /** {dozwolony, prawdziwy} takt najszybszej grupy rdzeni w procentach jej możliwości; zero = telefon nie pokazuje. */
    private static double[] clock() {
        File[] all = new File("/sys/devices/system/cpu/cpufreq").listFiles((d, n) -> n.startsWith("policy"));
        double[] o = new double[2];
        int n = 0;
        if (all != null) for (File p : all) try {
            double max = Double.parseDouble(Daemon.read(p + "/cpuinfo_max_freq").trim());
            double a = Double.parseDouble(Daemon.read(p + "/scaling_max_freq").trim()), b = Double.parseDouble(Daemon.read(p + "/scaling_cur_freq").trim());
            o[0] += 100 * a / max; o[1] += 100 * b / max; n++;
        } catch (RuntimeException ignored) { }
        if (n > 0) { o[0] /= n; o[1] /= n; }
        return o;
    }
}
