package pl.maciek.sluchacz;

import java.io.IOException;

/** Błąd, którego treść widzi użytkownik. */
class LiveException extends IOException {
    LiveException(String m) { super(m); }
    /** Twórca nie nadaje. */
    static final class Offline extends LiveException { Offline(String m) { super(m); } }
    /** Live 18+ lub prywatny, do którego trzeba konta z dostępem. */
    static final class Locked extends LiveException { Locked(String m) { super(m); } }
}
