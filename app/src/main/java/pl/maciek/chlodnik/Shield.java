package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tarcza bez Wi-Fi i bez pełnego dostępu: lokalny "VPN donikąd". Android kieruje do niego ruch tylko zbędnych apek,
 * a my go nie odbieramy, więc nie mają po co budzić modemu. Nic nie wychodzi z telefonu i żaden serwer nie bierze w tym udziału.
 */
public class Shield extends VpnService {
    private static volatile Shield live;
    private static final Set<String> REASONS = new HashSet<>();
    private ParcelFileDescriptor hole;

    /** Sam odczyt zgody. prepare() nie nadaje się do pytania, bo przy okazji rozłącza inny działający VPN. */
    static boolean allowed(Context c) {
        try {
            return c.getSystemService(android.app.AppOpsManager.class).unsafeCheckOpNoThrow("android:activate_vpn",
                    android.os.Process.myUid(), c.getPackageName()) == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static Intent ask(Context c) {
        try {
            return allowed(c) || otherVpn(c) ? null : prepare(c);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static boolean running() { return live != null && live.hole != null; }

    /** Czy inna apka trzyma teraz VPN. Nie wyrzucamy go, bo użytkownik mógł go włączyć dla bezpieczeństwa. */
    static boolean otherVpn(Context c) {
        android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
        for (android.net.Network n : cm.getAllNetworks()) {
            android.net.NetworkCapabilities k = cm.getNetworkCapabilities(n);
            if (k != null && k.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return !running();
        }
        return false;
    }

    /** reason: "gra" albo "sen". Tarcza działa, dopóki choć jeden powód trwa. */
    static synchronized boolean raise(Context c, String reason) {
        if (REASONS.contains(reason) && running()) return true;
        // Kolejność ważna: prepare() odebrałoby połączenie innemu VPN-owi, więc najpierw sprawdzamy, czy taki działa.
        if (otherVpn(c) || !allowed(c)) return false;
        try {
            if (prepare(c.getApplicationContext()) != null) return false;
        } catch (RuntimeException e) {
            return false;
        }
        REASONS.add(reason);
        try {
            c.startService(new Intent(c, Shield.class));
            return true;
        } catch (RuntimeException e) {
            REASONS.remove(reason);
            return false;
        }
    }

    /** Nigdy nie bierzemy blokady usługi, trzymając blokadę klasy, i nie robimy tego na głównym wątku. */
    static void drop(Context c, String reason) {
        Shield s;
        synchronized (Shield.class) {
            if (!REASONS.remove(reason)) return;
            s = live;
        }
        if (s != null) Link.POOL.execute(s::sync);
    }

    /** Doprowadza tarczę do stanu zgodnego z aktualnymi powodami. */
    private synchronized void sync() {
        boolean none;
        synchronized (Shield.class) { none = REASONS.isEmpty(); }
        if (none) close(); else open();
    }

    @Override
    public void onCreate() { live = this; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        // Zawsze włączony VPN z ustawień systemu uruchomiłby nas bez powodu. Wtedy niczego nie blokujemy.
        Link.POOL.execute(this::sync);
        return START_NOT_STICKY; // po ubiciu internet ma działać, a nie zostać odcięty
    }

    private synchronized void open() {
        boolean sleep;
        synchronized (Shield.class) {
            if (REASONS.isEmpty()) return;
            sleep = !REASONS.contains("gra");
        }
        try {
            List<String> l = Tweaks.needless(this, sleep);
            Builder b = new Builder().setSession("Chłodnik: tarcza").addAddress("10.111.111.1", 32).addAddress("fd00:c0::1", 128)
                    .addRoute("0.0.0.0", 0).addRoute("::", 0)
                    // Pytania o adresy też mają trafić donikąd, inaczej szłyby przez LTE i budziły modem.
                    .addDnsServer("10.111.111.2").addDnsServer("fd00:c0::2").setBlocking(false);
            int n = 0;
            for (String p : l) try {
                b.addAllowedApplication(p);
                n++;
            } catch (PackageManager.NameNotFoundException ignored) { }
            if (n == 0) { close(); return; } // pusta lista oznaczałaby "wszystkie apki"
            ParcelFileDescriptor fresh = b.establish();
            if (fresh == null) { close(); return; }
            ParcelFileDescriptor old = hole;
            hole = fresh;
            if (old != null) old.close();
            boolean gone;
            synchronized (Shield.class) { gone = REASONS.isEmpty(); }
            if (gone) close(); // powód zniknął w trakcie zestawiania
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "tarcza: " + e);
            close();
        }
    }

    private synchronized void close() {
        try {
            if (hole != null) hole.close();
        } catch (Exception ignored) { }
        hole = null;
        stopSelf();
    }

    @Override
    public void onRevoke() {
        synchronized (Shield.class) { REASONS.clear(); }
        Link.POOL.execute(this::sync);
    }

    @Override
    public void onDestroy() {
        try {
            if (hole != null) hole.close();
        } catch (Exception ignored) { }
        hole = null;
        live = null;
    }
}
