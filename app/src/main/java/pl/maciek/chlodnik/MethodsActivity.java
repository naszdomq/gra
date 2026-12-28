package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Lab;

/**
 * Ukryte metody i strojenie. Strojenie uruchamia stałą pracę podobną do przeglądania i na zmianę włącza oraz wyłącza
 * każdą metodę. Zostają tylko te, które naprawdę obniżają pobór prądu na tym telefonie.
 */
public class MethodsActivity extends Activity {
    private static final int ROUND = 26, SKIP = 10; // sekundy: cała runda i początek, którego nie liczymy
    private static final String[] TESTED = {"ukryty", "dane", "goraczka", "cisza"};

    private final Handler h = new Handler(Looper.getMainLooper());
    private Ui k;
    private ScrollView scroll;
    private LinearLayout root;
    private boolean busy;
    private String note = "";

    // strojenie
    static volatile boolean measuring;
    private static volatile boolean compiling;
    private boolean tuning;
    private volatile boolean load;
    private int speed = 1, phase, sec;
    private final List<String> order = new ArrayList<>();
    private final List<List<Double>> data = new ArrayList<>();
    private final Map<String, Boolean> refused = new HashMap<>();
    private TextView head, info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        speed = Math.max(1, getIntent().getIntExtra("speed", 1));
        root = k.column();
        root.setPadding(k.dp(20), k.dp(28), k.dp(20), k.dp(40));
        scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        list();
    }

    private LinearLayout card(int border) {
        LinearLayout l = k.card(border);
        root.addView(l, k.gap(14));
        return l;
    }

    private void list() {
        root.removeAllViews();
        root.addView(k.text("Ukryte metody", 28, Ui.TEXT, true));
        root.addView(k.text("Przełączniki Androida, których nie ma w ustawieniach. Każdą da się cofnąć.", 15, Ui.DIM, false), k.gap(6));
        if (!note.isEmpty()) card(Ui.COLD).addView(k.text(note, 16, Ui.TEXT, false));
        if (!Link.ready) {
            LinearLayout c = card(Ui.WARM);
            c.addView(k.text("Najpierw pełny dostęp", 19, Ui.TEXT, true));
            c.addView(k.text("Zwykła apka nie może ruszać tych ustawień. Włącz pełny dostęp w zakładce Więcej. Wystarczy na chwilę hotspot z innego telefonu.", 15, Ui.DIM, false), k.gap(4));
        } else {
            LinearLayout c = card(Ui.PINK);
            c.addView(k.text("Dostrój do tego telefonu", 22, Ui.TEXT, true));
            c.addView(k.text("Przez około 9 minut mierzę w watach, które metody naprawdę u Ciebie działają. Odłącz ładowarkę, połóż telefon i nie dotykaj go.", 15, Ui.DIM, false), k.gap(4));
            c.addView(k.button(busy ? "Pracuję…" : "Dostrój", true, v -> begin()), k.gap(12));
        }
        for (Tweaks.Tweak t : Tweaks.ALL) {
            LinearLayout c = card(0);
            if (t.keep && Link.ready) {
                Switch w = k.toggle(t.name, "keep_" + t.id, false, on -> flip(t, on));
                w.setEnabled(!busy);
                c.addView(w);
            } else c.addView(k.text(t.name, 17, Ui.TEXT, true));
            c.addView(k.text(t.what, 14, Ui.DIM, false), k.gap(2));
            String[] r = Tweaks.result(this, t.id);
            if (r != null) c.addView(k.text(r[0].equals("0") && t.id.equals("cisza") ? "W próbie bez pewnej różnicy. W grze i tak ją włączam, bo apki w tle odzywają się zrywami." : words(r), 15, r[0].equals("1") ? Ui.COLD : r[0].equals("-1") ? Ui.WARM : Ui.DIM, true), k.gap(8));
            if (!t.keep) c.addView(k.text(t.id.equals("cisza") ? "Włącza się sama w trybie gry." : "Włącza się sama przy „Schłodź teraz”.", 13, Ui.DIM, false), k.gap(4));
        }
        if (Link.ready) {
            LinearLayout c = card(0);
            c.addView(k.text("Przygotuj ulubione apki", 17, Ui.TEXT, true));
            c.addView(k.text("Tłumaczy kod 8 najczęściej używanych apek z góry, żeby procesor nie robił tego podczas używania. Trwa kilka minut i samo lekko grzeje, więc zrób to na chłodnym telefonie.", 14, Ui.DIM, false), k.gap(2));
            c.addView(k.button("Przygotuj", false, v -> compile()), k.gap(12));
        }
        root.addView(k.button("Wróć", false, v -> finish()), k.gap(14));
    }

    static String words(String[] r) {
        double w = Double.parseDouble(r[1]);
        String s = String.format(new Locale("pl"), "%.2f W", Math.abs(w));
        switch (r[0]) {
            case "1": return "Działa: mniej o " + s + " (" + r[2] + "%)";
            case "-1": return "Szkodzi: więcej o " + s + ", nie używam";
            case "0": return "Bez pewnej różnicy, nie używam";
            case "-3": return "Ten telefon jej nie przyjmuje";
            default: return "Telefon nie podał poboru prądu";
        }
    }

    private void flip(Tweaks.Tweak t, boolean on) {
        busy = true;
        Context a = getApplicationContext();
        Link.WORK.execute(() -> {
            boolean ok = on ? Tweaks.on(a, t.id) : Tweaks.off(a, t.id);
            if (!ok) Engine.prefs(a).edit().putBoolean("keep_" + t.id, false).commit();
            h.post(() -> {
                busy = false;
                note = ok ? t.name + (on ? ": włączone na stałe." : ": wyłączone.") : t.name + ": telefon tego nie przyjął.";
                if (!isDestroyed()) list();
            });
        });
    }

    private void compile() {
        if (busy) return;
        if (compiling) { note = "Przygotowanie apek jeszcze trwa."; list(); return; }
        busy = compiling = true;
        note = "Przygotowuję apki, to potrwa kilka minut…";
        list();
        Context a = getApplicationContext();
        Link.POOL.execute(() -> {
            int ok = 0;
            List<String> l = Tweaks.favourites(a);
            for (String x : l) {
                if (Engine.temp(a) >= 39) break;
                try { if (Link.call(a, 180_000, "compile", x).contains("Success")) ok++; } catch (Exception ignored) { }
            }
            compiling = false;
            int n = ok;
            h.post(() -> {
                busy = false;
                note = l.isEmpty() ? "Najpierw daj dostęp do użycia w zakładce Więcej." : "Przygotowane apki: " + n + " z " + l.size() + ".";
                if (!isDestroyed()) list();
            });
        });
    }

    // --- strojenie ---

    private void begin() {
        if (busy) return;
        Diagnoser.Env e = Engine.env(this);
        if (compiling) { note = "Poczekaj, aż skończę przygotowywać apki."; list(); return; }
        if (e.charging) { note = "Odłącz ładowarkę, inaczej nie zmierzę poboru prądu."; list(); return; }
        if (e.temp >= 40) { note = "Telefon jest za ciepły na pomiar. Spróbuj, gdy ostygnie."; list(); return; }
        if (Cool.active(this) || RecordService.running) { note = "Najpierw zakończ chłodzenie albo nagranie."; list(); return; }
        if (e.saver) { note = "Wyłącz oszczędzanie baterii, bo zafałszuje pomiar."; list(); return; }
        busy = tuning = measuring = true;
        note = "";
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams l = getWindow().getAttributes();
        l.screenBrightness = 0.35f;
        getWindow().setAttributes(l);
        order.clear();
        data.clear();
        refused.clear();
        // Dwa przejścia, drugie od końca. Metoda jest zawsze między dwoma pomiarami bez niej.
        for (String t : TESTED) { order.add(""); order.add(t); }
        for (int i = TESTED.length - 1; i >= 0; i--) { order.add(""); order.add(TESTED[i]); }
        order.add("");
        phase = -1;
        root.removeAllViews();
        head = k.text("Przygotowuję pomiar…", 26, Ui.TEXT, true);
        info = k.text("", 17, Ui.DIM, false);
        root.addView(head);
        root.addView(info, k.gap(8));
        root.addView(new Work(this), new LinearLayout.LayoutParams(-1, k.dp(360)));
        root.addView(k.button("Przerwij", false, v -> stop("Strojenie przerwane.")), k.gap(12));
        scroll.scrollTo(0, 0);
        load = true;
        Thread t = new Thread(this::burn, "praca");
        t.setDaemon(true);
        t.start();
        Context a = getApplicationContext();
        Link.WORK.execute(() -> {
            // Punkt zerowy bez metod włączonych na stałe.
            boolean clean = true;
            for (Tweaks.Tweak x : Tweaks.ALL) clean &= Tweaks.off(a, x.id);
            boolean ok = clean;
            h.post(() -> { if (ok) next(); else stop("Nie mogę wyłączyć poprzednich metod, więc nie zaczynam pomiaru. Uruchom telefon ponownie."); });
        });
    }

    /** Zawsze ta sama ilość pracy na sekundę, więc mniej watów oznacza prawdziwą oszczędność. */
    private void burn() {
        double x = 1;
        while (load) {
            long t0 = SystemClock.uptimeMillis();
            for (int i = 0; i < 1_500_000; i++) x = x * 1.0000001 + 0.5 / x;
            SystemClock.sleep(Math.max(5, 60 - (SystemClock.uptimeMillis() - t0)));
        }
        if (x == 0) info.setText("");
    }

    private void next() {
        if (!tuning) return;
        phase++;
        if (phase == order.size()) { finishTuning(); return; }
        sec = 0;
        data.add(new ArrayList<>());
        String id = order.get(phase), before = phase == 0 ? "" : order.get(phase - 1);
        Tweaks.Tweak t = id.isEmpty() ? null : Tweaks.get(id);
        head.setText((phase + 1) + "/" + order.size() + "  " + (t == null ? "Bez metod" : t.name));
        Context a = getApplicationContext();
        Link.WORK.execute(() -> {
            if (!before.isEmpty()) Tweaks.off(a, before);
            boolean ok = id.isEmpty() || Tweaks.on(a, id);
            h.post(() -> {
                if (!ok) refused.put(id, true);
                if (tuning) h.postDelayed(tick, 1000);
            });
        });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!tuning) return;
            sec += speed;
            Diagnoser.Env e = Engine.env(MethodsActivity.this);
            if (e.charging) { stop("Podłączono ładowarkę, więc przerwałem pomiar."); return; }
            if (e.temp >= 43) { stop("Telefon ma 43°, więc przerwałem pomiar."); return; }
            if (sec > SKIP) data.get(phase).add(e.watts);
            int left = (order.size() - phase) * ROUND - sec;
            info.setText("Zostało około " + Math.max(1, Math.round(left / 60f)) + " min. " + (Double.isNaN(e.watts) ? "" : String.format(new Locale("pl"), "Teraz %.1f W.", e.watts)));
            if (sec >= ROUND) next(); else h.postDelayed(this, 1000);
        }
    };

    private void finishTuning() {
        int good = 0;
        double sum = 0;
        for (String id : TESTED) {
            List<List<Double>> b = new ArrayList<>(), on = new ArrayList<>(), a = new ArrayList<>();
            for (int i = 1; i < order.size() - 1; i++) if (order.get(i).equals(id)) {
                b.add(data.get(i - 1));
                on.add(data.get(i));
                a.add(data.get(i + 1));
            }
            Lab.Gain g = Lab.gain(b, on, a);
            if (refused.containsKey(id)) g.verdict = -3;
            Tweaks.save(this, id, g);
            // Skoro tu nie pomaga, nie może zostać włączona na stałe.
            if (g.verdict != 1 && g.verdict != -2) Engine.prefs(this).edit().putBoolean("keep_" + id, false).commit();
            if (g.verdict == 1) { good++; sum = Math.max(sum, g.watts); }
        }
        stop(good == 0 ? "Gotowe. Żadna metoda nie dała tu pewnej różnicy, więc żadnej nie zostawiam. Przy zwykłej pracy telefon nie ma czego uciąć, a przyczyny szukaj w zakładce Winowajcy."
                : "Gotowe. Skuteczne metody: " + good + ". Najlepsza obniża pobór o " + String.format(new Locale("pl"), "%.2f W", sum) + ". Możesz ją zostawić na stałe.");
        Engine.log(this, "Strojenie: skuteczne metody " + good + " z " + TESTED.length);
    }

    private void stop(String why) {
        tuning = load = false;
        h.removeCallbacks(tick);
        note = why;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams l = getWindow().getAttributes();
        l.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(l);
        head = null;
        Context a = getApplicationContext();
        Link.WORK.execute(() -> {
            Tweaks.release(a);
            Tweaks.reapply(a);
            measuring = false;
            h.post(() -> { busy = false; if (!isDestroyed()) { list(); scroll.scrollTo(0, 0); } });
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (tuning) stop("Strojenie przerwane, bo apka zniknęła z ekranu.");
    }

    /** Przewijany tekst rysowany co klatkę, jak w przeglądarce. */
    private static final class Work extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        Work(Context c) { super(c); d = c.getResources().getDisplayMetrics().density; }
        @Override protected void onDraw(Canvas c) {
            float y = -(SystemClock.uptimeMillis() / 8f % (56 * d));
            for (int i = 0; y < getHeight(); i++, y += 56 * d) {
                p.setColor(Ui.CARD);
                c.drawRoundRect(0, y, getWidth(), y + 48 * d, 12 * d, 12 * d, p);
                p.setColor(Ui.DIM);
                p.setTextSize(14 * d);
                c.drawText("Mierzę, czy metoda naprawdę działa", 16 * d, y + 29 * d, p);
            }
            postInvalidateOnAnimation();
        }
    }
}
