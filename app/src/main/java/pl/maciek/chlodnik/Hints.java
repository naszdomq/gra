package pl.maciek.chlodnik;

import android.app.Activity;
import android.content.Context;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Teksty innych metod na ekranach. Podłączenie to zmiana jednej linii w każdej z nich. */
final class Hints {
    private Hints() { }

    /** Zdania o ostatnim sprawdzeniu kart; pusto = jeszcze nie sprawdzane. Nazwy stron, więc tylko na ekran. */
    static List<String> tabs(Context c) { return new ArrayList<>(); } // Tabs.shown(c)

    static void openTabs(Activity a) { Toast.makeText(a, "Sprawdzanie kart nie jest jeszcze podłączone", Toast.LENGTH_LONG).show(); } // Tabs.open(a)

    /** Co dokładnie robi ta apka; pusto = nie wiadomo. */
    static String why(Context c, String pkg) { return ""; } // Xray.say(c, pkg)

    /** Co niepotrzebnie odświeża ekran; pusto = nic. */
    static String screen(Context c) { return ""; } // Frames.say(c)
}
