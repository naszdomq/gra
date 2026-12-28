package pl.maciek.sluchacz;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Okładki i zdjęcia twórców. Trzymane tylko w pamięci. */
final class Pics {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(12_000_000) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    static void show(ImageView v, String url, int px) {
        String key = px + url.split("\\?")[0];
        if (key.equals(v.getTag())) return;
        v.setTag(key);
        Bitmap b = CACHE.get(key);
        v.setImageBitmap(b);
        if (b != null || url.isEmpty()) return;
        POOL.execute(() -> {
            Bitmap got = load(url, px);
            if (got == null) { MAIN.post(() -> { if (key.equals(v.getTag())) v.setTag(null); }); return; }
            CACHE.put(key, got);
            MAIN.post(() -> { if (key.equals(v.getTag())) v.setImageBitmap(got); });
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
