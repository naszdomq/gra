package pl.maciek.sluchacz;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.audiofx.DynamicsProcessing;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorsFactory;
import androidx.media3.extractor.ts.AdtsExtractor;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionResult;
import com.google.common.collect.ImmutableList;
import androidx.media3.session.MediaSessionService;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;

public final class PlayerService extends MediaSessionService {
    static final String P = "pl.maciek.sluchacz.", PLAY = P + "PLAY", STOP = P + "STOP", TOGGLE = P + "TOGGLE",
            SLEEP = P + "SLEEP", SOUND = P + "SOUND";
    private static final SessionCommand END = new SessionCommand(P + "END", Bundle.EMPTY);
    private static final String WAIT = "*wait";
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private MediaSession session;
    private DynamicsProcessing effect;
    private long pausedAt, lostFocusAt, stuckAt, playedAt;
    private long debt, seenAt, lastPos = -1, jumpedAt;
    private int kicks, faults;
    private boolean ever, resumed, restart;
    private String target = "";
    private final Runnable idleStop = () -> finish("");
    private final Runnable tick = this::tick;

    @Override public void onCreate() {
        super.onCreate();
        Store.init(this);
        headset(true); // przed utworzeniem sesji, bo sesja szuka go tylko raz
        DataSource.Factory data = Source::new;
        ExtractorsFactory ex = () -> new Extractor[] {new AdtsExtractor()};
        ProgressiveMediaSource.Factory sources = new ProgressiveMediaSource.Factory(data, ex);
        sources.setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy() {
            // ponowne łączenie robi LiveAudio, więc błąd, który tu dotarł, jest ostateczny
            @Override public long getRetryDelayMsFor(LoadErrorInfo info) { return C.TIME_UNSET; }
        });
        player = new ExoPlayer.Builder(this).setMediaSourceFactory(sources)
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(50_000, 50_000, 1500, 2500).build()).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setWakeMode(C.WAKE_MODE_NETWORK);
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean playing) {
                State.playing = playing;
                if (playing) Store.prefs(PlayerService.this).edit().putBoolean("gral", true).apply();
                if (playing) { stuckAt = 0; playedAt = SystemClock.elapsedRealtime(); ever = true; }
                else stuckAt = SystemClock.elapsedRealtime();
                main.removeCallbacks(tick); main.postDelayed(tick, 1000);
                if (playing) { Store.heard(PlayerService.this, State.user); describe(); }
            }
            @Override public void onPlayWhenReadyChanged(boolean play, int reason) {
                main.removeCallbacks(idleStop);
                State.paused = !play;
                if (!play) {
                    Store.prefs(PlayerService.this).edit().putBoolean("gral", false).apply();
                    pausedAt = SystemClock.elapsedRealtime();
                    main.postDelayed(idleStop, 10 * 60_000);
                } else if (pausedAt > 0) {
                    boolean stale = SystemClock.elapsedRealtime() - pausedAt > 5000;
                    pausedAt = 0;
                    // po pauzie wracamy do tego, co leci teraz, a nie do starego bufora
                    if (stale || restart) again();
                }
            }
            @Override public void onPlaybackSuppressionReasonChanged(int reason) { // np. rozmowa telefoniczna
                State.held = reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE;
                stuckAt = SystemClock.elapsedRealtime();
                if (reason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS) lostFocusAt = SystemClock.elapsedRealtime();
                else if (lostFocusAt > 0) {
                    boolean stale = SystemClock.elapsedRealtime() - lostFocusAt > 5000;
                    lostFocusAt = 0;
                    if ((stale || restart) && player.getPlayWhenReady()) again();
                }
            }
            @Override public void onMediaItemTransition(MediaItem m, int reason) {
                // „następny” ze słuchawek, auta albo powiadomienia
                if (player.getCurrentMediaItemIndex() == 1) main.post(() -> begin(LiveAudio.NEXT, true));
            }
            @Override public void onPlayerError(PlaybackException e) {
                String msg = "Coś przerwało dźwięk. Wyślij raport.";
                boolean offline = false, live = false;
                for (Throwable t = e; t != null; t = t.getCause()) {
                    State.log("odtwarzacz: " + t);
                    if (t instanceof LiveAudio.ConfigChanged) { again(); return; }
                    if (t instanceof LiveException) { msg = t.getMessage(); live = true; }
                    offline |= t instanceof LiveException.Offline;
                }
                if (offline && (State.heard || resumed)) {
                    if (State.heard) msg = "Twórca zakończył live'a";
                    if (Store.on(PlayerService.this, "nastepny") && others()) { begin(LiveAudio.NEXT, true); return; }
                    finish(msg); State.bad = false; return;
                }
                if (!live && faults++ < 3) { LiveAudio.blame(); again(); return; }
                finish(msg);
            }
        });
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).setAction(MainActivity.PLAYER),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        CommandButton end = new CommandButton.Builder().setDisplayName("Zatrzymaj").setIconResId(R.drawable.i_stop).setSessionCommand(END).build();
        session = new MediaSession.Builder(this, player).setSessionActivity(open).setCustomLayout(ImmutableList.of(end)).setCallback(new MediaSession.Callback() {
            @Override public MediaSession.ConnectionResult onConnect(MediaSession s, MediaSession.ControllerInfo c) {
                return new MediaSession.ConnectionResult.AcceptedResultBuilder(s).setAvailableSessionCommands(
                        MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(END).build()).build();
            }
            @Override public ListenableFuture<SessionResult> onCustomCommand(MediaSession s, MediaSession.ControllerInfo c, SessionCommand cmd, Bundle args) {
                if (END.customAction.equals(cmd.customAction)) finish("");
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(
                    MediaSession s, MediaSession.ControllerInfo c) {
                List<String> l = Store.recent(PlayerService.this);
                if (l.isEmpty()) return Futures.immediateFailedFuture(new IllegalStateException("nic jeszcze nie grało"));
                State.log("wznowienie przyciskiem: " + l.get(0));
                reset(l.get(0)); resumed = true;
                main.removeCallbacks(tick); main.postDelayed(tick, 1000);
                return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(items(l.get(0)), 0, 0));
            }
        }).build();
        addSession(session);
        setListener(new Listener() {
            @Override public void onForegroundServiceStartNotAllowedException() { State.log("system nie pozwolił grać w tle"); }
        });
        sound();
    }

    @Override public MediaSession onGetSession(MediaSession.ControllerInfo c) { return session; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null || i.getAction() == null ? "" : i.getAction();
        switch (a) {
            case PLAY: begin(String.valueOf(i.getStringExtra("target")), true); break;
            case STOP: finish(""); break;
            case TOGGLE: if (State.active) player.setPlayWhenReady(!player.getPlayWhenReady()); else stopSelf(); break;
            case SLEEP:
                int m = i.getIntExtra("minutes", 0);
                if (!State.active) { stopSelf(); break; }
                State.sleepAt = m == 0 ? 0 : SystemClock.elapsedRealtime() + m * State.minute;
                State.sleepMin = m;
                player.setVolume(1);
                main.removeCallbacks(tick); tick();
                break;
            case SOUND: sound(); if (!State.active) stopSelf(); break;
            default: super.onStartCommand(i, flags, id);
        }
        return START_NOT_STICKY;
    }

    /** Przycisk na słuchawkach lub w aucie wznawia ostatniego live'a. Bez żadnego w pamięci nie miałby czego wznowić, więc wtedy jest wyłączony. */
    private void headset(boolean on) {
        ComponentName n = new ComponentName(this, "androidx.media3.session.MediaButtonReceiver");
        int want = on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        if (getPackageManager().getComponentEnabledSetting(n) != want) getPackageManager().setComponentEnabledSetting(n, want, PackageManager.DONT_KILL_APP);
    }

    private boolean others() {
        for (String u : State.favs) if (!u.equals(State.user)) return true;
        return false;
    }
    private void reset(String target) {
        if (!State.user.isEmpty()) State.skip = State.user;
        String nick = LiveAudio.NEXT.equals(target) ? null : Resolver.userFromText(target);
        State.user = nick == null ? "" : nick;
        Info r = State.ready; State.info = r != null && r.user.equals(State.user) ? r : null; State.heard = false; State.sawVideo = false;
        this.target = target; debt = 0; faults = 0; restart = false; lastPos = -1; seenAt = SystemClock.elapsedRealtime();
        kicks = 0; ever = false; resumed = false; stuckAt = SystemClock.elapsedRealtime();
        State.held = false; State.bytes.set(0); State.startedAt = SystemClock.elapsedRealtime();
        State.active = true; State.paused = false; State.say("Łączę…", false);
    }
    private void begin(String target, boolean fresh) {
        pausedAt = 0; lostFocusAt = 0; restart = false;
        main.removeCallbacks(idleStop);
        if (fresh) reset(target);
        // bez stop(): odtwarzacz ani na chwilę nie traci pierwszego planu
        player.setMediaItems(items(target), true);
        player.setPlaybackSpeed(1);
        player.prepare();
        player.play();
        if (!player.getPlayWhenReady()) { // system nie oddał nam dźwięku, np. trwa rozmowa
            State.paused = true; pausedAt = SystemClock.elapsedRealtime(); main.postDelayed(idleStop, 600_000);
        }
        main.removeCallbacks(tick); main.postDelayed(tick, 1000);
    }
    /** Ten sam twórca od bieżącej chwili. */
    private void again() {
        // w pauzie i podczas rozmowy tylko zapamiętujemy, żeby samo nie zaczęło grać
        if (!player.getPlayWhenReady() || State.held) { restart = true; return; }
        State.log("od bieżącej chwili"); begin(State.user.isEmpty() ? target : State.user, false);
    }

    private List<MediaItem> items(String target) {
        int g = State.gen.incrementAndGet();
        List<MediaItem> l = new ArrayList<>();
        l.add(item(g, target));
        if (others()) l.add(item(g, WAIT)); // dzięki temu system pokazuje przycisk „następny”
        return l;
    }
    private static MediaItem item(int g, String target) {
        String t = target.startsWith("*") ? "Następny ulubiony" : State.user.isEmpty() ? "Live" : "@" + State.user;
        return new MediaItem.Builder().setMediaId(target).setUri(new Uri.Builder().scheme("live").authority("x")
                        .appendQueryParameter("g", "" + g).appendQueryParameter("t", target).build())
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(t).setArtist("Słuchacz Live").build()).build();
    }
    /** Tytuł i okładka w powiadomieniu oraz na ekranie blokady. */
    private void describe() {
        MediaItem now = player.getCurrentMediaItem();
        Info i = State.info;
        if (now == null || i == null || player.getCurrentMediaItemIndex() != 0) return;
        String who = i.nick.isEmpty() ? "@" + i.user : i.nick, title = i.title.isEmpty() ? who : i.title;
        if (title.contentEquals(String.valueOf(now.mediaMetadata.title))) return;
        String art = i.cover.isEmpty() ? i.avatar : i.cover;
        player.replaceMediaItem(0, now.buildUpon().setMediaMetadata(new MediaMetadata.Builder().setTitle(title).setArtist(who)
                .setArtworkUri(art.isEmpty() ? null : Uri.parse(art)).build()).build());
    }

    private void tick() {
        main.removeCallbacks(tick);
        if (!State.active) return;
        long next = 5000;
        // ulubiony dodany lub usunięty w trakcie słuchania
        int count = player.getMediaItemCount();
        if (count == 1 && others()) player.addMediaItem(item(State.gen.get(), WAIT));
        else if (count == 2 && !others() && player.getCurrentMediaItemIndex() == 0) player.removeMediaItem(1);
        if (State.sleepAt > 0) {
            long left = State.sleepAt - SystemClock.elapsedRealtime(), fade = State.minute / 2;
            if (left <= 0) { finish("Minutnik wyłączył live'a"); State.bad = false; return; }
            if (left < fade) player.setVolume(Math.max(0.02f, (float) left / fade));
            next = left < fade + 5000 ? Math.min(1000, Math.max(50, fade / 20)) : 5000;
        }
        if (watch()) return;
        if (!player.isPlaying()) { if (player.getPlayWhenReady()) next = Math.min(next, 1000); }
        else {
            if (SystemClock.elapsedRealtime() - playedAt > 20_000) { kicks = 0; faults = 0; }
            describe();
            // po zerwaniach zbiera się opóźnienie: nadrabiamy je niesłyszalnie szybszym graniem
            long ahead = player.getTotalBufferedDuration();
            float speed = player.getPlaybackParameters().speed;
            if (ahead > 30_000 && SystemClock.elapsedRealtime() - jumpedAt > 60_000) { jumpedAt = SystemClock.elapsedRealtime(); again(); return; }
            if (ahead > 14_000 && speed == 1) player.setPlaybackSpeed(1.07f);
            else if (ahead < 6_000 && speed != 1) player.setPlaybackSpeed(1);
        }
        main.postDelayed(tick, next);
    }

    /**
     * Strażnik ładowania: zmienia źródło, a gdy to nic nie daje, mówi o tym wprost. Liczy tylko czas prawdziwego czekania.
     * Prawda = zaczęto od nowa albo zakończono, ten tick już nic nie robi.
     */
    private boolean watch() {
        long now = SystemClock.elapsedRealtime(), dt = Math.min(now - seenAt, 6000), pos = player.getCurrentPosition();
        seenAt = now;
        boolean playing = player.isPlaying(), moving = playing && pos != lastPos;
        lastPos = pos;
        String s = State.status;
        if (!player.getPlayWhenReady() || State.held || s.startsWith("Szukam") || s.startsWith("Live się przerwał")
                || getSystemService(android.net.ConnectivityManager.class).getActiveNetwork() == null) { stuckAt = now; return false; }
        if (moving) { stuckAt = now; debt = Math.max(0, debt - dt / 2); return false; }
        debt += dt;
        if (debt > (ever ? 180_000 : Math.max(15_000, 32 * LiveAudio.step))) {
            State.log("strażnik: poddaję się");
            finish(ever ? "Dźwięk ciągle się urywa. Spróbuj ponownie za chwilę." : "Live trwa, ale TikTok nie oddaje dźwięku. Spróbuj ponownie.");
            return true;
        }
        // połączenie twierdzi, że gra, a dźwięku dalej nie ma
        if (s.equals("Gra") && now - stuckAt > 9000) {
            State.log("strażnik: zmieniam źródło"); kicks++; LiveAudio.blame();
            if (playing && kicks >= 2 && effect != null) { effect.release(); effect = null; }
            again(); stuckAt = now; return true;
        }
        return false;
    }

    /** Wyrównanie głośności (krzyki ciszej) i wyraźniejsza mowa (mniej dudnienia, więcej sylab). */
    private void sound() {
        if (effect != null) { effect.release(); effect = null; }
        boolean level = Store.on(this, "glosnosc"), voice = Store.on(this, "glos");
        if (Build.VERSION.SDK_INT < 28 || !level && !voice) return;
        try {
            DynamicsProcessing.Config.Builder b = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, voice, voice ? 4 : 0, level, level ? 1 : 0, false, 0, true);
            if (voice) {
                DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, 4);
                float[][] bands = {{150, -8}, {1200, 0}, {4500, 5}, {20000, -1}};
                for (int k = 0; k < 4; k++) eq.setBand(k, new DynamicsProcessing.EqBand(true, bands[k][0], bands[k][1]));
                b.setPreEqAllChannelsTo(eq);
            }
            if (level) b.setMbcAllChannelsTo(mbc());
            b.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1, 60, 10, -2, 0));
            effect = new DynamicsProcessing(0, player.getAudioSessionId(), b.build());
            effect.setEnabled(true);
            if (level) State.log("wyrównanie głośności włączone");
            if (voice) State.log("wyraźniejsza mowa włączona");
        } catch (RuntimeException e) { effect = null; State.log("poprawa dźwięku: " + e); }
    }
    private static DynamicsProcessing.Mbc mbc() {
        DynamicsProcessing.Mbc m = new DynamicsProcessing.Mbc(true, true, 1);
        m.setBand(0, new DynamicsProcessing.MbcBand(true, 20000, 5, 200, 4, -32, 6, -80, 1, 0, 10));
        return m;
    }

    private void finish(String msg) {
        main.removeCallbacks(idleStop); main.removeCallbacks(tick);
        State.gen.incrementAndGet();
        State.active = false; State.playing = false; State.paused = false; State.held = false; State.sleepAt = 0; State.sleepMin = 0;
        State.say(msg, !msg.isEmpty());
        pausedAt = 0; lostFocusAt = 0;
        Store.prefs(this).edit().putBoolean("gral", false).apply();
        if (Store.recent(this).isEmpty()) headset(false);
        player.stop();
        player.clearMediaItems();
        player.setVolume(1);
        stopSelf();
    }
    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        State.gen.incrementAndGet();
        State.active = false; State.playing = false;
        if (effect != null) effect.release();
        if (Store.recent(this).isEmpty()) headset(false);
        session.release();
        player.release();
        super.onDestroy();
    }

    private static final class Source implements DataSource {
        private LiveAudio live;
        @Override public void addTransferListener(TransferListener l) { }
        @Override public long open(DataSpec spec) throws IOException {
            String t = String.valueOf(spec.uri.getQueryParameter("t"));
            if (WAIT.equals(t)) {
                try { Thread.sleep(20_000); } catch (InterruptedException e) { throw new InterruptedIOException(); }
                throw new LiveException("Nie udało się przełączyć");
            }
            live = new LiveAudio(t, Integer.parseInt(String.valueOf(spec.uri.getQueryParameter("g"))));
            live.open();
            return C.LENGTH_UNSET;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException { return live.read(b, off, len); }
        @Override public Uri getUri() { return live == null ? null : Uri.parse("live://x"); }
        @Override public void close() { if (live != null) live.close(); live = null; }
    }
}
