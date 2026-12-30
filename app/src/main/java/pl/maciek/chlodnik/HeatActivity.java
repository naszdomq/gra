package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import pl.maciek.chlodnik.core.Days;
import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Diary;

/** Co grzało: najpierw odpowiedź, potem to, co Chłodnik z tym zrobił, na końcu wykres i ocena, czy jest lepiej. */
public class HeatActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui k;
    private LinearLayout page;

    /** Wszystko na ekran, policzone w wątku roboczym. */
    private static final class Story {
        String head, more = "", why = "", trend = "";
        boolean guilty, access, web;
        final List<String> tabs = new ArrayList<>();
        List<Diary.Deed> deeds;
        double[] temps;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        LinearLayout all = k.column();
        all.setPadding(k.dp(24), k.dp(20), k.dp(24), k.dp(32));
        all.addView(k.header(this, "Co grzało"));
        page = k.column();
        page.addView(k.text("Czytam zapis…", 17, Ui.DIM, false));
        all.addView(page, k.gap(20));
        setContentView(k.page(all));
    }

    @Override
    protected void onStart() {
        super.onStart();
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            Story s = story(app);
            ui.post(() -> { if (!isDestroyed()) show(s); });
        });
    }

    private static Story story(Context c) {
        Story s = new Story();
        long now = System.currentTimeMillis(), from = now - 48 * 3600_000L;
        List<Detective.Row> rows = BlackBox.rows(c), two = new ArrayList<>(rows);
        two.removeIf(r -> r.t < from);
        Detective.Report r = Detective.analyze(two, now, p -> Engine.label(c, p));
        List<Days.Load> loads = Days.loads(two, from, now + 60_000);
        loads.removeIf(x -> x.work < 1000); // mniej niż 10 minut pełnego rdzenia przez dwa dni nikogo nie zagrzało
        Set<String> web = Engine.browsers(c);
        for (Days.Load x : loads) s.web |= web.contains(x.name);
        s.guilty = !loads.isEmpty() || !r.suspects.isEmpty();
        if (!loads.isEmpty()) {
            Days.Load x = loads.get(0);
            double back = x.back / x.work;
            boolean sys = x.name.equals(Days.ANDROID);
            s.head = "Najczęściej grzeje " + name(c, x.name) + (sys ? "" : back >= 0.7 ? " w tle" : back <= 0.3 ? " podczas używania" : ", także w tle");
            s.more = "W 2 dni: " + Days.time(x.minutes) + " mocnej pracy, średnio " + Math.round(x.cpu()) + "% rdzenia.";
            List<String> next = new ArrayList<>();
            for (Days.Load y : loads.subList(1, Math.min(3, loads.size()))) next.add(name(c, y.name));
            if (!next.isEmpty()) s.more += " Dalej: " + String.join(", ", next) + ".";
            if (!sys) s.why = Hints.why(c, x.name);
        } else if (!r.suspects.isEmpty()) { // bez pomiaru apek zostaje to, co działo się przy nagrzewaniu
            Detective.Suspect x = r.suspects.get(0);
            int end = x.why.indexOf("°. ");
            s.head = x.title;
            s.more = end < 0 ? x.why : x.why.substring(0, end + 2);
        } else s.head = !Engine.prefs(c).getBoolean("watch", false) ? "Nie wiem, bo nie pilnuję telefonu w tle. Włączysz to w Ustawieniach."
                : r.hours < 1 ? "Dopiero zaczynam zapis. Zajrzyj tu za kilka godzin."
                : r.episodes == 0 ? "Od 2 dni nic mocno nie grzało." : "Telefon się grzał, ale nic się przy tym nie powtarza.";
        String screen = Hints.screen(c);
        if (!screen.isEmpty()) s.why += (s.why.isEmpty() ? "" : "\n") + screen;
        s.access = Link.ping(c);
        s.tabs.addAll(Hints.tabs(c));
        LocalDateTime at = LocalDateTime.now();
        s.deeds = Diary.deeds(Engine.prefs(c).getString("log", ""), at);
        s.deeds.removeIf(d -> d.text.startsWith("Zamrażarka działa")); // ma dokładniejszy wpis niżej
        Diary.Deed ice = Diary.frozen(Prevent.frozen(c), ZoneId.systemDefault(), p -> Engine.label(c, p));
        if (ice != null) s.deeds.add(ice);
        s.deeds.sort((a, b) -> b.at.compareTo(a.at));
        s.temps = r.temps;
        if (!rows.isEmpty()) s.trend = Days.text(Days.compare(Progress.days(c, rows), LocalDate.now()));
        return s;
    }

    private static String name(Context c, String n) { return n.equals(Days.ANDROID) ? "sam system Android" : Engine.label(c, n); }

    private void show(Story s) {
        page.removeAllViews();
        page.addView(k.text(s.head, 22, s.guilty ? Ui.PINK : Ui.TEXT, true));
        if (!s.more.isEmpty()) page.addView(k.text(s.more, 17, Ui.DIM, false), k.gap(6));
        if (!s.why.isEmpty()) page.addView(k.text(s.why, 17, Ui.TEXT, false), k.gap(8));
        if (!s.access) {
            page.addView(k.text("Bez pełnego dostępu nie widzę, które apki pracują.", 17, Ui.DIM, false), k.gap(10));
            page.addView(k.button("Włącz pełny dostęp", false, v -> HomeActivity.connect(this, false)), k.gap(12));
        } else if (s.web || !s.tabs.isEmpty()) {
            LinearLayout c = k.card(0);
            c.addView(k.heading("Karty w przeglądarce"));
            if (s.tabs.isEmpty()) c.addView(k.text("Sprawdzę, która otwarta strona grzeje telefon.", 17, Ui.DIM, false), k.gap(4));
            for (String x : s.tabs) c.addView(k.text(x, 17, Ui.TEXT, false), k.gap(6));
            c.addView(k.button("Sprawdź karty", true, v -> Hints.openTabs(this)), k.gap(12));
            page.addView(c, k.gap(20));
        }

        page.addView(k.heading("Co Chłodnik zrobił"), k.gap(32));
        if (s.deeds.isEmpty()) page.addView(k.text("Jeszcze nic nie wymagało działania.", 17, Ui.DIM, false), k.gap(6));
        LocalDateTime now = LocalDateTime.now();
        for (Diary.Deed d : s.deeds.subList(0, Math.min(6, s.deeds.size()))) {
            LinearLayout row = k.column();
            row.addView(k.text(d.text, 17, Ui.TEXT, false));
            row.addView(k.text(Diary.when(d.at, now) + (d.times > 1 ? ", tego dnia " + d.times + " razy" : ""), 15, Ui.DIM, false));
            page.addView(row, k.gap(12));
        }

        if (Ui.Chart.any(s.temps)) {
            page.addView(k.heading("Bateria przez 24 godziny"), k.gap(32));
            page.addView(new Ui.Chart(this, s.temps), k.gap(8));
        }
        if (!s.trend.isEmpty()) page.addView(k.text(s.trend, 17, Ui.DIM, false), k.gap(16));
    }
}
