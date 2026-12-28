package pl.test.hog;
public class Hog extends android.app.Activity {
    static volatile long x;
    static android.media.session.MediaSession held; // system trzyma sesję tylko słabą referencją
    @Override protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        // --ez net true: tylko sprawdza internet, bez grzania. Tryb trwa do zatrzymania apki, także po starcie zwykłą ikoną.
        if (Net.on || getIntent().getBooleanExtra("net", false)) {
            startForegroundService(new android.content.Intent(this, Net.class));
            return;
        }
        // --ez cisza true: odtwarza samą ciszę, także po wyjściu na pulpit, jak apki, które nie dają telefonowi zasnąć.
        if (getIntent().getBooleanExtra("cisza", false)) {
            android.media.AudioTrack a = new android.media.AudioTrack.Builder().setBufferSizeInBytes(88200)
                    .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(44100).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build()).build();
            a.play();
            // --ez sesja true: jak odtwarzacz, który słucha przycisku pauzy
            if (getIntent().getBooleanExtra("sesja", false)) {
                android.media.session.MediaSession m = new android.media.session.MediaSession(getApplicationContext(), "grzałka");
                android.media.session.PlaybackState.Builder p = new android.media.session.PlaybackState.Builder().setActions(
                        android.media.session.PlaybackState.ACTION_PAUSE | android.media.session.PlaybackState.ACTION_PLAY | android.media.session.PlaybackState.ACTION_PLAY_PAUSE);
                m.setPlaybackState(p.setState(android.media.session.PlaybackState.STATE_PLAYING, 0, 1).build());
                m.setCallback(new android.media.session.MediaSession.Callback() {
                    @Override public void onPause() { a.pause(); m.setPlaybackState(p.setState(android.media.session.PlaybackState.STATE_PAUSED, 0, 0).build()); }
                });
                m.setActive(true);
                held = m;
            }
            Thread q = new Thread(() -> { byte[] zero = new byte[8820]; while (true) if (a.write(zero, 0, zero.length) <= 0) android.os.SystemClock.sleep(100); });
            q.setDaemon(true);
            q.start();
            return;
        }
        Thread t = new Thread(() -> { while (true) x++; });
        t.setDaemon(true);
        t.start();
        startService(new android.content.Intent(this, Work.class));
    }
    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("net", false)) startForegroundService(new android.content.Intent(this, Net.class));
    }
}
