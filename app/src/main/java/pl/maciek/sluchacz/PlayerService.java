package pl.maciek.sluchacz;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.ts.AdtsExtractor;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import java.io.IOException;

public final class PlayerService extends MediaSessionService {
    static final String PLAY = "pl.maciek.sluchacz.PLAY", STOP = "pl.maciek.sluchacz.STOP";
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile String target = "";
    private ExoPlayer player;
    private MediaSession session;
    private long pausedAt;
    private final Runnable idleStop = this::finish;

    @Override public void onCreate() {
        super.onCreate();
        Resolver.cookies = WebActivity::session;
        Hook.init();
        DataSource.Factory data = () -> new Source(target);
        ExtractorsFactory ex = () -> new Extractor[] {new AdtsExtractor()};
        ProgressiveMediaSource.Factory sources = new ProgressiveMediaSource.Factory(data, ex);
        sources.setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy() {
            @Override public long getRetryDelayMsFor(LoadErrorInfo info) {
                // ponowne łączenie robi LiveAudio; tu tylko start od nowa po zmianie formatu
                return info.exception instanceof LiveAudio.ConfigChanged ? 200 : C.TIME_UNSET;
            }
        });
        player = new ExoPlayer.Builder(this).setMediaSourceFactory(sources).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_NETWORK);
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean playing) {
                State.playing = playing;
                if (playing) title();
            }
            @Override public void onPlayWhenReadyChanged(boolean play, int reason) {
                main.removeCallbacks(idleStop);
                if (!play) {
                    pausedAt = SystemClock.elapsedRealtime();
                    main.postDelayed(idleStop, 10 * 60_000);
                } else if (pausedAt > 0) {
                    boolean stale = SystemClock.elapsedRealtime() - pausedAt > 5000;
                    pausedAt = 0;
                    // po pauzie wracamy do tego, co leci teraz, a nie do starego bufora
                    if (stale) { player.stop(); player.seekToDefaultPosition(); player.prepare(); }
                }
            }
            @Override public void onPlayerError(PlaybackException e) {
                String msg = "Błąd odtwarzania. Wyślij raport.";
                for (Throwable t = e; t != null; t = t.getCause()) {
                    State.log("odtwarzacz: " + t);
                    if (t instanceof LiveException) msg = t.getMessage();
                }
                State.status = msg;
                finish();
            }
        });
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaSession.Builder(this, player).setSessionActivity(open).build();
        addSession(session);
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo c) { return session; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (PLAY.equals(a)) {
            target = String.valueOf(i.getStringExtra("target"));
            pausedAt = 0;
            main.removeCallbacks(idleStop);
            String nick = Resolver.userFromText(target);
            State.user = nick == null ? "" : nick;
            State.bytes.set(0); State.sawVideo = false; State.active = true; State.status = "Łączę…";
            player.stop();
            player.setMediaItem(item(State.user));
            player.prepare();
            player.play();
            return START_NOT_STICKY;
        }
        if (STOP.equals(a)) { State.status = ""; finish(); return START_NOT_STICKY; }
        super.onStartCommand(i, flags, id);
        return START_NOT_STICKY;
    }

    private static MediaItem item(String user) {
        return new MediaItem.Builder().setMediaId("live").setUri(Uri.parse("live://tiktok"))
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(user.isEmpty() ? "Live" : "@" + user).setArtist("Słuchacz Live").build()).build();
    }
    private void title() {
        MediaItem now = player.getCurrentMediaItem();
        if (now == null || State.user.isEmpty() || ("@" + State.user).contentEquals(String.valueOf(now.mediaMetadata.title))) return;
        target = State.user;
        player.replaceMediaItem(0, item(State.user));
    }
    private void finish() {
        main.removeCallbacks(idleStop);
        State.active = false; State.playing = false;
        player.stop();
        player.clearMediaItems();
        stopSelf();
    }
    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        State.active = false; State.playing = false;
        session.release();
        player.release();
        super.onDestroy();
    }

    private static final class Source implements DataSource {
        private final String target;
        private LiveAudio live;
        Source(String target) { this.target = target; }
        @Override public void addTransferListener(TransferListener l) { }
        @Override public long open(DataSpec spec) throws IOException {
            live = new LiveAudio(target);
            live.open();
            return C.LENGTH_UNSET;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException { return live.read(b, off, len); }
        @Override public Uri getUri() { return live == null ? null : Uri.parse("live://tiktok"); }
        @Override public void close() { if (live != null) live.close(); live = null; }
    }
}
