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
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final int CARD = 0xFF2A2030, TEXT = 0xFFF7EEF2, DIM = 0xFFB9A8B4,
            PINK = 0xFFF26B8A, COLD = 0xFF8FD3C1, WARMC = 0xFFF5B35C, HOTC = 0xFFFF6B4A;
    private static final String SHIZUKU = "moe.shizuku.privileged.api";

    private TextView temp, state;
    private Button check;
    private LinearLayout body;
    private boolean busy;

    private final Shizuku.OnRequestPermissionResultListener perm = (code, res) -> runOnUiThread(this::render);
    private final Shizuku.OnBinderReceivedListener up = () -> runOnUiThread(this::render);
    private final Shizuku.OnBinderDeadListener down = () -> runOnUiThread(this::render);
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
        ScrollView s = new ScrollView(this);
        s.addView(root);
        setContentView(s);
        Shizuku.addRequestPermissionResultListener(perm);
        Shizuku.addBinderReceivedListenerSticky(up);
        Shizuku.addBinderDeadListener(down);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (Engine.prefs(this).getBoolean("watch", false)) WatchService.start(this);
        render();
    }

    @Override
    protected void onStop() {
        unregisterReceiver(battery);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(perm);
        Shizuku.removeBinderReceivedListener(up);
        Shizuku.removeBinderDeadListener(down);
        super.onDestroy();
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
        check.setText("Mierzę…");
        j.run(r -> {
            busy = false;
            if (isDestroyed()) return;
            check.setEnabled(true);
            check.setText("Sprawdź ponownie");
            render();
        });
    }

    private void render() {
        body.removeAllViews();
        boolean ready = Shell.ready();
        if (!ready) setup();
        Engine.Report r = Engine.last;
        if (r != null) {
            if (!r.note.isEmpty()) card(COLD).addView(text(r.note, 16, TEXT, false));
            if (r.causes.isEmpty()) {
                LinearLayout c = card(0);
                c.addView(text(r.env.measured ? "Nic teraz nie grzeje telefonu" : "Nie widzę przyczyny", 19, TEXT, true));
                if (r.env.measured) c.addView(text("Sprawdź w chwili, gdy telefon jest ciepły, albo włącz strażnika.", 15, DIM, false));
            }
            for (int i = 0; i < Math.min(4, r.causes.size()); i++) cause(r.causes.get(i), i == 0, ready);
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
        c.addView(text("Nie rusza telefonu, SMS-ów, budzika, muzyki ani apki, której używasz.", 14, DIM, false));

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

    private void cause(Diagnoser.Cause x, boolean first, boolean ready) {
        LinearLayout c = card(first ? PINK : 0);
        if (first) c.addView(text("Najbardziej prawdopodobna przyczyna", 13, PINK, true));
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
            default:
        }
    }

    private void setup() {
        LinearLayout c = card(WARMC);
        c.addView(text("Włącz pełny dostęp", 19, TEXT, true));
        boolean installed = getPackageManager().getLaunchIntentForPackage(SHIZUKU) != null;
        boolean running;
        try {
            running = Shizuku.pingBinder();
        } catch (Throwable t) {
            running = false;
        }
        if (!installed) {
            c.addView(text("Android nie pozwala zwykłej apce sprawdzać ani zamykać innych. Potrzebna jest darmowa apka Shizuku.", 15, DIM, false), gap(4));
            c.addView(button("Zainstaluj Shizuku", true, v -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + SHIZUKU)))), gap(12));
        } else if (!running) {
            c.addView(text("1. Ustawienia → Informacje o urządzeniu → Wersja: stuknij 7 razy w numer kompilacji.\n"
                    + "2. W Opcjach programisty włącz Debugowanie USB i Debugowanie bezprzewodowe (potrzebne Wi-Fi).\n"
                    + "3. W Shizuku wybierz Parowanie, potem w Debugowaniu bezprzewodowym „Paruj za pomocą kodu” i wpisz kod w powiadomieniu Shizuku.\n"
                    + "4. W Shizuku naciśnij Uruchom.\n\n"
                    + "Po restarcie telefonu powtórz tylko krok 4. Jeśli Shizuku zgłasza ograniczone uprawnienia, wyłącz w Opcjach programisty monitorowanie uprawnień.", 15, DIM, false), gap(4));
            c.addView(button("Otwórz Shizuku", true, v -> open(getPackageManager().getLaunchIntentForPackage(SHIZUKU))), gap(12));
            c.addView(button("Opcje programisty", false, v -> open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))), gap(4));
        } else {
            c.addView(text("Shizuku działa. Zostało jedno potwierdzenie.", 15, DIM, false), gap(4));
            c.addView(button("Zezwól", true, v -> {
                if (Shizuku.isPreV11() || Shizuku.shouldShowRequestPermissionRationale())
                    open(getPackageManager().getLaunchIntentForPackage(SHIZUKU));
                else Shizuku.requestPermission(7);
            }), gap(12));
        }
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
