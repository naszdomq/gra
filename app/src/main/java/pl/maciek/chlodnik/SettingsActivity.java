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
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Ustawienia: na wierzchu to, co wymaga decyzji, a metody działające same są zwinięte w jednym wierszu. */
public class SettingsActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui k;
    private LinearLayout access, list, end;
    private boolean busy, open;
    private List<Prevent.Rule> all;
    /** Przełącznik ruszony jako ostatni: po przebudowie TalkBack ma na nim zostać. */
    private String touched = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        open = b != null ? b.getBoolean("open") : !watched();
        LinearLayout page = k.column();
        page.setPadding(k.dp(24), k.dp(20), k.dp(24), k.dp(32));
        page.addView(k.header(this, "Ustawienia"));
        access = k.column();
        page.addView(access);
        list = k.column();
        page.addView(list, k.gap(12));
        end = k.column();
        page.addView(end, k.gap(24));
        page.addView(k.text("Chłodnik " + version(), 15, Ui.DIM, false), k.gap(28));
        setContentView(k.page(page));
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putBoolean("open", open);
    }

    @Override
    protected void onStart() {
        super.onStart();
        showAccess();
        if (all == null) list.addView(k.text("Sprawdzam…", 17, Ui.DIM, false), k.gap(8));
        load();
    }

    private boolean watched() { return Engine.prefs(this).getBoolean("watch", false); }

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

    // --- lista ---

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
            List<Prevent.Rule> now = l;
            ui.post(() -> {
                if (isDestroyed() || busy) return;
                all = now;
                showAccess();
                showList();
                showEnd();
            });
        });
    }

    private void showList() {
        list.removeAllViews();
        // Czego telefon nie obsługuje, nie zajmuje miejsca. „wydajnosc” jest tu tylko wtedy, gdy trzeba ją wyłączyć.
        List<Prevent.Rule> auto = new ArrayList<>(), mine = new ArrayList<>();
        for (Prevent.Rule r : all)
            if (r.state != Prevent.State.UNSUPPORTED && !(r.id.equals("wydajnosc") && r.state != Prevent.State.NEEDS_USER)) (r.auto && r.state != Prevent.State.NEEDS_USER ? auto : mine).add(r);
        List<String> order = Arrays.asList("chrome", "dns", "lte");
        mine.sort((a, b) -> Integer.compare(order.indexOf(a.id), order.indexOf(b.id))); // nieznane, czyli czekające na użytkownika, idą pierwsze
        for (Prevent.Rule r : mine) add(rule(r));
        add(k.toggle("Wyłącznik do snu", "Godzinę po zgaszeniu ekranu wciskam pauzę, żeby TikTok albo muzyka nie grały do rana.", Engine.prefs(this).getBoolean("sen", false) && watched(), on -> {
            set("sen", on);
            if (on && !watched()) { // bez pilnowania w tle nic by nie robił
                set("watch", true);
                watch();
                load();
            }
        }));
        Set<String> names = new TreeSet<>(String::compareToIgnoreCase);
        for (String p : Tweaks.keep(this)) names.add(Engine.label(this, p));
        add(k.row("Apki, których nie ruszać", names.isEmpty() ? "Telefonu, SMS-ów, budzika i klawiatury nigdy nie ruszam." : String.join(", ", names), v -> pick()));

        boolean watch = watched(), cool = watch && Engine.prefs(this).getBoolean("autocool", false);
        int n = (watch ? 1 : 0) + (cool ? 1 : 0);
        for (Prevent.Rule r : auto) if (on(r)) n++;
        TextView head = k.expander("Działa samo: " + n + (n == 1 ? " rzecz" : " rzeczy"), open, v -> {
            open = !open;
            touched = "Działa samo";
            showList();
        });
        head.setTextSize(18);
        head.setMinHeight(k.dp(64));
        add(head);
        if (!open) {
            focus();
            return;
        }
        add(k.toggle("Pilnuj telefonu w tle", "Zapisuję temperaturę i szukam tego, co grzeje. Bez tego reszta nie działa.", watch, now -> {
            set("watch", now);
            touched = "Pilnuj telefonu w tle";
            HomeActivity.skip(this, "straznik", !now); // to wybór użytkownika, więc ekran główny o tym nie przypomina
            if (now) watch(); else if (!Cool.active(this)) stopService(new Intent(this, WatchService.class)); // przy chłodzeniu usługa sama się zamknie
            load();
        }));
        Switch c = k.toggle("Chłodź sam od 41°", "Zatrzymuję to, co grzeje w tle, a gdy telefon ostygnie, wszystko przywracam.", cool, now -> {
            set("autocool", now);
            touched = "Chłodź sam od 41°";
            showList();
        });
        Ui.enable(c, watch);
        add(c);
        for (Prevent.Rule r : auto) add(rule(r));
        focus();
    }

    /** Zadanie czekające na zgaszony ekran jest włączone, tylko jeszcze nie zrobione. */
    private boolean on(Prevent.Rule r) { return r.state == Prevent.State.ON || r.id.equals("kompilacja") && Prevent.compiling(this); }

    private void add(View v) {
        if (list.getChildCount() > 0) list.addView(k.line());
        list.addView(v);
    }

    private void focus() {
        if (touched.isEmpty() || !getSystemService(AccessibilityManager.class).isTouchExplorationEnabled()) return;
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i) instanceof TextView t && t.getText().toString().startsWith(touched))
            t.post(() -> t.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
    }

    private static String title(Prevent.Rule r) { return r.id.equals("dns") ? "Mniej reklam" : r.title; }

    private View rule(Prevent.Rule r) {
        // Dobry stan, którego nie ustawił Chłodnik i nie umie zmienić: tylko informacja.
        boolean fine = r.state == Prevent.State.ON && !r.ours && r.open != null, user = r.state == Prevent.State.NEEDS_USER;
        if (!fine && !user) {
            boolean locked = !Link.ready && r.detail.startsWith("Do zmiany potrzebny"); // o dostępie mówi już karta na górze
            Switch w = k.toggle(title(r), locked ? r.why : join(r.why, r.detail), on(r), on -> flip(r, on));
            Ui.enable(w, !locked);
            return w;
        }
        LinearLayout row = k.column();
        row.setPadding(0, k.dp(14), 0, k.dp(14));
        row.addView(k.text(title(r), 18, Ui.TEXT, false));
        row.addView(k.text(user ? join(r.why, r.detail) : r.detail.isEmpty() ? r.why : r.detail, 16, fine ? Ui.COLD : Ui.DIM, false));
        if (user && r.open != null) {
            Button b = k.button("Otwórz", false, v -> open(r.open));
            b.setContentDescription("Otwórz: " + title(r));
            row.addView(b, k.gap(10));
        }
        return row;
    }

    private static String join(String a, String b) { return b == null || b.isEmpty() ? a : a + "\n" + b; }

    private void flip(Prevent.Rule r, boolean on) {
        busy = true;
        touched = title(r);
        for (int i = list.getChildCount() - 1; i >= 0; i--) if (list.getChildAt(i) instanceof Switch w) {
            Ui.enable(w, false);
            if (!w.getText().toString().startsWith(title(r) + "\n")) continue;
            TextView wait = k.text("Zmieniam. To może potrwać pół minuty.", 16, Ui.WARM, false);
            list.addView(wait, i + 1);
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

    // --- wyjątki ---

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
                            if (all != null) showList();
                            Link.WORK.execute(() -> { for (String p : added) Patch.release(app, p); });
                        })
                        .setNegativeButton("Anuluj", null).show();
            });
        });
    }

    // --- cofanie ---

    private void showEnd() {
        end.removeAllViews();
        boolean any = Patch.applied(this) || !Engine.prefs(this).getStringSet("restricted", new HashSet<>()).isEmpty();
        for (Prevent.Rule r : all) any |= r.ours;
        if (Patch.applied(this)) end.addView(k.button("Ulecz jeszcze raz", false, v -> HomeActivity.connect(this, true)), k.gap(0));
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
