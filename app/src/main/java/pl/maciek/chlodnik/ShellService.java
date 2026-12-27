package pl.maciek.chlodnik;

import android.os.Binder;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import pl.maciek.chlodnik.core.ProcSampler;

/** Działa w osobnym procesie Shizuku, z uprawnieniami powłoki. Istnieje tylko w trakcie sprawdzania. */
public class ShellService extends Binder {
    static final int SAMPLE = 1, EXEC = 2, DESTROY = 16777115;

    public ShellService() { }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == DESTROY) System.exit(0);
        if (code != SAMPLE && code != EXEC) return super.onTransact(code, data, reply, flags);
        String out;
        try {
            out = code == SAMPLE ? ProcSampler.encode(ProcSampler.sample(data.readLong()))
                                 : exec(data.createStringArray());
        } catch (Exception e) {
            out = "ERR " + e;
        }
        if (reply != null) {
            reply.writeNoException();
            reply.writeString(out);
        }
        return true;
    }

    private static String exec(String[] argv) throws Exception {
        Process p = new ProcessBuilder(argv).redirectErrorStream(true).start();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[8192];
            int n;
            // Limit chroni przed przekroczeniem rozmiaru transakcji; resztę czytamy i wyrzucamy.
            while ((n = in.read(buf)) > 0) if (b.size() < 200_000) b.write(buf, 0, n);
        }
        if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroy();
        return b.toString("UTF-8");
    }
}
