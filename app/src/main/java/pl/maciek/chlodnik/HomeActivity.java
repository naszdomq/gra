package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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

import pl.maciek.chlodnik.core.Diagnoser;

/** Ekran startowy: temperatura i zawsze tylko jedna rzecz do zrobienia. */
public class HomeActivity extends Activity {
    private static final int CHECK = 0, INTRO = 1, WIFI = 2, DEV = 3, NOTES = 4, PAIR = 5, LINKING = 6, START = 7, HEAL = 8, DONE = 9;

    /** Statyczne, bo praca w tle trwa dalej, gdy system odtworzy ekran od nowa. */
    private static boolean starting, coolBusy;
    private static String startError = "";
    private static long pairAt;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Ui k;
    private TextView temp, state, step, title, text, again, back;
    private ProgressBar spinner;
    private Button main, second;
    private double degrees;
    private boolean wizard, repair, known, resumed;
    private int waited;

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            showTemp(i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            ui.postDelayed(this, 1000);
            if (!known && ++waited > 5) known = true; // wątek roboczy bywa zajęty, nie każemy czekać bez końca
            update();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        if (b != null) {
            wizard = b.getBoolean("wizard");
            repair = b.getBoolean("repair");
        } else if ((getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) fromNote(getIntent());
        LinearLayout page = k.column();
        page.setPadding(k.dp(24), k.dp(32), k.dp(24), k.dp(12));
        page.setGravity(Gravity.CENTER_HORIZONTAL);

        temp = k.text("", 72, Ui.COLD, true);
        // Cyfry są już ogromne, więc rosną z czcionką tylko do granicy szerokości ekranu.
        temp.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 92 * Math.min(1.2f, getResources().getConfiguration().fontScale));
        temp.setGravity(Gravity.CENTER);
        temp.setSingleLine(true);
        page.addView(temp, k.gap(0));
        state = k.text("", 18, Ui.DIM, false);
        state.setGravity(Gravity.CENTER);
        page.addView(state, k.gap(0));

        page.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));

        step = k.text("", 15, Ui.PINK, true);
        step.setGravity(Gravity.CENTER);
        page.addView(step, k.gap(32));
        title = k.text("", 24, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setAccessibilityHeading(true);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(title, k.gap(6));
        text = k.text("", 17, Ui.DIM, false);
        text.setGravity(Gravity.CENTER);
        text.setLineSpacing(0, 1.15f);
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
        back = link("Cofnij łatkę", v -> open(new Intent(this, HealActivity.class).putExtra("undo", true)));
        page.addView(back, k.gap(4));
        page.addView(link("Zaawansowane", v -> open(new Intent(this, MainActivity.class))), k.gap(16));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(Ui.BG);
        scroll.addView(page);
        setContentView(scroll);
    }

    /** Powiadomienie „Połączone” obiecuje, że stuknięcie zacznie leczenie. */
    private void fromNote(Intent i) { if (i.getBooleanExtra("heal", false)) wizard = true; }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        fromNote(i);
    }

    private TextView link(String s, View.OnClickListener l) {
        Button t = k.button(s, false, l);
        t.setTextSize(15);
        t.setTextColor(Ui.DIM);
        t.setBackground(getDrawable(R.drawable.h_link));
        return t;
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putBoolean("wizard", wizard);
        b.putBoolean("repair", repair);
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        Context app = getApplicationContext();
        boolean cooling = Cool.active(this);
        // To samo, co robi MainActivity: strażnik ma działać, a zaległe ustawienia mają wrócić.
        if (cooling || Engine.prefs(this).getBoolean("watch", false) || Engine.prefs(this).getBoolean("saver", false)) try {
            WatchService.start(this);
        } catch (RuntimeException ignored) { }
        if (!cooling && !RecordService.running && Restore.pending(this)) Link.WORK.execute(() -> { if (!Cool.active(app)) Restore.all(app); });
        waited = 0;
        known = Link.ready;
        Link.refresh(this, () -> {
            known = true;
            if (!isDestroyed()) update();
        });
        Link.auto(this, () -> { if (!isDestroyed()) update(); });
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
        set(state, t >= Diagnoser.HOT ? "Bateria jest gorąca" : t >= Diagnoser.WARM ? "Bateria jest za ciepła" : "Temperatura baterii w normie");
    }

    // --- co teraz ---

    private int now(String note) {
        if (Link.ready) return Patch.applied(this) ? DONE : HEAL;
        if (starting || note.startsWith("Łączę")) return LINKING;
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
        if (wizard && Link.ready && resumed) {
            getSystemService(NotificationManager.class).cancel(4); // „Połączone” już nieaktualne
            wizard = false; // tylko raz: powrót z naprawy nie może otworzyć jej ponownie
            if (s == HEAL) open(new Intent(this, HealActivity.class));
        }
        draw(s, note);
    }

    private void draw(int s, String note) {
        back.setVisibility(s == DONE && !Patch.running() && !coolBusy ? View.VISIBLE : View.GONE);
        if ((s == HEAL || s == DONE) && Patch.running()) { // ktoś wyszedł z ekranu leczenia, a praca trwa
            show("", "Leczę telefon…", Patch.stage(), true);
            button("Pokaż postęp", v -> open(new Intent(this, HealActivity.class)));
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
                show("", "Telefon się grzeje?", "Znajdę apki, które męczą telefon w tle, i ograniczę je na stałe. Nadam sobie też potrzebny dostęp do użycia i pracy w tle. Powiadomienia z ograniczonych apek mogą się spóźniać, a wszystko cofniesz jednym przyciskiem.\n\nAndroid wymaga najpierw jednorazowego połączenia: 3 kroki.", false);
                button("Ulecz telefon", v -> {
                    wizard = true;
                    askNotes();
                    update();
                });
                break;
            case WIFI:
                show(of, "Połącz się z Wi-Fi", "Wystarczy hotspot z innego telefonu na 2 minuty. Internet nie jest potrzebny, a potem wracasz na LTE.", false);
                button("Otwórz Wi-Fi", v -> open(new Intent(Settings.Panel.ACTION_WIFI), new Intent(Settings.ACTION_WIFI_SETTINGS)));
                break;
            case DEV:
                show(paired ? "" : "Krok 2 z 3", "Włącz opcje programisty", "Wejdź w „Wersja” i stuknij 7 razy w „Numer kompilacji”. Telefon może poprosić o PIN. Potem wróć tutaj.", false);
                button("Otwórz informacje o telefonie", v -> open(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), new Intent(Settings.ACTION_SETTINGS)));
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
                show("", "Łączę…", "To potrwa do 40 sekund. Nie wyłączaj Wi-Fi.", true);
                button(null, null);
                break;
            case START:
                show("Ostatni krok", patched ? "Uruchom pełny dostęp" : "Uruchom Chłodnika", !startError.isEmpty() ? startError
                        : patched ? "Zapisanych zmian: " + Patch.count(this) + ". Pełny dostęp wyłącza się po restarcie telefonu, a bez niego nie mogę ich pilnować."
                        : "Telefon jest już sparowany, kod nie będzie potrzebny. Bez uruchomienia Android nie pozwala apce niczego naprawić.", false);
                button("Uruchom", v -> start());
                break;
            case HEAL:
                show("", "Wszystko gotowe", "Ograniczę w tle apki, które męczą telefon lub leżą nieużywane. Ich powiadomienia mogą się spóźniać. Wszystko cofniesz jednym przyciskiem.", false);
                button("Ulecz telefon", v -> open(new Intent(this, HealActivity.class)));
                break;
            default:
                show("", Patch.count(this) == 0 ? "Sprawdziłem telefon, nie było czego zmieniać" : "Łatka działa. Zmian: " + Patch.count(this) + ".", coolBusy ? "Chwila, zmieniam ustawienia…" : cooling ? progress() : summary(), coolBusy);
                button(coolBusy ? null : cooling ? "Zakończ chłodzenie" : "Schłodź teraz", v -> cool(!cooling));
        }
        if (s == DONE) {
            side("Sprawdź i popraw ponownie", v -> open(new Intent(this, HealActivity.class)));
        } else if (s == START && !startError.isEmpty() && !cooling) {
            side("Otwórz debugowanie", v -> debugging()); // błąd każe je włączyć, więc musi być jak tam wejść
        } else if (s != CHECK && s != LINKING && !coolBusy && (patched || cooling)) {
            side(cooling ? "Zakończ chłodzenie" : "Schłodź teraz", v -> cool(!cooling));
        } else side(null, null);
        again.setVisibility(s == START && !startError.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void show(String kicker, String head, String body, boolean wait) {
        set(step, kicker);
        step.setVisibility(kicker.isEmpty() ? View.GONE : View.VISIBLE);
        set(title, head);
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
                err = "Nie udało się. Włącz „Debugowanie bezprzewodowe” w opcjach programisty i naciśnij „Uruchom” jeszcze raz.";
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
        StringBuilder s = new StringBuilder((MainActivity.changed(Cool.steps(this)) ? "Chłodzę: " : "Mierzę: ") + Ui.deg(Cool.startTemp(this)) + " → " + Ui.deg(degrees) + ", "
                + Math.max(0, (System.currentTimeMillis() - Cool.since(this)) / 60_000) + " min.");
        for (String x : Cool.steps(this)) s.append("\n• ").append(x);
        return s.toString();
    }

    private String summary() {
        long since = Cool.since(this), end = Cool.endedAt(this);
        if (since == 0 || end < since || System.currentTimeMillis() - end > 30 * 60_000L) return "Gdy telefon się nagrzeje, naciśnij „Schłodź teraz”.";
        return "Koniec chłodzenia: " + Ui.deg(Cool.startTemp(this)) + " → " + Ui.deg(Cool.endTemp(this)) + " w " + Math.max(1, (end - since) / 60_000) + " min."
                + (Restore.pending(this) ? " Część ustawień jeszcze przywracam." : "");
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
