package pl.maciek.chlodnik;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Diagnoser;
import pl.maciek.chlodnik.core.Thermal;

public class MainActivity extends Activity {
    private static final int NOW = 0, WHO = 1, GAME = 2, MORE = 3;
    /** Zgody w kolejności pytania. */
    private static final int USAGE = 0, BATTERY = 1, NOTES = 2, VPN = 3, REQUEST = 20;
    private static final String[] TABS = {"Teraz", "Winowajcy", "Gra", "Więcej"},
            HEADS = {"", "Kto grzeje telefon", "Granie", "Ustawienia i dostęp"};
    private static final int[] ICONS = {R.drawable.ic_tab_now, R.drawable.ic_tab_who, R.drawable.ic_tab_game, R.drawable.ic_tab_more};
    private static final String HINT = "Jeśli przełącznik jest szary: Informacje o apce Chłodnik → trzy kropki → Zezwól na ustawienia z ograniczeniami.";
    private static final String[] SURE = {"", "Pierwszy ślad", "Powtarza się", "Mocny trop"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TextView[] tabs = new TextView[4];
    private Ui k;
    private LinearLayout big, small, body;
    private TextView temp, state, soon, head, mini, coolLine;
    private View sessionCard;
    private ScrollView scroll;
    private int tab;
    private double degrees;
    private boolean busy, coolJob, checksOpen, coolShown, loading;
    private String busyText = "", coolNote = "", linkError = "", shown = "";
    private Detective.Report box;
    private List<String> day = new ArrayList<>();
    /** Pakiet i nazwa; null = jeszcze szukam. */
    private List<String[]> games;
    private Thermal.Report heat;
    private long heatAt, notesAt;
    /** Zgoda, o którą właśnie pytam, albo -1. askAll = po niej pytaj o następne. */
    private int asking = -1;
    private boolean askAll;

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            showTemp(i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        }
    };

    /** Chłodzenie, nagranie i badanie może zmienić też strażnik, więc co chwilę porównujemy stan. */
    private final Runnable watchState = new Runnable() {
        @Override public void run() {
            ui.postDelayed(this, 3000);
            if (!key().equals(shown)) render(); else coolLine();
            if (System.currentTimeMillis() - heatAt > 60_000) loadHeat();
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        k = new Ui(this);
        if (b != null) {
            tab = b.getInt("tab");
            checksOpen = b.getBoolean("checks");
            asking = b.getInt("asking", -1);
            askAll = b.getBoolean("askAll");
        }
        LinearLayout page = k.column();
        page.setPadding(k.dp(20), k.dp(24), k.dp(20), k.dp(32));
        big = k.column();
        temp = k.text("", 72, Ui.COLD, true);
        state = k.text("", 17, Ui.DIM, false);
        big.addView(temp);
        big.addView(state);
        soon = k.text("", 15, Ui.TEXT, false);
        soon.setVisibility(View.GONE);
        big.addView(soon, k.gap(4));
        small = new LinearLayout(this);
        small.setGravity(Gravity.CENTER_VERTICAL);
        head = k.text("", 26, Ui.TEXT, true);
        head.setAccessibilityHeading(true);
        mini = k.text("", 20, Ui.COLD, true);
        small.addView(head, new LinearLayout.LayoutParams(0, -2, 1));
        small.addView(mini);
        body = k.column();
        page.addView(big);
        page.addView(small);
        page.addView(body);
        scroll = new ScrollView(this);
        scroll.addView(page);

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(Ui.CARD);
        for (int i = 0; i < 4; i++) {
            int n = i;
            tabs[i] = k.tab(TABS[i], ICONS[i], v -> select(n));
            bar.addView(tabs[i], new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout root = k.column();
        root.setFitsSystemWindows(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(bar);
        setContentView(root);
        getWindow().setNavigationBarColor(Ui.CARD);
        if (b == null && Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("tab", tab);
        b.putBoolean("checks", checksOpen);
        b.putInt("asking", asking);
        b.putBoolean("askAll", askAll);
    }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean cooling = Cool.active(this);
        // Podczas chłodzenia strażnik pilnuje, kiedy je zakończyć.
        if (cooling || Engine.prefs(this).getBoolean("watch", false) || Engine.prefs(this).getBoolean("saver", false)) guard();
        if (!cooling && !RecordService.running && Restore.pending(this)) restore();
        render();
        ui.postDelayed(watchState, 3000);
        Link.auto(this, () -> { if (!isDestroyed()) render(); });
        findGames();
        loadHeat();
        if (tab == WHO) loadBox();
    }

    private void restore() {
        Context app = getApplicationContext();
        Link.WORK.execute(() -> { if (!Cool.active(app)) Restore.all(app); }); // strażnik mógł właśnie zacząć chłodzić
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(watchState);
        unregisterReceiver(battery);
        super.onStop();
    }

    private void showTemp(double t) {
        degrees = t;
        temp.setText(Ui.deg(t));
        temp.setTextColor(Ui.heat(t));
        temp.setContentDescription("Bateria ma " + Ui.deg(t));
        mini.setText(Ui.deg(t));
        mini.setTextColor(Ui.heat(t));
        mini.setContentDescription("Bateria ma " + Ui.deg(t));
        state.setText(t >= Diagnoser.HOT ? "Bateria jest gorąca" : t >= Diagnoser.WARM ? "Bateria jest za ciepła" : "Temperatura baterii w normie");
        coolLine();
    }

    private void select(int n) {
        tab = n;
        render();
        scroll.scrollTo(0, 0);
        if (n == WHO) loadBox();
    }

    // --- praca w tle ---

    private interface Job { void run(Engine.Done d); }

    /** Badania i naprawy pokazują wynik w zakładce Teraz. stay = zostań tutaj, wynik tylko w dymku. */
    private void work(String label, boolean stay, Job j) {
        if (!begin(label, false)) return;
        if (!stay) select(NOW);
        j.run(r -> {
            busy = false;
            if (isDestroyed()) return;
            render();
            if (!stay) scroll.smoothScrollTo(0, 0);
            else if (r != null && !r.note.isEmpty()) toast(r.note);
        });
    }

    private boolean begin(String label, boolean cool) {
        if (busy) {
            toast("Chwila, kończę poprzednią czynność");
            return false;
        }
        busy = true;
        coolJob = cool;
        busyText = label;
        render();
        return true;
    }

    private void cool(boolean on) {
        if (!begin(on ? "Chłodzę telefon…" : "Przywracam ustawienia…", true)) return;
        coolNote = "";
        Runnable done = () -> {
            busy = false;
            if (isDestroyed()) return;
            if (!on) coolNote = ended();
            if (Engine.last != null) Engine.last.note = ""; // stary komunikat już nie jest prawdą
            coolShown = false; // podsumowanie już jest gotowe
            render();
            scroll.smoothScrollTo(0, 0);
        };
        if (on) Cool.start(this, done); else Cool.stop(this, done);
    }

    private String ended() {
        long min = Math.max(1, (Cool.endedAt(this) - Cool.since(this)) / 60_000);
        String back = RecordService.running ? "Jasność wróci po zakończeniu gry lub nagrania."
                : Restore.pending(this) || Engine.prefs(this).getBoolean("saver", false)
                ? "Części ustawień jeszcze nie przywróciłem. Zrobię to, gdy wróci pełny dostęp."
                : changed(Cool.steps(this)) ? "Ustawienia wróciły do poprzednich." : "Niczego nie zmieniałem, więc nie było czego cofać.";
        return "Koniec chłodzenia. " + Ui.deg(Cool.startTemp(this)) + " → " + Ui.deg(Cool.endTemp(this)) + " w " + min + " min. " + back;
    }

    private void loadBox() {
        if (loading) return;
        loading = true;
        Context app = getApplicationContext();
        BlackBox.load(app, r -> {
            loading = false;
            box = r;
            if (!isDestroyed() && tab == WHO) render();
        });
        new Thread(() -> {
            List<String> l;
            try { l = Usage.suspects(app); } catch (RuntimeException e) { return; }
            ui.post(() -> {
                if (isDestroyed() || l.equals(day)) return;
                day = l;
                if (tab == WHO) render();
            });
        }).start();
    }

    private void loadHeat() {
        heatAt = System.currentTimeMillis();
        BlackBox.thermal(getApplicationContext(), r -> {
            if (isDestroyed() || r == null) return;
            boolean changed = heat == null || !text(heat.body).equals(text(r.body)) || !text(heat.gain).equals(text(r.gain));
            heat = r;
            soon.setText(text(r.forecast));
            soon.setVisibility(text(r.forecast).isEmpty() ? View.GONE : View.VISIBLE);
            if (tab == WHO && changed) render();
        });
    }

    private static String text(String s) { return s == null ? "" : s; }

    private void findGames() {
        Context app = getApplicationContext();
        new Thread(() -> {
            List<String[]> l = new ArrayList<>();
            for (ApplicationInfo a : app.getPackageManager().getInstalledApplications(0))
                if ((a.category == ApplicationInfo.CATEGORY_GAME || a.packageName.startsWith("com.riotgames."))
                        && app.getPackageManager().getLaunchIntentForPackage(a.packageName) != null)
                    l.add(new String[]{a.packageName, Engine.label(app, a.packageName)});
            ui.post(() -> {
                games = l;
                if (!isDestroyed() && tab == GAME) render();
            });
        }).start();
    }

    // --- rysowanie ---

    private String key() {
        return Cool.active(this) + "|" + Cool.steps(this).size() + "|" + RecordService.running + "|" + RecordService.gameLabel + "|" + Link.ready
                + "|" + System.identityHashCode(Engine.last) + "|" + Autopilot.on(this) + "|" + Shield.running();
    }

    private void render() {
        shown = key();
        boolean cooling = Cool.active(this);
        if (coolShown && !cooling && !busy) coolNote = ended(); // strażnik zakończył sam
        if (cooling && !coolShown) coolNote = "";
        coolShown = cooling;
        coolLine = null;
        sessionCard = null;
        big.setVisibility(tab == NOW ? View.VISIBLE : View.GONE);
        small.setVisibility(tab == NOW ? View.GONE : View.VISIBLE);
        head.setText(HEADS[tab]);
        for (int i = 0; i < 4; i++) Ui.select(tabs[i], i == tab);
        body.removeAllViews();
        if (busy && tab != NOW) body.addView(k.text(busyText, 15, Ui.WARM, false), k.gap(10));
        if (tab == NOW) now(cooling); else if (tab == WHO) who(); else if (tab == GAME) game(); else more();
    }

    private LinearLayout card(int border) {
        LinearLayout l = k.card(border);
        body.addView(l, k.gap(14));
        return l;
    }

    // --- Teraz ---

    private void now(boolean cooling) {
        Engine.Report r = Engine.last;
        if (cooling) coolCard();
        else {
            Button b = k.button(busy && coolJob ? busyText : "Schłodź teraz", true, v -> cool(true));
            off(b);
            body.addView(b, k.gap(20));
        }
        Button s = k.button(busy && !coolJob ? busyText : r == null ? "Znajdź przyczynę" : "Sprawdź ponownie", false,
                v -> work(Link.ready ? "Badam telefon, ok. 15 s…" : "Sprawdzam podstawy…", false, d -> Engine.check(this, false, d)));
        off(s);
        body.addView(s, k.gap(cooling ? 14 : 8));
        if (!cooling && !coolNote.isEmpty()) card(Ui.COLD).addView(k.text(coolNote, 16, Ui.TEXT, false));
        autopilot();
        LinearLayout hid = card(0);
        hid.addView(k.text("Ukryte metody", 18, Ui.TEXT, true));
        hid.addView(k.text("Chłodzą bez ściemniania i bez obcinania klatek. Mierzę w watach, które działają na Twoim telefonie.", 15, Ui.DIM, false), k.gap(4));
        hid.addView(k.button("Otwórz ukryte metody", false, v -> startActivity(new Intent(this, MethodsActivity.class))), k.gap(12));
        // Czarną skrzynkę włącza autopilot, a bez niego przełącznik w zakładce Winowajcy.
        if (!Autopilot.on(this) && Engine.prefs(this).getBoolean("watch", false) && !Usage.granted(this)) {
            LinearLayout w = card(Ui.COLD);
            w.addView(k.text("Pokaż mi, która apka jest na ekranie", 18, Ui.TEXT, true));
            w.addView(k.text("Bez tej zgody czarna skrzynka zapisuje temperaturę, ale nie wie, czego wtedy używasz.", 15, Ui.DIM, false), k.gap(4));
            w.addView(k.button("Zezwól na dostęp do użycia", false, v -> allow(Settings.ACTION_USAGE_ACCESS_SETTINGS, false)), k.gap(12));
        }
        if (r == null || r.env == null) return;

        boolean ready = Link.ready;
        long age = (System.currentTimeMillis() - r.time) / 60_000;
        if (age >= 5) body.addView(k.text("Wynik sprzed " + age + " min. Sprawdź ponownie.", 14, Ui.WARM, false), k.gap(14));
        if (!r.env.measured) {
            LinearLayout q = card(Ui.WARM);
            q.addView(k.text("To tylko podstawy, apek nie zmierzyłem", 18, Ui.TEXT, true));
            q.addView(k.text("Bez pełnego dostępu Android tego nie pokazuje. Dokładniej sprawdzisz testem 5 minut albo nagraniem w zakładce Winowajcy. Oba działają na LTE.", 15, Ui.DIM, false), k.gap(4));
        }
        if (!r.note.isEmpty()) card(Ui.COLD).addView(k.text(r.note, 16, Ui.TEXT, false));
        if (r.causes.isEmpty()) {
            LinearLayout c = card(0);
            c.addView(k.text(r.env.measured ? "Nic teraz nie grzeje telefonu" : "Nie widzę przyczyny", 19, Ui.TEXT, true));
            if (r.env.measured) c.addView(k.text("Sprawdź w chwili, gdy telefon jest ciepły, albo włącz czarną skrzynkę w zakładce Winowajcy.", 15, Ui.DIM, false), k.gap(4));
        }
        for (int i = 0; i < Math.min(4, r.causes.size()); i++) cause(r.causes.get(i), i == 0, ready, r.env.measured);
        if (!r.apps.isEmpty()) {
            LinearLayout c = card(0);
            c.addView(k.text("Co pracuje teraz", 17, Ui.TEXT, true));
            c.addView(k.text("100% to jeden pełny rdzeń procesora", 13, Ui.DIM, false));
            for (int i = 0; i < Math.min(6, r.apps.size()); i++) {
                Diagnoser.App a = r.apps.get(i);
                c.addView(k.text(Math.round(a.cpu) + "%   " + a.label + (a.foreground ? " (na ekranie)" : ""), 15, Ui.TEXT, false), k.gap(6));
            }
        }
        checks(r);
    }

    private void autopilot() {
        boolean on = Autopilot.on(this);
        LinearLayout c = card(on ? Ui.COLD : Ui.PINK);
        c.addView(k.text(on ? "Autopilot działa" : "Autopilot", 20, Ui.TEXT, true));
        if (!on) {
            c.addView(k.text("Jeden przełącznik: sam szuka winnych, pilnuje temperatury, wykrywa gry i odcina zbędne apki.", 15, Ui.DIM, false), k.gap(4));
            c.addView(k.button("Włącz autopilota", true, v -> {
                Autopilot.set(this, true);
                render();
                askAll = true;
                ask(USAGE);
            }), k.gap(12));
            return;
        }
        boolean guard = Engine.prefs(this).getBoolean("watch", false);
        if (!guard) part(c, "-Strażnik jest wyłączony w zakładce Winowajcy, więc autopilot niczego teraz nie pilnuje");
        // Pytanie o tarczę rozłączyłoby cudzy VPN, więc przy nim nie sprawdzam jej stanu.
        else if (vpnBusy() && !Link.ready) part(c, "-Działa inny VPN, więc nie odcinam internetu zbędnym apkom. Reszta autopilota pracuje");
        else for (String s : Autopilot.parts(this)) part(c, s);
        if (needs(BATTERY)) part(c, "-Android może mnie uśpić: brakuje zgody na pracę w tle");
        if (needs(NOTES)) part(c, "-Nie zobaczysz ostrzeżeń: brakuje zgody na powiadomienia");
        if (!guard) c.addView(k.button("Włącz strażnika", true, v -> {
            Engine.prefs(this).edit().putBoolean("watch", true).apply();
            guard();
            render();
        }), k.gap(12));
        else if (wantsVpn() || needs(USAGE) || needs(BATTERY) || needs(NOTES)) c.addView(k.button("Uzupełnij zgody", true, v -> {
            askAll = true;
            ask(USAGE);
        }), k.gap(12));
        c.addView(k.button("Wyłącz autopilota", false, v -> {
            Autopilot.set(this, false);
            render();
        }), k.gap(8));
    }

    private void part(LinearLayout c, String s) {
        if (s.length() < 2) return;
        boolean ok = s.charAt(0) == '+';
        TextView t = k.text((ok ? "✓  " : "!  ") + s.substring(1), 15, ok ? Ui.TEXT : Ui.WARM, false);
        t.setContentDescription((ok ? "Działa. " : "Uwaga. ") + s.substring(1));
        c.addView(t, k.gap(8));
    }

    // --- zgody po kolei ---

    /** Czy VPN trzyma teraz inna apka. */
    private boolean vpnBusy() {
        if (Shield.running()) return false;
        ConnectivityManager m = getSystemService(ConnectivityManager.class);
        for (Network n : m.getAllNetworks()) {
            NetworkCapabilities x = m.getNetworkCapabilities(n);
            if (x != null && x.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }

    /** Pytam sam najwyżej raz, a w grach z pełnym dostępem VPN w ogóle nie jest potrzebny. */
    private boolean wantsVpn() {
        return needs(VPN) && !refused() && (!Link.ready || Engine.prefs(this).getBoolean("shield_sleep", false));
    }

    private boolean refused() { return Engine.prefs(this).getBoolean("vpn_no", false); }

    private boolean needs(int n) {
        switch (n) {
            case VPN: return !vpnBusy() && !Shield.allowed(this);
            case USAGE: return !Usage.granted(this);
            case BATTERY: return !getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
            default: return Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED;
        }
    }

    /** Pyta o pierwszą brakującą zgodę od n. Każdą można pominąć. */
    private void ask(int n) {
        while (n <= VPN && !(askAll && n == VPN ? wantsVpn() : needs(n))) n = askAll ? n + 1 : VPN + 1;
        if (n > VPN) {
            asking = -1;
            askAll = false;
            render();
            return;
        }
        int step = n;
        String[] title = {"Dostęp do użycia", "Praca w tle", "Powiadomienia", "Tarcza bez Wi-Fi"}, why = {
                "Na liście znajdź Chłodnik i włącz dostęp. Dzięki temu wiem, która apka jest na ekranie i kiedy grasz.\n\n" + HINT,
                "Pozwól mi działać w tle, żeby Android nie wyłączył pilnowania temperatury.",
                "Dam znać, gdy telefon się przegrzewa.",
                "Android zapyta o połączenie VPN. To tarcza w samym telefonie: odcina internet zbędnym apkom i nigdzie nie wysyła ruchu. Jeśli telefon ją blokuje, pomiń. Reszta działa bez niej."};
        new AlertDialog.Builder(this).setTitle(title[n]).setMessage(why[n])
                .setPositiveButton("Dalej", (d, i) -> request(step))
                .setNegativeButton("Pomiń", (d, i) -> next(step))
                .setOnCancelListener(d -> next(step)).show();
    }

    private void next(int n) {
        // Odmowa albo blokada systemu: więcej sam o VPN nie pytam.
        if (n == VPN && needs(VPN)) Engine.prefs(this).edit().putBoolean("vpn_no", true).apply();
        asking = -1;
        if (askAll) ask(n + 1); else render();
    }

    private void request(int n) {
        asking = n;
        if (n == NOTES) {
            notesAt = System.currentTimeMillis();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQUEST + NOTES);
            return;
        }
        Intent i = n == VPN ? Shield.ask(this) : n == USAGE ? new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                : new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
        if (i == null) next(n); else openFor(i, n);
    }

    private void openFor(Intent i, int n) {
        try {
            startActivityForResult(i, REQUEST + n);
        } catch (RuntimeException e) { // także ActivityNotFoundException: tego okna nie ma w tym telefonie
            toast("Ten telefon nie otwiera tego ekranu");
            next(n);
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        int n = code - REQUEST;
        if (n >= USAGE && n <= VPN && asking == n) ui.post(() -> { if (!isDestroyed()) next(n); });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code != REQUEST + NOTES || asking != NOTES) return;
        // Po dwóch odmowach Android nie pokazuje już okna i odpowiada od razu. Zostają ustawienia.
        if (needs(NOTES) && System.currentTimeMillis() - notesAt < 400)
            openFor(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()), NOTES);
        else next(NOTES);
    }

    private void askShield() {
        askAll = false;
        ask(VPN);
    }

    private void off(Button b) {
        if (!busy) return;
        b.setEnabled(false);
        b.setAlpha(0.6f);
    }

    /** Wyjątki od tarczy i ciszy radiowej, także w grze. */
    private void keepOnline() {
        Context app = getApplicationContext();
        new Thread(() -> {
            java.util.Set<String> keep = new java.util.HashSet<>(Engine.prefs(app).getStringSet("shield_keep", new java.util.HashSet<>()));
            java.util.Set<String> all = new java.util.HashSet<>(Tweaks.candidates(app, new java.util.HashSet<>()));
            all.addAll(keep);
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
                new android.app.AlertDialog.Builder(this).setTitle("Zostają w sieci")
                        .setMultiChoiceItems(names, on, (d, i, yes) -> { if (yes) keep.add(l.get(i)[0]); else keep.remove(l.get(i)[0]); })
                        .setPositiveButton("Zapisz", (d, w) -> Engine.prefs(app).edit().putStringSet("shield_keep", keep).apply())
                        .setNegativeButton("Anuluj", null).show();
            });
        }).start();
    }

    /** Czy chłodzenie coś zmieniło, czy ma tylko rady dla użytkownika. Teksty rad są w Cool. */
    static boolean changed(List<String> steps) {
        for (String s : steps) if (!s.startsWith("Odłącz ładowarkę") && !s.startsWith("Masz słaby zasięg") && !s.startsWith("Bez zgód")) return true;
        return false;
    }

    private void coolCard() {
        LinearLayout c = card(Ui.COLD);
        List<String> steps = Cool.steps(this);
        boolean real = steps.isEmpty() || changed(steps);
        c.addView(k.text(real ? "Chłodzenie trwa" : "Nic nie zmieniłem, tylko mierzę", 19, Ui.TEXT, true));
        coolLine = k.text("", 17, Ui.COLD, true);
        c.addView(coolLine, k.gap(4));
        coolLine();
        if (steps.isEmpty()) {
            c.addView(k.text("Zmieniam ustawienia, to potrwa chwilę.", 15, Ui.DIM, false), k.gap(8));
        }
        for (String s : steps) c.addView(k.text(s, 15, Ui.TEXT, false), k.gap(8));
        if (real) c.addView(k.text("Ustawienia przywrócę, gdy telefon ostygnie, najpóźniej po około 25 minutach.", 13, Ui.DIM, false), k.gap(10));
        Button b = k.button("Zakończ chłodzenie", true, v -> cool(false));
        off(b);
        c.addView(b, k.gap(12));
    }

    private void coolLine() {
        if (coolLine == null || !Cool.active(this)) return;
        String s = Ui.deg(Cool.startTemp(this)) + " → " + Ui.deg(degrees) + ", " + Math.max(0, (System.currentTimeMillis() - Cool.since(this)) / 60_000) + " min";
        if (!s.contentEquals(coolLine.getText())) coolLine.setText(s);
    }

    private void checks(Engine.Report r) {
        if (r.checks.isEmpty()) return;
        LinearLayout u = card(0);
        int bad = 0;
        for (Diagnoser.Check x : r.checks) if (x.state == 0) bad++;
        u.addView(k.expander("Wszystko, co sprawdziłem", checksOpen, v -> { checksOpen = !checksOpen; render(); }));
        u.addView(k.text("Pozycje: " + r.checks.size() + ", do uwagi: " + bad, 13, Ui.DIM, false));
        if (checksOpen) for (Diagnoser.Check x : r.checks) {
            TextView t = k.text((x.state == 1 ? "✓  " : x.state == 0 ? "!  " : "–  ") + x.name + ": " + x.value, 15,
                    x.state == 0 ? Ui.WARM : x.state == 1 ? Ui.TEXT : Ui.DIM, false);
            t.setContentDescription((x.state == 1 ? "W porządku. " : x.state == 0 ? "Uwaga. " : "") + x.name + ": " + x.value);
            u.addView(t, k.gap(6));
        }
    }

    private void cause(Diagnoser.Cause x, boolean first, boolean ready, boolean measured) {
        LinearLayout c = card(first ? Ui.PINK : 0);
        if (first) c.addView(k.text(measured ? "Najbardziej prawdopodobna przyczyna" : "Możliwy trop", 13, Ui.PINK, true));
        c.addView(k.text(x.title, first ? 22 : 18, Ui.TEXT, true));
        c.addView(k.text(x.why, 15, Ui.DIM, false), k.gap(4));
        fix(c, x.fix, x.pkg, first, ready);
    }

    /** Przyciski naprawy, wspólne dla przyczyn z badania i podejrzanych z czarnej skrzynki. */
    private void fix(LinearLayout c, Diagnoser.Fix f, String pkg, boolean first, boolean ready) {
        if (f == null) return;
        switch (f) {
            case STOP:
            case RESTART_APP:
                if (pkg == null) break;
                if (!ready) {
                    c.addView(k.button("Otwórz ustawienia apki", first, v -> open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)))), k.gap(12));
                    c.addView(k.text("Tam naciśnij „Wymuś zatrzymanie”.", 13, Ui.DIM, false), k.gap(4));
                } else if (f == Diagnoser.Fix.RESTART_APP) {
                    c.addView(k.button("Uruchom przeglądarkę na nowo", first, v -> work("Uruchamiam na nowo i mierzę…", false, d -> Engine.fix(this, f, pkg, d))), k.gap(12));
                } else {
                    c.addView(k.button("Zatrzymaj", first, v -> work("Zatrzymuję i mierzę jeszcze raz…", false, d -> Engine.fix(this, f, pkg, d))), k.gap(12));
                    int n = Engine.prefs(this).getInt("n:" + pkg, 0);
                    c.addView(k.button(n >= 2 ? "Ogranicz na stałe (winna już " + n + " razy)" : "Ogranicz w tle na stałe", false,
                            v -> work("Ograniczam apkę…", false, d -> Engine.restrict(this, pkg, true, d))), k.gap(4));
                }
                break;
            case SAVER:
                if (ready) c.addView(k.button("Włącz tryb chłodzenia", first, v -> work("Włączam i mierzę jeszcze raz…", false, d -> Engine.fix(this, f, null, d))), k.gap(12));
                break;
            case WIFI:
                c.addView(k.button("Przełącz na Wi-Fi", first, v -> open(new Intent(Settings.Panel.ACTION_WIFI))), k.gap(12));
                break;
            case BRIGHTNESS:
                c.addView(k.button("Ustawienia ekranu", first, v -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS))), k.gap(12));
                break;
            case LOCATION:
                c.addView(k.button("Ustawienia lokalizacji", first, v -> open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))), k.gap(12));
                break;
            case HOTSPOT:
            case NETWORK:
                c.addView(k.button("Ustawienia sieci", first, v -> open(new Intent(Settings.ACTION_WIRELESS_SETTINGS))), k.gap(12));
                break;
            case BATTERY:
                c.addView(k.button("Ustawienia baterii", first, v -> open(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY))), k.gap(12));
                break;
            default:
        }
    }

    // --- Winowajcy ---

    private void who() {
        boolean watch = Engine.prefs(this).getBoolean("watch", false);
        if (box != null && Ui.Chart.any(box.temps)) {
            LinearLayout c = card(0);
            c.addView(k.text("Temperatura z 24 godzin", 17, Ui.TEXT, true));
            c.addView(new Ui.Chart(this, box.temps), k.gap(8));
            c.addView(k.text("Przerwa w linii to brak zapisu.", 13, Ui.DIM, false), k.gap(6));
        }
        if (box == null) card(0).addView(k.text("Czytam zapis czarnej skrzynki…", 15, Ui.DIM, false));
        else if (box.suspects.isEmpty()) {
            LinearLayout c = card(0);
            c.addView(k.text("Jeszcze nie mam podejrzanych", 19, Ui.TEXT, true));
            c.addView(k.text((watch ? "Używaj telefonu normalnie przez około dobę." : "Włącz czarną skrzynkę i używaj telefonu normalnie przez około dobę.")
                    + " Porównam chwile, w których się grzał, ze spokojnymi.", 15, Ui.DIM, false), k.gap(4));
            if (!box.status.isEmpty()) c.addView(k.text(box.status, 14, Ui.DIM, false), k.gap(8));
        } else {
            if (!box.status.isEmpty()) body.addView(k.text(box.status, 14, Ui.DIM, false), k.gap(14));
            for (int i = 0; i < box.suspects.size(); i++) suspect(box.suspects.get(i), i == 0);
        }

        if (heat != null && !text(heat.body).isEmpty()) {
            LinearLayout c = card(0);
            c.addView(k.text("Jak Twój telefon oddaje ciepło", 17, Ui.TEXT, true));
            c.addView(k.text(heat.body, 15, Ui.DIM, false), k.gap(4));
        }
        if (heat != null && !text(heat.gain).isEmpty()) {
            LinearLayout c = card(0);
            c.addView(k.text("Mniej grzania?", 17, Ui.TEXT, true));
            c.addView(k.text(heat.gain, 15, Ui.DIM, false), k.gap(4));
        }

        LinearLayout g = card(0);
        g.addView(k.toggle("Czarna skrzynka i strażnik", "watch", false, on -> {
            if (on) guardOn();
            else if (!Cool.active(this)) stopService(new Intent(this, WatchService.class)); // przy chłodzeniu usługa sama się zamknie
            ui.postDelayed(this::render, 400);
        }));
        g.addView(k.text("Zapisuje temperaturę i to, co wtedy działało. Od 39° sam szuka winnego. Zapis zostaje w telefonie.", 14, Ui.DIM, false), k.gap(2));

        LinearLayout lab = card(0);
        lab.addView(k.text("Sprawdź dokładniej, także na LTE", 19, Ui.TEXT, true));
        lab.addView(k.text("Test mierzy, ile prądu bierze ekran, sieć i reszta telefonu. Nagranie sprawdza zwykłe używanie, np. przeglądarkę.", 15, Ui.DIM, false), k.gap(4));
        lab.addView(k.button("Test 5 minut", false, v -> startActivity(new Intent(this, TestActivity.class))), k.gap(12));
        if (!RecordService.running) lab.addView(k.button("Nagrywaj, co grzeje", false, v -> {
            try {
                RecordService.start(this, null);
            } catch (RuntimeException e) {
                toast("Nie udało się zacząć nagrania. Spróbuj jeszcze raz");
            }
            ui.postDelayed(this::render, 500);
        }), k.gap(4));
        else if (RecordService.gameLabel == null) lab.addView(k.button("Zakończ nagranie", true, v -> stopRecord()), k.gap(4));
        if (!Usage.granted(this)) need(lab, "Zezwól na dostęp do użycia, żebym wiedział, która apka jest na ekranie i co działa w tle.", Settings.ACTION_USAGE_ACCESS_SETTINGS, false);

        String session = Engine.prefs(this).getString("session", ""), test = Engine.prefs(this).getString("test", "");
        if (!session.isEmpty() && !ofGame(session)) report("Raport z nagrania", session);
        if (!test.isEmpty()) report("Wynik testu 5 minut", test);

        Engine.Report r = Engine.last;
        if (r != null && r.env != null && r.env.measured && !r.usage.isEmpty()) {
            LinearLayout u = card(0);
            u.addView(k.text("Co zużyło prąd od ostatniego ładowania", 17, Ui.TEXT, true));
            u.addView(k.text("Szacunek Androida. Pokazuje też to, co grzało wcześniej.", 13, Ui.DIM, false));
            for (String x : r.usage) u.addView(k.text(x, 15, Ui.TEXT, false), k.gap(6));
        }
        if (!day.isEmpty()) {
            LinearLayout u = card(0);
            u.addView(k.text("Co działało w tle przez dobę", 17, Ui.TEXT, true));
            u.addView(k.text("To podejrzani, nie dowód. Nieużywaną apkę zatrzymaj w ustawieniach.", 13, Ui.DIM, false));
            for (String x : day) u.addView(k.text(x, 15, Ui.TEXT, false), k.gap(6));
            u.addView(k.button("Otwórz listę apek", false, v -> open(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))), k.gap(12));
        }
    }

    private static String sure(int c) { return SURE[Math.max(1, Math.min(3, c))]; }

    private void suspect(Detective.Suspect s, boolean first) {
        LinearLayout c = card(first ? Ui.PINK : 0);
        c.addView(k.text(sure(s.confidence), 13, s.confidence >= 3 ? Ui.PINK : s.confidence == 2 ? Ui.WARM : Ui.DIM, true));
        c.addView(k.text(s.title, first ? 22 : 18, Ui.TEXT, true));
        if (s.why != null && !s.why.isEmpty()) c.addView(k.text(s.why, 15, Ui.DIM, false), k.gap(4));
        if (s.advice != null && !s.advice.isEmpty()) c.addView(k.text(s.advice, 15, Ui.TEXT, false), k.gap(8));
        fix(c, s.fix, s.pkg, first, Link.ready);
    }

    private void guardOn() {
        guard();
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
            open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
    }

    /** RecordService dopisuje nazwę gry po dacie, w pierwszej linii. */
    private static boolean ofGame(String session) { return session.split("\n")[0].contains("  "); }

    private LinearLayout report(String title, String s) {
        String[] l = s.split("\n");
        LinearLayout c = card(Ui.COLD);
        c.addView(k.text(title, 19, Ui.TEXT, true));
        c.addView(k.text(l[0], 13, Ui.DIM, false));
        for (int i = 1; i < l.length; i++) if (l[i].length() > 1) {
            boolean w = l[i].startsWith("!");
            c.addView(k.text((w ? "!  " : "") + l[i].substring(1), 15, w ? Ui.WARM : Ui.TEXT, false), k.gap(8));
        }
        if (title.startsWith("Raport")) sessionCard = c;
        return c;
    }

    private void need(LinearLayout c, String why, String action, boolean pkg) {
        c.addView(k.text(why + " " + HINT, 14, Ui.WARM, false), k.gap(12));
        c.addView(k.button("Zezwól", false, v -> allow(action, pkg)), k.gap(6));
    }

    private void allow(String action, boolean pkg) {
        open(pkg ? new Intent(action, Uri.parse("package:" + getPackageName())) : new Intent(action));
    }

    private void stopRecord() {
        startService(new Intent(this, RecordService.class).putExtra("stop", true));
        waitForReport(20);
    }

    private void waitForReport(int left) {
        ui.postDelayed(() -> {
            if (isDestroyed()) return;
            if (RecordService.running && left > 0) { waitForReport(left - 1); return; }
            render();
            View c = sessionCard;
            if (c != null) scroll.post(() -> scroll.smoothScrollTo(0, body.getTop() + c.getTop() - k.dp(12)));
        }, 500);
    }

    // --- Gra ---

    private void game() {
        LinearLayout c = card(Ui.PINK);
        c.addView(k.text("Tryb gry", 22, Ui.TEXT, true));
        if (RecordService.running && RecordService.gameLabel != null) {
            c.addView(k.text("Trwa: " + RecordService.gameLabel, 16, Ui.TEXT, false), k.gap(4));
            c.addView(k.button("Zakończ i pokaż raport", true, v -> stopRecord()), k.gap(12));
        } else if (games == null) c.addView(k.text("Szukam gier…", 15, Ui.DIM, false), k.gap(4));
        else if (games.isEmpty()) c.addView(k.text("Nie widzę żadnej gry na tym telefonie.", 15, Ui.DIM, false), k.gap(4));
        else pick(c);
        shieldCard();
        String session = Engine.prefs(this).getString("session", "");
        if (!session.isEmpty() && ofGame(session)) report("Raport z gry", session);
    }

    private void shieldCard() {
        LinearLayout c = card(0);
        c.addView(k.toggle("Tarcza bez Wi-Fi", "shield_game", true, on -> {
            if (!on) Shield.drop(this, "gra");
            render();
            if (on && !Link.ready && !refused()) askShield();
        }));
        c.addView(k.text("W czasie gry odcina internet zbędnym apkom. Działa na LTE i bez pełnego dostępu. Po wyjściu z gry internet wraca wszystkim.", 15, Ui.DIM, false), k.gap(2));
        c.addView(k.text("Na górze ekranu zobaczysz kluczyk VPN. Tarcza nigdzie nie wysyła ruchu, tylko zatrzymuje go w telefonie. Nie działa razem z innym VPN-em.", 14, Ui.DIM, false), k.gap(8));
        if (!Engine.prefs(this).getBoolean("shield_game", true)) return;
        if (!Link.ready) shieldNeed(c); // z pełnym dostępem internet odcina moduł, bez VPN-u
        if (!Usage.granted(this)) need(c, "Tarcza w grze potrzebuje też dostępu do użycia, żeby wiedzieć, kiedy wychodzisz z gry.", Settings.ACTION_USAGE_ACCESS_SETTINGS, false);
    }

    private void shieldNeed(LinearLayout c) {
        if (vpnBusy()) c.addView(k.text("Teraz działa inny VPN, więc tarcza się nie włączy.", 14, Ui.WARM, false), k.gap(12));
        else if (needs(VPN)) {
            if (refused()) c.addView(k.text("Telefon nie dał zgody na VPN, więc tarcza nie działa.", 14, Ui.WARM, false), k.gap(12));
            c.addView(k.button("Zezwól na tarczę", false, v -> askShield()), k.gap(12));
        }
    }

    /** Te przełączniki działają tylko wtedy, gdy pracuje strażnik. */
    private void needGuard() {
        if (Engine.prefs(this).getBoolean("watch", false)) return;
        Engine.prefs(this).edit().putBoolean("watch", true).apply();
        guard();
    }

    /** System może odmówić startu usługi, gdy ekran właśnie znika. Strażnik ruszy przy następnym otwarciu. */
    private void guard() {
        try {
            WatchService.start(this);
        } catch (RuntimeException e) {
            android.util.Log.w("Chlodnik", "strażnik", e);
        }
    }

    private void pick(LinearLayout c) {
        String saved = Engine.prefs(this).getString("game", "");
        String[] g = null;
        for (String[] a : games) if (a[0].equals(saved)) g = a;
        if (g == null) for (String[] a : games) if (a[0].contains("wildrift")) g = a;
        if (g == null) g = games.get(0);
        String pkg = g[0];
        List<String[]> all = games;
        c.addView(k.text("Z pełnym dostępem zamyka tło i odcina internet zbędnym apkom, żeby telefon pracował tylko dla gry. Ostrzega przed przegrzaniem i po grze mówi, co grzało.", 15, Ui.DIM, false), k.gap(4));
        c.addView(k.button("Graj: " + g[1], true, v -> play(pkg)), k.gap(12));
        if (all.size() > 1) c.addView(k.button("Wybierz inną grę", false, v -> {
            String[] n = new String[all.size()];
            for (int i = 0; i < n.length; i++) n[i] = all.get(i)[1];
            new AlertDialog.Builder(this).setItems(n, (d, i) -> {
                Engine.prefs(this).edit().putString("game", all.get(i)[0]).apply();
                render();
            }).show();
        }), k.gap(4));
        if (Link.ready) {
            c.addView(k.toggle("60 klatek i 80% rozdzielczości", "strong", false, on -> { }), k.gap(12));
            c.addView(k.text("Chłodzi najmocniej. Używa trybu gier Androida i nie rusza plików gry, ale Riot nigdzie tego wprost nie zatwierdza. Najbezpieczniej ustawić to samo w opcjach gry.", 14, Ui.DIM, false));
        }
        if (Build.MANUFACTURER.equalsIgnoreCase("OnePlus")) {
            LinearLayout o = card(0);
            o.addView(k.text("Ustaw raz na OnePlusie", 17, Ui.TEXT, true));
            o.addView(k.text("Grasz pod kablem? Włącz Bateria → Ustawienia ładowania → Obejście baterii (nowszy OxygenOS 16). Prąd omija wtedy baterię, więc się nie grzeje od ładowania.\n\nW ustawieniach baterii wyłącz tryb wysokiej wydajności. Podnosi moc procesora bez przerwy.", 15, Ui.DIM, false), k.gap(4));
            o.addView(k.button("Ustawienia baterii", false, v -> open(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY))), k.gap(12));
        }
        if (Engine.prefs(this).getBoolean("dim", false) && !Settings.System.canWrite(this)) need(c, "Zezwól na zmianę ustawień, żebym mógł ściemniać ekran.", Settings.ACTION_MANAGE_WRITE_SETTINGS, true);
    }

    private void play(String g) {
        if (!begin("Przygotowuję grę…", false)) return;
        Context app = getApplicationContext();
        Link.WORK.execute(() -> {
            String err = RecordService.strong(app, g);
            ui.post(() -> {
                busy = false;
                if (!err.isEmpty()) toast(err);
                if (isDestroyed()) {
                    Link.WORK.execute(() -> Restore.guarded(app));
                    return;
                }
                try {
                    RecordService.start(this, g);
                } catch (RuntimeException e) { // użytkownik wyszedł z apki, zanim gra była gotowa
                    Link.WORK.execute(() -> Restore.guarded(app));
                    render();
                    return;
                }
                Intent i = getPackageManager().getLaunchIntentForPackage(g);
                if (i != null) open(i);
                render();
            });
        });
    }

    // --- Więcej ---

    private void more() {
        if (Link.ready) {
            LinearLayout c = card(Ui.COLD);
            c.addView(k.text("Pełny dostęp działa", 19, Ui.TEXT, true));
            c.addView(k.text("Mierzę każdą apkę i mogę zamykać te, które grzeją.", 15, Ui.DIM, false), k.gap(4));
            if (!Patch.applied(this)) c.addView(k.button("Przejdź do leczenia telefonu", true, v -> startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))), k.gap(12));
        } else setup();

        LinearLayout a = card(0);
        a.addView(k.toggle("Sam zamykaj winne apki w tle", "autofix", true, on -> { }));
        a.addView(k.text("Nie rusza telefonu, SMS-ów, budzika, muzyki, gier ani apki, której używasz. Wymaga pełnego dostępu i strażnika.", 14, Ui.DIM, false));
        a.addView(k.toggle("Ściemniaj też ekran", "dim", false, on -> render()), k.gap(12));
        a.addView(k.text("Dodatkowe chłodzenie w grze i przy „Schłodź teraz”. Domyślnie wyłączone.", 14, Ui.DIM, false), k.gap(2));
        a.addView(autocool(), k.gap(12));
        a.addView(k.text("Robi to samo co „Schłodź teraz” i potem przywraca ustawienia. Włącza też strażnika.", 14, Ui.DIM, false));

        boolean guard = Engine.prefs(this).getBoolean("watch", false);
        LinearLayout q = card(0);
        q.addView(k.toggle("Cisza, gdy ekran zgaszony", "shield_sleep", false, on -> {
            if (on) needGuard();
            render();
            if (on && !refused()) askShield();
        }));
        q.addView(k.text("Po 5 minutach ze zgaszonym ekranem odcina internet apkom innym niż komunikatory, telefon, poczta i muzyka. Powiadomienia z pozostałych przyjdą, gdy włączysz ekran. Nie działa podczas ładowania.\n\nW tle przestają wtedy działać m.in. kamery, inteligentny dom, śledzenie trasy, pobieranie i apki do pracy. Zaznacz niżej te, które mają zostać w sieci.", 14, Ui.DIM, false), k.gap(2));
        q.addView(k.button("Wybierz apki, które zostają w sieci", false, v -> keepOnline()), k.gap(8));
        if (Engine.prefs(this).getBoolean("shield_sleep", false)) shieldNeed(q);
        q.addView(k.toggle("Sam wykrywaj gry", "autogame", true, on -> {
            if (on) needGuard();
            render();
        }), k.gap(12));
        q.addView(k.text("Włącza tryb gry także wtedy, gdy uruchomisz grę zwykłą ikoną. Wymaga strażnika i dostępu do użycia.", 14, Ui.DIM, false), k.gap(2));
        if (!guard && (Engine.prefs(this).getBoolean("autogame", true) || Engine.prefs(this).getBoolean("shield_sleep", false))) {
            q.addView(k.text("Strażnik jest teraz wyłączony, więc te funkcje czekają.", 14, Ui.WARM, false), k.gap(12));
            q.addView(k.button("Włącz strażnika", false, v -> { needGuard(); render(); }), k.gap(6));
        }

        boolean usage = Usage.granted(this), write = Settings.System.canWrite(this);
        LinearLayout p = card(0);
        p.addView(k.text("Zgody", 17, Ui.TEXT, true));
        permission(p, "Dostęp do użycia", "Pokazuje, która apka jest na ekranie i co działa w tle.", usage, Settings.ACTION_USAGE_ACCESS_SETTINGS, false);
        permission(p, "Zmiana ustawień", "Pozwala ściemniać ekran i potem przywrócić jasność.", write, Settings.ACTION_MANAGE_WRITE_SETTINGS, true);
        if (!usage || !write) p.addView(k.text(HINT, 14, Ui.WARM, false), k.gap(12));

        if (Link.ready) {
            LinearLayout z = card(0);
            z.addView(k.text("Apki w tle", 17, Ui.TEXT, true));
            z.addView(k.text("Zamyka te, które nic teraz nie robią.", 14, Ui.DIM, false), k.gap(2));
            z.addView(k.button("Zamknij wszystko w tle", false, v -> work("Zamykam apki i mierzę…", false, d -> Engine.killAll(this, d))), k.gap(12));
        }
        for (String pkg : Engine.prefs(this).getStringSet("restricted", new HashSet<>())) {
            LinearLayout x = card(0);
            x.addView(k.text(Engine.label(this, pkg) + " jest ograniczona w tle", 15, Ui.TEXT, false));
            x.addView(k.button("Cofnij", false, v -> work("Zdejmuję ograniczenie…", true, d -> Engine.restrict(this, pkg, false, d))), k.gap(8));
        }
        LinearLayout s = card(0);
        s.addView(k.text("Raport", 17, Ui.TEXT, true));
        s.addView(k.text("Temperatura, model telefonu, podejrzani i ostatnie badanie. Ty wybierasz, komu go wysłać.", 14, Ui.DIM, false), k.gap(2));
        s.addView(k.button("Udostępnij raport", false, v -> share()), k.gap(12));

        String log = Engine.prefs(this).getString("log", "");
        if (!log.isEmpty()) {
            LinearLayout x = card(0);
            x.addView(k.text("Historia", 17, Ui.TEXT, true));
            x.addView(k.text(log, 14, Ui.DIM, false), k.gap(6));
        }
    }

    private Switch autocool() {
        return k.toggle("Chłodź sam od 41°", "autocool", false, on -> {
            // Temperatury pilnuje strażnik, bez niego ten przełącznik nic by nie robił.
            if (!on || Engine.prefs(this).getBoolean("watch", false)) return;
            Engine.prefs(this).edit().putBoolean("watch", true).apply();
            guardOn();
        });
    }

    private void permission(LinearLayout c, String name, String why, boolean ok, String action, boolean pkg) {
        c.addView(k.text(name + (ok ? ": zezwolono" : ": brak zgody"), 16, ok ? Ui.COLD : Ui.WARM, true), k.gap(12));
        c.addView(k.text(why, 14, Ui.DIM, false));
        if (ok) return;
        Button b = k.button("Zezwól", false, v -> allow(action, pkg));
        b.setContentDescription("Zezwól: " + name);
        c.addView(b, k.gap(6));
    }

    private void setup() {
        LinearLayout c = card(Ui.WARM);
        c.addView(k.text("Pełny dostęp (dokładniejszy)", 19, Ui.TEXT, true));
        if (Link.paired(this)) {
            c.addView(k.text("Telefon jest już sparowany. Po restarcie połącz się na chwilę z Wi-Fi lub hotspotem i naciśnij Uruchom.", 15, Ui.DIM, false), k.gap(4));
            if (!linkError.isEmpty()) c.addView(k.text(linkError, 15, Ui.WARM, false), k.gap(8));
            Button b = k.button("Uruchom", true, v -> startModule());
            off(b);
            c.addView(b, k.gap(12));
            c.addView(k.button("Sparuj od nowa", false, v -> pair()), k.gap(4));
            return;
        }
        c.addView(k.text("Widzi każdą apkę i sam zamyka te, które grzeją. Na chwilę potrzebne jest Wi-Fi: wystarczy hotspot z innego telefonu, potem wracasz na LTE. Po restarcie telefonu trzeba to włączyć ponownie, ale już bez kodu.\n\n"
                + "1. Ustawienia → Informacje o urządzeniu → Wersja: stuknij 7 razy w numer kompilacji.\n"
                + "2. Wróć tu i naciśnij Połącz. Otworzą się Opcje programisty.\n"
                + "3. Włącz i otwórz Debugowanie bezprzewodowe, potem „Sparuj urządzenie za pomocą kodu”.\n"
                + "4. Rozwiń powiadomienie Chłodnika i wpisz tam 6 cyfr.", 15, Ui.DIM, false), k.gap(4));
        c.addView(k.button("Połącz", true, v -> pair()), k.gap(12));
    }

    private void startModule() {
        linkError = "";
        Context app = getApplicationContext();
        work("Uruchamiam pełny dostęp, do 40 s…", true, d -> Link.WORK.execute(() -> {
            String err = "";
            try {
                Link.startModule(app);
            } catch (Throwable e) {
                android.util.Log.e("Chlodnik", "start", e);
                err = "Nie udało się. Sprawdź, czy działa Wi-Fi i czy Debugowanie bezprzewodowe jest włączone.";
            }
            String msg = err;
            ui.post(() -> {
                linkError = msg;
                d.done(null);
            });
        }));
    }

    private void pair() {
        if (!Link.onWifi(this)) {
            toast("Najpierw połącz się z Wi-Fi albo z hotspotem innego telefonu");
            open(new Intent(Settings.Panel.ACTION_WIFI));
            return;
        }
        if (needs(NOTES)) { // bez powiadomień nie ma gdzie wpisać kodu
            toast("Najpierw zezwól na powiadomienia, bo tam wpiszesz kod");
            askAll = false;
            ask(NOTES);
            return;
        }
        try {
            PairService.start(this);
        } catch (RuntimeException e) {
            toast("Nie udało się zacząć łączenia. Spróbuj jeszcze raz");
            return;
        }
        Bundle b = new Bundle();
        b.putString(":settings:fragment_args_key", "toggle_adb_wireless");
        open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", "toggle_adb_wireless").putExtra(":settings:show_fragment_args", b));
    }

    // --- raport ---

    private void share() {
        BlackBox.load(getApplicationContext(), b -> {
            if (isDestroyed()) return;
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Raport z Chłodnika").putExtra(Intent.EXTRA_TEXT, summary(b));
            open(Intent.createChooser(i, "Udostępnij raport"));
        });
    }

    private String summary(Detective.Report b) {
        StringBuilder s = new StringBuilder("Raport z Chłodnika\n");
        s.append("Telefon: ").append(Build.MODEL).append(", Android ").append(Build.VERSION.RELEASE).append('\n');
        s.append("System: ").append(Build.DISPLAY).append('\n');
        s.append("Temperatura baterii: ").append(Ui.deg(Engine.temp(this))).append('\n');
        s.append("Pełny dostęp: ").append(Link.ready ? "tak" : "nie").append('\n');
        s.append("\nCzarna skrzynka\n").append(b.status).append('\n');
        for (Detective.Suspect x : b.suspects) s.append("- ").append(sure(x.confidence)).append(": ").append(x.title).append(". ").append(x.why).append('\n');
        s.append("\nUkryte metody\n");
        for (Tweaks.Tweak t : Tweaks.ALL) {
            String[] m = Tweaks.result(this, t.id);
            if (m != null) s.append("- ").append(t.name).append(": ").append(MethodsActivity.words(m)).append('\n');
        }
        String keys = Engine.prefs(this).getString("rentgen", "");
        if (!keys.isEmpty()) s.append("\nUstawienia wydajności telefonu\n").append(keys);
        Engine.Report r = Engine.last;
        if (r == null || r.env == null) return s.append("\nOstatnie badanie: jeszcze nie było.\n").toString();
        s.append("\nOstatnie badanie, ").append(new SimpleDateFormat("d.MM HH:mm", Locale.ROOT).format(new Date(r.time))).append('\n');
        if (!r.env.measured) s.append("Tylko podstawy, bez pomiaru apek.\n");
        if (r.causes.isEmpty()) s.append("Bez wskazanej przyczyny.\n");
        for (Diagnoser.Cause x : r.causes) s.append("- ").append(x.title).append(". ").append(x.why).append('\n');
        s.append("\nSprawdzone\n");
        for (Diagnoser.Check x : r.checks) s.append(x.state == 0 ? "! " : "- ").append(x.name).append(": ").append(x.value).append('\n');
        return s.toString();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            toast("Nie udało się otworzyć tego ekranu");
        }
    }
}
