import pl.maciek.chlodnik.core.*;
import pl.maciek.chlodnik.core.Threads.*;
import pl.maciek.chlodnik.core.Threads.T;
import java.util.*;

public class ThreadsT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static T t(String proc, String name, double cpu, String cluster, int core) { T t = new T(); t.proc = proc; t.name = name; t.cpu = cpu; t.cluster = cluster; t.core = core; return t; }
  static Shot shot(String app, String state, T... l) { Shot s = new Shot(); s.app = app; s.state = state; s.t = 1; s.count = 300; for (T t : l) { s.list.add(t); s.cpu += t.cpu; } return s; }
  static String row(String name) { return "1128 (" + name + ") S 456 456 0 0 -1 4194624 17141 0 270 0 101 21 0 0 20 0 88 0 2128 14995689472 76188 18446744073709551615 1 1 0 0 0 0 4612 1 1073775864 0 0 0 17 3 0 0 0 0 0 0 0 0 0 0 0 0 0\n"; }
  static Kind kind(String n) { return t("a.b", n, 1, "", 0).kind(); }

  public static void main(String[] x) throws Exception {
    for (String n : new String[]{"ndroid.systemui", "Jit thread pool", "a) S 1 (b", "bgExecutor #1 ("}) {
      byte[] b = row(n).getBytes("UTF-8");
      ok(Arrays.equals(Threads.stat(b, b.length), new long[]{101, 21, 2128, 3}) && Threads.name(b, b.length).equals(n), "wiersz stat: " + n);
    }
    ok(Threads.stat("1 (x) S 1 2".getBytes(), 11) == null && Threads.stat(new byte[0], 0) == null, "ucięty wiersz");
    ok(Threads.proc("/vendor/bin/hw/android.hardware.audio.service_64\0-x\0").equals("android.hardware.audio.service_64") && Threads.proc("").isEmpty(), "nazwa procesu");
    ok(Threads.same("com.android.chrome", "com.android.chrome:sandboxed_process0:org.x:0") && Threads.same("media-swcodec", "media.swcodec") && Threads.same("a.b", "a.b:push")
        && !Threads.same("com.android.chrome", "com.android.chrome.beta") && !Threads.same("a.b", ""), "dopasowanie procesu");

    // OnePlus 12
    var c = Threads.clusters(List.of("2 3 4", "0 1", "7", "5 6"), List.of(3148800L, 2265600L, 3302400L, 2956800L));
    ok(c.get(0).name.equals("duży") && c.get(1).name.equals("mały") && c.get(2).name.equals("najszybszy") && c.get(3).name.equals("średni") && c.get(0).cores.contains(4), "cztery grupy rdzeni");
    c = Threads.clusters(List.of("0-3", "4-6", "7"), List.of(1L, 2L, 3L));
    ok(c.get(0).name.equals("mały") && c.get(1).name.equals("duży") && c.get(2).name.equals("najszybszy") && c.get(0).cores.size() == 4, "trzy grupy");
    ok(Threads.clusters(List.of("0", "1"), List.of(2L, 2L)).get(1).name.isEmpty(), "jednakowe rdzenie bez nazwy");
    var f = Threads.freqs("cpu0\n300000 5\n600000 0\ncpu7\n1000000 10\n3000000 30\n");
    ok(f.get(0)[0] == 5 && f.get(7)[0] == 40 && f.get(7)[1] / f.get(7)[0] == 2500000 && Threads.freqs("").isEmpty(), "taktowanie wątku");

    Object[][] k = {{"dav1d-worker", Kind.VIDEO}, {"av:h264:df0", Kind.VIDEO}, {"oid.avc.decoder", Kind.VIDEO}, {"oid.aac.decoder", Kind.AUDIO}, {"bytevc1_dec_0", Kind.VIDEO}, {"MediaCodec_loop", Kind.VIDEO},
        {"ExoPlayer:Playb", Kind.VIDEO}, {"ExoPlayer:Loade", Kind.NET}, {"CrRendererMain", Kind.SCRIPT}, {"mqt_v_js", Kind.SCRIPT}, {"Lynx_JS", Kind.SCRIPT}, {"hades", Kind.GC}, {"RenderThread", Kind.DRAW}, {"1.raster", Kind.DRAW}, {"1.ui", Kind.DRAW},
        {"VizCompositorTh", Kind.WEB}, {"Compositor", Kind.WEB}, {"ThreadPoolForeg", Kind.WEB}, {"CronetNet", Kind.NET}, {"(adres)", Kind.NET}, {"HeapTaskDaemon", Kind.GC}, {"Jit thread pool", Kind.JIT},
        {"osense.compress", Kind.SWAP}, {"kswapd0", Kind.SWAP}, {"hybridswapd:0", Kind.SWAP}, {"AudioOut_1D", Kind.AUDIO}, {"AudioTrack", Kind.AUDIO}, {"crtc_commit:215", Kind.SCREEN}, {"TimerDispatch", Kind.SCREEN},
        {"scheduler_threa", Kind.RADIO}, {"UnityMain", Kind.GAME}, {"binder:651_13", Kind.SYSTEM}, {"android.ui", Kind.SYSTEM}, {"android.io", Kind.SYSTEM}, {"pool-3-thread-1", Kind.POOL}, {"Zagadka", Kind.UNKNOWN}, {"", Kind.UNKNOWN}};
    for (Object[] o : k) ok(kind((String) o[0]) == o[1], o[0] + " to " + o[1] + ", jest " + kind((String) o[0]));
    T m = t("com.audio.player", "om.audio.player", 5, "", 0); m.main = true;
    ok(m.kind() == Kind.MAIN && m.what().equals("główny wątek"), "nazwa apki nie udaje znaczenia");
    m = t("com.android.chrome:sandboxed_process0:x:0", "CrRendererMain", 5, "", 0); m.main = true;
    ok(m.kind() == Kind.SCRIPT, "główny wątek karty to skrypty");
    m = t("surfaceflinger", "surfaceflinger", 5, "", 0); m.main = true;
    ok(m.kind() == Kind.SCREEN, "główny wątek surfaceflinger");

    for (String s : new String[]{"www.gstatic.com", "OkHttp api.x.pl", "ktokcdn.com/...", "x.facebook.com:"}) ok(Threads.safe(s, false).equals("(adres)"), "adres ukryty: " + s);
    ok(Threads.safe("android.io", false).equals("android.io") && Threads.safe("kworker/u8:3", true).equals("kworker/u8:3") && Threads.safe("w-123456789-x", false).equals("w--x")
        && Threads.safe("jan@poczta.pl", false).length() < 10 && Threads.safe("a\tb\nc", false).equals("a b c") && Threads.safe("x".repeat(60), false).length() == 24, "nazwy bez danych osobistych");

    Shot s = shot("com.zhiliaoapp.musically", Threads.HIDDEN, t("p", "bytevc1_dec_0", 99, "najszybszy", 7), t("p", "bytevc1_dec_1", 99, "najszybszy", 7), t("p", "AudioTrack", 3, "mały", 0));
    s.list.get(0).ghz = 3.3; s.list.get(0).waits = 0; s.temp = 37.6; s.skin = 58.3;
    ok(Threads.say(s).equals("Dekoduje obraz, którego nie widać: 2 wątki po 99% na najszybszym rdzeniu, na pełnych obrotach."), Threads.say(s));
    String l = Threads.line(s, "29.12 18:49", 400);
    ok(l.contains("bytevc1_dec_0 ×2 198%") && l.contains("najszybszy rdzeń 7 3,3 GHz") && l.contains("pętla") && l.length() <= 400, l);
    ok(l.equals(Threads.line(Threads.decode(Threads.encode(s)).get(0), "29.12 18:49", 400)), "zapis i odczyt");
    s = shot("com.android.chrome", Threads.FRONT, t("p", "CrRendererMain", 60, "duży", 3), t("p", "Compositor", 35, "duży", 2), t("p", "VizCompositorTh", 40, "średni", 5), t("p", "HeapTaskDaemon", 9, "", 1));
    ok(Threads.cause(s) == Kind.WEB && Threads.say(s).startsWith("Przeglądarka bez przerwy"), Threads.say(s));
    ok(Threads.cause(shot("a.b", Threads.FRONT, t("p", "dav1d-worker", 56, "", 1), t("p", "q", 36, "", 1), t("p", "z", 21, "", 1))) == Kind.VIDEO, "nieznane razem nie zasłaniają znanej przyczyny");
    s = shot("a.b", Threads.OFF, t("p", "Zagadka", 100, "", 1));
    ok(Threads.say(s).equals("Nieznana część apki kręci się na pełnych obrotach: 1 wątek, 100%."), Threads.say(s));
    s = shot("a.b", Threads.OFF, t("p", "x", 5, "", 1), t("p", "y", 4, "", 1), t("p", "z", 4, "", 1), t("p", "q", 4, "", 1));
    ok(Threads.say(s).startsWith("Pracuje wiele"), Threads.say(s));
    ok(Threads.say(new Shot()).isEmpty() && Threads.decode("W\ta\n@\tx\n\nśmieć").isEmpty(), "pusto i śmieci");
    List<T> many = new ArrayList<>(); for (int i = 0; i < 14; i++) many.add(t("p", "bardzo-dluga-nazwa-" + (char) ('a' + i), 30 - i, "najszybszy", 7));
    ok(Threads.line(shot("com.bardzo.dluga.nazwa.apki.testowej", Threads.OFF, many.toArray(new T[0])), "29.12 18:49", 400).length() <= 400, "wiersz raportu mieści się w limicie");
    System.exit(bad > 0 ? 1 : 0);
  }
}
