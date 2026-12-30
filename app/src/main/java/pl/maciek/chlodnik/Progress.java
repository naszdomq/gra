package pl.maciek.chlodnik;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import pl.maciek.chlodnik.core.Days;
import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Health;

/** Postęp: raz na dobę podsumowuje miniony dzień, żeby było widać, czy telefon grzeje się mniej niż wcześniej. */
final class Progress extends Unit {
    Progress() { super("postep", "Postęp", "", true, false); }

    private static SharedPreferences s(Context c) { return c.getSharedPreferences("postep", Context.MODE_PRIVATE); }

    /** Zakończone dni, od najstarszego. Brakujące dopisuje z podanych wpisów skrzynki. Wątek roboczy. */
    static synchronized List<Days.Day> days(Context c, List<Detective.Row> rows) {
        List<Days.Day> had = Days.read(s(c).getString("dni", ""));
        LocalDate today = LocalDate.now();
        if (today.toString().equals(s(c).getString("zamkniete", ""))) return had;
        ZoneId z = ZoneId.systemDefault();
        String app = "";
        LocalDate since = today;
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            app = i.versionName;
            since = Instant.ofEpochMilli(i.lastUpdateTime).atZone(z).toLocalDate();
        } catch (PackageManager.NameNotFoundException ignored) { }
        List<Days.Day> l = Days.fill(had, rows, today, z, app, since);
        s(c).edit().putString("dni", Days.write(l)).putString("zamkniete", today.toString()).commit();
        return l;
    }

    static Days.Day today(List<Detective.Row> rows) { return Days.sum(rows, LocalDate.now(), ZoneId.systemDefault()); }

    @Override void look(Context c, boolean screen, long now) {
        if (!LocalDate.now().toString().equals(s(c).getString("zamkniete", ""))) days(c, BlackBox.rows(c));
    }

    @Override List<String> report(Context c) throws Exception {
        List<Detective.Row> rows = BlackBox.rows(c);
        Days.Day t = today(rows);
        t.app = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        return Days.report(days(c, rows), t);
    }

    @Override List<String[]> data(Context c) {
        List<Detective.Row> rows = BlackBox.rows(c);
        Days.Day t = today(rows);
        List<String[]> l = new ArrayList<>();
        l.add(new String[]{"dzis_max", Health.raw(t.max)});
        l.add(new String[]{"tydzien_max", Health.raw(Days.week(days(c, rows), LocalDate.now())[0])}); // średnia z najwyższych temperatur dnia
        l.add(new String[]{"minuty_goraco", "" + Math.round(t.hot)});
        return l;
    }
}
