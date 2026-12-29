package pl.maciek.sluchacz;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Cztery zakładki, mały odtwarzacz nad nimi, a na wierzchu podgląd i duży odtwarzacz. */
public final class MainActivity extends Activity {
    static final String LISTEN = "pl.maciek.sluchacz.LISTEN", LOOK = "pl.maciek.sluchacz.LOOK", PLAYER = "pl.maciek.sluchacz.PLAYER", RESUME = "pl.maciek.sluchacz.RESUME";
    /** Co wiemy o twórcach z listy; ważne przez minutę, żeby nie pytać TikToka bez potrzeby. */
    private static final Map<String, Info> KNOWN = new HashMap<>();
    private static final ExecutorService ASK = Executors.newCachedThreadPool(), LIST = Executors.newSingleThreadExecutor();
    private static final String[] TABS = {"Start", "Szukaj", "Mój live", "Ustawienia"};
    private static final int[] ICONS = {R.drawable.i_home, R.drawable.i_search, R.drawable.i_person, R.drawable.i_settings};
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScrollView[] pages = new ScrollView[4];
    private final LinearLayout[] tabs = new LinearLayout[4];
    private final Map<String, Row> rows = new HashMap<>();
    private int tab = -1, asked;
    private volatile int round;
    private Preview preview;
    private NowPlaying big;
    private EditText input, nick;
    private TextView hint, refresh, miniName, miniStatus, accountText, batteryText;
    private ImageView miniFace;
    private ImageButton miniPause, miniStop;
    private LinearLayout mini, favs, recent, ownBox, battery;
    private Button login, logout, retry;
    private String shownList = "", blocked = "", lastTarget = "";
    private boolean blockedOwn;
    private View dot, under;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); preview.heat(); main.postDelayed(this, State.active && !State.playing ? 300 : 1000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.init(this);
        FrameLayout all = new FrameLayout(this); all.setBackgroundColor(Ui.BG);
        LinearLayout root = Ui.column(this); under = root;
        FrameLayout stage = new FrameLayout(this);
        LinearLayout[] in = {start(), search(), own(), settings()};
        for (int i = 0; i < 4; i++) {
            pages[i] = new ScrollView(this); pages[i].setVerticalScrollBarEnabled(false);
            in[i].setPadding(dp(16), dp(20), dp(16), dp(24));
            pages[i].addView(in[i]); pages[i].setVisibility(View.GONE); stage.addView(pages[i], new FrameLayout.LayoutParams(-1, -1));
        }
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(mini(), margins(8, 0, 8, 8));
        root.addView(bar());
        all.addView(root, new FrameLayout.LayoutParams(-1, -1));
        big = new NowPlaying(this, new NowPlaying.Host() {
            @Override public void send(String a, int m) { MainActivity.this.send(a, m); }
            @Override public void next() { play(LiveAudio.NEXT); }
            @Override public void favsChanged() { showLists(); }
        });
        preview = new Preview(this, new Preview.Host() {
            @Override public void play(String u) { MainActivity.this.play(u); }
            @Override public void favsChanged() { showLists(); }
            @Override public void login(String u) { blocked = u; blockedOwn = u.equalsIgnoreCase(State.own); MainActivity.this.login(); }
            @Override public void tiktok(String u) { startActivity(new Intent(MainActivity.this, WebActivity.class).putExtra(WebActivity.WATCH, u)); }
            @Override public void again(String u, boolean own) { look(u.equals("live") ? typed() : u, own); }
        });
        all.addView(big.view, new FrameLayout.LayoutParams(-1, -1));
        all.addView(preview.view, new FrameLayout.LayoutParams(-1, -1));
        all.setOnApplyWindowInsetsListener((v, i) -> {
            int t = i.getSystemWindowInsetTop(), d = i.getSystemWindowInsetBottom();
            root.setPadding(0, t, 0, d); big.view.setPadding(0, t, 0, d); preview.view.setPadding(0, t, 0, 0); preview.bottom(d);
            return i;
        });
        setContentView(all);
        go(b == null ? 0 : b.getInt("tab"));
        if (b != null) { input.setText(b.getString("text", "")); blocked = b.getString("blocked", ""); }
        showLists();
        if (b == null) incoming(getIntent());
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putInt("tab", tab); b.putString("text", typed()); b.putString("blocked", blocked);
    }

    // ---------- zakładki ----------
    private LinearLayout bar() {
        LinearLayout l = new LinearLayout(this); l.setBackgroundColor(Ui.BG);
        for (int i = 0; i < 4; i++) {
            int k = i;
            LinearLayout t = tabs[i] = Ui.column(this); t.setGravity(Gravity.CENTER); t.setMinimumHeight(dp(68));
            ImageView m = new ImageView(this); m.setImageResource(ICONS[i]); m.setScaleType(ImageView.ScaleType.CENTER);
            t.addView(m, new LinearLayout.LayoutParams(dp(56), dp(32)));
            TextView n = Ui.lines(text(TABS[i], 12, Ui.DIM), 1); n.setGravity(Gravity.CENTER); t.addView(n, Ui.gap(this, 3));
            if (i == 3) { // kropka: jest coś do ustawienia
                dot = new View(this); dot.setBackground(Ui.round(this, Ui.AMBER, 4)); dot.setVisibility(View.GONE);
                t.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));
            }
            t.setContentDescription(TABS[i]); t.setOnClickListener(v -> go(k));
            l.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return l;
    }
    private void go(int k) {
        if (k == tab) { pages[k].smoothScrollTo(0, 0); return; }
        if (tab >= 0) keyboard();
        tab = k;
        for (int i = 0; i < 4; i++) {
            boolean on = i == k;
            pages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            ImageView m = (ImageView) tabs[i].getChildAt(0); m.setImageTintList(ColorStateList.valueOf(on ? Ui.AMBER : Ui.DIM));
            m.setBackground(on ? Ui.round(this, 0x24FFB65C, 16) : null);
            ((TextView) tabs[i].getChildAt(1)).setTextColor(on ? Ui.TEXT : Ui.DIM); tabs[i].setSelected(on);
        }
        pages[k].setAlpha(0); pages[k].animate().alpha(1).setDuration(90).start();
        if (k == 2) checkOwn();
        if (k == 3) account();
    }

    private LinearLayout start() {
        LinearLayout l = Ui.column(this);
        LinearLayout head = Ui.line(this);
        head.addView(Ui.head(this, "Ulubieni", 28), Ui.wide(this, 0));
        refresh = text("Odśwież", 15, Ui.AMBER); refresh.setTypeface(Ui.MEDIUM); refresh.setGravity(Gravity.CENTER_VERTICAL);
        refresh.setMinHeight(dp(48)); refresh.setPadding(dp(16), 0, 0, 0);
        refresh.setOnClickListener(v -> { KNOWN.clear(); refresh.setText("Sprawdzam…"); check(); });
        head.addView(refresh); l.addView(head);
        favs = Ui.column(this); l.addView(favs, Ui.gap(this, 4));
        recent = Ui.column(this); l.addView(recent, Ui.gap(this, 24));
        return l;
    }
    private LinearLayout search() {
        LinearLayout l = Ui.column(this);
        l.addView(Ui.head(this, "Szukaj", 28));
        input = field("Nick lub link do live'a"); l.addView(input, Ui.gap(this, 16));
        input.setOnEditorActionListener((v, a, e) -> { look(typed(), false); return true; });
        Button b = Ui.main(this, "Sprawdź"); b.setOnClickListener(v -> look(typed(), false)); l.addView(b, Ui.gap(this, 10));
        hint = text("", 15, Ui.RED); hint.setVisibility(View.GONE); hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        l.addView(hint, Ui.gap(this, 10));
        l.addView(Ui.head(this, "Nie znasz nicku?", 17), Ui.gap(this, 32));
        l.addView(text("Wybierz live'a na stronie TikToka, a otworzy się tutaj.", 15, Ui.DIM), Ui.gap(this, 4));
        Button w = Ui.soft(this, "Przeglądaj live'y"); w.setOnClickListener(v -> startActivity(new Intent(this, WebActivity.class))); l.addView(w, Ui.gap(this, 12));
        l.addView(text("Uwaga: na stronie TikToka możesz być widoczny jako widz. Żeby tylko słuchać, wpisz nick wyżej.", 14, Ui.DIM), Ui.gap(this, 8));
        l.addView(Ui.head(this, "Najszybciej z TikToka", 17), Ui.gap(this, 32));
        l.addView(text("Na live'ie kliknij Udostępnij, potem Więcej i Słuchacz Live.", 15, Ui.DIM), Ui.gap(this, 4));
        return l;
    }
    private LinearLayout own() {
        LinearLayout l = Ui.column(this);
        l.addView(Ui.head(this, "Mój live", 28));
        l.addView(text("Nadajesz z innego telefonu? Tu zobaczysz, jak wygląda Twój live, także prywatny i 18+.", 15, Ui.DIM), Ui.gap(this, 6));
        ownBox = Ui.column(this); l.addView(ownBox, Ui.gap(this, 16));
        return l;
    }
    private void showOwn() {
        String draft = State.own.isEmpty() && nick != null ? nick.getText().toString() : "";
        ownBox.removeAllViews();
        if (State.own.isEmpty()) {
            nick = field("Twój nick, np. @maciek"); nick.setText(draft); ownBox.addView(nick);
            Button s = Ui.main(this, "Zapisz"); ownBox.addView(s, Ui.gap(this, 10));
            TextView err = text("", 15, Ui.RED); err.setVisibility(View.GONE); ownBox.addView(err, Ui.gap(this, 8));
            s.setOnClickListener(v -> {
                String u = Resolver.userFromText(nick.getText().toString());
                if (u == null) { err.setText("To nie wygląda na nick."); err.setVisibility(View.VISIBLE); return; }
                keyboard(); Store.own(this, u); showOwn(); checkOwn();
            });
            return;
        }
        String u = State.own;
        Row r = new Row(this, u, x -> look(x, true), x -> play(x)); r.update(KNOWN.get(u)); ownBox.addView(r.view);
        Button s = Ui.main(this, "Pokaż podgląd"); s.setOnClickListener(v -> look(u, true)); ownBox.addView(s, Ui.gap(this, 10));
        Button c = Ui.soft(this, "Zmień nick"); c.setOnClickListener(v -> { String old = State.own; Store.own(this, ""); showOwn(); nick.setText(old); }); ownBox.addView(c, Ui.gap(this, 8));
        LinearLayout k = Ui.card(this);
        boolean in = in();
        k.addView(Ui.head(this, in ? "Konto na tym telefonie: zalogowane" : "Live prywatny lub 18+?", 17));
        k.addView(text((in ? "" : "Zaloguj się tu kontem, które może go oglądać.\n") + "• Prywatny: konto musi być zaakceptowanym obserwującym.\n• 18+: konto musi należeć do osoby dorosłej.\n"
                + "Jeśli TikTok nie wpuści tego samego konta, z którego nadajesz, użyj drugiego.", 15, Ui.DIM), Ui.gap(this, 6));
        if (!in) { Button g = Ui.soft(this, "Zaloguj się"); g.setOnClickListener(v -> { blocked = u; blockedOwn = true; login(); }); k.addView(g, Ui.gap(this, 12)); }
        else { Button g = Ui.soft(this, "Otwórz na TikToku"); g.setOnClickListener(v -> startActivity(new Intent(this, WebActivity.class).putExtra(WebActivity.WATCH, u))); k.addView(g, Ui.gap(this, 12)); k.addView(text("Na stronie TikToka widać Cię jako widza.", 14, Ui.DIM), Ui.gap(this, 6)); }
        ownBox.addView(k, Ui.gap(this, 24));
    }
    private void checkOwn() {
        showOwn();
        String u = State.own;
        if (u.isEmpty()) return;
        ASK.execute(() -> {
            Info i = ask(u, true);
            main.post(() -> { if (isDestroyed() || !u.equals(State.own)) return; KNOWN.put(u, i); if (tab == 2 && ownBox.getChildCount() > 0) showOwn(); });
        });
    }
    private LinearLayout settings() {
        LinearLayout l = Ui.column(this);
        l.addView(Ui.head(this, "Ustawienia", 28));
        battery = Ui.card(this);
        batteryText = text("", 15, Ui.TEXT); battery.addView(batteryText);
        Button bb = Ui.main(this, "Pozwól grać w tle"); bb.setOnClickListener(v -> askBattery()); battery.addView(bb, Ui.gap(this, 12));
        l.addView(battery, Ui.gap(this, 16));
        LinearLayout s = Ui.card(this);
        s.addView(toggle("Wyrównaj głośność", "Krzyki ciszej, ciche głosy głośniej.", "glosnosc"));
        s.addView(toggle("Po końcu włącz następnego", "Szuka wśród ulubionych, kto teraz nadaje.", "nastepny"), Ui.gap(this, 16));
        s.addView(toggle("Wyraźniejsza mowa", "Mniej dudnienia, łatwiej zrozumieć słowa.", "glos"), Ui.gap(this, 16));
        s.addView(toggle("Gdy TikTok blokuje — otwórz przez stronę", "Jeśli nie da się słuchać po cichu (błąd 403), apka sama otworzy live na stronie TikToka i stamtąd włączy słuchanie. Tam widać Cię jako widza i zużywa więcej baterii.", "autostrona"), Ui.gap(this, 16));
        s.addView(alerts(), Ui.gap(this, 16));
        l.addView(s, Ui.gap(this, 16));
        LinearLayout q = Ui.card(this);
        q.addView(Ui.head(this, "Skróty", 17));
        q.addView(text("Przytrzymaj osobę na liście, żeby dodać jej ikonę na ekran główny.\nW szybkich ustawieniach telefonu (u góry, ołówek) możesz dodać kafelek „Słuchaj live”.", 15, Ui.DIM), Ui.gap(this, 4));
        l.addView(q, Ui.gap(this, 16));
        LinearLayout a = Ui.card(this);
        a.addView(Ui.head(this, "Konto TikTok", 17));
        accountText = text("", 15, Ui.DIM); a.addView(accountText, Ui.gap(this, 4));
        login = Ui.soft(this, "Zaloguj się"); login.setOnClickListener(v -> login()); a.addView(login, Ui.gap(this, 12));
        logout = Ui.soft(this, "Wyloguj"); logout.setOnClickListener(v -> WebActivity.logout(this, this::account)); a.addView(logout, Ui.gap(this, 12));
        l.addView(a, Ui.gap(this, 16));
        LinearLayout kopia = Ui.card(this);
        kopia.addView(Ui.head(this, "Kopia ulubionych", 17));
        kopia.addView(text("Zapisz listę ulubionych do pliku albo wczytaj ją, np. na nowym telefonie. Sam plik tekstowy, same nicki.", 15, Ui.DIM), Ui.gap(this, 4));
        Button exp = Ui.soft(this, "Zapisz ulubionych do pliku"); exp.setOnClickListener(v -> eksport()); kopia.addView(exp, Ui.gap(this, 12));
        Button imp = Ui.soft(this, "Wczytaj ulubionych z pliku");
        imp.setOnClickListener(v -> pick(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 7)); kopia.addView(imp, Ui.gap(this, 8));
        l.addView(kopia, Ui.gap(this, 16));
        LinearLayout h = Ui.card(this);
        h.addView(Ui.head(this, "Coś nie działa?", 17));
        h.addView(text("Raport pokazuje, co się stało. Nie ma w nim hasła ani danych logowania.", 15, Ui.DIM), Ui.gap(this, 4));
        Button r = Ui.soft(this, "Wyślij raport"); r.setOnClickListener(v -> report()); h.addView(r, Ui.gap(this, 12));
        Button set = Ui.soft(this, "Ustawienia aplikacji w telefonie");
        set.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())))); h.addView(set, Ui.gap(this, 8));
        l.addView(h, Ui.gap(this, 16));
        TextView v = text("Słuchacz Live " + version(), 13, Ui.DIM); v.setGravity(Gravity.CENTER); l.addView(v, Ui.gap(this, 20));
        return l;
    }
    private View toggle(String label, String more, String key) {
        LinearLayout l = Ui.column(this);
        Switch s = new Switch(this); s.setText(label); s.setTextSize(17); s.setTypeface(Ui.MEDIUM); s.setTextColor(Ui.TEXT); s.setMinHeight(dp(48));
        s.setChecked(Store.on(this, key));
        s.setOnCheckedChangeListener((v, on) -> {
            Store.prefs(this).edit().putBoolean(key, on).apply();
            if (State.active) send(PlayerService.SOUND, 0);
        });
        l.addView(s, new LinearLayout.LayoutParams(-1, -2)); l.addView(text(more, 14, Ui.DIM));
        return l;
    }
    private View alerts() {
        LinearLayout l = Ui.column(this);
        Switch s = new Switch(this); s.setText("Powiadom, gdy ulubiony zacznie"); s.setTextSize(17); s.setTypeface(Ui.MEDIUM); s.setTextColor(Ui.TEXT); s.setMinHeight(dp(48));
        s.setChecked(Store.on(this, "powiadom"));
        s.setOnCheckedChangeListener((v, on) -> {
            Store.prefs(this).edit().putBoolean("powiadom", on).apply();
            if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            FavJob.plan(this);
        });
        l.addView(s, new LinearLayout.LayoutParams(-1, -2));
        l.addView(text("Sprawdza co ok. pół godziny, bez Twojego konta. Telefon może to opóźniać.", 14, Ui.DIM));
        return l;
    }
    private void menu(String u) {
        boolean fav = State.favs.contains(u);
        new android.app.AlertDialog.Builder(this).setTitle("@" + u)
                .setItems(new String[]{fav ? "Usuń z ulubionych" : "Dodaj do ulubionych", "Ikona na ekran główny", "Usuń z historii"}, (d, w) -> {
                    if (w == 0) Store.toggle(this, u);
                    else if (w == 1) { if (!fav) Store.toggle(this, u); if (!Store.pin(this, u)) android.widget.Toast.makeText(this, "Ten ekran główny nie przyjmuje ikon.", android.widget.Toast.LENGTH_LONG).show(); }
                    else Store.drop(this, u);
                    showLists();
                }).show();
    }
    private static boolean in() { return Resolver.cookies.get() != null && !State.relogin; }
    private void login() { startActivity(new Intent(this, WebActivity.class).putExtra(WebActivity.LOGIN, true)); }
    private void account() {
        boolean in = in(), old = State.relogin;
        accountText.setText(in ? "Zalogowano. Możesz oglądać live'y, do których to konto ma dostęp."
                : old ? "Logowanie wygasło. Zaloguj się jeszcze raz." : "Potrzebne tylko do live'ów prywatnych i 18+. Reszta działa bez konta.");
        Ui.see(login, !in); Ui.see(logout, in || old);
        PowerManager p = getSystemService(PowerManager.class);
        boolean ok = p.isIgnoringBatteryOptimizations(getPackageName());
        boolean cut = Store.on(this, "ubita"), hard = Build.VERSION.SDK_INT >= 28 && getSystemService(android.app.ActivityManager.class).isBackgroundRestricted();
        batteryText.setText((cut ? "Ostatnio telefon przerwał słuchanie. " : "") + (hard ? "Aplikacja ma zakaz działania w tle, więc ucichnie po zgaszeniu ekranu."
                : ok ? "Przytrzymaj ikonę aplikacji, wejdź w Informacje, Zużycie baterii i zezwól na aktywność w tle."
                : "Telefon może uśpić aplikację, gdy zgasisz ekran. Zezwól jej na działanie w tle."));
        Ui.see(battery, !ok || hard || cut); Ui.see(dot, !ok || hard || cut);
        if (tab == 2) showOwn();
    }
    private void askBattery() {
        Store.prefs(this).edit().putBoolean("ubita", false).apply();
        if (getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); return;
        }
        try { startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))); }
        catch (RuntimeException e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); }
    }

    // ---------- mały odtwarzacz ----------
    private View mini() {
        mini = Ui.line(this); mini.setBackground(Ui.touch(this, Ui.SOFT, 16)); mini.setPadding(dp(8), dp(8), dp(4), dp(8));
        miniFace = Ui.picture(this, 10); mini.addView(miniFace, Ui.box(this, 48, 48, 0));
        LinearLayout t = Ui.column(this);
        miniName = Ui.lines(text("", 15, Ui.TEXT), 1); miniName.setTypeface(Ui.MEDIUM);
        miniStatus = Ui.lines(text("", 13, Ui.DIM), 2); miniStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        t.addView(miniName); t.addView(miniStatus); mini.addView(t, Ui.wide(this, 10));
        miniPause = Ui.icon(this, R.drawable.i_pause, "Pauza", Ui.AMBER, 0); miniPause.setOnClickListener(v -> send(PlayerService.TOGGLE, 0));
        miniStop = Ui.icon(this, R.drawable.i_stop, "Stop", Ui.TEXT, 0);
        miniStop.setOnClickListener(v -> { if (State.active) send(PlayerService.STOP, 0); else { State.say("", false); refresh(); } });
        retry = Ui.main(this, "Ponów"); retry.setTextSize(15); retry.setMinHeight(dp(48)); retry.setMinimumHeight(dp(48));
        retry.setOnClickListener(v -> {
            if (State.status.contains("raport")) report();
            else if (State.status.contains("Zaloguj")) { blocked = lastTarget; login(); }
            else if (!lastTarget.isEmpty()) play(lastTarget);
        });
        mini.addView(retry, new LinearLayout.LayoutParams(-2, -2));
        mini.addView(miniPause, Ui.box(this, 48, 48, 0)); mini.addView(miniStop, Ui.box(this, 48, 48, 0));
        mini.setOnClickListener(v -> { big.show(); refresh(); }); mini.setVisibility(View.GONE);
        return mini;
    }
    static String status(Context c) {
        String s = State.status;
        if (!State.active) return s;
        if (State.paused) return "Pauza";
        if (State.held) return "Wstrzymane przez inną aplikację";
        if (State.playing) return "Gra";
        if (c.getSystemService(ConnectivityManager.class).getActiveNetwork() == null) return "Brak internetu. Połączę, gdy wróci.";
        if (!State.heard && android.os.SystemClock.elapsedRealtime() - State.startedAt > 10_000 && s.startsWith("Łączę")) return "Trwa to dłużej niż zwykle, próbuję dalej…";
        return s.equals("Gra") ? "Łączę z dźwiękiem…" : s;
    }
    private void refresh() {
        String u = State.user, s = status(this);
        Info i = State.info; boolean on = State.active;
        if (on && !u.isEmpty()) lastTarget = u;
        Ui.see(mini, on || !s.isEmpty());
        if (mini.getVisibility() == View.VISIBLE) {
            Ui.set(miniName, i != null ? i.name() : u.isEmpty() ? "Słuchacz Live" : "@" + u);
            long left = State.sleepAt == 0 ? 0 : Math.max(0, State.sleepAt - android.os.SystemClock.elapsedRealtime());
            Ui.set(miniStatus, s + (on && left > 0 ? " · ucichnie za " + (left + 59_999) / 60_000 + " min" : ""));
            miniStatus.setMaxLines(on ? 2 : 4);
            miniStatus.setTextColor(!on && State.bad ? Ui.RED : on && State.playing ? Ui.LIVE : Ui.DIM);
            Pics.show(miniFace, i == null ? "" : i.art(), 160);
            Ui.see(miniPause, on); Ui.icon(miniPause, State.paused ? R.drawable.i_play : R.drawable.i_pause, State.paused ? "Wznów" : "Pauza");
            Ui.icon(miniStop, on ? R.drawable.i_stop : R.drawable.i_close, on ? "Stop" : "Zamknij komunikat");
            Ui.see(retry, !on && State.bad);
            Ui.set(retry, s.contains("raport") ? "Raport" : s.contains("Zaloguj") ? "Zaloguj" : "Ponów");
        }
        big.update();
        // to, co zasłonięte, nie istnieje też dla czytnika ekranu
        hide(under, preview.shown() || big.shown()); hide(big.view, preview.shown());
    }
    private static void hide(View v, boolean on) {
        int x = on ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO;
        if (v.getImportantForAccessibility() != x) v.setImportantForAccessibility(x);
    }

    // ---------- zdarzenia ----------
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); incoming(i); }
    @Override protected void onStart() {
        super.onStart();
        // wczorajszy komunikat nikomu się nie przyda
        if (!State.active && System.nanoTime() / 1_000_000 - State.saidAt > 600_000) State.say("", false);
        preview.visible = true; account(); showLists(); check(); main.removeCallbacks(tick); main.post(tick);
        if (!blocked.isEmpty() && in()) { String u = blocked; blocked = ""; main.post(() -> look(u, blockedOwn)); }
    }
    @Override protected void onResume() { super.onResume(); account(); }
    @Override protected void onStop() { super.onStop(); round++; main.removeCallbacks(tick); preview.visible = false; preview.stopVideo(""); }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (preview.shown()) preview.hide(); else if (big.shown()) big.hide(); else if (tab != 0) go(0); else super.onBackPressed();
    }
    private void incoming(Intent i) {
        if (i == null || i.getAction() == null || (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String t = i.getStringExtra("target");
        if (RESUME.equals(i.getAction())) { List<String> last = Store.recent(this); if (!last.isEmpty()) main.post(() -> play(last.get(0))); return; }
        // startService działa pewnie dopiero, gdy okno jest już na wierzchu
        if (LOOK.equals(i.getAction()) && t != null) main.post(() -> { Hook.magic(t); look(t, false); });
        else if (LISTEN.equals(i.getAction()) && t != null) main.post(() -> { if (State.favs.contains(t)) play(t); else look(t, false); });
        else if (PLAYER.equals(i.getAction())) main.post(big::show);
    }
    private EditText field(String h) {
        EditText e = new EditText(this); e.setHint(h); e.setTextColor(Ui.TEXT); e.setHintTextColor(Ui.DIM); e.setTextSize(17); e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        android.graphics.drawable.GradientDrawable g = Ui.round(this, Ui.CARD, 16); g.setStroke(dp(1), 0xFF6B7591); e.setBackground(g);
        e.setPadding(dp(16), dp(16), dp(16), dp(16)); return e;
    }
    private String typed() { return input.getText().toString().trim(); }
    private void keyboard() {
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(pages[0].getWindowToken(), 0);
        input.clearFocus();
    }
    private void say(String s) { Ui.set(hint, s); Ui.see(hint, !s.isEmpty()); }

    /** Sprawdza, kto to i co nadaje, zanim cokolwiek zagra. Arkusz jest od razu, reszta dochodzi. */
    private void look(String t, boolean own) {
        keyboard(); say("");
        if (t.isEmpty()) { go(1); say("Wpisz nick albo wklej link."); return; }
        int n = ++asked;
        big.hide();
        String quick = Resolver.userFromText(t);
        preview.loading(quick == null ? "live" : quick, quick == null ? null : KNOWN.get(quick), own, t);
        ASK.execute(() -> {
            Info i = null; String err = null;
            try { i = Resolver.smart(Resolver.user(t), false); }
            catch (LiveException e) { err = e.getMessage(); }
            catch (IOException e) { State.log("podgląd: " + e); err = String.valueOf(e.getMessage()).startsWith("TikTok") ? e.getMessage() : "Nie udało się sprawdzić. Zobacz, czy masz internet."; }
            catch (RuntimeException e) { State.log("podgląd: " + e); err = "Coś poszło nie tak. Spróbuj ponownie."; }
            Info got = i; String bad = err;
            main.post(() -> {
                if (n != asked || isDestroyed()) return;
                if (got == null) {
                    input.setText(t);
                    boolean blocked = bad != null && (bad.contains("403") || bad.contains("429"));
                    if (quick != null && blocked && Store.on(this, "autostrona")) {
                        preview.hide();
                        startActivity(new Intent(this, WebActivity.class).putExtra(WebActivity.WATCH, quick).putExtra(WebActivity.AUTO, true));
                        return;
                    }
                    if (preview.shown()) preview.fail(bad); else say(bad);
                    return;
                }
                KNOWN.put(got.user, got); showLists();
                if (typed().equals(t)) input.setText("");
                if (preview.shown()) preview.show(got, own || got.user.equalsIgnoreCase(State.own));
            });
        });
    }
    private void play(String t) {
        asked++; preview.hide();
        Info k = KNOWN.get(t);
        State.ready = k; // adresy z podglądu przyspieszają start: odtwarzacz nie pyta TikToka drugi raz
        lastTarget = LiveAudio.NEXT.equals(t) ? "" : t;
        startService(new Intent(this, PlayerService.class).setAction(PlayerService.PLAY).putExtra("target", t));
        main.postDelayed(this::refresh, 80);
    }
    private void send(String action, int minutes) {
        startService(new Intent(this, PlayerService.class).setAction(action).putExtra("minutes", minutes));
        main.postDelayed(this::refresh, 120);
    }

    // ---------- listy ----------
    private void showLists() {
        List<String> f = State.favs, on = new ArrayList<>(), off = new ArrayList<>(), last = Store.recent(this);
        for (String u : f) { Info i = KNOWN.get(u); (i == null || i.live || i.error ? on : off).add(u); }
        // najpierw ci, co nadają najkrócej (świeżo weszli), potem reszta
        on.sort((x, y) -> { Info a = KNOWN.get(x), b = KNOWN.get(y); return Long.compare(b == null ? 0 : b.since, a == null ? 0 : a.since); });
        int live = 0; for (String u : on) { Info i = KNOWN.get(u); if (i != null && i.live && !i.error) live++; }
        last.removeAll(f);
            String key = live + "#" + on + "|" + off + "|" + last;
        if (!key.equals(shownList)) {
            shownList = key;
            favs.removeAllViews(); recent.removeAllViews();
            if (f.isEmpty()) {
                LinearLayout e = Ui.card(this);
                e.addView(Ui.head(this, "Kogo chcesz posłuchać?", 20));
                e.addView(text("Znajdź live'a i dodaj go gwiazdką. Tutaj zobaczysz, kto właśnie nadaje.", 15, Ui.DIM), Ui.gap(this, 6));
                Button b = Ui.main(this, "Znajdź live'a"); b.setOnClickListener(v -> go(1)); e.addView(b, Ui.gap(this, 14));
                favs.addView(e, Ui.gap(this, 8));
            }
            if (live > 0) favs.addView(text(live + " na żywo", 14, Ui.LIVE), Ui.gap(this, 2));
            for (String u : on) favs.addView(row(u), Ui.gap(this, 8));
            if (!off.isEmpty()) { favs.addView(text("Teraz nie nadają", 15, Ui.DIM), Ui.gap(this, 20)); for (String u : off) favs.addView(row(u), Ui.gap(this, 8)); }
            if (!last.isEmpty()) { recent.addView(Ui.head(this, "Ostatnio słuchane", 20)); for (String u : last) recent.addView(row(u), Ui.gap(this, 8)); }
        }
        for (Map.Entry<String, Row> e : rows.entrySet()) e.getValue().update(KNOWN.get(e.getKey()));
        Ui.see(refresh, !f.isEmpty());
    }
    private View row(String u) {
        Row r = rows.get(u);
        if (r == null) { rows.put(u, r = new Row(this, u, x -> look(x, false), this::play)); r.view.setOnLongClickListener(v -> { menu(u); return true; }); }
        if (r.view.getParent() != null) ((android.view.ViewGroup) r.view.getParent()).removeView(r.view);
        return r.view;
    }
    private static Info ask(String u, boolean smart) {
        try { return smart ? Resolver.smart(u, false) : Resolver.info(u, false, false); }
        catch (LiveException e) { Info i = new Info(); i.user = u; return i; }
        catch (IOException | RuntimeException e) { Info i = new Info(); i.user = u; i.error = true; State.log("lista " + u + ": " + e); return i; }
    }
    /** Sprawdza po kolei, kto nadaje. Tylko gdy aplikacja jest otwarta. */
    private void check() {
        int n = ++round;
        List<String> all = new ArrayList<>(State.favs);
        for (String u : Store.recent(this)) if (!all.contains(u)) all.add(u);
        all.removeIf(u -> { Info old = KNOWN.get(u); return old != null && old.age() < 60_000; });
        if (all.isEmpty()) { refresh.setText("Odśwież"); return; }
        Map<String, Info> got = new HashMap<>();
        for (int k = 0; k < all.size(); k++) {
            String u = all.get(k); boolean end = k == all.size() - 1;
            LIST.execute(() -> {
                if (n != round) return;
                Info i = ask(u, false);
                main.post(() -> {
                    // wiersze odświeżają się od razu, kolejność dopiero na końcu, żeby nic nie uciekało spod palca
                    Info old = KNOWN.get(u); if (i.error && old != null) { i.nick = old.nick; i.avatar = old.avatar; }
                    got.put(u, i); Row r = rows.get(u); if (r != null) r.update(i);
                    if (n == round && end) { KNOWN.putAll(got); showLists(); refresh.setText("Odśwież"); }
                });
                try { Thread.sleep(250); } catch (InterruptedException e) { return; }
            });
        }
    }

    private String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; } }
    private void pick(Intent i, int code) {
        try { startActivityForResult(i, code); }
        catch (RuntimeException e) { android.widget.Toast.makeText(this, "Nie udało się otworzyć plików.", android.widget.Toast.LENGTH_LONG).show(); }
    }
    private void eksport() {
        pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "sluchacz-ulubieni.txt"), 6);
    }
    @SuppressWarnings("deprecation")
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            if (req == 6) {
                StringBuilder b = new StringBuilder("# Sluchacz Live - ulubieni\n");
                for (String n : State.favs) b.append(n).append('\n');
                try (java.io.OutputStream o = getContentResolver().openOutputStream(u, "w")) { o.write(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                android.widget.Toast.makeText(this, "Zapisano " + State.favs.size() + " ulubionych.", android.widget.Toast.LENGTH_LONG).show();
            } else if (req == 7) {
                int added = 0;
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(getContentResolver().openInputStream(u), java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        if (line.trim().startsWith("#")) continue;
                        String nick = Resolver.userFromText(line.trim());
                        if (nick != null && Store.addFav(this, nick)) added++;
                    }
                }
                showLists();
                android.widget.Toast.makeText(this, "Dodano " + added + " ulubionych.", android.widget.Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) { State.log("kopia: " + e); android.widget.Toast.makeText(this, "Nie udało się. Sprawdź, czy to właściwy plik.", android.widget.Toast.LENGTH_LONG).show(); }
    }
    private void report() {
        String r = "Raport Słuchacz Live " + version() + "\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + "\nStan: " + State.status + ", pobrano " + State.bytes.get() / 1000 + " kB, obraz: " + State.sawVideo
                + ", zalogowany: " + (Resolver.cookies.get() != null) + ", tło: " + getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
                + ", głośność: " + Store.on(this, "glosnosc") + "\n\n" + State.report();
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r), "Wyślij raport"));
    }
    private int dp(int v) { return Ui.dp(this, v); }
    private TextView text(String s, int size, int color) { return Ui.text(this, s, size, color); }
    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p;
    }
}
