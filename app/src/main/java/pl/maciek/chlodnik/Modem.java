package pl.maciek.chlodnik;

import android.content.Context;
import android.media.AudioManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import pl.maciek.chlodnik.core.Detective;
import pl.maciek.chlodnik.core.Outlook;

/** Modem: przy słabym zasięgu albo skakaniu między 5G a LTE na trochę zostaje samo LTE. Połączenia i SMS-y działają bez zmian. */
final class Modem extends Unit {
    private static final long HOLD = 40 * 60_000L;

    Modem() { super("modem", "Spokojny modem", "Gdy telefon jest ciepły, a zasięg słaby albo sieć skacze między 5G a LTE, na 40 minut zostawiam LTE. Potem 5G wraca.", true, true); }

    private static boolean ours(Context c) { return p(c).contains("modem_od"); }

    @Override void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        super.state(c, r, ready);
        if (r.state == Prevent.State.ON && ours(c)) r.detail = "Teraz działa samo LTE, 5G wróci samo.";
    }

    @Override boolean restore(Context c) {
        if (!ours(c)) return true;
        if (!Prevent.modem(c, false)) return false;
        p(c).edit().remove("modem_od").commit();
        return true;
    }

    @Override void look(Context c, boolean screen, long now) {
        if (!Link.ready || RecordService.running) return;
        List<Detective.Row> l = BlackBox.recent();
        if (l.isEmpty()) return;
        Detective.Row r = l.get(l.size() - 1);
        long t = System.currentTimeMillis(), from = p(c).getLong("modem_od", 0);
        if (ours(c)) {
            if (!r.mobile || t - from > HOLD || t < from) restore(c);
            return;
        }
        // Zmiana sieci przerywa internet na parę sekund, więc nigdy w rozmowie i najwyżej raz na 2 godziny.
        if (r.temp < 36 || t - p(c).getLong("modem_byl", 0) < 2 * 3600_000L || c.getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) return;
        String why = Outlook.modem(l);
        if (why.isEmpty() || Prevent.fixedLte(c)) return;
        p(c).edit().putLong("modem_od", t).putLong("modem_byl", t).commit();
        if (!Prevent.modem(c, true)) { p(c).edit().remove("modem_od").putString("modem_nie", Prevent.message(c, "lte")).commit(); return; }
        if (!Prevent.fixedLte(c)) { p(c).edit().remove("modem_od").commit(); return; } // 5G i tak było wyłączone
        p(c).edit().putInt("modem_ile", p(c).getInt("modem_ile", 0) + 1).remove("modem_nie").commit();
        Engine.log(c, String.format(new Locale("pl"), "Na 40 minut zostawiłem samo LTE przy %.1f°, powód: %s", r.temp, why));
    }

    @Override List<String> report(Context c) {
        List<String> o = new ArrayList<>();
        int n = p(c).getInt("modem_ile", 0);
        String no = p(c).getString("modem_nie", "");
        o.add("samo LTE na chwilę, razy: " + n + (ours(c) ? ", działa teraz" : "") + (no.isEmpty() ? "" : "; ostatnia odmowa: " + no));
        return o;
    }
}
