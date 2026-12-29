package pl.maciek.sluchacz;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;

/**
 * Prawdziwa strona TikToka. Hasło wpisuje się na niej; aplikacja go nie czyta ani nie zapisuje.
 * Trzy tryby: przeglądanie live'ów, logowanie i oglądanie jednego live'a z ograniczeniem.
 */
public final class WebActivity extends Activity {
    static final String LOGIN = "login", WATCH = "watch", AUTO = "auto";
    private WebView web;
    private Button listen;
    private String watch;
    private boolean login, handed, stopping, auto;
    private volatile boolean here = true;

    /** Ciasteczka TikToka albo null, gdy nikt nie jest zalogowany. */
    static String session() {
        String c;
        try { c = CookieManager.getInstance().getCookie("https://www.tiktok.com/"); }
        catch (RuntimeException e) { return null; } // przeglądarka systemowa właśnie się aktualizuje
        return c != null && c.matches("(?s)(.*;\\s*)?sessionid=[^;\\s]+.*") ? c : null;
    }
    static void logout(Activity a, Runnable done) {
        Store.account(a, false);
        Resolver.forget();
        WebStorage.getInstance().deleteAllData();
        WebView w = new WebView(a); w.clearCache(true); w.destroy();
        CookieManager.getInstance().removeAllCookies(ok -> { CookieManager.getInstance().flush(); done.run(); });
    }
    private static boolean allowed(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        for (String s : new String[]{"tiktok.com", "accounts.google.com", "facebook.com", "appleid.apple.com", "instagram.com", "twitter.com", "x.com"})
            if (h.equals(s) || h.endsWith("." + s)) return true;
        return false;
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Store.init(this);
        watch = getIntent().getStringExtra(WATCH);
        login = getIntent().getBooleanExtra(LOGIN, false);
        auto = getIntent().getBooleanExtra(AUTO, false);
        LinearLayout root = Ui.column(this); root.setBackgroundColor(Ui.BG);
        LinearLayout top = Ui.line(this);
        ImageButton close = Ui.icon(this, R.drawable.i_close, "Zamknij", Ui.TEXT, 0); close.setOnClickListener(v -> finish());
        top.addView(close, Ui.box(this, 56, 56, 0));
        LinearLayout names = Ui.column(this);
        names.addView(Ui.head(this, login ? "Zaloguj się do TikToka" : watch != null ? "Live @" + watch : "Wybierz live'a", 17));
        if (auto) names.addView(Ui.text(this, "Łączę przez stronę i włączę słuchanie...", 13, Ui.LIVE));
        TextView host = Ui.text(this, "www.tiktok.com", 13, Ui.DIM); names.addView(host);
        top.addView(names, Ui.wide(this, 4));
        root.addView(top);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 3)));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        s.setUserAgentString(Resolver.UA);
        // na liście obraz stoi, żeby nie grzać; przy oglądaniu jednego live'a ma ruszyć sam
        s.setMediaPlaybackRequiresUserGesture(watch == null);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) { bar.setProgress(p); bar.setVisibility(p < 100 ? View.VISIBLE : View.INVISIBLE); }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!"https".equals(r.getUrl().getScheme())) return true; // strona próbuje otworzyć aplikację TikTok
                if (!r.isForMainFrame()) return false;
                if (chosen(r.getUrl().toString())) return true;
                return !allowed(r.getUrl().getHost()); // obca strona mogłaby udawać logowanie
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                // strumień przypisujemy twórcy tylko, dopóki to jego strona
                if (watch != null) here = url.toLowerCase(Locale.ROOT).startsWith("https://www.tiktok.com/@" + watch.toLowerCase(Locale.ROOT) + "/live");
                step(url);
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap i) { host.setText(String.valueOf(android.net.Uri.parse(url).getHost())); }
            @Override public void onPageFinished(WebView v, String url) {
                step(url);
                // strona na komputer: niech zmieści się cała w ekranie telefonu
                if (!login) v.evaluateJavascript("(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}m.content='width=" + (watch == null ? 820 : 900) + "';})()", null);
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) Toast.makeText(WebActivity.this, "TikTok się nie wczytał. Sprawdź internet.", Toast.LENGTH_LONG).show();
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                // Własna sesja użytkownika otworzyła live'a: ten sam adres pozwala słuchać go przy zgaszonym ekranie.
                if (watch != null && here && r.getUrl().getPath() != null && r.getUrl().getPath().endsWith(".flv") && Resolver.seen(watch, r.getUrl().toString()))
                    runOnUiThread(() -> {
                        if (stopping) return;
                        stopping = true;
                        if (auto) { // nic nie klikasz: od razu włącz słuchanie i zamknij stronę (mniej grzania)
                            startService(new Intent(WebActivity.this, PlayerService.class).setAction(PlayerService.PLAY).putExtra("target", watch));
                            finish();
                            return;
                        }
                        if (listen == null) return;
                        listen.setVisibility(View.VISIBLE);
                        // obraz na stronie grzeje telefon, więc po 3 minutach ją zamykamy; przycisk zostaje
                        listen.postDelayed(() -> { if (web != null) web.loadUrl("about:blank"); }, 180_000);
                    });
                return null;
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                State.log("strona TikToka się wyłączyła"); web = null; ((ViewGroup) v.getParent()).removeView(v); v.destroy(); finish(); return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        listen = Ui.main(this, "Słuchaj ze zgaszonym ekranem"); listen.setVisibility(View.GONE);
        listen.setOnClickListener(v -> {
            startService(new Intent(this, PlayerService.class).setAction(PlayerService.PLAY).putExtra("target", watch)); finish();
        });
        LinearLayout.LayoutParams p = Ui.gap(this, 8); p.setMargins(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        root.addView(listen, p);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom()); return in;
        });
        setContentView(root);
        String url = login ? "https://www.tiktok.com/login" : watch != null ? "https://www.tiktok.com/@" + watch + "/live" : "https://www.tiktok.com/live";
        // wygasła sesja: bez wyczyszczenia ekran logowania zamknąłby się od razu
        if (login && State.relogin && session() != null) CookieManager.getInstance().removeAllCookies(ok -> { if (web != null) web.loadUrl(url); });
        else web.loadUrl(url);
    }
    private void step(String url) {
        if (login && !handed && session() != null) {
            handed = true;
            Toast.makeText(this, "Zalogowano", Toast.LENGTH_SHORT).show();
            web.postDelayed(this::finish, 600);
        } else chosen(url);
    }
    /** Wybrany live otwiera się w naszym podglądzie, a nie na stronie, która lubi ładować bez końca. */
    private boolean chosen(String url) {
        if (login || watch != null || url == null || !url.matches("https://www\\.tiktok\\.com/@[^/?]+/live.*")) return false;
        if (handed) return true;
        handed = true;
        String nick = Resolver.userFromText(url);
        web.post(() -> {
            if (web != null) web.stopLoading();
            startActivity(new Intent(this, MainActivity.class).setAction(MainActivity.LOOK).putExtra("target", nick)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        });
        return true;
    }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed(); }
    @Override protected void onPause() {
        super.onPause();
        if (web != null) { web.onPause(); web.pauseTimers(); }
        CookieManager.getInstance().flush();
        Store.account(this, session() != null);
    }
    @Override protected void onResume() { super.onResume(); if (web != null) { web.onResume(); web.resumeTimers(); } }
    @Override protected void onDestroy() {
        if (web != null) { web.resumeTimers(); ((ViewGroup) web.getParent()).removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }
}
