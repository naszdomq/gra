package pl.test.hog;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.graphics.Canvas;
import android.os.Bundle;
import android.util.Rational;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

/** Apka, która na ekranie rysuje bez przerwy. --ei fps 60, --ez pip true: obraz w obrazie, --ez wideo true: na osobnej powierzchni jak film. */
public class Ruszaj extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!getIntent().getBooleanExtra("wideo", false)) { setContentView(new Rysuj.Ruch(this, getIntent().getIntExtra("fps", 60))); return; }
        SurfaceView v = new SurfaceView(this);
        v.getHolder().addCallback(new SurfaceHolder.Callback() {
            private volatile boolean on;
            @Override public void surfaceCreated(SurfaceHolder h) {
                on = true;
                new Thread(() -> {
                    for (int n = 0; on; n++) {
                        Canvas c = h.lockHardwareCanvas();
                        if (c == null) return;
                        c.drawColor(0xff000000 | n * 5 % 255 << 8);
                        h.unlockCanvasAndPost(c);
                        android.os.SystemClock.sleep(33);
                    }
                }).start();
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int t) { }
            @Override public void surfaceDestroyed(SurfaceHolder h) { on = false; }
        });
        setContentView(v);
    }

    @Override protected void onResume() {
        super.onResume();
        if (getIntent().getBooleanExtra("pip", false)) getWindow().getDecorView().postDelayed(() ->
                enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9)).build()), 800);
    }
}
