package pl.maciek.chlodnik;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Lokalne AI (np. PocketPal): Termostat hamuje je wcześniej, a TikTok słuchany w tle dostaje pulsowanie, więc ciepło robi jedna apka zamiast dwóch. */
final class Ai extends Unit {
    private static final String[] LIBS = {"llama", "ggml", "mnn", "litertlm", "llm_inference", "executorch"};
    private static final Map<String, Boolean> KNOWN = new ConcurrentHashMap<>();
    private static volatile boolean pulsing;

    Ai() { super("ai", "Tryb lokalnego AI", "Gdy PocketPal albo podobna apka liczy, hamuję ją już od 37°, zanim telefon będzie gorący. TikTok w tle gra dalej. Mniej pracuje tylko wtedy, gdy włączysz też Pulsowanie w tajnym menu.", true, true); }

    /** Czy apka liczy model na telefonie: poznaję po jej bibliotekach. */
    static boolean app(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty() || !Units.get("ai").on(c)) return false;
        if (pkg.equals("com.pocketpalai") || Arrays.asList(p(c).getString("ai_tez", "").split(",")).contains(pkg)) return true; // drugie: apka testowa
        return KNOWN.computeIfAbsent(pkg, k -> {
            try {
                ApplicationInfo i = c.getPackageManager().getApplicationInfo(k, 0);
                if ((i.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || i.category == ApplicationInfo.CATEGORY_GAME) return false;
                List<String> apk = new ArrayList<>(Collections.singletonList(i.sourceDir));
                if (i.splitSourceDirs != null) apk.addAll(Arrays.asList(i.splitSourceDirs));
                for (String f : apk) try (ZipFile z = new ZipFile(f)) {
                    for (ZipEntry e : Collections.list(z.entries())) {
                        String n = e.getName().toLowerCase(java.util.Locale.ROOT);
                        if (n.startsWith("lib/") && n.endsWith(".so")) for (String l : LIBS) if (n.contains(l)) return true;
                    }
                }
            } catch (PackageManager.NameNotFoundException | java.io.IOException | RuntimeException ignored) { }
            return false;
        });
    }

    /** Czy lokalne AI jest teraz na ekranie. */
    static boolean front(Context c) { return app(c, Usage.foreground(c)); }

    /** Zajętość układu graficznego w procentach; 0 = nie wiadomo. */
    static int gpu(Context c) {
        try { return Integer.parseInt(Link.call(c, 4000, "gpu").replaceAll("\\D", "")); } catch (Exception e) { return 0; }
    }

    @Override void look(Context c, boolean screen, long now) throws Exception {
        if (!screen || pulsing || !Units.get("puls").on(c) || !Link.ready || RecordService.running || !front(c)) return;
        pulsing = true;
        Link.POOL.execute(() -> { try { Beat.under(c); } catch (Exception e) { android.util.Log.w("Chlodnik", "TikTok pod AI: " + e); } finally { pulsing = false; } });
    }

    @Override List<String> report(Context c) {
        List<String> l = new ArrayList<>();
        if (on(c)) l.add("PocketPal " + (installed(c) ? "jest" : "nie ma") + "; TikTok pod AI: " + (pulsing ? "pilnuję teraz" : "teraz nie"));
        return l;
    }

    private static boolean installed(Context c) {
        try { c.getPackageManager().getApplicationInfo("com.pocketpalai", 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
    }
}
