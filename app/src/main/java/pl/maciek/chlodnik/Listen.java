package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pl.maciek.chlodnik.core.Cure;
import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Dumps;
import pl.maciek.chlodnik.core.Silent;

/**
 * Ktoś zasypia przy dźwięku, a apka przy zgaszonym ekranie dalej ciężko pracuje. Po kolei sprawdzamy, co zmniejsza jej pracę,
 * i zostawiamy tylko to, co zmierzone pomaga. Dźwięk jest ważniejszy: gdy stanie, zmiana znika, a granie wraca.
 */
final class Listen extends Unit {
    private static final long LEAD = 25_000, WINDOW = 20_000, SETTLE = 15_000, STEP = 5_000, HOLD = 120_000;
    private static final String[] TIKTOK = {"com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"};
    private static final String[] NAV = {"com.google.android.apps.maps", "com.waze", "pl.neptis.yanosik", "pl.aqurat.automapa", "com.sygic", "com.here.", "com.tomtom",
            "app.organicmaps", "com.mapswithme", "net.osmand", "com.generalmagic", "cz.seznam.mapy", "com.google.android.projection.gearhead"};

    private static final ExecutorService LOOP = Executors.newSingleThreadExecutor();
    /** Pilnuje, żeby zapalony ekran nie wszedł między sprawdzenie a zmianę. */
    private static final Object LOCK = new Object();
    private static final Object BELL = new Object();
    /** Rośnie przy każdej zmianie ekranu i przy wyłączeniu metody; stara pętla wtedy się kończy. */
    private static volatile int round;
    private static volatile boolean busy, changed;
    private static volatile long off;
    private static long tried;

    private enum End { OK, SCREEN, QUIET }

    private static final class Who { String pkg, version; int uid; boolean bySession; String outs; Set<Integer> others = new TreeSet<>(); }

    Listen() { super("sluchanie", "Oszczędne słuchanie", "Gdy słuchasz ze zgaszonym ekranem, ograniczam to, czego nie widać. Dźwięku nie wyłączam.", true, true); }

    private static SharedPreferences q(Context c) { return c.getSharedPreferences("sluchanie", Context.MODE_PRIVATE); }
    private static Cure.Memory memory(Context c) { return Cure.Memory.parse(q(c).getString("pamiec", "")); }
    private static void save(Context c, Cure.Memory m) { q(c).edit().putString("pamiec", m.text()).commit(); }
    /** Czasy skraca tylko test: „tempo” to procent zwykłego czasu. */
    private static long t(Context c, long ms) { return ms * q(c).getInt("tempo", 100) / 100; }
    private static Set<String> active(Context c) { return new TreeSet<>(q(c).getStringSet("zmiany", new TreeSet<>())); }

    /** Stan cieplny telefonu jest teraz przez nas podniesiony, więc nie mówi prawdy o upale. */
    static boolean fever(Context c) { return active(c).contains(Cure.HEAT); }

    // --- kiedy ---

    @Override void screen(Context c, boolean on) {
        int r = ring();
        if (!on) {
            off = SystemClock.elapsedRealtime();
            start(c, r, LEAD);
            return;
        }
        off = 0;
        for (int i = 0; i < 10 && r == round && !back(c); i++) SystemClock.sleep(3000); // moduł może właśnie wstawać
    }

    @Override void look(Context c, boolean screen, long now) {
        if (screen) { if (!busy && !active(c).isEmpty()) back(c); return; }
        if (busy) return;
        if (off == 0) { off = now; start(c, round, LEAD); return; } // usługa wstała przy zgaszonym ekranie
        // Granie zaczęło się albo wróciło później. Dane są już w czarnej skrzynce, więc sprawdzenie nic nie kosztuje.
        List<Detective.Row> rows = BlackBox.recent();
        Detective.Row last = rows.isEmpty() ? null : rows.get(rows.size() - 1);
        if (last == null || last.screen || now - tried < 5 * 60_000L || last.cpu.values().stream().noneMatch(x -> x >= Cure.HEAVY)) return;
        start(c, round, 0);
    }

    @Override boolean undo(Context c) throws Exception { ring(); return super.undo(c); }
    @Override boolean restore(Context c) { ring(); return back(c); }

    private static int ring() { synchronized (BELL) { round++; BELL.notifyAll(); return round; } }

    private void start(Context x, int r, long lead) {
        Context c = x.getApplicationContext();
        LOOP.execute(() -> {
            if (r != round) return;
            busy = true;
            try {
                night(c, r, lead);
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "słuchanie", e);
            } finally {
                back(c);
                busy = false;
            }
        });
    }

    /** Czeka; false, gdy ekran się zapalił albo metodę wyłączono. */
    private boolean rest(Context c, int r, long ms) throws InterruptedException {
        long end = SystemClock.elapsedRealtime() + ms;
        synchronized (BELL) {
            for (long left; r == round && !changed && (left = end - SystemClock.elapsedRealtime()) > 0; ) BELL.wait(left);
        }
        return r == round && on(c) && !c.getSystemService(PowerManager.class).isInteractive();
    }

    // --- zmiany ---

    private static boolean use(Context c, int r, String cure, Who w) throws Exception {
        synchronized (LOCK) {
            if (r != round || c.getSystemService(PowerManager.class).isInteractive()) return false;
            if (cure.equals(Cure.TRIM)) return call(c, 15_000, "sluchanie", cure, w.pkg, "" + w.uid).equals("ok");
            Set<String> s = active(c);
            s.add(cure);
            // Najpierw znacznik: po awarii apka będzie wiedziała, że ma co cofać.
            if (!q(c).edit().putStringSet("zmiany", s).putInt("boot", Tweaks.boots(c)).commit()) return false;
            boolean ok = false;
            try { ok = call(c, 15_000, "sluchanie", cure, "1").equals("ok"); } finally { if (!ok) back(c, cure); }
            return ok;
        }
    }

    private static boolean back(Context c) {
        boolean ok = true;
        for (String x : active(c)) ok &= back(c, x);
        return ok;
    }

    private static boolean back(Context c, String cure) {
        synchronized (LOCK) {
            Set<String> s = active(c);
            if (!s.contains(cure)) return true;
            // Restart telefonu zdejmuje obie zmiany sam.
            if (q(c).getInt("boot", -1) == Tweaks.boots(c)) try {
                call(c, 15_000, "sluchanie", cure, "0");
            } catch (Exception dead) {
                // Bez modułu cofa jego strażnik w powłoce (do 20 s). Oszczędzanie baterii umiemy zdjąć od razu sami.
                if (cure.equals(Cure.SAVER) && Link.canSwitch(c)) try { Settings.Global.putInt(c.getContentResolver(), "low_power", 0); } catch (RuntimeException ignored) { }
                PowerManager p = c.getSystemService(PowerManager.class);
                if (cure.equals(Cure.SAVER) ? p.isPowerSaveMode() : p.getCurrentThermalStatus() == PowerManager.THERMAL_STATUS_SEVERE) return false;
            }
            s.remove(cure);
            q(c).edit().putStringSet("zmiany", s).commit();
            return true;
        }
    }

    // --- co wolno ---

    /** Muzyka gra, to nie rozmowa i nikt inny teraz nie zmienia telefonu. */
    private static boolean free(Context c) {
        AudioManager a = c.getSystemService(AudioManager.class);
        return a.getMode() == AudioManager.MODE_NORMAL && a.isMusicActive() && !Cool.active(c) && !RecordService.running && Link.ping(c);
    }

    private static boolean nav(Context c, String pkg) {
        for (String x : NAV) if (pkg.startsWith(x)) return true;
        return category(c, pkg) == ApplicationInfo.CATEGORY_MAPS;
    }

    private static int category(Context c, String pkg) {
        try { return c.getPackageManager().getApplicationInfo(pkg, 0).category; } catch (PackageManager.NameNotFoundException e) { return ApplicationInfo.CATEGORY_UNDEFINED; }
    }

    /** Apka, której ktoś słucha: ma otwarty dźwięk, z sesją albo bez niej. Z kilku ta, która najwięcej pracuje. */
    private static Who who(Context c) throws Exception {
        String[] s = call(c, 8000, "raport", "dzwiek").split("(?m)^==$", 2);
        PackageManager pm = c.getPackageManager();
        List<Detective.Row> rows = BlackBox.recent();
        java.util.Map<String, Double> cpu = rows.isEmpty() ? new java.util.HashMap<>() : rows.get(rows.size() - 1).cpu;
        Set<String> found = new java.util.LinkedHashSet<>(), sound = new TreeSet<>(), guards = Engine.guards(c), keep = Tweaks.keep(c);
        for (int uid : Silent.uids(s[0])) {
            String[] p = Engine.packages(pm, uid);
            if (p != null) sound.add(p[0]);
        }
        found.addAll(sound);
        found.addAll(Silent.playing(s.length > 1 ? s[1] : ""));
        Who best = null;
        double most = -1;
        for (String p : found) {
            if (nav(c, p)) return null; // ktoś jedzie i słucha wskazówek
            if (guards.contains(p) || keep.contains(p) || Tweaks.social(p) && category(c, p) != ApplicationInfo.CATEGORY_AUDIO) continue;
            double x = cpu.getOrDefault(p, 0.0);
            if (x <= most) continue;
            Who w = new Who();
            try {
                w.uid = pm.getApplicationInfo(p, 0).uid;
                w.version = "" + pm.getPackageInfo(p, 0).getLongVersionCode();
            } catch (PackageManager.NameNotFoundException e) { continue; }
            w.pkg = p;
            w.bySession = !sound.contains(p);
            most = x;
            best = w;
        }
        if (best != null) best.outs = outs(c);
        return best;
    }

    /** Głośnik, słuchawki: po ich odłączeniu apka staje sama i nie wolno wciskać play. */
    private static String outs(Context c) {
        Set<String> s = new TreeSet<>();
        for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_OUTPUTS)) s.add(d.getType() + ":" + d.getId());
        return s.toString();
    }

    private static boolean plugged(Context c) { return Engine.env(c).charging; }

    // --- pomiar i słuch ---

    private static Cure.Shot shot(Context c, Who w) throws Exception { return Cure.Shot.parse(call(c, 10_000, "sluchanie", "stan", w.pkg, "" + w.uid)); }

    /** Mierzy przez ms (load może być null) i co sekundę słucha, czy dźwięk gra. Cisza to trzy sekundy z rzędu. */
    private End watch(Context c, int r, Who w, long ms, Cure.Load load) throws Exception {
        Cure.Shot last = shot(c, w);
        w.others.addAll(last.audio);
        AudioManager a = c.getSystemService(AudioManager.class);
        long end = SystemClock.elapsedRealtime() + ms, next = SystemClock.elapsedRealtime() + t(c, STEP);
        for (int quiet = last.plays(w.uid, w.bySession) ? 0 : 1; ; ) {
            if (!rest(c, r, Math.min(1000, Math.max(1, end - SystemClock.elapsedRealtime())))) return End.SCREEN;
            long now = SystemClock.elapsedRealtime();
            if (quiet == 0 && a.isMusicActive() && now < next && now < end) continue;
            Cure.Shot s = shot(c, w);
            if (load != null) {
                load.add(last, s);
                pl.maciek.chlodnik.core.Diagnoser.Env e = Engine.env(c);
                if (!e.charging) load.watts(e.watts);
            }
            last = s;
            next = now + t(c, STEP);
            quiet = s.plays(w.uid, w.bySession) ? 0 : quiet + 1;
            if (quiet >= (s.session.equals("2") ? 2 : 3)) // 2 = apka sama mówi, że stoi return End.QUIET;
            if (now >= end && quiet == 0) return End.OK;
        }
    }

    /** Granie stanęło tuż po zmianie. Zmiana znika od razu, a potem pytanie, kto to zrobił. False: użytkownik albo ktoś inny, nie wciskamy play. */
    private boolean ours(Context c, int r, Who w, long since) throws Exception {
        back(c);
        AudioManager a = c.getSystemService(AudioManager.class);
        SharedPreferences e = Engine.prefs(c);
        long now = SystemClock.elapsedRealtime();
        if (r != round || a.getMode() != AudioManager.MODE_NORMAL || !w.outs.equals(outs(c))) return false;
        if (e.getBoolean("sen", false) && now - off >= (e.getInt("sen_min", 60) - 1) * 60_000L) return false; // wyłącznik do snu
        for (int u : shot(c, w).audio) if (u != w.uid % 100000 && !w.others.contains(u)) return false; // dźwięk przejęła inna apka
        return !call(c, 10_000, "sluchanie", "pauza", "" + ((now - since) / 1000 + 2)).equals("tak");
    }

    /** Sekundy do powrotu dźwięku albo -1. Apce, która buforuje, dajemy chwilę, bo sama próbuje wrócić. */
    private int revive(Context c, int r, Who w) throws Exception {
        long from = SystemClock.elapsedRealtime();
        for (int i = 0; i < 20; i++) {
            Cure.Shot s = shot(c, w);
            if (s.plays(w.uid, w.bySession)) return (int) ((SystemClock.elapsedRealtime() - from) / 1000);
            if (s.buffers() ? i == 7 : i == 0 || i == 3 || i == 10) call(c, 8000, "sluchanie", "graj", w.pkg);
            if (!rest(c, r, 1000)) break;
        }
        return -1;
    }

    private void broke(Context c, int r, Who w, Cure.Memory m, String cure, long since, double first) throws Exception {
        if (!ours(c, r, w, since)) return;
        // Zapis przed wciskaniem play: nawet gdyby apka teraz zginęła, to lekarstwo już nie wróci.
        m.broke(w.pkg, w.version, cure, System.currentTimeMillis(), -1);
        save(c, m);
        int sec = revive(c, r, w);
        if (sec >= 0) {
            m.broke(w.pkg, w.version, cure, System.currentTimeMillis(), sec);
            save(c, m);
        }
        Engine.log(c, "Oszczędne słuchanie: " + Cure.name(cure) + " zatrzymuje dźwięk w " + Engine.label(c, w.pkg) + ", więc już tego nie użyję. " + (sec < 0 ? "Dźwięk sam nie wrócił" : "Dźwięk wrócił po " + sec + " s"));
        if (sec >= 0) hold(c, r, w, m, "", first);
    }

    // --- jedna noc ---

    private void night(Context c, int r, long lead) throws Exception {
        back(c); // resztki po apce, która zginęła
        if (!rest(c, r, t(c, lead))) return;
        tried = SystemClock.elapsedRealtime();
        if (!free(c)) return;
        Who w = who(c);
        if (w == null) return;
        Cure.Load now = new Cure.Load();
        if (watch(c, r, w, t(c, WINDOW), now) != End.OK || now.cpu() < Cure.HEAVY) return;
        double first = now.cpu();

        List<String> may = new ArrayList<>(Cure.ORDER);
        Set<String> gps = Dumps.gps(call(c, 10_000, "dump", "location"));
        if (gps != null) for (String p : gps) if (nav(c, p)) return;
        // Oszczędzanie baterii wyłącza GPS przy zgaszonym ekranie, a komuś może właśnie mierzyć trasę.
        if (gps == null || !gps.isEmpty() || plugged(c) || c.getSystemService(PowerManager.class).isPowerSaveMode()) may.remove(Cure.SAVER);
        call(c, 6000, "sluchanie", "pilnuj", "" + android.os.Process.myPid());

        Cure.Memory m = memory(c);
        // Bez zgody tylko to, co umiemy w całości odwrócić: zmiana daje się cofnąć, a apka odpowiada na przycisk play.
        if (!q(c).getBoolean("zgoda", false)) {
            may.remove(Cure.TRIM);
            boolean sure = call(c, 8000, "sluchanie", "przycisk", w.pkg).equals("tak");
            q(c).edit().putString("pytaj", sure ? "" : w.pkg).commit();
            if (!sure) { hold(c, r, w, m, "", first); return; }
        }
        List<String> good = m.good(w.pkg);
        good.retainAll(may);
        long since = SystemClock.elapsedRealtime();
        String lastUsed = null;
        for (String x : good) if (use(c, r, x, w)) lastUsed = x;
        if (lastUsed != null) {
            Cure.Load after = new Cure.Load();
            End e = watch(c, r, w, t(c, SETTLE), null);
            if (e == End.OK) e = watch(c, r, w, t(c, WINDOW), after);
            if (e == End.QUIET) broke(c, r, w, m, lastUsed, since, first);
            if (e != End.OK) return;
            m.confirm(w.pkg, now, after);
            save(c, m);
            now = after;
        }

        boolean fresh = true;
        for (String x; now.cpu() >= Cure.HEAVY && (x = m.next(w.pkg, w.version, System.currentTimeMillis(), may)) != null; ) {
            if (!fresh) { // poprzednia zmiana właśnie zniknęła, więc „przed” mierzymy od nowa
                now = new Cure.Load();
                if (watch(c, r, w, t(c, SETTLE), null) != End.OK || watch(c, r, w, t(c, WINDOW), now) != End.OK) return;
                if (now.cpu() < Cure.HEAVY) break;
            }
            if (x.equals(Cure.SAVER) && plugged(c)) { may.remove(x); continue; }
            Cure.Result res = m.begin(w.pkg, w.version, x, System.currentTimeMillis(), now);
            save(c, m);
            since = SystemClock.elapsedRealtime();
            if (!use(c, r, x, w)) {
                if (r != round) return;
                res.verdict = Cure.REFUSED;
                save(c, m);
                fresh = true;
                continue;
            }
            Cure.Load after = new Cure.Load();
            End e = watch(c, r, w, t(c, SETTLE), null);
            if (e == End.OK) e = watch(c, r, w, t(c, WINDOW), after);
            if (e == End.QUIET) broke(c, r, w, m, x, since, first);
            if (e != End.OK) return;
            boolean ok = m.finish(res, after);
            save(c, m);
            if (ok) now = after; else back(c, x);
            fresh = ok;
        }
        List<String> names = new ArrayList<>();
        for (String x : m.good(w.pkg)) if (active(c).contains(x) || x.equals(Cure.TRIM)) names.add(Cure.name(x));
        if (!names.isEmpty()) Engine.log(c, "Oszczędne słuchanie: " + Engine.label(c, w.pkg) + " " + Math.round(first) + "% → " + Math.round(now.cpu()) + "% rdzenia, dźwięk gra dalej");
        hold(c, r, w, m, String.join(", ", names), first);
    }

    /** Trzyma to, co pomaga, do końca grania. O końcu mówi Android, a co dwie minuty jeden odczyt do średniej. */
    private void hold(Context c, int r, Who w, Cure.Memory m, String names, double first) throws Exception {
        AudioManager a = c.getSystemService(AudioManager.class);
        AudioManager.AudioPlaybackCallback ear = new AudioManager.AudioPlaybackCallback() {
            @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> l) { synchronized (BELL) { changed = true; BELL.notifyAll(); } }
        };
        a.registerAudioPlaybackCallback(ear, new Handler(Looper.getMainLooper()));
        try {
            Cure.Shot last = shot(c, w);
            long due = SystemClock.elapsedRealtime() + t(c, HOLD);
            while (true) {
                changed = false;
                if (!rest(c, r, Math.max(1, due - SystemClock.elapsedRealtime()))) return;
                changed = false;
                if (a.getMode() != AudioManager.MODE_NORMAL) return;
                boolean time = SystemClock.elapsedRealtime() >= due;
                if (!time && a.isMusicActive()) continue;
                Cure.Shot s = shot(c, w);
                for (int i = 0; i < 8 && !s.plays(w.uid, w.bySession); i++) { // przerwa między filmami to jeszcze nie koniec
                    changed = false;
                    if (!rest(c, r, 1000)) return;
                    s = shot(c, w);
                }
                Cure.Load l = new Cure.Load();
                l.add(last, s);
                last = s;
                m.listen(w.pkg, System.currentTimeMillis(), l.seconds() / 60, l.cpu(), first, names);
                save(c, m);
                if (!s.plays(w.uid, w.bySession)) return;
                if (time) due = SystemClock.elapsedRealtime() + t(c, HOLD);
                // Prawdziwy upał jest groźniejszy niż nasz udawany, więc wtedy apki mają widzieć prawdę.
                if (s.real > PowerManager.THERMAL_STATUS_SEVERE) back(c, Cure.HEAT);
                if (active(c).contains(Cure.SAVER) && plugged(c)) back(c, Cure.SAVER);
            }
        } finally {
            changed = false;
            a.unregisterAudioPlaybackCallback(ear);
        }
    }

    // --- dla użytkownika i raportu ---

    @Override void act(Context c, String action, Intent i) {
        if (action.equals("zgoda")) q(c).edit().putBoolean("zgoda", true).remove("pytaj").commit();
    }

    @Override void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        super.state(c, r, ready);
        if (r.state != Prevent.State.ON || !r.detail.isEmpty()) return;
        List<Cure.Result> l = memory(c).results();
        l.removeIf(x -> x.verdict.equals(Cure.CUT));
        String ask = q(c).getString("pytaj", "");
        if (!ask.isEmpty()) { r.detail = Engine.label(c, ask) + ": nic nie zmieniam, bo dźwięk mógłby stanąć, a nie umiałbym go włączyć."; return; }
        if (l.isEmpty()) { r.detail = "Sprawdzę, co pomaga, gdy będziesz słuchać ze zgaszonym ekranem."; return; }
        Cure.Result x = l.get(0);
        for (Cure.Result y : l) if (y.verdict.equals(Cure.GOOD)) { x = y; break; }
        r.detail = Engine.label(c, x.pkg) + (x.verdict.equals(Cure.GOOD) ? " pracuje o " + Math.round(x.drop() * 100) + "% mniej, a dźwięk gra dalej." : ": na razie nic nie pomogło.");
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        Cure.Memory m = memory(c);
        for (Cure.Result x : m.results()) if (l.size() < 5) l.add(x.report() + new SimpleDateFormat(" (d.MM HH:mm)", Locale.ROOT).format(new Date(x.t)));
        if (!m.night.pkg.isEmpty()) l.add(Math.min(1, l.size()), m.night.report() + new SimpleDateFormat(" (d.MM HH:mm)", Locale.ROOT).format(new Date(m.night.from)) + ", od razu bez prób: " + m.uses + " razy");
        String ask = q(c).getString("pytaj", "");
        if (!ask.isEmpty()) l.add(0, "NIE ZADZIAŁAŁO: " + ask + " nie odpowiada na przycisk play, więc bez zgody użytkownika nic nie zmieniam");
        return l;
    }

    @Override List<String[]> data(Context c) {
        List<String[]> l = new ArrayList<>();
        Cure.Memory m = memory(c);
        if (m.night.pkg.isEmpty()) return l;
        l.add(new String[]{"sluchanie_przed", "" + Math.round(m.night.before)});
        l.add(new String[]{"sluchanie_po", "" + Math.round(m.night.cpu())});
        l.add(new String[]{"sluchanie_min", "" + Math.round(m.night.min)});
        l.add(new String[]{"sluchanie_ile", "" + m.uses});
        l.add(new String[]{"sluchanie_dziala", String.join(",", m.good(m.night.pkg))});
        return l;
    }

    @Override List<Tip> tips(Context c) {
        List<Tip> l = new ArrayList<>();
        for (String p : TIKTOK) {
            Intent open = c.getPackageManager().getLaunchIntentForPackage(p);
            if (open == null) continue;
            if (Cure.tip(BlackBox.rows(c), System.currentTimeMillis(), p, memory(c))) l.add(new Tip("sluchanie_tiktok", "TikTok grzeje, gdy go tylko słuchasz",
                    "Włącz w nim sam dźwięk. W transmisji na żywo: Udostępnij, Odtwarzacz w tle, Tylko dźwięk. Zwykły film przytrzymaj palcem i poszukaj dźwięku w tle. Nie każdy telefon ma te opcje.", "Otwórz TikToka", open, null));
            break;
        }
        String ask = q(c).getString("pytaj", "");
        if (!ask.isEmpty()) l.add(new Tip("sluchanie_zgoda", Engine.label(c, ask) + " mocno pracuje przy zgaszonym ekranie", "Mogę sprawdzić w nocy, co go uspokaja. Uwaga: dźwięk może wtedy stanąć i sam nie wrócić.", "Pozwól", null, "zgoda"));
        return l;
    }
}
