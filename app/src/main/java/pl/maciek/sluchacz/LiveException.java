package pl.maciek.sluchacz;

import java.io.IOException;

/** Błąd ostateczny, którego nie ma sensu ponawiać. Treść widzi użytkownik. */
final class LiveException extends IOException {
    LiveException(String m) { super(m); }
}
