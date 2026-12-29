package pl.maciek.sluchacz;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Okładki i zdjęcia twórców. Trzymane tylko w pamięci. Wołać z głównego wątku. */
final class Pics {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(24_000_000) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final Map<String, List<ImageView>> WAITING = new HashMap<>();
    private static final Map<String, Long> FAILED = new HashMap<>();

    static void show(ImageView v, String url, int px) {
        String key = url.isEmpty() ? "" : px + url.split("\\?")[0];
        if (key.equals(v.getTag()) && (key.isEmpty() || v.getDrawable() != null || WAITING.containsKey(key))) return;
        v.setTag(key);
        Bitmap b = key.isEmpty() ? null : CACHE.get(key);
        v.setImageBitmap(b);
        if (b != null || key.isEmpty()) return;
        Long bad = FAILED.get(key);
        if (bad != null && SystemClock.elapsedRealtime() - bad < 60_000) return;
        List<ImageView> w = WAITING.get(key);
        if (w != null) { w.add(v); return; }
        w = new ArrayList<>(); w.add(v); WAITING.put(key, w);
        POOL.execute(() -> {
            Bitmap got = load(url, px);
            MAIN.post(() -> {
                List<ImageView> all = WAITING.remove(key);
                if (got == null) { FAILED.put(key, SystemClock.elapsedRealtime()); return; }
                CACHE.put(key, got);
                if (all != null) for (ImageView x : all) if (key.equals(x.getTag())) x.setImageBitmap(got);
            });
        });
    }
    private static Bitmap load(String url, int px) {
        HttpURLConnection c = null;
        try {
            c = Resolver.open(url);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[16384]; int n;
                while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 6_000_000) return null; }
            }
            byte[] d = o.toByteArray();
            BitmapFactory.Options f = new BitmapFactory.Options();
            f.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(d, 0, d.length, f);
            int s = 1; while (Math.min(f.outWidth, f.outHeight) / (s * 2) >= px) s *= 2;
            f.inJustDecodeBounds = false; f.inSampleSize = s;
            return BitmapFactory.decodeByteArray(d, 0, d.length, f);
        } catch (Exception e) { State.log("obrazek: " + e); return null;
        } finally { if (c != null) c.disconnect(); }
    }
    private Pics() {}
}
