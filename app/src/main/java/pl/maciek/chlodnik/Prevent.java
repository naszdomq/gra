package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.SubscriptionManager;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import pl.maciek.chlodnik.core.Charge;
import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.NetTypes;
import pl.maciek.chlodnik.core.Frost;
import pl.maciek.chlodnik.core.Leave;
import pl.maciek.chlodnik.core.ProcSampler;
import pl.maciek.chlodnik.core.Runaway;
import pl.maciek.chlodnik.core.Silent;

/**
 * Zapobieganie: rzeczy, które usuwają źródło ciepła, zanim powstanie. Wołać z wątku roboczego.
 * Kolejność zawsze ta sama: odczyt, zapis starego stanu, zmiana, sprawdzenie, w razie kłopotu cofnięcie.
 */
final class Prevent {
    enum State { ON, OFF, UNSUPPORTED, NEEDS_USER }

    static final class Rule {
        String id, title, why;      // tytuł i jedno zdanie po polsku
        State state = State.OFF;
        boolean auto;               // łatka włącza sama
        android.content.Intent open; // NEEDS_USER: ekran ustawień do otwarcia
        /** Jedno zdanie o obecnym stanie, może być puste. */
        String detail = "";
        /** Surowa odpowiedź telefonu, gdy odmówił. */
        String refusal = "";
        /** To zmiana Chłodnika i jest co cofać. */
        boolean ours;

        Rule(String id, String title, String why, boolean auto) { this.id = id; this.title = title; this.why = why; this.auto = auto; }
    }

    private static final String DNS = "dns.adguard-dns.com";
    private static final String MODE = "private_dns_mode", NAME = "private_dns_specifier";

    /** Tytuły zasad, których ostatnie undoAll nie cofnęło. */
    static volatile List<String> failed = new ArrayList<>();
    /** Trwa zmiana z próbą na żywo, więc nikt nie może jej uznać za przerwaną. */
    private static volatile boolean busy;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("zapobieganie", Context.MODE_PRIVATE); }
    private static String build() { return Build.VERSION.INCREMENTAL + " " + Build.FINGERPRINT; }
    private static String call(Context c, int ms, String... cmd) throws Exception { return Link.call(c, ms, cmd).trim(); }

    private static List<Rule> all() {
        List<Rule> l = new ArrayList<>(Arrays.asList(
                new Rule("skany", "Koniec ukrytego skanowania", "Wyłączone Wi-Fi i Bluetooth nie szukają sieci, ale lokalizacja w budynkach może być mniej dokładna.", true),
                new Rule("kompilacja", "Porządek po aktualizacji", "Po aktualizacji systemu przygotowuję apki przy zgaszonym ekranie, a nie wtedy, gdy ich używasz.", true),
                new Rule("zryw", "Zatrzymywanie zrywów w tle", "Zatrzymuję apkę, która w tle mocno pracuje albo po cichu trzyma włączony dźwięk.", true),
                new Rule("mroz", "Zamrażarka", "Apki zostawione w pamięci, które po cichu pracują, zatrzymuję w miejscu, a otwarcie od razu je budzi.", true),
                new Rule("ladowanie", "Ostrzeżenie przy ładowaniu", "Dam cichy znak, gdy używanie telefonu na kablu ma go zagrzać powyżej 38°.", true),
                new Rule("wydajnosc", "Tryb wysokiej wydajności", "W tym trybie procesor pracuje szybciej i mocniej się grzeje.", false),
                new Rule("lte", "LTE zamiast 5G", "Modem nie szuka 5G, ale pobieranie może być wolniejsze.", false),
                new Rule("dns", "Mniej reklam w przeglądarce", "Większość reklam się nie wczyta, ale firma AdGuard widzi, z jakimi stronami łączy się telefon.", false)));
        l.addAll(Units.rules());
        return l;
    }

    private static Rule rule(String id) {
        for (Rule r : all()) if (r.id.equals(id)) return r;
        return null;
    }

    // --- stan ---

    static List<Rule> rules(Context c) {
        boolean ready = Link.ping(c);
        resume(c);
        List<Rule> l = all();
        for (Rule r : l) {
            r.refusal = refusal(c, r.id);
            try {
                state(c, r, ready);
            } catch (Exception e) { // jeden nieudany odczyt nie może zasłonić reszty
                r.state = r.ours ? State.ON : State.OFF;
                r.detail = "Nie udało się teraz odczytać stanu.";
            }
        }
        if (dnsSuspect(c, net(c))) Link.POOL.execute(() -> dnsCheck(c)); // ktoś otwiera apkę, bo nie ma internetu
        return l;
    }

    private static void state(Context c, Rule r, boolean ready) throws Exception {
        boolean watch = Engine.prefs(c).getBoolean("watch", false), refused = !r.refusal.isEmpty();
        String need = ready ? "" : "Do zmiany potrzebny jest pełny dostęp.";
        Unit u = Units.get(r.id);
        if (u != null) { u.state(c, r, ready); return; }
        switch (r.id) {
            case "skany": {
                r.ours = Tweaks.active(c, "skany") && Tweaks.kept(c, "skany");
                boolean back = "1".equals(get(c, "wifi_scan_always_enabled"));
                r.state = r.ours && !back ? State.ON : refused ? State.UNSUPPORTED : State.OFF;
                r.detail = r.ours && back ? "Skanowanie wróciło, włącz jeszcze raz." : r.state == State.UNSUPPORTED ? "Telefon nie przyjął tej zmiany." : r.ours ? "" : need;
                return;
            }
            case "kompilacja": {
                boolean fresh = build().equals(p(c).getString("komp_build", ""));
                int ok = p(c).getInt("komp_ok", 0);
                r.state = p(c).getBoolean("komp_off", false) ? State.OFF : fresh ? ok > 0 ? State.ON : State.UNSUPPORTED : State.OFF;
                r.detail = p(c).getBoolean("komp_off", false) ? "" : !fresh ? "Czeka na zgaszony ekran i chłodną baterię." + (ready ? "" : " Potrzebny jest też pełny dostęp.")
                        : ok > 0 ? "Gotowe dla tej wersji systemu, apek: " + ok + "." : "Telefon nie pozwolił przygotować apek.";
                return;
            }
            case "zryw": {
                boolean on = Engine.prefs(c).getBoolean("autofix", true) && watch;
                r.state = on ? State.ON : State.OFF;
                r.detail = on && !ready ? "Włączone, ale bez pełnego dostępu nie widzę apek." : "";
                return;
            }
            case "mroz": {
                r.state = !p(c).getBoolean("mroz", true) || !watch ? State.OFF : refused ? State.UNSUPPORTED : State.ON;
                int n = p(c).getInt("mroz_n", 0);
                r.detail = r.state == State.UNSUPPORTED ? "Telefon nie przyjął tej zmiany." : r.state == State.OFF ? "" : !ready ? "Czeka na pełny dostęp."
                        : p(c).getBoolean("mroz_restart", false) ? "Uruchom telefon ponownie, żeby Android też zaczął zamrażać apki." : n > 0 ? "Zamrożeń: " + n + "." : "";
                return;
            }
            case "ladowanie":
                r.state = p(c).getBoolean("ladowanie", true) && watch ? State.ON : State.OFF;
                r.detail = !watch && p(c).getBoolean("ladowanie", true) ? "Czeka na włączenie pilnowania w tle." : "";
                return;
            case "wydajnosc": {
                r.open = new Intent(Intent.ACTION_POWER_USAGE_SUMMARY);
                if (ready) Engine.prefs(c).edit().putString("rentgen", call(c, 15_000, "rentgen")).commit();
                Matcher m = Pattern.compile("(?m)^system high_performance_mode_on=([01])$").matcher(Engine.prefs(c).getString("rentgen", ""));
                if (!m.find()) {
                    r.state = State.UNSUPPORTED;
                    r.detail = "Telefon nie mówi, czy ten tryb działa. Możesz to sprawdzić w ustawieniach baterii.";
                } else if (m.group(1).equals("1")) {
                    r.state = State.NEEDS_USER;
                    r.detail = "Jest włączony. Wyłącz go w ustawieniach baterii.";
                } else {
                    r.state = State.ON;
                    r.detail = "Jest wyłączony, tak jak trzeba.";
                }
                return;
            }
            case "lte": {
                r.open = new Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS);
                String j = p(c).getString("lte", null);
                r.ours = j != null;
                if (!ready) { r.state = j != null ? State.ON : refused ? State.UNSUPPORTED : State.OFF; r.detail = need; return; }
                int slot = SubscriptionManager.getSlotIndex(SubscriptionManager.getDefaultDataSubscriptionId());
                if (slot < 0) { r.state = State.UNSUPPORTED; r.detail = "Nie widzę karty SIM do internetu."; return; }
                String raw = call(c, 10_000, "siec", "czytaj", "" + slot);
                long now = NetTypes.parse(raw);
                r.state = now >= 0 && (now & NetTypes.NR) == 0 ? State.ON : refused || NetTypes.withoutNr(now) < 0 ? State.UNSUPPORTED : State.OFF;
                if (r.state == State.UNSUPPORTED) {
                    if (!refused) r.refusal = cut(raw);
                    r.detail = "Telefon nie pozwala mi tego zmienić. Możesz to zrobić w ustawieniach sieci.";
                } else if (r.state == State.ON && !r.ours) r.detail = "5G było już wyłączone.";
                else if (r.state == State.OFF && r.ours) r.detail = Integer.parseInt(j.split("\\|")[1]) == SubscriptionManager.getDefaultDataSubscriptionId()
                        ? "5G zostało włączone ponownie." : "Działa na drugiej karcie SIM, a internet idzie teraz przez tę.";
                return;
            }
            default: { // dns
                String mode = get(c, MODE), name = get(c, NAME);
                r.ours = p(c).contains("dns");
                boolean set = "hostname".equals(mode);
                if (set && DNS.equals(name)) r.state = State.ON;
                else if (set && name != null) { r.state = State.UNSUPPORTED; r.detail = "Masz już ustawiony inny prywatny DNS (" + name + "), więc go nie ruszam."; }
                else if (refused) { r.state = State.UNSUPPORTED; r.detail = "Telefon nie przyjął tej zmiany."; }
                else if (!ready && !Link.canSwitch(c)) r.detail = need;
                else if (p(c).contains("dns_sam")) r.detail = "Wyłączyłem to sam, bo serwer przestał odpowiadać i nie działał internet.";
                if (r.state == State.ON && r.ours && !watch) r.detail = "Włącz pilnowanie w tle. Wtedy wyłączę to sam, gdy serwer przestanie odpowiadać.";
            }
        }
    }

    /** Dlaczego ostatnie włączenie albo cofnięcie się nie udało. Jedno zdanie. */
    static String message(Context c, String id) { return p(c).getString("msg_" + id, "Nie udało się. Spróbuj jeszcze raz."); }

    /** Do raportu: jedna linia na zasadę, "id|stan|szczegół|odmowa telefonu". */
    static List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        for (Rule r : rules(c)) l.add(r.id + "|" + r.state + (r.ours ? " (Chłodnik)" : "") + "|" + r.detail + "|" + r.refusal.replace('\n', ' '));
        String bad = p(c).getString("komp_fail", "");
        if (!bad.isEmpty()) l.add("kompilacja_odmowy|" + bad.replace('\n', ' '));
        return l;
    }

    /** Do raportu: ostatnie zrywy, "czas|apka|średnio % rdzenia|minut|co zrobiłem", najnowsze pierwsze. */
    static List<String> bursts(Context c) {
        String s = p(c).getString("zrywy", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split("\n")));
    }

    /** Ile zmian tej klasy działa teraz w telefonie. */
    static int changes(Context c) {
        return (Tweaks.active(c, "skany") && Tweaks.kept(c, "skany") ? 1 : 0) + (p(c).contains("lte") ? 1 : 0) + (p(c).contains("dns") ? 1 : 0);
    }

    /** Tytuły zasad, które pilnują telefonu w tle. */
    static List<String> working(Context c) {
        List<String> l = new ArrayList<>();
        List<String> ids = new ArrayList<>(Arrays.asList("mroz", "zryw", "ladowanie"));
        for (Rule r : Units.rules()) ids.add(r.id);
        for (String id : ids) try {
            Rule r = rule(id);
            state(c, r, Link.ready);
            if (r.state == State.ON) l.add(r.title.toLowerCase(new Locale("pl")));
        } catch (Exception ignored) { }
        return l;
    }

    static boolean compiling(Context c) { return !p(c).getBoolean("komp_off", false) && !build().equals(p(c).getString("komp_build", "")); }

    static String refusal(Context c, String id) {
        String[] s = p(c).getString("odm_" + id, "").split("\n", 2);
        return s.length == 2 && s[0].equals(build()) ? s[1] : ""; // po aktualizacji systemu próbujemy od nowa
    }

    static boolean fail(Context c, String id, String msg) {
        p(c).edit().putString("msg_" + id, msg).commit();
        return false;
    }

    /** Odmowa samego telefonu, a nie chwilowy kłopot: zostaje zapisana dla tej wersji systemu. */
    static boolean refuse(Context c, String id, String raw) {
        p(c).edit().putString("odm_" + id, build() + "\n" + (raw.isEmpty() ? "bez odpowiedzi" : cut(raw))).commit();
        return fail(c, id, "Telefon nie przyjął tej zmiany, więc wszystko zostało po staremu.");
    }

    private static String cut(String s) { s = s.trim().replaceAll("\\s+", " "); return s.substring(0, Math.min(200, s.length())); }

    // --- włączanie i cofanie ---

    static synchronized boolean apply(Context c, String id) {
        busy = true;
        p(c).edit().remove("nie_" + id).commit();
        try {
            boolean ok;
            Unit u = Units.get(id);
            if (u != null) {
                ok = u.apply(c) && guard(c);
                if (ok) p(c).edit().remove("odm_" + id).remove("msg_" + id).commit();
                return ok;
            }
            switch (id) {
                case "skany": ok = scanOn(c); break;
                case "kompilacja": p(c).edit().remove("komp_off").commit(); ok = true; break;
                case "zryw": Engine.prefs(c).edit().putBoolean("autofix", true).commit(); ok = guard(c); break;
                case "ladowanie": p(c).edit().putBoolean("ladowanie", true).commit(); ok = guard(c); break;
                case "mroz": ok = frostOn(c); break;
                case "lte": ok = lteOn(c); break;
                case "dns": ok = dnsOn(c); break;
                default: return fail(c, id, "To możesz zmienić tylko Ty, w ustawieniach telefonu.");
            }
            if (ok) p(c).edit().remove("odm_" + id).remove("msg_" + id).commit();
            return ok;
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "zapobieganie " + id, e);
            // Przerwane w połowie: cofamy od razu, a jak się nie da, zrobi to resume().
            if (id.equals("lte") && trying(c, "lte")) lteOff(c);
            if (id.equals("dns") && trying(c, "dns")) dnsOff(c);
            return fail(c, id, "Nie udało się: brak odpowiedzi telefonu. Sprawdź, czy pełny dostęp działa.");
        } finally {
            busy = false;
        }
    }

    static synchronized boolean undo(Context c, String id) {
        busy = true;
        p(c).edit().putBoolean("nie_" + id, true).commit(); // ponowne leczenie nie włączy tego wbrew użytkownikowi
        try {
            Unit u = Units.get(id);
            if (u != null) try {
                return u.undo(c) || fail(c, id, p(c).getString("msg_" + id, "Nie udało się cofnąć. Sprawdź, czy pełny dostęp działa."));
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "cofanie " + id, e);
                return fail(c, id, "Nie udało się cofnąć. Sprawdź, czy pełny dostęp działa.");
            }
            switch (id) {
                case "skany":
                    Engine.prefs(c).edit().putBoolean("keep_skany", false).commit();
                    return Tweaks.off(c, "skany") || fail(c, id, "Nie udało się przywrócić skanowania. Sprawdź, czy pełny dostęp działa.");
                case "kompilacja": p(c).edit().putBoolean("komp_off", true).commit(); return true; // przygotowanym kodem i tak zarządza Android
                case "zryw": Engine.prefs(c).edit().putBoolean("autofix", false).commit(); return true;
                case "ladowanie": p(c).edit().putBoolean("ladowanie", false).commit(); return true;
                case "mroz": return frostOff(c);
                case "lte": return lteOff(c);
                case "dns": return dnsOff(c);
                default: return true;
            }
        } finally {
            busy = false;
        }
    }

    /** Zwraca tytuły zasad, które naprawdę weszły. */
    static List<String> applyAll(Context c) {
        List<String> out = new ArrayList<>();
        for (Rule r : all()) if (r.auto) {
            // Własne przełączniki użytkownika zostają, jak je ustawił.
            boolean off = r.id.equals("ladowanie") && !p(c).getBoolean("ladowanie", true) || r.id.equals("zryw") && !Engine.prefs(c).getBoolean("autofix", true)
                    || p(c).getBoolean("nie_" + r.id, false);
            if (!off && apply(c, r.id)) try {
                state(c, r, Link.ready);
                if (r.state == State.ON) out.add(r.title);
            } catch (Exception ignored) { }
        }
        return out;
    }

    /** Przywraca wszystko, co zmieniliśmy w telefonie. Czego się nie udało, jest w failed. Można wołać kilka razy. */
    static boolean undoAll(Context c) {
        List<String> bad = new ArrayList<>();
        // Przełączniki "zryw" i "ladowanie" nie zmieniają telefonu, więc zostają.
        for (String id : new String[]{"skany", "lte", "dns", "mroz"}) if (!undo(c, id)) bad.add(rule(id).title);
        bad.addAll(Units.restore(c));
        // Cofnięcie wszystkiego to nie odmowa pojedynczej zasady, więc nowe leczenie zaczyna od zera.
        p(c).edit().putBoolean("komp_off", true).remove("nie_skany").remove("nie_kompilacja").remove("nie_mroz").commit();
        failed = bad;
        return bad.isEmpty();
    }

    /** Po śmierci apki w połowie próby: niesprawdzonej zmiany nie zostawiamy. */
    static void resume(Context c) {
        if (busy || !trying(c, "lte") && !trying(c, "dns")) return;
        synchronized (Prevent.class) { // próba mogła ruszyć przed chwilą i właśnie się udać, więc pytamy jeszcze raz
            if (trying(c, "lte")) undo(c, "lte");
            if (trying(c, "dns")) undo(c, "dns");
        }
    }

    private static boolean trying(Context c, String id) { return p(c).getString(id, "").startsWith("próba|"); }

    /** Te zasady działają tylko z uruchomionym strażnikiem. */
    private static boolean guard(Context c) {
        if (!Engine.prefs(c).getBoolean("watch", false)) Engine.prefs(c).edit().putBoolean("watch", true).commit();
        try { WatchService.start(c); } catch (RuntimeException ignored) { } // z tła nie wolno, wtedy wystartuje przy otwarciu apki
        return true;
    }

    private static boolean scanOn(Context c) throws Exception {
        if (!Link.ping(c)) return fail(c, "skany", "Najpierw włącz pełny dostęp.");
        boolean kept = Tweaks.kept(c, "skany");
        Engine.prefs(c).edit().putBoolean("keep_skany", true).commit(); // najpierw znacznik, inaczej koniec gry cofnąłby zmianę
        if (Tweaks.on(c, "skany")) return true;
        if (!kept) Engine.prefs(c).edit().putBoolean("keep_skany", false).commit();
        return refuse(c, "skany", "po zmianie telefon nadal pokazuje " + call(c, 10_000, "tw", "skany", "read"));
    }

    // --- LTE: zapis "próba|" lub "jest|" + karta|stara wartość|nowa wartość|stara wartość słownie ---

    private static boolean lteOn(Context c) throws Exception {
        if (!Link.ping(c)) return fail(c, "lte", "Najpierw włącz pełny dostęp.");
        int sub = SubscriptionManager.getDefaultDataSubscriptionId(), slot = SubscriptionManager.getSlotIndex(sub);
        if (slot < 0) return fail(c, "lte", "Nie widzę karty SIM do internetu.");
        String raw = call(c, 10_000, "siec", "czytaj", "" + slot);
        long old = NetTypes.parse(raw), want = NetTypes.withoutNr(old);
        if (want < 0) return refuse(c, "lte", raw);
        if (want == old) return true; // 5G już jest wyłączone, nie ma czego zapisywać
        String j = "|" + sub + "|" + old + "|" + want + "|" + raw.replace('|', ',');
        // Zapis dla innej karty nie może zginąć pod nowym.
        String had = p(c).getString("lte", null);
        if (had != null && Integer.parseInt(had.split("\\|")[1]) != sub && !lteOff(c)) return false;
        if (!p(c).edit().putString("lte", "próba" + j).commit()) return fail(c, "lte", "Brak miejsca na zapis starego ustawienia.");
        String out = call(c, 15_000, "siec", "ustaw", "" + slot, NetTypes.bits(want)), now = call(c, 10_000, "siec", "czytaj", "" + slot);
        if (NetTypes.parse(now) != want) {
            lteOff(c);
            return refuse(c, "lte", out + " / " + now);
        }
        NetworkCapabilities n = net(c);
        if (n != null && n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !online(c, 20_000)) {
            boolean back = lteOff(c);
            return fail(c, "lte", back ? "Bez 5G internet nie wrócił w 20 sekund, więc przywróciłem poprzednie ustawienie." : "Internet nie wrócił, a telefon nie odpowiada. Włącz 5G w ustawieniach sieci.");
        }
        p(c).edit().putString("lte", "jest" + j).commit();
        Engine.log(c, "Wyłączyłem 5G, zostaje LTE");
        return true;
    }

    private static boolean lteOff(Context c) {
        String j = p(c).getString("lte", null);
        if (j == null) return true;
        try {
            if (!Link.ping(c)) return fail(c, "lte", "Do przywrócenia 5G potrzebny jest pełny dostęp.");
            String[] f = j.split("\\|");
            long old = Long.parseLong(f[2]), want = Long.parseLong(f[3]);
            int slot = SubscriptionManager.getSlotIndex(Integer.parseInt(f[1]));
            if (slot < 0) return fail(c, "lte", "Włóż kartę SIM, dla której wyłączono 5G, i spróbuj jeszcze raz.");
            long now = NetTypes.parse(call(c, 10_000, "siec", "czytaj", "" + slot));
            // Inna wartość niż nasza znaczy, że użytkownik zmienił to już sam.
            if (now == want || now < 0 || f[0].equals("próba")) {
                String out = call(c, 15_000, "siec", "ustaw", "" + slot, NetTypes.bits(old));
                if (NetTypes.parse(call(c, 10_000, "siec", "czytaj", "" + slot)) != old) {
                    android.util.Log.w("Chlodnik", "powrót 5G: " + out);
                    return fail(c, "lte", "Telefon nie przyjął powrotu. Włącz 5G w ustawieniach sieci.");
                }
                Engine.log(c, "Przywróciłem poprzedni typ sieci");
            }
            p(c).edit().remove("lte").commit();
            return true;
        } catch (Exception e) {
            return fail(c, "lte", "Nie udało się przywrócić 5G. Spróbuj jeszcze raz.");
        }
    }

    private static NetworkCapabilities net(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        return cm.getNetworkCapabilities(cm.getActiveNetwork());
    }

    /** Dwa udane połączenia z rzędu: pierwsze mogłoby jeszcze iść starą siecią. */
    private static boolean online(Context c, long ms) throws InterruptedException {
        long end = SystemClock.elapsedRealtime() + ms;
        Thread.sleep(4000);
        for (int ok = 0; SystemClock.elapsedRealtime() < end; Thread.sleep(2000)) {
            Network n = c.getSystemService(ConnectivityManager.class).getActiveNetwork();
            NetworkCapabilities k = net(c);
            if (n == null || k == null || !k.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) { ok = 0; continue; }
            // Bez wysyłania danych: samo zestawienie połączenia z serwerem, którym Android sprawdza internet.
            boolean good = within(Math.min(5000, end - SystemClock.elapsedRealtime()), () -> {
                try (Socket s = n.getSocketFactory().createSocket()) {
                    s.connect(new InetSocketAddress(n.getByName("connectivitycheck.gstatic.com"), 443), 4000);
                    return true;
                }
            });
            ok = good ? ok + 1 : 0;
            if (ok == 2) return true;
        }
        return false;
    }

    /** Pytanie o adres potrafi wisieć dłużej niż cała próba. */
    private static boolean within(long ms, Callable<Boolean> what) throws InterruptedException {
        Future<Boolean> f = Link.POOL.submit(what);
        try {
            return f.get(Math.max(1, ms), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            f.cancel(true);
            return false;
        }
    }

    // --- prywatny DNS: zapis "próba|" lub "jest|" + stary tryb|stara nazwa ---

    /** "?" = telefon nie pozwala odczytać. To nie to samo co brak wpisu. */
    private static String get(Context c, String key) {
        try { return Settings.Global.getString(c.getContentResolver(), key); } catch (SecurityException e) { return "?"; }
    }

    /** Własną zgodą, a gdy jej brak, przez moduł. Dzięki temu cofnięcie działa też bez pełnego dostępu. */
    private static String put(Context c, String key, String v) {
        String err = "";
        if (Link.canSwitch(c)) try { Settings.Global.putString(c.getContentResolver(), key, v); } catch (RuntimeException e) { err = String.valueOf(e.getMessage()); }
        if (!Objects.equals(get(c, key), v) && Link.ping(c)) try {
            err += " " + call(c, 10_000, "dns", key.equals(MODE) ? "mode" : "specifier", v == null ? "null" : v);
        } catch (Exception e) { err += " " + e.getMessage(); }
        return err.trim();
    }

    private static boolean dnsOn(Context c) throws Exception {
        String mode = get(c, MODE), name = get(c, NAME);
        if ("?".equals(mode) || "?".equals(name)) return refuse(c, "dns", "nie da się odczytać ustawienia"); // nie umiałbym tego potem cofnąć
        if ("hostname".equals(mode)) return DNS.equals(name) || fail(c, "dns", "Masz już ustawiony inny prywatny DNS, więc go nie ruszam.");
        if (!Link.canSwitch(c) && !Link.ping(c)) return fail(c, "dns", "Najpierw włącz pełny dostęp.");
        NetworkCapabilities n = net(c);
        if (n == null || !n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return fail(c, "dns", "Najpierw połącz się z internetem, żebym mógł sprawdzić, czy to działa.");
        String j = "|" + mode + "|" + name;
        if (!p(c).edit().putString("dns", "próba" + j).commit()) return fail(c, "dns", "Brak miejsca na zapis starego ustawienia.");
        String err = put(c, NAME, DNS) + " " + put(c, MODE, "hostname");
        if (!DNS.equals(get(c, NAME)) || !"hostname".equals(get(c, MODE))) {
            dnsOff(c);
            return refuse(c, "dns", err);
        }
        if (!resolves(c)) {
            boolean back = dnsOff(c);
            return fail(c, "dns", back ? "Strony nie otwierały się przez ten serwer, więc przywróciłem poprzednie ustawienie." : "Internet może nie działać. Wyłącz prywatny DNS w ustawieniach sieci.");
        }
        p(c).edit().putString("dns", "jest" + j).remove("dns_sam").commit();
        Engine.log(c, "Włączyłem prywatny DNS, który blokuje reklamy");
        return true;
    }

    /** Do 10 sekund. Rzadko odwiedzane adresy, żeby odpowiedź nie przyszła z pamięci telefonu. */
    private static boolean resolves(Context c) throws InterruptedException {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        List<String> hosts = hosts();
        long end = SystemClock.elapsedRealtime() + 10_000;
        for (int i = 0; SystemClock.elapsedRealtime() < end; Thread.sleep(500)) {
            Network n = cm.getActiveNetwork();
            LinkProperties l = cm.getLinkProperties(n);
            if (n == null || l == null || !l.isPrivateDnsActive() || !DNS.equals(l.getPrivateDnsServerName())) continue;
            String host = hosts.get(i++ % hosts.size());
            if (within(end - SystemClock.elapsedRealtime(), () -> n.getAllByName(host).length > 0)) return true;
        }
        return false;
    }

    private static List<String> hosts() {
        List<String> l = new ArrayList<>(Arrays.asList("example.org", "iana.org", "ietf.org", "kernel.org", "gnu.org", "debian.org", "w3.org", "python.org"));
        Collections.shuffle(l);
        return l;
    }

    /** Nasz DNS jest włączony, a Android nie potwierdza internetu. Samo porównanie, można wołać z głównego wątku. */
    static boolean dnsSuspect(Context c, NetworkCapabilities n) {
        return n != null && p(c).getString("dns", "").startsWith("jest|") && n.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && !n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && !n.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
    }

    /** Internet działa: ostrzeżenie znika, a następna awaria może ostrzec od nowa. */
    static void dnsFine(Context c) {
        if (!p(c).contains("dns_znak")) return;
        p(c).edit().remove("dns_znak").apply();
        c.getSystemService(NotificationManager.class).cancel(22);
    }

    private static final AtomicBoolean CHECKING = new AtomicBoolean();

    /**
     * Gdy połączenie po samym adresie działa, a nazwy stron nie, winny jest serwer naszego DNS, więc go wyłączamy.
     * Do pół minuty, wątek roboczy. Zwraca true, gdy trzeba sprawdzić jeszcze raz później.
     */
    static boolean dnsCheck(Context c) {
        if (!CHECKING.compareAndSet(false, true)) return true;
        try {
            Network n = c.getSystemService(ConnectivityManager.class).getActiveNetwork();
            if (n == null || !dnsSuspect(c, net(c)) || !DNS.equals(get(c, NAME)) || !"hostname".equals(get(c, MODE))) return false;
            boolean link = false;
            for (String ip : new String[]{"1.1.1.1", "8.8.8.8"}) link = link || within(5000, () -> {
                try (Socket s = n.getSocketFactory().createSocket()) {
                    s.connect(new InetSocketAddress(ip, 443), 4000);
                    return true;
                }
            });
            if (!link) return true; // nie działa cała sieć, więc to nie nasza sprawa
            for (String host : hosts().subList(0, 2)) if (within(8000, () -> n.getAllByName(host).length > 0)) return true;
            if (!dnsSuspect(c, net(c))) return false; // wróciło w trakcie sprawdzania
            synchronized (Prevent.class) {
                if (!p(c).getString("dns", "").startsWith("jest|")) return false;
                if (undo(c, "dns")) {
                    p(c).edit().putBoolean("dns_sam", true).commit();
                    Engine.log(c, "Wyłączyłem blokowanie reklam, bo jego serwer przestał odpowiadać i nie działał internet");
                    dnsNote(c, "Wyłączyłem blokowanie reklam", "Jego serwer przestał odpowiadać i przez to nie działał internet. Możesz je włączyć ponownie w ustawieniach Chłodnika.", new Intent(c, SettingsActivity.class));
                    return false;
                }
            }
            if (p(c).getBoolean("dns_znak", false)) return true; // jedno powiadomienie na awarię
            p(c).edit().putBoolean("dns_znak", true).commit();
            dnsNote(c, "Internet nie działa przez blokowanie reklam", "Serwer nie odpowiada, a telefon nie pozwala mi tego wyłączyć. Stuknij, znajdź „Prywatny DNS” i wybierz opcję automatyczną.",
                    new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            return true;
        } catch (InterruptedException e) {
            return true;
        } catch (RuntimeException e) {
            android.util.Log.w("Chlodnik", "sprawdzanie DNS: " + e);
            return true;
        } finally {
            CHECKING.set(false);
        }
    }

    private static void dnsNote(Context c, String title, String text, Intent open) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("siec", "Kłopot z internetem", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(22, new Notification.Builder(c, "siec").setSmallIcon(R.drawable.ic_stat).setGroup("siec").setAutoCancel(true)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(c, 22, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
    }

    private static boolean dnsOff(Context c) {
        String j = p(c).getString("dns", null);
        if (j == null) return true;
        String[] f = j.split("\\|", 3);
        String mode = f[1].equals("null") ? null : f[1], name = f[2].equals("null") ? null : f[2];
        // Inna nazwa niż nasza znaczy, że użytkownik ustawił to już po swojemu.
        if (DNS.equals(get(c, NAME))) {
            boolean set = "hostname".equals(get(c, MODE));
            if (set) put(c, MODE, mode);
            put(c, NAME, name);
            if (set && !Objects.equals(get(c, MODE), mode) || !Objects.equals(get(c, NAME), name)) return fail(c, "dns", "Nie udało się przywrócić DNS. Możesz to zrobić w ustawieniach sieci.");
            Engine.log(c, "Przywróciłem poprzedni DNS");
        }
        p(c).edit().remove("dns").commit();
        return true;
    }

    // --- praca w tle: woła strażnik przy zmianie stanu baterii, więc nic tu nie budzi telefonu ---

    private static long watched;
    private static Charge charge;
    private static long offSince;

    /** Tylko do testów: następny przebieg strażnika nie czeka minuty. */
    static void now() {
        watched = seen = 0;
        frosted = -110_000L;
        LAST.clear();
        Feeds.now();
    }

    /** Wątek Link.WORK. */
    static void watch(Context c) {
        try { look(c); } catch (RuntimeException e) { android.util.Log.w("Chlodnik", "strażnik: " + e); }
    }

    private static void look(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (now - watched < 50_000 && watched > 0) return;
        watched = now;
        boolean screen = c.getSystemService(PowerManager.class).isInteractive();
        Diagnoser.Env e = Engine.env(c);
        cable(c, e, screen, now);
        try { calm(c); } catch (Exception x) { android.util.Log.w("Chlodnik", "zrywy: " + x); }
        try { doze(c, screen, now); } catch (Exception x) { android.util.Log.w("Chlodnik", "wyłącznik do snu: " + x); }
        try { frost(c, now); } catch (Exception x) { android.util.Log.w("Chlodnik", "zamrażarka: " + x); }
        try { hush(c, now); } catch (Exception x) { android.util.Log.w("Chlodnik", "ciche granie: " + x); }
        if (screen) offSince = 0;
        else if (offSince == 0) offSince = now;
        else if (now - offSince > 120_000) Link.POOL.execute(() -> compile(c));
        Units.look(c, screen, now);
        Patch.renew(c);
        Patch.later(c, e);
    }

    private static void cable(Context c, Diagnoser.Env e, boolean screen, long now) {
        if (charge == null) charge = new Charge(p(c).getBoolean("lad_byl", false));
        boolean told = charge.told;
        double min = charge.step(now, e.charging, screen, e.temp, e.watts);
        if (charge.told != told) p(c).edit().putBoolean("lad_byl", charge.told).apply();
        if (min < 0 || !p(c).getBoolean("ladowanie", true)) return;
        long m = Math.max(1, Math.round(min));
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ladowanie", "Ostrzeżenie przy ładowaniu", NotificationManager.IMPORTANCE_LOW));
        String text = "Odłącz kabel albo odłóż telefon do końca ładowania, bo za około " + m + " min bateria przekroczy 38°.";
        nm.notify(21, new Notification.Builder(c, "ladowanie").setSmallIcon(R.drawable.ic_stat).setGroup("ladowanie").setAutoCancel(true)
                .setContentTitle("Ładowanie zaczyna grzać telefon").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, HomeActivity.class), PendingIntent.FLAG_IMMUTABLE)).build());
        Engine.log(c, String.format(new Locale("pl"), "Ostrzegłem przy ładowaniu: %.1f°, %.0f W, za %d min byłoby 38°", e.temp, e.watts, m));
    }

    private static long seen;
    private static final Map<String, Long> LAST = new HashMap<>();

    /** Zryw zatrzymujemy, zanim telefon będzie ciepły. Dane są już w czarnej skrzynce, dopiero podejrzany kosztuje pomiar. */
    private static void calm(Context c) throws Exception {
        List<pl.maciek.chlodnik.core.Detective.Row> rows = BlackBox.recent();
        if (rows.isEmpty() || rows.get(rows.size() - 1).t == seen) return;
        seen = rows.get(rows.size() - 1).t;
        if (RecordService.running) return; // w grze pilnuje tego tryb gry
        List<Runaway.Hit> hits = Runaway.find(rows);
        long now = SystemClock.elapsedRealtime();
        LAST.values().removeIf(t -> now - t > 3600_000L);
        hits.removeIf(h -> LAST.containsKey(h.name));
        if (hits.isEmpty()) return;
        Set<String> need = Tweaks.needed(c);
        List<Runaway.Hit> stop = new ArrayList<>();
        for (Runaway.Hit h : hits) {
            String no = spare(c, h.name, need);
            if (no == null && kills(c, h.name, "") >= 2) no = "wraca mimo zatrzymania, odinstaluj ją albo zaktualizuj";
            if (no == null) stop.add(h); else note(c, h, no);
        }
        if (stop.isEmpty() || !Link.ping(c)) return;
        boolean call = c.getSystemService(android.media.AudioManager.class).getMode() != android.media.AudioManager.MODE_NORMAL;
        for (Runaway.Hit h : stop) {
            if (h.name.equals(Feeds.hand)) continue;
            // Świeży pomiar: może już się uspokoiła, wróciła na ekran, gra muzykę albo nawiguje.
            Leave.Facts f = Feeds.facts(c, h.name);
            if (f.cpu < 15) { LAST.put(h.name, now - 50 * 60_000L); continue; } // cisza, wrócimy za 10 minut
            boolean feed = Feeds.feed(c, h.name);
            String why = call ? "trwa rozmowa" : Leave.busy(f, feed);
            if (why != null) {
                note(c, h, why + ", nie ruszam (stopień " + f.adj + (f.type.isEmpty() ? "" : " " + f.type) + ")");
                // TikTok potrafi dekodować wideo, którego nie widać. Decyzja należy do użytkownika, bo może właśnie słuchać.
                if (f.sound && feed && c.getSystemService(PowerManager.class).isInteractive()) ask(c, h.name, f.cpu);
                continue;
            }
            if (f.sleeping || !Leave.gone(f, false)) { LAST.put(h.name, now - 57 * 60_000L); continue; } // dopiero co z niej wyszedł, wrócimy za 3 minuty
            // „am kill" zostawia zapisany ekran apki, więc jest pierwszy, ale działa dopiero od stopnia 500 i nie zdejmuje usług.
            boolean soft = f.adj >= Leave.KILL;
            double left = halt(c, h.name, soft);
            if (soft && left >= h.cpu * 0.4) {
                Leave.Facts g = Feeds.facts(c, h.name);
                if (g.adj < Frost.CACHED && Leave.busy(g, feed) == null) left = halt(c, h.name, soft = false);
            }
            boolean ok = left < h.cpu * 0.4;
            note(c, h, (ok ? "zatrzymana" : "nie dała się zatrzymać") + ", teraz " + Math.round(left) + "% (stopień " + f.adj + (soft ? "" : ", mocniej") + ")");
            Engine.log(c, String.format(new Locale("pl"), "%s: %s zajmowała %.0f%% rdzenia przez %.0f min, teraz %.0f%%. Bateria %.1f°",
                    ok ? "Zatrzymałem zryw w tle" : "Zryw w tle nie ustąpił", Engine.label(c, h.name), h.cpu, h.minutes, left, Engine.temp(c)));
        }
    }

    /** Zatrzymuje i po 5 sekundach mierzy, ile zostało. */
    private static double halt(Context c, String pkg, boolean soft) throws Exception {
        if (soft) call(c, 15_000, "kill", pkg); else Feeds.stop(c, pkg, false);
        Thread.sleep(5000);
        return Feeds.work(c, pkg).cpu;
    }

    /** Dlaczego nie wolno zatrzymać tej apki, null = wolno. */
    static String spare(Context c, String pkg, Set<String> need) {
        ApplicationInfo i = null;
        try { i = c.getPackageManager().getApplicationInfo(pkg, 0); } catch (PackageManager.NameNotFoundException ignored) { }
        return i == null || (i.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && !Tweaks.feed(pkg) || Engine.protectedApp(c, pkg) ? "część systemu, tylko zapisuję"
                : Tweaks.keep(c).contains(pkg) ? "wybrana przez Ciebie, nie ruszam" : need.contains(pkg) || Tweaks.social(pkg) ? "nie ruszam, bo jest potrzebna"
                : i.category == ApplicationInfo.CATEGORY_GAME ? "gra, nie ruszam" : !Engine.prefs(c).getBoolean("autofix", true) ? "zatrzymywanie jest wyłączone" : null;
    }

    // --- zamrażarka ---

    /** Gdy zamrażanie jest wyłączone w Opcjach programisty albo przez producenta, włączamy je z powrotem i pamiętamy stary stan. */
    private static boolean frostOn(Context c) throws Exception {
        p(c).edit().putBoolean("mroz", true).commit();
        String now = Link.ready && !p(c).contains("mroz_old") ? call(c, 10_000, "raport", "zamrazanie") : "";
        if (Boolean.TRUE.equals(Frost.off(now))) {
            p(c).edit().putString("mroz_old", now.contains("cached_apps_freezer=disabled") ? "disabled" : "device_default").putInt("mroz_boot", Tweaks.boots(c)).putBoolean("mroz_restart", true).commit();
            if (!call(c, 8000, "zamrazarka", "enabled").endsWith("enabled")) p(c).edit().remove("mroz_old").putBoolean("mroz_restart", false).commit();
            else Engine.log(c, "Zamrażanie apek było wyłączone w telefonie, włączyłem je. Zadziała po ponownym uruchomieniu");
        }
        return guard(c);
    }

    private static boolean frostOff(Context c) {
        p(c).edit().putBoolean("mroz", false).commit();
        String old = p(c).getString("mroz_old", null);
        if (old == null) return true;
        try {
            if (!call(c, 8000, "zamrazarka", old).endsWith(old)) return fail(c, "mroz", "Nie udało się przywrócić zamrażania. Sprawdź, czy pełny dostęp działa.");
        } catch (Exception e) {
            return fail(c, "mroz", "Nie udało się przywrócić zamrażania. Sprawdź, czy pełny dostęp działa.");
        }
        p(c).edit().remove("mroz_old").remove("mroz_restart").commit();
        return true;
    }

    private static final Frost.Watch COLD = new Frost.Watch();
    private static long frosted = -110_000L;

    /** Tylko apki, które w pamięci pracują długo albo raz za razem. Drobne pobudki zostawiamy Androidowi, bo zamrożenie też kosztuje. */
    private static void frost(Context c, long now) throws Exception {
        if (!Link.ready || !p(c).getBoolean("mroz", true) || p(c).getBoolean("nie_mroz", false) || !refusal(c, "mroz").isEmpty()) return;
        if (p(c).getBoolean("mroz_restart", false) && p(c).getInt("mroz_boot", -1) != Tweaks.boots(c)) p(c).edit().putBoolean("mroz_restart", false).commit();
        if (now - frosted < 110_000L && now >= frosted) return;
        frosted = now;
        Map<String, Frost.Act> todo = COLD.step(now, call(c, 8000, "tlo", "zimne"));
        if (todo.isEmpty()) return;
        Set<String> need = Tweaks.needed(c), stopped = new java.util.HashSet<>();
        List<String> log = frozen(c);
        int n = 0;
        for (Map.Entry<String, Frost.Act> x : todo.entrySet()) {
            String name = x.getKey(), pkg = Frost.pkg(name), no = spare(c, pkg, need);
            // Android sam zamraża odłożone apki, więc gra też może stać. Komunikatory, zegarki i wybrane przez użytkownika zostają.
            boolean game = no != null && no.startsWith("gra");
            if (no != null && !game || pkg.equals(Feeds.hand) || stopped.contains(pkg)) continue;
            double cpu = COLD.cpu.getOrDefault(name, 0.0);
            // Cztery razy w godzinę: taniej ją zakończyć. Ale gdy i to nie pomaga, zostaje samo zamrażanie.
            if (x.getValue() == Frost.Act.KILL && !game && kills(c, pkg, "w pamięci: ") < 2) {
                stopped.add(pkg);
                COLD.forget(pkg);
                Runaway.Hit h = new Runaway.Hit();
                h.name = pkg; h.cpu = cpu; h.minutes = 60;
                call(c, 15_000, "kill", pkg);
                note(c, h, "w pamięci: zatrzymana, bo budziła się cztery razy w godzinę");
                continue;
            }
            p(c).edit().putString("mroz_said", cut(call(c, 8000, "zamroz", name))).commit();
            Thread.sleep(1500);
            double left = 0;
            for (ProcSampler.Proc k : ProcSampler.decode(call(c, 8000, "sample", "2000"))) if (k.name.equals(name)) left += k.cpu;
            boolean ok = left < 1;
            if (ok) n++;
            log.add(0, System.currentTimeMillis() + "|" + name + "|" + Math.round(cpu * 10) / 10.0 + "|" + (ok ? 0 : left));
        }
        int all = p(c).getInt("mroz_n", 0);
        if (all == 0 && n > 0) Engine.log(c, "Zamrażarka działa: " + Engine.label(c, Frost.pkg(log.get(0).split("\\|")[1])) + " stoi w pamięci i nie zużywa procesora");
        p(c).edit().putInt("mroz_n", all + n).putString("mroz_log", String.join("\n", log.subList(0, Math.min(40, log.size())))).commit();
    }

    /** Ostatnie zamrożenia: czas|proces|% przed|% po. */
    static List<String> frozen(Context c) {
        List<String> l = new ArrayList<>(Arrays.asList(p(c).getString("mroz_log", "").split("\n")));
        l.removeIf(String::isEmpty);
        return l;
    }

    static String frostSaid(Context c) { return p(c).getString("mroz_said", ""); }

    private static void ask(Context c, String pkg, double cpu) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        nm.createNotificationChannel(new android.app.NotificationChannel("tlo", "Apki grające w tle", android.app.NotificationManager.IMPORTANCE_LOW));
        String text = "Zajmuje teraz " + Math.round(cpu) + "% rdzenia, choć jej nie widać. Jeśli jej słuchasz, nic nie rób.";
        nm.notify(23, new android.app.Notification.Builder(c, "tlo").setSmallIcon(R.drawable.ic_stat).setGroup("tlo").setAutoCancel(true).setTimeoutAfter(20 * 60_000L)
                .setContentTitle(Engine.label(c, pkg) + " grzeje telefon w tle").setContentText(text).setStyle(new android.app.Notification.BigTextStyle().bigText(text))
                .addAction(new android.app.Notification.Action.Builder(null, "Zatrzymaj", WatchService.action(c, 23, "wyjscie", "stop", pkg)).build()).build());
    }

    // --- wyłącznik do snu ---

    private static int slept;

    /** Ktoś zasnął przy muzyce albo TikToku: po godzinie ze zgaszonym ekranem raz wciskamy pauzę. Tylko gdy sam to włączył. */
    private static void doze(Context c, boolean screen, long now) throws Exception {
        if (screen) { slept = 0; return; }
        SharedPreferences q = Engine.prefs(c);
        android.media.AudioManager a = c.getSystemService(android.media.AudioManager.class);
        if (!q.getBoolean("sen", false) || slept >= 3 || offSince == 0 || now - offSince < q.getInt("sen_min", 60) * 60_000L
                || a.getMode() != android.media.AudioManager.MODE_NORMAL || !a.isMusicActive()) return;
        slept++;
        for (int k : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP})
            a.dispatchMediaKeyEvent(new android.view.KeyEvent(k, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE));
        Thread.sleep(3000);
        if (a.isMusicActive() && Link.ready) { call(c, 8000, "pauza"); Thread.sleep(3000); }
        boolean ok = !a.isMusicActive();
        if (ok || slept == 3) Engine.log(c, ok ? "Wyłącznik do snu: wcisnąłem pauzę" : "Wyłącznik do snu: apka nie przyjęła pauzy");
        if (ok) slept = 3;
    }

    private static final Silent SILENT = new Silent();
    private static final Map<String, Long> TOLD = new HashMap<>();

    /** Apki, które trzymają dźwięk, choć nic nie odtwarzają: przez nie telefon nie zasypia. */
    private static Set<String> quiet(Context c, Set<String> play) throws Exception {
        String[] s = call(c, 8000, "raport", "dzwiek").split("(?m)^==$", 2);
        Set<String> out = new java.util.HashSet<>();
        play.addAll(Silent.playing(s.length > 1 ? s[1] : ""));
        for (int uid : Silent.uids(s[0])) {
            String[] p = Engine.packages(c.getPackageManager(), uid);
            if (p != null && p.length == 1 && !play.contains(p[0]) && !p[0].equals(c.getPackageName())) out.add(p[0]);
        }
        return out;
    }

    private static void hush(Context c, long now) throws Exception {
        if (!Link.ready) return;
        Set<String> play = new java.util.HashSet<>();
        Map<String, Long> hits = SILENT.step(now, quiet(c, play));
        TOLD.values().removeIf(t -> now - t > 3600_000L);
        hits.keySet().removeIf(TOLD::containsKey);
        if (hits.isEmpty()) return;
        Set<String> need = Tweaks.needed(c);
        for (Map.Entry<String, Long> x : hits.entrySet()) {
            if (x.getKey().equals(Feeds.hand)) continue;
            Leave.Facts f = Feeds.facts(c, x.getKey());
            Runaway.Hit h = new Runaway.Hit();
            h.name = x.getKey();
            h.cpu = f.cpu;
            h.minutes = x.getValue();
            String no = spare(c, h.name, need);
            // Od stopnia 500 jak dotąd. Bliżej ekranu ruszamy tylko apkę, która sama dała głośność zero i nic innego nie robi.
            boolean soft = f.adj >= Leave.KILL;
            String why = Leave.busy(f, Tweaks.feed(h.name));
            if (no == null && !soft && why != null) {
                if (why.startsWith("jest na")) continue;
                no = why + ", nie ruszam";
            }
            if (no == null && !soft && !Leave.gone(f, false)) continue;
            if (no == null && kills(c, h.name, "cichy dźwięk: ") >= 6) no = "wraca mimo zatrzymania";
            if (no != null) {
                TOLD.put(h.name, now);
                note(c, h, "cichy dźwięk: " + no);
                continue;
            }
            if (soft) call(c, 15_000, "kill", h.name); else Feeds.stop(c, h.name, false);
            Thread.sleep(4000);
            boolean ok = !quiet(c, new java.util.HashSet<>()).contains(h.name);
            SILENT.forget(h.name);
            if (!ok) TOLD.put(h.name, now);
            note(c, h, "cichy dźwięk: " + (ok ? "zatrzymana" : "nie dała się zatrzymać"));
            Engine.log(c, Engine.label(c, h.name) + (ok ? ": zatrzymana, bo od " : ": nie dała się zatrzymać, a od ") + x.getValue() + " min po cichu trzymała włączony dźwięk");
        }
    }

    /** Ile razy zatrzymana w ostatnich 6 godzinach. Zatrzymywanie w kółko kosztuje więcej niż pomaga. */
    private static int kills(Context c, String pkg, String why) {
        int n = 0;
        for (String l : bursts(c)) {
            String[] f = l.split("\\|", 5);
            if (f.length == 5 && f[1].equals(pkg) && (f[4].startsWith(why + "zatrzymana") || f[4].startsWith(why + "nie dała")) && System.currentTimeMillis() - Long.parseLong(f[0]) < 6 * 3600_000L) n++;
        }
        return n;
    }

    static synchronized void note(Context c, Runaway.Hit h, String what) {
        LAST.put(h.name, SystemClock.elapsedRealtime());
        List<String> l = bursts(c);
        l.add(0, System.currentTimeMillis() + "|" + h.name + "|" + Math.round(h.cpu) + "|" + Math.round(h.minutes) + "|" + what);
        p(c).edit().putString("zrywy", String.join("\n", l.subList(0, Math.min(30, l.size())))).apply();
    }

    private static final AtomicBoolean COMPILING = new AtomicBoolean();

    /** Raz na wersję systemu. Każda apka osobno, więc przerwane dokończy się przy następnym zgaszeniu ekranu. */
    private static void compile(Context c) {
        if (!compiling(c) || !calmPhone(c)) return;
        if (!COMPILING.compareAndSet(false, true)) return;
        try {
            if (!Link.ping(c)) return;
            if (!build().equals(p(c).getString("komp_dla", ""))) {
                List<String> l = popular(c);
                if (l.isEmpty()) return; // bez dostępu do użycia i przeglądarki nie wiadomo, co przygotować
                p(c).edit().putString("komp_dla", build()).putString("komp_lista", String.join(",", l)).putInt("komp_ok", 0).remove("komp_fail").commit();
            }
            List<String> todo = new ArrayList<>(Arrays.asList(p(c).getString("komp_lista", "").split(",")));
            while (!todo.isEmpty() && !todo.get(0).isEmpty()) {
                if (!calmPhone(c)) return;
                String pkg = todo.remove(0), out;
                // Skreślona przed próbą: apka, na której coś się wiesza, nie zablokuje reszty.
                p(c).edit().putString("komp_lista", String.join(",", todo)).commit();
                try {
                    out = call(c, 300_000, "compile", pkg);
                } catch (Exception e) {
                    if (!Link.ping(c)) { // to moduł zniknął, a nie apka zawiniła
                        todo.add(0, pkg);
                        p(c).edit().putString("komp_lista", String.join(",", todo)).commit();
                        return;
                    }
                    out = "brak odpowiedzi: " + e.getMessage();
                }
                if (out.contains("Success")) p(c).edit().putInt("komp_ok", p(c).getInt("komp_ok", 0) + 1).commit();
                else p(c).edit().putString("komp_fail", p(c).getString("komp_fail", "") + pkg + ": " + cut(out) + "\n").commit();
            }
            p(c).edit().putString("komp_build", build()).commit();
            int ok = p(c).getInt("komp_ok", 0);
            Engine.log(c, ok > 0 ? "Po aktualizacji systemu przygotowałem apki: " + ok : "Telefon nie pozwolił przygotować apek po aktualizacji");
        } finally {
            COMPILING.set(false);
        }
    }

    private static boolean calmPhone(Context c) {
        return !c.getSystemService(PowerManager.class).isInteractive() && !RecordService.running && !Cool.active(c) && Engine.temp(c) < 33
                && c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) > 40;
    }

    /** Domyślna przeglądarka i pięć najczęściej używanych apek, bez gier: ich praca i tak idzie poza tym kodem. */
    private static List<String> popular(Context c) {
        PackageManager pm = c.getPackageManager();
        List<String> l = new ArrayList<>();
        ResolveInfo web = pm.resolveActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_DEFAULT_ONLY);
        if (web != null && Engine.browsers(c).contains(web.activityInfo.packageName) && pm.getLaunchIntentForPackage(web.activityInfo.packageName) != null) l.add(web.activityInfo.packageName);
        for (String x : Tweaks.favourites(c)) try {
            if (l.size() < 6 && !l.contains(x) && !x.startsWith("com.riotgames.") && pm.getApplicationInfo(x, 0).category != ApplicationInfo.CATEGORY_GAME) l.add(x);
        } catch (PackageManager.NameNotFoundException ignored) { }
        return l;
    }
}
