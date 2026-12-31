import pl.maciek.chlodnik.core.Pulse;
public class PulseT {
    public static void main(String[] a) {
        String d = "  12 yes  3215/  10238   89   21   A  0x000 00000001 00000001  44100   3  1  0   0   0   0   0  0dB  false 0001F000  44100   44100 A       7        0   false\n  13  no  99/ 10238 1 1 A 0x000 00000001 00000001 48000 3 00000000 100 100 A 5 0\n   yes  44/  10111  1 1 A 0x000 00000001 00000003 48000 3 1 0 00000000 9600 9600 f 0 0\n";
        Pulse p = Pulse.parse(d, 10238);
        boolean ok = p != null && p.pid == 3215 && p.buffer == 1000 && p.gaps == 7 && Pulse.parse(d, 1) == null && Pulse.parse(d, 10111).buffer == 200
                && Pulse.sleep(1000) == 330 && Pulse.sleep(300) == 100 && Pulse.sleep(100) == 0;
        System.out.println(ok ? "OK" : "FAIL " + (p == null ? null : p.pid + " " + p.buffer + " " + p.gaps));
        if (!ok) System.exit(1);
    }
}
