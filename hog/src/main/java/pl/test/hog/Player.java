package pl.test.hog;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.util.Log;

/**
 * Udaje TikToka słuchanego przy zgaszonym ekranie: gra cichy ton i kręci dwoma wątkami.
 * --es lek X: przy tej zmianie zwalnia; --es psuje X: przy tej zmianie przestaje grać (X: cieplo, pamiec, oszczedzanie); --ez sesja false: gra bez sesji.
 * Co 200 ms, w których dźwięk stoi, pisze w logcacie „HOGPLAY cisza”, a przy zmianach „HOGPLAY …”.
 */
public class Player extends Service {
    static volatile boolean light, run, trimmed;
    static volatile long x;
    private String cure = "", bad = "";
    private AudioTrack a;
    private MediaSession m;
    private PowerManager pm;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("graj", "Granie", NotificationManager.IMPORTANCE_LOW));
        startForeground(7, new Notification.Builder(this, "graj").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Granie").build());
        if (i == null || run) return START_NOT_STICKY;
        run = true;
        if (i.hasExtra("lek")) cure = i.getStringExtra("lek");
        if (i.hasExtra("psuje")) bad = i.getStringExtra("psuje");
        pm = getSystemService(PowerManager.class);
        int n = 44100;
        byte[] tone = new byte[n * 2];
        for (int k = 0; k < n; k++) { int v = (int) (300 * Math.sin(k * 2 * Math.PI * 220 / n)); tone[2 * k] = (byte) v; tone[2 * k + 1] = (byte) (v >> 8); }
        a = new AudioTrack.Builder().setBufferSizeInBytes(n / 2)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(n).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).build();
        if (i.getBooleanExtra("sesja", true)) {
            m = new MediaSession(this, "granie");
            m.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { Log.i("HOGPLAY", "play"); play(true); }
                @Override public void onPause() { Log.i("HOGPLAY", "pauza"); play(false); }
            });
            m.setActive(true);
        }
        play(true);
        thread(() -> { for (int p = 0; ; p = (p + 4410) % tone.length) if (a.write(tone, p, Math.min(4410, tone.length - p)) <= 0) SystemClock.sleep(50); });
        for (int k = 0; k < 2; k++) thread(() -> { while (true) { for (long e = System.nanoTime() + 5_000_000; System.nanoTime() < e; ) x++; if (light) SystemClock.sleep(100); } });
        thread(() -> {
            boolean was = false;
            for (int head = -1; ; SystemClock.sleep(200)) {
                int h = a.getPlaybackHeadPosition();
                if (h == head) Log.i("HOGPLAY", "cisza");
                head = h;
                light = on(cure);
                boolean b = on(bad);
                if (b && !was) { Log.i("HOGPLAY", "staje sam"); play(false); }
                was = b;
            }
        });
        return START_NOT_STICKY;
    }

    private boolean on(String what) {
        return what.equals("cieplo") ? pm.getCurrentThermalStatus() >= 3 : what.equals("pamiec") ? trimmed : what.equals("oszczedzanie") && pm.isPowerSaveMode();
    }

    private void play(boolean on) {
        if (on) a.play(); else a.pause();
        if (m != null) m.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(on ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, 0, on ? 1 : 0).build());
    }

    @Override public void onTrimMemory(int level) { if (level == TRIM_MEMORY_RUNNING_CRITICAL) { trimmed = true; Log.i("HOGPLAY", "pamiec"); } }

    private static void thread(Runnable r) { Thread t = new Thread(r); t.setDaemon(true); t.start(); }
}
