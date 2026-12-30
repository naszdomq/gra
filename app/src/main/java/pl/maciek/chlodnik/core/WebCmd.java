package pl.maciek.chlodnik.core;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;

/** Łatka Chrome: plik z flagami i jedno ponowne uruchomienie. Dotyczy tylko com.android.chrome. */
final class WebCmd {
    private WebCmd() { }

    private static final File FILE = new File("/data/local/tmp/chrome-command-line");

    static String run(String[] c) throws Exception {
        switch (c[1]) {
            case "stan": { // rodzaj pliku, czy Chrome go wczytał, numer procesu
                String pid = pid();
                return Web.kind(content()) + " " + (pid.isEmpty() ? "?" : Web.proof(flags(pid), first(pid), start(pid))) + " " + (pid.isEmpty() ? "0" : pid);
            }
            case "stare": return get("debug_app") + " " + get("adb_enabled");
            case "napraw": return Web.kind(content()).equals("obcy") ? "obcy" : save(); // bez ruszania Chrome
            case "usun": return remove();
            case "zaloz": return install(c[2].equals("zgoda"));
            default: throw new Exception("niedozwolone");
        }
    }

    private static String content() throws Exception { return FILE.exists() ? new String(Files.readAllBytes(FILE.toPath()), "UTF-8") : null; }

    private static String save() throws Exception {
        Files.write(FILE.toPath(), (Web.LINE + "\n").getBytes("UTF-8"));
        Files.setPosixFilePermissions(FILE.toPath(), PosixFilePermissions.fromString("rw-r--r--"));
        return Web.kind(content());
    }

    private static String remove() throws Exception {
        String k = Web.kind(content());
        if (!k.equals("nasz") && !k.equals("stary")) return k;
        Files.delete(FILE.toPath());
        return FILE.exists() ? k : "brak";
    }

    /** Apkę odinstalowano: bez niej nie byłoby jak zdjąć łatki. Przy aktualizacji pakiet nadal jest, więc plik zostaje. */
    static void orphan() {
        try { if (Daemon.exec("pm", "path", "pl.maciek.chlodnik").trim().isEmpty()) remove(); } catch (Exception ignored) { }
    }

    /** Stare wartości czyta moduł, bo apce Android 17 pokazuje adb_enabled=0 także wtedy, gdy jest 1. */
    private static String get(String key) throws Exception {
        String v = Daemon.exec("settings", "get", "global", key).trim();
        if (v.isEmpty()) return "null";
        if (!v.matches(key.equals("debug_app") ? "[A-Za-z]\\w*(\\.\\w+)*" : "[01]|null")) throw new Exception("nie da się odczytać " + key);
        return v;
    }

    private static String put(String key, String v) { return v.equals("null") ? "settings delete global " + key : "settings put global " + key + " " + v; }

    private static void back(String key, String old) throws Exception {
        Daemon.exec("sh", "-c", put(key, old));
        if (get(key).equals(old)) Daemon.kept("chrome_" + key); // inaczej zrobi to strażnik modułu
    }

    /** "ok PID" albo powód odmowy. Po odmowie i po awarii wszystko jest po staremu. */
    private static synchronized String install(boolean incognito) throws Exception {
        if (Web.kind(content()).equals("obcy")) return "obcy";
        String was = pid();
        // Zaraz po wyjściu z Chrome system jeszcze przez chwilę traktuje go jak ważny.
        for (int i = 0; i < 12 && busy(was); i++) Thread.sleep(500);
        if (busy(was)) return "zajety"; // jest na ekranie, gra albo pobiera
        if (!incognito && Daemon.exec("cmd", "notification", "list").matches("(?s).*\\|com\\.android\\.chrome\\|[^\n]*incognito_tabs_open.*")) return "incognito";
        String app = get("debug_app"), adb = get("adb_enabled");
        Daemon.promise("chrome_plik", "rm -f " + FILE);
        boolean ok = false;
        try {
            if (!save().equals("nasz")) return "zapis";
            Daemon.promise("chrome_debug_app", put("debug_app", app));
            Daemon.promise("chrome_adb_enabled", put("adb_enabled", adb));
            String pid;
            try {
                // Najpierw ustawienia, bo Chrome po zamknięciu bywa od razu budzony przez inną apkę.
                Daemon.exec("settings", "put", "global", "debug_app", Web.CHROME);
                if (!adb.equals("1")) Daemon.exec("settings", "put", "global", "adb_enabled", "1");
                if (!was.isEmpty() && !close(was)) return "niezamkniety";
                Daemon.exec("am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", Web.CHROME);
                pid = read();
            } finally { // Chrome sprawdza je tylko na samym początku startu
                back("debug_app", app);
                back("adb_enabled", adb);
            }
            if (pid.isEmpty()) return "nieczytany";
            // Zapamiętuje flagę zaraz po wczytaniu silnika. Gdyby zginął wcześniej, następny start pominąłby plik.
            Thread.sleep(8000);
            if (!pid.equals(pid())) return "nieczytany";
            ok = true;
            return "ok " + pid;
        } finally {
            if (!ok) remove();
            if (ok || !FILE.exists()) Daemon.kept("chrome_plik");
        }
    }

    private static boolean busy(String pid) {
        String adj = pid.isEmpty() ? "" : Daemon.read("/proc/" + pid + "/oom_score_adj");
        return adj.matches("-?\\d+") && Integer.parseInt(adj) <= 250;
    }

    /** Najpierw tak, jak robi to sam Android przy braku pamięci: karty wracają co do jednej. */
    private static boolean close(String was) throws Exception {
        for (String how : new String[]{"kill", "stop-app"}) {
            Daemon.exec("am", how, Web.CHROME);
            for (int i = 0; i < 6; i++) {
                if (!pid().equals(was)) return true;
                Thread.sleep(300);
            }
        }
        return false;
    }

    private static String read() throws Exception {
        for (int i = 0; i < 40; i++) {
            Thread.sleep(400);
            String p = pid();
            if (!p.isEmpty() && Web.proof(flags(p), 0, 0).equals("tak")) return p;
        }
        return "";
    }

    /** Główny proces Chrome właściciela telefonu, bez klonów i drugiego profilu. */
    private static String pid() throws Exception {
        for (String p : Daemon.exec("pidof", Web.CHROME).trim().split("\\s+"))
            if (p.matches("\\d+") && Daemon.read("/proc/" + p + "/status").matches("(?s).*\nUid:\\s+\\d{1,5}\\s.*")) return p;
        return "";
    }

    private static String flags(String pid) throws Exception { return Daemon.exec("logcat", "-d", "--pid=" + pid, "-s", "cr_CommandLine:I"); }

    private static double first(String pid) throws Exception {
        String[] f = Daemon.exec("sh", "-c", "logcat -d -v epoch --pid=" + pid + " | grep -m1 '^ *[0-9]'").trim().split("\\s+");
        return f[0].matches("\\d+\\.\\d+") ? Double.parseDouble(f[0]) : 0;
    }

    private static double start(String pid) {
        long[] t = ProcSampler.parseStat(Daemon.read("/proc/" + pid + "/stat"));
        for (String l : Daemon.read("/proc/stat").split("\n")) if (t != null && l.startsWith("btime ")) return Long.parseLong(l.substring(6).trim()) + t[1] / 100.0;
        return 0;
    }
}
