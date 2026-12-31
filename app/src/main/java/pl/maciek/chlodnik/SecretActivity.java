package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Threads;

/** Tajne menu: otwiera je przytrzymanie temperatury na ekranie głównym. */
public class SecretActivity extends Activity {
    private Ui k;
    private LinearLayout last, inside;
    private Button play, look;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        LinearLayout page = k.column();
        page.setPadding(k.dp(24), k.dp(20), k.dp(24), k.dp(32));
        page.addView(k.header(this, "Tajne menu"));

        for (String id : new String[]{"calosc", "puls", "samouk"}) {
        Unit w = Units.get(id);
        page.addView(k.toggle(w.title, w.why, Unit.p(this).getBoolean(w.id, false), on -> {
            Context app = getApplicationContext();
            Link.POOL.execute(() -> {
                boolean ok = on ? Prevent.apply(app, w.id) : Prevent.undo(app, w.id);
                runOnUiThread(() -> android.widget.Toast.makeText(app, !ok ? Prevent.message(app, w.id) : on ? "Łatka założona" : "Łatka zdjęta", android.widget.Toast.LENGTH_LONG).show());
            });
        }), k.gap(20));
        }
        for (String s : Learner.result(this)) page.addView(k.text(s, 17, Ui.DIM, false), k.gap(6));
        page.addView(k.heading("Graj na czysto"), k.gap(36));
        page.addView(k.text("Zatrzymam apki do przewijania i uruchomię grę. W trakcie gry niczego nie zmieniam.", 17, Ui.DIM, false), k.gap(4));
        page.addView(k.toggle("Mierz klatki", "Raz na minutę. Po grze powiem, ile ich było i skąd spadek.", Game.measure(this), on -> Unit.p(this).edit().putBoolean("gra_mierz", on).commit()), k.gap(8));
        play = k.button("Wybierz grę", true, v -> choose());
        page.addView(play, k.gap(16));
        last = k.column();
        page.addView(last, k.gap(16));

        page.addView(k.heading("Zajrzyj do środka"), k.gap(36));
        inside = k.column();
        page.addView(inside, k.gap(4));
        inside.addView(k.text("Pokażę, co dokładnie robią trzy najbardziej zajęte apki.", 17, Ui.DIM, false));
        look = k.button("Sprawdź", false, v -> look());
        page.addView(look, k.gap(16));

        page.addView(k.heading("Ucisz stronę"), k.gap(36));
        page.addView(k.text("Znajdę kartę, która grzeje, i zatrzymam jej ruch bez zamykania.", 17, Ui.DIM, false), k.gap(4));
        page.addView(k.button("Sprawdź karty", false, v -> Tabs.open(this)), k.gap(16));
        setContentView(k.page(page));
    }

    @Override
    protected void onStart() {
        super.onStart();
        last.removeAllViews();
        List<String> l = Game.result(this);
        for (int i = 0; i < l.size(); i++) last.addView(k.text(l.get(i), 17, i == 0 ? Ui.TEXT : Ui.DIM, i == 0), k.gap(4));
    }

    private void choose() {
        List<ApplicationInfo> l = Game.games(this);
        if (l.isEmpty()) { play.setText("Nie widzę żadnej gry"); return; }
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) names[i] = l.get(i).loadLabel(getPackageManager()).toString();
        new AlertDialog.Builder(this).setTitle("Która gra?").setItems(names, (d, i) -> launch(l.get(i).packageName)).show();
    }

    private void launch(String pkg) {
        play.setEnabled(false);
        play.setText("Przygotowuję telefon…");
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            List<String> done = Game.clear(app);
            if (!done.isEmpty()) Engine.log(app, "Przed grą zatrzymałem: " + String.join(", ", done));
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                play.setEnabled(true);
                play.setText("Wybierz grę");
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i == null) return;
                if (Engine.prefs(app).getBoolean("watch", false) || Game.measure(app)) try { RecordService.start(app, pkg); } catch (RuntimeException ignored) { }
                startActivity(i);
            });
        });
    }

    private void look() {
        look.setEnabled(false);
        look.setText("Mierzę…");
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            List<String[]> o = new ArrayList<>();
            try {
                for (Diagnoser.App a : Engine.quick(app).apps) {
                    if (a.pkg == null || a.pkg.equals(getPackageName()) || o.size() >= 3) continue;
                    StringBuilder s = new StringBuilder();
                    int n = 0;
                    for (Threads.T t : Xray.now(app, a.pkg)) if (t.cpu >= 1 && n++ < 4) s.append(s.length() > 0 ? "\n" : "").append(Math.round(t.cpu)).append("%  ").append(t.what().isEmpty() ? t.name : t.what());
                    o.add(new String[]{a.label + ", " + Math.round(a.cpu) + "%", s.length() > 0 ? s.toString() : "Nic większego."});
                }
            } catch (Exception e) { android.util.Log.w("Chlodnik", "tajne menu: " + e); }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                look.setEnabled(true);
                look.setText("Sprawdź jeszcze raz");
                inside.removeAllViews();
                if (o.isEmpty()) inside.addView(k.text(Link.ready ? "Nic teraz mocno nie pracuje." : "Najpierw włącz pełny dostęp.", 17, Ui.DIM, false));
                for (String[] x : o) {
                    inside.addView(k.text(x[0], 18, Ui.TEXT, true), k.gap(10));
                    inside.addView(k.text(x[1], 17, Ui.DIM, false), k.gap(2));
                }
            });
        });
    }
}
