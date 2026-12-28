package pl.maciek.sluchacz;

import java.io.*;
import java.net.HttpURLConnection;
import java.util.List;

/** Ciągły dźwięk live'a. Po zerwaniu połączenia sam łączy się ponownie. */
final class LiveAudio implements Closeable {
    static long step = 1500; // skracane w testach
    private final String target;
    private String user;
    private HttpURLConnection conn;
    private FlvAudio flv;
    private byte[] frame; private int pos;
    private int config = -1;
    private volatile boolean closed;

    LiveAudio(String target) { this.target = target; }
    String user() { return user; }

    void open() throws IOException { connect(); }

    private void connect() throws IOException {
        IOException last = null;
        int answered = 0;
        for (int t = 0; t < 40; t++) {
            if (closed) throw new InterruptedIOException();
            if (t > 0) sleep(Math.min(step * t, step * 10));
            try {
                State.status = t == 0 && config < 0 ? "Łączę…" : "Łączę ponownie…";
                if (user == null) { user = Resolver.user(target); State.user = user; State.log("nick: " + user); }
                List<String> urls = Resolver.streams(user);
                answered++;
                for (String u : urls) {
                    if (closed) throw new InterruptedIOException();
                    try { start(u); State.status = "Gra"; return; }
                    catch (ConfigChanged e) { throw e; }
                    catch (IOException e) { last = e; drop(); State.log("strumień " + u + ": " + e); }
                }
            } catch (ConfigChanged e) { State.log("zmiana formatu dźwięku"); throw e;
            } catch (LiveException e) { State.log(e.getMessage()); throw e;
            } catch (InterruptedIOException e) {
                if (closed || Thread.currentThread().isInterrupted()) throw e;
                last = e; State.log("czas minął: " + e);
            } catch (IOException e) {
                last = e; State.log("próba " + (t + 1) + ": " + e);
                String m = String.valueOf(e.getMessage());
                if (m.startsWith("TikTok")) answered++;
            }
            if (answered >= 5) break; // internet działa, ale TikTok konsekwentnie nie daje dźwięku
        }
        throw new LiveException(answered >= 5
                ? "TikTok nie wydał dźwięku. Wyślij raport Claude'owi."
                : "Brak połączenia z internetem" + (last == null ? "" : " lub TikTokiem"));
    }

    private void start(String url) throws IOException {
        conn = Resolver.open(url);
        conn.setRequestProperty("Referer", "https://www.tiktok.com/");
        int code = conn.getResponseCode();
        if (code != 200) throw new IOException("kod " + code);
        State.sawVideo = false;
        flv = new FlvAudio(conn.getInputStream());
        byte[] f = flv.next();
        State.log("gra: " + url);
        if (config >= 0 && config != flv.config()) { config = flv.config(); drop(); throw new ConfigChanged(); }
        config = flv.config(); frame = f; pos = 0;
    }

    int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        while (frame == null || pos == frame.length) {
            if (closed) throw new InterruptedIOException();
            try {
                if (flv == null) throw new EOFException();
                frame = flv.next(); pos = 0;
            } catch (IOException e) {
                if (closed) throw e;
                State.log("przerwa: " + e);
                drop(); frame = null;
                connect();
            }
        }
        int n = Math.min(len, frame.length - pos);
        System.arraycopy(frame, pos, b, off, n);
        pos += n;
        return n;
    }

    private void sleep(long ms) throws IOException {
        try { Thread.sleep(ms); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new InterruptedIOException(); }
    }
    private void drop() { flv = null; HttpURLConnection c = conn; conn = null; if (c != null) c.disconnect(); }
    @Override public void close() { closed = true; drop(); }

    /** Dźwięk po przerwie ma inny format, więc odtwarzacz musi zacząć od nowa. */
    static final class ConfigChanged extends IOException { }
}
