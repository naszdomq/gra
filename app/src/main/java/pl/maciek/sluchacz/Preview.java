package pl.maciek.sluchacz;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import java.util.Collections;

/** Karta „co zaraz włączę”: okładka, tytuł, widzowie i na życzenie krótki podgląd obrazu. */
final class Preview {
    interface Host { void play(String user); void favsChanged(); }
    private static final int SECONDS = 30;
    final LinearLayout view;
    private final Context c;
    private final FrameLayout frame;
    private final TextureView video;
    private final ImageView cover, face;
    private final TextView nick, title, meta;
    private final Button peek, star, go;
    private final Runnable end = this::stopVideo;
    private ExoPlayer player;
    private Info info;

    Preview(Context c, Host host) {
        this.c = c;
        view = Ui.card(c);
        frame = Ui.clip(new FrameLayout(c), false);
        frame.setBackgroundColor(0xFF000000);
        cover = Ui.picture(c, false);
        video = new TextureView(c); video.setVisibility(View.GONE);
        frame.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        view.addView(frame, new LinearLayout.LayoutParams(-1, Ui.dp(c, 250)));

        LinearLayout head = new LinearLayout(c); head.setGravity(Gravity.CENTER_VERTICAL);
        face = Ui.picture(c, true);
        head.addView(face, new LinearLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48)));
        LinearLayout names = Ui.column(c);
        nick = Ui.lines(Ui.text(c, "", 18, Ui.TEXT), 1); nick.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        meta = Ui.lines(Ui.text(c, "", 14, Ui.DIM), 2);
        names.addView(nick); names.addView(meta);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = Ui.dp(c, 12);
        head.addView(names, p);
        view.addView(head, Ui.gap(c, 12));
        title = Ui.lines(Ui.text(c, "", 16, Ui.TEXT), 3);
        view.addView(title, Ui.gap(c, 6));

        go = Ui.button(c, "▶  Słuchaj", Ui.GREEN, Ui.BG);
        go.setOnClickListener(v -> { String u = info.user; hide(); host.play(u); });
        view.addView(go, Ui.gap(c, 10));
        peek = Ui.button(c, "Pokaż obraz", Ui.SOFT, Ui.TEXT); star = Ui.button(c, "", Ui.SOFT, Ui.TEXT);
        Button close = Ui.button(c, "Zamknij", Ui.SOFT, Ui.TEXT);
        peek.setOnClickListener(v -> { if (player == null) startVideo(); else stopVideo(); });
        star.setOnClickListener(v -> { Store.toggle(c, info.user); star(); host.favsChanged(); });
        close.setOnClickListener(v -> hide());
        view.addView(star, Ui.gap(c, 8));
        view.addView(Ui.row(c, peek, close), Ui.gap(c, 8));
        view.setVisibility(View.GONE);
    }

    boolean shown() { return view.getVisibility() == View.VISIBLE; }
    void show(Info i) {
        stopVideo();
        info = i;
        String art = i.cover.isEmpty() ? i.avatar : i.cover;
        Ui.see(frame, !art.isEmpty() || !i.video.isEmpty());
        Pics.show(cover, art, 720); Pics.show(face, i.avatar, 150);
        nick.setText(i.nick.isEmpty() ? "@" + i.user : i.nick + "  @" + i.user);
        meta.setText(i.meta()); meta.setTextColor(i.live ? Ui.GREEN : Ui.DIM);
        title.setText(i.title); Ui.see(title, i.live && !i.title.isEmpty());
        Ui.see(go, i.live); Ui.see(peek, i.live && !i.video.isEmpty());
        star();
        view.setVisibility(View.VISIBLE);
    }
    private void star() { star.setText(State.favs.contains(info.user) ? "★ Usuń z ulubionych" : "☆ Do ulubionych"); }
    void hide() { stopVideo(); view.setVisibility(View.GONE); }

    private void startVideo() {
        if (Build.VERSION.SDK_INT >= 29 && c.getSystemService(PowerManager.class).getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE) {
            meta.setText("Telefon jest gorący, więc obraz zostaje wyłączony"); return;
        }
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setUserAgent(Resolver.UA)
                .setDefaultRequestProperties(Collections.singletonMap("Referer", "https://www.tiktok.com/"));
        player = new ExoPlayer.Builder(c).setMediaSourceFactory(new DefaultMediaSourceFactory(http)).build();
        player.setVolume(State.active ? 0 : 1); // gdy coś już gra, podgląd jest niemy
        player.setVideoTextureView(video);
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize s) {
                if (s.width == 0 || s.height == 0) return;
                float k = Math.min((float) frame.getWidth() / s.width, (float) frame.getHeight() / s.height);
                video.setLayoutParams(new FrameLayout.LayoutParams(Math.round(s.width * k), Math.round(s.height * k), Gravity.CENTER));
            }
            @Override public void onRenderedFirstFrame() { cover.setVisibility(View.INVISIBLE); peek.setText("Ukryj obraz"); State.log("podgląd obrazu działa"); }
            @Override public void onPlayerError(PlaybackException e) { State.log("podgląd: " + e + " " + e.getCause()); stopVideo(); peek.setText("Brak obrazu"); }
        });
        video.setVisibility(View.VISIBLE);
        peek.setText("Wczytuję…");
        player.setMediaItem(MediaItem.fromUri(info.video));
        player.prepare(); player.play();
        view.postDelayed(end, SECONDS * 1000); // sam się wyłącza, żeby nie grzać telefonu
    }
    void stopVideo() {
        view.removeCallbacks(end);
        if (player != null) { player.release(); player = null; }
        video.setVisibility(View.GONE); cover.setVisibility(View.VISIBLE); peek.setText("Pokaż obraz");
    }
}
