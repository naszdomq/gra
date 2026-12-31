package pl.maciek.chlodnik.core;

import java.util.ArrayList;
import java.util.List;

/** Sztuczki Samouka baterii: zwykłe stopnie głębokiego snu bez wymuszania i internet w tle wpuszczany co kilka minut. */
final class NightCmd {
    private NightCmd() { }

    private static final String NET = "cmd connectivity ";
    private static final List<String> held = new ArrayList<>();
    /** Numer ostatniego zakończonego okna: spóźnione zamknięcie nie może wejść po swoim cofnięciu. */
    private static long over;

    static synchronized String run(String[] c) throws Exception {
        switch (c[1]) {
            case "stan": return Daemon.exec("sh", "-c", "dumpsys battery | grep -E 'powered|Charge counter|level'; echo sen: $(cmd deviceidle get deep)");
            case "schodki": {
                String s = "";
                for (int i = 0; i < 7; i++) {
                    s = Daemon.exec("cmd", "deviceidle", "get", "deep").trim();
                    if (s.startsWith("IDLE") && !s.equals("IDLE_PENDING") || i == 6) break;
                    Daemon.exec("cmd", "deviceidle", "step", "deep");
                }
                return s;
            }
            case "zamknij": { // numer okna, pakiety
                if (Long.parseLong(c[2]) <= over) return "po czasie";
                if (held.isEmpty()) {
                    if (c.length < 4 || !Daemon.exec("sh", "-c", NET + "get-chain3-enabled").contains("disabled")) return "zajete"; // blokady używa ktoś inny
                    for (int i = 3; i < c.length; i++) held.add(Daemon.pkg(c[i]));
                    try { Daemon.promise("oddech", back()); } catch (Exception e) { held.clear(); throw e; }
                    Daemon.exec("sh", "-c", NET + "set-chain3-enabled true");
                }
                return rule(false);
            }
            case "otworz": return held.isEmpty() ? "ok" : rule(true);
            case "koniec": {
                over = Math.max(over, Long.parseLong(c[2]));
                if (held.isEmpty()) return "ok";
                Daemon.exec("sh", "-c", back());
                if (!Daemon.exec("sh", "-c", NET + "get-chain3-enabled").contains("disabled")) return "nie wyszlo"; // obietnica zostaje
                Daemon.kept("oddech");
                held.clear();
                return "ok";
            }
            default: throw new Exception("niedozwolone");
        }
    }

    private static String rule(boolean open) throws Exception {
        StringBuilder s = new StringBuilder(":");
        for (String p : held) s.append("; ").append(NET).append("set-package-networking-enabled ").append(open).append(' ').append(p);
        Daemon.exec("sh", "-c", s.toString());
        return "ok";
    }

    private static String back() {
        StringBuilder s = new StringBuilder(":");
        for (String p : held) s.append("; ").append(NET).append("set-package-networking-enabled true ").append(p);
        return s + "; " + NET + "set-chain3-enabled false; " + NET + "get-chain3-enabled | grep -q disabled";
    }
}
