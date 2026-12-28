package pl.maciek.sluchacz;

import java.io.IOException;

/** Błąd, którego treść widzi użytkownik. */
class LiveException extends IOException {
    LiveException(String m) { super(m); }
    /** Twórca nie nadaje. */
    static final class Offline extends LiveException { Offline(String m) { super(m); } }
}
