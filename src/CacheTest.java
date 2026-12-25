import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.*;
public class CacheTest {
  static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
  static boolean put(BoundedEpisodeCache c,String key,int size)throws IOException{return c.store(key,size,new ByteArrayInputStream(new byte[size]));}
  static boolean has(BoundedEpisodeCache c,String key)throws IOException{try(var in=c.open(key)){return in!=null;}}
  public static void main(String[] args)throws Exception{
    Path p=Files.createTempDirectory("episode-test"); try {
      var c=new BoundedEpisodeCache(p,100,Duration.ofDays(7));
      check(put(c,"7",20),"7");Thread.sleep(10);check(put(c,"8",20),"8");Thread.sleep(10);check(put(c,"9",20),"9");Thread.sleep(10);check(put(c,"10",20),"10");
      c.protect(List.of("10","11","12"));check(put(c,"11",20),"11");check(c.bytes()==100,"exact quota");check(put(c,"12",20),"12");check(!has(c,"7")&&has(c,"8")&&has(c,"9")&&has(c,"10")&&has(c,"11")&&has(c,"12"),"LRU and pins");
      check(!put(c,"huge",101),"oversize");check(!put(c,"blocked",61),"protected quota");check(c.bytes()==100,"no eviction on rejected admission");
      c.protect(List.of("8","9","10"));check(put(c,"13",20),"jump back");
      try{c.store("broken",10,new ByteArrayInputStream(new byte[3]));throw new AssertionError("truncation");}catch(EOFException expected){}
      check(!has(c,"broken"),"no partial visible");
      Files.write(p.resolve("a".repeat(64)+".part"),new byte[90]);
      c=new BoundedEpisodeCache(p,100,Duration.ofDays(7));check(c.bytes()<=100,"restart quota");check(!Files.exists(p.resolve("a".repeat(64)+".part")),"crash residue");
      Path old=p.resolve("b".repeat(64)+".episode");Files.write(old,new byte[1]);Files.setLastModifiedTime(old,FileTime.fromMillis(System.currentTimeMillis()-Duration.ofDays(8).toMillis()));
      c=new BoundedEpisodeCache(p,100,Duration.ofDays(7));check(!Files.exists(old),"expiry");
      System.out.println("PASS: quota, protected episodes, LRU, backward seek, oversized admission, interrupted write, restart recovery, TTL");
    } finally {try(var s=Files.walk(p)){for(Path f:s.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(f);}}
  }
}
