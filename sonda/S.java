package pl.maciek.sluchacz;
import java.util.*; import java.net.*; import java.io.*; import java.nio.file.*;
public class S {
  static String probe(String url){ long t0=System.currentTimeMillis(); int frames=0; long first=0; String end="ok"; int cfg=-1; State.sawVideo=false; long b0=State.bytes.get(); HttpURLConnection c=null;
    try{ c=Resolver.open(url); c.setReadTimeout(6000); int code=c.getResponseCode(); if(code!=200) return "kod "+code; FlvAudio f=new FlvAudio(c.getInputStream());
      while(System.currentTimeMillis()-t0<11000){ f.next(); if(frames++==0) first=System.currentTimeMillis()-t0; cfg=f.config(); } }
    catch(Exception e){ end=e.toString(); } finally{ if(c!=null)c.disconnect(); }
    int[] R={96000,88200,64000,48000,44100,32000,24000,22050,16000,12000,11025,8000,7350}; int r=cfg<0?0:R[cfg>>4&15];
    return String.format(Locale.ROOT,"ramek=%d dzwieku=%.1fs pierwsza=%dms rate=%d ch=%d obraz=%b kB=%d t=%.1fs %s",frames,r==0?0:frames*1024.0/r,first,r,cfg&15,State.sawVideo,(State.bytes.get()-b0)/1000,(System.currentTimeMillis()-t0)/1000.0,end); }
  public static void main(String[] a)throws Exception{ LinkedHashSet<String> l=new LinkedHashSet<>(Files.readAllLines(Paths.get(a[0]))); int n=0; System.out.println("D nickow "+l.size());
    for(String u:l){ if(n>=9)break; try{ Info[] box=new Info[1]; List<String> s=Resolver.streams(u,box); n++; System.out.println("D ### "+u+" widzow="+box[0].viewers+" tytul="+box[0].title.length());
        int k=0; for(String x:s){ if(k++>=5)break; System.out.println("D   "+x.replaceAll("https://([^/]+)/([^/]+)/[^?]*?(_[a-z0-9]+)?\\.flv.*","$1 $2 $3")+(x.contains("only_audio")?" AO":"")+" | "+probe(x)); } }
      catch(Exception e){ System.out.println("D ### "+u+" "+e.getMessage()); } Thread.sleep(700);} } }
