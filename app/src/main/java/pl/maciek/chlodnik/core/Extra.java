package pl.maciek.chlodnik.core;

/** Polecenia modułu dodane w wersji 9. Każde sprawdza argumenty samo; dowolnych komend nie ma. */
final class Extra {
    private Extra() { }

    static String run(String[] c) throws Exception {
        switch (c[0]) {
            case "chwilowe": { // klucz, wartość, stara wartość albo "koniec"
                String key = c[1], v = c[2], old = c[3];
                boolean end = old.equals("koniec");
                if (!Fleeting.ok(key, v) || !end && !Fleeting.ok(key, old)) throw new Exception("niedozwolone");
                synchronized (Daemon.class) { // spóźniona zmiana nie może wejść po swoim cofnięciu
                    if (!end) Daemon.promise(key, put(key, old));
                    String out = Daemon.exec("sh", "-c", put(key, v));
                    if (end && Daemon.exec("settings", "get", "global", key).trim().equals(v)) Daemon.kept(key);
                    return out;
                }
            }
            case "karty": return TabsCmd.run(c);
            case "watki": return ThreadsCmd.run(c);
            case "producent": return VendorCmd.run(c);
            case "noc": return NightCmd.run(c);
            case "dawka": return DoseCmd.run(c);
            case "takt": return PaceCmd.run(c);
            case "puls": return PulseCmd.run(c);
            case "gra": return GameCmd.run(c);
            case "dex": return DexCmd.run(c);
            case "tlo": return FeedsCmd.run(c);
            default: throw new Exception("niedozwolone");
        }
    }

    private static String put(String key, String v) { return v.equals("null") ? "settings delete global " + key : "settings put global " + key + " " + v; }
}
