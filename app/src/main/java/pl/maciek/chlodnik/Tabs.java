package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.muntashirakon.adb.AdbStream;
import pl.maciek.chlodnik.core.Cdp;
import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.ProcSampler;
import pl.maciek.chlodnik.core.Silent;

/**
 * Która karta w przeglądarce grzeje telefon i uciszenie tylko jej. Nazwy stron zostają w telefonie:
 * na ekranie i w pamięci apki, nigdy w dzienniku, raporcie ani logcat.
 */
final class Tabs extends Unit {
    private static final String ID = "karty";
    private static final int NOTE = 31, HOT = 50, WANT = 60, CARDS = 10;
    private static final long REST = 10 * 60_000L;

    Tabs() { super(ID, "Strony, które grzeją", "Sprawdzam, która karta w przeglądarce grzeje telefon, i uciszam tylko ją.", true, true); }

    private static SharedPreferences q(Context c) { return c.getSharedPreferences("karty", Context.MODE_PRIVATE); }

    // --- kiedy ---

    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static volatile long next;
    private static int fails;
    /** Na czym stoi praca; trafia do raportu razem z błędem. */
    private static volatile String stage = "";

    @Override void look(Context c, boolean screen, long now) {
        if (!screen || !Link.ready || BUSY.get() || now < next) return;
        String pkg = hotBrowser(c);
        if (pkg == null) return;
        if (!q(c).contains("zgoda")) { ask(c); return; }
        if (!q(c).getBoolean("zgoda", false) || !Link.paired(c) || !Link.known(c)) return;
        Link.POOL.execute(() -> check(c, pkg, false));
    }

    /** Przeglądarka jest na ekranie i mocno pracuje w dwóch ostatnich wpisach. */
    private static String hotBrowser(Context c) {
        List<Detective.Row> l = BlackBox.recent();
        if (l.size() < 2 || System.currentTimeMillis() - l.get(l.size() - 1).t > 3 * 60_000L) return null;
        String app = l.get(l.size() - 1).app;
        for (Detective.Row r : l.subList(l.size() - 2, l.size()))
            if (!r.screen || !r.app.equals(app) || r.cpu.getOrDefault(app, 0.0) < WANT) return null;
        return Engine.browsers(c).contains(app) ? app : null;
    }

    // --- zgoda ---

    private static final String ASK = "Mogę sprawdzić, która strona to robi, i uciszyć tylko ją. Zobaczę wtedy tytuły otwartych stron. Zostaną w tym telefonie.";

    private static void ask(Context c) {
        next = SystemClock.elapsedRealtime() + 6 * 3600_000L;
        q(c).edit().putBoolean("pytanie", true).commit();
        show(c, "Przeglądarka grzeje telefon", ASK, true, "Zgadzam się", "zgoda", "Nie", "niezgoda");
    }

    @Override List<Tip> tips(Context c) {
        if (!on(c) || q(c).contains("zgoda") || !q(c).getBoolean("pytanie", false)) return new ArrayList<>();
        return Arrays.asList(new Tip("karty_zgoda", "Strona w przeglądarce grzeje telefon", ASK, "Zgadzam się", null, "zgoda"));
    }

    @Override boolean apply(Context c) throws Exception {
        if (!q(c).getBoolean("zgoda", false)) q(c).edit().remove("zgoda").commit(); // włączone od nowa, więc wolno zapytać jeszcze raz
        return super.apply(c);
    }

    @Override boolean undo(Context c) throws Exception {
        forget(c);
        return super.undo(c);
    }

    /** Zapomina wszystkie strony i ostatni wynik. */
    static void forget(Context c) {
        q(c).edit().remove("strony").remove("pokaz").remove("cel").commit();
        c.getSystemService(NotificationManager.class).cancel(NOTE);
    }

    @Override void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        super.state(c, r, ready);
        if (r.state != Prevent.State.ON || !ready) return;
        int n = q(c).getStringSet("strony", new HashSet<>()).size();
        r.detail = q(c).contains("zgoda") && !q(c).getBoolean("zgoda", false) ? "Nie zgadzasz się na podgląd tytułów stron, więc nic nie sprawdzam."
                : !Link.known(c) ? "Czeka na domowe Wi-Fi. Bez niego Android nie pozwala zajrzeć do przeglądarki."
                : n > 0 ? "Stron, które uciszam sam: " + n + "." : "";
    }

    // --- karty ---

    private static final class Card {
        final String id, path, title, host;
        volatile AdbStream s;
        volatile Cdp talk;
        volatile boolean visible, secret = true, timers;
        Map<String, Double> a, b;
        double load;
        String how = "";

        Card(Map<String, Object> t) {
            id = Cdp.text(t.get("id"));
            String ws = Cdp.text(t.get("webSocketDebuggerUrl"));
            path = ws.substring(Math.max(0, ws.indexOf("/devtools/")));
            title = Cdp.plain(Cdp.text(t.get("title")));
            host = Cdp.host(Cdp.text(t.get("url")));
        }

        /** Dla użytkownika. Karty incognito nie nazywamy. */
        String name() {
            if (secret) return "karta w przeglądarce";
            String n = title.isEmpty() || title.contains("://") ? host : title;
            return n.length() > 60 ? n.substring(0, 59) + "…" : n;
        }

        void close() { AdbStream x = s; if (x != null) try { x.close(); } catch (Exception ignored) { } }
    }

    private interface Job { void run(Card k) throws Exception; }

    /** Wszystkie karty naraz. Kto nie zdąży odpowiedzieć, wypada: to karta wyładowana z pamięci albo zawieszona. */
    private static void each(List<Card> l, int ms, Job j) throws InterruptedException {
        List<Future<?>> f = new ArrayList<>();
        for (Card k : l) f.add(Link.POOL.submit(() -> { j.run(k); return null; }));
        long end = System.nanoTime() + ms * 1_000_000L;
        for (int i = f.size() - 1; i >= 0; i--) try {
            f.get(i).get(Math.max(1, (end - System.nanoTime()) / 1_000_000L), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            l.remove(i).close();
        }
    }

    /** Rozmowa z jedną przeglądarką. */
    private static final class Browser {
        final Context c;
        final Link.Streams s;
        final String pkg;
        String where = "localabstract:", version = "", home = "";
        int open;
        List<Card> cards = new ArrayList<>();

        Browser(Context c, Link.Streams s, String pkg) throws Exception {
            this.c = c; this.s = s; this.pkg = pkg;
            for (String x : call(c, 5000, "karty", "gniazda").split("\n")) {
                if (x.isEmpty()) continue;
                Map<String, Object> v = Cdp.map(Cdp.parse(http(x, "/json/version")));
                if (!pkg.equals(v.get("Android-Package"))) continue;
                where += x;
                version = Cdp.text(v.get("Browser"));
                String ws = Cdp.text(v.get("webSocketDebuggerUrl"));
                try (AdbStream a = s.open(where)) { // zwykły profil; wszystko inne traktujemy jak incognito
                    home = Cdp.text(talk(a).socket(ws.substring(ws.indexOf("/devtools/"))).call("Target.getBrowserContexts", null).get("defaultBrowserContextId"));
                } catch (IOException | RuntimeException ignored) { }
                return;
            }
            throw new Exception("przeglądarka nie odpowiada");
        }

        private static Cdp talk(AdbStream a) { return new Cdp(a.openInputStream(), a.openOutputStream()); }

        private String http(String sock, String path) throws Exception {
            try (AdbStream a = s.open("localabstract:" + sock)) { return talk(a).get(path); }
        }

        String http(String path) throws Exception { return http(where.substring(14), path); }

        List<Card> list() throws Exception {
            List<Card> l = new ArrayList<>();
            open = 0;
            for (Object o : Cdp.list(Cdp.parse(http("/json/list")))) {
                Map<String, Object> t = Cdp.map(o);
                if (!"page".equals(t.get("type"))) continue;
                open++;
                Card k = new Card(t);
                if (!k.host.isEmpty() && k.path.startsWith("/devtools/")) l.add(k);
            }
            return l;
        }

        private void join(List<Card> l) throws InterruptedException {
            each(l, 2500, k -> {
                k.s = s.open(where);
                k.talk = talk(k.s).socket(k.path);
                k.visible = "visible".equals(Cdp.map(k.talk.call("Runtime.evaluate", "{\"expression\":\"document.visibilityState\",\"returnByValue\":true}").get("result")).get("value"));
                Object ctx = Cdp.map(k.talk.call("Target.getTargetInfo", null).get("targetInfo")).get("browserContextId");
                k.secret = home.isEmpty() || !home.equals(ctx);
                k.talk.call("Performance.enable", null);
            });
        }

        /** Łączy się z ostatnio używanymi kartami; only = tylko z jedną. */
        void connect(String only) throws Exception {
            stage = "łączenie z kartami";
            for (int round = 0; round < 2; round++) {
                List<Card> all = list(), l = new ArrayList<>();
                for (Card k : all) if (only == null ? l.size() < CARDS : k.id.equals(only)) l.add(k);
                join(l);
                for (Card k : cards) k.close();
                cards = l;
                for (Card k : l) if (k.visible || only != null) return;
                if (round > 0) return;
                // Karta wczytana dopiero po naszym poprzednim pytaniu milczy, dopóki ktoś się z nią nie połączy i nie rozłączy.
                List<Card> mute = new ArrayList<>(all.subList(0, Math.min(100, all.size())));
                each(mute, 4000, k -> {
                    k.s = s.open(where);
                    talk(k.s).socket(k.path);
                    k.close();
                });
                Thread.sleep(300);
            }
        }

        /** Widoczna karta dostaje całą pracę przeglądarki oprócz tego, co robią same karty schowane. */
        void measure(int ms) throws Exception {
            stage = "pomiar";
            each(cards, 3000, k -> k.a = k.talk.metrics());
            double all = 0, hidden = 0;
            for (ProcSampler.Proc p : ProcSampler.decode(call(c, ms + 8000, "sample", "" + ms))) if (p.name.split(":")[0].equals(pkg)) all += p.cpu;
            each(cards, 3000, k -> { k.b = k.talk.metrics(); k.load = Cdp.own(k.a, k.b); });
            for (Card k : cards) if (!k.visible) hidden += k.load;
            for (Card k : cards) if (k.visible) k.load = Math.max(k.load, all - hidden);
            cards.sort((x, y) -> Double.compare(y.load, x.load));
        }

        /**
         * Nic tu nie zostaje na następnej stronie ani po odświeżeniu. Pauzy zegarów (setVirtualTimePolicy) nie używamy:
         * nie da się jej zdjąć i psuje kolejne strony tej samej domeny.
         */
        void silence(Card k) throws Exception {
            stage = "impuls";
            if (!k.visible) { // schowaną kartę Chrome sam budzi po powrocie do niej
                k.talk.call("Page.setWebLifecycleState", "{\"state\":\"frozen\"}");
                k.how = "zatrzymana w tle";
                return;
            }
            // Pętle, które w tym czasie chcą się powtórzyć, przerywają się same.
            k.talk.call("Emulation.setScriptExecutionDisabled", "{\"value\":true}");
            try { Thread.sleep(1200); } finally { k.talk.call("Emulation.setScriptExecutionDisabled", "{\"value\":false}"); }
            k.how = "skrypty";
            stage = "animacje";
            k.talk.events.clear();
            k.talk.call("Animation.enable", null);
            Thread.sleep(300);
            k.talk.call("Animation.getPlaybackRate", null); // przy okazji odbiera zdarzenia
            List<String> ids = k.talk.endless();
            if (ids.isEmpty()) return;
            k.talk.call("Animation.setPaused", "{\"animations\":[\"" + String.join("\",\"", ids) + "\"],\"paused\":true}");
            k.how = "skrypty, animacje";
        }

        /**
         * Jedyny skrypt, jaki uruchamiamy na stronie: stały, w osobnym świecie, niczego nie czyta. Zdejmuje zegary, które już chodzą.
         * Nowe, np. po stuknięciu przycisku, działają normalnie.
         */
        private static final String TIMERS = "for(let i=setTimeout(String),k=0;i>0&&k<200000;i--,k++)clearInterval(i)";

        void timers(Card k) throws Exception {
            stage = "zegary";
            List<String> frames = new ArrayList<>();
            frames(Cdp.map(k.talk.call("Page.getFrameTree", null).get("frameTree")), frames);
            for (String f : frames) try {
                Object w = k.talk.call("Page.createIsolatedWorld", "{\"frameId\":\"" + f + "\",\"worldName\":\"chlodnik\"}").get("executionContextId");
                k.talk.call("Runtime.evaluate", "{\"expression\":\"" + TIMERS + "\",\"contextId\":" + (long) Cdp.num(w) + "}");
            } catch (IOException e) { // ramka zniknęła albo należy do innej karty procesu
                if (f.equals(frames.get(0))) throw e;
            }
            k.how += " i zegary";
            k.timers = true;
        }

        private static void frames(Map<String, Object> t, List<String> out) {
            String f = Cdp.text(Cdp.map(t.get("frame")).get("id"));
            if (f.matches("\\w+") && out.size() < 30) out.add(f);
            for (Object x : Cdp.list(t.get("childFrames"))) frames(Cdp.map(x), out);
        }

        void close() { for (Card k : cards) k.close(); }
    }

    private interface Task<T> { T run(Browser b) throws Exception; }

    private static <T> T with(Context c, String pkg, Task<T> t) throws Exception {
        stage = "połączenie";
        return Link.adb(c, 40_000, s -> {
            Browser b = new Browser(c, s, pkg);
            try { return t.run(b); } finally { b.close(); }
        });
    }

    // --- sprawdzenie ---

    private static boolean playing(Context c, String pkg) throws Exception {
        String[] s = call(c, 8000, "raport", "dzwiek").split("(?m)^==$", 2);
        return Silent.playing(s.length > 1 ? s[1] : "").contains(pkg);
    }

    private static boolean helped(double before, double after) { return after < 25 || after < before * 0.5; }

    private static String pct(double from, double to) { return Math.round(from) + "% → " + Math.round(to) + "%"; }

    /** asked: użytkownik sam o to poprosił, więc mówimy też, że jest spokój. */
    private static void check(Context c, String pkg, boolean asked) {
        if (!BUSY.compareAndSet(false, true)) return;
        long rest = REST;
        try {
            with(c, pkg, b -> {
                if (!pkg.equals(Usage.foreground(c))) throw new Skip("przeglądarka zniknęła z ekranu");
                b.connect(null);
                // Przewijanie też grzeje, a to nie wina strony. Dwa razy czekamy na spokojną chwilę.
                boolean calm = false;
                for (int i = 0; i < 3 && !calm; i++) {
                    b.measure(2500);
                    long t = Long.parseLong(call(c, 8000, "karty", "dotyk"));
                    calm = t < 0 || t > 2500;
                }
                fails = 0;
                count(c, b);
                if (b.cards.isEmpty()) throw new Skip("żadna karta nie odpowiedziała");
                Card k = b.cards.get(0);
                if (k.load < HOT) {
                    shown(c, "Żadna strona teraz nie grzeje. Najwięcej: " + k.name() + ", " + Math.round(k.load) + "% rdzenia.");
                    if (asked) show(c, "Żadna strona teraz nie grzeje", "Sprawdziłem karty: " + b.cards.size() + ".", false);
                    return null;
                }
                if (!calm) throw new Skip("ekran był dotykany w czasie pomiaru");
                boolean film = playing(c, pkg);
                shown(c, k.name() + (k.secret || k.name().equals(k.host) ? "" : " (" + k.host + ")") + ": " + Math.round(k.load) + "% rdzenia.");
                if (film && !asked) throw new Skip("przeglądarka odtwarza dźwięk lub film");
                target(c, pkg, k);
                if (!film && !k.secret && q(c).getStringSet("strony", new HashSet<>()).contains(k.host)) {
                    double before = k.load, after = hush(b, k);
                    result(c, k, before, after, true);
                    if (helped(before, after)) {
                        Engine.log(c, "Uciszyłem stronę, którą pamiętam: " + pct(before, after) + " rdzenia");
                        return null;
                    }
                    k.load = after;
                }
                offer(c, k);
                return null;
            });
        } catch (Skip e) {
            rest = REST / 2;
            q(c).edit().putString("pominiete", e.getMessage()).apply();
            if (asked) show(c, "Nie udało się sprawdzić stron", "Powód: " + e.getMessage() + ".", false);
        } catch (Exception e) {
            rest = REST << Math.min(4, ++fails);
            error(c, e);
            if (asked) show(c, "Nie udało się sprawdzić stron", why(c), false);
        } finally {
            next = SystemClock.elapsedRealtime() + rest;
            BUSY.set(false);
        }
    }

    /** Nie błąd, tylko zły moment. */
    private static final class Skip extends Exception { Skip(String s) { super(s); } }

    private static double hush(Browser b, Card k) throws Exception {
        b.silence(k);
        Thread.sleep(800);
        double before = k.load;
        b.measure(2000);
        if (!helped(before, k.load)) { Thread.sleep(1000); b.measure(2000); } // tuż po uciszeniu Chrome jeszcze dorysowuje
        if (k.visible && !helped(before, k.load) && b.cards.contains(k)) {
            b.timers(k);
            Thread.sleep(800);
            b.measure(2000);
        }
        if (!b.cards.contains(k)) throw new Skip("karta zniknęła w czasie uciszania");
        return k.load;
    }

    private static String why(Context c) {
        return Link.known(c) ? "Przeglądarka albo debugowanie nie odpowiada. Spróbuj za chwilę." : "Do tego potrzebne jest domowe Wi-Fi.";
    }

    private static void offer(Context c, Card k) {
        if (off(c)) return;
        show(c, "Grzeje strona: " + k.name(), Math.round(k.load) + "% rdzenia. Mogę zatrzymać jej ruch bez zamykania. Może też przestać sama się odświeżać, np. czat albo licznik.", false,
                "Ucisz", "ucisz", "Zamknij kartę", "zamknij");
    }

    // --- przyciski ---

    private static void target(Context c, String pkg, Card k) {
        if (off(c)) return;
        q(c).edit().putString("cel", k.id + "\n" + pkg + "\n" + (k.secret ? "" : k.host) + "\n" + k.host.hashCode()).commit();
    }

    @Override void act(Context c, String action, Intent i) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        switch (action) {
            case "zgoda": case "niezgoda":
                q(c).edit().putBoolean("zgoda", action.equals("zgoda")).commit();
                nm.cancel(NOTE);
                next = 0;
                String pkg = hotBrowser(c);
                if (action.equals("zgoda") && pkg != null && on(c)) check(c, pkg, false);
                return;
            case "zapomnij": {
                Set<String> l = new HashSet<>(q(c).getStringSet("strony", new HashSet<>()));
                l.remove(cel(c)[2]);
                q(c).edit().putStringSet("strony", l).commit();
                nm.cancel(NOTE);
                return;
            }
            case "ucisz": case "zamknij": {
                boolean close = action.equals("zamknij");
                if (!q(c).getBoolean("zgoda", false) || cel(c).length < 4 || !BUSY.compareAndSet(false, true)) return;
                show(c, close ? "Zamykam kartę…" : "Uciszam stronę…", "To potrwa kilka sekund.", true);
                try {
                    handle(c, close);
                } catch (Skip e) {
                    show(c, "Nie ma czego uciszać", "Powód: " + e.getMessage() + ".", false);
                } catch (Exception e) {
                    error(c, e);
                    show(c, close ? "Nie udało się zamknąć karty" : "Nie udało się uciszyć strony", why(c), false, "Spróbuj jeszcze raz", action);
                } finally {
                    next = SystemClock.elapsedRealtime() + REST;
                    BUSY.set(false);
                }
                return;
            }
            default:
        }
    }

    private static String[] cel(Context c) { return (q(c).getString("cel", "") + "\n\n\n").split("\n", -1); }

    private static void handle(Context c, boolean close) throws Exception {
        String[] t = cel(c);
        with(c, t[1], b -> {
            Card k = null;
            for (Card x : b.list()) if (x.id.equals(t[0]) && ("" + x.host.hashCode()).equals(t[3])) k = x;
            if (k == null) throw new Skip("tej strony już nie ma w tej karcie");
            if (close) {
                b.http("/json/close/" + k.id);
                q(c).edit().remove("pokaz").commit();
                show(c, "Karta zamknięta", "Znajdziesz ją w ostatnio zamkniętych kartach przeglądarki.", false);
                Engine.log(c, "Zamknąłem na prośbę kartę, która grzała");
                return null;
            }
            b.connect(k.id);
            if (b.cards.isEmpty()) throw new Skip("karta nie odpowiada");
            k = b.cards.get(0);
            b.measure(1500);
            double before = k.load, after = hush(b, k);
            boolean ok = helped(before, after), keep = ok && !k.secret;
            result(c, k, before, after, false);
            if (keep) {
                Set<String> l = new HashSet<>(q(c).getStringSet("strony", new HashSet<>()));
                l.add(k.host);
                q(c).edit().putStringSet("strony", l).commit();
            }
            Engine.log(c, (ok ? "Uciszyłem stronę: " : "Uciszenie strony nie pomogło: ") + pct(before, after) + " rdzenia");
            if (!ok) show(c, "Uciszenie nie pomogło", k.name() + ": " + pct(before, after) + " rdzenia. Mogę zamknąć tę kartę.", false, "Zamknij kartę", "zamknij");
            else show(c, "Uciszona: " + k.name(), pct(before, after) + " rdzenia. " + (k.timers ? "Strona nie odświeża się już sama, np. czat albo licznik. Przywróci to jej odświeżenie." : "Odświeżenie strony przywraca jej ruch.") + (keep ? " Następnym razem uciszę ją sam." : ""), false,
                    keep ? new String[]{"Nie pamiętaj strony", "zapomnij", "Zamknij kartę", "zamknij"} : new String[]{"Zamknij kartę", "zamknij"});
            return null;
        });
    }

    // --- na żądanie, z ekranu ---

    /** Zdania o ostatnim sprawdzeniu. Są w nich nazwy stron, więc tylko na ekran. */
    static List<String> shown(Context c) {
        String s = q(c).getString("pokaz", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    /** Wyłączone w trakcie sprawdzania: nazwa strony nie może już trafić do pamięci. */
    private static boolean off(Context c) { return !p(c).getBoolean(ID, true); }

    private static void shown(Context c, String line) {
        if (off(c)) return;
        q(c).edit().putString("pokaz", new java.text.SimpleDateFormat("d.MM HH:mm", java.util.Locale.ROOT).format(new java.util.Date()) + "  " + line).commit();
    }

    /** Otwiera przeglądarkę i po 10 s sprawdza karty. Główny wątek; bez zgody najpierw pyta. */
    static void open(Context c) {
        if (!q(c).getBoolean("zgoda", false)) {
            if (c instanceof Activity) new AlertDialog.Builder(c).setTitle("Sprawdzić karty?").setMessage(ASK).setNegativeButton("Nie", null)
                    .setPositiveButton("Zgadzam się", (d, w) -> { q(c).edit().putBoolean("zgoda", true).commit(); open(c); }).show();
            return;
        }
        Context app = c.getApplicationContext();
        if (!Link.ready || !Link.known(app)) {
            android.widget.Toast.makeText(c, Link.ready ? "Do tego potrzebne jest domowe Wi-Fi." : "Najpierw włącz pełny dostęp.", android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        ResolveInfo d = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), 0);
        String hot = hotBrowser(app), last = q(c).getString("ostatnia", ""), pkg = hot != null ? hot : !last.isEmpty() ? last : d == null ? "" : d.activityInfo.packageName;
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        c.startActivity(i);
        Link.POOL.execute(() -> {
            try { Thread.sleep(10_000); } catch (InterruptedException e) { return; }
            check(app, pkg, true);
        });
    }

    // --- powiadomienie ---

    private static void show(Context c, String title, String text, boolean quiet, String... buttons) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(ID, "Strony, które grzeją", NotificationManager.IMPORTANCE_LOW));
        PendingIntent home = PendingIntent.getActivity(c, 310, new Intent(c, HomeActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, ID).setSmallIcon(R.drawable.ic_stat).setGroup(ID).setAutoCancel(true).setOnlyAlertOnce(quiet)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(home)
                .setTimeoutAfter(30 * 60_000L).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(new Notification.Builder(c, ID).setSmallIcon(R.drawable.ic_stat).setContentTitle("Chłodnik sprawdził przeglądarkę").build());
        for (int i = 0; i + 1 < buttons.length; i += 2)
            b.addAction(new Notification.Action.Builder(null, buttons[i], WatchService.action(c, 311 + i / 2, ID, buttons[i + 1], null)).build());
        nm.notify(NOTE, b.build());
    }

    // --- raport: same liczby ---

    private static void count(Context c, Browser b) {
        SharedPreferences p = q(c);
        List<String> top = new ArrayList<>();
        for (Card k : b.cards.subList(0, Math.min(3, b.cards.size()))) top.add("karta " + (top.size() + 1) + (k.visible ? " widoczna " : " schowana ") + Math.round(k.load) + "%");
        p.edit().putInt("ile", p.getInt("ile", 0) + 1).putString("ostatnia", b.pkg).putString("opis", String.join(", ", top) + ". Otwartych kart " + b.open + ", zbadanych " + b.cards.size() + ", " + b.version).commit();
    }

    /** przed|po|co|sama */
    private static void result(Context c, Card k, double before, double after, boolean auto) {
        shown(c, k.name() + ": " + pct(before, after) + " rdzenia" + (helped(before, after) ? "." : ", uciszenie nie pomogło."));
        List<String> l = results(c);
        l.add(0, Math.round(before) + "|" + Math.round(after) + "|" + k.how + (k.visible ? "" : ", schowana") + "|" + (auto ? 1 : 0));
        q(c).edit().putString("wyniki", String.join("\n", l.subList(0, Math.min(20, l.size())))).commit();
    }

    private static List<String> results(Context c) {
        List<String> l = new ArrayList<>(Arrays.asList(q(c).getString("wyniki", "").split("\n")));
        l.removeIf(String::isEmpty);
        return l;
    }

    private static void error(Context c, Exception e) {
        String m = (stage + ": " + e.getClass().getSimpleName() + " " + e.getMessage()).replaceAll("\\S*(://|/devtools/|/json/)\\S*", "").replaceAll("\\s+", " ");
        android.util.Log.w("Chlodnik", "karty: " + m);
        q(c).edit().putInt("bledy", q(c).getInt("bledy", 0) + 1).putString("blad", m.substring(0, Math.min(140, m.length()))).commit();
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        SharedPreferences p = q(c);
        List<String> did = new ArrayList<>();
        int bad = 0, n = 0;
        for (String x : results(c)) {
            String[] f = x.split("\\|");
            boolean ok = helped(Double.parseDouble(f[0]), Double.parseDouble(f[1]));
            n++;
            if (!ok) bad++;
            if (did.size() < 5) did.add(f[0] + "% → " + f[1] + "% (" + f[2] + (f[3].equals("1") ? ", sama" : "") + ")");
        }
        if (n > 0) l.add("uciszenia od najnowszego: " + String.join("; ", did));
        if (bad > 0) l.add("NIE ZADZIAŁAŁO: " + bad + " z " + n + " uciszeń nie zmniejszyło pracy strony o połowę");
        if (p.contains("opis")) l.add("sprawdzeń " + p.getInt("ile", 0) + ", ostatnie: " + p.getString("opis", ""));
        if (p.contains("blad")) l.add((p.getInt("ile", 0) == 0 ? "NIE ZADZIAŁAŁO: " : "") + "błędów łączenia " + p.getInt("bledy", 0) + ", ostatni: " + p.getString("blad", ""));
        String skip = p.getString("pominiete", "");
        if (!skip.isEmpty() || p.contains("zgoda") || p.getBoolean("pytanie", false))
            l.add("zgoda: " + (!p.contains("zgoda") ? "czeka na odpowiedź" : p.getBoolean("zgoda", false) ? "tak" : "nie") + ", zapamiętanych stron " + p.getStringSet("strony", new HashSet<>()).size()
                    + ", znane Wi-Fi: " + (Link.known(c) ? "tak" : "nie") + (skip.isEmpty() ? "" : ", ostatnio pominięte, bo " + skip));
        return l;
    }

    @Override List<String[]> data(Context c) {
        List<String[]> l = new ArrayList<>();
        double a = 0, b = 0;
        List<String> r = results(c);
        for (String x : r) { String[] f = x.split("\\|"); a += Double.parseDouble(f[0]); b += Double.parseDouble(f[1]); }
        if (!r.isEmpty()) {
            l.add(new String[]{"karty_przed", "" + Math.round(a / r.size())});
            l.add(new String[]{"karty_po", "" + Math.round(b / r.size())});
        }
        l.add(new String[]{"karty_ile", "" + r.size()});
        l.add(new String[]{"karty_sprawdzen", "" + q(c).getInt("ile", 0)});
        l.add(new String[]{"karty_bledy", "" + q(c).getInt("bledy", 0)});
        return l;
    }
}
