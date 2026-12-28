package pl.maciek.chlodnik.core;

import java.util.Arrays;
import java.util.List;

/**
 * Dozwolone typy sieci. Telefon podaje je nazwami ("GSM|LTE|NR"), a przyjmuje zapis dwójkowy.
 * Nieznana nazwa albo dziwny format daje -1, a wtedy niczego nie zmieniamy.
 */
public final class NetTypes {
    private NetTypes() {}

    /** Kolejność = numer bitu w Androidzie. */
    private static final List<String> NAMES = Arrays.asList("GPRS", "EDGE", "UMTS", "CDMA", "CDMA - EvDo rev. 0", "CDMA - EvDo rev. A",
            "CDMA - 1xRTT", "HSDPA", "HSUPA", "HSPA", "iDEN", "CDMA - EvDo rev. B", "LTE", "CDMA - eHRPD", "HSPA+", "GSM", "TD_SCDMA", "IWLAN", "LTE_CA", "NR");
    public static final long LTE = 1 << 12, NR = 1 << 19;
    /** 2G i 3G używane w Europie: bez nich mogłyby nie działać rozmowy. */
    private static final long OLD = 1 | 1 << 1 | 1 << 2 | 1 << 7 | 1 << 8 | 1 << 9 | 1 << 14 | 1 << 15;

    public static long parse(String s) {
        if (s == null || s.trim().isEmpty()) return -1;
        long m = 0;
        for (String n : s.trim().split("\\|", -1)) {
            int i = NAMES.indexOf(n);
            if (i < 0 || (m & 1L << i) != 0) return -1;
            m |= 1L << i;
        }
        return m;
    }

    /** Wartość, którą wolno zapisać: LTE i coś starszego muszą zostać. */
    public static boolean safe(long m) { return m > 0 && m < 1L << NAMES.size() && (m & LTE) != 0 && (m & OLD) != 0; }

    /** To samo bez 5G albo -1, gdy zmiana mogłaby odebrać zasięg. */
    public static long withoutNr(long m) { return safe(m) ? m & ~NR : -1; }

    public static String bits(long m) { return Long.toBinaryString(m); }

    /** Moduł sprawdza to jeszcze raz przed zapisem. */
    public static boolean safeBits(String b) { return b.matches("[01]{1,20}") && safe(Long.parseLong(b, 2)); }
}
