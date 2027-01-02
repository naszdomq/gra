package pl.maciek.chlodnik.core;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Wbudowany moduł uprawnień: mały proces z prawami powłoki (jak Shizuku, ale tylko dla tej apki).
 * Przyjmuje wyłącznie polecenia z listy poniżej, nie dowolne komendy.
 */
public final class Daemon {
    public static final String VERSION = "10.0";
    private static final Pattern PKG = Pattern.compile("[A-Za-z]\\w*(\\.\\w+)+");
    private static final Set<String> DUMPS = new HashSet<>(Arrays.asList(
            "activity activities", "thermalservice", "power", "location", "jobscheduler", "media.camera",
            "tethering", "batterystats --usage", "batterystats", "batterystats -c", "telephony.registry",
            "cpuinfo", "battery"));

    public static void main(String[] a) throws Exception {
        byte[] key = Wire.unhex(System.getenv("CHLODNIK_KEY"));
        int port = Integer.parseInt(a[0]);
        File apk = new File(a[1]);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        if (PROMISES.exists()) { exec("sh", PROMISES.getPath()); PROMISES.delete(); } // poprzedni moduł zginął w połowie zmiany razem ze strażnikiem
        new Thread(() -> watchdog(apk)).start();
        try (ServerSocket ss = new ServerSocket(port, 8, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
            while (true) {
                Socket s = ss.accept();
                if (!apk.exists()) return; // nowa wersja apki dostanie od razu odmowę, a nie odpowiedź starego modułu
                pool.execute(() -> {
                    try (Socket c = s) {
                        Wire.serve(c, key, Daemon::handle);
                    } catch (Exception ignored) { }
                });
            }
        } finally {
            bye();
        }
    }

    private static final long BORN = System.currentTimeMillis();
    private static volatile long lastCall = System.nanoTime();

    /** Gdy apka zniknie w połowie zmiany, moduł najdalej po pół minuty sam wszystko przywraca. */
    private static void watchdog(File apk) {
        while (true) try {
            Thread.sleep(30_000);
            if (!apk.exists()) bye();
            if (lost()) undo();
        } catch (Exception ignored) { }
    }

    /** Apkę odinstalowano albo zaktualizowano. */
    private static void bye() {
        undo();
        // Po odinstalowaniu nikt już nie zauważy, że serwer naszego DNS zamilkł i nie działa internet, więc wraca ustawienie automatyczne.
        try {
            if (!exec("pm", "path", ME).contains("package:")) exec("sh", "-c", "[ \"$(settings get global private_dns_specifier)\" = dns.adguard-dns.com ] && settings delete global private_dns_mode && settings delete global private_dns_specifier");
        } catch (Exception ignored) { }
        System.exit(0);
    }

    /** Nie ma już kto cofnąć zmian: proces apki, który je zrobił, zginął albo od godziny się nie odzywa. */
    private static synchronized boolean lost() {
        long quiet = (System.nanoTime() - lastCall) / 1_000_000_000L; // bez czasu, gdy telefon spał
        return !promises.isEmpty() && (owner > 0 ? !runs(owner) || quiet > 3600 : quiet > 240);
    }

    private static boolean runs(int pid) { return read("/proc/" + pid + "/cmdline").equals(ME); }

    private static int app() {
        String[] all = new File("/proc").list();
        if (all != null) for (String p : all) if (p.matches("\\d+") && runs(Integer.parseInt(p))) return Integer.parseInt(p);
        return 0;
    }

    /** Zmiany żyją w systemie, nie w tym procesie. Czego telefon nie przyjął, próbujemy jeszcze kilka razy co pół minuty. */
    private static synchronized void undo() {
        if (promises.isEmpty()) return;
        try {
            Process p = new ProcessBuilder("sh", PROMISES.getPath()).redirectInput(NULL).redirectOutput(NULL).redirectErrorStream(true).start();
            boolean ok = p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0;
            if (!ok && ++tries < 5) return;
        } catch (Exception ignored) { }
        tries = 0;
        promises.clear();
        PROMISES.delete();
    }

    private static final File NULL = new File("/dev/null");
    /** Obietnice: co przywrócić, gdy zginie apka albo moduł. Plik czyta też strażnik w powłoce, więc działa po nagłej śmierci modułu. */
    private static final File PROMISES = new File("/data/local/tmp/chlodnik_cofnij");
    private static final java.util.Map<String, String> promises = new java.util.LinkedHashMap<>();
    /** Proces apki, do którego należą obietnice; 0 = nieznany. */
    private static int owner, tries;

    /** Wołać przed zmianą. Polecenie musi być stałe albo złożone ze sprawdzonych wartości. */
    static synchronized void promise(String id, String cmd) throws Exception {
        int now = app();
        if (now != owner) undo(); // zmiany sprzed ponownego startu apki
        owner = now;
        guard();
        if (promises.putIfAbsent(id, cmd) == null) try { write(); } catch (Exception e) { promises.remove(id); throw e; }
    }

    static synchronized void kept(String id) throws Exception { if (promises.remove(id) != null) write(); }

    /** Skrypt kończy się błędem, gdy choć jedno polecenie się nie udało. Podmiana pliku na raz, żeby nagła śmierć nie zostawiła połowy. */
    private static void write() throws Exception {
        if (promises.isEmpty()) { PROMISES.delete(); return; }
        StringBuilder s = new StringBuilder("e=0\n");
        for (String p : promises.values()) s.append("{ ").append(p).append("; } || e=1\n");
        File t = new File(PROMISES + ".nowy");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(t)) {
            o.write(s.append("exit $e\n").toString().getBytes("UTF-8"));
            o.getFD().sync();
        }
        if (!t.renameTo(PROMISES)) throw new java.io.IOException("brak miejsca na zapis starego stanu");
    }

    /** Mały strażnik w powłoce, gdyby system nagle zabił moduł. Nic nie odpytuje: czeka na wejściu, które zamyka się razem z modułem. */
    private static Process guard;
    private static void guard() throws Exception {
        if (guard == null || !guard.isAlive()) guard = new ProcessBuilder("sh", "-c", "for g in /acct /dev/cg2_bpf /sys/fs/cgroup; do echo $$ > $g/cgroup.procs; done 2>/dev/null; read x;"
                + "for i in 1 2 3 4 5; do [ -f " + PROMISES + " ] || exit; sh " + PROMISES + " && rm " + PROMISES + " && exit; sleep 10; done")
                .redirectOutput(NULL).redirectErrorStream(true).start();
    }

    /** Lista jest już sprawdzona wzorcem nazwy pakietu, więc bezpieczna w poleceniu powłoki. */
    private static synchronized String net(List<String> pkgs, boolean on) throws Exception {
        StringBuilder all = new StringBuilder("cmd connectivity set-chain3-enabled false"), none = new StringBuilder("cmd connectivity set-chain3-enabled true");
        for (String p : pkgs) {
            all.append("; cmd connectivity set-package-networking-enabled true ").append(p);
            none.append("; cmd connectivity set-package-networking-enabled false ").append(p);
        }
        if (!on) promise("cisza", all + "; cmd connectivity get-chain3-enabled | grep -q disabled");
        exec("sh", "-c", (on ? all : none).toString());
        String now = exec("cmd", "connectivity", "get-chain3-enabled");
        if (on && now.contains("disabled")) kept("cisza"); // inaczej obietnica zostaje
        return now;
    }

    private static final String[] SCAN = {"wifi_scan_always_enabled", "ble_scan_always_enabled", "mobile_data_always_on"};
    private static final String[][] QUIET = {{"advertise_is_enabled_adaptive", "true"}, {"force_all_apps_standby_adaptive", "true"},
            {"force_background_check_adaptive", "true"}, {"enable_quick_doze_adaptive", "true"}, {"enable_night_mode_adaptive", "false"},
            {"enable_brightness_adjustment_adaptive", "false"}, {"disable_animation_adaptive", "false"}, {"disable_aod_adaptive", "false"},
            {"disable_vibration_adaptive", "false"}, {"disable_optional_sensors_adaptive", "false"}, {"enable_datasaver_adaptive", "false"},
            {"enable_firewall_adaptive", "false"}, {"disable_launch_boost_adaptive", "true"}};

    /** Ukryte metody: read zwraca stan do zapamiętania, check mówi "1", gdy telefon naprawdę przyjął zmianę. */
    private static synchronized String tweak(String id, String act, String old) throws Exception {
        boolean on = act.equals("on"), off = act.equals("off");
        switch (id) {
            case "dane":
                if (on || off && old.equals("0")) return exec("cmd", "netpolicy", "set", "restrict-background", on ? "true" : "false");
                return off ? "" : exec("cmd", "netpolicy", "get", "restrict-background").contains("enabled") ? "1" : "0";
            case "skany": {
                String[] o = old.split(",");
                StringBuilder s = new StringBuilder();
                boolean zero = true;
                for (int i = 0; i < SCAN.length; i++) {
                    if (on) exec("settings", "put", "global", SCAN[i], "0");
                    else if (off) {
                        if (i >= o.length || !o[i].matches("[01]")) exec("settings", "delete", "global", SCAN[i]);
                        else exec("settings", "put", "global", SCAN[i], o[i]);
                    } else {
                        String v = exec("settings", "get", "global", SCAN[i]).trim();
                        if (!v.matches("\\d|null")) throw new Exception("nie da się odczytać " + SCAN[i]); // błędu nie wolno zapisać jako starego stanu
                        // Brak wpisu nie mówi, czy skanowanie Wi-Fi działa. Bez tego cofnięcie by go nie włączyło.
                        if (i == 0 && act.equals("read") && v.equals("null") && exec("cmd", "wifi", "status").contains("scanning is always available")) v = "1";
                        zero &= v.equals("0");
                        s.append(i > 0 ? "," : "").append(v);
                    }
                }
                // Nowszy Android trzyma skanowanie Wi-Fi osobno, więc mówimy to także jemu.
                if (on) exec("cmd", "wifi", "set-scan-always-available", "disabled");
                if (off && o[0].equals("1")) exec("cmd", "wifi", "set-scan-always-available", "enabled");
                return act.equals("check") ? zero ? "1" : "0" : s.toString();
            }
            case "ukryty":
                if (on) throw new Exception("usunięte");
                if (off) {
                    exec("cmd", "power", "set-adaptive-power-saver-enabled", "false");
                    for (String[] q : QUIET) exec("device_config", "delete", "battery_saver", q[0]);
                    return "";
                }
                if (act.equals("read")) return "0";
                if (!exec("device_config", "get", "battery_saver", "force_all_apps_standby_adaptive").contains("true")) return "0";
                return exec("dumpsys", "power").matches("(?s).*(mAdaptiveEnabled=true|ADAPTIVE_ENABLED|mState=OFF_ADAPTIVE|adaptive=true).*") ? "1" : "0";
            case "goraczka": {
                String d = exec("dumpsys", "thermalservice");
                if (on) throw new Exception("usunięte"); // nie udajemy innej temperatury; zostało samo cofnięcie po starych wersjach
                if (off) { String r = exec("cmd", "thermalservice", "reset"); kept("goraczka"); return r; }
                return d.contains("IsStatusOverride: true") ? "1" : "0";
            }
            default: throw new Exception("niedozwolone");
        }
    }

    private static final Pattern OP = Pattern.compile("RUN_ANY_IN_BACKGROUND: (\\w+)");
    private static final String ME = "pl.maciek.chlodnik";
    private static final String[] OWN = {"GET_USAGE_STATS", "WRITE_SETTINGS"};

    static String handle(String[] c) throws Exception {
        lastCall = System.nanoTime();
        switch (c[0]) {
            case "ping": return VERSION;
            case "sample": return ProcSampler.encode(ProcSampler.sample(Math.min(20_000, Long.parseLong(c[1]))));
            case "tw": return tweak(c[1], c[2], c.length > 3 ? c[3] : "");
            case "cisza": {
                List<String> l = new ArrayList<>();
                for (int i = 2; i < c.length; i++) l.add(pkg(c[i]));
                return net(l, !c[1].equals("1"));
            }
            case "compile": return exec("cmd", "package", "compile", "-m", "speed-profile", "-f", pkg(c[1]));
            case "rentgen": {
                // Tylko nazwy związane z wydajnością i tylko krótkie wartości liczbowe, nic osobistego.
                StringBuilder s = new StringBuilder();
                for (String t : new String[]{"system", "secure", "global"})
                    for (String l : exec("settings", "list", t).split("\n"))
                        if (l.matches("(?i)[a-z0-9_.]*(perform|refresh|thermal|hyper|bypass|smart_5g|smart5g|power_sav|low_power|ram_|resolution|game_|gt_mode|charg)[a-z0-9_.]*=-?[0-9.]{1,6}")) s.append(t).append(' ').append(l).append('\n');
                return s.toString();
            }
            case "ticks": return ProcSampler.ticks();
            case "idle": {
                if (c[1].equals("1")) {
                    promise("idle", "cmd deviceidle unforce");
                    return exec("cmd", "deviceidle", "force-idle", "deep");
                }
                String r = exec("cmd", "deviceidle", "unforce");
                kept("idle");
                return r;
            }
            case "refresh": {
                // Bez argumentów: odczyt "szczyt minimum". Z dwoma: zapis, "keep" = nie ruszaj, "null" = usuń.
                String[] k = {"peak_refresh_rate", "min_refresh_rate"};
                if (c.length < 3) return exec("settings", "get", "system", k[0]).trim() + " " + exec("settings", "get", "system", k[1]).trim();
                for (int i = 0; i < 2; i++) {
                    String v = c[i + 1];
                    if (v.equals("null")) exec("settings", "delete", "system", k[i]);
                    else if (v.matches("\\d{1,3}(\\.\\d+)?|Infinity")) exec("settings", "put", "system", k[i], v);
                }
                return "";
            }
            case "dump":
                if (!DUMPS.contains(c[1])) throw new Exception("niedozwolone");
                // Historia baterii bywa większa niż limit odczytu i zasłoniłaby same statystyki.
                if (c[1].equals("batterystats -c")) return exec("sh", "-c", "dumpsys -t 40 batterystats -c | grep -E '^[0-9]+,[0-9]+,l,|DUMP TIMEOUT'");
                return exec(("dumpsys " + c[1]).split(" "));
            case "raport": // stałe odczyty do raportu, bez żadnych zmian w telefonie
                switch (c[1]) {
                    case "bateria": return exec("sh", "-c", "dumpsys -t 20 batterystats -c | grep -E '^[0-9]+,[0-9]+,l,(bt|m|dc|pwi|cpu|st|fg|awl|wl|wua|jb|kwl|wr|sgt|dct),|DUMP TIMEOUT'");
                    // Tylko nazwy apek i stan odtwarzania, bez tytułów.
                    case "dzwiek": return exec("sh", "-c", "dumpsys power | grep \"'Audio\"; echo ==; dumpsys media_session | grep -oE 'package=[A-Za-z0-9_.]+|PlaybackState .state=[A-Z_]*[(]?[0-9]+'");
                    // Praca samego modułu i poleceń, które uruchomił: setne sekundy oraz ile sekund żyje.
                    case "wlasne": {
                        String[] f = read("/proc/self/stat").replaceFirst("^.*\\) ", "").split(" ");
                        return (Long.parseLong(f[11]) + Long.parseLong(f[12]) + Long.parseLong(f[13]) + Long.parseLong(f[14])) + " " + (System.currentTimeMillis() - BORN) / 1000;
                    }
                    case "przod": return exec("sh", "-c", "dumpsys activity activities | grep -m1 -iE 'ResumedActivity[:=]'");
                    case "zamrazanie": return exec("sh", "-c", "echo cached_apps_freezer=$(settings get global cached_apps_freezer); echo flaga=$(device_config get activity_manager_native_boot use_freezer); dumpsys activity | grep -iE 'use_freezer|freeze_debounce|Apps frozen' | sort -u | head -8");
                    // Kto zmusza system do pracy: nakładki na ekran, ułatwienia dostępu, okienka, czujniki, szukanie Bluetooth. Same nazwy apek.
                    case "ukryte": return exec("sh", "-c", "echo '#pamiec'; grep -E 'MemTotal|MemAvailable|SwapTotal|SwapFree' /proc/meminfo; getprop | grep -iE 'nandswap|hybridswap|swap.*(size|enable|condition)' | head -8; echo '#dostepnosc'; settings get secure enabled_accessibility_services; echo '#okna'; dumpsys window windows | grep -E 'Window #|ty=|isVisible=|isOnScreen='"
                            + "; echo '#okienka'; dumpsys activity activities | grep -E '[*] Task.*mode=(pinned|freeform)'; echo '#czujniki'; dumpsys sensorservice | grep -E '[|] uid [0-9]+|status: active'"
                            + "; echo '#bluetooth'; dumpsys bluetooth_manager | grep -E '[(]Registered[)]|LE scans' | head -60; echo '#skladanie'; dumpsys SurfaceFlinger | grep -oE '[|] +(DEVICE|CLIENT) +[|]' | sort | uniq -c");
                    case "watki": return exec("sh", "-c", "top -H -b -q -n 2 -d 3 -m 12 -s 1 -o %CPU,CMD -p $(pidof system_server)");
                    case "kubelki": return exec("am", "get-standby-bucket");
                    case "wstrzymane": return exec("cmd", "appops", "query-op", "RUN_ANY_IN_BACKGROUND", "ignore");
                    case "zwolnione": return exec("cmd", "deviceidle", "whitelist");
                    default: throw new Exception("niedozwolone");
                }
            case "gpu": return read("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
            case "zamroz": { // tylko proces, który Android sam odłożył do pamięci; budzi go każde otwarcie apki albo powiadomienie
                if (!Frost.name(c[1])) throw new Exception("niedozwolone");
                String pids = exec("pidof", c[1]).trim();
                if (!pids.matches("\\d+")) return "brak procesu";
                String adj = read("/proc/" + pids + "/oom_score_adj").trim();
                if (!adj.matches("\\d+") || Integer.parseInt(adj) < Frost.CACHED) return "zajęta " + adj;
                return exec("am", "freeze", c[1]);
            }
            case "zamrazarka": // przełącznik „Wstrzymuj działanie apek w pamięci" z Opcji programisty, działa po restarcie
                if (!c[1].matches("enabled|disabled|device_default")) throw new Exception("niedozwolone");
                return exec("settings", "put", "global", "cached_apps_freezer", c[1]) + exec("settings", "get", "global", "cached_apps_freezer");
            case "pauza": return exec("cmd", "media_session", "dispatch", "pause");
            case "kill": return exec("am", "kill", pkg(c[1]));
            case "stop": return exec("am", "force-stop", pkg(c[1]));
            case "siec": { // dozwolone typy sieci dla jednej karty SIM
                if (!c[2].matches("[0-3]")) throw new Exception("zła karta");
                if (c[1].equals("czytaj")) return exec("cmd", "phone", "get-allowed-network-types-for-users", "-s", c[2]);
                if (!c[1].equals("ustaw") || !NetTypes.safeBits(c[3])) throw new Exception("zła wartość");
                return exec("cmd", "phone", "set-allowed-network-types-for-users", "-s", c[2], c[3]);
            }
            case "dns": { // tylko prywatny DNS; "null" = usuń wpis
                boolean mode = c[1].equals("mode");
                if (!mode && !c[1].equals("specifier") || !c[2].matches(mode ? "off|opportunistic|hostname|null" : "[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}|null")) throw new Exception("zła wartość");
                String k = "private_dns_" + c[1];
                return c[2].equals("null") ? exec("settings", "delete", "global", k) : exec("settings", "put", "global", k, c[2]);
            }
            // Limit klatek włączała tylko wersja 7. Tu już tylko go zdejmujemy.
            case "gamereset":
                exec("cmd", "game", "mode", "standard", pkg(c[1]));
                return exec("cmd", "game", "reset", c[1]);
            case "saver": return exec("cmd", "power", "set-mode", "0"); // włączała go tylko wersja 7
            case "grant": {
                // Zgody wyłącznie dla Chłodnika; nazwa jest na stałe. Bez VPN i ustawień z ograniczeniami: o tym decyduje system i użytkownik.
                StringBuilder s = new StringBuilder();
                for (String op : OWN) {
                    exec("cmd", "appops", "set", ME, op, "allow");
                    s.append(op).append('=').append(exec("cmd", "appops", "get", ME, op).contains("allow") ? 1 : 0).append('\n');
                }
                exec("cmd", "deviceidle", "whitelist", "+" + ME);
                return s.toString();
            }
            case "ungrant": // c[1..]: zgody, które nadała łatka
                for (int i = 1; i < c.length; i++) {
                    if (Arrays.asList(OWN).contains(c[i])) exec("cmd", "appops", "set", ME, c[i], "default");
                    if (c[i].equals("idle")) exec("cmd", "deviceidle", "whitelist", "-" + ME);
                }
                return "";
            case "patchread": return bucket(pkg(c[1])) + " " + mode(pkg(c[1]));
            case "patchset": {
                String p = pkg(c[1]);
                String err = "";
                if (c[2].matches("active|working_set|frequent|rare|restricted")) err += exec("am", "set-standby-bucket", p, c[2]);
                // Wpisane „default" Android liczy jak zakaz, więc stan sprzed zmiany (brak wpisu) przywraca „allow".
                if (c[3].matches("allow|ignore|default")) err += exec("cmd", "appops", "set", p, "RUN_ANY_IN_BACKGROUND", c[3].equals("ignore") ? "ignore" : "allow");
                err = err.trim().replaceAll("\\s+", " ");
                // Druga linia: co odpowiedział telefon, gdy odmówił.
                return bucket(p) + " " + mode(p) + "\n" + err.substring(0, Math.min(120, err.length()));
            }
            case "background": // zdejmuje ograniczenie nadane ręcznie w wersji 7
                exec("am", "set-standby-bucket", pkg(c[1]), "active");
                exec("cmd", "appops", "set", c[1], "RUN_ANY_IN_BACKGROUND", "allow");
                return exec("cmd", "appops", "get", pkg(c[1]), "RUN_ANY_IN_BACKGROUND");
            case "zamknij": // użytkownik wyłącza Chłodnika
                new Thread(() -> {
                    try {
                        Thread.sleep(700);
                        undo();
                        exec("am", "force-stop", ME);
                    } catch (Exception ignored) { }
                    System.exit(0);
                }).start();
                return "ok";
            case "quit":
                new Thread(() -> {
                    try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                    undo();
                    System.exit(0);
                }).start();
                return "";
            default: return Extra.run(c);
        }
    }

    private static String bucket(String p) throws Exception {
        String s = exec("am", "get-standby-bucket", p).trim();
        switch (s) {
            case "10": return "active";
            case "20": return "working_set";
            case "30": return "frequent";
            case "40": return "rare";
            case "45": return "restricted";
            case "50": return "rare"; // nigdy nieużywana; tego kubełka nie da się ustawić ręcznie
            case "5": return "exempted"; // zwolnionej apki nie przenosimy z powrotem ręcznie, system robi to sam
            default: throw new Exception("nieznany kubełek: " + s.substring(0, Math.min(80, s.length())));
        }
    }

    private static String mode(String p) throws Exception {
        String uid = "default";
        for (String l : exec("cmd", "appops", "get", p, "RUN_ANY_IN_BACKGROUND").split("\n")) {
            java.util.regex.Matcher m = OP.matcher(l);
            if (!m.find()) continue;
            String v = m.group(1).matches("allow|ignore") ? m.group(1) : "default";
            if (!l.startsWith("Uid mode")) return v; // wpis apki jest ważniejszy niż wspólny
            uid = v;
        }
        return uid;
    }

    static String pkg(String p) throws Exception {
        if (!PKG.matcher(p).matches()) throw new Exception("zła nazwa");
        return p;
    }

    static String read(String f) {
        try {
            return new String(Files.readAllBytes(new File(f).toPath())).trim();
        } catch (Exception e) {
            return "";
        }
    }

    static String exec(String... argv) throws Exception {
        Process p = new ProcessBuilder(argv).redirectErrorStream(true).start();
        p.getOutputStream().close();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) if (b.size() < 3_000_000) b.write(buf, 0, n);
        }
        if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroy();
        return b.toString("UTF-8");
    }
}
