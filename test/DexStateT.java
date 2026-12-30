import java.util.*;
import pl.maciek.chlodnik.core.DexState;
public class DexStateT {
    public static void main(String[] a) {
        String d = "Dexopt state:\n  [com.a.b]\n    path: /x/base.apk\n      arm64: [status=verify] [reason=first-boot] [primary-abi]\n        [location is /x]\n    path: /x/split.apk\n      arm64: [status=speed] [reason=x]\n  [com.c.d]\n  [com.e.f]\n    path: /y\n      arm64: [status=speed-profile] [reason=bg-dexopt] [primary-abi]\n";
        Map<String, String> m = DexState.parse(d, new HashSet<>(Arrays.asList("com.a.b", "com.c.d", "com.e.f")));
        boolean ok = m.equals(Map.of("com.a.b", "verify", "com.e.f", "speed-profile")) && DexState.parse(d, Set.of("com.e.f")).size() == 1
                && DexState.raw("verify") && DexState.raw("run-from-apk") && !DexState.raw("speed-profile") && !DexState.raw("speed") && !DexState.raw(null) && !DexState.raw("everything");
        System.out.println((ok ? "OK" : "FAIL ") + m);
        if (!ok) System.exit(1);
    }
}
