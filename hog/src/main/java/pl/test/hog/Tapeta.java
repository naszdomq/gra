package pl.test.hog;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

/** Żywa tapeta 60 klatek na sekundę. zawsze = rysuje także wtedy, gdy zasłania ją apka. */
public class Tapeta extends WallpaperService {
    static volatile boolean zawsze;

    @Override public Engine onCreateEngine() { return new Silnik(); }

    private final class Silnik extends Engine {
        private final Handler ui = new Handler(Looper.getMainLooper());
        private final Paint p = new Paint();
        private boolean on;
        private final Runnable draw = this::draw;

        @Override public void onVisibilityChanged(boolean v) { on = v; ui.removeCallbacks(draw); ui.post(draw); }
        @Override public void onSurfaceDestroyed(SurfaceHolder h) { on = false; ui.removeCallbacks(draw); }

        private void draw() {
            ui.removeCallbacks(draw);
            if (!on && !zawsze) return;
            Canvas c = getSurfaceHolder().lockHardwareCanvas();
            if (c != null) try {
                p.setColor(0xff30c0a0);
                c.drawColor(0xff101830);
                float x = SystemClock.uptimeMillis() / 4 % c.getWidth();
                c.drawRect(x, 600, x + 80, 680, p);
            } finally { getSurfaceHolder().unlockCanvasAndPost(c); }
            ui.postDelayed(draw, 14);
        }
    }
}
