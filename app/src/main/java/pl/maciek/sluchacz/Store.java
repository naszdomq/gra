package pl.maciek.sluchacz;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import java.util.ArrayList;
import java.util.List;

/** To, co aplikacja pamięta na telefonie. */
final class Store {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("ulubieni", Context.MODE_PRIVATE); }
    private static List<String> list(Context c, String key) {
        List<String> l = new ArrayList<>();
        for (String s : prefs(c).getString(key, "").split("\n")) if (!s.isEmpty()) l.add(s);
        return l;
    }
    static List<String> favs(Context c) { return list(c, "lista"); }
    static List<String> recent(Context c) { return list(c, "ostatni"); }
    static void toggle(Context c, String u) {
        if (u.isEmpty()) return;
        List<String> l = favs(c);
        if (!l.remove(u)) l.add(u);
        prefs(c).edit().putString("lista", String.join("\n", l)).apply();
        load(c);
        FavJob.plan(c);
    }
    static void heard(Context c, String u) {
        List<String> l = recent(c);
        if (u.isEmpty() || (!l.isEmpty() && l.get(0).equals(u))) return;
        l.remove(u); l.add(0, u);
        while (l.size() > 6) l.remove(l.size() - 1);
        prefs(c).edit().putString("ostatni", String.join("\n", l)).apply();
    }
    static void drop(Context c, String u) {
        List<String> l = recent(c);
        if (l.remove(u)) prefs(c).edit().putString("ostatni", String.join("\n", l)).apply();
    }
    private static ShortcutInfo shortcut(Context c, String u) {
        return new ShortcutInfo.Builder(c, u).setShortLabel("@" + u).setIcon(Icon.createWithResource(c, R.mipmap.ic))
                .setIntent(new Intent(c, MainActivity.class).setAction(MainActivity.LISTEN).putExtra("target", u)).build();
    }
    static boolean addFav(Context c, String u) {
        if (u.isEmpty()) return false;
        List<String> l = favs(c);
        if (l.contains(u)) return false;
        l.add(u);
        prefs(c).edit().putString("lista", String.join("\n", l)).apply();
        load(c); FavJob.plan(c);
        return true;
    }
    static boolean pin(Context c, String u) {
        try {
            ShortcutManager m = c.getSystemService(ShortcutManager.class);
            return m.isRequestPinShortcutSupported() && m.requestPinShortcut(shortcut(c, u), null);
        } catch (RuntimeException e) { State.log("ikona: " + e); return false; }
    }
    static boolean on(Context c, String key) { return prefs(c).getBoolean(key, false); }

    static void own(Context c, String u) { prefs(c).edit().putString("moj", u).apply(); State.own = u; }

    /** Wspólny start okna i odtwarzacza. */
    static void init(Context x) {
        Context c = x.getApplicationContext();
        // znacznik oszczędza uruchamiania całej przeglądarki u kogoś, kto się nie loguje
        if (!prefs(c).contains("konto")) prefs(c).edit().putBoolean("konto", new java.io.File(c.getDataDir(), "app_webview").exists() && WebActivity.session() != null).apply();
        Resolver.cookies = () -> on(c, "konto") ? WebActivity.session() : null;
        State.own = prefs(c).getString("moj", "");
        Hook.init();
        load(c);
        FavJob.plan(c);
        // proces zginął w trakcie grania, czyli telefon nas ubił
        if (!State.active && on(c, "gral")) prefs(c).edit().putBoolean("gral", false).putBoolean("ubita", true).apply();
    }
    static void account(Context c, boolean in) { prefs(c).edit().putBoolean("konto", in).apply(); State.relogin = false; }

    /** Odświeża listę dla odtwarzacza i skróty pod przytrzymaniem ikony. */
    static void load(Context c) {
        List<String> l = favs(c);
        State.favs = l;
        try {
            List<ShortcutInfo> s = new ArrayList<>();
            for (String u : l.subList(0, Math.min(4, l.size())))
                s.add(shortcut(c, u));
            c.getSystemService(ShortcutManager.class).setDynamicShortcuts(s);
        } catch (RuntimeException e) { State.log("skróty: " + e); }
    }
    private Store() {}
}
