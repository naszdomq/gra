package pl.maciek.chlodnik;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Health;
import pl.maciek.chlodnik.core.Lab;
import pl.maciek.chlodnik.core.Vendor;
import pl.maciek.chlodnik.core.Vendor.Verdict;

/**
 * Prąd obok baterii: funkcja ColorOS (klucz bypass_charge_state), włączana tylko na czas używania telefonu na kablu.
 * O tym, czy działa, decyduje zmierzony prąd baterii, a nie samo ustawienie.
 */
final class Bypass extends Unit {
    private static final String KEY = "bypass_charge_state";
    /** Co najmniej tyle między kolejnymi włączeniami, żeby zapalanie i gaszenie ekranu nie przełączało ładowania w kółko. */
    private static final long PAUSE = 5 * 60_000L;

    private static final AtomicBoolean TRYING = new AtomicBoolean();
    /** Rośnie przy każdym cofnięciu, więc trwająca próba wie, że ma się skończyć. */
    private static final AtomicInteger ERA = new AtomicInteger();
    private static long ended = -PAUSE, warmed, unplugged;
    private static BroadcastReceiver guard;
    /** Ile razy z rzędu przy włączonym omijaniu prąd znowu płynął do baterii. */
    private static int again;

    Bypass() { super("omijanie", "Prąd obok baterii", "Gdy używasz telefonu na kablu, prąd idzie prosto do telefonu, a bateria odpoczywa.", true, true); }

    // --- odczyty ---

    /** "0", "1" albo null, gdy telefon nie ma tej funkcji. */
    private static String key(Context c) {
        String s = null;
        try { s = Settings.System.getString(c.getContentResolver(), KEY); } catch (SecurityException ignored) { }
        if (s == null && Link.ready) try { s = keys(c).get(KEY); } catch (Exception ignored) { }
        return s;
    }

    private static Map<String, String> keys(Context c) throws Exception { return Vendor.fields(call(c, 8000, "producent", "ladowanie", "czytaj")); }

    private static Intent battery(Context c) { return c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)); }

    private static boolean ready(Context c) { // kabel i ekran, sprawdzane co sekundę w czasie próby
        Intent b = battery(c);
        return b != null && (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) & 3) != 0 && c.getSystemService(PowerManager.class).isInteractive();
    }

    private static Vendor.Now now(Context c, boolean screen) {
        Vendor.Now n = new Vendor.Now();
        Intent b = battery(c);
        n.screen = screen;
        if (b == null) return n;
        n.cable = (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) & 3) != 0; // gniazdko albo USB, bez ładowania bezprzewodowego
        n.charging = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING;
        n.level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        n.temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0;
        if (n.cable && screen) n.busy = busy(c);
        return n;
    }

    /** Gra, wideo albo procesor zajęty co najmniej jednym rdzeniem. */
    private static boolean busy(Context c) {
        List<Detective.Row> l = BlackBox.recent();
        double cpu = 0;
        if (!l.isEmpty() && System.currentTimeMillis() - l.get(l.size() - 1).t < 3 * 60_000L) for (double v : l.get(l.size() - 1).cpu.values()) cpu += v;
        if (cpu >= 100) return true;
        String f = Usage.foreground(c);
        if (f == null) return false;
        if (Tweaks.feed(f)) return true;
        try {
            int k = c.getPackageManager().getApplicationInfo(f, 0).category;
            return k == ApplicationInfo.CATEGORY_GAME || k == ApplicationInfo.CATEGORY_VIDEO;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Surowy prąd baterii. W wersji testowej da się go podstawić, bo emulator go nie ma: "bez omijania,z omijaniem". */
    private static double raw(Context c) {
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            String s = p(c).getString("omijanie_proba", null);
            if (s != null) return Double.parseDouble(s.split(",")["1".equals(key(c)) ? 1 : 0]);
        }
        long v = c.getSystemService(BatteryManager.class).getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        return v == Long.MIN_VALUE ? Double.NaN : v;
    }

    /** Mediana odczytów co sekundę; NaN, gdy w tym czasie zgasł ekran, odłączono kabel albo ktoś cofnął zmianę. */
    private static double measure(Context c, int era) throws InterruptedException {
        List<Double> l = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Thread.sleep(1000);
            if (ERA.get() != era || !ready(c)) return Double.NaN;
            l.add(raw(c));
        }
        return Lab.median(l);
    }

    // --- strażnik ---

    @Override void look(Context c, boolean screen, long now) throws Exception {
        Vendor.Now n = now(c, screen);
        SharedPreferences p = p(c);
        boolean mine = p.contains("omijanie_moje");
        if (!n.cable) {
            if (p.contains("omijanie_blok")) p.edit().remove("omijanie_blok").commit();
            learn(c, screen, now);
            if (mine) end(c, "kabel odłączony", false);
            return;
        }
        unplugged = 0;
        String key = key(c);
        warm(c, n, mine, now);
        if (mine) {
            if (TRYING.get()) return;
            if (!"1".equals(key)) { // wyłączył to telefon, użytkownik w powiadomieniu telefonu albo strażnik modułu
                boolean user = Link.ready && keys(c).containsKey("obietnica");
                end(c, user ? "wyłączone w telefonie" : "przerwa w pełnym dostępie", user);
                return;
            }
            String[] m = p.getString("omijanie_moje", "").split("\\|", -1);
            String why = Vendor.enough(n, Integer.parseInt(m[1]));
            double raw = raw(c);
            again = Vendor.milliamps(raw, unit(c, raw), p.getInt("omijanie_znak", 0)) > Double.parseDouble(m[3]) / 2 ? again + 1 : 0;
            if (why.isEmpty() && again >= 3) why = "telefon sam wrócił do ładowania";
            if (why.isEmpty()) guard(c, true); // po restarcie apki
            else end(c, why, why.contains("ubywała") || why.contains("wrócił"));
            return;
        }
        if (!Link.ready || !"0".equals(key) || now - ended < PAUSE || !Vendor.notNow(n).isEmpty() || !Vendor.again(p.getInt("omijanie_blok", -2), n.level)) return;
        if (TRYING.compareAndSet(false, true)) Link.POOL.execute(() -> {
            try {
                attempt(c, n);
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "omijanie: " + e);
                // Zwykle moduł właśnie się uruchamia. Jeśli nic nie zdążyłem zmienić, przerwa jest zbędna.
                if (!p(c).contains("omijanie_moje")) ended = -PAUSE; else end(c, "błąd: " + e.getMessage(), true);
            } finally {
                TRYING.set(false);
            }
        });
    }

    /** Bez kabla prąd tylko wypływa, więc wtedy poznajemy znak odczytu i zwykłe zużycie. Dopiero minutę po odłączeniu. */
    private static void learn(Context c, boolean screen, long now) {
        if (unplugged == 0) unplugged = now;
        if (!screen || now - unplugged < 60_000) return;
        double raw = raw(c);
        int unit = unit(c, raw), plus = raw < 0 ? 1 : -1;
        double use = Math.abs(Vendor.milliamps(raw, unit, 1));
        if (!(use >= 80)) return;
        float old = p(c).getFloat("omijanie_zuzycie", 0);
        if (p(c).getInt("omijanie_znak", 0) != plus || Math.abs(use - old) > old * 0.3)
            p(c).edit().putInt("omijanie_znak", plus).putFloat("omijanie_zuzycie", (float) (old == 0 ? use : old * 0.7 + use * 0.3)).apply();
    }

    private static int unit(Context c, double raw) {
        int u = Engine.prefs(c).getInt("unit", 0);
        return u != 0 && !p(c).contains("omijanie_proba") ? u : Lab.unit(raw);
    }

    /** Średnia temperatura baterii przy używaniu na kablu, osobno bez omijania i z nim: "min|suma|min|suma". */
    private static void warm(Context c, Vendor.Now n, boolean mine, long now) {
        double min = Math.min(3, (now - warmed) / 60_000.0);
        warmed = now;
        if (!n.screen || !n.charging && !mine || min <= 0 || TRYING.get()) return;
        double[] h = heat(c);
        int i = mine ? 2 : 0;
        h[i] += min;
        h[i + 1] += min * n.temp;
        p(c).edit().putString("omijanie_cieplo", h[0] + "|" + h[1] + "|" + h[2] + "|" + h[3]).apply();
    }

    private static double[] heat(Context c) {
        double[] h = new double[4];
        String[] f = p(c).getString("omijanie_cieplo", "0|0|0|0").split("\\|");
        for (int i = 0; i < 4; i++) h[i] = Double.parseDouble(f[i]);
        return h;
    }

    /** Pomiar, włączenie, pół minuty na przełączenie, drugi pomiar i wyrok. Razem około 50 sekund, w Link.POOL. */
    private void attempt(Context c, Vendor.Now n) throws Exception {
        int era = ERA.get();
        ended = SystemClock.elapsedRealtime(); // także gdy nie ma co omijać, żeby nie mierzyć co minutę
        SharedPreferences p = p(c);
        Map<String, String> k = keys(c);
        String kind = Vendor.kind(k, battery(c).getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == BatteryManager.BATTERY_PLUGGED_USB), value = k.get("bypass_charge_value");
        List<Vendor.Try> tries = tries(c);
        if (Vendor.given(tries, kind)) return;
        double raw = measure(c, era);
        if (Double.isNaN(raw) && !ready(c)) { ended = -PAUSE; return; }
        int unit = unit(c, raw), plus = p.getInt("omijanie_znak", 0);
        if (plus == 0 && !Double.isNaN(raw)) p.edit().putInt("omijanie_znak", plus = raw > 0 ? 1 : -1).apply(); // telefon mówi, że się ładuje, więc to jest znak ładowania
        double before = Vendor.milliamps(raw, unit, plus);
        if (!(before >= Vendor.MIN)) return; // bateria i tak odpoczywa, np. przez limit ładowania
        Vendor.Try t = null;
        for (String mark : Vendor.marks(value, n.level, tries)) {
            String old = mark.equals("-") ? "-" : value == null ? "null" : value;
            synchronized (ERA) {
                if (ERA.get() != era || !ready(c)) return;
                // Najpierw zapis, potem zmiana, więc po śmierci apki wiadomo, co cofnąć.
                if (!p.edit().putString("omijanie_moje", System.currentTimeMillis() + "|" + n.level + "|" + n.temp + "|" + Math.round(before) + "|" + old + "|0|").commit()) return;
                guard(c, true);
                String said = call(c, 10_000, "producent", "ladowanie", "wlacz", mark, old);
                if (!said.startsWith("1")) {
                    end(c, "telefon nie przyjął zmiany: " + said, true);
                    era = ERA.get();
                    t = new Vendor.Try(System.currentTimeMillis(), kind, n.level, mark, before, Double.NaN, Verdict.NIE);
                    continue;
                }
            }
            for (int i = 0; i < 32; i++) {
                Thread.sleep(1000);
                if (ERA.get() != era || !ready(c)) { if (ERA.get() == era) end(c, "przerwana próba", false); return; }
            }
            double after = Vendor.milliamps(measure(c, era), unit, plus);
            if (ERA.get() != era) return;
            Verdict v = Vendor.verdict(before, after, p.getFloat("omijanie_zuzycie", 0));
            if (v == Verdict.NIEPEWNE) { end(c, "przerwany pomiar", false); return; }
            if (!"1".equals(key(c))) { end(c, "wyłączone w telefonie", true); return; } // to nie wyrok o metodzie, tylko decyzja użytkownika albo telefonu
            t = new Vendor.Try(System.currentTimeMillis(), kind, n.level, mark, before, after, v);
            if (v == Verdict.DZIALA) {
                boolean first = Vendor.effect(tries)[2] == 0;
                synchronized (ERA) {
                    if (ERA.get() != era) return;
                    p.edit().putString("omijanie_moje", System.currentTimeMillis() + "|" + n.level + "|" + n.temp + "|" + Math.round(before) + "|" + old + "|1|" + Math.round(after)).commit();
                }
                save(c, t);
                if (first) Engine.log(c, "Prąd obok baterii działa: ładowanie baterii spadło z " + Math.round(before) + " do " + Math.max(0, Math.round(after)) + " mA");
                return;
            }
            end(c, "bez efektu", false);
            era = ERA.get();
        }
        if (t == null) return;
        save(c, t);
        p.edit().putInt("omijanie_blok", n.level).commit();
        if (Vendor.given(tries(c), kind)) Engine.log(c, "Prąd obok baterii nie działa z tą ładowarką, sprawdziłem trzy razy, więc już nie próbuję");
    }

    // --- cofanie ---

    /** Zwykłe ładowanie wraca. block = nie próbuj znowu, dopóki kabel jest podłączony. Zwraca false, gdy telefon dalej omija baterię. */
    private static boolean end(Context c, String why, boolean block) {
        synchronized (ERA) {
            ERA.incrementAndGet();
            String s = p(c).getString("omijanie_moje", null);
            if (s == null) { guard(c, false); return true; }
            String[] m = s.split("\\|", -1);
            String left = null;
            try { left = call(c, 8000, "producent", "ladowanie", "koniec", m[4]); } catch (Exception ignored) { }
            // Bez modułu nie cofnę, ale telefon sam zdejmuje omijanie po odłączeniu kabla, a moduł spełnia obietnicę przy starcie.
            if (left == null ? "1".equals(key(c)) || !m[4].equals("-") : left.startsWith("1")) return false;
            Vendor.Now n = now(c, false);
            long min = (System.currentTimeMillis() - Long.parseLong(m[0])) / 60_000;
            SharedPreferences.Editor e = p(c).edit().remove("omijanie_moje");
            if (block) e.putInt("omijanie_blok", -1);
            if (m[5].equals("1")) e.putInt("omijanie_min", p(c).getInt("omijanie_min", 0) + (int) min).putString("omijanie_ostatnio",
                    min + " min, bateria " + Health.n(Double.parseDouble(m[2])) + "° → " + Health.n(n.temp) + "°, poziom " + m[1] + "% → " + n.level + "%, koniec: " + why);
            e.commit();
            ended = SystemClock.elapsedRealtime();
            guard(c, false);
            return true;
        }
    }

    /** Własny odbiornik, bo strażnik zagląda co minutę, a odłączenie kabla, zgaszenie ekranu i wyłączanie telefonu nie mogą czekać. */
    private static synchronized void guard(Context x, boolean on) {
        Context c = x.getApplicationContext();
        if (on == (guard != null)) return;
        if (!on) { c.unregisterReceiver(guard); guard = null; return; }
        guard = new BroadcastReceiver() {
            @Override public void onReceive(Context y, Intent i) {
                PendingResult r = goAsync();
                String a = String.valueOf(i.getAction());
                Link.POOL.execute(() -> {
                    try { end(c, a.equals(Intent.ACTION_SCREEN_OFF) ? "ekran zgaszony" : a.equals(Intent.ACTION_SHUTDOWN) ? "wyłączanie telefonu" : "kabel odłączony", false); } finally { r.finish(); }
                });
            }
        };
        IntentFilter f = new IntentFilter(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SHUTDOWN);
        c.registerReceiver(guard, f);
    }

    @Override boolean restore(Context c) { return end(c, "cofnięte", false); }

    @Override void screen(Context c, boolean on) { if (!on) end(c, "ekran zgaszony", false); }

    @Override boolean apply(Context c) throws Exception {
        p(c).edit().putLong("omijanie_od", System.currentTimeMillis()).remove("omijanie_blok").commit(); // świadome włączenie = próby od nowa
        return super.apply(c);
    }

    // --- pamięć prób ---

    /** Próby dla tej wersji systemu, bo aktualizacja telefonu potrafi zmienić ładowanie. */
    private static List<Vendor.Try> tries(Context c) {
        SharedPreferences p = p(c);
        if (!Build.VERSION.INCREMENTAL.equals(p.getString("omijanie_wersja", "")))
            p.edit().putString("omijanie_wersja", Build.VERSION.INCREMENTAL).putLong("omijanie_od", System.currentTimeMillis()).commit();
        return Vendor.tries(p.getString("omijanie_proby", ""), p.getLong("omijanie_od", 0));
    }

    private static void save(Context c, Vendor.Try t) {
        List<Vendor.Try> l = Vendor.tries(p(c).getString("omijanie_proby", ""), 0);
        l.add(t);
        StringBuilder s = new StringBuilder();
        for (Vendor.Try x : l.subList(Math.max(0, l.size() - 30), l.size())) s.append(x.line()).append('\n');
        p(c).edit().putString("omijanie_proby", s.toString()).commit();
    }

    // --- co widać ---

    private static Intent settings() { return new Intent(Intent.ACTION_POWER_USAGE_SUMMARY); }

    private static boolean limited(Context c) {
        try { return "1".equals(keys(c).get("regular_charge_protection_switch_state")); } catch (Exception e) { return false; }
    }

    private static String manual(Context c) {
        return "Z tą ładowarką bateria i tak się ładuje, więc " + (limited(c) ? "używaj ładowarki USB PD." : "ustaw limit ładowania 80% albo używaj ładowarki USB PD.");
    }

    @Override void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        super.state(c, r, ready);
        if (r.state != Prevent.State.ON) return;
        String key = key(c), m = p(c).getString("omijanie_moje", null);
        List<Vendor.Try> t = tries(c);
        double[] e = Vendor.effect(t);
        r.ours = m != null;
        if (key == null) {
            if (!ready) return;
            r.state = Prevent.State.UNSUPPORTED;
            r.detail = "Ten telefon nie ma omijania baterii.";
        } else if (m != null) {
            String[] f = m.split("\\|", -1);
            r.detail = f[5].equals("1") ? "Działa teraz. Do baterii płynie " + Math.max(0, Math.round(Double.parseDouble(f[6]))) + " mA zamiast " + f[3] + "." : "Sprawdzam teraz prąd baterii.";
        } else if (key.equals("1")) r.detail = "Masz to włączone w telefonie, więc nic nie zmieniam.";
        else if (Vendor.quit(t)) {
            r.state = Prevent.State.UNSUPPORTED;
            r.open = settings();
            r.detail = manual(c);
        } else if (ready) r.detail = e[2] > 0 ? "Sprawdzone: do baterii płynęło " + Math.round(e[1]) + " mA zamiast " + Math.round(e[0]) + "."
                : "Włączy się samo, gdy będziesz używać telefonu na kablu.";
    }

    @Override List<Tip> tips(Context c) {
        List<Tip> l = new ArrayList<>();
        if (!on(c)) return l;
        if (p(c).contains("omijanie_moje") && !Link.ready && "1".equals(key(c)))
            l.add(new Tip("omijanie_kabel", "Bateria może się nie ładować", "Odłącz kabel i podłącz go ponownie, a wróci zwykłe ładowanie.", "Ustawienia baterii", settings(), null));
        else if (Link.ready && Vendor.quit(tries(c)))
            l.add(new Tip("omijanie_recznie", "Bateria grzeje się na kablu", manual(c), "Ustawienia baterii", settings(), null));
        return l;
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        List<Vendor.Try> t = tries(c);
        SharedPreferences p = p(c);
        double[] e = Vendor.effect(t), h = heat(c);
        if (e[2] > 0) l.add("prąd do baterii " + Math.round(e[0]) + " mA → " + Math.round(e[1]) + " mA (" + (int) e[2] + " razy), razem " + p.getInt("omijanie_min", 0) + " min");
        if (h[0] >= 10 && h[2] >= 10) l.add("bateria na kablu przy włączonym ekranie średnio " + Health.n(h[1] / h[0]) + "° → " + Health.n(h[3] / h[2]) + "° (bez omijania " + Math.round(h[0]) + " min, z nim " + Math.round(h[2]) + " min)");
        for (String k : Vendor.lost(t)) l.add("NIE ZADZIAŁAŁO: ładowarka " + Vendor.label(k) + ", trzy próby bez spadku prądu");
        List<String> x = new ArrayList<>();
        for (Vendor.Try a : t.subList(Math.max(0, t.size() - 4), t.size()))
            x.add(Vendor.label(a.kind) + " przy " + a.level + "%, próg " + a.mark + ": " + Math.round(a.before) + " → " + (Double.isNaN(a.after) ? "odmowa" : Math.round(a.after)) + " mA " + a.v);
        if (!x.isEmpty()) l.add("ostatnie próby: " + String.join("; ", x));
        if (p.contains("omijanie_ostatnio")) l.add("ostatnio " + p.getString("omijanie_ostatnio", ""));
        return l;
    }

    @Override List<String[]> data(Context c) {
        List<String[]> l = new ArrayList<>();
        List<Vendor.Try> t = tries(c);
        double[] e = Vendor.effect(t);
        if (e[2] > 0) { // waty przy 3,9 V na ogniwo
            l.add(new String[]{"omijanie_przed", Health.raw(e[0] * 0.0039)});
            l.add(new String[]{"omijanie_po", Health.raw(e[1] * 0.0039)});
            l.add(new String[]{"omijanie_ile", "" + (int) e[2]});
            l.add(new String[]{"omijanie_jedn", "W"});
        }
        if (!t.isEmpty()) l.add(new String[]{"omijanie_nieudane", "" + (t.size() - (int) e[2])});
        return l;
    }
}
