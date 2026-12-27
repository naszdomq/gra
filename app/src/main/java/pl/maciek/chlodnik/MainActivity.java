package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.HashSet;
import java.util.Locale;

import pl.maciek.chlodnik.core.Diagnoser;

public class MainActivity extends Activity {
    private static final int CARD = 0xFF2A2030, TEXT = 0xFFF7EEF2, DIM = 0xFFB9A8B4,
            PINK = 0xFFF26B8A, COLD = 0xFF8FD3C1, WARMC = 0xFFF5B35C, HOTC = 0xFFFF6B4A;

    private TextView temp, state;
    private Button check;
    private ScrollView scroll;
    private LinearLayout body;
    private boolean busy;

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            showTemp(i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = column();
        root.setPadding(dp(20), dp(28), dp(20), dp(40));
        temp = text("", 72, COLD, true);
        state = text("", 17, DIM, false);
        check = button("Znajdź przyczynę", true, v -> work(d -> Engine.check(this, false, d)));
        root.addView(temp);
        root.addView(state);
        root.addView(check, gap(20));
        body = column();
        root.addView(body);
        scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (Engine.prefs(this).getBoolean("watch", false)) WatchService.start(this);
        if (!RecordService.running && Restore.pending(this)) Link.WORK.execute(() -> Restore.all(this));
        render();
        Link.auto(this, this::render);
    }

    @Override
    protected void onStop() {
        unregisterReceiver(battery);
        super.onStop();
    }

    private void showTemp(double t) {
        temp.setText(String.format(new Locale("pl"), "%.1f°", t));
        temp.setTextColor(t >= Diagnoser.HOT ? HOTC : t >= Diagnoser.WARM ? WARMC : COLD);
        state.setText(t >= Diagnoser.HOT ? "Bateria jest gorąca" : t >= Diagnoser.WARM ? "Bateria jest za ciepła" : "Temperatura baterii w normie");
    }

    private interface Job { void run(Engine.Done d); }

    private void work(Job j) {
        if (busy) return;
        busy = true;
        check.setEnabled(false);
        check.setText(Link.ready ? "Badam telefon, ok. 15 s…" : "Sprawdzam podstawy…");
        j.run(r -> {
            busy = false;
            if (isDestroyed()) return;
            check.setEnabled(true);
            check.setText("Sprawdź ponownie");
            render();
            scroll.smoothScrollTo(0, 0);
        });
    }

    private void render() {
        body.removeAllViews();
        boolean ready = Link.ready;
        Engine.Report r = Engine.last;
        if (r != null) {
            long age = (System.currentTimeMillis() - r.time) / 60_000;
            if (age >= 5) body.addView(text("Wynik sprzed " + age + " min. Sprawdź ponownie.", 14, WARMC, false), gap(14));
            if (!r.env.measured) {
                LinearLayout q = card(WARMC);
                q.addView(text("To tylko podstawy, apek nie zmierzyłem", 18, TEXT, true));
                q.addView(text("Bez pełnego dostępu Android tego nie pokazuje. Dokładniej sprawdzisz testem 5 minut albo nagraniem. Oba działają na LTE.", 15, DIM, false), gap(4));
            }
            if (!r.note.isEmpty()) card(COLD).addView(text(r.note, 16, TEXT, false));
            if (r.causes.isEmpty()) {
                LinearLayout c = card(0);
                c.addView(text(r.env.measured ? "Nic teraz nie grzeje telefonu" : "Nie widzę przyczyny", 19, TEXT, true));
                if (r.env.measured) c.addView(text("Sprawdź w chwili, gdy telefon jest ciepły, albo włącz strażnika.", 15, DIM, false));
            }
            for (int i = 0; i < Math.min(4, r.causes.size()); i++) cause(r.causes.get(i), i == 0, ready, r.env.measured);
            if (!r.apps.isEmpty()) {
                LinearLayout c = card(0);
                c.addView(text("Co pracuje teraz", 17, TEXT, true));
                c.addView(text("100% to jeden pełny rdzeń procesora", 13, DIM, false));
                for (int i = 0; i < Math.min(6, r.apps.size()); i++) {
                    Diagnoser.App a = r.apps.get(i);
                    c.addView(text(Math.round(a.cpu) + "%   " + a.label + (a.foreground ? " (na ekranie)" : ""), 15, TEXT, false), gap(6));
                }
            }
        }
        String test = Engine.prefs(this).getString("test", ""), session = Engine.prefs(this).getString("session", "");
        if (!session.isEmpty()) report("Raport z nagrania", session);
        if (!test.isEmpty()) report("Wynik testu 5 minut", test);
        game();
        LinearLayout lab = card(0);
        lab.addView(text("Szukaj bez Wi-Fi", 19, TEXT, true));
        lab.addView(text("Test mierzy, ile prądu bierze ekran, sieć i reszta telefonu. Nagranie sprawdza zwykłe używanie, np. przeglądarkę.", 15, DIM, false), gap(4));
        lab.addView(button("Test 5 minut", false, v -> startActivity(new Intent(this, TestActivity.class))), gap(12));
        if (!RecordService.running) lab.addView(button("Nagrywaj, co grzeje", false, v -> { RecordService.start(this, null); body.postDelayed(this::render, 500); }), gap(4));
        else if (RecordService.gameLabel == null) lab.addView(button("Zakończ nagranie", true, v -> stopRecord()), gap(4));
        if (!Usage.granted(this)) need(lab, "Zezwól na dostęp do użycia, żebym wiedział, która apka jest na ekranie i co działa w tle.", Settings.ACTION_USAGE_ACCESS_SETTINGS, false);
        if (!ready) setup();
        if (r != null && !r.env.measured && !r.usage.isEmpty()) {
            LinearLayout u = card(0);
            u.addView(text("Co działało w tle przez dobę", 17, TEXT, true));
            u.addView(text("To podejrzani, nie dowód. Nieużywaną apkę zatrzymaj w ustawieniach.", 13, DIM, false));
            for (String x : r.usage) u.addView(text(x, 15, TEXT, false), gap(6));
            u.addView(button("Otwórz listę apek", false, v -> open(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))), gap(12));
        }
        if (r != null && r.env.measured && !r.usage.isEmpty()) {
            LinearLayout u = card(0);
            u.addView(text("Co zużyło prąd od ostatniego ładowania", 17, TEXT, true));
            u.addView(text("Szacunek Androida. Pokazuje też to, co grzało wcześniej.", 13, DIM, false));
            for (String x : r.usage) u.addView(text(x, 15, TEXT, false), gap(6));
        }
        if (r != null) {
            LinearLayout u = card(0);
            u.addView(text("Wszystko, co sprawdziłem", 17, TEXT, true));
            for (Diagnoser.Check k : r.checks) {
                TextView t = text((k.state == 1 ? "✓  " : k.state == 0 ? "!  " : "–  ") + k.name + ": " + k.value, 15,
                        k.state == 0 ? WARMC : k.state == 1 ? TEXT : DIM, false);
                u.addView(t, gap(6));
            }
            if (ready) u.addView(button("Zamknij wszystko w tle", false, v -> work(d -> Engine.killAll(this, d))), gap(14));
        }
        LinearLayout c = card(0);
        c.addView(toggle("Strażnik temperatury", "watch", false, on -> {
            if (on) {
                WatchService.start(this);
                if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
                    open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
            } else stopService(new Intent(this, WatchService.class));
        }));
        c.addView(text("Od 39° sam szuka winnego.", 14, DIM, false));
        c.addView(toggle("Sam zamykaj winne apki w tle", "autofix", true, on -> { }), gap(12));
        c.addView(text("Nie rusza telefonu, SMS-ów, budzika, muzyki, gier ani apki, której używasz. Wymaga pełnego dostępu.", 14, DIM, false));

        for (String pkg : Engine.prefs(this).getStringSet("restricted", new HashSet<>())) {
            LinearLayout x = card(0);
            x.addView(text(Engine.label(this, pkg) + " jest ograniczona w tle", 15, TEXT, false));
            x.addView(button("Cofnij", false, v -> work(d -> Engine.restrict(this, pkg, false, d))), gap(8));
        }
        String log = Engine.prefs(this).getString("log", "");
        if (!log.isEmpty()) {
            LinearLayout x = card(0);
            x.addView(text("Historia", 17, TEXT, true));
            x.addView(text(log, 14, DIM, false), gap(6));
        }
    }

    private void report(String title, String s) {
        String[] l = s.split("\n");
        LinearLayout c = card(COLD);
        c.addView(text(title, 19, TEXT, true));
        c.addView(text(l[0], 13, DIM, false));
        for (int i = 1; i < l.length; i++) if (l[i].length() > 1) {
            boolean w = l[i].startsWith("!");
            c.addView(text((w ? "!  " : "") + l[i].substring(1), 15, w ? WARMC : TEXT, false), gap(8));
        }
    }

    private void need(LinearLayout c, String why, String action, boolean pkg) {
        c.addView(text(why + " Jeśli przełącznik jest szary: Informacje o apce Chłodnik → trzy kropki → Zezwól na ustawienia z ograniczeniami.", 14, WARMC, false), gap(12));
        c.addView(button("Zezwól", false, v -> open(pkg ? new Intent(action, Uri.parse("package:" + getPackageName())) : new Intent(action))), gap(6));
    }

    private void stopRecord() {
        startService(new Intent(this, RecordService.class).putExtra("stop", true));
        body.postDelayed(() -> { render(); scroll.smoothScrollTo(0, 0); }, 1500);
    }

    private void game() {
        LinearLayout c = card(PINK);
        c.addView(text("Tryb gry", 22, TEXT, true));
        java.util.List<android.content.pm.ApplicationInfo> games = new java.util.ArrayList<>();
        for (android.content.pm.ApplicationInfo a : getPackageManager().getInstalledApplications(0))
            if ((a.category == android.content.pm.ApplicationInfo.CATEGORY_GAME || a.packageName.startsWith("com.riotgames."))
                    && getPackageManager().getLaunchIntentForPackage(a.packageName) != null) games.add(a);
        if (games.isEmpty()) {
            c.addView(text("Nie widzę żadnej gry na tym telefonie.", 15, DIM, false), gap(4));
            return;
        }
        String saved = Engine.prefs(this).getString("game", ""), g = null;
        for (android.content.pm.ApplicationInfo a : games) if (a.packageName.equals(saved)) g = saved;
        if (g == null) for (android.content.pm.ApplicationInfo a : games) if (a.packageName.contains("wildrift")) g = a.packageName;
        if (g == null) g = games.get(0).packageName;
        String pick = g;
        if (RecordService.running && RecordService.gameLabel != null) {
            c.addView(text("Trwa: " + RecordService.gameLabel, 16, TEXT, false), gap(4));
            c.addView(button("Zakończ i pokaż raport", true, v -> stopRecord()), gap(12));
            return;
        }
        c.addView(text("Ściemnia ekran, gdy bateria się nagrzewa, ostrzega przed przegrzaniem i po grze mówi, co grzało. Potem przywraca ustawienia.", 15, DIM, false), gap(4));
        c.addView(button("Graj: " + Engine.label(this, pick), true, v -> play(pick)), gap(12));
        if (games.size() > 1) c.addView(button("Wybierz inną grę", false, v -> {
            String[] n = new String[games.size()];
            for (int i = 0; i < n.length; i++) n[i] = Engine.label(this, games.get(i).packageName);
            new android.app.AlertDialog.Builder(this).setItems(n, (d, i) -> {
                Engine.prefs(this).edit().putString("game", games.get(i).packageName).apply();
                render();
            }).show();
        }), gap(4));
        if (Link.ready) {
            c.addView(toggle("60 klatek i 80% rozdzielczości", "strong", false, on -> { }), gap(12));
            c.addView(text("Chłodzi najmocniej. Używa trybu gier Androida i nie rusza plików gry, ale Riot nigdzie tego wprost nie zatwierdza. Najbezpieczniej ustawić to samo w opcjach gry.", 14, DIM, false));
        }
        if (!Settings.System.canWrite(this)) need(c, "Zezwól na zmianę ustawień, żebym mógł ściemniać ekran.", Settings.ACTION_MANAGE_WRITE_SETTINGS, true);
    }

    private void play(String g) {
        if (busy) return;
        busy = true;
        Link.WORK.execute(() -> {
            String err = RecordService.strong(this, g);
            runOnUiThread(() -> {
                busy = false;
                if (!err.isEmpty()) android.widget.Toast.makeText(this, err, android.widget.Toast.LENGTH_LONG).show();
                RecordService.start(this, g);
                Intent i = getPackageManager().getLaunchIntentForPackage(g);
                if (i != null) open(i);
            });
        });
    }

    private void cause(Diagnoser.Cause x, boolean first, boolean ready, boolean measured) {
        LinearLayout c = card(first ? PINK : 0);
        if (first) c.addView(text(measured ? "Najbardziej prawdopodobna przyczyna" : "Możliwy trop", 13, PINK, true));
        c.addView(text(x.title, first ? 22 : 18, TEXT, true));
        c.addView(text(x.why, 15, DIM, false), gap(4));
        switch (x.fix) {
            case STOP:
                c.addView(button("Zatrzymaj", first, v -> work(d -> Engine.fix(this, x.fix, x.pkg, d))), gap(12));
                int n = Engine.prefs(this).getInt("n:" + x.pkg, 0);
                c.addView(button(n >= 2 ? "Ogranicz na stałe (winna już " + n + " razy)" : "Ogranicz w tle na stałe", false,
                        v -> work(d -> Engine.restrict(this, x.pkg, true, d))), gap(4));
                break;
            case RESTART_APP:
                c.addView(button("Uruchom przeglądarkę na nowo", first, v -> work(d -> Engine.fix(this, x.fix, x.pkg, d))), gap(12));
                break;
            case SAVER:
                if (ready) c.addView(button("Włącz tryb chłodzenia", first, v -> work(d -> Engine.fix(this, x.fix, null, d))), gap(12));
                break;
            case WIFI:
                c.addView(button("Przełącz na Wi-Fi", first, v -> open(new Intent(Settings.Panel.ACTION_WIFI))), gap(12));
                break;
            case BRIGHTNESS:
                c.addView(button("Ustawienia ekranu", first, v -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS))), gap(12));
                break;
            case LOCATION:
                c.addView(button("Ustawienia lokalizacji", first, v -> open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))), gap(12));
                break;
            case HOTSPOT:
            case NETWORK:
                c.addView(button("Ustawienia sieci", first, v -> open(new Intent(Settings.ACTION_WIRELESS_SETTINGS))), gap(12));
                break;
            case BATTERY:
                c.addView(button("Ustawienia baterii", first, v -> open(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY))), gap(12));
                break;
            default:
        }
    }

    private void setup() {
        LinearLayout c = card(WARMC);
        c.addView(text("Pełny dostęp (dokładniejszy)", 19, TEXT, true));
        if (Link.paired(this)) {
            c.addView(text("Telefon jest już sparowany. Po restarcie połącz się na chwilę z Wi-Fi lub hotspotem i naciśnij Uruchom.", 15, DIM, false), gap(4));
            c.addView(button("Uruchom", true, v -> work(d -> Link.WORK.execute(() -> {
                String err = null;
                try {
                    Link.startModule(this);
                } catch (Throwable e) {
                    android.util.Log.e("Chlodnik", "start", e);
                    err = "Nie udało się. Sprawdź, czy działa Wi-Fi i czy Debugowanie bezprzewodowe jest włączone.";
                }
                String msg = err;
                runOnUiThread(() -> {
                    if (msg != null) state.setText(msg);
                    d.done(null);
                });
            }))), gap(12));
            c.addView(button("Sparuj od nowa", false, v -> pair()), gap(4));
            return;
        }
        c.addView(text("Widzi każdą apkę i sam ją zamyka. Na chwilę potrzebne jest Wi-Fi: wystarczy hotspot z innego telefonu, potem wracasz na LTE. Po restarcie telefonu trzeba to włączyć ponownie, ale już bez kodu.\n\n"
                + "1. Ustawienia → Informacje o urządzeniu → Wersja: stuknij 7 razy w numer kompilacji.\n"
                + "2. Wróć tu i naciśnij Połącz. Otworzą się Opcje programisty.\n"
                + "3. Włącz i otwórz Debugowanie bezprzewodowe, potem „Sparuj urządzenie za pomocą kodu”.\n"
                + "4. Rozwiń powiadomienie Chłodnika i wpisz tam 6 cyfr.", 15, DIM, false), gap(4));
        c.addView(button("Połącz", true, v -> pair()), gap(12));
    }

    private void pair() {
        if (!Link.onWifi(this)) {
            android.widget.Toast.makeText(this, "Najpierw połącz się z Wi-Fi albo z hotspotem innego telefonu", android.widget.Toast.LENGTH_LONG).show();
            open(new Intent(Settings.Panel.ACTION_WIFI));
            return;
        }
        PairService.start(this);
        android.os.Bundle b = new android.os.Bundle();
        b.putString(":settings:fragment_args_key", "toggle_adb_wireless");
        open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless").putExtra(":settings:show_fragment_args", b));
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            state.setText("Nie udało się otworzyć tego ekranu");
        }
    }

    // --- drobne klocki widoku ---
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    private LinearLayout card(int border) {
        LinearLayout l = column();
        l.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(18));
        if (border != 0) g.setStroke(dp(2), border);
        l.setBackground(g);
        body.addView(l, gap(14));
        return l;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private Button button(String s, boolean main, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setMinHeight(dp(52));
        b.setGravity(Gravity.CENTER);
        b.setTextColor(main ? 0xFF2A0B15 : TEXT);
        b.setStateListAnimator(null);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(main ? PINK : 0xFF3A2D42);
        b.setBackground(g);
        b.setOnClickListener(l);
        return b;
    }

    private interface OnSet { void set(boolean on); }

    private Switch toggle(String s, String key, boolean def, OnSet l) {
        Switch w = new Switch(this);
        w.setText(s);
        w.setTextSize(17);
        w.setTextColor(TEXT);
        w.setMinHeight(dp(48));
        w.setChecked(Engine.prefs(this).getBoolean(key, def));
        w.setOnCheckedChangeListener((v, on) -> {
            Engine.prefs(this).edit().putBoolean(key, on).apply();
            l.set(on);
        });
        return w;
    }
}
