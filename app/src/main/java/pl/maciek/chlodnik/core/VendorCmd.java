package pl.maciek.chlodnik.core;

import java.io.File;

/** Rzeczy właściwe dla OnePlusa: ładowanie obok baterii, pamięć, usługi. */
final class VendorCmd {
    private VendorCmd() { }

    private static final String STATE = "bypass_charge_state", VALUE = "bypass_charge_value", ID = "omijanie";

    static String run(String[] c) throws Exception {
        switch (c.length > 1 ? c[1] : "") {
            case "ladowanie": return charge(c);
            case "pamiec": return memory();
            case "uslugi": return Daemon.exec("cmd", "-l");
            default: throw new Exception("niedozwolone");
        }
    }

    /** czytaj | wlacz PRÓG STARY | koniec STARY. PRÓG „-" = nie ruszaj. STARY próg: „-" = nie był ruszany, „null" = nie było go. */
    private static String charge(String[] c) throws Exception {
        switch (c.length > 2 ? c[2] : "") {
            case "czytaj": // klucza nie ma na liście = telefon go nie zna
                return Daemon.exec("sh", "-c", "settings list system | grep -E '^((bypass|regular|smart)_charge_[a-z_]+|charge_protection_current_state)=-?[0-9]{1,6}$';"
                        + "grep -q " + STATE + " /data/local/tmp/chlodnik_cofnij 2>/dev/null && echo obietnica=1;"
                        + "dumpsys battery | grep -E 'Charger|PlugType|PhoneTemp|Battery current'");
            case "wlacz": {
                if (c.length != 5 || !c[3].matches("-|20")) throw new Exception("zła wartość");
                String back = back(c[4]), now = get();
                if (!now.equals("0")) return now; // nie ma tej funkcji albo użytkownik włączył ją sam
                Daemon.promise(ID, back);
                if (!c[3].equals("-")) Daemon.exec("settings", "put", "system", VALUE, c[3]);
                String said = Daemon.exec("settings", "put", "system", STATE, "1").trim();
                return (get() + " " + said).trim();
            }
            case "koniec":
                if (c.length != 4) throw new Exception("zła wartość");
                Daemon.exec("sh", "-c", back(c[3]));
                Daemon.kept(ID);
                return get();
            default: throw new Exception("niedozwolone");
        }
    }

    private static String get() throws Exception { return Daemon.exec("settings", "get", "system", STATE).trim(); }

    /** Polecenie, które przywraca zwykłe ładowanie i stary próg. Kończy się kodem 0, inaczej strażnik powtarzałby je bez końca. */
    private static String back(String old) throws Exception {
        if (!old.matches("-|null|[1-9]\\d?|100")) throw new Exception("zła wartość");
        return "settings put system " + STATE + " 0" + (old.equals("-") ? "" : old.equals("null") ? "; settings delete system " + VALUE : "; settings put system " + VALUE + " " + old) + "; true";
    }

    /** Rozszerzenie pamięci RAM i to, ile od startu telefonu przepracował wątek, który ją pakuje. */
    private static String memory() throws Exception {
        String s = Daemon.exec("sh", "-c", "grep -E '^(MemTotal|SwapTotal):' /proc/meminfo; getprop | grep -F persist.sys.oplus.nandswap");
        String pid = Daemon.exec("pidof", "system_server").trim();
        File[] l = pid.matches("\\d+") ? new File("/proc/" + pid + "/task").listFiles() : null;
        long ticks = -1;
        for (File f : l == null ? new File[0] : l) {
            if (!Daemon.read(f + "/comm").equals("osense.compress")) continue;
            String t = Daemon.read(f + "/stat");
            String[] x = t.substring(t.lastIndexOf(')') + 1).trim().split(" ");
            if (x.length > 12) ticks = Math.max(0, ticks) + Long.parseLong(x[11]) + Long.parseLong(x[12]);
        }
        return s + "osense=" + ticks + "\nwatki=" + (l == null ? 0 : l.length) + "\n";
    }
}
