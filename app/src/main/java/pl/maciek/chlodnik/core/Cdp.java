package pl.maciek.chlodnik.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Rozmowa z przeglądarką (Chrome DevTools) nad dowolnym strumieniem: HTTP, potem WebSocket. Jeden wątek na połączenie.
 * Limitu czasu tu nie ma: kto otworzył strumień, ten go zamyka, gdy odpowiedź nie przychodzi.
 */
public final class Cdp {
    private static final int MAX = 8_000_000;
    private static final SecureRandom RND = new SecureRandom();

    private final InputStream in;
    private final OutputStream out;
    private final byte[] buf = new byte[65536];
    private int pos, end, id;
    /** Zdarzenia, które przyszły między odpowiedziami. */
    public final List<Map<String, Object>> events = new ArrayList<>();

    public Cdp(InputStream in, OutputStream out) { this.in = in; this.out = out; }

    /** Nigdy in.read() bez tablicy: w bibliotece adb zwraca ono ujemne bajty. */
    private int next() throws IOException {
        while (pos == end) {
            pos = 0;
            end = Math.max(0, in.read(buf, 0, buf.length));
            if (end == 0) throw new IOException("przeglądarka zamknęła połączenie");
        }
        return buf[pos++] & 0xFF;
    }

    private byte[] take(long n) throws IOException {
        if (n < 0 || n > MAX) throw new IOException("za długa odpowiedź");
        byte[] b = new byte[(int) n];
        for (int i = 0; i < b.length; i++) b[i] = (byte) next();
        return b;
    }

    private void send(byte[] b) throws IOException { out.write(b, 0, b.length); out.flush(); }

    /** Nagłówek odpowiedzi HTTP małymi literami. */
    private String head() throws IOException {
        StringBuilder s = new StringBuilder();
        while (s.length() < 16384) {
            s.append((char) next());
            int n = s.length();
            if (n > 3 && s.substring(n - 4).equals("\r\n\r\n")) return s.toString().toLowerCase(Locale.ROOT);
        }
        throw new IOException("zła odpowiedź przeglądarki");
    }

    /** Kilka zapytań z rzędu idzie tym samym połączeniem. */
    public String get(String path) throws IOException {
        if (!path.matches("/json/[\\w/.-]+")) throw new IOException("zły adres");
        send(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        String h = head();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\r\ncontent-length: *(\\d{1,9})").matcher(h);
        if (!m.find()) throw new IOException("zła odpowiedź przeglądarki");
        String body = new String(take(Long.parseLong(m.group(1))), StandardCharsets.UTF_8);
        if (!h.startsWith("http/1.1 200")) throw new IOException("przeglądarka odmówiła: " + h.split("\r\n")[0]);
        return body;
    }

    /** Przechodzi na WebSocket. Bez nagłówka Origin, bo przeglądarka odrzuca obce. */
    public Cdp socket(String path) throws IOException {
        if (!path.matches("/devtools/[\\w/.-]+")) throw new IOException("zły adres");
        byte[] key = new byte[16];
        RND.nextBytes(key);
        send(("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: "
                + Base64.getEncoder().encodeToString(key) + "\r\nSec-WebSocket-Version: 13\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        String h = head();
        if (!h.startsWith("http/1.1 101")) throw new IOException("przeglądarka odmówiła: " + h.split("\r\n")[0]);
        return this;
    }

    private void frame(int op, byte[] data) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0x80 | op);
        if (data.length < 126) b.write(0x80 | data.length);
        else if (data.length < 65536) { b.write(0x80 | 126); b.write(data.length >> 8); b.write(data.length); }
        else { b.write(0x80 | 127); for (int i = 7; i >= 0; i--) b.write((int) ((long) data.length >> (8 * i))); }
        byte[] mask = new byte[4];
        RND.nextBytes(mask);
        b.write(mask, 0, 4);
        for (int i = 0; i < data.length; i++) b.write(data[i] ^ mask[i & 3]);
        send(b.toByteArray());
    }

    private String message() throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        while (true) {
            int a = next(), b = next(), op = a & 15;
            long n = b & 127;
            if (n == 126) n = (long) next() << 8 | next();
            else if (n == 127) { n = 0; for (int i = 0; i < 8; i++) n = n << 8 | next(); }
            byte[] mask = (b & 128) != 0 ? take(4) : null, d = take(n);
            if (mask != null) for (int i = 0; i < d.length; i++) d[i] ^= mask[i & 3];
            if (op == 8) throw new IOException("przeglądarka zamknęła kartę");
            if (op == 9) { frame(10, d); continue; }
            if (op == 10) continue;
            all.write(d, 0, d.length);
            if (all.size() > MAX) throw new IOException("za długa odpowiedź");
            if ((a & 128) != 0) return all.toString("UTF-8");
        }
    }

    /** params to gotowy JSON albo null. Zwraca „result”, a odmowę przeglądarki zgłasza wyjątkiem. */
    public Map<String, Object> call(String method, String params) throws IOException {
        int me = ++id;
        frame(1, ("{\"id\":" + me + ",\"method\":\"" + method + "\"" + (params == null ? "" : ",\"params\":" + params) + "}").getBytes(StandardCharsets.UTF_8));
        while (true) {
            Map<String, Object> m = map(parse(message()));
            if (!m.containsKey("id")) { if (events.size() < 5000) events.add(m); continue; }
            if (num(m.get("id")) != me) continue;
            if (m.containsKey("error")) throw new IOException(method + ": " + text(map(m.get("error")).get("message")));
            return map(m.get("result"));
        }
    }

    // --- co z tego wynika ---

    /** Liczniki strony w sekundach. */
    public Map<String, Double> metrics() throws IOException {
        Map<String, Double> r = new LinkedHashMap<>();
        for (Object x : list(call("Performance.getMetrics", null).get("metrics"))) r.put(text(map(x).get("name")), num(map(x).get("value")));
        return r;
    }

    /** Praca samej strony: skrypty, układ i style. TaskDuration liczy cały proces, a w jednym bywa kilka kart. */
    public static double own(Map<String, Double> a, Map<String, Double> b) {
        double s = 0;
        for (String k : new String[]{"ScriptDuration", "V8CompileDuration", "LayoutDuration", "RecalcStyleDuration"}) s += b.getOrDefault(k, 0.0) - a.getOrDefault(k, 0.0);
        double t = b.getOrDefault("Timestamp", 0.0) - a.getOrDefault("Timestamp", 0.0);
        return t <= 0 ? 0 : Math.max(0, 100 * s / t);
    }

    /** Animacje bez końca. Zwykłe wejścia i przejścia zostawiamy, bo zatrzymane w połowie ukryłyby treść. */
    public List<String> endless() {
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> e : events) {
            if (!"Animation.animationStarted".equals(e.get("method"))) continue;
            Map<String, Object> a = map(map(e.get("params")).get("animation")), s = map(a.get("source"));
            Object n = s.get("iterations");
            String x = text(a.get("id"));
            if (!s.isEmpty() && (n == null || num(n) > 1000) && x.matches("[\\w.-]+") && !ids.contains(x)) ids.add(x);
        }
        return ids;
    }

    /** Sama nazwa strony, bez „www.” i portu; pusta dla kart bez adresu w sieci. */
    public static String host(String url) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^https?://(?:[^/@?#]*@)?(?:www\\.)?([^/:?#]+)").matcher(url);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "";
    }

    /** Tytuły w /json/list mają zamienione znaki HTML. */
    public static String plain(String t) {
        return t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
    }

    // --- JSON ---

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<>(); }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<>(); }

    public static String text(Object o) { return o instanceof String ? (String) o : ""; }

    public static double num(Object o) { return o instanceof Double ? (Double) o : 0; }

    public static Object parse(String s) throws IOException {
        Json j = new Json(s);
        try {
            Object o = j.value(0);
            j.space();
            if (j.i != s.length()) throw new IOException("zły JSON");
            return o;
        } catch (RuntimeException e) {
            throw new IOException("zły JSON", e);
        }
    }

    private static final class Json {
        final String s;
        int i;
        Json(String s) { this.s = s; }

        void space() { while (i < s.length() && " \t\r\n".indexOf(s.charAt(i)) >= 0) i++; }

        boolean eat(char c) { space(); if (s.charAt(i) != c) return false; i++; return true; }

        void need(char c) { if (!eat(c)) throw new IllegalArgumentException("brak " + c); }

        Object value(int deep) {
            if (deep > 60) throw new IllegalArgumentException("za głęboko");
            if (eat('{')) {
                Map<String, Object> m = new LinkedHashMap<>();
                if (eat('}')) return m;
                do { need('"'); String k = string(); need(':'); m.put(k, value(deep + 1)); } while (eat(','));
                need('}');
                return m;
            }
            if (eat('[')) {
                List<Object> l = new ArrayList<>();
                if (eat(']')) return l;
                do l.add(value(deep + 1)); while (eat(','));
                need(']');
                return l;
            }
            if (eat('"')) return string();
            int from = i;
            while (i < s.length() && ",]} \t\r\n".indexOf(s.charAt(i)) < 0) i++;
            String w = s.substring(from, i);
            return w.equals("true") ? Boolean.TRUE : w.equals("false") ? Boolean.FALSE : w.equals("null") ? null : (Object) Double.valueOf(w);
        }

        String string() {
            StringBuilder b = new StringBuilder();
            for (char c; (c = s.charAt(i++)) != '"'; ) {
                if (c != '\\') { b.append(c); continue; }
                c = s.charAt(i++);
                int k = "nrtbf".indexOf(c);
                if (c == 'u') { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                else b.append(k >= 0 ? "\n\r\t\b\f".charAt(k) : c);
            }
            return b.toString();
        }
    }
}
