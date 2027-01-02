package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Diagnoser;

/** Co grzało: temperatura z doby, winowajcy i to, co pracuje w tej chwili. */
public class HeatActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui k;
    private LinearLayout past, tabs, now;
    private Button again;
    private boolean measuring;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        LinearLayout page = k.column();
        page.setPadding(k.dp(24), k.dp(20), k.dp(24), k.dp(32));
        page.addView(k.header(this, "Co grzało"));
        past = k.column();
        page.addView(past, k.gap(20));
        past.addView(k.text("Czytam zapis…", 17, Ui.DIM, false));
        page.addView(k.heading("Strony w przeglądarce"), k.gap(36));
        tabs = k.column();
        page.addView(tabs, k.gap(4));
        page.addView(k.button("Sprawdź karty", false, v -> Tabs.open(this)), k.gap(16));
        page.addView(k.heading("Co pracuje teraz"), k.gap(36));
        now = k.column();
        now.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(now, k.gap(4));
        again = k.button("Zmierz jeszcze raz", false, v -> measure());
        page.addView(again, k.gap(16));
        setContentView(k.page(page));
        say("Sprawdzam…");
        again.setVisibility(View.GONE);
        Link.refresh(this, () -> { if (!isDestroyed()) measure(); });
    }

    @Override
    protected void onStart() {
        super.onStart();
        BlackBox.load(this, r -> { if (!isDestroyed()) past(r); });
        tabs.removeAllViews();
        List<String> l = Tabs.shown(this);
        if (l.isEmpty()) l.add("Pokażę, która karta grzeje telefon. Potrzebne jest domowe Wi-Fi.");
        for (String x : l) tabs.addView(k.text(x, 17, Ui.DIM, false), k.gap(4));
    }

    // --- ostatnia doba ---

    private void past(Detective.Report r) {
        past.removeAllViews();
        boolean chart = Ui.Chart.any(r.temps);
        if (chart) {
            past.addView(k.heading("Temperatura z 24 godzin"));
            past.addView(new Ui.Chart(this, r.temps), k.gap(8));
        }
        past.addView(k.heading("Winowajcy"), k.gap(chart ? 32 : 0));
        if (r.suspects.isEmpty()) {
            past.addView(k.text(!Engine.prefs(this).getBoolean("watch", false) ? "Nie wiem, bo nie pilnuję telefonu w tle. Włączysz to w Ustawieniach."
                    : r.hours < 1 ? "Dopiero zaczynam zapis. Zajrzyj tu za kilka godzin."
                    : r.episodes == 0 ? "Telefon ani razu się nie nagrzał."
                    : "Telefon się grzał, ale nic się przy tym nie powtarza.", 17, Ui.DIM, false), k.gap(6));
            return;
        }
        for (int i = 0; i < Math.min(4, r.suspects.size()); i++) {
            Detective.Suspect s = r.suspects.get(i);
            LinearLayout row = k.column();
            row.setPadding(0, k.dp(12), 0, k.dp(12));
            row.addView(k.text(s.title + " (" + s.sure() + ")", i == 0 ? 22 : 18, i == 0 ? Ui.PINK : Ui.TEXT, true));
            int end = s.why.indexOf("°. ");
            row.addView(k.text(end < 0 ? s.why : s.why.substring(0, end + 2), 17, Ui.DIM, false), k.gap(2));
            String what = s.pkg == null ? "" : Xray.say(this, s.pkg);
            if (!what.isEmpty()) row.addView(k.text(what, 17, Ui.TEXT, false), k.gap(4));
            if (i > 0) past.addView(k.line());
            past.addView(row);
        }
    }

    // --- ta chwila ---

    private void say(String s) {
        now.removeAllViews();
        now.addView(k.text(s, 17, Ui.DIM, false));
    }

    private void measure() {
        if (measuring) return;
        if (!Link.ready) {
            say("Bez pełnego dostępu Android tego nie pokazuje.");
            again.setVisibility(View.VISIBLE);
            again.setText("Włącz pełny dostęp");
            again.setOnClickListener(v -> HomeActivity.connect(this, false));
            return;
        }
        measuring = true;
        again.setVisibility(View.VISIBLE);
        again.setOnClickListener(v -> measure());
        again.setEnabled(false);
        again.setText("Mierzę…");
        Context app = getApplicationContext();
        Link.WORK.execute(() -> {
            List<Diagnoser.App> l = null;
            try { l = Engine.quick(app).apps; } catch (Exception e) { android.util.Log.w("Chlodnik", "pomiar: " + e); }
            List<Diagnoser.App> apps = l;
            ui.post(() -> {
                measuring = false;
                if (isDestroyed()) return;
                again.setEnabled(true);
                again.setText("Zmierz jeszcze raz");
                if (apps == null) say("Pomiar się nie udał."); else show(apps);
            });
        });
    }

    private void show(List<Diagnoser.App> all) {
        List<Diagnoser.App> l = new ArrayList<>();
        // Nazwy procesów systemu nic nie mówią użytkownikowi, więc idą razem w jednym wierszu.
        Diagnoser.App sys = new Diagnoser.App();
        sys.label = "System Android";
        for (Diagnoser.App a : all) if (a.pkg == null) sys.cpu += a.cpu; else if (l.size() < 5 && a.cpu >= 1) l.add(a);
        if (sys.cpu >= 1) l.add(sys);
        l.sort((x, y) -> Double.compare(y.cpu, x.cpu));
        if (l.isEmpty()) {
            say("Nic, co by grzało telefon.");
            return;
        }
        now.removeAllViews();
        now.addView(k.text("100% to jeden rdzeń procesora zajęty bez przerwy.", 15, Ui.DIM, false));
        for (Diagnoser.App a : l) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(k.dp(48));
            row.addView(k.text(a.label, 18, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
            // Ta sama granica, od której apka w tle uchodzi za winną.
            TextView n = k.text(Math.round(a.cpu) + "%", 18, a.cpu >= 12 && !a.foreground ? Ui.WARM : Ui.DIM, true);
            n.setPadding(k.dp(12), 0, 0, 0);
            row.addView(n);
            row.setContentDescription(a.label + ", " + Math.round(a.cpu) + " procent");
            row.setFocusable(true);
            now.addView(row);
        }
    }
}
