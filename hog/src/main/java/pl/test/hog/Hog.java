package pl.test.hog;
public class Hog extends android.app.Activity {
    static volatile long x;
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
            Thread q = new Thread(() -> { byte[] zero = new byte[8820]; while (true) a.write(zero, 0, zero.length); });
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
