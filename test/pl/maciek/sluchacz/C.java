package pl.maciek.sluchacz;
import com.sun.net.httpserver.*; import java.net.*; import java.nio.file.*; import java.util.*;
public class C { public static void main(String[] a) throws Exception {
 HttpServer s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0); String B="http://127.0.0.1:"+s.getAddress().getPort();
 Map<String,String> seen=new TreeMap<>();
 s.createContext("/",x->{String p=x.getRequestURI().getPath(); seen.put(p,""+x.getRequestHeaders().get("Cookie")); byte[] r;
  if(p.startsWith("/cdn")) r=Files.readAllBytes(Paths.get("a.flv")); else if(p.startsWith("/webcast")) r=("{\"data\":{\"status\":2,\"stream_url\":{\"flv_pull_url\":{\"SD1\":\""+B+"/cdn\"}}}}").getBytes();
  else r="{\"statusCode\":0,\"data\":{\"user\":{\"roomId\":\"7\"},\"liveRoom\":{\"status\":2}}}".getBytes();
  x.sendResponseHeaders(200,r.length); x.getResponseBody().write(r); x.close();});
 s.start(); Resolver.base=B; Resolver.webcast=B; Resolver.cookies=()->"sessionid=abc"; LiveAudio l=new LiveAudio("jan"); l.open(); System.out.println(seen);
 System.out.println(State.report().contains("abc")?"FAIL log":"OK log"); System.exit(0);}}
