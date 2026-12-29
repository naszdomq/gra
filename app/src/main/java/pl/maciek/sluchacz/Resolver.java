package pl.maciek.sluchacz;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Zamienia nick lub link na adresy strumienia. Bez logowania. */
final class Resolver {
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    static String base = "https://www.tiktok.com", webcast = "https://webcast.tiktok.com"; // podmieniane w testach
    private static final Pattern AT = Pattern.compile("tiktok\\.com/@([\\w.]+)");
    private static final Pattern NICK = Pattern.compile("@?([\\w.]{2,30})");
    private static final Pattern URL_ = Pattern.compile("https?://\\S+");
    /** Ciasteczka zalogowanego konta; puste, gdy ktoś się nie zalogował. */
    interface Cookies { String get(); }
    static volatile Cookies cookies = () -> null;
    static { CookieHandler.setDefault(new CookieManager()); }

    /** Nick wprost z tekstu albo null, gdy trzeba rozwinąć krótki link. */
    static String userFromText(String t) {
        Matcher m = AT.matcher(t);
        if (m.find()) return m.group(1);
        m = NICK.matcher(t.trim());
        return m.matches() ? m.group(1) : null;
    }

    static String user(String text) throws IOException {
        String u = userFromText(text);
        if (u != null) return u;
        Matcher m = URL_.matcher(text);
        if (!m.find()) throw new LiveException("To nie wygląda na nick ani link z TikToka");
        String url = m.group().replaceFirst("^http:", "https:");
        for (int hop = 0; hop < 8; hop++) {
            URL x;
            try { x = new URL(url); } catch (MalformedURLException e) { throw new LiveException("Nieprawidłowy link"); }
            String h = x.getHost().toLowerCase(Locale.ROOT);
            if (!x.getProtocol().equals("https") || !(h.equals("tiktok.com") || h.endsWith(".tiktok.com")))
                throw new LiveException("To nie jest link z TikToka");
            HttpURLConnection c = open(url);
            c.setInstanceFollowRedirects(false);
            try {
                int code = c.getResponseCode();
                State.log("link " + url + " -> " + code);
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    url = new URL(x, c.getHeaderField("Location")).toString().replaceFirst("^http:", "https:");
                    m = AT.matcher(URLDecoder.decode(url.replace("+", "%2B").replaceAll("%(?![0-9a-fA-F]{2})", "%25"), "UTF-8"));
                    if (m.find()) return m.group(1);
                    continue;
                }
                if (code != 200) throw new IOException("Link: błąd " + code);
                m = Pattern.compile("tiktok\\.com/@([\\w.]+)/live|\"uniqueId\":\"([\\w.]+)\"").matcher(text(c).replace("\\u002F", "/").replace("\\/", "/"));
                if (m.find()) return m.group(1) != null ? m.group(1) : m.group(2);
                break;
            } finally { c.disconnect(); }
        }
        throw new LiveException("Nie udało się odczytać nicku z linku. Wpisz nick ręcznie.");
    }

    /** Adresy od najlżejszego. Rzuca LiveException, gdy twórca nie nadaje. */
    static List<String> streams(String user, Info[] about) throws IOException {
        String page = base + "/@" + URLEncoder.encode(user, "UTF-8") + "/live";
        List<String> out = new ArrayList<>();
        Object room = null; Long status = null; IOException net = null;
        try {
            Object j = Json.parse(get(api(user), page, true));
            State.log("api: kod=" + Json.get(j, "statusCode") + " " + Json.get(j, "message"));
            if (String.valueOf(Json.get(j, "message")).contains("user_not_found"))
                throw new LiveException("Nie ma takiego nicku: @" + user);
            room = Json.get(j, "data", "user", "roomId");
            if (about != null) about[0] = info(j, user);
            status = num(Json.get(j, "data", "liveRoom", "status"));
            State.log("api: status=" + status);
            if (status != null && status == 4) throw offline(user);
            collect(j, out);
        } catch (LiveException e) { throw e;
        } catch (IOException e) { net = e; State.log("api: " + e);
        } catch (IllegalArgumentException e) { State.log("api: odpowiedź to nie JSON"); }

        if (out.isEmpty()) try {
            String html = get(page, base + "/", true);
            Matcher m = Pattern.compile("<script[^>]*application/json[^>]*>(.*?)</script>", Pattern.DOTALL).matcher(html);
            while (m.find()) try {
                Object j = Json.parse(m.group(1));
                Object lr = Json.get(j, "LiveRoom", "liveRoomUserInfo");
                if (status == null) status = num(Json.get(lr, "liveRoom", "status"));
                if (room == null || room.equals("")) room = Json.get(lr, "user", "roomId");
                collect(lr != null ? lr : j, out);
            } catch (IllegalArgumentException e) { /* inny skrypt na stronie */ }
            State.log("strona: status=" + status + " adresów=" + out.size());
            if (status != null && status == 4) throw offline(user);
        } catch (LiveException e) { throw e;
        } catch (IOException e) { net = e; State.log("strona: " + e); }

        if (out.isEmpty() && room != null && !room.equals("")) try {
            Object j = Json.parse(get(webcast + "/webcast/room/info/?aid=1988&room_id=" + room, page, true));
            Long st = num(Json.get(j, "data", "status"));
            State.log("pokój: kod=" + Json.get(j, "status_code") + " status=" + st);
            if (st != null && st == 4) throw offline(user);
            if (st != null) status = st;
            collect(j, out);
        } catch (LiveException e) { throw e;
        } catch (IOException e) { net = e; State.log("pokój: " + e);
        } catch (IllegalArgumentException e) { State.log("pokój: odpowiedź to nie JSON"); }

        if (!out.isEmpty()) { State.log("adresów: " + out.size()); return out; }
        if (status != null && status == 2)
            throw new LiveException(cookies.get() == null
                    ? "Ten live jest chroniony (np. 18+). Zaloguj się i spróbuj ponownie."
                    : "TikTok nie udostępnił tego live'a Twojemu kontu");
        if (net != null) throw net;
        throw new IOException("TikTok nie podał adresu live'a");
    }

    private static String api(String user) throws IOException {
        return base + "/api-live/user/room?aid=1988&sourceType=54&staleTime=600000&uniqueId="
                + URLEncoder.encode(user.toLowerCase(Locale.ROOT), "UTF-8");
    }
    /** Szybki podgląd jednym zapytaniem, bez konta. */
    static Info info(String user) throws IOException {
        Object j;
        try { j = Json.parse(get(api(user), base + "/@" + URLEncoder.encode(user, "UTF-8") + "/live", false)); }
        catch (IllegalArgumentException e) { throw new IOException("TikTok odpowiedział czymś dziwnym"); }
        if (String.valueOf(Json.get(j, "message")).contains("user_not_found"))
            throw new LiveException("Nie ma takiego nicku: @" + user);
        if (Json.get(j, "data") == null) throw new IOException("TikTok nie podał danych");
        return info(j, user);
    }
    private static String str(Object o) { return o instanceof String ? (String) o : ""; }
    private static Info info(Object j, String user) {
        Info n = new Info();
        Object u = Json.get(j, "data", "user"), l = Json.get(j, "data", "liveRoom");
        n.user = user;
        n.nick = str(Json.get(u, "nickname"));
        n.avatar = str(Json.get(u, "avatarMedium"));
        if (n.avatar.isEmpty()) n.avatar = str(Json.get(u, "avatarThumb"));
        n.title = str(Json.get(l, "title")).trim();
        n.cover = str(Json.get(l, "coverUrl"));
        Long st = num(Json.get(l, "status")), v = num(Json.get(l, "liveRoomStats", "userCount")), t = num(Json.get(l, "startTime"));
        n.live = st != null && st == 2; n.viewers = v == null ? 0 : v; n.since = t == null ? 0 : t;
        try { // obraz do podglądu: najlżejszy w H.264, bo tylko taki czyta odtwarzacz FLV
            Object d = Json.get(Json.parse(str(Json.get(l, "streamData", "pull_data", "stream_data"))), "data");
            for (String q : new String[]{"ld", "sd", "hd", "uhd", "origin"}) {
                String f = str(Json.get(d, q, "main", "flv"));
                if (f.isEmpty() || str(Json.get(d, q, "main", "sdk_params")).contains("h265")) continue;
                n.video = base.startsWith("https") ? f.replaceFirst("^http:", "https:") : f; break;
            }
        } catch (IllegalArgumentException e) { /* bez obrazu */ }
        return n;
    }

    private static LiveException offline(String u) { return new LiveException.Offline("@" + u + " teraz nie nadaje"); }
    private static Long num(Object o) { return o instanceof Number ? (Long) ((Number) o).longValue() : null; }

    private static void collect(Object j, List<String> out) {
        List<String> audio = new ArrayList<>();
        TreeMap<Long, String> spare = new TreeMap<>(), byRate = new TreeMap<>();
        List<Object> found = new ArrayList<>();
        Json.find(j, "stream_data", found);
        for (Object f : found) {
            if (!(f instanceof String) || ((String) f).isEmpty()) continue;
            Object data;
            try { data = Json.get(Json.parse((String) f), "data"); } catch (IllegalArgumentException e) { continue; }
            if (!(data instanceof Map)) continue;
            for (Map.Entry<?, ?> q : ((Map<?, ?>) data).entrySet()) {
                Object flv = Json.get(q.getValue(), "main", "flv");
                if (!(flv instanceof String) || ((String) flv).isEmpty()) continue;
                String two = str(Json.get(q.getValue(), "backup", "flv"));
                if ("ao".equals(q.getKey())) { audio.add((String) flv); if (!two.isEmpty()) audio.add(two); continue; }
                int r = Arrays.asList("ld", "sd", "hd", "uhd", "origin").indexOf(q.getKey());
                long rate = 1_000_000L * (r < 0 ? 5 : r + 1);
                try {
                    Long v = num(Json.get(Json.parse(String.valueOf(Json.get(q.getValue(), "main", "sdk_params"))), "vbitrate"));
                    if (v != null && v > 0) rate = v;
                } catch (IllegalArgumentException e) { /* brak danych o jakości */ }
                while (byRate.containsKey(rate)) rate++;
                byRate.put(rate, (String) flv);
                if (!two.isEmpty()) spare.put(rate, two);
            }
        }
        for (String u : audio) add(out, u);
        // prośba o wersję bez obrazu; jeśli serwer odmówi, próbowany jest zwykły adres
        if (audio.isEmpty() && !byRate.isEmpty()) {
            String u = byRate.firstEntry().getValue();
            add(out, u + (u.contains("?") ? "&" : "?") + "only_audio=1");
        }
        for (Map.Entry<Long, String> e : byRate.entrySet()) {
            add(out, e.getValue());
            if (spare.containsKey(e.getKey())) add(out, spare.get(e.getKey()));
        }
        found.clear();
        Json.find(j, "flv_pull_url", found);
        for (Object f : found) if (f instanceof Map) {
            List<Object> v = new ArrayList<>(((Map<?, ?>) f).values());
            Collections.reverse(v);
            for (Object u : v) if (u instanceof String && !((String) u).isEmpty()) add(out, (String) u);
        }
    }
    private static void add(List<String> out, String u) {
        if (base.startsWith("https")) u = u.replaceFirst("^http:", "https:");
        if (!out.contains(u)) out.add(u);
    }

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "pl-PL,pl;q=0.9,en;q=0.8");
        return c;
    }
    private static String get(String url, String referer, boolean account) throws IOException {
        HttpURLConnection c = open(url);
        c.setRequestProperty("Referer", referer);
        // sesja trafia tylko do TikToka, nigdy do serwerów strumienia ani pod inne adresy
        String ck = account && (url.startsWith(base + "/") || url.startsWith(webcast + "/")) ? cookies.get() : null;
        if (ck != null && !ck.isEmpty()) { c.setInstanceFollowRedirects(false); c.setRequestProperty("Cookie", ck); }
        try {
            int code = c.getResponseCode();
            State.log(url + " -> " + code);
            if (code != 200) throw new IOException("TikTok odpowiedział kodem " + code);
            return text(c);
        } finally { c.disconnect(); }
    }
    private static String text(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 12_000_000) throw new IOException("za duża odpowiedź"); }
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    private Resolver() {}
}
