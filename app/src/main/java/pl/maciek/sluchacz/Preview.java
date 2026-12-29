package pl.maciek.sluchacz;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.util.Collections;

/** Arkusz „co zaraz włączę”: okładka, tytuł, widzowie i na życzenie obraz. */
final class Preview {
    interface Host { void play(String user); void favsChanged(); void login(String user); void tiktok(String user); void again(String user, boolean own); }
    private static final int SECONDS = 30;
    final FrameLayout view;
    private final Context c;
    private final Host host;
    private final LinearLayout sheet;
    private final FrameLayout frame;
    private final TextureView video;
    private final ImageView cover, face;
    private final TextView nick, badge, meta, title, note;
    private final Button go, peek, sound, other;
    private final ImageButton star;
    private final Runnable end = () -> stopVideo("Obraz wyłączył się sam, żeby nie grzać telefonu.");
    private ExoPlayer player;
    private Info info;
    private boolean own, open, muted;
    private int at, tries;
    private long until;
    private String asked;
    /** Schowana aplikacja nie dekoduje obrazu. */
    boolean visible = true;

    Preview(Context c, Host host) {
        this.c = c; this.host = host;
        view = new FrameLayout(c); view.setBackgroundColor(0xA6000000); view.setVisibility(View.GONE);
        view.setOnClickListener(v -> hide());
        sheet = Ui.column(c); sheet.setBackground(Ui.round(c, Ui.CARD, 24)); sheet.setClickable(true);
        int p = Ui.dp(c, 16); sheet.setPadding(p, Ui.dp(c, 8), p, p);
        if (Build.VERSION.SDK_INT >= 28) sheet.setAccessibilityPaneTitle("Podgląd live'a");
        LinearLayout top = Ui.line(c);
        top.addView(new View(c), Ui.wide(c, 0));
        ImageButton close = Ui.icon(c, R.drawable.i_close, "Zamknij podgląd", Ui.TEXT, 0); close.setOnClickListener(v -> hide());
        View bar = new View(c); bar.setBackground(Ui.round(c, Ui.SOFT, 2));
        top.addView(bar, Ui.box(c, 36, 4, 48)); top.addView(new View(c), Ui.wide(c, 0)); top.addView(close, Ui.box(c, 48, 48, 0));
        swipe(top); sheet.addView(top);

        frame = Ui.clip(new FrameLayout(c), 16); frame.setBackgroundColor(0xFF000000);
        cover = Ui.picture(c, 0); video = new TextureView(c); video.setVisibility(View.GONE);
        frame.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        peek = chip("Pokaż obraz"); sound = chip("");
        LinearLayout chips = Ui.line(c); chips.addView(sound); chips.addView(peek, Ui.gapLeft(c, 8));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cp.setMargins(0, 0, Ui.dp(c, 10), Ui.dp(c, 10)); frame.addView(chips, cp);
        sheet.addView(frame, new LinearLayout.LayoutParams(-1, Ui.dp(c, 220)));

        LinearLayout head = Ui.line(c), names = Ui.column(c), live = Ui.line(c);
        face = Ui.picture(c, 24); head.addView(face, Ui.box(c, 48, 48, 0));
        nick = Ui.lines(Ui.head(c, "", 20), 1); badge = Ui.badge(c); meta = Ui.lines(Ui.text(c, "", 14, Ui.DIM), 2);
        live.addView(badge); live.addView(meta, Ui.wide(c, 0));
        names.addView(nick); names.addView(live, Ui.gap(c, 3)); head.addView(names, Ui.wide(c, 12));
        star = Ui.icon(c, R.drawable.i_star, "", Ui.AMBER, 0); head.addView(star, Ui.box(c, 48, 48, 4));
        sheet.addView(head, Ui.gap(c, 14));
        title = Ui.lines(Ui.text(c, "", 16, Ui.TEXT), 3); sheet.addView(title, Ui.gap(c, 10));
        note = Ui.text(c, "", 15, Ui.DIM); sheet.addView(note, Ui.gap(c, 10));
        go = Ui.main(c, "Słuchaj"); sheet.addView(go, Ui.gap(c, 16));
        other = Ui.soft(c, ""); sheet.addView(other, Ui.gap(c, 8));

        go.setOnClickListener(v -> act());
        other.setOnClickListener(v -> { String u = info.user; hide(); host.tiktok(u); });
        peek.setOnClickListener(v -> { if (player != null) stopVideo(""); else { tries = 0; at = 0; startVideo(); } });
        sound.setOnClickListener(v -> { muted = !muted; mute(); });
        star.setOnClickListener(v -> { Store.toggle(c, info.user); star(); host.favsChanged(); });
        ScrollView s = new ScrollView(c); s.addView(sheet); s.setClipToPadding(false); s.setVerticalScrollBarEnabled(false);
        view.addView(s, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    }
    private Button chip(String s) {
        Button b = Ui.soft(c, s); b.setTextSize(14); b.setMinHeight(Ui.dp(c, 48)); b.setMinimumHeight(Ui.dp(c, 48));
        b.setBackground(Ui.touch(c, 0xD9252D45, 24)); b.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0); return b;
    }
    private void swipe(View handle) {
        float[] y = new float[1];
        handle.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) y[0] = e.getRawY();
            else if (e.getAction() == MotionEvent.ACTION_MOVE) sheet.setTranslationY(Math.max(0, e.getRawY() - y[0]));
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                if (e.getRawY() - y[0] > Ui.dp(c, 90)) hide(); else sheet.animate().translationY(0).setDuration(120).start();
            }
            return true;
        });
    }

    boolean shown() { return open; }
    boolean waiting(String user) { return open && info != null && user.equalsIgnoreCase(info.user); }
    void bottom(int px) { int p = Ui.dp(c, 16); sheet.setPadding(p, Ui.dp(c, 8), p, p + px); }

    /** Arkusz pojawia się od razu; resztę dopisuje, gdy TikTok odpowie. */
    void loading(String user, Info old, boolean own, String typed) {
        this.own = own; asked = typed;
        Info i = old;
        if (i == null) { i = new Info(); i.user = user; }
        fill(i, true); appear();
    }
    void show(Info i, boolean own) {
        this.own = own;
        fill(i, false); appear();
        if (own && i.live && !i.locked && !i.video.isEmpty() && player == null) { at = 0; startVideo(); }
    }
    void fail(String msg) {
        note.setText(msg); note.setTextColor(Ui.RED); Ui.see(note, true); Ui.see(badge, false); meta.setText("");
        go.setText("Spróbuj ponownie"); Ui.see(go, true); go.setTag("ponow");
        Ui.see(frame, info != null && !info.art().isEmpty()); Ui.see(face, info != null && !info.avatar.isEmpty());
        Ui.see(title, false); Ui.see(peek, false); Ui.see(sound, false); Ui.see(other, false);
        if (info != null && info.user.equals("live")) { Ui.see(star, false); nick.setText("Link do live'a"); }
        // TikTok odmówił apce: zostaje jego własna strona, którą widać i na której decyduje użytkownik
        if (info != null && !info.user.equals("live") && msg.startsWith("TikTok")) {
            note.setText(msg + "\n\nMożesz otworzyć live'a na stronie TikToka i stamtąd włączyć słuchanie. Tam widać Cię jako widza.");
            other.setText("Otwórz na TikToku"); Ui.see(other, true);
        }
    }
    private void appear() {
        if (open) return;
        open = true;
        view.animate().cancel(); sheet.animate().cancel();
        view.setVisibility(View.VISIBLE); view.setAlpha(0); view.animate().alpha(1).setDuration(120).withEndAction(null).start();
        sheet.setTranslationY(Ui.dp(c, 360));
        sheet.animate().translationY(0).setDuration(180).setInterpolator(new DecelerateInterpolator(2)).start();
    }
    void hide() {
        if (!open) return;
        open = false; stopVideo("");
        sheet.animate().translationY(Ui.dp(c, 360)).setDuration(140).start();
        view.animate().alpha(0).setDuration(140).withEndAction(() -> { if (!open) view.setVisibility(View.GONE); }).start();
    }
    private void fill(Info i, boolean loading) {
        if (info == null || !i.user.equals(info.user)) stopVideo("");
        info = i;
        Ui.see(frame, !i.art().isEmpty() || !i.video.isEmpty() || loading);
        Pics.show(cover, i.art(), 720); Pics.show(face, i.avatar, 160);
        Ui.set(nick, i.name());
        boolean live = i.live && !loading;
        Ui.see(badge, live);
        Ui.set(meta, loading ? "Sprawdzam…" : i.meta()); meta.setPadding(live ? Ui.dp(c, 8) : 0, 0, 0, 0);
        Ui.set(title, i.title); Ui.see(title, i.live && !i.title.isEmpty());
        note.setTextColor(Ui.DIM);
        boolean in = Resolver.cookies.get() != null && !State.relogin;
        String n = "";
        if (live && i.locked) n = Resolver.locked().getMessage() + (in ? "\n„Otwórz na TikToku” pokaże Cię tam jako widza." : "");
        else if (!loading && !i.live && own) n = in ? "Gdy włączysz live'a na drugim telefonie, kliknij „Sprawdź ponownie”."
                : "Jeśli live właśnie trwa, a tu go nie widać, to jest prywatny lub 18+. Zaloguj się kontem, które może go oglądać.";
        Ui.set(note, n); Ui.see(note, !n.isEmpty());
        boolean playing = State.active && i.user.equalsIgnoreCase(State.user);
        go.setTag(live && i.locked || !loading && !i.live && own ? in ? "ponow" : "login" : "graj");
        go.setText("login".equals(go.getTag()) ? "Zaloguj się" : "ponow".equals(go.getTag()) ? "Sprawdź ponownie" : playing ? "Już grasz ten live" : "Słuchaj");
        Ui.see(go, loading ? !own && !"live".equals(i.user) : i.live || own);
        Ui.see(face, loading || !i.avatar.isEmpty()); Ui.see(star, !(loading && i.user.equals("live")));
        other.setText("Otwórz na TikToku"); Ui.see(other, live && in && (i.locked || i.video.isEmpty()));
        Ui.see(peek, live && !i.video.isEmpty()); if (player == null) { Ui.see(sound, false); peek.setText("Pokaż obraz"); }
        star();
    }
    private void act() {
        String u = info.user, a = String.valueOf(go.getTag());
        if (a.equals("login")) { hide(); host.login(u); }
        else if (a.equals("ponow")) host.again(go.getText().toString().startsWith("Spróbuj") && asked != null ? asked : u, own);
        else { hide(); host.play(u); }
    }
    private void star() {
        boolean on = State.favs.contains(info.user);
        Ui.icon(star, on ? R.drawable.i_star_on : R.drawable.i_star, on ? "Usuń z ulubionych" : "Dodaj do ulubionych");
    }

    /** Wołane co chwilę: gorący telefon nie powinien jeszcze dekodować obrazu. */
    void heat() {
        if (player == null || Build.VERSION.SDK_INT < 29) return;
        // własny live bywa oglądany długo, więc dopiero przy mocnym grzaniu
        int h = c.getSystemService(PowerManager.class).getCurrentThermalStatus();
        if (h >= (own ? PowerManager.THERMAL_STATUS_SEVERE : PowerManager.THERMAL_STATUS_MODERATE)) stopVideo("Telefon jest gorący, więc obraz został wyłączony.");
    }
    private void mute() {
        if (player == null) return;
        // wyciszony podgląd w ogóle nie dekoduje dźwięku
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, muted).build());
        sound.setText(muted ? "Włącz dźwięk" : "Wycisz");
    }
    private void startVideo() {
        release();
        if (!visible) return;
        muted = State.active || own; // własny live z drugiego telefonu obok zacząłby piszczeć
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setUserAgent(Resolver.UA).setConnectTimeoutMs(5000).setReadTimeoutMs(6000)
                .setDefaultRequestProperties(Collections.singletonMap("Referer", "https://www.tiktok.com/"));
        player = new ExoPlayer.Builder(c).setMediaSourceFactory(new DefaultMediaSourceFactory(http))
                .setLoadControl(new androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(4000, 8000, 1000, 2000).build()).build();
        ExoPlayer mine = player;
        mute();
        player.setVideoTextureView(video);
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize s) {
                if (s.width == 0 || s.height == 0) return;
                float k = Math.min((float) frame.getWidth() / s.width, (float) frame.getHeight() / s.height);
                video.setLayoutParams(new FrameLayout.LayoutParams(Math.round(s.width * k), Math.round(s.height * k), Gravity.CENTER));
            }
            @Override public void onRenderedFirstFrame() {
                if (mine != player) return;
                tries = 0; cover.setVisibility(View.INVISIBLE); peek.setText("Ukryj obraz"); Ui.see(sound, true); State.log("podgląd obrazu działa");
            }
            @Override public void onPlaybackStateChanged(int st) { if (st == Player.STATE_ENDED && mine == player) nextSource("koniec"); }
            @Override public void onPlayerError(PlaybackException e) { if (mine == player) nextSource(e + " " + e.getCause()); }
        });
        // własny live oglądany jako kontrola: większy obraz i bez wygaszania ekranu
        frame.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(c, own ? 380 : 220)));
        video.setVisibility(View.VISIBLE); video.setKeepScreenOn(own);
        peek.setText("Wczytuję obraz…");
        player.setMediaItem(MediaItem.fromUri(info.video.get(at % info.video.size())));
        player.prepare(); player.play();
        view.removeCallbacks(end);
        // jeden limit na cały podgląd: ponawianie źródeł go nie przedłuża
        if (until == 0) until = android.os.SystemClock.uptimeMillis() + (own ? 180 : SECONDS) * 1000L;
        view.postDelayed(end, Math.max(0, until - android.os.SystemClock.uptimeMillis()));
    }
    private void nextSource(String why) {
        State.log("podgląd: " + why);
        at++; tries++;
        if (tries < Math.max(2, info.video.size()) || (own && tries < 12)) {
            release(); peek.setText("Wczytuję obraz…");
            view.postDelayed(() -> { if (open && player == null && peek.getText().toString().startsWith("Wczyt")) startVideo(); }, tries > 2 ? 2500 : 300);
        } else { stopVideo("TikTok nie oddał obrazu. Dźwięk może działać."); }
    }
    private void release() {
        ExoPlayer p = player; player = null;
        if (p != null) { p.stop(); view.post(p::release); }
    }
    void stopVideo(String why) {
        view.removeCallbacks(end); until = 0;
        release();
        video.setVisibility(View.GONE); video.setKeepScreenOn(false); cover.setVisibility(View.VISIBLE);
        frame.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(c, 220)));
        peek.setText("Pokaż obraz"); Ui.see(sound, false);
        if (!why.isEmpty()) { note.setText(why); note.setTextColor(Ui.DIM); Ui.see(note, true); }
    }
}
