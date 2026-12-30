package pl.maciek.chlodnik.core;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;

/** Stan przygotowania kodu apek. */
final class DexCmd {
    private DexCmd() { }

    static String run(String[] c) throws Exception {
        switch (c[1]) {
            case "stan": {
                StringBuilder s = new StringBuilder();
                for (Map.Entry<String, String> e : DexState.parse(Daemon.exec("dumpsys", "package", "dexopt"), new HashSet<>(Arrays.asList(c).subList(2, c.length))).entrySet())
                    s.append(e.getKey()).append(' ').append(e.getValue()).append('\n');
                return s.toString();
            }
            case "przygotuj": {
                if (!c[3].matches("speed-profile|speed")) throw new Exception("niedozwolone");
                return Daemon.exec("cmd", "package", "compile", "-m", c[3], "-p", "PRIORITY_BACKGROUND", "-f", Daemon.pkg(c[2]));
            }
            default: throw new Exception("niedozwolone");
        }
    }
}
