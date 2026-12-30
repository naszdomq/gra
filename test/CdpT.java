import pl.maciek.chlodnik.core.*;
import java.io.*;
import java.net.*;
import java.util.*;

public class CdpT {
  static int bad = 0;
  static void ok(boolean b, String m) { System.out.println((b ? "OK   " : "FAIL ") + m); if (!b) bad++; }
  static boolean broken(String s) { try { Cdp.parse(s); return false; } catch (IOException e) { return true; } }

  static String line(InputStream in) throws IOException { var b = new StringBuilder(); int c; while ((c = in.read()) >= 0 && c != '\n') if (c != '\r') b.append((char) c); return b.toString(); }
  static String read(DataInputStream in) throws IOException {
    int op = in.read(), n = in.read() & 127; if (n == 126) n = in.readUnsignedShort();
    byte[] k = new byte[4]; in.readFully(k); byte[] d = new byte[n]; in.readFully(d);
    for (int i = 0; i < n; i++) d[i] ^= k[i & 3];
    return (op & 15) + new String(d, "UTF-8");
  }
  static void write(OutputStream o, int op, String s) throws IOException {
    byte[] d = s.getBytes("UTF-8"); o.write(op);
    if (d.length < 126) o.write(d.length); else if (d.length < 65536) { o.write(126); o.write(d.length >> 8); o.write(d.length); } else { o.write(127); for (int i = 7; i >= 0; i--) o.write((int) ((long) d.length >> 8 * i)); }
    o.write(d); o.flush();
  }

  public static void main(String[] a) throws Exception {
    var m = Cdp.map(Cdp.parse(" {\"a\":[1,-2.5e3,true,null,{\"b\":\"x\\\"\\u0105\\n\\/\"}],\"c\":{},\"d\":[]} "));
    ok(Cdp.num(Cdp.list(m.get("a")).get(1)) == -2500 && Cdp.text(Cdp.map(Cdp.list(m.get("a")).get(4)).get("b")).equals("x\"ą\n/") && m.size() == 3, "JSON");
    ok(broken("{") && broken("[1") && broken("") && broken("{\"a\":1} x") && broken("[".repeat(500)) && broken("\"\\u00"), "zepsuty JSON to błąd, nie zawieszenie");
    ok(Cdp.host("https://www.Onet.pl:443/a?b=http://c.pl").equals("onet.pl") && Cdp.host("http://jan:haslo@a.pl/x").equals("a.pl") && Cdp.host("chrome://newtab/").isEmpty() && Cdp.host("").isEmpty(), "nazwa strony");
    ok(Cdp.plain("A &amp;lt; &quot;B&quot;\n C").equals("A &lt; \"B\" C"), "tytuł");
    ok(TabsCmd.sockets("0: 2 0 10000 1 1 5 @chrome_devtools_remote\n1: 3 0 0 1 3 6 @chrome_devtools_remote\n2: 2 0 1 1 1 7 @chrome_devtools_remote_1234\n3: 2 0 1 1 1 8 @zla;nazwa_devtools_remote\n4: 2 0 1 1 1 9 @chrome_devtools_tethering_1_2\n").equals(List.of("chrome_devtools_remote", "chrome_devtools_remote_1234")), "gniazda");
    String z = "00000000000000000000000000000000";
    ok(TabsCmd.ports("  sl local\n 0: " + z + ":9C41 " + z + ":0000 0A 0:0 0:0 0 2000 0 1\n 1: 0100007F:9C42 0:0 0A 0:0 0:0 0 2000 0 1\n 2: " + z + ":9C43 0:0 01 0:0 0:0 0 2000 0\n 3: " + z + ":9C44 0:0 0A 0:0 0:0 0 10123 0").equals(List.of("40001")), "porty");
    ok(TabsCmd.touched("  lastUserActivityTime=5 (900 ms ago)\n lastUserActivityTime=5 (30 ms ago)") == 30 && TabsCmd.touched("") == -1, "dotyk");

    try (ServerSocket ss = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
      var err = new String[1];
      Thread t = new Thread(() -> { try (Socket s = ss.accept()) {
        var in = new DataInputStream(new BufferedInputStream(s.getInputStream())); var out = s.getOutputStream();
        for (int i = 0; i < 2; i++) { String l = line(in); while (!line(in).isEmpty()) { } byte[] b = (i == 0 ? "{\"x\":\"" + "ż".repeat(90000) + "\"}" : "[]").getBytes("UTF-8");
          if (!l.startsWith("GET /json/")) err[0] = l; out.write(("HTTP/1.1 200 OK\r\nContent-Type: a\r\nContent-Length:" + b.length + "\r\n\r\n").getBytes()); out.write(b); out.flush(); }
        String h = ""; for (String l; !(l = line(in)).isEmpty(); ) h += l + "|"; if (h.toLowerCase().contains("origin") || !h.contains("Upgrade: websocket")) err[0] = h;
        out.write("HTTP/1.1 101 X\r\nUpgrade: websocket\r\n\r\n".getBytes()); out.flush();
        String q = read(in); if (!q.equals("1{\"id\":1,\"method\":\"A.b\",\"params\":{\"p\":\"" + "y".repeat(300) + "\"}}")) err[0] = q;
        write(out, 0x89, "hej"); // ping
        write(out, 0x81, "{\"method\":\"Animation.animationStarted\",\"params\":{\"animation\":{\"id\":\"7\",\"source\":{\"duration\":2}}}}");
        write(out, 0x81, "{\"method\":\"Animation.animationStarted\",\"params\":{\"animation\":{\"id\":\"8\",\"source\":{\"iterations\":1}}}}");
        write(out, 0x81, "{\"method\":\"Animation.animationStarted\",\"params\":{\"animation\":{\"id\":\"9\",\"source\":{\"iterations\":null}}}}");
        write(out, 0x01, "{\"id\":1,\"res"); write(out, 0x80, "ult\":{\"w\":\"" + "z".repeat(70000) + "\"}}");
        if (!read(in).equals("10hej")) err[0] = "brak pong";
        read(in); write(out, 0x81, "{\"id\":2,\"error\":{\"code\":-1,\"message\":\"nie wolno\"}}");
        read(in); write(out, 0x88, "");
      } catch (Exception e) { err[0] = "" + e; } });
      t.start();
      try (Socket s = new Socket(ss.getInetAddress(), ss.getLocalPort())) {
        s.setSoTimeout(5000);
        var c = new Cdp(s.getInputStream(), s.getOutputStream());
        ok(Cdp.text(Cdp.map(Cdp.parse(c.get("/json/list"))).get("x")).length() == 90000 && c.get("/json/version").equals("[]"), "dwa zapytania jednym połączeniem");
        c.socket("/devtools/page/0");
        ok(Cdp.text(c.call("A.b", "{\"p\":\"" + "y".repeat(300) + "\"}").get("w")).length() == 70000, "odpowiedź w częściach, ping i zdarzenia po drodze");
        ok(c.endless().equals(List.of("7", "9")), "tylko animacje bez końca " + c.endless());
        String no = ""; try { c.call("A.c", null); } catch (IOException e) { no = e.getMessage(); } ok(no.contains("nie wolno"), "odmowa");
        no = ""; try { c.call("A.d", null); } catch (IOException e) { no = e.getMessage(); } ok(no.contains("zamknęła"), "zamknięta karta");
        no = ""; try { c.get("/json/list HTTP/1.1\r\nX: y"); } catch (IOException e) { no = e.getMessage(); } ok(no.equals("zły adres"), "adres z cudzą treścią");
      }
      t.join(5000); ok(err[0] == null, "serwer: " + err[0]);
    }
    ok(Math.round(Cdp.own(Map.of("Timestamp", 1.0, "ScriptDuration", 1.0, "LayoutDuration", 0.5), Map.of("Timestamp", 3.0, "ScriptDuration", 2.0, "LayoutDuration", 0.6))) == 55, "praca strony");
    System.out.println(bad == 0 ? "WSZYSTKO OK" : "BLEDY: " + bad);
    if (bad > 0) System.exit(1);
  }
}
