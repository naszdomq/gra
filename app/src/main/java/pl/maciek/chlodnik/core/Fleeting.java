package pl.maciek.chlodnik.core;

/** Ustawienia, które wolno zmienić na chwilę, i dozwolone wartości. */
public final class Fleeting {
    private Fleeting() { }

    public static boolean ok(String key, String value) {
        switch (key) {
            case "animator_duration_scale": return value.matches("\\d(\\.\\d{1,2})?|10(\\.0)?|null");
            // Bajty na sekundę dla całego telefonu; -1 = bez limitu. Poniżej 250 kB/s strumień by się rwał.
            case "ingress_rate_limit_bytes_per_second": return value.equals("-1") || value.equals("null") || value.matches("\\d{6,8}") && Long.parseLong(value) >= 250_000;
            default: return false;
        }
    }
}
