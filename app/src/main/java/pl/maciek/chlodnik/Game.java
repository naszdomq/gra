package pl.maciek.chlodnik;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.util.ArrayList;
import java.util.List;

import pl.maciek.chlodnik.core.Fps;
import pl.maciek.chlodnik.core.Trial;

/** Granie: przygotowanie telefonu przed grą i wynik pomiaru klatek. W trakcie gry Chłodnik niczego nie zmienia. */
final class Game extends Unit {
    Game() { super("gra", "Gra", "", true, false); }

    static boolean measure(Context c) { return p(c).getBoolean("gra_mierz", false); }

    static List<ApplicationInfo> games(Context c) {
        List<ApplicationInfo> l = new ArrayList<>();
        for (ApplicationInfo i : c.getPackageManager().getInstalledApplications(0))
            if ((i.packageName.startsWith("com.riotgames.") || i.category == ApplicationInfo.CATEGORY_GAME) && c.getPackageManager().getLaunchIntentForPackage(i.packageName) != null) l.add(i);
        l.sort((a, b) -> Boolean.compare(b.packageName.startsWith("com.riotgames."), a.packageName.startsWith("com.riotgames.")));
        return l;
    }

    /** Zatrzymuje apki do przewijania, które nie grają, i cofa zmiany Chłodnika. Wątek roboczy, zwraca nazwy zatrzymanych. */
    static List<String> clear(Context c) {
        List<String> done = new ArrayList<>();
        release(c);
        if (!Link.ping(c)) return done;
        for (ApplicationInfo i : c.getPackageManager().getInstalledApplications(0)) {
            if (!Tweaks.feed(i.packageName)) continue;
            try {
                if (Feeds.work(c, i.packageName).adj > 1000 || Feeds.facts(c, i.packageName).sound) continue;
                if (Feeds.stop(c, i.packageName, false).startsWith("ok")) done.add(Engine.label(c, i.packageName));
            } catch (Exception ignored) { }
        }
        return done;
    }

    /** Gra ma dostać telefon bez żadnej chwilowej zmiany z naszej strony. */
    static void release(Context c) {
        if (Cool.active(c)) Cool.cancel(c);
        Temp.all(c);
        Thermo.off(c);
        for (String t : new String[]{"cisza", "goraczka", "dane"}) Tweaks.off(c, t);
        if (Restore.p(c).contains("idle")) Restore.idle(c);
    }

    /** Jednorazowo na starcie gry: synchronizacja stoi, a niesłyszalne apki do przewijania są zatrzymane. W trakcie gry nic więcej. */
    static boolean prepare(Context c) {
        if (!Trial.next(runs(c))) return false;
        if (android.content.ContentResolver.getMasterSyncAutomatically() && Restore.p(c).edit().putBoolean("sync", true).commit()) android.content.ContentResolver.setMasterSyncAutomatically(false);
        clear(c);
        return true;
    }

    private static List<Trial.Run> runs(Context c) { return Trial.parse(p(c).getString("gra_proby", "")); }

    static void done(Context c, Trial.Run r) {
        if (r.min < 8) return;
        List<Trial.Run> l = runs(c);
        int was = Trial.result(l).state;
        l.add(r);
        p(c).edit().putString("gra_proby", Trial.text(l)).commit();
        Trial.Result o = Trial.result(l);
        if (o.state != was && o.state > 0) Engine.log(c, "Przygotowanie przed grą: " + word(o));
    }

    private static String word(Trial.Result r) {
        String d = Double.isNaN(r.diff) ? "" : String.format(new java.util.Locale("pl"), ", różnica %+.1f° na 10 min", r.diff);
        return (r.state == 1 ? "pomaga, zostaje" : r.state == 2 ? "nie pomaga, wyłączone" : "sprawdzam") + " (" + r.with + " gier z, " + r.without + " podobnych bez" + d + ")";
    }

    static void save(Context c, String name, List<Fps.Min> l) {
        StringBuilder s = new StringBuilder();
        for (Fps.Min m : l) s.append(m.line()).append('\n');
        p(c).edit().putString("gra_nazwa", name).putString("gra_minuty", s.toString()).putLong("gra_kiedy", System.currentTimeMillis()).commit();
    }

    static List<String> result(Context c) {
        List<Fps.Min> l = Fps.parse(p(c).getString("gra_minuty", ""));
        if (l.isEmpty()) return new ArrayList<>();
        List<String> o = Fps.verdict(l);
        o.add(0, p(c).getString("gra_nazwa", "Gra") + ", " + l.size() + " min");
        return o;
    }

    @Override List<String> report(Context c) {
        List<String> o = result(c);
        List<Trial.Run> l = runs(c);
        if (!l.isEmpty()) {
            o.add("przygotowanie przed grą: " + word(Trial.result(l)));
            o.add("gry (czas;przygotowana;ładowanie;sieć komórkowa;gra;start;wzrost;minuty): " + Trial.text(l.subList(Math.max(0, l.size() - 8), l.size())).trim().replace("\n", " | "));
        }
        if (p(c).getString("gra_minuty", "").isEmpty()) return o;
        o.add("minuty (fps;bateria;dozwolona szybkość %;stan cieplny): " + p(c).getString("gra_minuty", "").trim().replace("\n", " | "));
        return o;
    }
}
