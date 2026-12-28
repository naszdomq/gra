package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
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
 * Jednorazowa łatka: rusza sama po otwarciu, pokazuje bieżący krok, a potem to, co naprawdę się zmieniło.
 * Cała praca siedzi w Patch, więc ekran można zamknąć, obrócić i otworzyć ponownie.
 */
public class HealActivity extends Activity {
    private static final int POLL = 300, GRACE = 2000, SLOW = 60_000, FOLD = 6;
    private static final int WORK = 1, RESULT = 2, BROKEN = 3, UNDOING = 4, UNDONE = 5;

    // Cofanie też przeżywa zamknięcie ekranu. Pola statyczne nie trzymają aktywności.
    private static boolean undoing;
    private static long undone = -1;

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
    private boolean doneOpen, leftOpen;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        root = k.column();
        root.setPadding(k.dp(20), k.dp(28), k.dp(20), k.dp(40));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);
        if (b == null && getIntent().getBooleanExtra("undo", false)) {
            // Samo cofanie z ekranu startowego: pokazuję ostatni wynik i od razu pytam, bez ponownego leczenia.
            Patch.Result old = Patch.last(this);
            if (!undoing) {
                undone = -1;
                if (!Patch.running()) askUndo(old == null ? 0 : old.time);
            }
        } else if (b == null) {
            start();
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
        if (!Patch.running()) Patch.run(getApplicationContext());
    }

    private void poll() {
        h.removeCallbacks(tick);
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
                if (shown != UNDONE) undoneView(r == null);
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
        TextView t = k.text(title, 28, Ui.TEXT, true);
        t.setAccessibilityHeading(true);
        root.addView(t);
    }

    private void workView() {
        clear(WORK, "Leczę telefon");
        lastStage = "";
        lastPercent = -1;
        moved = SystemClock.elapsedRealtime();
        LinearLayout c = card(0);
        step = k.text("Zaczynam", 19, Ui.TEXT, true);
        step.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        c.addView(step);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(false);
        bar.setMax(100);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.PINK));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.DIM));
        c.addView(bar, k.gap(16));
        percent = k.text("0%", 15, Ui.DIM, false);
        c.addView(percent, k.gap(4));
        slow = k.text("Ten krok trwa dłużej niż zwykle. Nadal pracuję.", 15, Ui.WARM, false);
        slow.setVisibility(View.GONE);
        c.addView(slow, k.gap(8));
        root.addView(k.text("Nic nie musisz klikać. Możesz wyjść z tego ekranu i wrócić po wynik.", 15, Ui.DIM, false), k.gap(14));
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
        clear(RESULT, failed ? "Nie dokończyłem" : "Gotowe");

        LinearLayout c = card(failed ? Ui.WARM : done > 0 ? Ui.COLD : 0);
        c.addView(k.text(failed ? r.error : headline(r, done, left), 20, Ui.TEXT, true));
        if (failed) {
            c.addView(k.text(done > 0 ? "Zmiany z listy poniżej już działają. Spróbuj jeszcze raz, żeby dokończyć resztę." : "Nic nie zmieniłem w telefonie.", 15, Ui.DIM, false), k.gap(6));
            if (!Link.ready) c.addView(k.button("Wróć i uruchom dostęp", true, v -> finish()), k.gap(14)); // ponawianie bez dostępu nic nie da
            c.addView(k.button("Spróbuj jeszcze raz", Link.ready, v -> again()), k.gap(Link.ready ? 14 : 8));
        }

        if (!failed || known(r.cpuBefore) && known(r.cpuAfter)) cpu(r);
        if (done > 0) watts(r);
        if (done > 0) section("Co zmieniłem", r.done, true);
        if (left > 0) section("Czego nie dało się naprawić", r.left, false);

        if (!failed) root.addView(k.button("Gotowe", true, v -> finish()), k.gap(20));
        if (done > 0 || Patch.applied(this)) root.addView(k.button("Cofnij łatkę", false, v -> askUndo(r.time)), k.gap(failed ? 20 : 10));
    }

    static String headline(Patch.Result r, int done, int left) {
        if (done == 0) return left == 0 ? "Nie znalazłem nic do naprawy" : "Nic nie zmieniłem, ale wiem, co możesz zrobić";
        if (known(r.cpuBefore) && known(r.cpuAfter) && lower(r.cpuBefore, r.cpuAfter)) return "Telefon ma teraz mniej pracy w tle";
        return "Zmieniłem " + done + (done == 1 ? " rzecz" : " rzeczy");
    }

    /** Różnica większa niż zwykłe wahania pojedynczego pomiaru. */
    private static boolean lower(double from, double to) { return from - to >= 5 && to <= from * 0.8; }

    private void cpu(Patch.Result r) {
        LinearLayout c = card(0);
        c.addView(k.text("Praca procesora w tle", 17, Ui.TEXT, true));
        if (!known(r.cpuBefore) || !known(r.cpuAfter)) {
            c.addView(k.text("Tym razem nie udało się jej zmierzyć przed i po.", 15, Ui.DIM, false), k.gap(4));
            return;
        }
        boolean less = lower(r.cpuBefore, r.cpuAfter), more = lower(r.cpuAfter, r.cpuBefore);
        pair(c, Math.round(r.cpuBefore) + "%", Math.round(r.cpuAfter) + "%", less);
        c.addView(k.text((less ? "" : more ? "Teraz jest wyższa. Tuż po zmianach telefon może jeszcze kończyć stare zadania. " : "Nie widać wyraźnej różnicy. ")
                + "100% to jeden rdzeń zajęty bez przerwy.", 14, Ui.DIM, false), k.gap(6));
    }

    private void watts(Patch.Result r) {
        LinearLayout c = card(0);
        c.addView(k.text("Pobór prądu", 17, Ui.TEXT, true));
        if (r.wattsSure && known(r.wattsBefore) && known(r.wattsAfter)) {
            pair(c, w(r.wattsBefore), w(r.wattsAfter), r.wattsAfter < r.wattsBefore);
            if (r.wattsAfter >= r.wattsBefore) c.addView(k.text("Pobór na razie nie spadł.", 14, Ui.DIM, false), k.gap(6));
        } else {
            c.addView(k.text("Pomiar od razu po zmianach nie byłby pewny. Różnicę będzie widać po dobie zwykłego używania.", 15, Ui.DIM, false), k.gap(4));
        }
    }

    private void pair(LinearLayout c, String from, String to, boolean better) {
        LinearLayout row = new LinearLayout(this);
        row.setContentDescription("Przed: " + from + ", po: " + to);
        row.setFocusable(true);
        String[] name = {"Przed", "Po"}, value = {from, to};
        for (int i = 0; i < 2; i++) {
            LinearLayout col = k.column();
            col.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            col.addView(k.text(name[i], 14, Ui.DIM, false));
            col.addView(k.text(value[i], 28, i == 1 && better ? Ui.COLD : Ui.TEXT, true));
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
        c.addView(row, k.gap(8));
    }

    private void section(String title, List<String[]> items, boolean done) {
        LinearLayout c = card(0);
        TextView t = k.text(title, 19, Ui.TEXT, true);
        t.setAccessibilityHeading(true);
        c.addView(t);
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
            line.addView(k.text(x[0], 16, Ui.TEXT, true));
            if (x.length > 1 && x[1] != null && !x[1].isEmpty()) line.addView(k.text(x[1], 15, Ui.DIM, false), k.gap(2));
            list.addView(line, k.gap(12));
        }
        if (all > FOLD) list.addView(k.expander(open ? "Zwiń listę" : "Pokaż pozostałe (" + (all - FOLD) + ")", open, v -> {
            if (done) doneOpen = !doneOpen; else leftOpen = !leftOpen;
            fill(list, items, done);
        }), k.gap(8));
    }

    private void brokenView() {
        clear(BROKEN, "Nie dokończyłem");
        LinearLayout c = card(Ui.WARM);
        c.addView(k.text("Praca została przerwana", 20, Ui.TEXT, true));
        c.addView(k.text("Łatka nie doszła do końca. Spróbuj jeszcze raz i zostań na tym ekranie do końca.", 15, Ui.DIM, false), k.gap(6));
        c.addView(k.button("Spróbuj jeszcze raz", true, v -> again()), k.gap(14));
    }

    private void again() {
        start();
        poll();
    }

    // ---- cofanie ----

    private void askUndo(long time) {
        if (undoing || dialog != null && dialog.isShowing()) return;
        dialog = new AlertDialog.Builder(this).setTitle("Cofnąć łatkę?")
                .setMessage("Przywrócę ustawienia sprzed łatki. Apki, które uspokoiłem, znów będą mogły pracować w tle i grzać telefon.")
                .setPositiveButton("Cofnij łatkę", (d, i) -> undo(time))
                .setNegativeButton("Zostaw", null).show();
    }

    private void undo(long time) {
        if (undoing || Patch.running()) return;
        undoing = true;
        Patch.undo(getApplicationContext(), finished(time));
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
        clear(UNDOING, "Cofam łatkę");
        card(0).addView(k.text("Przywracam poprzednie ustawienia. To potrwa chwilę.", 17, Ui.TEXT, false));
    }

    private void undoneView(boolean all) {
        clear(UNDONE, all ? "Łatka cofnięta" : "Nie cofnąłem wszystkiego");
        LinearLayout c = card(all ? 0 : Ui.WARM);
        if (all) {
            c.addView(k.text("Ustawienia sprzed łatki wróciły", 20, Ui.TEXT, true));
            c.addView(k.text("Zgody, które łatka dała Chłodnikowi, też zostały zabrane. Łatkę możesz nałożyć ponownie w każdej chwili.", 15, Ui.DIM, false), k.gap(6));
            root.addView(k.button("Zamknij", true, v -> finish()), k.gap(20));
        } else {
            long time = undone;
            c.addView(k.text("Część zmian nadal działa", 20, Ui.TEXT, true));
            c.addView(k.text(Link.ready ? "Cofnij łatkę jeszcze raz. Jeśli to nie pomoże, włącz na chwilę w Opcjach programisty „Wyłącz monitorowanie uprawnień”." : "Pełny dostęp nie działa. Wróć na ekran startowy, uruchom go i cofnij łatkę jeszcze raz.", 15, Ui.DIM, false), k.gap(6));
            c.addView(k.button("Cofnij jeszcze raz", true, v -> undo(time)), k.gap(14));
        }
    }

    // ---- drobiazgi ----

    private LinearLayout card(int border) {
        LinearLayout l = k.card(border);
        root.addView(l, k.gap(14));
        return l;
    }

    private static int size(List<String[]> l) { return l == null ? 0 : l.size(); }

    private static boolean known(double v) { return !Double.isNaN(v) && !Double.isInfinite(v) && v >= 0; }

    private static String w(double v) { return String.format(new Locale("pl"), "%.2f W", v); }
}
