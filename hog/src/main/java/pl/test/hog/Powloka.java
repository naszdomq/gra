package pl.test.hog;

/** Uruchamiane z powłoki: CLASSPATH=apk app_process / pl.test.hog.Powloka tapeta [pl.test.hog/.Tapeta]. Bez nazwy wraca zwykła tapeta. */
public final class Powloka {
    public static void main(String[] a) throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "wallpaper");
        Object w = Class.forName("android.app.IWallpaperManager$Stub").getMethod("asInterface", android.os.IBinder.class).invoke(null, b);
        android.content.ComponentName n = a.length > 1 ? android.content.ComponentName.unflattenFromString(a[1]) : null;
        Class.forName("android.app.IWallpaperManager").getMethod("setWallpaperComponent", android.content.ComponentName.class).invoke(w, n);
        System.out.println("tapeta " + n);
        System.exit(0);
    }
}
