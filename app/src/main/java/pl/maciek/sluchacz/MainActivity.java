package pl.maciek.sluchacz;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    static final String LISTEN = "pl.maciek.sluchacz.LISTEN";
    /** Co wiemy o twórcach z listy; ważne przez minutę, żeby nie pytać TikToka bez potrzeby. */
    private static final Map<String, Info> KNOWN = new HashMap<>();
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor(), LIST = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private ScrollView scroll;
    private EditText input;
    private Preview preview;
    private TextView hint, who, title, status, info, sleepText, refresh;
    private ImageView face;
    private LinearLayout now, controls, favs, recent, options;
    private Button pause, star, next, login, logout, reportNow;
    private int asked;
    private volatile int round;
    private boolean visible;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); main.postDelayed(this, 1000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Hook.init();
        Store.load(this);
        LinearLayout root = Ui.column(this);
        root.setPadding(dp(18), dp(20), dp(18), dp(32));
        TextView name = text("Słuchacz Live", 26, Ui.TEXT); name.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(name);

        input = new EditText(this);
        input.setHint("Nick lub link do live'a");
        input.setTextColor(Ui.TEXT); input.setHintTextColor(Ui.DIM); input.setTextSize(17);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(Ui.round(this, Ui.CARD)); input.setPadding(dp(16), dp(14), dp(16), dp(14));
        input.setOnEditorActionListener((v, a, e) -> { look(typed()); return true; });
        root.addView(input, gap(12));
        Button see = button("Podgląd", Ui.SOFT, Ui.TEXT), go = button("▶  Słuchaj", Ui.GREEN, Ui.BG);
        see.setOnClickListener(v -> look(typed()));
        go.setOnClickListener(v -> play(typed()));
        root.addView(Ui.row(this, see, go), gap(8));
        hint = text("", 15, Ui.DIM); hint.setVisibility(View.GONE);
        root.addView(hint, gap(8));

        preview = new Preview(this, new Preview.Host() {
            @Override public void play(String u) { MainActivity.this.play(u); }
            @Override public void favsChanged() { showLists(); }
        });
        root.addView(preview.view, gap(12));
        root.addView(nowCard(), gap(12));

        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text("Ulubieni", 19, Ui.TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        refresh = text("Odśwież", 15, Ui.GREEN); refresh.setPadding(dp(16), dp(12), 0, dp(12));
        refresh.setOnClickListener(v -> { KNOWN.clear(); check(); });
        head.addView(refresh);
        root.addView(head, gap(16));
        favs = Ui.column(this); root.addView(favs);
        recent = Ui.column(this); root.addView(recent, gap(16));

        Button browse = button("Przeglądaj live'y na TikToku", Ui.CARD, Ui.TEXT);
        browse.setOnClickListener(v -> startActivity(new Intent(this, WebActivity.class)));
        root.addView(browse, gap(20));
        Button set = button("Ustawienia", Ui.CARD, Ui.TEXT);
        root.addView(set, gap(8));
        options = options(); options.setVisibility(View.GONE);
        set.setOnClickListener(v -> {
            Ui.see(options, options.getVisibility() != View.VISIBLE);
            if (options.getVisibility() == View.VISIBLE) options.post(() -> scroll.smoothScrollTo(0, set.getTop()));
        });
        root.addView(options, gap(8));

        scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(Ui.BG); scroll.addView(root);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom()); return in;
        });
        setContentView(scroll);
        showLists();
        if (b == null) incoming(getIntent());
    }

    private LinearLayout nowCard() {
        now = Ui.card(this);
        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
        face = Ui.picture(this, false);
        head.addView(face, new LinearLayout.LayoutParams(dp(72), dp(72)));
        LinearLayout t = Ui.column(this);
        who = Ui.lines(text("", 19, Ui.TEXT), 1); who.setTypeface(Typeface.DEFAULT_BOLD);
        title = Ui.lines(text("", 15, Ui.TEXT), 2);
        status = text("", 15, Ui.GREEN);
        t.addView(who); t.addView(title); t.addView(status);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = dp(12);
        head.addView(t, p);
        now.addView(head);
        reportNow = button("Wyślij raport", Ui.SOFT, Ui.TEXT); reportNow.setOnClickListener(v -> report());
        now.addView(reportNow, gap(10));

        controls = Ui.column(this);
        info = text("", 14, Ui.DIM); controls.addView(info, gap(6));
        pause = button("Pauza", Ui.GREEN, Ui.BG);
        Button stop = button("Stop", Ui.SOFT, Ui.TEXT);
        pause.setOnClickListener(v -> send(PlayerService.TOGGLE, 0));
        stop.setOnClickListener(v -> send(PlayerService.STOP, 0));
        controls.addView(Ui.row(this, pause, stop), gap(8));
        star = button("", Ui.SOFT, Ui.TEXT); next = button("Następny ulubiony", Ui.SOFT, Ui.TEXT);
        star.setOnClickListener(v -> { Store.toggle(this, State.user); showLists(); refresh(); });
        next.setOnClickListener(v -> play(LiveAudio.NEXT));
        controls.addView(Ui.row(this, star, next), gap(8));
        sleepText = text("", 15, Ui.TEXT); controls.addView(sleepText, gap(10));
        Button[] s = new Button[4]; int[] m = {15, 30, 60, 0};
        for (int i = 0; i < 4; i++) {
            int min = m[i];
            s[i] = button(min == 0 ? "Wyłącz" : min + " min", Ui.SOFT, Ui.TEXT);
            s[i].setOnClickListener(v -> { send(PlayerService.SLEEP, min); main.postDelayed(this::refresh, 150); });
        }
        controls.addView(Ui.row(this, s), gap(4));
        now.addView(controls);
        return now;
    }

    private LinearLayout options() {
        LinearLayout o = Ui.card(this);
        o.addView(toggle("Wyrównaj głośność", "Krzyki ciszej, ciche głosy głośniej.", "glosnosc"));
        o.addView(toggle("Po końcu live'a włącz następnego", "Szuka wśród ulubionych, kto teraz nadaje.", "nastepny"), gap(8));
        o.addView(text("Konto TikTok", 17, Ui.TEXT), gap(16));
        o.addView(text("Nieobowiązkowe. Tylko do live'ów dla zalogowanych.", 14, Ui.DIM));
        login = button("Zaloguj się", Ui.SOFT, Ui.TEXT);
        login.setOnClickListener(v -> startActivity(new Intent(this, WebActivity.class).putExtra("login", true)));
        o.addView(login, gap(8));
        logout = button("Wyloguj z tej aplikacji", Ui.SOFT, Ui.TEXT);
        logout.setOnClickListener(v -> WebActivity.logout(this::account));
        o.addView(logout, gap(8));
        o.addView(text("Pomoc", 17, Ui.TEXT), gap(16));
        Button bat = button("Ustawienia baterii dla aplikacji", Ui.SOFT, Ui.TEXT);
        bat.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        o.addView(bat, gap(8));
        Button rep = button("Wyślij raport", Ui.SOFT, Ui.TEXT); rep.setOnClickListener(v -> report());
        o.addView(rep, gap(8));
        return o;
    }
    private View toggle(String label, String more, String key) {
        LinearLayout l = Ui.column(this);
        Switch s = new Switch(this); s.setText(label); s.setTextSize(16); s.setTextColor(Ui.TEXT); s.setMinHeight(dp(48));
        s.setChecked(Store.on(this, key));
        s.setOnCheckedChangeListener((v, on) -> {
            Store.prefs(this).edit().putBoolean(key, on).apply();
            if (State.active) send(PlayerService.SOUND, 0);
        });
        l.addView(s, new LinearLayout.LayoutParams(-1, -2)); l.addView(text(more, 14, Ui.DIM));
        return l;
    }
    private void account() {
        boolean in = WebActivity.session() != null;
        login.setText(in ? "Zalogowano ✓" : "Zaloguj się"); login.setEnabled(!in);
        Ui.see(logout, in);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); incoming(i); }
    @Override protected void onStart() { super.onStart(); visible = true; account(); showLists(); check(); main.post(tick); }
    @Override protected void onStop() { super.onStop(); visible = false; round++; main.removeCallbacks(tick); preview.stopVideo(); }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { if (preview.shown()) preview.hide(); else super.onBackPressed(); }

    private void incoming(Intent i) {
        if (i == null || (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String shared = Intent.ACTION_SEND.equals(i.getAction()) ? i.getStringExtra(Intent.EXTRA_TEXT) : null;
        String quick = LISTEN.equals(i.getAction()) ? i.getStringExtra("target") : null;
        if (shared != null) main.post(() -> look(shared));
        // startService działa pewnie dopiero, gdy okno jest już na wierzchu
        else if (quick != null) main.post(() -> play(quick));
    }
    private String typed() { return input.getText().toString().trim(); }
    private void keyboard() {
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }
    private void say(String s, boolean bad) { Ui.set(hint, s); hint.setTextColor(bad ? Ui.RED : Ui.DIM); Ui.see(hint, !s.isEmpty()); }

    /** Sprawdza, kto to i co nadaje, zanim cokolwiek zagra. */
    private void look(String t) {
        keyboard();
        if (t.isEmpty()) { say("Wpisz nick albo wklej link", true); return; }
        int n = ++asked;
        preview.hide(); say("Sprawdzam…", false);
        scroll.smoothScrollTo(0, 0);
        ONE.execute(() -> {
            Info i = null; String err = null;
            try { i = Resolver.info(Resolver.user(t)); }
            catch (LiveException e) { err = e.getMessage(); }
            catch (IOException e) { State.log("podgląd: " + e); err = "Nie udało się sprawdzić. Zobacz, czy masz internet."; }
            Info got = i; String bad = err;
            main.post(() -> {
                if (n != asked || isDestroyed()) return;
                if (got == null) { say(bad, true); input.setText(t); return; } // zostaje do ponowienia
                say("", false); input.setText("");
                KNOWN.put(got.user, got); showLists();
                preview.show(got);
            });
        });
    }
    private void play(String t) {
        keyboard();
        if (t.isEmpty()) { say("Wpisz nick albo wklej link", true); return; }
        asked++; say("", false); preview.hide();
        startService(new Intent(this, PlayerService.class).setAction(PlayerService.PLAY).putExtra("target", t));
        scroll.smoothScrollTo(0, 0);
        main.postDelayed(this::refresh, 200);
    }
    private void send(String action, int minutes) {
        startService(new Intent(this, PlayerService.class).setAction(action).putExtra("minutes", minutes));
        main.postDelayed(this::refresh, 150);
    }

    private String shownUser = "";
    private void refresh() {
        String u = State.user, st = State.status;
        Info i = State.info;
        boolean on = State.active;
        Ui.see(now, on || !st.isEmpty());
        Ui.set(who, i != null && !i.nick.isEmpty() ? i.nick : u.isEmpty() ? "Słuchacz Live" : "@" + u);
        Ui.set(title, i == null ? "" : i.title); Ui.see(title, title.length() > 0);
        Pics.show(face, i == null ? "" : i.cover.isEmpty() ? i.avatar : i.cover, 220);
        if (on && State.paused) st = "Pauza";
        else if (on && st.equals("Gra") && !State.playing) st = "Wczytuję…";
        Ui.set(status, st);
        status.setTextColor(!on && State.bad ? Ui.RED : Ui.GREEN);
        Ui.see(reportNow, !on && State.bad && st.contains("raport"));
        Ui.see(controls, on);
        if (on) {
            double mb = State.bytes.get() / 1e6, h = (SystemClock.elapsedRealtime() - State.startedAt) / 3.6e6;
            boolean mobile = getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
            StringBuilder s = new StringBuilder(mobile ? "Dane komórkowe" : "Wi-Fi").append(String.format(new Locale("pl"), " · %.1f MB", mb));
            if (h > .03) s.append(String.format(new Locale("pl"), " (ok. %.0f MB na godzinę)", mb / h));
            if (State.sawVideo) s.append("\nTen live nie ma osobnego dźwięku, więc zużywa więcej internetu.");
            Ui.set(info, s.toString());
            info.setTextColor(mobile && State.sawVideo ? Ui.RED : Ui.DIM);
            Ui.set(pause, State.paused ? "▶  Wznów" : "Pauza");
            Ui.set(star, State.favs.contains(u) ? "★ Usuń z ulubionych" : "☆ Do ulubionych");
            star.setEnabled(!u.isEmpty());
            boolean other = false; for (String f : State.favs) other |= !f.equals(u);
            Ui.see(next, other);
            long left = State.sleepAt == 0 ? 0 : Math.max(0, State.sleepAt - SystemClock.elapsedRealtime());
            Ui.set(sleepText, left == 0 ? "Minutnik snu" : "Minutnik snu: zostało " + (left + 59_999) / 60_000 + " min, potem ucichnie");
        }
        if (!u.equals(shownUser)) { shownUser = u; showLists(); }
    }

    private void showLists() {
        favs.removeAllViews();
        List<String> l = new ArrayList<>(State.favs);
        l.sort((a, b) -> Boolean.compare(live(b), live(a))); // kto nadaje, ten na górze
        if (l.isEmpty()) favs.addView(text("Dodaj twórcę gwiazdką ☆ w podglądzie. Tutaj zobaczysz, kto właśnie nadaje.", 15, Ui.DIM));
        for (String u : l) favs.addView(person(u), gap(8));
        Ui.see(refresh, !l.isEmpty());
        recent.removeAllViews();
        List<String> r = Store.recent(this); r.removeAll(l);
        if (!r.isEmpty()) recent.addView(text("Ostatnio słuchane", 19, Ui.TEXT));
        for (String u : r) recent.addView(person(u), gap(8));
    }
    private static boolean live(String u) { Info i = KNOWN.get(u); return i != null && i.live; }
    private View person(String u) {
        Info i = KNOWN.get(u);
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.touch(this, Ui.CARD)); r.setPadding(dp(12), dp(10), dp(10), dp(10));
        ImageView f = Ui.picture(this, true); Pics.show(f, i == null ? "" : i.avatar, 150);
        r.addView(f, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout t = Ui.column(this);
        t.addView(Ui.lines(text(i != null && !i.nick.isEmpty() ? i.nick : "@" + u, 16, Ui.TEXT), 1));
        t.addView(Ui.lines(text(i == null ? "Sprawdzam…" : i.meta(), 13, i != null && i.live ? Ui.GREEN : Ui.DIM), 1));
        if (i != null && i.live && !i.title.isEmpty()) t.addView(Ui.lines(text(i.title, 13, Ui.DIM), 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = dp(12);
        r.addView(t, p);
        r.setOnClickListener(v -> look(u));
        if (i == null || i.live || i.error) {
            Button b = button("▶", Ui.GREEN, Ui.BG); b.setContentDescription("Słuchaj @" + u); b.setMinWidth(0); b.setMinimumWidth(0);
            b.setOnClickListener(v -> play(u));
            r.addView(b, new LinearLayout.LayoutParams(dp(56), dp(48)));
        }
        return r;
    }
    /** Sprawdza po kolei, kto nadaje. Tylko gdy aplikacja jest otwarta. */
    private void check() {
        int n = ++round;
        List<String> all = new ArrayList<>(State.favs);
        for (String u : Store.recent(this)) if (!all.contains(u)) all.add(u);
        for (String u : all) {
            Info old = KNOWN.get(u);
            if (old != null && System.currentTimeMillis() - old.checked < 60_000) continue;
            LIST.execute(() -> {
                if (n != round) return;
                Info i;
                try { i = Resolver.info(u); }
                catch (LiveException e) { i = new Info(); i.user = u; }
                catch (IOException e) { i = new Info(); i.user = u; i.error = true; State.log("lista " + u + ": " + e); }
                Info got = i;
                main.post(() -> { KNOWN.put(u, got); if (visible) showLists(); });
                try { Thread.sleep(350); } catch (InterruptedException e) { return; }
            });
        }
    }

    private void report() {
        String r = "Raport Słuchacz Live 1.2\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + "\nStan: " + State.status + ", pobrano " + State.bytes.get() / 1000 + " kB, obraz: " + State.sawVideo
                + ", zalogowany: " + (WebActivity.session() != null) + ", głośność: " + Store.on(this, "glosnosc") + "\n\n" + State.report();
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r), "Wyślij raport"));
    }
    private int dp(int v) { return Ui.dp(this, v); }
    private TextView text(String s, int size, int color) { return Ui.text(this, s, size, color); }
    private Button button(String s, int bg, int fg) { return Ui.button(this, s, bg, fg); }
    private LinearLayout.LayoutParams gap(int top) { return Ui.gap(this, top); }
}
