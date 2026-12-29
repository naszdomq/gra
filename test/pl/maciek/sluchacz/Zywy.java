package pl.maciek.sluchacz;
import java.util.*; import java.util.regex.*; import java.io.*; import java.net.*;
/** Sprawdza prawdziwego TikToka: wypisuje nick pierwszego twórcy, który teraz nadaje. */
public class Zywy { public static void main(String[] a) throws Exception {
  LinkedHashSet<String> l = new LinkedHashSet<>();
  for (String p : new String[]{"https://www.tiktok.com/live"}) try {
    HttpURLConnection c = Resolver.open(p); String h = new String(c.getInputStream().readAllBytes(), "UTF-8");
    System.out.println(p + " " + c.getResponseCode() + " " + h.length());
    Matcher m = Pattern.compile("@([\\w.]{3,24})/live|\"uniqueId\":\"([\\w.]{3,24})\"").matcher(h.replace("\\u002F", "/"));
    while (m.find() && l.size() < 12) l.add(m.group(1) != null ? m.group(1) : m.group(2));
  } catch (IOException e) { System.out.println(p + " " + e); }
  l.addAll(Arrays.asList("lofigirl", "skynews", "abcnews", "nbcnews", "tvp.info", "tvn24", "aljazeeraenglish", "dwnews", "gbnews", "newsmax", "livenowfox", "cbsnews"));
  System.out.println(l);
  for (String u : l) { Thread.sleep(800); try { LiveAudio x = new LiveAudio(u); x.open(); byte[] b = new byte[4096]; int n = 0; long t = System.currentTimeMillis();
      while (System.currentTimeMillis() - t < 45000) n += x.read(b, 0, 4096);
      System.out.println("ZYWY " + u + " dźwięku=" + n + " pobrano=" + State.bytes + " obraz=" + State.sawVideo);
      try (FileWriter w = new FileWriter("zywy.txt")) { w.write(u); } return; }
    catch (IOException e) { System.out.println(u + ": " + e); } }
}}
