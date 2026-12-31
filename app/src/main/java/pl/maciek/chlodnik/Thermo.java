package pl.maciek.chlodnik;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Heat;
import pl.maciek.chlodnik.core.Silent;

/** Termostat całego telefonu: przy ciężkiej pracy chłodny takt, a przy 43° bezpiecznik. W grach nic nie robi. */
final class Thermo extends Unit {
    private static volatile boolean pace;
    private static String warned;
    /** Apka, którą teraz dawkuję. */
    private static volatile String dosed;
    private static long warnT;

    Thermo() { super("termostat", "Termostat", "Przy ciężkiej pracy, np. lokalnym AI, proszę telefon o chłodniejsze tempo. Od 38° apka, która liczy na wielu rdzeniach, robi krótkie przerwy, więc działa wolniej. Przy 42° ostrzegam, a przy 43° zatrzymuję apkę, która grzeje. W grach nic nie zmieniam.", true, true); }

    private static String build() { return android.os.Build.VERSION.INCREMENTAL; }

    /** Telefon nie obsługuje chłodnego taktu albo trzy próby pod obciążeniem nic nie dały. */
    private static boolean useless(Context c) { return build().equals(p(c).getString("takt_nie", "")); }

    @Override void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        super.state(c, r, ready);
        if (r.state == Prevent.State.ON && ready) r.detail = pace ? "Chłodny takt działa teraz." : useless(c) ? "Chłodny takt na tym telefonie nic nie daje, działa sam bezpiecznik." : "";
    }

    @Override boolean restore(Context c) { warned = null; return off(c); }

    /** Pełna szybkość wraca od razu, np. gdy rusza gra. */
    static boolean off(Context c) { return free(c, "") & fast(c); }

    private static boolean free(Context c, String why) {
        String pkg = dosed;
        if (pkg == null) return true;
        try { Link.call(c, 8000, "dawka", "stop"); } catch (Exception e) { if (Link.ping(c)) return false; } // bez odnowienia i tak skończy się samo
        dosed = null;
        c.getSystemService(NotificationManager.class).cancel(28);
        if (!why.isEmpty()) Engine.log(c, "Termostat: " + Engine.label(c, pkg) + " znów na pełnej szybkości, " + why);
        return true;
    }

    private static boolean fast(Context c) {
        if (!pace) return true;
        try { if (Link.call(c, 6000, "takt", "koniec").trim().equals("ok")) pace = false; } catch (Exception ignored) { }
        if (pace && !Link.ping(c)) pace = false; // modułu już nie ma, a jego strażnik cofa takt sam
        return !pace;
    }

    @Override void look(Context c, boolean screen, long now) throws Exception {
        List<Detective.Row> l = BlackBox.recent();
        long t = System.currentTimeMillis();
        double temp = Engine.temp(c);
        boolean game = RecordService.running || game(c, l), heavy = Heat.heavy(l, t);
        if (!Link.ready) { pace = false; dosed = null; return; }
        boolean want = Heat.pace(pace, temp, heavy, game) && !useless(c);
        dose(c, l, temp, game, t);
        if (!want) fast(c);
        else if (heavy && !p(c).getBoolean("takt_tak", false)) test(c);
        else if (Link.call(c, 6000, "takt", "wlacz").trim().equals("true")) pace = true; // ponawiane co minutę, bo telefon może tryb zgubić
        else refuse(c, "telefon nie obsługuje");
        fuse(c, l, temp, game, t);
    }

    private static boolean game(Context c, List<Detective.Row> l) {
        String app = l.isEmpty() ? "" : l.get(l.size() - 1).app;
        try {
            return app != null && !app.isEmpty() && !Ai.app(c, app) && (app.startsWith("com.riotgames.") || c.getPackageManager().getApplicationInfo(app, 0).category == android.content.pm.ApplicationInfo.CATEGORY_GAME);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; }
    }

    /** Raz, pod prawdziwym obciążeniem: czy takt naprawdę spada. */
    private static void test(Context c) throws Exception {
        pace = true;
        String out = Link.call(c, 20_000, "takt", "proba").trim();
        int e = Heat.effect(out), n = p(c).getInt("takt_proby", 0) + 1;
        p(c).edit().putString("takt_wynik", out).putInt("takt_proby", n).commit();
        if (e == 1) {
            p(c).edit().putBoolean("takt_tak", true).commit();
            Engine.log(c, "Termostat: chłodny takt działa na tym telefonie (" + out + ")");
        } else if (e == 2) refuse(c, "telefon nie obsługuje");
        else if (n >= 3) refuse(c, "trzy próby bez różnicy");
    }

    private static void refuse(Context c, String why) {
        pace = true; // żeby cofnięcie poszło także po nieudanym włączeniu
        off(c);
        p(c).edit().putString("takt_nie", build()).putString("takt_czemu", why).commit();
    }

    // --- dawkowanie ---

    private static void dose(Context c, List<Detective.Row> l, double temp, boolean game, long now) throws Exception {
        String pkg = dosed;
        String front = pkg != null ? pkg : l.isEmpty() ? null : l.get(l.size() - 1).app;
        boolean ai = Ai.app(c, front);
        int ms = ai ? Heat.restAi(pkg != null, Heat.soon(l, temp, now)) : Heat.rest(pkg != null, temp);
        int gpu = ai && ms > 0 ? Ai.gpu(c) : 0;
        if (game || ms == 0) { free(c, game ? "ruszyła gra" : "telefon ostygł"); return; }
        if (pkg != null) {
            String s = Link.call(c, 5000, "dawka", "stan");
            if (s.contains("zniknela")) {
                p(c).edit().putLong("dawka_nie_" + pkg, now).commit();
                free(c, "apka się zamknęła, więc przez 7 dni jej nie dawkuję");
                return;
            }
            if (vetoed(c, pkg, now)) { free(c, "tak wybrałeś"); return; }
            if (!l.isEmpty() && l.get(l.size() - 1).cpu.getOrDefault(pkg, 0.0) < 40 && gpu < 20) { free(c, "skończyła liczyć"); return; }
        } else {
            pkg = ai ? front : Heat.winner(l, now);
            boolean busy = pkg != null && (ai ? l.get(l.size() - 1).cpu.getOrDefault(pkg, 0.0) >= 100 || gpu >= 50
                    : l.get(l.size() - 1).cpu.get(pkg) >= Heat.MANY && l.get(l.size() - 2).cpu.getOrDefault(pkg, 0.0) >= Heat.MANY);
            if (!busy || vetoed(c, pkg, now)
                    || now - p(c).getLong("dawka_nie_" + pkg, 0) < 7 * 24 * 3600_000L || !may(c, pkg)) return;
        }
        if (Silent.playing(Link.call(c, 8000, "raport", "dzwiek")).contains(pkg)) { free(c, "gra dźwięk"); return; }
        if (!Link.call(c, 9000, "dawka", "start", pkg, "" + ms, gpu >= 50 ? "grafika" : "").trim().equals("trwa")) return;
        if (dosed == null) {
            dosed = pkg;
            p(c).edit().putInt("dawka_ile", p(c).getInt("dawka_ile", 0) + 1).commit();
            Engine.log(c, String.format(new Locale("pl"), "Termostat: %s liczy z przerwami od %.1f°", Engine.label(c, pkg), temp));
            note(c, 28, "Hamuję: " + Engine.label(c, pkg), "Robi krótkie przerwy, żeby telefon się nie przegrzał. Będzie wolniej.", "Pełna szybkość", pkg);
        }
    }

    private static boolean vetoed(Context c, String pkg, long now) { return now - p(c).getLong("bezp_nie_" + pkg, 0) < 3600_000L; }

    /** Rozmowa, aparat i apki systemowe zostają w spokoju. */
    private static boolean may(Context c, String pkg) {
        if (c.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) return false;
        return Ai.app(c, pkg) ? !Tweaks.keep(c).contains(pkg) : Prevent.spare(c, pkg, Tweaks.needed(c)) == null;
    }

    // --- bezpiecznik ---

    private static void fuse(Context c, List<Detective.Row> l, double temp, boolean game, long now) throws Exception {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (temp < Heat.WARN) { if (warned != null) nm.cancel(27); warned = null; return; }
        String pkg = dosed != null ? dosed : Heat.winner(l, now); // dawkowana ma już połowę pracy, ale to nadal ona grzeje
        if (pkg == null || game || !may(c, pkg) || vetoed(c, pkg, now)) return;
        String name = Engine.label(c, pkg);
        if (!pkg.equals(warned)) {
            warned = pkg;
            warnT = now;
            note(c, 27, String.format(new Locale("pl"), "%s grzeje telefon: %.0f°", name, temp), "Przy 43° zatrzymam tę apkę. Zapisz, co trzeba.", "Nie zatrzymuj", pkg);
        } else if (temp >= Heat.STOP && now - warnT >= 50_000) { // najmniej minuta na reakcję
            double cpu = l.isEmpty() ? 0 : l.get(l.size() - 1).cpu.getOrDefault(pkg, 0.0);
            free(c, "");
            if (!Feeds.stop(c, pkg, true).startsWith("ok")) return;
            warned = null;
            p(c).edit().putInt("bezp_ile", p(c).getInt("bezp_ile", 0) + 1).commit();
            Engine.log(c, String.format(new Locale("pl"), "Bezpiecznik: zatrzymałem %s przy %.1f°, brała %.0f%% rdzenia", name, temp, cpu));
            note(c, 27, "Zatrzymałem: " + name, String.format(new Locale("pl"), "Bateria miała %.0f°. Poczekaj z nią, aż telefon ostygnie.", temp), null, null);
        }
    }

    private static void note(Context c, int id, String title, String text, String button, String pkg) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("bezpiecznik", "Bezpiecznik ciepła", NotificationManager.IMPORTANCE_HIGH));
        Notification.Builder b = new Notification.Builder(c, "bezpiecznik").setSmallIcon(R.drawable.ic_stat).setGroup("bezpiecznik").setAutoCancel(true)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text));
        if (pkg != null) b.addAction(new Notification.Action.Builder(null, button, WatchService.action(c, 244 + id, "termostat", "nie", pkg)).build());
        nm.notify(id, b.build());
    }

    @Override void act(Context c, String action, Intent i) {
        if (!"nie".equals(action)) return;
        p(c).edit().putLong("bezp_nie_" + i.getStringExtra("co"), System.currentTimeMillis()).commit();
        c.getSystemService(NotificationManager.class).cancel(27);
        free(c, "tak wybrałeś");
    }

    @Override List<String> report(Context c) {
        String out = p(c).getString("takt_wynik", "");
        List<String> l = new ArrayList<>(Arrays.asList("chłodny takt: " + (useless(c) ? "wyłączony, " + p(c).getString("takt_czemu", "") : pace ? "działa teraz" : p(c).getBoolean("takt_tak", false) ? "czeka na ciepło" : "jeszcze niesprawdzony pod obciążeniem")
                + (out.isEmpty() ? "" : "; próba (dozwolony bez/z, prawdziwy bez/z, %): " + out)));
        l.add("dawkowanie: " + (dosed != null ? "działa teraz" : "nie działa") + ", razy: " + p(c).getInt("dawka_ile", 0));
        l.add("bezpiecznik zadziałał razy: " + p(c).getInt("bezp_ile", 0));
        return l;
    }
}
