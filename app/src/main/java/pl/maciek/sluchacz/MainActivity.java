package pl.maciek.sluchacz;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int BG = 0xFF101418, CARD = 0xFF1B2229, TEXT = 0xFFF1F5F4, DIM = 0xFFA3B0B5, GREEN = 0xFF4FD1A5;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private EditText input;
    private TextView who, status, info;
    private Button stop, star, login, logout;
    private LinearLayout favs;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); main.postDelayed(this, 500); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("ulubieni", MODE_PRIVATE);
        LinearLayout root = column();
        root.setPadding(dp(20), dp(24), dp(20), dp(32));

        TextView title = text("Słuchacz Live", 26, TEXT); title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("Sam dźwięk z live'ów. Możesz zgasić ekran.", 15, DIM));

        input = new EditText(this);
        input.setHint("Nick lub link do live'a");
        input.setTextColor(TEXT); input.setHintTextColor(DIM); input.setTextSize(17);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setBackground(round(CARD)); input.setPadding(dp(16), dp(14), dp(16), dp(14));
        input.setOnEditorActionListener((v, a, e) -> { play(input.getText().toString()); return true; });
        root.addView(input, gap(20));
        Button go = button("Słuchaj", GREEN, BG);
        go.setOnClickListener(v -> play(input.getText().toString()));
        root.addView(go, gap(10));

        LinearLayout now = column();
        now.setBackground(round(CARD)); now.setPadding(dp(16), dp(16), dp(16), dp(16));
        who = text("", 20, TEXT); who.setTypeface(Typeface.DEFAULT_BOLD);
        status = text("", 16, GREEN); info = text("", 14, DIM);
        now.addView(who); now.addView(status); now.addView(info);
        LinearLayout row = new LinearLayout(this);
        stop = button("Stop", 0xFF303A42, TEXT); star = button("", 0xFF303A42, TEXT);
        stop.setOnClickListener(v -> startService(new Intent(this, PlayerService.class).setAction(PlayerService.STOP)));
        star.setOnClickListener(v -> toggle(State.user));
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(52), 1); half.rightMargin = dp(8);
        row.addView(stop, half); row.addView(star, new LinearLayout.LayoutParams(0, dp(52), 1));
        now.addView(row, gap(12));
        root.addView(now, gap(20));

        root.addView(text("Ulubieni", 18, TEXT), gap(24));
        favs = column(); root.addView(favs);

        root.addView(text("Konto TikTok", 18, TEXT), gap(24));
        root.addView(text("Nieobowiązkowe. Przydaje się do live'ów tylko dla zalogowanych.", 15, DIM));
        login = button("", CARD, TEXT);
        login.setOnClickListener(v -> startActivity(new Intent(this, WebActivity.class)));
        root.addView(login, gap(8));
        logout = button("Wyloguj z tej aplikacji", CARD, TEXT);
        logout.setOnClickListener(v -> WebActivity.logout(this::refresh));
        root.addView(logout, gap(8));

        Button bat = button("Ustawienia baterii dla aplikacji", CARD, TEXT);
        bat.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        root.addView(bat, gap(28));
        Button rep = button("Wyślij raport", CARD, TEXT);
        rep.setOnClickListener(v -> report());
        root.addView(rep, gap(10));

        ScrollView s = new ScrollView(this); s.setFillViewport(true); s.setBackgroundColor(BG); s.addView(root);
        s.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom()); return in;
        });
        setContentView(s);
        showFavs();
        if (b == null) shared(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); shared(i); }
    @Override protected void onStart() { super.onStart(); main.post(tick); }
    @Override protected void onStop() { super.onStop(); main.removeCallbacks(tick); }

    private void shared(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())
                || (i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String t = i.getStringExtra(Intent.EXTRA_TEXT);
        // startService działa pewnie dopiero, gdy okno jest już na wierzchu
        if (t != null) main.post(() -> play(t));
    }
    private void play(String t) {
        t = t.trim();
        if (t.isEmpty()) { State.status = "Wpisz nick albo wklej link"; refresh(); return; }
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.setText(""); input.clearFocus();
        startService(new Intent(this, PlayerService.class).setAction(PlayerService.PLAY).putExtra("target", t));
    }
    private void refresh() {
        String u = State.user;
        who.setText(u.isEmpty() ? "Nic nie gra" : "@" + u);
        String st = State.status;
        if (State.active && st.equals("Gra") && !State.playing) st = "Pauza lub buforowanie";
        status.setText(st);
        status.setVisibility(st.isEmpty() ? View.GONE : View.VISIBLE);
        info.setVisibility(State.active ? View.VISIBLE : View.GONE);
        info.setText(String.format(new Locale("pl"), "Pobrano %.1f MB · %s", State.bytes.get() / 1e6,
                State.sawVideo ? "obraz jest pobierany, ale pomijany" : "tylko dźwięk"));
        boolean in = WebActivity.session() != null;
        login.setText(in ? "Zalogowano ✓  Przeglądaj TikToka" : "Zaloguj się");
        logout.setVisibility(in ? View.VISIBLE : View.GONE);
        stop.setEnabled(State.active); stop.setAlpha(State.active ? 1 : .4f);
        star.setEnabled(!u.isEmpty()); star.setAlpha(u.isEmpty() ? .4f : 1);
        star.setText(list().contains(u) ? "★ Usuń" : "☆ Ulubiony");
    }
    private List<String> list() {
        List<String> l = new ArrayList<>();
        for (String s : prefs.getString("lista", "").split("\n")) if (!s.isEmpty()) l.add(s);
        return l;
    }
    private void toggle(String u) {
        if (u.isEmpty()) return;
        List<String> l = list();
        if (!l.remove(u)) l.add(u);
        prefs.edit().putString("lista", String.join("\n", l)).apply();
        showFavs(); refresh();
    }
    private void showFavs() {
        favs.removeAllViews();
        List<String> l = list();
        if (l.isEmpty()) favs.addView(text("Włącz live'a i kliknij ☆, a twórca pojawi się tutaj.", 15, DIM));
        for (String u : l) {
            Button b = button("▶  @" + u, CARD, TEXT);
            b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START); b.setPadding(dp(16), 0, dp(16), 0);
            b.setOnClickListener(v -> play(u));
            favs.addView(b, gap(8));
        }
    }
    private void report() {
        String r = "Raport Słuchacz Live\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + "\nStan: " + State.status + ", pobrano " + State.bytes.get() / 1000 + " kB, obraz: " + State.sawVideo + ", zalogowany: " + (WebActivity.session() != null) + "\n\n" + State.report();
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r), "Wyślij raport"));
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setPadding(0, dp(3), 0, dp(3)); return t;
    }
    private GradientDrawable round(int c) { GradientDrawable d = new GradientDrawable(); d.setColor(c); d.setCornerRadius(dp(14)); return d; }
    private Button button(String s, int bg, int fg) {
        Button b = new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(16); b.setTextColor(fg);
        b.setBackground(round(bg)); b.setStateListAnimator(null); b.setMinHeight(dp(52)); return b;
    }
    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(top); return p;
    }
}
