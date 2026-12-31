package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Ustawienia: co działa samo, zasady zapobiegania, wyjątki i cofnięcie wszystkiego. */
public class SettingsActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui k;
    private LinearLayout access, guard, rules, end;
    private TextView kept;
    private boolean busy;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        LinearLayout page = k.column();
        page.setPadding(k.dp(24), k.dp(20), k.dp(24), k.dp(32));
        page.addView(k.header(this, "Ustawienia"));
        access = k.column();
        page.addView(access);
        guard = k.column();
        page.addView(guard, k.gap(12));
        rules = k.column();
        rules.addView(k.heading("Zapobieganie"), k.gap(32));
        rules.addView(k.text("Sprawdzam…", 17, Ui.DIM, false), k.gap(4));
        page.addView(rules);
        page.addView(k.heading("Apki, których nie ruszać"), k.gap(32));
        kept = k.text("", 17, Ui.DIM, false);
        page.addView(kept, k.gap(4));
        page.addView(k.button("Wybierz apki", false, v -> pick()), k.gap(12));
        end = k.column();
        page.addView(end, k.gap(32));
        page.addView(k.text("Chłodnik " + version(), 15, Ui.DIM, false), k.gap(28));
        setContentView(k.page(page));
    }

    @Override
    protected void onStart() {
        super.onStart();
        showAccess();
        showGuard();
        showKept();
        load();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private void showAccess() {
        access.removeAllViews();
        if (Link.ready) return;
        LinearLayout c = k.card(0);
        c.addView(k.text("Pełny dostęp jest wyłączony", 18, Ui.TEXT, true));
        c.addView(k.text("Bez niego nie widzę, które apki grzeją, i nie zmienię szarych opcji.", 16, Ui.DIM, false), k.gap(2));
        c.addView(k.button("Włącz pełny dostęp", false, v -> HomeActivity.connect(this, false)), k.gap(12));
        access.addView(c, k.gap(16));
    }

    // --- pilnowanie ---

    private void showGuard() {
        guard.removeAllViews();
        boolean on = Engine.prefs(this).getBoolean("watch", false);
        guard.addView(k.toggle("Pilnuj telefonu w tle", "Zapisuję temperaturę i szukam tego, co grzeje.", on, now -> {
            set("watch", now);
            HomeActivity.skip(this, "straznik", !now); // to wybór użytkownika, więc ekran główny o tym nie przypomina
            if (now) watch(); else if (!Cool.active(this)) stopService(new Intent(this, WatchService.class)); // przy chłodzeniu usługa sama się zamknie
            load(); // część zasad działa tylko z pilnowaniem w tle
            for (int i = 1; i < guard.getChildCount(); i++) Ui.enable(guard.getChildAt(i), now); // bez przebudowy, żeby TalkBack nie zgubił miejsca
        }));
        guard.addView(k.line());
        guard.addView(needsGuard("Sam zamykaj winne apki", "Nie ruszam apki, której używasz, ani muzyki i nawigacji.", "autofix", true, on));
        guard.addView(k.line());
        guard.addView(needsGuard("Chłodź sam od 41°", "Robię to samo co „Schłodź teraz”, a potem wszystko przywracam.", "autocool", false, on));
        guard.addView(k.line());
        guard.addView(needsGuard("Wyłącznik do snu", "Godzinę po zgaszeniu ekranu wciskam pauzę, żeby TikTok albo muzyka nie grały do rana.", "sen", false, on));
    }

    /** Bez pilnowania w tle ten przełącznik nic by nie robił, więc jest wtedy nieaktywny. */
    private Switch needsGuard(String name, String why, String key, boolean def, boolean on) {
        Switch w = k.toggle(name, why, Engine.prefs(this).getBoolean(key, def), now -> set(key, now));
        Ui.enable(w, on);
        return w;
    }

    private void set(String key, boolean on) { Engine.prefs(this).edit().putBoolean(key, on).apply(); }

    private void watch() {
        try {
            WatchService.start(this);
        } catch (RuntimeException e) { // system może odmówić, gdy ekran właśnie znika; ruszy przy następnym otwarciu
            android.util.Log.w("Chlodnik", "strażnik", e);
        }
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
            open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
    }

    // --- zapobieganie ---

    private void load() {
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            List<Prevent.Rule> l;
            try {
                l = Prevent.rules(app);
            } catch (RuntimeException e) {
                android.util.Log.w("Chlodnik", "zasady", e);
                l = new ArrayList<>();
            }
            List<Prevent.Rule> all = l;
            ui.post(() -> {
                if (isDestroyed() || busy) return;
                showAccess();
                showRules(all);
                showEnd(all);
            });
        });
    }

    private void showRules(List<Prevent.Rule> all) {
        rules.removeAllViews();
        List<Prevent.Rule> l = new ArrayList<>(all);
        // „zryw” to przełącznik „Sam zamykaj winne apki” wyżej. Reszta: nie ma tu nic do zrobienia.
        l.removeIf(r -> r.id.equals("zryw") || r.id.equals("wydajnosc") && r.state != Prevent.State.NEEDS_USER || r.state == Prevent.State.UNSUPPORTED && r.open == null);
        if (l.isEmpty()) return;
        rules.addView(k.heading("Zapobieganie"), k.gap(32));
        for (int i = 0; i < l.size(); i++) {
            Prevent.Rule r = l.get(i);
            if (i > 0) rules.addView(k.line());
            // Dobry stan, którego nie ustawił Chłodnik i nie umie zmienić: tylko informacja.
            boolean fine = r.state == Prevent.State.ON && !r.ours && r.open != null;
            if (!fine && (r.state == Prevent.State.ON || r.state == Prevent.State.OFF)) {
                // Zadanie czekające na zgaszony ekran jest włączone, tylko jeszcze nie zrobione.
                boolean yes = r.state == Prevent.State.ON || r.id.equals("kompilacja") && Prevent.compiling(this);
                boolean locked = !Link.ready && r.detail.startsWith("Do zmiany potrzebny"); // o dostępie mówi już karta na górze
                Switch w = k.toggle(r.title, locked ? r.why : join(r.why, r.detail), yes, on -> flip(r, on));
                Ui.enable(w, !locked);
                rules.addView(w);
                continue;
            }
            boolean user = r.state == Prevent.State.NEEDS_USER;
            LinearLayout row = k.column();
            row.setPadding(0, k.dp(14), 0, k.dp(14));
            row.addView(k.text(r.title, 18, user || fine ? Ui.TEXT : Ui.DIM, false));
            row.addView(k.text(user ? join(r.why, r.detail) : !r.detail.isEmpty() ? r.detail : fine ? r.why : "Ten telefon na to nie pozwala.", 16, fine ? Ui.COLD : Ui.DIM, false));
            if (!fine && r.open != null) {
                Button b = k.button("Otwórz", false, v -> open(r.open));
                b.setContentDescription("Otwórz: " + r.title);
                row.addView(b, k.gap(10));
            }
            rules.addView(row);
        }
    }

    private static String join(String a, String b) { return b == null || b.isEmpty() ? a : a + "\n" + b; }

    private void flip(Prevent.Rule r, boolean on) {
        busy = true;
        for (int i = rules.getChildCount() - 1; i >= 0; i--) if (rules.getChildAt(i) instanceof Switch w) {
            Ui.enable(w, false);
            if (!w.getText().toString().startsWith(r.title + "\n")) continue;
            TextView wait = k.text("Zmieniam. To może potrwać pół minuty.", 16, Ui.WARM, false);
            rules.addView(wait, i + 1);
            wait.announceForAccessibility(wait.getText());
        }
        Context app = getApplicationContext();
        Link.WORK.execute(() -> {
            boolean ok = false;
            try {
                ok = on ? Prevent.apply(app, r.id) : Prevent.undo(app, r.id);
            } catch (RuntimeException e) {
                android.util.Log.w("Chlodnik", "zasada " + r.id, e);
            }
            String msg = ok ? "" : Prevent.message(app, r.id);
            ui.post(() -> {
                busy = false;
                if (isDestroyed()) return;
                if (!msg.isEmpty()) toast(msg);
                load();
            });
        });
    }

    // --- wyjątki ---

    private void showKept() {
        Set<String> names = new TreeSet<>(String::compareToIgnoreCase);
        for (String p : Tweaks.keep(this)) names.add(Engine.label(this, p));
        kept.setText(names.isEmpty() ? "Telefonu, SMS-ów, budzika i klawiatury nigdy nie ruszam." : String.join(", ", names));
    }

    private void pick() {
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            Set<String> keep = Tweaks.keep(app), all = new HashSet<>(keep), guards = Engine.guards(app);
            for (ResolveInfo r : app.getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
                if (!guards.contains(r.activityInfo.packageName)) all.add(r.activityInfo.packageName);
            List<String[]> l = new ArrayList<>();
            for (String p : all) l.add(new String[]{p, Engine.label(app, p)});
            l.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
            String[] names = new String[l.size()];
            boolean[] on = new boolean[l.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = l.get(i)[1];
                on[i] = keep.contains(l.get(i)[0]);
            }
            ui.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                new AlertDialog.Builder(this).setTitle("Apki, których nie ruszać")
                        .setMultiChoiceItems(names, on, (d, i, yes) -> { if (yes) keep.add(l.get(i)[0]); else keep.remove(l.get(i)[0]); })
                        .setPositiveButton("Zapisz", (d, w) -> {
                            Set<String> added = new HashSet<>(keep);
                            added.removeAll(Tweaks.keep(app));
                            Engine.prefs(app).edit().putStringSet("shield_keep", keep).apply();
                            showKept();
                            Link.WORK.execute(() -> { for (String p : added) Patch.release(app, p); });
                        })
                        .setNegativeButton("Anuluj", null).show();
            });
        });
    }

    // --- cofanie ---

    private void showEnd(List<Prevent.Rule> l) {
        end.removeAllViews();
        end.addView(k.button("Wyłącz Chłodnika całkiem", false, v -> Off.ask(this)));
        boolean any = Patch.applied(this) || !Engine.prefs(this).getStringSet("restricted", new HashSet<>()).isEmpty();
        for (Prevent.Rule r : l) any |= r.ours;
        if (Patch.applied(this)) end.addView(k.button("Ulecz jeszcze raz", false, v -> HomeActivity.connect(this, true)), k.gap(12));
        if (any) end.addView(k.button("Cofnij wszystkie zmiany", false, v -> open(new Intent(this, HealActivity.class).putExtra("undo", true))), k.gap(12));
    }

    // --- drobiazgi ---

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            toast("Nie udało się otworzyć tego ekranu");
        }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
