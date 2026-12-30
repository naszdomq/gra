package pl.maciek.chlodnik;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import pl.maciek.chlodnik.core.ProcSampler;
import pl.maciek.chlodnik.core.Web;

/** Skala animacji 0 mówi stronom „mniej ruchu”, więc wiele z nich od razu wstrzymuje animacje, bez odświeżania. */
final class LightWeb extends Unit {
    private static final String KEY = "animator_duration_scale";
    private static final long MAX = 20 * 60_000L, REST = 30 * 60_000L;
    /** Koniec bieżącej próby; null = nic nie trwa. */
    private volatile boolean[] stop;
    private long rest;

    LightWeb() { super("lekka", "Lekka przeglądarka", "Gdy strona mocno grzeje, wstrzymuję jej animacje. Przewijanie i filmy działają jak zawsze.", true, true); }

    private static String scale(Context c) { return Settings.Global.getString(c.getContentResolver(), KEY); }

    @Override void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        super.state(c, r, ready);
        if (r.state == Prevent.State.ON && ready && stop == null && !Web.normal(scale(c))) r.detail = "Animacje w telefonie są już zmienione w ustawieniach, więc nic tu nie ruszam.";
    }

    @Override void look(Context c, boolean screen, long now) {
        if (stop != null || !screen || !Link.ready || RecordService.running || rest > 0 && now < rest || Temp.active(c, KEY) || !Web.normal(scale(c))) return;
        String pkg = Web.busy(BlackBox.recent(), Engine.browsers(c), System.currentTimeMillis());
        if (pkg == null || pkg.equals(Web.CHROME) && Slim.works(c)) return; // łatka daje stronom to samo na stałe
        boolean[] mine = stop = new boolean[1];
        Link.POOL.execute(() -> {
            try {
                trial(c, pkg, mine);
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "lekka: " + e);
                rest = SystemClock.elapsedRealtime() + REST;
            } finally {
                Temp.back(c, KEY);
                stop = null;
            }
        });
    }

    private static double sample(Context c, String pkg, int ms) throws Exception {
        return Web.load(ProcSampler.decode(Link.call(c, 20_000, "sample", "" + ms)), pkg);
    }

    /** Wyszedł z przeglądarki, zgasił ekran albo wyłączył metodę. */
    private static boolean gone(Context c, String pkg, boolean[] end) {
        return end[0] || !c.getSystemService(PowerManager.class).isInteractive() || !pkg.equals(Usage.foreground(c));
    }

    private void trial(Context c, String pkg, boolean[] end) throws Exception {
        if (gone(c, pkg, end)) return;
        double a = sample(c, pkg, 2000), b = sample(c, pkg, 2000), before = (a + b) / 2;
        // Spokojna już strona albo taka, która właśnie kończy się wczytywać: wynik nic by nie znaczył.
        if (before < 40 || Math.abs(a - b) > 0.35 * before || gone(c, pkg, end)) { rest = SystemClock.elapsedRealtime() + 3 * 60_000L; return; }
        if (!Temp.set(c, KEY, "0")) { rest = SystemClock.elapsedRealtime() + REST; note(c, "lekka_odmowa", "telefon nie przyjął zmiany animacji"); return; }
        long since = SystemClock.elapsedRealtime();
        Thread.sleep(1500);
        double after = sample(c, pkg, 3000);
        if (gone(c, pkg, end)) return; // pomiar mógł objąć już inną apkę
        if (!Web.helped(before, after)) { failed(c, pkg, before, after); return; }
        SharedPreferences p = p(c);
        p.edit().putInt("lekka_tak", p.getInt("lekka_tak", 0) + 1).putFloat("lekka_przed", p.getFloat("lekka_przed", 0) + (float) before)
                .putFloat("lekka_po", p.getFloat("lekka_po", 0) + (float) after).putString("lekka_ost", line(pkg, before, after)).remove("lekka_odmowa").commit();
        Engine.log(c, "Uspokoiłem stronę w " + Engine.label(c, pkg) + " (" + Math.round(before) + "% → " + Math.round(after) + "%)");
        boolean checked = false;
        while (SystemClock.elapsedRealtime() - since < MAX) {
            for (int i = 0; i < 16 && !end[0]; i++) Thread.sleep(500);
            if (gone(c, pkg, end)) return;
            if (!checked && SystemClock.elapsedRealtime() - since > 60_000) { // raz po minucie: czy to naprawdę pomaga
                checked = true;
                double later = sample(c, pkg, 3000);
                if (gone(c, pkg, end)) return;
                if (!Web.helped(before, later)) { failed(c, pkg, before, later); return; }
            }
        }
    }

    private void failed(Context c, String pkg, double before, double after) {
        rest = SystemClock.elapsedRealtime() + REST;
        SharedPreferences p = p(c);
        p.edit().putInt("lekka_nie", p.getInt("lekka_nie", 0) + 1).putString("lekka_zle", line(pkg, before, after)).commit();
    }

    private static void note(Context c, String key, String s) { p(c).edit().putString(key, s).commit(); }

    private static String line(String pkg, double a, double b) { return pkg + " " + Math.round(a) + "% → " + Math.round(b) + "%"; }

    @Override boolean restore(Context c) {
        boolean[] s = stop;
        if (s == null) return true; // zmianę po nagłej śmierci apki cofa Temp.all
        s[0] = true;
        return Temp.back(c, KEY);
    }

    @Override void screen(Context c, boolean on) { restore(c); }

    @Override List<String> report(Context c) {
        SharedPreferences p = p(c);
        List<String> l = new ArrayList<>();
        int ok = p.getInt("lekka_tak", 0), no = p.getInt("lekka_nie", 0);
        if (ok > 0) l.add("ostatnio " + p.getString("lekka_ost", "") + " (przeglądarka z rysowaniem ekranu, pomogło " + ok + " razy)");
        if (no > 0) l.add("NIE ZADZIAŁAŁO: strony nie posłuchały prośby o mniej ruchu, " + no + " razy, ostatnio " + p.getString("lekka_zle", "") + "; zmianę od razu cofnąłem");
        if (p.contains("lekka_odmowa")) l.add("NIE ZADZIAŁAŁO: " + p.getString("lekka_odmowa", ""));
        if (stop == null && !Web.normal(scale(c))) l.add("użytkownik ma własną skalę animacji " + scale(c) + ", metoda czeka");
        return l;
    }

    @Override List<String[]> data(Context c) {
        SharedPreferences p = p(c);
        int ok = p.getInt("lekka_tak", 0);
        List<String[]> l = new ArrayList<>(Arrays.asList(new String[]{"lekka_ile", "" + ok}, new String[]{"lekka_nie", "" + p.getInt("lekka_nie", 0)}));
        if (ok > 0) {
            l.add(new String[]{"lekka_przed", "" + Math.round(p.getFloat("lekka_przed", 0) / ok)});
            l.add(new String[]{"lekka_po", "" + Math.round(p.getFloat("lekka_po", 0) / ok)});
        }
        return l;
    }
}
