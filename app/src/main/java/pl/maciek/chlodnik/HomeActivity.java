package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import pl.maciek.chlodnik.core.Days;
import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Diary;
import pl.maciek.chlodnik.core.Now;

/** Ekran główny: temperatura, co teraz grzeje, czy jest lepiej, sprawy do załatwienia i raport. */
public class HomeActivity extends Activity {
    private static final int CHECK = 0, INTRO = 1, WIFI = 2, DEV = 3, NOTES = 4, PAIR = 5, LINKING = 6, START = 7, HEAL = 8, DONE = 9;

    /** Statyczne, bo praca w tle trwa dalej, gdy system odtworzy ekran od nowa. */
    private static boolean starting, coolBusy;
    private static String startError = "";
    private static long pairAt;
    /** Raport gotowy, ale jeszcze nie skopiowany: czeka, aż ekran będzie widoczny. */
    private static Reporter.Result fresh, latest;
    /** Życzenie z innego ekranu: 1 = włącz pełny dostęp, 2 = włącz i ulecz. Nie w intencji, bo ten ekran mogą otworzyć inne apki. */
    private static int wish;
    /** Nazwa apki, którą właśnie zatrzymuję; ostatnio zatrzymany pakiet; wynik i do kiedy go pokazywać. */
    private static String stopping, stopped, said;
    private static long saidTill;

    /** Sprawa, którą może załatwić tylko użytkownik. */
    private static final class Todo {
        final String id, text, why, button;
        final Runnable go;
        /** Praca w tle, a nie otwarcie ekranu: przycisk ma to pokazać. */
        boolean slow;
        Todo(String i, String t, String w, String b, Runnable g) { id = i; text = t; why = w; button = b; go = g; }
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui k;
    private TextView temp, state, did, trend, step, title, text, again, sent;
    private ProgressBar spinner;
    private Button act, main, second, report, resend;
    private LinearLayout todo;
    private String todoShown;
    private List<Prevent.Rule> needs = new ArrayList<>();
    private List<Unit.Tip> tips = new ArrayList<>();
    private double degrees;
    /** go = użytkownik prosił o pełny dostęp, więc uruchamiam go bez kolejnego stukania; heal = potem leczę. */
    private boolean wizard, repair, known, resumed, go, heal, copied, made, charging;
    private int waited;
    /** Stan dostępu przy ostatnim pytaniu o zasady. */
    private boolean asked;
    /** Kiedy zainstalowano tę wersję apki. */
    private long updated;

    /** Ostatni pomiar apek i apka, która mocno pracowała tuż przed otwarciem ekranu. */
    private List<Diagnoser.App> live;
    private Diagnoser.App before;
    private boolean measuring, broken;
    private int rounds;
    private long next, liveAt;
    /** Z czarnej skrzynki i dziennika, czytane raz na otwarcie ekranu. */
    private List<Detective.Row> rows = new ArrayList<>();
    private List<Days.Day> days = new ArrayList<>();
    private double top = Double.NaN;

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            showTemp(i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            ui.postDelayed(this, 1000);
            if (!known && ++waited > 5) known = true; // wątek roboczy bywa zajęty, nie każemy czekać bez końca
            Patch.renew(getApplicationContext());
            if (Link.ready != asked) loadNeeds(); // część zasad widać dopiero z pełnym dostępem
            update();
            look();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        Restore.upgrade(this);
        try {
            updated = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) { }
        if (b != null) {
            wizard = b.getBoolean("wizard");
            repair = b.getBoolean("repair");
            heal = b.getBoolean("heal");
            copied = b.getBoolean("copied");
            made = b.getBoolean("made");
        } else if ((getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) fromNote(getIntent());
        LinearLayout page = k.column();
        page.setPadding(k.dp(24), k.dp(28), k.dp(24), k.dp(12));
        page.setGravity(Gravity.CENTER_HORIZONTAL);

        temp = k.text("", 72, Ui.COLD, true);
        // Cyfry są już ogromne, więc rosną z czcionką tylko do granicy szerokości ekranu.
        temp.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 92 * Math.min(1.2f, getResources().getConfiguration().fontScale));
        temp.setGravity(Gravity.CENTER);
        temp.setSingleLine(true);
        page.addView(temp, k.gap(0));
        state = k.text("", 22, Ui.TEXT, true);
        state.setGravity(Gravity.CENTER);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(state, k.gap(4));
        act = k.button("", true, null);
        page.addView(act, k.gap(16));
        did = k.text("", 17, Ui.COLD, false);
        did.setGravity(Gravity.CENTER);
        page.addView(did, k.gap(14));
        trend = k.text("", 17, Ui.DIM, false);
        trend.setGravity(Gravity.CENTER);
        page.addView(trend, k.gap(10));

        page.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));

        step = k.text("", 16, Ui.PINK, true);
        step.setGravity(Gravity.CENTER);
        page.addView(step, k.gap(32));
        title = k.text("", 26, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setAccessibilityHeading(true);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(title, k.gap(6));
        text = k.text("", 18, Ui.DIM, false);
        text.setGravity(Gravity.CENTER);
        page.addView(text, k.gap(10));
        spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(Ui.PINK));
        spinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(k.dp(48), k.dp(48));
        sp.topMargin = k.dp(16);
        page.addView(spinner, sp);

        main = k.button("", true, null);
        main.setTextSize(21);
        main.setMinHeight(k.dp(76));
        page.addView(main, k.gap(24));
        second = k.button("", false, null);
        page.addView(second, k.gap(12));
        again = link("Sparuj od nowa", v -> {
            repair = true;
            wizard = true;
            startError = "";
            askNotes();
            update();
        });
        page.addView(again, k.gap(4));
        todo = k.card(0);
        page.addView(todo, k.gap(20));

        report = k.button("Wyślij raport", false, v -> report());
        page.addView(report, k.gap(20));
        sent = k.text("", 17, Ui.COLD, false);
        sent.setGravity(Gravity.CENTER);
        sent.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(sent, k.gap(10));
        resend = k.button("Udostępnij jeszcze raz", false, v -> share(latest != null ? latest : Reporter.last(this)));
        page.addView(resend, k.gap(10));

        LinearLayout links = new LinearLayout(this);
        links.setBaselineAligned(false);
        boolean side = getResources().getConfiguration().fontScale <= 1.3f; // większa czcionka łamałaby słowa w połowie
        if (!side) links.setOrientation(LinearLayout.VERTICAL);
        links.addView(link("Co grzało", v -> open(new Intent(this, HeatActivity.class))), side ? new LinearLayout.LayoutParams(0, -2, 1) : k.gap(0));
        links.addView(link("Ustawienia", v -> open(new Intent(this, SettingsActivity.class))), side ? new LinearLayout.LayoutParams(0, -2, 1) : k.gap(0));
        page.addView(links, k.gap(12));
        ScrollView scroll = k.page(page);
        setContentView(scroll);
    }

    /** Powiadomienie „Połączone” obiecuje, że stuknięcie zacznie leczenie. */
    private void fromNote(Intent i) { if (i.getBooleanExtra("heal", false)) wizard = heal = true; }

    /** Wraca na ten ekran i od razu włącza pełny dostęp. */
    static void connect(Activity a, boolean heal) {
        wish = heal ? 2 : 1;
        a.startActivity(new Intent(a, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private void access(boolean thenHeal) {
        wizard = go = true;
        heal = thenHeal;
        startError = "";
        if (!Link.paired(this)) askNotes();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        fromNote(i);
    }

    private TextView link(String s, View.OnClickListener l) {
        Button t = k.button(s, false, l);
        t.setTextSize(17);
        t.setTextColor(Ui.DIM);
        t.setBackground(getDrawable(R.drawable.h_link));
        return t;
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putBoolean("wizard", wizard);
        b.putBoolean("repair", repair);
        b.putBoolean("heal", heal);
        b.putBoolean("copied", copied);
        b.putBoolean("made", made);
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        Context app = getApplicationContext();
        boolean cooling = Cool.active(this);
        // Strażnik ma działać, a zaległe ustawienia mają wrócić.
        if (cooling || Engine.prefs(this).getBoolean("watch", false)) try {
            WatchService.start(this);
        } catch (RuntimeException ignored) { }
        if (!cooling && !RecordService.running && Restore.pending(this)) Link.WORK.execute(() -> { if (!Cool.active(app)) Restore.all(app); });
        if (made) { // napis o skopiowaniu nie może wisieć po godzinach, gdy w schowku jest już co innego
            Reporter.Result r = latest != null ? latest : Reporter.last(this);
            made = r != null && System.currentTimeMillis() - r.time < 30 * 60_000L;
            copied &= made;
        }
        if (wish > 0) {
            access(wish == 2);
            wish = 0;
        }
        waited = 0;
        known = Link.ready;
        Link.refresh(this, () -> {
            known = true;
            if (!isDestroyed()) update();
        });
        Link.auto(this, () -> { if (!isDestroyed()) update(); });
        loadNeeds();
        loadDays();
        next = rounds = 0;
        if (SystemClock.elapsedRealtime() - liveAt > 20_000) live = null;
        update();
        ui.postDelayed(tick, 1000);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        update();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(tick);
        unregisterReceiver(battery);
        super.onStop();
    }

    private void showTemp(double t) {
        degrees = t;
        set(temp, Ui.deg(t));
        temp.setTextColor(Ui.heat(t));
        temp.setContentDescription("Bateria ma " + Ui.deg(t));
        scene(now(Link.ready ? "" : pairNote()));
    }

    // --- co teraz grzeje i czy jest lepiej ---

    /** Góra ekranu. Gdy nie wszystko jeszcze działa, mówi tylko o temperaturze. */
    private void scene(int s) {
        boolean full = s == DONE && Link.ready && !Patch.running() && !broken;
        Now n = full ? Now.of(degrees, charging, live, before == null || before.pkg.equals(stopped) ? null : before) : null;
        String result = SystemClock.elapsedRealtime() < saidTill ? said : null;
        set(state, stopping != null ? "Zatrzymuję: " + stopping + "…" : result != null ? result : n != null ? n.text
                : degrees >= Diagnoser.HOT ? "Bateria jest gorąca" : degrees >= Diagnoser.WARM ? "Bateria jest za ciepła" : "Temperatura baterii w normie");
        Now.Act a = n == null || stopping != null || result != null || coolBusy || n.act == Now.Act.COOL && Cool.active(this) ? Now.Act.NONE : n.act;
        put(act, a == Now.Act.STOP ? "Zatrzymaj" : a == Now.Act.TABS ? "Sprawdź karty" : a == Now.Act.COOL ? "Schłodź teraz" : null, v -> {
            if (a == Now.Act.STOP) stop(n.app); else if (a == Now.Act.TABS) Hints.openTabs(this); else cool(true);
        });
        if (a == Now.Act.STOP) act.setContentDescription("Zatrzymaj: " + n.app.label); else act.setContentDescription(null);
        did.setVisibility(s == DONE && did.length() > 0 && result == null ? View.VISIBLE : View.GONE);
        set(trend, Days.say(!(top >= degrees) ? degrees : top, days, LocalDate.now()));
        trend.setVisibility(s == DONE && !rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** Pomiar apek, tylko gdy ekran jest widoczny: z początku co 10 sekund, potem co pół minuty. */
    private void look() {
        if (measuring || !resumed || !Link.ready || !Patch.applied(this) || Patch.running() || coolBusy || stopping != null || SystemClock.elapsedRealtime() < next) return;
        measuring = true;
        Context app = getApplicationContext();
        List<Detective.Row> old = rows;
        Link.POOL.execute(() -> {
            List<Diagnoser.App> l = null;
            try {
                l = Engine.quick(app).apps;
                Set<String> keep = Tweaks.keep(app);
                for (Diagnoser.App a : l) a.guarded |= keep.contains(a.pkg);
            } catch (Exception e) {
                android.util.Log.w("Chlodnik", "pomiar: " + e);
            }
            List<Diagnoser.App> apps = l;
            List<Detective.Row> recent = BlackBox.recent();
            Diagnoser.App was = lately(app, recent.isEmpty() ? old : recent);
            ui.post(() -> {
                measuring = false;
                live = apps;
                broken = apps == null;
                before = was;
                liveAt = SystemClock.elapsedRealtime();
                next = liveAt + (broken ? 60_000 : ++rounds < 6 ? 8000 : 28_000); // sam pomiar trwa 2 sekundy
                if (!isDestroyed()) update();
            });
        });
    }

    private static Diagnoser.App lately(Context c, List<Detective.Row> rows) {
        Days.Load l = Days.lately(rows, System.currentTimeMillis());
        if (l == null || l.name.equals(c.getPackageName())) return null;
        Diagnoser.App a = new Diagnoser.App();
        a.pkg = l.name;
        a.label = Engine.label(c, l.name);
        a.cpu = l.cpu();
        a.browser = Engine.browsers(c).contains(l.name);
        return a;
    }

    private void loadDays() {
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            List<Detective.Row> r = BlackBox.rows(app);
            List<Days.Day> d = Progress.days(app, r);
            double max = Progress.today(r).max;
            Diagnoser.App was = lately(app, r);
            LocalDateTime now = LocalDateTime.now();
            List<Diary.Deed> l = Diary.deeds(Engine.prefs(app).getString("log", ""), now);
            String done = l.isEmpty() || l.get(0).at.isBefore(now.minusHours(3)) ? "" : l.get(0).text + " (" + Diary.when(l.get(0).at, now) + ")";
            ui.post(() -> {
                rows = r;
                days = d;
                top = max;
                if (live == null) before = was;
                set(did, done);
                if (!isDestroyed()) update();
            });
        });
    }

    private void stop(Diagnoser.App a) {
        if (stopping != null) return;
        Context app = getApplicationContext();
        stopping = a.label;
        update();
        Engine.stop(app, a.pkg, r -> {
            stopping = null;
            double left = 0;
            for (Diagnoser.App x : r.apps) if (a.pkg.equals(x.pkg)) left = x.cpu;
            said = r.note;
            if (!r.apps.isEmpty() && left <= 5) {
                stopped = a.pkg;
                said = "Zatrzymałem na Twoją prośbę: " + a.label + ", " + Math.round(a.cpu) + "% → " + Math.round(left) + "%";
                Engine.log(app, said);
            }
            saidTill = SystemClock.elapsedRealtime() + 15_000;
            live = null;
            next = saidTill - 4000;
            if (!isDestroyed()) {
                loadDays();
                update();
            }
        });
    }

    /** Wstecz w trakcie łączenia wraca na ekran główny, zamiast zamykać apkę. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (!(wizard || repair) || starting || Link.ready) {
            super.onBackPressed();
            return;
        }
        wizard = repair = go = heal = false;
        startError = "";
        update();
    }

    // --- co teraz ---

    private int now(String note) {
        if (Link.ready) return Patch.applied(this) ? DONE : HEAL;
        if (starting || note.startsWith("Łączę")) return LINKING;
        if (Patch.applied(this) && !wizard && !repair) return DONE;
        if (!known) return CHECK;
        boolean wifi = Link.onWifi(this);
        if (Link.paired(this) && !repair) return !startError.isEmpty() && !developer() ? DEV : wifi ? START : WIFI;
        if (!wizard) return INTRO;
        return !wifi ? WIFI : !developer() ? DEV : !notes() ? NOTES : PAIR;
    }

    private void update() {
        String note = Link.ready ? "" : pairNote();
        if (Link.ready) {
            repair = false;
            pairAt = 0;
            startError = "";
        } else if (repair && pairAt > 0 && note.isEmpty() && SystemClock.elapsedRealtime() - pairAt > 5000) {
            repair = false; // parowanie się skończyło, zostało uruchomienie
            pairAt = 0;
        }
        int s = now(note);
        if (go && resumed && !Link.ready && s == START && (startError.isEmpty() || Link.canSwitch(this) || debugOn())) {
            go = false;
            start();
            return;
        }
        if (wizard && Link.ready && resumed) {
            getSystemService(NotificationManager.class).cancel(4); // „Połączone” już nieaktualne
            boolean now = heal;
            wizard = go = heal = false; // tylko raz: powrót z naprawy nie może otworzyć jej ponownie
            if (now) open(new Intent(this, HealActivity.class));
        } else if (resumed && HealActivity.waiting(this)) open(new Intent(this, HealActivity.class).putExtra("show", true)); // skończyło się, gdy ekran był zamknięty
        scene(s);
        draw(s, note);
        todo(s);
        drawReport();
    }

    private void draw(int s, String note) {
        if ((s == HEAL || s == DONE) && Patch.running()) { // ktoś wyszedł z ekranu leczenia, a praca trwa
            show("", "Leczę telefon", Patch.stage(), true);
            button("Pokaż postęp", v -> open(new Intent(this, HealActivity.class).putExtra("show", true)));
            side(null, null);
            again.setVisibility(View.GONE);
            return;
        }
        boolean paired = Link.paired(this) && !repair, cooling = Cool.active(this), patched = Patch.applied(this);
        String of = paired ? "Krok 1 z 2" : "Krok 1 z 3";
        switch (s) {
            case CHECK:
                show("", "Sprawdzam telefon…", "", true);
                button(null, null);
                break;
            case INTRO:
                show("", "Telefon się grzeje?", "Poszukam apek, które grzeją w tle, i je uspokoję.\nIch powiadomienia mogą się spóźniać.\nNadam sobie zgodę na pracę w tle i podgląd czasu użycia apek.\nWszystko cofniesz jednym przyciskiem.\n\nNajpierw trzeba się połączyć, w 3 krokach.", false);
                button("Ulecz telefon", v -> {
                    wizard = heal = true;
                    askNotes();
                    update();
                });
                break;
            case WIFI:
                show(of, "Połącz się z Wi-Fi", "Bez Wi-Fi Android nie pozwala włączyć pełnego dostępu. Wystarczy hotspot z innego telefonu na 2 minuty, nawet bez internetu. Potem wrócisz na LTE.", false);
                button("Otwórz Wi-Fi", v -> open(new Intent(Settings.Panel.ACTION_WIFI), new Intent(Settings.ACTION_WIFI_SETTINGS)));
                break;
            case DEV:
                show(paired ? "" : "Krok 2 z 3", "Włącz opcje programisty", "Wejdź w „Wersja” i stuknij 7 razy w „Numer kompilacji”. Telefon może poprosić o PIN. Potem wróć tutaj.", false);
                button("Otwórz informacje o telefonie", v -> {
                    go |= paired;
                    open(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), new Intent(Settings.ACTION_SETTINGS));
                });
                break;
            case NOTES:
                show("Krok 3 z 3", "Zezwól na powiadomienia", "W powiadomieniu Chłodnika wpiszesz za chwilę kod. Bez niego nie dokończę łączenia.", false);
                button("Zezwól na powiadomienia", v -> open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
                break;
            case PAIR:
                show("Krok 3 z 3", note.startsWith("Wpisz kod") ? "Wpisz kod w powiadomieniu"
                                : note.startsWith("Nie widzisz") ? "Wpisz port i kod w powiadomieniu" : note.startsWith("Kod ma") ? "Wpisz kod jeszcze raz w powiadomieniu" : note.startsWith("Nie udało") ? "Kod nie zadziałał, spróbuj jeszcze raz" : "Połącz Chłodnika",
                        "1. Włącz i otwórz „Debugowanie bezprzewodowe”.\n2. Wybierz „Sparuj urządzenie za pomocą kodu”.\n3. Nie zamykaj okienka. Rozwiń powiadomienie Chłodnika i wpisz tam 6 cyfr.\n4. Wróć tutaj.", false);
                button("Otwórz debugowanie", v -> pair());
                break;
            case LINKING:
                show("", "Łączę…", "To potrwa do 40 sekund. Nie wyłączaj Wi-Fi. Jeśli telefon zapyta o debugowanie w tej sieci, zezwól.", true);
                button(null, null);
                break;
            case START:
                show("Ostatni krok", "Włącz pełny dostęp", !startError.isEmpty() ? startError
                        : patched ? "Wyłącza się po restarcie telefonu. Kod nie będzie potrzebny."
                        : "Telefon jest już sparowany, kod nie będzie potrzebny.", false);
                button(startError.isEmpty() ? "Włącz" : "Spróbuj jeszcze raz", v -> start());
                break;
            case HEAL:
                show("", "Telefon jest połączony", "Uspokoję apki, które grzeją w tle.\nIch powiadomienia mogą się spóźniać.\nWszystko cofniesz jednym przyciskiem.", false);
                button("Ulecz telefon", v -> open(new Intent(this, HealActivity.class)));
                break;
            default:
                show("", coolBusy ? "Chwila…" : cooling ? Cool.steps(this).isEmpty() ? "Chwila…" : Cool.changed(this) ? "Chłodzę telefon" : "Tylko mierzę" : "", coolBusy ? "" : cooling ? progress() : summary(), coolBusy);
                button(cooling && !coolBusy ? "Zakończ chłodzenie" : null, v -> cool(false));
        }
        if (s == START && !startError.isEmpty() && !cooling) {
            side("Otwórz debugowanie", v -> { // błąd każe je włączyć, więc musi być jak tam wejść
                go = true;
                debugging();
            });
        } else if (s != DONE && s != CHECK && s != LINKING && cooling && !coolBusy) side("Zakończ chłodzenie", v -> cool(false));
        else side(null, null);
        again.setVisibility(s == START && !startError.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void show(String kicker, String head, String body, boolean wait) {
        set(step, kicker);
        step.setVisibility(kicker.isEmpty() ? View.GONE : View.VISIBLE);
        set(title, head);
        title.setVisibility(head.isEmpty() ? View.GONE : View.VISIBLE);
        set(text, body);
        text.setGravity(body.indexOf('\n') < 0 ? Gravity.CENTER : Gravity.START);
        text.setVisibility(body.isEmpty() ? View.GONE : View.VISIBLE);
        spinner.setVisibility(wait ? View.VISIBLE : View.GONE);
    }

    private void button(String s, View.OnClickListener l) { put(main, s, l); }

    private void side(String s, View.OnClickListener l) { put(second, s, l); }

    private static void put(Button b, String s, View.OnClickListener l) {
        b.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (s == null) return;
        set(b, s);
        b.setOnClickListener(l);
    }

    /** Bez zmiany treści nie ruszamy widoku, żeby TalkBack nie czytał go co sekundę. */
    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    // --- łączenie ---

    private boolean developer() {
        return Settings.Global.getInt(getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0;
    }

    private boolean debugOn() {
        try {
            return Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0) != 0;
        } catch (RuntimeException e) { // system może ukrywać to ustawienie
            return false;
        }
    }

    private boolean notes() { return getSystemService(NotificationManager.class).areNotificationsEnabled(); }

    private void askNotes() {
        if (Build.VERSION.SDK_INT >= 33 && !notes()) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    /** Tytuł powiadomienia PairService mówi, na jakim etapie jest parowanie. Pusty = nie trwa. */
    private String pairNote() {
        try {
            for (StatusBarNotification n : getSystemService(NotificationManager.class).getActiveNotifications()) {
                if (n.getId() != 3 || !"pair".equals(n.getNotification().getChannelId())) continue;
                CharSequence t = n.getNotification().extras.getCharSequence(Notification.EXTRA_TITLE);
                return t == null ? "" : t.toString();
            }
        } catch (RuntimeException ignored) { }
        return "";
    }

    private void pair() {
        try {
            // Bez widocznego powiadomienia nie ma gdzie wpisać kodu, więc zaczynamy od nowa.
            if (pairNote().isEmpty()) {
                stopService(new Intent(this, PairService.class));
                PairService.start(this);
                pairAt = SystemClock.elapsedRealtime();
            }
        } catch (RuntimeException e) {
            toast("Nie udało się zacząć łączenia. Spróbuj jeszcze raz");
            return;
        }
        debugging();
    }

    private void debugging() {
        Bundle b = new Bundle();
        b.putString(":settings:fragment_args_key", "toggle_adb_wireless");
        open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless").putExtra(":settings:show_fragment_args", b));
    }

    private void start() {
        if (starting) return;
        starting = true;
        startError = "";
        wizard = true;
        update();
        Context app = getApplicationContext();
        Link.WORK.execute(() -> {
            String err = "";
            try {
                Link.startModule(app);
            } catch (Throwable e) {
                android.util.Log.e("Chlodnik", "start", e);
                err = "Nie udało się połączyć. Włącz „Debugowanie bezprzewodowe” i wróć tutaj. Jeśli to nie pomoże, wybierz „Sparuj od nowa”.";
            }
            String msg = err;
            ui.post(() -> {
                starting = false;
                startError = msg;
                if (!isDestroyed()) update();
            });
        });
    }

    // --- chłodzenie ---

    private void cool(boolean on) {
        if (coolBusy) return;
        coolBusy = true;
        Runnable done = () -> {
            coolBusy = false;
            if (!isDestroyed()) update();
        };
        if (on) Cool.start(this, done); else Cool.stop(this, done);
        update();
    }

    private String progress() {
        StringBuilder s = new StringBuilder(Ui.deg(Cool.startTemp(this)) + " → " + Ui.deg(degrees) + ", " + Math.max(0, (System.currentTimeMillis() - Cool.since(this)) / 60_000) + " min");
        for (String x : Cool.steps(this)) s.append("\n• ").append(x);
        return s.toString();
    }

    private String summary() {
        long since = Cool.since(this), end = Cool.endedAt(this);
        if (since == 0 || end < since || System.currentTimeMillis() - end > 30 * 60_000L) return "";
        return "Koniec chłodzenia: " + Ui.deg(Cool.startTemp(this)) + " → " + Ui.deg(Cool.endTemp(this)) + " w " + Math.max(1, (end - since) / 60_000) + " min."
                + (Restore.pending(this) ? " Część ustawień jeszcze przywracam." : "");
    }

    // --- co jest nie tak ---

    private void loadNeeds() {
        asked = Link.ready;
        Context app = getApplicationContext();
        Link.POOL.execute(() -> {
            List<Prevent.Rule> l = new ArrayList<>();
            try {
                for (Prevent.Rule r : Prevent.rules(app)) if (r.state == Prevent.State.NEEDS_USER && Link.ready) l.add(r); // bez dostępu to stary odczyt
            } catch (RuntimeException e) {
                android.util.Log.w("Chlodnik", "zasady", e);
                return;
            }
            List<Unit.Tip> more = Units.tips(app);
            ui.post(() -> {
                needs = l;
                tips = more;
                if (Link.ready) { // załatwione, więc następnym razem znowu przypomnę
                    Set<String> skip = skipped(this);
                    boolean gone = skip.removeIf(x -> {
                        if (!x.startsWith("z_")) return false;
                        for (Prevent.Rule r : l) if (x.equals("z_" + r.id)) return false;
                        return true;
                    });
                    if (gone) Engine.prefs(this).edit().putStringSet("pomin", skip).apply();
                }
                if (!isDestroyed()) update();
            });
        });
    }

    private void todo(int s) {
        boolean patched = Patch.applied(this);
        if (Patch.running() || s != HEAL && s != DONE) {
            todoShown = null;
            todo.setVisibility(View.GONE);
            return;
        }
        boolean watch = Engine.prefs(this).getBoolean("watch", false), pink = act.getVisibility() == View.GONE && main.getVisibility() == View.GONE; // różowy jest najwyżej jeden przycisk
        if (Link.ready) skip("dostep", false);
        if (watch) skip("straznik", false);
        List<Todo> l = new ArrayList<>();
        if (patched) {
            Patch.Result r = Patch.last(this);
            if (known && stale(r)) l.add(new Todo("leczenie" + (r == null ? 0 : r.time) + "_" + updated, "Leczenie trzeba powtórzyć",
                    (r == null || r.error != null ? "Ostatnim razem coś przerwało pracę." : "Masz nową wersję Chłodnika.") + (Link.ready ? "" : " Potrzebne będzie Wi-Fi na chwilę."), "Ulecz", () -> {
                access(true); // gdy dostęp już jest, leczenie rusza od razu
                update();
            }));
            if (known && !Link.ready) l.add(new Todo("dostep", "Pełny dostęp jest wyłączony", "Bez niego nie widzę, które apki grzeją. Potrzebne będzie Wi-Fi na chwilę.", "Włącz", () -> {
                access(false);
                update();
            }));
            if (!watch) l.add(new Todo("straznik", "Nie pilnuję telefonu w tle", "", "Włącz", () -> {
                Engine.prefs(this).edit().putBoolean("watch", true).apply();
                try { WatchService.start(this); } catch (RuntimeException ignored) { }
                update();
            }));
        }
        for (Prevent.Rule r : needs) l.add(new Todo("z_" + r.id, r.title, r.detail, "Otwórz", r.open == null ? null : () -> open(r.open)));
        for (Unit.Tip t : tips) l.add(t.id.equals("omijanie_kabel") ? 0 : l.size(), new Todo(t.id, t.title, t.why, t.button, t.open != null ? () -> open(t.open) : t.act == null ? null : () -> {
            Context app = getApplicationContext();
            Link.POOL.execute(() -> {
                for (Unit u : Units.ALL) if (t.id.startsWith(u.id)) Units.act(app, u.id, t.act, null);
                ui.post(() -> {
                    todoShown = null; // przycisk „Robię…” wraca do pracy, gdyby sprawa została
                    loadNeeds();
                });
            });
        }));
        for (Todo t : l) for (Unit.Tip x : tips) t.slow |= x.id.equals(t.id) && x.open == null;
        Set<String> skip = skipped(this);
        l.removeIf(t -> skip.contains(t.id));
        // Leczenie i tak zaczyna od pełnego dostępu, więc nie proszę o to samo dwa razy.
        if (l.stream().anyMatch(t -> t.id.startsWith("leczenie"))) l.removeIf(t -> t.id.equals("dostep"));
        if (l.size() > 3) l = l.subList(0, 3);
        StringBuilder key = new StringBuilder().append(known).append(Link.ready).append(patched).append(watch).append(pink);
        for (Todo t : l) key.append('|').append(t.id);
        if (key.toString().equals(todoShown)) return; // przebudowa co sekundę zabierałaby fokus TalkBackowi
        todoShown = key.toString();
        todo.removeAllViews();
        todo.setVisibility(l.isEmpty() && (!patched || !known || Link.ready) ? View.GONE : View.VISIBLE);
        if (l.isEmpty()) {
            TextView t = k.text("Pełny dostęp włączysz w Ustawieniach.", 18, Ui.DIM, false);
            t.setGravity(Gravity.CENTER);
            todo.addView(t);
            return;
        }
        todo.addView(k.heading("Co jest nie tak"));
        for (int i = 0; i < l.size(); i++) {
            Todo t = l.get(i);
            if (i > 0) {
                View line = k.line();
                LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) line.getLayoutParams();
                p.topMargin = k.dp(16);
                todo.addView(line, p);
            }
            todo.addView(k.text(t.text, 18, Ui.TEXT, true), k.gap(12));
            if (!t.why.isEmpty()) todo.addView(k.text(t.why, 16, Ui.DIM, false), k.gap(2));
            LinearLayout row = new LinearLayout(this);
            if (t.go != null) {
                Button b = k.button(t.button, pink && i == 0, v -> {
                    if (t.slow) {
                        v.setEnabled(false);
                        ((Button) v).setText("Robię…");
                    }
                    t.go.run();
                });
                b.setContentDescription(t.button + ": " + t.text);
                row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
            }
            TextView no = link("Pomiń", v -> {
                skip(t.id, true);
                update();
            });
            no.setContentDescription("Pomiń: " + t.text);
            row.addView(no, new LinearLayout.LayoutParams(-2, -2));
            todo.addView(row, k.gap(10));
        }
    }

    static Set<String> skipped(Context c) { return new HashSet<>(Engine.prefs(c).getStringSet("pomin", new HashSet<>())); }

    /** Pominięta sprawa wraca dopiero wtedy, gdy zniknie i pojawi się od nowa. */
    static void skip(Context c, String id, boolean on) {
        Set<String> s = skipped(c);
        if (on ? s.add(id) : s.remove(id)) Engine.prefs(c).edit().putStringSet("pomin", s).apply();
    }

    private void skip(String id, boolean on) { skip(this, id, on); }

    /** Ostatnie leczenie się nie udało albo było przed aktualizacją apki, która umie już więcej. */
    private boolean stale(Patch.Result r) { return r == null || r.error != null || r.time < updated; }

    // --- raport ---

    private void report() {
        if (Reporter.running) return;
        copied = made = false;
        // Raport może się skończyć, gdy ekranu już nie ma, więc wynik czeka w polu statycznym.
        Reporter.make(getApplicationContext(), r -> {
            fresh = r;
            if (!isDestroyed()) update();
        });
        update();
    }

    private void drawReport() {
        if (fresh != null && resumed) {
            Reporter.Result r = latest = fresh;
            fresh = null;
            if (r.text.isEmpty()) toast("Raport się nie udał. Spróbuj jeszcze raz.");
            else {
                made = true;
                copied = copy(r.text);
                share(r);
            }
        }
        boolean busy = Reporter.running;
        set(report, busy ? "Robię raport…" : "Wyślij raport");
        report.setEnabled(!busy);
        set(sent, busy ? Reporter.stage : !made ? "" : copied ? "Raport skopiowany. Wklej go w rozmowie z Claude'em."
                : "Raport gotowy, ale nie zmieścił się w schowku. Wyślij go przyciskiem niżej.");
        sent.setVisibility(sent.length() == 0 ? View.GONE : View.VISIBLE);
        resend.setVisibility(made && !busy ? View.VISIBLE : View.GONE);
    }

    private boolean copy(String s) {
        try {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Raport z Chłodnika", s));
            return true;
        } catch (RuntimeException e) { // np. tekst za długi dla systemu
            return false;
        }
    }

    private void share(Reporter.Result r) {
        if (r == null || r.text.isEmpty()) return;
        open(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Raport z Chłodnika").putExtra(Intent.EXTRA_TEXT, r.text), "Wyślij raport"));
    }

    // --- drobiazgi ---

    private void open(Intent... tries) {
        for (Intent i : tries) try {
            startActivity(i);
            return;
        } catch (RuntimeException ignored) { }
        toast("Nie udało się otworzyć tego ekranu");
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
