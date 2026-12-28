package pl.maciek.chlodnik.core;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Rozmowa apki z modułem uprawnień, tylko wewnątrz telefonu (127.0.0.1).
 * Klucz nigdy nie jest przesyłany: obie strony podpisują jednorazową liczbę, więc inna apka
 * nie wyda polecenia ani nie podszyje się pod moduł.
 */
public final class Wire {
    static final int MAX = 4_000_000;

    static byte[] sign(byte[] key, byte[] nonce, String role, byte[] data) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        m.update(role.getBytes(StandardCharsets.UTF_8));
        m.update(nonce);
        return m.doFinal(data);
    }

    static byte[] get(DataInputStream in, int max) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > max) throw new IOException("zły rozmiar");
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    static void put(DataOutputStream out, byte[] b) throws IOException {
        out.writeInt(b.length);
        out.write(b);
    }

    public interface Handler { String handle(String[] cmd) throws Exception; }

    public static void serve(Socket s, byte[] key, Handler h) throws Exception {
        s.setSoTimeout(5000);
        DataInputStream in = new DataInputStream(s.getInputStream());
        DataOutputStream out = new DataOutputStream(s.getOutputStream());
        byte[] nonce = new byte[16];
        new SecureRandom().nextBytes(nonce);
        out.write(nonce);
        out.flush();
        byte[] cmd = get(in, 60_000), sig = get(in, 64);
        if (!MessageDigest.isEqual(sig, sign(key, nonce, "cmd", cmd))) return;
        String r;
        try {
            r = "OK\n" + h.handle(new String(cmd, StandardCharsets.UTF_8).split("\n", -1));
        } catch (Exception e) {
            r = "ERR\n" + e.getMessage();
        }
        byte[] body = r.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        put(d, body);
        put(d, sign(key, nonce, "odp", body));
        out.write(b.toByteArray());
        out.flush();
    }

    public static String call(int port, byte[] key, int timeout, String... cmd) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), port), 1500);
            s.setSoTimeout(timeout);
            DataInputStream in = new DataInputStream(s.getInputStream());
            DataOutputStream out = new DataOutputStream(s.getOutputStream());
            byte[] nonce = new byte[16];
            in.readFully(nonce);
            byte[] c = String.join("\n", cmd).getBytes(StandardCharsets.UTF_8);
            put(out, c);
            put(out, sign(key, nonce, "cmd", c));
            out.flush();
            byte[] body = get(in, MAX), sig = get(in, 64);
            if (!MessageDigest.isEqual(sig, sign(key, nonce, "odp", body))) throw new IOException("obcy moduł");
            String r = new String(body, StandardCharsets.UTF_8);
            if (r.startsWith("ERR\n")) throw new IOException(r.substring(4));
            return r.substring(3);
        }
    }

    public static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }

    public static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }
}
