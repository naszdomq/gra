package pl.maciek.chlodnik;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Jedno krótkie połączenie z Shizuku. Zamykane od razu po użyciu, żeby nic nie wisiało w tle. */
final class Shell implements AutoCloseable {
    private final Shizuku.UserServiceArgs args;
    private final ServiceConnection conn;
    private volatile IBinder binder;

    static boolean ready() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Wołać tylko z wątku roboczego. */
    Shell(Context c) throws Exception {
        args = new Shizuku.UserServiceArgs(new ComponentName(c.getPackageName(), ShellService.class.getName()))
                .daemon(false).processNameSuffix("shell").tag("chlodnik").version(1);
        CountDownLatch l = new CountDownLatch(1);
        conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder b) { binder = b; l.countDown(); }
            @Override public void onServiceDisconnected(ComponentName n) { binder = null; }
        };
        Shizuku.bindUserService(args, conn);
        if (!l.await(12, TimeUnit.SECONDS) || binder == null) {
            close();
            throw new Exception("Shizuku nie odpowiada");
        }
    }

    private interface Writer { void write(Parcel p); }

    private String call(int code, Writer w) throws Exception {
        IBinder b = binder;
        if (b == null) throw new Exception("Shizuku rozłączone");
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            w.write(d);
            b.transact(code, d, r, 0);
            r.readException();
            String s = r.readString();
            if (s == null || s.startsWith("ERR ")) throw new Exception(s);
            return s;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    String sample(long ms) throws Exception { return call(ShellService.SAMPLE, p -> p.writeLong(ms)); }

    String exec(String... argv) throws Exception { return call(ShellService.EXEC, p -> p.writeStringArray(argv)); }

    @Override
    public void close() {
        try {
            Shizuku.unbindUserService(args, conn, true);
        } catch (Throwable ignored) { }
    }
}
