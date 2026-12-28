package pl.maciek.sluchacz;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

/** Prawdziwa strona TikToka. Hasło wpisuje się na niej; aplikacja go nie czyta ani nie zapisuje. */
public final class WebActivity extends Activity {
    private WebView web;

    /** Ciasteczka TikToka albo null, gdy nikt nie jest zalogowany. */
    static String session() {
        String c = CookieManager.getInstance().getCookie("https://www.tiktok.com/");
        return c != null && c.matches("(?s)(.*;\\s*)?sessionid=[^;\\s]+.*") ? c : null;
    }
    static void logout(Runnable done) {
        WebStorage.getInstance().deleteAllData();
        CookieManager.getInstance().removeAllCookies(ok -> { CookieManager.getInstance().flush(); done.run(); });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101418);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true); s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        s.setUserAgentString(Resolver.UA);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            // strona próbuje otwierać aplikację TikTok przez własne adresy; zostajemy przy https
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !"https".equals(r.getUrl().getScheme());
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout bar = new LinearLayout(this);
        Button back = new Button(this), listen = new Button(this);
        back.setText("Gotowe"); back.setAllCaps(false);
        listen.setText("Słuchaj tego live'a"); listen.setAllCaps(false);
        back.setOnClickListener(v -> finish());
        listen.setOnClickListener(v -> listen());
        bar.addView(back, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(listen, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        root.addView(bar);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom()); return in;
        });
        setContentView(root);
        web.loadUrl(session() == null ? "https://www.tiktok.com/login" : "https://www.tiktok.com/live");
    }
    private void listen() {
        String u = web.getUrl();
        if (u == null || !u.matches("https://www\\.tiktok\\.com/@[^/?]+/live.*")) {
            Toast.makeText(this, "Najpierw otwórz konkretnego live'a", Toast.LENGTH_SHORT).show();
            return;
        }
        startService(new Intent(this, PlayerService.class).setAction(PlayerService.PLAY).putExtra("target", u));
        finish();
    }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
    @Override protected void onPause() { super.onPause(); CookieManager.getInstance().flush(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
}
