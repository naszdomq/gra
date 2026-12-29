package pl.maciek.sluchacz;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.*;

/** Zamienia nick lub link na wiadomości o live'ie i adresy strumienia. */
final class Resolver {
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    static String base = "https://www.tiktok.com", webcast = "https://webcast.tiktok.com"; // podmieniane w testach
    private static final Pattern AT = Pattern.compile("tiktok\\.com/@([\\w.]+)");
    private static final Pattern NICK = Pattern.compile("@?([\\w.]{2,30})");
    private static final Pattern URL_ = Pattern.compile("https?://\\S+");
    /** Ciasteczka zalogowanego konta; null, gdy ktoś się nie zalogował. */
    interface Cookies { String get(); }
    static volatile Cookies cookies = () -> null;
    /** Zapytania z kontem omijają wspólny słoik, żeby sesja nie trafiła do zapytań bez konta. */
    private static final ThreadLocal<Boolean> ACCOUNT = new ThreadLocal<>();
    static final CookieManager JAR = new CookieManager() {
        @Override public Map<String, List<String>> get(URI u, Map<String, List<String>> h) throws IOException {
            return ACCOUNT.get() != null ? Collections.emptyMap() : super.get(u, h);
        }
        @Override public void put(URI u, Map<String, List<String>> h) throws IOException { if (ACCOUNT.get() == null) super.put(u, h); }
    };
    static { CookieHandler.setDefault(JAR); }

    /** Strumienie, które otworzyła strona TikToka zalogowana na telefonie: nick, adres, czas. Tylko w pamięci. */
    private static final Map<String, Object[]> SEEN = new ConcurrentHashMap<>();
    private static final Pattern CDN = Pattern.compile("([\\w-]+\\.)+(tiktokcdn(-us|-eu)?\\.com|tiktokv\\.(com|eu|us)|ttlivecdn\\.com)");
    static boolean seen(String user, String url) {
        try {
            URL u = new URL(url);
            if (!u.getProtocol().equals("https") || !u.getPath().endsWith(".flv") || !CDN.matcher(u.getHost().toLowerCase(Locale.ROOT)).matches()) return false;
        } catch (MalformedURLException e) { return false; }
        SEEN.put(user.toLowerCase(Locale.ROOT), new Object[]{url, System.nanoTime()});
        return true;
    }
    static String seen(String user) {
        Object[] o = SEEN.get(user.toLowerCase(Locale.ROOT));
        return o == null || System.nanoTime() - (Long) o[1] > 2 * 3600_000_000_000L ? null : (String) o[0];
    }
    static void forget() { SEEN.clear(); JAR.getCookieStore().removeAll(); }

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
        if (!m.find()) throw new LiveException("To nie wygląda na nick ani link z TikToka.");
        String url = m.group().replaceFirst("^http:", "https:");
        for (int hop = 0; hop < 8; hop++) {
            URL x;
            try { x = new URL(url); } catch (MalformedURLException e) { throw new LiveException("Ten link jest uszkodzony."); }
            String h = x.getHost().toLowerCase(Locale.ROOT);
            if (!x.getProtocol().equals("https") || !(h.equals("tiktok.com") || h.endsWith(".tiktok.com")))
                throw new LiveException("To nie jest link z TikToka.");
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

    static LiveException locked() {
        return new LiveException.Locked(cookies.get() == null || State.relogin
                ? "Ten live jest z ograniczeniem (18+ lub prywatny). Zaloguj się kontem, które może go oglądać."
                : "TikTok nie wpuścił tego konta. Prywatny: konto musi być zaakceptowanym obserwującym. 18+: konto osoby dorosłej, z wyłączonym trybem ograniczonym. Czasem to chwilowe, spróbuj za kilka minut.");
    }
    static LiveException offline(String u) { return new LiveException.Offline("@" + u + " teraz nie nadaje"); }

    /**
     * Wszystko o live'ie.
     * account: zapytaj też jako zalogowany użytkownik. deep: sprawdź również stronę i pokój, nawet gdy są już adresy.
     */
    static Info info(String user, boolean account, boolean deep) throws IOException {
        String page = base + "/@" + URLEncoder.encode(user, "UTF-8") + "/live";
        boolean me = account && cookies.get() != null;
        Info n = null; IOException net = null; Long st = null;
        for (int k = me ? 0 : 1; k < 2; k++) try {
            Object j = Json.parse(get(base + "/api-live/user/room?aid=1988&sourceType=54&staleTime=600000&uniqueId="
                    + URLEncoder.encode(user.toLowerCase(Locale.ROOT), "UTF-8"), page, k == 0));
            if (String.valueOf(Json.get(j, "message")).contains("user_not_found"))
                throw new LiveException("Nie ma takiego nicku: @" + user);
            if (Json.get(j, "data") == null) {
                State.log("api: statusCode=" + Json.get(j, "statusCode") + " message=" + Json.get(j, "message"));
                throw new IOException("TikTok nie podał danych o @" + user + ". Sprawdź nick. Jeśli jest dobry, spróbuj za kilka minut.");
            }
            if (k == 0) State.relogin = false;
            n = new Info(); n.user = user;
            Object u = Json.get(j, "data", "user"), l = Json.get(j, "data", "liveRoom");
            n.nick = str(Json.get(u, "nickname"));
            n.avatar = str(Json.get(u, "avatarMedium"));
            if (n.avatar.isEmpty()) n.avatar = str(Json.get(u, "avatarThumb"));
            n.secret = Boolean.TRUE.equals(Json.get(u, "secret"));
            n.room = roomId(Json.get(u, "roomId"));
            n.title = str(Json.get(l, "title")).trim();
            n.cover = str(Json.get(l, "coverUrl"));
            st = num(Json.get(l, "status"));
            Long v = num(Json.get(l, "liveRoomStats", "userCount")), t = num(Json.get(l, "startTime"));
            n.viewers = v == null ? 0 : v; n.since = t == null ? 0 : t;
            collect(l, n);
            State.log("api" + (k == 0 ? " z kontem" : "") + ": status=" + st + " adresów=" + n.audio.size());
            break;
        } catch (LiveException e) { throw e;
        } catch (IOException e) { net = e; State.log("api: " + e); if (k == 0 && expired(e)) State.relogin = true;
        } catch (IllegalArgumentException e) { net = new IOException("TikTok odpowiedział czymś dziwnym"); State.log("api: to nie JSON"); }

        boolean known = n != null, off = known && (st == null || st == 4);
        if (!known) { n = new Info(); n.user = user; }
        // strona live'a: gdy api zawiodło albo nie dało adresów
        if (deep || (!off && n.audio.isEmpty())) try {
            Matcher m = Pattern.compile("<script[^>]*application/json[^>]*>(.*?)</script>", Pattern.DOTALL).matcher(get(page, base + "/", me));
            boolean found = false;
            while (m.find()) try {
                Object lr = Json.get(Json.parse(m.group(1)), "LiveRoom", "liveRoomUserInfo");
                if (lr == null) continue;
                known = true; found = true;
                if (st == null) st = num(Json.get(lr, "liveRoom", "status"));
                if (n.room.isEmpty()) n.room = roomId(Json.get(lr, "user", "roomId"));
                if (n.nick.isEmpty()) n.nick = str(Json.get(lr, "user", "nickname"));
                if (n.title.isEmpty()) n.title = str(Json.get(lr, "liveRoom", "title")).trim();
                collect(Json.get(lr, "liveRoom"), n);
            } catch (IllegalArgumentException e) { /* inny skrypt na stronie */ }
            if (!found) State.log("strona: brak danych o live'ie");
            State.log("strona: status=" + st + " adresów=" + n.audio.size());
            off = known && (st == null || st == 4);
        } catch (IOException e) { if (net == null) net = e; State.log("strona: " + e); }

        // pokój: jedyne miejsce, które przy koncie z dostępem oddaje live'y 18+ i prywatne
        if (!n.room.isEmpty() && (deep || (!off && n.audio.isEmpty()) || (off && me))) try {
            Object r = Json.parse(get(webcast + "/webcast/room/info/?aid=1988&room_id=" + n.room, page, me)), d = Json.get(r, "data");
            Long s = num(Json.get(d, "status")), refusal = num(Json.get(r, "status_code"));
            State.log("pokój" + (me ? " z kontem" : "") + ": status=" + s + " kod=" + refusal);
            if (s == null && st == null && refusal != null && refusal == 4003110) { known = true; st = 2L; } // trwa, ale nie dla każdego
            if (s != null) {
                known = true; st = s;
                if (s == 2) {
                    if (n.title.isEmpty()) n.title = str(Json.get(d, "title")).trim();
                    if (n.cover.isEmpty()) n.cover = first(Json.get(d, "cover", "url_list"));
                    if (n.nick.isEmpty()) n.nick = str(Json.get(d, "owner", "nickname"));
                    if (n.avatar.isEmpty()) n.avatar = first(Json.get(d, "owner", "avatar_thumb", "url_list"));
                    Long v = num(Json.get(d, "user_count")), t = num(Json.get(d, "create_time"));
                    if (n.viewers == 0 && v != null) n.viewers = v;
                    if (n.since == 0 && t != null) n.since = t;
                    collect(d, n);
                }
            }
        } catch (IOException e) { if (net == null) net = e; State.log("pokój: " + e);
        } catch (IllegalArgumentException e) { State.log("pokój: to nie JSON"); }

        String own = seen(user);
        if (own != null && (st == null || st != 4 || n.secret)) { add(n.audio, own); if (n.video.isEmpty()) add(n.video, own); st = 2L; known = true; }
        if (!known) throw net != null ? net : new IOException("TikTok nie podał danych o @" + user + ". Spróbuj za kilka minut.");
        n.live = st != null && st == 2;
        n.locked = n.live && n.audio.isEmpty();
        return n;
    }

    /** Najpierw bez konta; z kontem tylko wtedy, gdy live jest z ograniczeniem albo to Twój własny. */
    static Info smart(String user, boolean deep) throws IOException {
        boolean me = cookies.get() != null, mine = user.equalsIgnoreCase(State.own);
        Info i = null; LiveException no = null; IOException net = null;
        try {
            try { i = info(user, false, deep); }
            catch (IOException e) {
                if (e instanceof LiveException || String.valueOf(e.getMessage()).matches("(?s).*kod (403|429).*")) throw e;
                // chwilowa czkawka: jedna spokojna powtórka, już z dokładniejszym sprawdzeniem
                State.log("powtórka po: " + e);
                try { Thread.sleep(900); } catch (InterruptedException x) { Thread.currentThread().interrupt(); throw e; }
                i = info(user, false, true);
            }
        } catch (LiveException e) { if (!me || !mine) throw e; no = e; }
        catch (IOException e) { if (!me && seen(user) == null) throw e; net = e; } // zalogowany: spróbuj jeszcze raz własną sesją, nawet przy 403
        if (me && (i == null || i.locked || seen(user) != null || (!i.live && (i.secret || mine)))) try {
            Info k = info(user, true, deep);
            if (i == null || k.live || seen(user) != null) return k;
        } catch (LiveException e) { if (i == null) throw no != null ? no : e; }
          catch (IOException e) { if (i == null) throw e; }
        if (i == null) { if (net != null) throw net; throw no != null ? no : offline(user); }
        return i;
    }

    private static boolean expired(IOException e) { return String.valueOf(e.getMessage()).matches("TikTok odpowiedział kodem (401|3\\d\\d)"); }
    private static String str(Object o) { return o instanceof String ? (String) o : ""; }
    private static String first(Object o) { return o instanceof List && !((List<?>) o).isEmpty() ? str(((List<?>) o).get(0)) : ""; }
    private static String roomId(Object o) { String s = o == null ? "" : String.valueOf(o); return s.matches("[1-9]\\d*") ? s : ""; }
    private static Long num(Object o) { return o instanceof Number ? (Long) ((Number) o).longValue() : null; }

    private static void collect(Object j, Info n) {
        List<String> audio = new ArrayList<>(), plain = new ArrayList<>();
        TreeMap<Long, String[]> byRate = new TreeMap<>();
        List<Object> found = new ArrayList<>();
        Json.find(j, "stream_data", found);
        for (Object f : found) {
            if (!(f instanceof String) || ((String) f).isEmpty()) continue;
            Object data;
            try { data = Json.get(Json.parse((String) f), "data"); } catch (IllegalArgumentException e) { continue; }
            if (!(data instanceof Map)) continue;
            for (Map.Entry<?, ?> q : ((Map<?, ?>) data).entrySet()) {
                String one = str(Json.get(q.getValue(), "main", "flv")), two = str(Json.get(q.getValue(), "backup", "flv"));
                if (one.isEmpty()) continue;
                if ("ao".equals(q.getKey())) { audio.add(one); if (!two.isEmpty()) audio.add(two); continue; }
                int r = Arrays.asList("ld", "sd", "hd", "uhd", "origin").indexOf(q.getKey());
                long rate = 1_000_000L * (r < 0 ? 5 : r + 1);
                String sdk = str(Json.get(q.getValue(), "main", "sdk_params"));
                try { Long v = num(Json.get(Json.parse(sdk), "vbitrate")); if (v != null && v > 0) rate = v; }
                catch (IllegalArgumentException e) { /* brak danych o jakości */ }
                while (byRate.containsKey(rate)) rate++;
                byRate.put(rate, new String[]{one, two, sdk.contains("h265") || sdk.contains("bytevc1") ? "" : "h264"});
            }
        }
        for (String u : audio) add(n.audio, u);
        for (String[] a : byRate.values()) {
            // prośba o wersję bez obrazu; jeśli serwer odmówi, próbowany jest zwykły adres
            if (audio.isEmpty() && n.audio.isEmpty()) add(n.audio, a[0] + (a[0].contains("?") ? "&" : "?") + "only_audio=1");
            add(n.audio, a[0]);
            if (!a[1].isEmpty()) add(n.audio, a[1]);
            if (!a[2].isEmpty()) { add(n.video, a[0]); if (!a[1].isEmpty()) add(n.video, a[1]); }
        }
        found.clear();
        Json.find(j, "flv_pull_url", found);
        for (Object f : found) if (f instanceof Map) for (Object u : ((Map<?, ?>) f).values()) if (!str(u).isEmpty()) plain.add((String) u);
        Collections.reverse(plain);
        for (String u : plain) { add(n.audio, u); add(n.video, u); }
    }
    private static void add(List<String> out, String u) {
        if (base.startsWith("https")) u = u.replaceFirst("^http:", "https:");
        if (!out.contains(u)) out.add(u);
    }

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000); c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "pl-PL,pl;q=0.9,en;q=0.8");
        return c;
    }
    private static String get(String url, String referer, boolean account) throws IOException {
        // sesja trafia tylko do TikToka, nigdy do serwerów strumienia ani pod inne adresy
        String ck = account && (url.startsWith(base + "/") || url.startsWith(webcast + "/")) ? cookies.get() : null;
        HttpURLConnection c = open(url);
        c.setRequestProperty("Referer", referer);
        if (ck != null) { ACCOUNT.set(true); c.setInstanceFollowRedirects(false); c.setRequestProperty("Cookie", ck); }
        try {
            int code = c.getResponseCode();
            State.log((url.contains("/api-live/") ? "api " : url.contains("/webcast/") ? "pokój " : "strona ") + url + " -> " + code);
            if (code == 429) throw new IOException("TikTok chwilowo ogranicza zapytania (kod 429). Odczekaj kilka minut.");
            if (code == 403) throw new IOException("TikTok odmówił dostępu (kod 403). Spróbuj za kilka minut.");
            if (code != 200) throw new IOException("TikTok odpowiedział kodem " + code);
            return text(c);
        } finally { ACCOUNT.remove(); c.disconnect(); }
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
