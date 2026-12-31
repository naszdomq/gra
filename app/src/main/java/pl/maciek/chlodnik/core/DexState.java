package pl.maciek.chlodnik.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Czy kod apki jest przygotowany, czy telefon tłumaczy go na bieżąco. */
public final class DexState {
    private DexState() { }

    private static final Pattern APP = Pattern.compile("^\\s*\\[([A-Za-z]\\w*(?:\\.\\w+)+)]\\s*$"), STATUS = Pattern.compile("\\[status=([\\w-]+)]");

    /** pakiet → stan jego głównego pliku, z "dumpsys package dexopt". */
    public static Map<String, String> parse(String dump, Set<String> want) {
        Map<String, String> m = new LinkedHashMap<>();
        String pkg = null;
        for (String l : dump.split("\n")) {
            Matcher a = APP.matcher(l);
            if (a.matches()) { pkg = want.contains(a.group(1)) ? a.group(1) : null; continue; }
            if (pkg == null || m.containsKey(pkg)) continue;
            Matcher s = STATUS.matcher(l);
            if (s.find()) m.put(pkg, s.group(1));
        }
        return m;
    }

    /** Bez przygotowanego kodu. Nieznany stan zostawiamy w spokoju. */
    public static boolean raw(String status) {
        return status != null && status.matches("verify|run-from-apk|run-from-apk-fallback|extract|assume-verified|quicken|error");
    }
}
