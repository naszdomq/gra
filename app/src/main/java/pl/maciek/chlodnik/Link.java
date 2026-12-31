package pl.maciek.chlodnik;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbConnection;
import io.github.muntashirakon.adb.AdbStream;
import pl.maciek.chlodnik.core.Daemon;
import pl.maciek.chlodnik.core.Wire;

/** Wbudowany odpowiednik Shizuku: jednorazowe parowanie i uruchamianie modułu uprawnień. */
final class Link {
    static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    /** Krótkie prace, które nie mogą czekać za długim badaniem. */
    static final ExecutorService POOL = Executors.newCachedThreadPool();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final String WIFI_ADB = "adb_wifi_enabled";
    static volatile boolean ready;
    /** Jedno połączenie adb naraz: start modułu i sprawdzanie kart nie mogą sobie wyłączyć debugowania. */
    private static final java.util.concurrent.locks.ReentrantLock ADB = new java.util.concurrent.locks.ReentrantLock();
    private static long lastAuto;
    private static int again;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("link", Context.MODE_PRIVATE); }

    static boolean paired(Context c) { return p(c).getBoolean("paired", false); }

    static String call(Context c, int timeout, String... cmd) throws Exception {
        return Wire.call(p(c).getInt("port", 0), Wire.unhex(p(c).getString("key", "")), timeout, cmd);
    }

    /** Wołać z wątku roboczego. */
    static boolean ping(Context c) {
        boolean ok = false;
        if (p(c).getInt("port", 0) > 0) try {
            ok = Daemon.VERSION.equals(call(c, 2500, "ping"));
        } catch (java.net.ConnectException ignored) {
        } catch (Exception slow) {
            try { ok = Daemon.VERSION.equals(call(c, 6000, "ping")); } catch (Exception ignored) { }
        }
        return ready = ok;
    }

    static void refresh(Context c, Runnable after) {
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            tidy(app);
            ping(app);
            UI.post(after);
        });
    }

    /** Apka zginęła w trakcie łączenia: debugowanie bezprzewodowe, które sama włączyła, nie może zostać. */
    static void tidy(Context c) {
        if (!p(c).getBoolean("wlaczone", false) || !canSwitch(c) || !ADB.tryLock()) return; // zajęte = właśnie z niego korzystamy
        try {
            Settings.Global.putInt(c.getContentResolver(), WIFI_ADB, 0);
            p(c).edit().remove("wlaczone").commit();
        } finally {
            ADB.unlock();
        }
    }

    /** Telefon odpowiedział, ale nie zna naszego klucza. */
    private static boolean forgotten(Throwable e) {
        for (int i = 0; e != null && i < 8; e = e.getCause(), i++)
            if (e.getClass().getName().endsWith("AdbPairingRequiredException") || String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("pairing is required")) return true;
        return false;
    }

    /** Było sparowanie, ale telefon je usunął. */
    static boolean lost(Context c) { return p(c).getBoolean("zapomniany", false); }

    static void pair(Context c, String host, int port, String code) throws Exception {
        new Adb(c).pair(host, port, code);
        p(c).edit().putBoolean("paired", true).remove("zapomniany").apply();
    }

    static boolean canSwitch(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** Łączy się z telefonem przez debugowanie bezprzewodowe, uruchamia moduł i rozłącza się. */
    static void startModule(Context c) throws Exception {
        ADB.lock();
        try { module(c); } finally { ADB.unlock(); }
    }

    private static void module(Context c) throws Exception {
        if (ping(c)) return;
        try { call(c, 2000, "quit"); } catch (Exception ignored) { }
        if (!onWifi(c)) throw new Exception("brak Wi-Fi");
        boolean switched = false;
        if (canSwitch(c) && Settings.Global.getInt(c.getContentResolver(), WIFI_ADB, 0) == 0) {
            p(c).edit().putBoolean("wlaczone", true).commit();
            Settings.Global.putInt(c.getContentResolver(), WIFI_ADB, 1);
            switched = true;
        }
        Adb adb = new Adb(c);
        try {
            Exception last = null;
            boolean on = false;
            int refused = 0;
            // Tuż po włączeniu system potrafi podać jeszcze stary adres, więc próbujemy przez chwilę.
            long until = System.nanoTime() + 30_000_000_000L;
            while (!on && System.nanoTime() < until) try {
                on = adb.connectTls(c, 8000);
            } catch (Exception e) {
                last = e;
                android.util.Log.w("Chlodnik", "próba połączenia: " + e);
                if (forgotten(e) && ++refused >= 2) { // usunięto nas z listy sparowanych urządzeń, więc potrzebny jest nowy kod
                    p(c).edit().putBoolean("paired", false).putBoolean("zapomniany", true).commit();
                    throw new Exception("telefon zapomniał parowania", e);
                }
                try { adb.disconnect(); } catch (Exception ignored) { }
                Thread.sleep(2000);
            }
            if (!on) throw new Exception("brak połączenia z debugowaniem bezprzewodowym", last);
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            int port;
            try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
                port = s.getLocalPort();
            }
            p(c).edit().putInt("port", port).putString("key", Wire.hex(key)).commit();
            String apk = c.getApplicationInfo().sourceDir, pkg = c.getPackageName();
            // Zmiana grupy procesów: moduł ma przeżyć wyłączenie debugowania bezprzewodowego.
            sh(adb, "pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS;"
                    + "for g in /acct /dev/cg2_bpf /sys/fs/cgroup; do echo $$ > $g/cgroup.procs; done 2>/dev/null;"
                    + "CHLODNIK_KEY=" + Wire.hex(key) + " CLASSPATH='" + apk + "' setsid app_process /system/bin --nice-name=chlodnik_modul "
                    + Daemon.class.getName() + " " + port + " '" + apk + "' </dev/null >/dev/null 2>&1 & sleep 1; echo ok");
            for (int i = 0; i < 20 && !ping(c); i++) Thread.sleep(500);
            if (!ready) throw new Exception("moduł nie wystartował");
            p(c).edit().putString("net", net(c)).apply();
            Tweaks.reapply(c);
            Restore.guarded(c); // moduł wrócił, więc można cofnąć to, co czekało
        } finally {
            try { adb.disconnect(); } catch (Exception ignored) { }
            // Debugowanie nie jest już potrzebne, więc zostawiamy je wyłączone.
            if (canSwitch(c) && (switched || ready)) Settings.Global.putInt(c.getContentResolver(), WIFI_ADB, 0);
            if (switched) p(c).edit().remove("wlaczone").commit();
        }
    }

    /** Po restarcie telefonu: tylko w tej samej sieci Wi-Fi co przy parowaniu, żeby nie włączać debugowania w obcej. */
    static void auto(Context c, Runnable after) {
        Context app = c.getApplicationContext();
        WORK.execute(() -> {
            long now = android.os.SystemClock.elapsedRealtime();
            if (ping(app)) Tweaks.reapply(app);
            if (!ping(app) && paired(app) && canSwitch(app) && (lastAuto == 0 || now - lastAuto > 120_000)
                    && !net(app).isEmpty() && net(app).equals(p(app).getString("net", ""))) {
                lastAuto = now;
                try {
                    startModule(app);
                    again = 0;
                } catch (Exception e) {
                    android.util.Log.w("Chlodnik", "start samoczynny: " + e);
                    // System pamięta stary adres debugowania do dwóch minut, więc wracamy po tym czasie, najwyżej trzy razy.
                    if (again++ < 3) UI.postDelayed(() -> { if (!ready) auto(app, after); }, 150_000);
                }
            }
            if (after != null) UI.post(after);
        });
    }

    /** Sieć Wi-Fi, w której telefon był sparowany. Tylko w niej wolno samemu włączać debugowanie. */
    static boolean known(Context c) { return !net(c).isEmpty() && net(c).equals(p(c).getString("net", "")); }

    interface Work<T> { T run(Streams s) throws Exception; }

    /** Strumienie na jednym połączeniu adb. Można otwierać z wielu wątków. */
    static final class Streams {
        private final AdbConnection link;
        private Map<?, ?> open;

        Streams(AdbConnection l) {
            link = l;
            try {
                java.lang.reflect.Field f = AdbConnection.class.getDeclaredField("mOpenedStreams");
                f.setAccessible(true);
                open = (Map<?, ?>) f.get(l);
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }

        /** Biblioteka gubi czasem potwierdzenie otwarcia i czekałaby bez końca, więc po chwili ją budzimy. */
        synchronized AdbStream open(String where) throws Exception {
            java.util.concurrent.Future<?> wake = POOL.submit(() -> {
                try {
                    while (open != null) {
                        Thread.sleep(200);
                        for (Object s : open.values()) synchronized (s) { s.notifyAll(); }
                    }
                } catch (InterruptedException ignored) { }
            });
            try { return link.open(where); } finally { wake.cancel(true); }
        }
    }

    /**
     * Krótka praca na połączeniu adb: włącza debugowanie bezprzewodowe tylko w znanej sieci i tylko na ten czas.
     * Po limicie zrywa połączenie, więc praca kończy się wyjątkiem. Nie wołać z wątku WORK. Wymaga działającego modułu.
     */
    static <T> T adb(Context c, int ms, Work<T> w) throws Exception {
        if (!known(c)) throw new Exception("brak znanego Wi-Fi");
        if (!paired(c) || !canSwitch(c)) throw new Exception("brak parowania");
        if (!ADB.tryLock(20, java.util.concurrent.TimeUnit.SECONDS)) throw new Exception("połączenie zajęte");
        Adb adb = new Adb(c);
        boolean switched = false;
        java.util.concurrent.Future<T> f = null;
        try {
            if (!call(c, 5000, "karty", "debugowanie").equals("1")) {
                String before = "\n" + call(c, 5000, "karty", "porty") + "\n";
                p(c).edit().putBoolean("wlaczone", true).commit();
                switched = true;
                Settings.Global.putInt(c.getContentResolver(), WIFI_ADB, 1);
                direct(c, adb, before);
            }
            // Debugowanie włączył wcześniej użytkownik albo portu nie widać: szukamy go w sieci.
            if (!adb.isConnected() && !adb.connectTls(c, 8000)) throw new Exception("brak połączenia z debugowaniem");
            Streams s = new Streams(adb.getAdbConnection());
            f = POOL.submit(() -> w.run(s));
            return f.get(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        } catch (java.util.concurrent.TimeoutException e) {
            throw new Exception("za długo trwało");
        } finally {
            if (f != null) f.cancel(true);
            // Biblioteka czeka przy zamykaniu na swój wątek bez limitu, a tu nic nie może zawisnąć.
            try { POOL.submit(() -> { adb.disconnect(); return null; }).get(3, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) { }
            if (switched) {
                Settings.Global.putInt(c.getContentResolver(), WIFI_ADB, 0);
                p(c).edit().remove("wlaczone").commit();
            }
            ADB.unlock();
        }
    }

    /** Nowy port widać od razu w telefonie, a ogłoszenie w sieci bywa nieaktualne do dwóch minut. */
    private static void direct(Context c, Adb adb, String before) throws Exception {
        long until = System.nanoTime() + 6_000_000_000L;
        while (System.nanoTime() < until) {
            for (String x : call(c, 5000, "karty", "porty").split("\n")) if (x.matches("\\d{4,5}") && !before.contains("\n" + x + "\n")) try {
                if (adb.connect("127.0.0.1", Integer.parseInt(x))) return;
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "port debugowania: " + e);
            }
            try { adb.disconnect(); } catch (Exception ignored) { }
            Thread.sleep(300);
        }
    }

    static boolean onWifi(Context c) { return !net(c).isEmpty(); }

    private static String net(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities k = cm.getNetworkCapabilities(n);
            LinkProperties l = cm.getLinkProperties(n);
            if (k == null || l == null || !k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue;
            StringBuilder s = new StringBuilder("wifi " + l.getDomains() + " " + l.getDnsServers());
            for (RouteInfo r : l.getRoutes()) if (r.isDefaultRoute()) s.append(' ').append(r.getGateway());
            return s.toString();
        }
        return "";
    }

    private static String sh(Adb adb, String cmd) throws Exception {
        try (AdbStream s = adb.openStream("shell:" + cmd); InputStream in = s.openInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            try {
                while ((n = in.read(buf)) > 0) {
                    b.write(buf, 0, n);
                    if (b.toString("UTF-8").contains("ok\n")) break;
                }
            } catch (java.io.IOException ignored) { }
            return b.toString("UTF-8");
        }
    }

    private static final class Adb extends AbsAdbConnectionManager {
        private final PrivateKey key;
        private final Certificate cert;

        Adb(Context c) throws Exception {
            setApi(Build.VERSION.SDK_INT);
            setTimeout(10, java.util.concurrent.TimeUnit.SECONDS);
            SharedPreferences p = p(c);
            if (!p.contains("rsa")) {
                KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
                g.initialize(2048);
                KeyPair k = g.generateKeyPair();
                X500Name n = new X500Name("CN=Chlodnik");
                byte[] x = new X509v3CertificateBuilder(n, BigInteger.ONE, new Date(0), new Date(4102444800000L), n,
                        SubjectPublicKeyInfo.getInstance(k.getPublic().getEncoded()))
                        .build(new JcaContentSignerBuilder("SHA256withRSA").build(k.getPrivate())).getEncoded();
                p.edit().putString("rsa", Base64.getEncoder().encodeToString(k.getPrivate().getEncoded()))
                        .putString("cert", Base64.getEncoder().encodeToString(x)).commit();
            }
            key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(p.getString("rsa", ""))));
            cert = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(p.getString("cert", ""))));
        }

        @Override protected PrivateKey getPrivateKey() { return key; }
        @Override protected Certificate getCertificate() { return cert; }
        @Override protected String getDeviceName() { return "Chlodnik"; }
    }
}
