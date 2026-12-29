package pl.maciek.sluchacz;

import java.io.*;
import java.net.HttpURLConnection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Ciągły dźwięk live'a. Po zerwaniu połączenia sam łączy się ponownie. */
final class LiveAudio implements Closeable {
    static final String NEXT = "*next";
    static long step = 1500; // skracane w testach
    /** Źródła, które urywały połączenie po chwili; trafiają na koniec kolejki. */
    private static final Map<String, Integer> WEAK = new ConcurrentHashMap<>();
    private final String target;
    private final int gen;
    private String user;
    private HttpURLConnection conn;
    private FlvAudio flv;
    private String source;
    private byte[] frame; private int pos;
    private int config = -1, fails;
    private long since;
    private volatile boolean closed;

    LiveAudio(String target, int gen) { this.target = target; this.gen = gen; }
    LiveAudio(String target) { this(target, State.gen.get()); }

    void open() throws IOException { connect(); }

    /** Fałsz, gdy użytkownik włączył już coś innego. */
    private boolean mine() { return !closed && gen == State.gen.get(); }
    private void check() throws IOException { if (!mine()) throw new InterruptedIOException("nieaktualne"); }
    private void say(String s) { if (mine()) State.say(s, false); }
    private static long now() { return System.nanoTime() / 1_000_000; }

    private void connect() throws IOException {
        IOException last = null;
        int answered = 0;
        long begin = now(), offline = 0;
        // krótkie, urywane połączenia liczą się jako porażki, żeby nie pukać do TikToka bez przerwy
        if (since > 0) {
            if (now() - since > step * 20) { fails = 0; WEAK.remove(source); }
            else { if (WEAK.size() > 200) WEAK.clear(); WEAK.merge(source, 1, Integer::sum); fails = Math.max(0, WEAK.get(source) - 1); }
            since = 0;
        }
        while (true) {
            check();
            if (fails > 0) sleep(Math.min(step * fails, step * 10));
            fails++;
            boolean had = State.heard;
            try {
                if (offline == 0) say(had ? "Łączę ponownie…" : "Łączę…");
                if (user == null) {
                    user = NEXT.equals(target) ? next() : Resolver.user(target);
                    check();
                    State.user = user; State.log("nick: " + user);
                }
                Info[] about = new Info[1];
                List<String> urls = Resolver.streams(user, about);
                check();
                if (about[0] != null) State.info = about[0];
                answered++;
                urls.sort((a, b) -> Integer.compare(weak(a), weak(b)));
                for (String u : urls) {
                    check();
                    try { start(u); say("Gra"); return; }
                    catch (ConfigChanged e) { throw e; }
                    catch (IOException e) { check(); last = e; drop(); WEAK.merge(key(u), 1, Integer::sum); State.log("strumień " + u + ": " + e); }
                }
            } catch (ConfigChanged e) { State.log("zmiana formatu dźwięku"); throw e;
            } catch (LiveException.Offline e) {
                // zerwany live często wraca, więc jeszcze chwilę czekamy
                if (!had) { State.log(e.getMessage()); throw e; }
                if (offline == 0) offline = now();
                if (now() - offline > step * 120) { State.log("koniec live'a"); throw e; }
                say("Live się przerwał. Czekam, może wróci…"); last = e;
            } catch (LiveException e) {
                State.log(e.getMessage());
                if (!had) throw e;
                last = e;
            } catch (IOException e) {
                if (!mine() || Thread.currentThread().isInterrupted()) throw e;
                last = e; State.log("próba " + fails + ": " + e);
                if (String.valueOf(e.getMessage()).startsWith("TikTok")) answered++;
            }
            long took = now() - begin;
            if (!had && answered >= 5) throw new LiveException("TikTok nie wydał dźwięku. Wyślij raport Claude'owi.");
            if (took > step * (had ? 1200 : 120)) // 30 minut albo 3 minuty
                throw new LiveException("Brak połączenia z internetem" + (last == null ? "" : " lub TikTokiem"));
        }
    }

    /** Pierwszy ulubiony, który teraz nadaje, licząc od następnego po ostatnio słuchanym. */
    private String next() throws IOException {
        say("Szukam, kto z ulubionych nadaje…");
        List<String> l = State.favs;
        int at = l.indexOf(State.skip), n = l.size();
        IOException net = null; int ok = 0;
        for (int k = 1; k <= n; k++) {
            String u = l.get(((at + k) % n + n) % n);
            if (u.equals(State.skip)) continue;
            check();
            try { if (Resolver.info(u).live) return u; ok++; }
            catch (LiveException e) { ok++; }
            catch (IOException e) { check(); net = e; }
            sleep(step / 5);
        }
        if (ok == 0 && net != null) throw net;
        // nikogo innego nie ma: wracamy do tego, kto grał
        try { if (!State.skip.isEmpty() && Resolver.info(State.skip).live) return State.skip; } catch (LiveException e) { /* też nie nadaje */ }
        throw new LiveException("Nikt inny z ulubionych teraz nie nadaje");
    }

    private static String key(String u) { return u.split("\\?")[0] + (u.contains("only_audio") ? "#a" : ""); }
    private static int weak(String u) { return WEAK.getOrDefault(key(u), 0); }

    private void start(String url) throws IOException {
        conn = Resolver.open(url);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Referer", "https://www.tiktok.com/");
        int code = conn.getResponseCode();
        if (code != 200) throw new IOException("kod " + code);
        if (mine()) State.sawVideo = false;
        flv = new FlvAudio(conn.getInputStream());
        byte[] f = flv.next();
        check();
        State.log("gra: " + url);
        since = now(); source = key(url);
        same();
        config = flv.config(); frame = f; pos = 0;
        State.heard = true;
    }
    private void same() throws IOException {
        if (config >= 0 && config != flv.config()) { drop(); throw new ConfigChanged(); }
    }

    int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        while (frame == null || pos == frame.length) {
            check();
            try {
                if (flv == null) throw new EOFException();
                frame = flv.next(); pos = 0;
                same();
            } catch (ConfigChanged e) { throw e;
            } catch (IOException e) {
                check();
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
        check();
    }
    private void drop() { flv = null; HttpURLConnection c = conn; conn = null; if (c != null) c.disconnect(); }
    @Override public void close() { closed = true; drop(); }

    /** Dźwięk ma nagle inny format, więc odtwarzacz musi zacząć od nowa. */
    static final class ConfigChanged extends IOException { }
}
