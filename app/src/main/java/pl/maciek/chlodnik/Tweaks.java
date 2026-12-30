package pl.maciek.chlodnik;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ukryte metody: przełączniki Androida, których nie ma w ustawieniach. Każda zapisuje poprzedni stan, sprawdza,
 * czy telefon ją przyjął, i umie się cofnąć. Wszystko wołać z wątku roboczego.
 */
final class Tweaks {
    static final class Tweak {
        final String id, name;
        Tweak(String i, String n) { id = i; name = n; }
    }

    /** Używane są już tylko „skany” i „cisza”. Reszta zostaje, żeby dało się cofnąć zmiany z wersji 7. */
    static final Tweak[] ALL = {
            new Tweak("ukryty", "Cichy tryb procesora"),
            new Tweak("dane", "Uśpienie modemu"),
            new Tweak("skany", "Koniec ukrytego skanowania"),
            new Tweak("goraczka", "Wczesny alarm"),
            new Tweak("cisza", "Cisza radiowa"),
    };

    private static SharedPreferences p(Context c) { return Restore.p(c); }

    static int boots(Context c) { return android.provider.Settings.Global.getInt(c.getContentResolver(), "boot_count", 0); }

    static boolean active(Context c, String id) { return p(c).contains("t_" + id); }
    static boolean kept(Context c, String id) { return Engine.prefs(c).getBoolean("keep_" + id, false); }

    /** Wynik pomiaru z wersji 7: "werdykt;waty;procent" albo null. */
    static String[] result(Context c, String id) {
        String s = Engine.prefs(c).getString("m_" + id, null);
        return s == null ? null : s.split(";");
    }

    /** Nie używamy metod, które na tym telefonie nie pomogły. */
    static boolean useful(Context c, String id) {
        String[] r = result(c, id);
        // W próbie tło bywa ciche, a w grze odzywa się zrywami, więc ciszę radiową odrzuca dopiero wynik na minus.
        return r == null || !r[0].equals("-1") && (id.equals("cisza") || !r[0].equals("0"));
    }

    private static String call(Context c, String... cmd) throws Exception { return Link.call(c, 60_000, cmd).trim(); }

    static synchronized boolean on(Context c, String id) {
        if (!Link.ping(c)) return false;
        String saved = p(c).getString("t_" + id, null);
        if (saved != null) try { // zapisane nie znaczy, że nadal działa: telefon mógł się zrestartować
            if (id.equals("cisza")) return call(c, silence("1", saved)).contains("enabled");
            if (!call(c, "tw", id, "check").equals("1")) call(c, "tw", id, "on");
            return call(c, "tw", id, "check").equals("1");
        } catch (Exception e) {
            return false;
        }
        try {
            if (id.equals("cisza")) {
                List<String> l = noisy(c);
                if (l.isEmpty()) return false;
                p(c).edit().putInt("boot", boots(c)).putString("t_cisza", String.join(",", l)).commit();
                if (call(c, silence("1", String.join(",", l))).contains("enabled")) return true;
            } else {
                p(c).edit().putInt("boot", boots(c)).putString("t_" + id, call(c, "tw", id, "read")).commit();
                call(c, "tw", id, "on");
                if (call(c, "tw", id, "check").equals("1")) return true;
            }
        } catch (Exception e) {
            android.util.Log.w("Chlodnik", "metoda " + id + ": " + e);
        }
        off(c, id); // telefon nie przyjął: nie zostawiamy śladu
        return false;
    }

    private static String[] silence(String on, String pkgs) {
        List<String> cmd = new ArrayList<>(Arrays.asList("cisza", on));
        if (!pkgs.isEmpty()) cmd.addAll(Arrays.asList(pkgs.split(",")));
        return cmd.toArray(new String[0]);
    }

    static synchronized boolean off(Context c, String id) {
        String old = p(c).getString("t_" + id, null);
        if (old == null) return true;
        if (!Link.ping(c)) return false;
        try {
            if (id.equals("cisza")) {
                if (!call(c, silence("0", old)).contains("disabled")) return false;
            } else call(c, "tw", id, "off", old);
            // Telefon mógł odrzucić zapis: wtedy pamiętamy stary stan i próbujemy później.
            if (id.equals("skany")) {
                String[] o = old.split(","), n = call(c, "tw", id, "read").split(",");
                for (int i = 0; i < n.length; i++) if (n[i].equals("0") && (i >= o.length || !o[i].equals("0"))) return false;
            }
            p(c).edit().remove("t_" + id).commit();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Koniec chłodzenia lub gry: cofamy wszystko, czego użytkownik nie zostawił na stałe. */
    static void release(Context c) {
        for (Tweak t : ALL) {
            if (RecordService.running && (t.id.equals("cisza") || t.id.equals("skany"))) continue; // należą do trwającej gry
            if (active(c, t.id) && !kept(c, t.id)) off(c, t.id);
        }
    }

    static boolean pending(Context c) {
        for (Tweak t : ALL) if (active(c, t.id) && !kept(c, t.id)) return true;
        return false;
    }

    /** Po powrocie modułu, np. po restarcie telefonu. */
    static void reapply(Context c) {
        for (Tweak t : ALL) if (kept(c, t.id)) try {
            on(c, t.id);
        } catch (Exception ignored) { }
    }

    private static final String[] TALK = {"com.whatsapp", "org.telegram", "org.thoughtcrime", "com.facebook.orca", "com.discord", "com.viber",
            "com.microsoft.teams", "com.skype", "com.google.android.apps.messaging", "com.google.android.apps.tachyon", "com.google.android.dialer", "com.snapchat",
            "ch.threema", "org.thunderdog.challegram", "im.vector", "com.Slack", "com.google.android.apps.dynamite"};

    /** Poczta, muzyka, zdrowie i bezpieczeństwo. */
    private static final String[] NIGHT = {"com.google.android.gm", "com.microsoft.office.outlook", "ch.protonmail", "com.samsung.android.email", "me.bluemail",
            "com.spotify", "com.tidal", "deezer.", "com.google.android.apps.youtube.music", "com.soundcloud", "com.google.android.apps.maps", "com.waze",
            "pl.neptis.yanosik", "com.sec.android.app.shealth", "com.google.android.apps.fitness", "com.google.android.apps.wearables", "com.garmin", "com.heytap.health",
            "com.google.android.apps.adm", "com.google.android.apps.authenticator2", "com.azure.authenticator", "com.life360", "com.google.android.calendar"};

    /** Apki, których łatka nigdy nie rusza: system, banki, zdrowie, budziki, zegarki, klucze, VPN, dom, urzędy, przesyłki. */
    private static final String[] NEVER = {
            "com.android.", "com.oplus.", "com.oneplus.", "com.coloros.", "com.heytap.", "com.qualcomm.", "com.qti.", "com.google.android.ims", "com.google.android.euicc",
            "com.google.android.cellbroadcast", "com.google.android.apps.safetyhub", "com.google.android.projection.gearhead", "com.google.android.deskclock",
            "com.google.android.inputmethod", "com.google.android.wearable.app", "com.google.android.apps.walletnfcrel", "com.google.android.apps.healthdata",
            "com.google.android.apps.chromecast.app", "org.chromium.webapk", "pl.nask.mobywatel", "pl.gov.", "pl.inpost.", "pl.pkobp.iko", "pl.mbank", "pl.ing.mojeing",
            "pl.bzwbk.", "softax.pekao.", "wit.android.bcpBankingApp", "pl.aliorbank.", "com.finanteq.finance.", "com.revolut.revolut", "com.paypal.android",
            "com.authy.authy", "com.twofasapp", "com.beemdevelopment.aegis", "com.duosecurity.duomobile", "com.x8bit.bitwarden", "com.freestylelibre", "com.librelinkup",
            "com.dexcom.", "com.eveningoutpost.dexdrip", "info.nightscout.", "com.mysugr.", "com.medtronic.", "com.urbandroid.sleep", "droom.sleepIfUCan",
            "com.alarmclock.xtreme", "com.samsung.android.app.watchmanager", "com.xiaomi.wearable", "com.mi.health", "com.huami.", "com.huawei.health", "com.fitbit.",
            "com.wireguard.android", "net.openvpn.", "com.nordvpn.", "ch.protonvpn.", "com.tailscale.ipn", "io.homeassistant.", "com.tuya.", "com.xiaomi.smarthome",
            "com.philips.lighting.", "com.tplink.", "com.samsung.android.oneconnect"};

    /** Apki potrzebne, choć rzadko otwierane. Rozpoznajemy je też po tym, co robią, a nie tylko po nazwie. */
    static Set<String> needed(Context c) { return new HashSet<>(needs(c).keySet()); }

    /** Facebook umie dzwonić i otwierać linki, więc wyglądał na potrzebnego, a to on nie dawał telefonowi zasnąć. */
    private static final String[] FEED = {"com.facebook.katana", "com.facebook.lite", "com.instagram.", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.tiktok.lite",
            "com.twitter.android", "com.pinterest", "com.reddit.frontpage", "com.linkedin.android", "com.tumblr", "pl.wykop", "com.snapchat.android", "xyz.blueskyweb.app",
            "com.ninegag.android.app", "com.quora.android", "com.zzkko", "com.einnovation.temu", "com.alibaba.aliexpresshd", "com.amazon.mShop.android.shopping"};

    static boolean feed(String pkg) {
        for (String t : FEED) if (pkg.startsWith(t)) return true;
        return false;
    }

    /** Pakiet -> dlaczego jest potrzebny. */
    static Map<String, String> needs(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, String> s = new HashMap<>();
        for (String b : Engine.browsers(c)) s.put(b, "przeglądarka"); // powiadomienia stron i apek z przeglądarki
        for (String a : new String[]{"android.net.VpnService", "android.companion.CompanionDeviceService", "android.nfc.cardemulation.action.HOST_APDU_SERVICE",
                "android.service.autofill.AutofillService", "android.view.InputMethod", "android.telecom.ConnectionService"})
            for (ResolveInfo r : pm.queryIntentServices(new Intent(a), PackageManager.MATCH_ALL)) s.putIfAbsent(r.serviceInfo.packageName, "usługa " + a.substring(a.lastIndexOf('.') + 1));
        List<android.content.ComponentName> admins = c.getSystemService(android.app.admin.DevicePolicyManager.class).getActiveAdmins();
        if (admins != null) for (android.content.ComponentName a : admins) s.putIfAbsent(a.getPackageName(), "administrator telefonu");
        android.app.AlarmManager.AlarmClockInfo n = c.getSystemService(android.app.AlarmManager.class).getNextAlarmClock();
        if (n != null && n.getShowIntent() != null) s.putIfAbsent(n.getShowIntent().getCreatorPackage(), "ustawiony budzik");
        android.os.PowerManager pw = c.getSystemService(android.os.PowerManager.class);
        for (ApplicationInfo a : pm.getInstalledApplications(0)) {
            for (String x : NEVER) if (a.packageName.startsWith(x)) s.putIfAbsent(a.packageName, "bank, zdrowie, dom albo część telefonu");
            if (pw.isIgnoringBatteryOptimizations(a.packageName)) s.putIfAbsent(a.packageName, "wyjątek od oszczędzania baterii");
            if (pm.checkPermission("android.permission.USE_EXACT_ALARM", a.packageName) == PackageManager.PERMISSION_GRANTED) s.putIfAbsent(a.packageName, "budzik albo kalendarz");
        }
        s.keySet().removeIf(Tweaks::feed);
        return s;
    }

    static boolean social(String pkg) {
        for (String t : TALK) if (pkg.startsWith(t)) return true;
        for (String t : NIGHT) if (pkg.startsWith(t)) return true;
        return false;
    }

    /** Apki, które w czasie gry nie potrzebują internetu. */
    private static List<String> noisy(Context c) throws Exception {
        Set<String> spare = new HashSet<>();
        String front = Usage.foreground(c);
        if (front != null) spare.add(front);
        // Grająca muzyka, nawigacja i rozmowy zostają w sieci.
        for (pl.maciek.chlodnik.core.Diagnoser.App a : Engine.quick(c).apps) if (a.pkg != null && a.adj <= 250) spare.add(a.pkg);
        return candidates(c, spare);
    }

    /** Apki, których użytkownik zabronił ruszać. */
    static Set<String> keep(Context c) { return new HashSet<>(Engine.prefs(c).getStringSet("shield_keep", new HashSet<>())); }

    private static List<String> candidates(Context c, Set<String> also) {
        Set<String> spare = new HashSet<>(Engine.guards(c));
        spare.addAll(also);
        spare.addAll(keep(c));
        if (RecordService.game != null) spare.add(RecordService.game);
        spare.add(c.getPackageName());
        PackageManager pm = c.getPackageManager();
        Set<String> out = new HashSet<>();
        for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            String x = r.activityInfo.packageName;
            boolean talk = false;
            for (String t : TALK) talk |= x.startsWith(t);
            ApplicationInfo a = r.activityInfo.applicationInfo;
            if (!talk && !spare.contains(x) && !x.startsWith("com.riotgames") && a.uid % 100000 >= 10000 && !shared(pm, a.uid)) out.add(x);
        }
        List<String> l = new ArrayList<>(out);
        return l.subList(0, Math.min(l.size(), 250));
    }

    private static boolean shared(PackageManager pm, int uid) {
        String[] s = Engine.packages(pm, uid);
        return s == null || s.length > 1;
    }

    /** Najczęściej używane zwykłe apki: ich kod można przygotować z góry, żeby procesor nie robił tego w trakcie. */
    static List<String> favourites(Context c) {
        List<String> out = new ArrayList<>();
        if (!Usage.granted(c)) return out;
        long now = System.currentTimeMillis();
        Map<String, UsageStats> m = c.getSystemService(UsageStatsManager.class).queryAndAggregateUsageStats(now - 7 * 24 * 3600_000L, now);
        m.values().stream().sorted((a, b) -> Long.compare(b.getTotalTimeInForeground(), a.getTotalTimeInForeground())).forEach(u -> {
            String x = u.getPackageName();
            if (out.size() < 8 && u.getTotalTimeInForeground() > 5 * 60_000 && !x.equals(c.getPackageName())
                    && c.getPackageManager().getLaunchIntentForPackage(x) != null) out.add(x);
        });
        return out;
    }
}
