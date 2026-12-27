package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Lab;

/** Próba bez Wi-Fi: mierzy waty przy ciemnym i jasnym ekranie oraz bez sieci, a potem porównuje. */
public class TestActivity extends Activity {
    // czas kroku, ile sekund na początku pominąć
    private static final int[][] STEPS = {{60, 20}, {40, 12}, {50, 20}, {75, 35}, {60, 30}};
    private static final String[] NAMES = {"Ciemny ekran", "Jasny ekran", "Znów ciemny", "Bez sieci", "Sieć wraca"};
    private final List<List<Double>> data = new ArrayList<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private TextView title, info;
    private Button act, skip;
    private int step = -1, sec, speed = 1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        speed = Math.max(1, getIntent().getIntExtra("speed", 1));
        for (int i = 0; i < 5; i++) data.add(new ArrayList<>());
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int p = Math.round(28 * getResources().getDisplayMetrics().density);
        root.setPadding(p, p, p, p);
        title = new TextView(this);
        title.setTextSize(26);
        info = new TextView(this);
        info.setTextSize(17);
        info.setPadding(0, p / 2, 0, p);
        act = new Button(this);
        skip = new Button(this);
        for (Button x : new Button[]{act, skip}) { x.setAllCaps(false); x.setTextSize(16); }
        skip.setText("Pomiń ten krok");
        for (View v : new View[]{title, info, act, skip}) root.addView(v, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        look(false);
        if (Engine.env(this).charging) {
            title.setText("Odłącz ładowarkę");
            info.setText("Podczas ładowania nie da się zmierzyć poboru prądu. Odłącz kabel i zacznij jeszcze raz.");
            act.setText("Wróć");
            act.setOnClickListener(v -> finish());
            skip.setVisibility(View.GONE);
            return;
        }
        title.setText("Test około 5 minut");
        info.setText("Ekran będzie się ściemniał i rozjaśniał. Połóż telefon, nie dotykaj go i nie zamykaj wcześniej apek, bo ukryjesz winnego. Raz poproszę o włączenie trybu samolotowego.");
        act.setText("Zacznij");
        act.setOnClickListener(v -> next());
        skip.setVisibility(View.GONE);
    }

    private void look(boolean bright) {
        WindowManager.LayoutParams l = getWindow().getAttributes();
        l.screenBrightness = step < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : bright ? 1f : 0.1f;
        getWindow().setAttributes(l);
        root.setBackgroundColor(bright ? Color.WHITE : Color.BLACK);
        title.setTextColor(bright ? Color.BLACK : 0xFFF7EEF2);
        info.setTextColor(bright ? Color.DKGRAY : 0xFFB9A8B4);
    }

    private boolean airplane() { return Settings.Global.getInt(getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) == 1; }

    private void next() {
        step++;
        sec = 0;
        act.setVisibility(View.GONE);
        skip.setVisibility(View.GONE);
        if (step == 5 || (step == 4 && data.get(3).isEmpty())) { end(); return; }
        look(step == 1);
        if (step == 3 && !airplane()) ask(true); else if (step == 4 && airplane()) ask(false); else count();
    }

    private void ask(boolean on) {
        title.setText(on ? "Włącz tryb samolotowy" : "Wyłącz tryb samolotowy");
        info.setText(on ? "Wróć tu po włączeniu, test ruszy sam. Przez około minutę nie będzie można się do Ciebie dodzwonić." : "Wróć tu po wyłączeniu, test ruszy sam.");
        act.setText("Otwórz ustawienia");
        act.setVisibility(View.VISIBLE);
        act.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)); } catch (RuntimeException e) { info.setText("Wysuń panel z góry ekranu i zmień tryb samolotowy."); }
        });
        skip.setVisibility(View.VISIBLE);
        skip.setOnClickListener(v -> { h.removeCallbacksAndMessages(null); if (on) end(); else next(); });
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (airplane() == on) { act.setVisibility(View.GONE); skip.setVisibility(View.GONE); count(); }
                else h.postDelayed(this, 700);
            }
        }, 700);
    }

    private void count() {
        title.setText((step + 1) + "/5  " + NAMES[step]);
        h.postDelayed(new Runnable() {
            @Override public void run() {
                sec += speed;
                Diagnoser.Env e = Engine.env(TestActivity.this);
                if (e.charging) { stop("Podłączono ładowarkę, więc przerwałem test."); return; }
                if (e.temp >= 45) { stop("Bateria ma ponad 45°, więc przerwałem test. Najpierw schłodź telefon."); return; }
                if (sec > STEPS[step][1]) data.get(step).add(e.watts);
                info.setText("Jeszcze " + Math.max(0, STEPS[step][0] - sec) + " s. Nie dotykaj telefonu.");
                if (sec >= STEPS[step][0]) next(); else h.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void stop(String why) {
        step = -1;
        look(false);
        title.setText("Test przerwany");
        info.setText(why);
        back();
    }

    private void end() {
        step = -1;
        look(false);
        List<String> r = Lab.judge(data.get(0), data.get(1), data.get(2), data.get(3), data.get(4));
        Engine.prefs(this).edit().putString("test", new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date()) + "\n" + String.join("\n", r)).apply();
        title.setText("Wynik testu");
        StringBuilder s = new StringBuilder();
        for (String x : r) s.append(x.startsWith("!") ? "! " : "✓ ").append(x.substring(1)).append("\n\n");
        if (airplane()) s.append("Pamiętaj, żeby wyłączyć tryb samolotowy.");
        info.setText(s.toString().trim());
        back();
    }

    private void back() {
        h.removeCallbacksAndMessages(null);
        act.setText("Wróć");
        act.setVisibility(View.VISIBLE);
        act.setOnClickListener(v -> finish());
        skip.setVisibility(View.GONE);
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
