package pl.maciek.sluchacz;
import com.sun.net.httpserver.*; import java.io.*; import java.net.*; import java.nio.file.*; import java.util.*;
public class T {
  static int mode, hits, b2; static String ao="a.flv";
  static void ck(boolean b,String n){System.out.println((b?"OK   ":"FAIL ")+n);}
  static void send(HttpExchange x,int c,byte[] b)throws IOException{x.sendResponseHeaders(c,b.length==0?-1:b.length);if(b.length>0)x.getResponseBody().write(b);x.close();}
  static String esc(String s){return s.replace("\\","\\\\").replace("\"","\\\"");}
  static byte[] run(String t)throws IOException{State.heard=false;State.info=null;LiveAudio l=new LiveAudio(t);l.open();ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[777];
    try{while(true)o.write(b,0,l.read(b,0,777));}catch(LiveException e){System.out.println("     koniec: "+e.getMessage());}return o.toByteArray();}
  static String err(String t){State.heard=false;State.info=null;try{new LiveAudio(t).open();return "brak";}catch(IOException e){return e.getClass().getSimpleName()+": "+e.getMessage();}}
  public static void main(String[] a)throws Exception{
    HttpServer s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0); String B="http://127.0.0.1:"+s.getAddress().getPort();
    s.createContext("/",x->{String p=x.getRequestURI().toString();
      if(p.contains("b2.flv"))b2++; if(p.startsWith("/f/")){ if(mode==9){byte[] q=Files.readAllBytes(Paths.get("a.flv"));send(x,200,Arrays.copyOf(q,1200));return;} if(mode==10){x.sendResponseHeaders(200,0);x.getResponseBody().write(new byte[]{70,76,86,1,5,0,0,0,9,0,0,0,0});x.getResponseBody().flush();try{Thread.sleep(9000);}catch(Exception e){}x.close();return;} if(mode==2&&p.contains("only_audio")){send(x,403,new byte[0]);return;} send(x,200,Files.readAllBytes(Paths.get(p.substring(3).split("\\?")[0])));return;}
      String sd="{\"data\":{\"hd\":{\"main\":{\"flv\":\""+B+"/f/zla.flv\",\"sdk_params\":\"{\\\"vbitrate\\\":3000000}\"}},\"ld\":{\"main\":{\"flv\":\""+B+"/f/v.flv?x=1\",\"sdk_params\":\"{\\\"vbitrate\\\":500000}\"}}"+(mode==1||mode==6?",\"ao\":{\"main\":{\"flv\":\""+B+"/f/"+ao+"\"}}":"")+"}}";
      if(mode>=9)hits=0; if(mode==8){hits=0;sd="{\"data\":{\"ao\":{\"main\":{\"flv\":\""+B+"/f/a.flv\"},\"backup\":{\"flv\":\""+B+"/f/b2.flv\"}}}}";}
      String room="{\"status\":"+(hits++>=2?4:2)+",\"streamData\":{\"pull_data\":{\"stream_data\":\""+esc(sd)+"\"}}}";
      if(p.startsWith("/api-live")){
        if(mode==11){send(x,429,new byte[0]);return;}
        if(mode==12){send(x,403,new byte[0]);return;}
        if(mode==13){send(x,200,"{\"statusCode\":10000,\"message\":\"\"}".getBytes());return;}
        if(mode==3){send(x,200,"{\"statusCode\":19881007,\"message\":\"user_not_found\"}".getBytes());return;}
        if(mode==7){boolean on=p.contains("uniqueId=zyje");send(x,200,("{\"statusCode\":0,\"data\":{\"user\":{\"nickname\":\"N\"},\"liveRoom\":{\"status\":"+(on?2:4)+",\"title\":\"Tytuł\",\"startTime\":1,\"liveRoomStats\":{\"userCount\":12345},\"streamData\":{\"pull_data\":{\"stream_data\":\""+esc(sd)+"\"}}}}}").getBytes("UTF-8"));return;}
        if(mode==4){send(x,200,"<html>captcha</html>".getBytes());return;}
        if(mode==5){send(x,200,"{\"statusCode\":0,\"data\":{\"user\":{\"roomId\":\"7\"},\"liveRoom\":{\"status\":2}}}".getBytes());return;}
        if(mode==6&&hits==1)ao="b.flv";
        send(x,200,("{\"statusCode\":0,\"message\":\"\",\"data\":{\"user\":{\"roomId\":\"7\"},\"liveRoom\":"+room+"}}").getBytes());return;}
      if(p.startsWith("/@")){send(x,200,(mode==4?"<script id=\"SIGI_STATE\" type=\"application/json\">{\"LiveRoom\":{\"liveRoomUserInfo\":{\"user\":{\"roomId\":\"7\"},\"liveRoom\":"+room+"}}}</script>":"<html/>").getBytes());return;}
      send(x,200,"{\"status_code\":4003110,\"data\":{\"prompts\":\"x\"}}".getBytes());});
    s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool()); s.start();
    Resolver.base=B; Resolver.webcast=B; LiveAudio.step=20;
    ck("jan.k_1".equals(Resolver.userFromText("Oglądaj https://www.tiktok.com/@jan.k_1/live?x=1 teraz")),"link pełny");
    ck("ania".equals(Resolver.userFromText(" @ania ")),"nick"); ck(Resolver.userFromText("Patrz! https://vm.tiktok.com/ZN1/")==null,"krótki link do rozwinięcia");
    for(int m:new int[]{1,2,4}){mode=m;hits=0;byte[] o=run("jan");Files.write(Paths.get("o"+m+".aac"),o);ck(o.length>10000,"tryb "+m+" bajtów "+o.length+" obraz="+State.sawVideo);}
    mode=3;hits=0;System.out.println(err("jan")); mode=5;System.out.println(err("jan")); mode=1;hits=9;System.out.println(err("jan"));
    System.out.println(err("https://evil.example/x")); System.out.println(err("coś dziwnego !!"));
    State.heard=false;State.info=null;mode=6;hits=0;ao="a.flv";LiveAudio l=new LiveAudio("jan");l.open();try{byte[] b=new byte[999];while(true)l.read(b,0,999);}catch(IOException e){ck(e instanceof LiveAudio.ConfigChanged,"zmiana formatu "+e);}
    for(int[] m:new int[][]{{11,429},{12,403},{13,0}}){ mode=m[0]; String w; try{Resolver.info("jan",false,false);w="brak";}catch(IOException e){w=e.getMessage();}
      ck(w.startsWith("TikTok")&&w.contains(m[1]==0?"nie podał danych":"kod "+m[1]),"zła odpowiedź: "+w); }
    mode=7; Info n=Resolver.info("zyje",false,false); ck(n.live&&n.viewers==12345&&n.title.equals("Tytuł")&&n.video.toString().contains("v.flv")&&n.meta().contains("12 tys. widzów"),"podgląd: "+n.meta()); ck(!Resolver.info("spi",false,false).live,"podgląd: nie nadaje");
    State.favs=Arrays.asList("spi","gral","tez_spi","zyje"); State.skip="gral"; State.heard=false; LiveAudio z=new LiveAudio(LiveAudio.NEXT); z.open(); ck(State.user.equals("zyje"),"następny ulubiony: "+State.user);
    State.gen.incrementAndGet(); State.status="nowy"; try{byte[] b=new byte[9999];while(true)z.read(b,0,9999);}catch(InterruptedIOException e){ck(State.status.equals("nowy"),"stare połączenie milknie");}
    State.favs=Arrays.asList("spi","gral"); State.heard=false; ck(err(LiveAudio.NEXT).contains("Nikt inny"),"nikt nie nadaje");
    State.heard=false; State.info=null; hits=0; mode=8; LiveAudio w=new LiveAudio("jan"); w.open(); byte[] bb=new byte[4096]; long t0=System.currentTimeMillis(); int got=0; while(got<400000) got+=w.read(bb,0,4096); w.close(); ck(b2>0,"urywające się źródło: przeskok na zapasowe");
    // źródło, które daje jedną ramkę i milknie albo wisi, nie może kręcić się bez końca
    for(int m:new int[]{9,10}){ State.heard=false; State.info=null; mode=m; hits=0; long a0=System.currentTimeMillis(); String e=""; LiveAudio q=new LiveAudio("jan"); try{ q.open(); byte[] zz=new byte[999]; while(true) q.read(zz,0,999);}catch(IOException x){e=x.getMessage();} long ms=System.currentTimeMillis()-a0; ck(e.contains("nie oddaje dźwięku")&&ms<30000,"złe źródło "+m+" kończy się komunikatem po "+ms+" ms: "+e); }
    ck(Info.count(1).equals("1 widz")&&Info.count(22).equals("22 widzów")&&Info.plural(3,"a","b","c").equals("b")&&Info.plural(13,"a","b","c").equals("c"),"odmiana");
    ck(Resolver.seen("Ja","https://pull-f5-eu01.tiktokcdn-eu.com/x/stream-1.flv?a=1")&&!Resolver.seen("Ja","https://zle.example/x.flv")&&!Resolver.seen("Ja","https://eviltiktokcdn.com/x.flv")&&Resolver.seen("ja")!=null,"adres ze strony tylko z serwerów TikToka");
    ck(!State.report().contains("x=1"),"raport bez parametrów"); s.stop(0); System.exit(0);
  }}
