package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Leave;
import pl.maciek.chlodnik.core.Runaway;

/**
 * Apki do przewijania po wyjściu z nich często dalej pracują. „am stop-app" kończy ich procesy i usługi, ale nie odcina
 * powiadomień, budzików ani zadań. Kosztuje tyle, że przy powrocie apka startuje od nowa, więc ruszamy tylko naprawdę pracujące.
 */
final class Feeds extends Unit {
    /** Średnie zużycie procesora od poprzedniego wpisu czarnej skrzynki, wszystkie apki. */
    static volatile Map<String, Double> load = new HashMap<>();
    /** Ta apka jest właśnie zatrzymywana, więc inne zasady jej nie ruszają. */
    static volatile String hand = "";

    private static volatile boolean busy;
    private static Set<String> steady = new HashSet<>();
    private static final Map<String, Long> NEXT = new java.util.concurrent.ConcurrentHashMap<>();

    Feeds() { super("wyjscie", "Koniec pracy po wyjściu", "Facebook i podobne apki zatrzymuję, gdy po wyjściu z nich dalej pracują.", true, true); }

    static boolean feed(Context c, String pkg) {
        return Tweaks.feed(pkg) || Arrays.asList(p(c).getString("wyjscie_tez", "").split(",")).contains(pkg); // drugie: apka testowa
    }

    static Leave.Facts facts(Context c, String pkg) throws Exception { return Leave.parse(pkg, Link.call(c, 20_000, "tlo", "stan", pkg)); }

    /** Procesor i stopień teraz; stopień 1001 = nie ma żadnego procesu. */
    static Leave.Facts work(Context c, String pkg) throws Exception { return Leave.parse(pkg, Link.call(c, 12_000, "tlo", "praca", "3000", pkg)); }

    static String stop(Context c, String pkg, boolean force) throws Exception {
        return force ? call(c, 15_000, "tlo", "stop", pkg, "mimo") : call(c, 15_000, "tlo", "stop", pkg);
    }

    /** Tylko do testów. */
    static void now() { NEXT.clear(); }

    // --- dziennik ---

    private static synchronized List<Leave.Stop> stops(Context c) { return Leave.Stop.parse(p(c).getString("wyjscie_log", "")); }

    /** Dopisuje nowe zatrzymanie albo podmienia wpis z tą samą chwilą i apką. */
    private static synchronized void save(Context c, Leave.Stop s) {
        List<Leave.Stop> l = stops(c);
        int at = -1;
        for (int i = 0; i < l.size(); i++) if (l.get(i).t == s.t && l.get(i).pkg.equals(s.pkg)) at = i;
        if (at < 0) l.add(0, s); else l.set(at, s);
        List<String> out = new ArrayList<>();
        for (Leave.Stop x : l.subList(0, Math.min(60, l.size()))) out.add(x.line());
        p(c).edit().putString("wyjscie_log", String.join("\n", out)).commit();
    }

    /** Odmowy: czas|apka|%|stopień i jego powód wg Androida|dlaczego|ile razy. */
    private static synchronized void refuse(Context c, String pkg, Leave.Facts f, String why) {
        List<String> l = new ArrayList<>(Arrays.asList(p(c).getString("wyjscie_nie", "").split("\n")));
        int n = 1;
        for (String x : new ArrayList<>(l)) {
            String[] a = x.split("\\|");
            if (a.length == 6 && !(a[1].equals(pkg) && a[4].equals(why))) continue;
            l.remove(x);
            if (a.length == 6 && System.currentTimeMillis() - Long.parseLong(a[0]) < 48 * 3600_000L) n += Integer.parseInt(a[5]);
        }
        l.add(0, System.currentTimeMillis() + "|" + pkg + "|" + Math.round(f.cpu) + "|" + f.adj + (f.type.isEmpty() ? "" : " " + f.type) + "|" + why + "|" + n);
        p(c).edit().putString("wyjscie_nie", String.join("\n", l.subList(0, Math.min(12, l.size())))).commit();
    }

    // --- strażnik ---

    @Override void look(Context c, boolean screen, long now) {
        List<Detective.Row> rows = BlackBox.recent();
        if (rows.isEmpty()) return;
        // Czy użytkownik wrócił do zatrzymanej apki: jeśli szybko, następnym razem dostanie ona więcej czasu.
        for (Leave.Stop s : stops(c)) if (s.user < 0 && System.currentTimeMillis() - s.t < 3600_000L)
            for (Detective.Row r : rows) if (s.user < 0 && r.t > s.t && s.pkg.equals(r.app)) {
                s.user = (int) ((r.t - s.t) / 60_000);
                save(c, s);
            }
        Detective.Row last = rows.get(rows.size() - 1);
        Map<String, Double> cpu = new HashMap<>(load);
        for (Map.Entry<String, Double> x : last.cpu.entrySet()) cpu.merge(x.getKey(), x.getValue(), Math::max);
        Set<String> hot = new HashSet<>();
        for (Map.Entry<String, Double> x : cpu.entrySet()) if (x.getValue() >= Leave.CPU && !x.getKey().equals(last.app) && feed(c, x.getKey())) hot.add(x.getKey());
        Set<String> before = steady;
        steady = hot;
        if (hot.isEmpty() || busy || !Link.ready || RecordService.running || System.currentTimeMillis() - last.t > 3 * 60_000L
                || c.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) return; // rozmowa
        List<String> todo = new ArrayList<>(hot);
        todo.removeIf(x -> now < NEXT.getOrDefault(x, 0L));
        if (todo.isEmpty()) return;
        busy = true;
        Link.POOL.execute(() -> {
            try {
                List<Leave.Stop> done = new ArrayList<>();
                for (String pkg : todo) {
                    Leave.Stop s = leave(c, pkg, before.contains(pkg));
                    if (s != null) done.add(s);
                }
                if (!done.isEmpty()) check(c, done);
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "wyjście: " + e);
            } finally {
                hand = "";
                busy = false;
            }
        });
    }

    private static Leave.Stop leave(Context c, String pkg, boolean long2) throws Exception {
        long now = SystemClock.elapsedRealtime(), t = System.currentTimeMillis();
        if (Engine.protectedApp(c, pkg) || Tweaks.keep(c).contains(pkg)) { NEXT.put(pkg, now + 3600_000L); return null; }
        Leave.Facts f = facts(c, pkg);
        if (f.cpu < Leave.CPU && !long2) return null; // właśnie się uspokoiła
        String why = Leave.busy(f, true);
        if (why != null) {
            NEXT.put(pkg, now + 5 * 60_000L);
            if (!why.startsWith("jest na")) refuse(c, pkg, f, why);
            return null;
        }
        List<Leave.Stop> old = stops(c);
        if (!Leave.gone(f, Leave.quick(old, pkg, t))) return null;
        boolean self = Double.isNaN(f.off);
        if (self && Leave.returns(old, pkg, t) >= 3) {
            NEXT.put(pkg, now + 3600_000L);
            refuse(c, pkg, f, "wraca mimo zatrzymania, trzeba ją ograniczyć");
            Set<String> l = names(c, "wyjscie_wraca");
            if (l.add(pkg)) {
                p(c).edit().putString("wyjscie_wraca", String.join(",", l)).commit();
                Engine.log(c, Engine.label(c, pkg) + " sama wstaje po zatrzymaniu i dalej pracuje. Możesz ją ograniczyć na ekranie głównym");
            }
            return null;
        }
        boolean dark = !c.getSystemService(PowerManager.class).isInteractive();
        if (f.sleeping && !dark) return null;
        hand = pkg;
        String said = stop(c, pkg, f.sleeping);
        if (!said.startsWith("ok")) return null; // wróciła na ekran w ostatniej chwili
        NEXT.put(pkg, now + 2 * 60_000L);
        Leave.Stop s = new Leave.Stop();
        s.t = t; s.pkg = pkg; s.adj = f.adj; s.self = self;
        s.before = Math.max(f.cpu, long2 ? load.getOrDefault(pkg, 0.0) : 0);
        save(c, s);
        return s;
    }

    /** Pomiar po 5 i po 60 sekundach. Czekanie nie budzi telefonu. */
    private static void check(Context c, List<Leave.Stop> l) throws Exception {
        Thread.sleep(5000);
        for (Leave.Stop s : l) {
            s.after = work(c, s.pkg).cpu;
            save(c, s);
            boolean ok = s.after < s.before * 0.4;
            Runaway.Hit h = new Runaway.Hit();
            h.name = s.pkg; h.cpu = s.before; h.minutes = 2;
            Prevent.note(c, h, "po wyjściu: " + (ok ? "zatrzymana" : "nie dała się zatrzymać") + ", teraz " + Math.round(s.after) + "%");
            Engine.log(c, Engine.label(c, s.pkg) + (ok ? ": zatrzymana po wyjściu, bo dalej pracowała (" : ": nie dała się zatrzymać po wyjściu (") + Math.round(s.before) + "% → " + Math.round(s.after) + "%)");
        }
        hand = "";
        Thread.sleep(52_000);
        for (Leave.Stop s : l) {
            Leave.Facts f = work(c, s.pkg);
            if (f.adj < Leave.VISIBLE) s.user = 0;
            else {
                s.later = f.cpu;
                if (f.adj > 1000) s.state = "nie działa";
                else {
                    String why = facts(c, s.pkg).start;
                    s.state = "wstała sama" + (why.isEmpty() ? "" : " (" + why + ")") + (f.cpu >= Leave.CPU ? " i pracuje" : ", ale jest cicho");
                }
            }
            save(c, s);
        }
    }

    // --- decyzje użytkownika ---

    @Override void act(Context c, String action, Intent i) throws Exception {
        if ("stop".equals(action)) halt(c, i.getStringExtra("co"));
        else if (action != null && action.startsWith("ogranicz ")) limit(c, action.substring(9));
    }

    /** Przycisk z powiadomienia: użytkownik sam kończy apkę, która gra w tle. */
    private static void halt(Context c, String pkg) throws Exception {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        String name = Engine.label(c, pkg), text;
        if (Engine.protectedApp(c, pkg)) text = "Tej apki nie ruszam, bo jest potrzebna systemowi.";
        else if (!Link.ping(c)) text = "Najpierw włącz pełny dostęp.";
        else {
            double was = work(c, pkg).cpu;
            stop(c, pkg, true);
            Thread.sleep(3000);
            double now = work(c, pkg).cpu;
            text = now < Math.max(5, was * 0.4) ? "Zużycie procesora spadło z " + Math.round(was) + "% do " + Math.round(now) + "%. Powiadomienia dalej będą przychodzić." : "Apka nie dała się zatrzymać. Otwórz ją i zamknij sam.";
            Engine.log(c, name + ": zatrzymana przyciskiem, " + Math.round(was) + "% → " + Math.round(now) + "%");
        }
        nm.notify(23, new Notification.Builder(c, "tlo").setSmallIcon(R.drawable.ic_stat).setGroup("tlo").setAutoCancel(true).setTimeoutAfter(5 * 60_000L)
                .setContentTitle(name).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).build());
    }

    private static Set<String> names(Context c, String key) {
        Set<String> s = new java.util.TreeSet<>(Arrays.asList(p(c).getString(key, "").split(",")));
        s.remove("");
        return s;
    }

    /** Zakaz pracy w tle dla apki, która wraca mimo zatrzymania. Stary stan zostaje zapisany. */
    private static void limit(Context c, String pkg) throws Exception {
        if (!names(c, "wyjscie_wraca").contains(pkg) || !Link.ping(c)) return;
        String old = call(c, 15_000, "patchread", pkg);
        if (!old.endsWith("ignore")) {
            if (!p(c).edit().putString("wyjscie_o_" + pkg, old).commit()) return;
            String now = call(c, 15_000, "patchset", pkg, "restricted", "ignore").split("\n")[0];
            if (!now.endsWith("ignore") && !now.startsWith("restricted")) {
                p(c).edit().remove("wyjscie_o_" + pkg).commit();
                Prevent.fail(c, "wyjscie", "Telefon nie pozwala ograniczyć tej apki. Zrób to w jej ustawieniach, w części o baterii.");
                Engine.log(c, "Telefon nie pozwolił ograniczyć: " + Engine.label(c, pkg));
            } else Engine.log(c, Engine.label(c, pkg) + ": nie pracuje już w tle, dopóki jej nie otworzysz");
        }
        Set<String> l = names(c, "wyjscie_wraca");
        l.remove(pkg);
        p(c).edit().putString("wyjscie_wraca", String.join(",", l)).commit();
    }

    @Override boolean restore(Context c) throws Exception {
        boolean ok = true;
        for (String k : new ArrayList<>(p(c).getAll().keySet())) if (k.startsWith("wyjscie_o_")) {
            String[] old = p(c).getString(k, "").split(" ");
            String pkg = k.substring(10);
            boolean gone = false;
            try { c.getPackageManager().getPackageInfo(pkg, 0); } catch (android.content.pm.PackageManager.NameNotFoundException e) { gone = true; }
            if (!gone) {
                String now = call(c, 15_000, "patchset", pkg, old[0], old.length > 1 ? old[1] : "default").split("\n")[0];
                if (now.endsWith("ignore")) { ok = false; continue; }
            }
            p(c).edit().remove(k).commit();
        }
        return ok;
    }

    @Override List<Tip> tips(Context c) {
        List<Tip> l = new ArrayList<>();
        for (String pkg : names(c, "wyjscie_wraca")) if (l.isEmpty()) l.add(new Tip("wyjscie_" + pkg, Engine.label(c, pkg) + " wraca mimo zatrzymania",
                "Sama się włącza i pracuje w tle. Mogę jej tego zabronić, ale powiadomienia mogą się spóźniać.", "Ogranicz", null, "ogranicz " + pkg));
        return l;
    }

    // --- raport ---

    @Override List<String> report(Context c) {
        long now = System.currentTimeMillis();
        List<String> l = new ArrayList<>(Leave.summary(stops(c), now));
        if (l.size() > 3) l = new ArrayList<>(l.subList(0, 3));
        List<String> no = new ArrayList<>();
        for (String x : p(c).getString("wyjscie_nie", "").split("\n")) {
            String[] a = x.split("\\|");
            if (a.length == 6 && now - Long.parseLong(a[0]) < 48 * 3600_000L && no.size() < 4) no.add(a[1] + " " + a[2] + "% (" + a[3] + "): " + a[4] + " x" + a[5]);
        }
        if (!no.isEmpty()) l.add("Nie ruszałem: " + String.join("; ", no));
        List<String> held = new ArrayList<>();
        for (String k : p(c).getAll().keySet()) if (k.startsWith("wyjscie_o_")) held.add(k.substring(10));
        if (!held.isEmpty()) l.add("Bez pracy w tle, za zgodą użytkownika: " + String.join(", ", held));
        if (!names(c, "wyjscie_wraca").isEmpty()) l.add("Trzeba ograniczyć, czeka na użytkownika: " + String.join(", ", names(c, "wyjscie_wraca")));
        return l;
    }

    @Override List<String[]> data(Context c) {
        double a = 0, b = 0;
        int n = 0, self = 0, user = 0;
        for (Leave.Stop s : stops(c)) if (System.currentTimeMillis() - s.t < 48 * 3600_000L && s.after >= 0) {
            a += s.before; b += s.after; n++;
            if (s.self) self++;
            if (s.user >= 0 && s.user <= 10) user++;
        }
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{"wyjscie_ile", "" + n});
        if (n > 0) {
            l.add(new String[]{"wyjscie_przed", "" + Math.round(a / n)});
            l.add(new String[]{"wyjscie_po", "" + Math.round(b / n)});
            l.add(new String[]{"wyjscie_sama", "" + self});
            l.add(new String[]{"wyjscie_szybki_powrot", "" + user});
        }
        return l;
    }
}
