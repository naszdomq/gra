package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Rejestr metod. Kłopot jednej nigdy nie zatrzymuje pozostałych. */
final class Units {
    static final List<Unit> ALL = Collections.unmodifiableList(Arrays.asList(
            new Thermo(), new Ai(), new Modem(), new Whole(), new Beat(), new Learner(), new Tabs(), new Feeds(), new Dex(), new Xray(), new Phone(), new Game()));

    interface Job { void run(Unit u) throws Exception; }

    private static void each(String what, Job j) {
        for (Unit u : ALL) try { j.run(u); } catch (Exception | LinkageError e) { android.util.Log.w("Chlodnik", what + " " + u.id, e); }
    }

    static Unit get(String id) {
        for (Unit u : ALL) if (u.id.equals(id)) return u;
        return null;
    }

    static List<Prevent.Rule> rules() {
        List<Prevent.Rule> l = new ArrayList<>();
        for (Unit u : ALL) if (u.rule) l.add(new Prevent.Rule(u.id, u.title, u.why, u.auto));
        return l;
    }

    static void look(Context c, boolean screen, long now) { each("strażnik", u -> { if (u.on(c)) u.look(c, screen, now); }); }

    static void screen(Context c, boolean on) { each("ekran", u -> { if (on || u.on(c)) u.screen(c, on); }); }

    static void act(Context c, String id, String action, Intent i) { each("przycisk", u -> { if (u.id.equals(id)) u.act(c, action, i); }); }

    /** Cofa zmiany wszystkich metod; zwraca tytuły tych, których się nie udało. */
    static List<String> restore(Context c) {
        List<String> bad = new ArrayList<>();
        for (Unit u : ALL) {
            boolean ok = false;
            try { ok = u.restore(c); } catch (Exception | LinkageError e) { android.util.Log.w("Chlodnik", "cofanie " + u.id, e); }
            if (!ok) bad.add(u.title);
        }
        return bad;
    }

    static List<Unit.Tip> tips(Context c) {
        List<Unit.Tip> l = new ArrayList<>();
        each("podpowiedź", u -> l.addAll(u.tips(c)));
        return l;
    }
}
