package pl.maciek.chlodnik;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Jedna metoda Chłodnika. Sama wie, czy działa, co zmieniła i jak to cofnąć.
 * Rejestr jest w Units; wołają go Prevent, WatchService, Reporter i ekran główny.
 */
abstract class Unit {
    /** Sprawa na ekran główny: albo otwiera ekran (open), albo woła act(c, act, null). */
    static final class Tip {
        final String id, title, why, button, act;
        final Intent open;
        Tip(String id, String title, String why, String button, Intent open, String act) {
            this.id = id; this.title = title; this.why = why; this.button = button; this.open = open; this.act = act;
        }
    }

    final String id, title, why;
    /** Łatka włącza sama. */
    final boolean auto;
    /** false: sam pomiar albo podpowiedź, bez przełącznika w ustawieniach. */
    final boolean rule;

    Unit(String id, String title, String why, boolean auto, boolean rule) {
        this.id = id; this.title = title; this.why = why; this.auto = auto; this.rule = rule;
    }

    static SharedPreferences p(Context c) { return c.getSharedPreferences("metody", Context.MODE_PRIVATE); }

    /** Przełącznik użytkownika i pilnowanie w tle razem. */
    boolean on(Context c) { return Engine.prefs(c).getBoolean("watch", false) && (!rule || p(c).getBoolean(id, auto)); }

    /** Uzupełnia r.state, r.detail, r.refusal, r.ours i r.open. Wątek roboczy. */
    void state(Context c, Prevent.Rule r, boolean ready) throws Exception {
        r.state = on(c) ? Prevent.State.ON : Prevent.State.OFF;
        if (r.state == Prevent.State.ON && !ready) r.detail = "Czeka na pełny dostęp.";
    }

    /** Włącza. false = nie wyszło, a powód zapisał Prevent.fail(c, id, "…") i zwrócił false. */
    boolean apply(Context c) throws Exception { p(c).edit().putBoolean(id, true).commit(); return true; }

    /** Wyłącza i cofa to, co metoda zmieniła w telefonie. */
    boolean undo(Context c) throws Exception { p(c).edit().putBoolean(id, false).commit(); return restore(c); }

    /** Cofa same zmiany w telefonie, przełącznik zostaje. Można wołać wiele razy. */
    boolean restore(Context c) throws Exception { return true; }

    /** Strażnik, najwyżej raz na 50 s i tylko gdy on(c). Wątek Link.WORK, do 10 sekund. */
    void look(Context c, boolean screen, long now) throws Exception { }

    /** Zgaszenie albo zapalenie ekranu, osobny wątek. Przy zapaleniu cofnij wszystko, co widać. */
    void screen(Context c, boolean on) throws Exception { }

    /** Przycisk z powiadomienia albo z ekranu głównego, osobny wątek. */
    void act(Context c, String action, Intent i) throws Exception { }

    /** Wiersze do raportu, najważniejsze pierwsze. Bez nazw stron, kont, sieci i miejsc. */
    List<String> report(Context c) throws Exception { return new ArrayList<>(); }

    /** Krótkie pary klucz=wartość do bloku DANE raportu, np. {"tiktok_off", "61"}. */
    List<String[]> data(Context c) throws Exception { return new ArrayList<>(); }

    /** Sprawy, które może załatwić tylko użytkownik. Najwyżej jedna, dwie. */
    List<Tip> tips(Context c) throws Exception { return new ArrayList<>(); }

    static String call(Context c, int ms, String... cmd) throws Exception { return Link.call(c, ms, cmd).trim(); }
}
