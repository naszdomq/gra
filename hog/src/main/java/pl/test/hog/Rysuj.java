package pl.test.hog;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Zmusza ekran do odświeżania. --es co nakladka [--ei fps 60] [--ef alfa 0] [--ei bok 300], --es co ikona, --es co zegar,
 * --es co tapeta --ez zawsze true (żywa tapeta rysuje także niewidoczna), --es co stop.
 */
public class Rysuj extends Service {
    private View view;

    /** Kwadrat w ruchu: każda klatka to nowe rysowanie całego okna. */
    static final class Ruch extends View {
        private final int fps;
        private final Paint p = new Paint();
        Ruch(Context c, int fps) { super(c); this.fps = fps; p.setColor(0xffff5090); }
        @Override protected void onDraw(Canvas c) {
            c.drawColor(0x60203040);
            float x = SystemClock.uptimeMillis() / 4 % Math.max(1, getWidth() - 40);
            c.drawRect(x, getHeight() / 3f, x + 40, getHeight() / 3f + 40, p);
            if (fps >= 60) postInvalidateOnAnimation(); else if (fps > 0) postInvalidateDelayed(1000 / fps);
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        String co = i == null ? "" : String.valueOf(i.getStringExtra("co"));
        WindowManager w = getSystemService(WindowManager.class);
        NotificationManager n = getSystemService(NotificationManager.class);
        if (co.equals("stop") || co.equals("nakladka")) {
            if (view != null) w.removeView(view);
            view = null;
            if (co.equals("stop")) n.cancelAll();
        }
        if (co.equals("nakladka")) {
            int bok = i.getIntExtra("bok", 300);
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(bok, bok, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP | Gravity.START;
            p.x = 200;
            p.y = 900;
            p.alpha = i.getFloatExtra("alfa", 0.8f);
            p.setTitle(i.hasExtra("tytul") ? i.getStringExtra("tytul") : "Nakładka");
            w.addView(view = new Ruch(this, i.getIntExtra("fps", 60)), p);
        }
        if (co.equals("ikona") || co.equals("zegar")) {
            n.createNotificationChannel(new NotificationChannel("ruch", "Ruch", NotificationManager.IMPORTANCE_LOW));
            Notification.Builder b = new Notification.Builder(this, "ruch").setContentTitle("Ruchome powiadomienie").setOngoing(true)
                    .setSmallIcon(co.equals("ikona") ? android.R.drawable.stat_sys_download : android.R.drawable.ic_dialog_info);
            if (co.equals("ikona")) b.setProgress(0, 0, true); else b.setUsesChronometer(true).setWhen(System.currentTimeMillis());
            n.notify(7, b.build());
        }
        if (co.equals("tapeta")) Tapeta.zawsze = i.getBooleanExtra("zawsze", false);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { if (view != null) getSystemService(WindowManager.class).removeView(view); }
}
