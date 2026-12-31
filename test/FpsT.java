import java.util.*;
import pl.maciek.chlodnik.core.Fps;
public class FpsT {
    static void ok(boolean b, String s) { if (!b) { System.out.println("FAIL " + s); System.exit(1); } }
    public static void main(String[] a) {
        String d = "totalFrames = 999\ndisplayRefreshRate = 120 fps\nuid = 1\nlayerName = VRI-com.x.gra/com.x.gra.Main#1\npackageName = \ntotalFrames = 3\nuid = 1\nlayerName = SurfaceView[com.x.gra/com.x.gra.Main]#2\ntotalFrames = 6000\nlayerName = VRI-Taskbar#3\ntotalFrames = 7000\n";
        ok(Fps.frames(d, "com.x.gra") == 6000 && Fps.frames(d, "com.y") == -1, "klatki");
        List<Fps.Min> l = Fps.parse("20;35;100;0\n100;37;100;0\n98;39;90;1\n20;43;45;3\nzle\n");
        ok(l.size() == 4 && Fps.verdict(l).get(1).contains("telefon") && Fps.verdict(l).get(1).contains("45%"), "goraco " + Fps.verdict(l));
        ok(Fps.verdict(Fps.parse("9;35;100;0\n100;36;100;0\n99;36;100;0\n20;36;100;0")).get(1).startsWith("Telefon nie"), "nie cieplo");
        ok(Fps.verdict(Fps.parse("9;35;0;0\n60;36;0;0\n59;36;0;0\n58;36;0;0")).get(1).contains("równo") && Fps.verdict(l.subList(0, 2)).get(0).contains("krótko"), "rowno");
    }
}
