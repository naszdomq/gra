package pl.maciek.chlodnik.core;

import java.util.List;

/** Jedno zdanie o tym, co teraz grzeje telefon, i jeden przycisk, gdy jest co zrobić. */
public final class Now {
    public enum Act { NONE, STOP, TABS, COOL }

    public final String text;
    public final Act act;
    /** Apka, o której mówi zdanie, albo null. */
    public final Diagnoser.App app;

    private Now(String t, Act a, Diagnoser.App x) { text = t; act = a; app = x; }

    /**
     * live: pomiar sprzed chwili, null = jeszcze go nie ma. before: apka, która mocno pracowała tuż przed otwarciem ekranu, null = żadna.
     * Przeglądarka odłożona w tło cichnie, więc bez „before” zła strona wyglądałaby na spokój.
     */
    public static Now of(double temp, boolean charging, List<Diagnoser.App> live, Diagnoser.App before) {
        Diagnoser.App top = null;
        double sys = 0;
        if (live != null) for (Diagnoser.App a : live)
            if (a.pkg == null) sys += a.cpu; else if (a.cpu >= 30 && (top == null || a.cpu > top.cpu)) top = a;
        boolean plug = charging && temp >= 37, warm = temp >= Diagnoser.WARM;
        Act cool = warm ? Act.COOL : Act.NONE;
        if (top != null) return new Now((plug ? "Grzeje ładowanie i " : "Grzeje: ") + load(top), top.browser ? Act.TABS : top.guarded ? cool : Act.STOP, top);
        if (plug) return new Now("Grzeje ładowanie", cool, null);
        if (before != null) return new Now("Przed chwilą: " + load(before), before.browser ? Act.TABS : cool, before);
        if (live == null) return new Now("Sprawdzam, co grzeje…", Act.NONE, null);
        if (sys >= 100) return new Now("Grzeje: system Android, " + round(sys) + "% rdzenia", cool, null);
        if (warm) return new Now(temp >= Diagnoser.HOT ? "Bateria jest gorąca, ale nic jej teraz nie grzeje" : "Bateria jest ciepła, ale nic jej teraz nie grzeje", cool, null);
        return new Now("Spokój, nic nie grzeje", Act.NONE, null);
    }

    private static String load(Diagnoser.App a) { return a.label + ", " + round(a.cpu) + "% rdzenia"; }

    /** Okrągła liczba: pomiar i tak się waha, a zdanie nie może zmieniać się bez powodu, bo TalkBack czyta je od nowa. */
    static long round(double v) { return v >= 100 ? Math.round(v / 10) * 10 : Math.round(v / 5) * 5; }
}
