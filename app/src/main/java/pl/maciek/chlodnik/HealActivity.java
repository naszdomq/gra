package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * Leczenie: rusza samo po otwarciu, pokazuje bieżący krok, a potem to, co naprawdę się zmieniło. Z dodatkiem „undo” cofa wszystko.
 * Cała praca siedzi w Patch, więc ekran można zamknąć, obrócić i otworzyć ponownie.
 */
public class HealActivity extends Activity {
    private static final int POLL = 300, GRACE = 2000, SLOW = 60_000, FOLD = 6;
    /** Czas wyniku sprzed ostatniego leczenia, dopóki nowy nie został pokazany. */
    private static final String WAIT = "czeka_wynik";
    private static final int WORK = 1, RESULT = 2, BROKEN = 3, UNDOING = 4, UNDONE = 5;

    // Cofanie też przeżywa zamknięcie ekranu. Pola statyczne nie trzymają aktywności.
    private static boolean undoing;
    private static long undone = -1;
    /** Czy zasady i ręczne ograniczenia też wróciły; o reszcie mówi Patch.last. */
    private static volatile boolean clean = true;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::poll;
    private Ui k;
    private LinearLayout root;
    private ScrollView scroll;
    private TextView step, percent, slow;
    private ProgressBar bar;
    private AlertDialog dialog;
    private int shown;
    private long before = -1, idle, moved;
    private String lastStage = "";
    private int lastPercent = -1;
    private boolean doneOpen, leftOpen, asking;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        root = k.column();
        root.setPadding(k.dp(24), k.dp(28), k.dp(24), k.dp(32));
        scroll = k.page(root);
        setContentView(scroll);
        if (b == null ? getIntent().getBooleanExtra("undo", false) && !undoing && !Patch.running() : b.getBoolean("asking")) {
            undone = -1;
            askUndo();
        } else if (b == null) {
            if (getIntent().getBooleanExtra("show", false)) before = Engine.prefs(this).getLong(WAIT, -1); // tylko postęp albo gotowy wynik
            else if (!getIntent().getBooleanExtra("undo", false)) start(); // przy trwającym cofaniu tylko pokazuję postęp
        } else {
            before = b.getLong("before", -1);
            doneOpen = b.getBoolean("done");
            leftOpen = b.getBoolean("left");
            if (undone < 0) undone = b.getLong("undone", -1);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putLong("before", before);
        b.putBoolean("done", doneOpen);
        b.putBoolean("left", leftOpen);
        b.putLong("undone", undone);
        b.putBoolean("asking", asking);
    }

    @Override
    protected void onStart() {
        super.onStart();
        h.removeCallbacks(tick);
        poll();
    }

    @Override
    protected void onStop() {
        h.removeCallbacks(tick);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }

    /** Najpierw zapamiętuje poprzedni wynik, żeby nie pokazać go jako nowego. */
    private void start() {
        if (undoing) return;
        Patch.Result old = Patch.last(this);
        before = old == null ? -1 : old.time;
        undone = -1;
        idle = 0;
        shown = 0;
        doneOpen = leftOpen = false;
        Engine.prefs(this).edit().putLong(WAIT, before).apply();
        if (!Patch.running()) Patch.run(getApplicationContext());
    }

    /** Leczenie się skończyło, a nikt jeszcze nie widział wyniku. */
    static boolean waiting(Context c) {
        if (Patch.running() || !Engine.prefs(c).contains(WAIT)) return false;
        Patch.Result r = Patch.last(c);
        return r != null && r.time != Engine.prefs(c).getLong(WAIT, -1);
    }

    private void poll() {
        h.removeCallbacks(tick);
        if (asking) return;
        if (undoing) {
            if (shown != UNDOING) undoingView();
        } else if (Patch.running()) {
            idle = 0;
            if (shown != WORK) workView();
            progress();
        } else {
            Patch.Result r = Patch.last(this);
            boolean fresh = r != null && r.time != before;
            // Patch kasuje wynik tylko wtedy, gdy cofnął wszystko.
            if (undone >= 0 && (r == null || r.time == undone)) {
                if (shown != UNDONE) undoneView(r == null && clean);
                return;
            }
            if (fresh) {
                if (shown != RESULT) resultView(r);
                return;
            }
            // Praca mogła jeszcze nie ruszyć albo właśnie zapisuje wynik, więc chwilę czekam.
            long now = SystemClock.elapsedRealtime();
            if (idle == 0) idle = now;
            if (now - idle >= GRACE) {
                if (shown != BROKEN) brokenView();
                return;
            }
            if (shown != WORK) workView();
        }
        h.postDelayed(tick, POLL);
    }

    // ---- praca ----

    private void clear(int state, String title) {
        shown = state;
        root.removeAllViews();
        scroll.scrollTo(0, 0);
        int keep = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        if (state == WORK || state == UNDOING) getWindow().addFlags(keep); else getWindow().clearFlags(keep);
        setTitle(title);
        TextView t = k.text(title, 30, Ui.TEXT, true);
        t.setAccessibilityHeading(true);
        root.addView(t);
    }

    private void workView() {
        clear(WORK, "Leczę telefon");
        lastStage = "";
        lastPercent = -1;
        moved = SystemClock.elapsedRealtime();
        LinearLayout c = k.column();
        root.addView(c, k.gap(28));
        step = k.text("Zaczynam", 20, Ui.TEXT, true);
        step.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        c.addView(step);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(false);
        bar.setMax(100);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.PINK));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.DIM));
        c.addView(bar, k.gap(16));
        percent = k.text("0%", 17, Ui.DIM, false);
        c.addView(percent, k.gap(4));
        slow = k.text("Ten krok trwa dłużej niż zwykle. Nadal pracuję.", 17, Ui.WARM, false);
        slow.setVisibility(View.GONE);
        c.addView(slow, k.gap(8));
        root.addView(k.text("Nic nie musisz klikać. Możesz wyjść i wrócić po wynik.", 17, Ui.DIM, false), k.gap(28));
    }

    private void progress() {
        String s = Patch.stage();
        int p = Math.max(0, Math.min(100, Patch.percent()));
        long now = SystemClock.elapsedRealtime();
        if (s != null && !s.isEmpty() && !s.equals(lastStage)) {
            lastStage = s;
            step.setText(s);
            moved = now;
        }
        if (p != lastPercent) {
            lastPercent = p;
            bar.setProgress(p);
            percent.setText(p + "%");
            moved = now;
        }
        int v = now - moved >= SLOW ? View.VISIBLE : View.GONE;
        if (slow.getVisibility() != v) slow.setVisibility(v);
    }

    // ---- wynik ----

    private void resultView(Patch.Result r) {
        boolean failed = r.error != null && !r.error.isEmpty();
        int done = size(r.done), left = size(r.left);
        Engine.prefs(this).edit().remove(WAIT).apply();
        clear(RESULT, failed ? "Nie dokończyłem" : "Gotowe");

        root.addView(k.text(failed ? r.error : r.headline != null && !r.headline.isEmpty() ? r.headline : headline(r, done, left), 20, failed ? Ui.WARM : done > 0 ? Ui.COLD : Ui.TEXT, true), k.gap(8));
        if (failed) {
            root.addView(k.text(done > 0 ? "Zmiany z listy poniżej już działają." : "Żadnej apki teraz nie ograniczyłem.", 17, Ui.DIM, false), k.gap(6));
            if (Link.ready) root.addView(k.button("Spróbuj jeszcze raz", true, v -> again()), k.gap(16));
            else root.addView(k.button("Włącz pełny dostęp", true, v -> HomeActivity.connect(this, true)), k.gap(16)); // ponawianie bez dostępu nic nie da
        }
        // Pełna lista metod jest w raporcie i w Ustawieniach, tu wystarczy, że działają.
        for (String x : r.info) root.addView(k.text(x.startsWith("Działa teraz: ") ? "Reszta działa sama w tle. Listę znajdziesz w Ustawieniach." : x, 17, Ui.DIM, false), k.gap(8));
        // Gdy niczego nie ograniczyłem, porównanie udawałoby mój wynik.
        if (r.limited > 0 && known(r.cpuBefore) && known(r.cpuAfter)) cpu(r);
        if (done > 0 && r.wattsSure && known(r.wattsBefore) && known(r.wattsAfter)) watts(r);
        if (done > 0) section("Co zmieniłem", r.done, true);
        if (left > 0) section("Czego nie mogę zmienić sam", r.left, false);
        if (!failed) root.addView(k.button("Zamknij", true, v -> finish()), k.gap(28));
    }

    static String headline(Patch.Result r, int done, int left) {
        if (done == 0) return left == 0 ? "Nie znalazłem nic do naprawy" : "Nic nie zmieniłem, ale wiem, co możesz zrobić";
        if (known(r.cpuBefore) && known(r.cpuAfter) && lower(r.cpuBefore, r.cpuAfter)) return "Telefon ma teraz mniej pracy w tle";
        return "Zmieniłem " + done + (done == 1 ? " rzecz" : " rzeczy");
    }

    /** Różnica większa niż zwykłe wahania pojedynczego pomiaru. */
    private static boolean lower(double from, double to) { return from - to >= 5 && to <= from * 0.8; }

    private void cpu(Patch.Result r) {
        LinearLayout c = part("Praca procesora w tle");
        boolean less = lower(r.cpuBefore, r.cpuAfter), more = lower(r.cpuAfter, r.cpuBefore);
        pair(c, Math.round(r.cpuBefore) + "%", Math.round(r.cpuAfter) + "%", less);
        c.addView(k.text((less ? "" : more ? "Teraz jest wyższa. Tuż po zmianach telefon może jeszcze kończyć stare zadania. " : "Nie widać wyraźnej różnicy. ")
                + "100% to jeden rdzeń zajęty bez przerwy.", 16, Ui.DIM, false), k.gap(6));
    }

    private void watts(Patch.Result r) {
        LinearLayout c = part("Pobór prądu");
        pair(c, w(r.wattsBefore), w(r.wattsAfter), r.wattsAfter < r.wattsBefore);
        if (r.wattsAfter >= r.wattsBefore) c.addView(k.text("Pobór na razie nie spadł.", 16, Ui.DIM, false), k.gap(6));
    }

    private void pair(LinearLayout c, String from, String to, boolean better) {
        LinearLayout row = new LinearLayout(this);
        row.setContentDescription("Przed: " + from + ", po: " + to);
        row.setFocusable(true);
        String[] name = {"Przed", "Po"}, value = {from, to};
        for (int i = 0; i < 2; i++) {
            LinearLayout col = k.column();
            col.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            col.addView(k.text(name[i], 16, Ui.DIM, false));
            col.addView(k.text(value[i], 32, i == 1 && better ? Ui.COLD : Ui.TEXT, true));
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
        c.addView(row, k.gap(8));
    }

    private void section(String title, List<String[]> items, boolean done) {
        LinearLayout c = part(title);
        LinearLayout list = k.column();
        c.addView(list);
        fill(list, items, done);
    }

    private void fill(LinearLayout list, List<String[]> items, boolean done) {
        list.removeAllViews();
        boolean open = done ? doneOpen : leftOpen;
        int all = items.size(), n = open || all <= FOLD ? all : FOLD;
        for (int i = 0; i < n; i++) {
            String[] x = items.get(i);
            if (x == null || x.length == 0) continue;
            LinearLayout line = k.column();
            line.addView(k.text(x[0], 18, Ui.TEXT, true));
            if (x.length > 1 && x[1] != null && !x[1].isEmpty()) line.addView(k.text(x[1], 16, Ui.DIM, false), k.gap(2));
            list.addView(line, k.gap(14));
        }
        if (all > FOLD) list.addView(k.expander(open ? "Zwiń listę" : "Pokaż pozostałe (" + (all - FOLD) + ")", open, v -> {
            if (done) doneOpen = !doneOpen; else leftOpen = !leftOpen;
            fill(list, items, done);
        }), k.gap(8));
    }

    private void brokenView() {
        clear(BROKEN, "Nie dokończyłem");
        root.addView(k.text("Coś przerwało pracę. Spróbuj jeszcze raz.", 18, Ui.DIM, false), k.gap(8));
        root.addView(k.button("Spróbuj jeszcze raz", true, v -> again()), k.gap(20));
    }

    private void again() {
        start();
        poll();
    }

    // ---- cofanie ----

    private void askUndo() {
        asking = true;
        Patch.Result old = Patch.last(this);
        long time = old == null ? 0 : old.time;
        dialog = new AlertDialog.Builder(this).setTitle("Cofnąć wszystkie zmiany?")
                .setMessage("Telefon wróci do ustawień sprzed leczenia. Uspokojone apki znów będą mogły grzać w tle.")
                .setPositiveButton("Cofnij", (d, i) -> undo(time))
                .setNegativeButton("Zostaw", (d, i) -> finish())
                .setOnCancelListener(d -> finish()).show();
    }

    private void undo(long time) {
        asking = false;
        if (undoing || Patch.running()) {
            poll();
            return;
        }
        undoing = true;
        Context a = getApplicationContext();
        Runnable end = finished(time);
        // Zasady najpierw, bo cofnięcie łatki zabiera na końcu zgody Chłodnika.
        Link.WORK.execute(() -> {
            boolean ok = false;
            try {
                ok = Prevent.undoAll(a) & Engine.unrestrict(a);
            } catch (RuntimeException e) {
                android.util.Log.w("Chlodnik", "cofanie zasad", e);
            }
            clean = ok;
            Patch.undo(a, end);
        });
        poll();
    }

    /** Osobno i statycznie, żeby długie cofanie nie trzymało zamkniętego ekranu w pamięci. */
    private static Runnable finished(long time) {
        return () -> {
            undone = time;
            undoing = false;
        };
    }

    private void undoingView() {
        clear(UNDOING, "Cofam zmiany");
        root.addView(k.text("Przywracam poprzednie ustawienia. To potrwa chwilę.", 18, Ui.DIM, false), k.gap(8));
    }

    private void undoneView(boolean all) {
        clear(UNDONE, all ? "Wszystko cofnięte" : "Nie cofnąłem wszystkiego");
        if (all) {
            root.addView(k.text("Wróciły ustawienia sprzed leczenia.", 18, Ui.DIM, false), k.gap(8));
            root.addView(k.button("Zamknij", true, v -> finish()), k.gap(20));
            return;
        }
        long time = undone;
        if (!Prevent.failed.isEmpty()) root.addView(k.text("Nie cofnęło się: " + String.join(", ", Prevent.failed) + ".", 18, Ui.WARM, false), k.gap(8));
        root.addView(k.text(Link.ready ? "Spróbuj jeszcze raz. Jeśli to nie pomoże, włącz na chwilę w Opcjach programisty „Wyłącz monitorowanie uprawnień”."
                : "Pełny dostęp jest wyłączony. Włącz go, a potem cofnij jeszcze raz.", 18, Ui.DIM, false), k.gap(8));
        root.addView(Link.ready ? k.button("Cofnij jeszcze raz", true, v -> undo(time)) : k.button("Włącz pełny dostęp", true, v -> HomeActivity.connect(this, false)), k.gap(20));
    }

    // ---- drobiazgi ----

    private LinearLayout part(String title) {
        LinearLayout l = k.column();
        l.addView(k.heading(title));
        root.addView(l, k.gap(32));
        return l;
    }

    private static int size(List<String[]> l) { return l == null ? 0 : l.size(); }

    private static boolean known(double v) { return !Double.isNaN(v) && !Double.isInfinite(v) && v >= 0; }

    private static String w(double v) { return String.format(new Locale("pl"), "%.2f W", v); }
}
