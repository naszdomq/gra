package pl.maciek.sluchacz;

import java.io.*;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Ciągły dźwięk live'a. Po zerwaniu połączenia sam łączy się ponownie, w razie potrzeby z innym źródłem. */
final class LiveAudio implements Closeable {
    static final String NEXT = "*next";
    static long step = 1500; // skracane w testach
    /** Źródła, które urywały połączenie: ile razy i kiedy ostatnio. Trafiają na koniec kolejki, po 5 minutach dostają nową szansę. */
    private static final Map<String, long[]> WEAK = new ConcurrentHashMap<>();
    private static volatile String current = "";
    private final String target;
    private final int gen;
    private String user;
    private HttpURLConnection conn;
    private FlvAudio flv;
    private String source;
    private byte[] frame; private int pos;
    private int config = -1, fails;
    private long since, played, first;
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
        boolean answered = false; // TikTok odpowiada, więc to nie brak internetu
        if (first == 0) first = now();
        // dopóki nic naprawdę nie zagrało, wszystkie próby dzielą jeden limit czasu
        long begin = State.heard ? now() : first, offline = 0, refused = 0;
        if (since > 0) {
            if (now() - since > step * 20) { fails = 0; WEAK.remove(source); } else { weaken(source); fails = 1; }
            since = 0;
        }
        for (int round = 0; ; round++) {
            check();
            boolean had = State.heard;
            if (!had && round == 0 && now() - begin > step * 24) throw tooLong(true);
            if (round > 0) sleep(Math.min(step * (round + fails), step * (now() - begin < step * 40 ? 2 : now() - begin < step * 120 ? 6 : 14)));
            try {
                if (offline == 0) say(had ? "Łączę ponownie…" : "Łączę…");
                if (user == null) {
                    user = NEXT.equals(target) ? next() : Resolver.user(target);
                    check();
                    State.user = user;
                }
                // pierwsze podejście korzysta z adresów, które przed chwilą pobrał podgląd
                Info i = State.info;
                if (round > 0 || i == null || !user.equals(i.user) || i.age() > (had ? 600_000 : 30_000) || i.audio.isEmpty())
                    i = Resolver.smart(user, round > 0 && answered);
                check();
                answered = true;
                if (!i.live) throw Resolver.offline(user);
                if (i.locked) throw Resolver.locked();
                State.info = i;
                offline = 0; refused = 0;
                List<String> urls = new ArrayList<>(i.audio);
                urls.sort((a, b) -> Integer.compare(weak(a), weak(b)));
                int k = 0;
                for (String u : urls) {
                    check();
                    if (!had && now() - begin > step * 24) break;
                    if (k++ > 0) say("Próbuję innego źródła…");
                    try { start(u); say("Gra"); return; }
                    catch (ConfigChanged e) { throw e; }
                    catch (IOException e) { check(); last = e; drop(); weaken(key(u)); State.log("źródło " + u + ": " + e); }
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
                if (refused == 0) refused = now();
                if (!had || now() - refused > step * 40) throw e;
                last = e;
            } catch (IOException e) {
                if (!mine() || Thread.currentThread().isInterrupted()) throw e;
                last = e; State.log("próba " + (round + 1) + ": " + e);
                if (String.valueOf(e.getMessage()).startsWith("TikTok")) answered = true;
            }
            if (now() - begin > step * (had ? 1200 : 24)) throw tooLong(answered); // 30 minut, a na starcie 36 sekund
        }
    }

    private static LiveException tooLong(boolean answered) {
        return new LiveException(answered ? "Live trwa, ale TikTok nie oddaje dźwięku. Spróbuj ponownie." : "Brak połączenia. Sprawdź internet.");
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
            try { Info i = Resolver.info(u, false, false); if (i.live && !i.locked) return u; ok++; }
            catch (LiveException e) { ok++; }
            catch (IOException e) { check(); net = e; }
            sleep(step / 5);
        }
        if (ok == 0 && net != null) throw net;
        // nikogo innego nie ma: wracamy do tego, kto grał
        try { if (!State.skip.isEmpty() && Resolver.smart(State.skip, false).live) return State.skip; } catch (LiveException e) { /* też nie nadaje */ }
        throw new LiveException("Nikt inny z ulubionych teraz nie nadaje");
    }

    private static String key(String u) { return u.split("\\?")[0] + (u.contains("only_audio") ? "#a" : ""); }
    private static int weak(String u) {
        long[] w = WEAK.get(key(u));
        return w == null || now() - w[1] > 300_000 ? 0 : (int) w[0];
    }
    private static void weaken(String key) {
        if (key == null || key.isEmpty()) return;
        if (WEAK.size() > 200) WEAK.clear();
        long[] w = WEAK.get(key);
        WEAK.put(key, new long[]{w == null || now() - w[1] > 300_000 ? 1 : w[0] + 1, now()});
    }
    /** Dźwięk niby płynie, ale odtwarzacz stoi: następnym razem weź inne źródło. */
    static void blame() { weaken(current); }

    private void start(String url) throws IOException {
        conn = Resolver.open(url);
        conn.setConnectTimeout(4000); conn.setReadTimeout(6000);
        conn.setRequestProperty("Referer", "https://www.tiktok.com/");
        int code = conn.getResponseCode();
        if (code != 200) throw new IOException("kod " + code);
        if (mine()) State.sawVideo = false;
        flv = new FlvAudio(conn.getInputStream());
        byte[] f = flv.next();
        check();
        State.log("gra: " + url + (State.sawVideo ? " (z obrazem)" : ""));
        since = now(); played = 0; source = key(url); current = source;
        same();
        config = flv.config(); frame = f; pos = 0;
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
                played += flv.seconds1000();
                if (played > 3000) State.heard = true; // dopiero kilka sekund dźwięku to „już grało”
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
