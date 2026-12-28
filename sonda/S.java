package pl.maciek.sluchacz;
import java.util.*; import java.net.*; import java.io.*;
public class S {
  static void dump(Object o,String p,int d){ if(d>9)return;
    if(o instanceof Map) for(Map.Entry<?,?> e:((Map<?,?>)o).entrySet()) dump(e.getValue(),p+"."+e.getKey(),d+1);
    else if(o instanceof List){ List<?> l=(List<?>)o; System.out.println("D "+p+" ["+l.size()+"]"); if(!l.isEmpty()) dump(l.get(0),p+"[0]",d+1);} 
    else { String s=String.valueOf(o); System.out.println("D "+p+" = "+(s.length()>140?s.substring(0,140)+"...("+s.length()+")":s)); } }
  static String get(String u,String r)throws IOException{HttpURLConnection c=Resolver.open(u);c.setRequestProperty("Referer",r);System.out.println("D "+u.split("\\?")[0]+" "+c.getResponseCode());return new String(c.getInputStream().readAllBytes(),"UTF-8");}
  public static void main(String[] a)throws Exception{
    for(String u:new String[]{"abcnews","lofigirl"}){ System.out.println("D ##### "+u);
      Object j=Json.parse(get("https://www.tiktok.com/api-live/user/room?aid=1988&sourceType=54&staleTime=600000&uniqueId="+u,"https://www.tiktok.com/@"+u+"/live")); dump(j,"",0);
      List<Object> f=new ArrayList<>(); Json.find(j,"stream_data",f); for(Object x:f) if(x instanceof String&&!((String)x).isEmpty()) dump(Json.parse((String)x),"SD",0);
      Object r=Json.get(j,"data","user","roomId"); if(u.equals("abcnews")) try{Object k=Json.parse(get("https://webcast.tiktok.com/webcast/room/info/?aid=1988&room_id="+r,"https://www.tiktok.com/")); Object d=Json.get(k,"data"); for(String q:new String[]{"title","user_count","status","cover","create_time","stats","like_count"}) dump(Json.get(d,q),"RI."+q,0);}catch(Exception e){System.out.println("D "+e);} Thread.sleep(1500);} } }
