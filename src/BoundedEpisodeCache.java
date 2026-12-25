import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import static java.nio.file.StandardCopyOption.*;

/** Standalone cache prototype. One owner per directory; not integrated with Android. */
public final class BoundedEpisodeCache {
  public static final long DEFAULT_LIMIT = 1L << 30;
  private final Path dir;
  private final long limit, ttl;
  private final Set<String> pins = new HashSet<>();
  public BoundedEpisodeCache(Path directory, long limit, Duration ttl) throws IOException {
    if (limit <= 0 || ttl.isNegative()) throw new IllegalArgumentException();
    this.dir = directory; this.limit = limit; this.ttl = ttl.toMillis();
    Files.createDirectories(dir); recover();
  }
  private static String id(String key) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
    catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
  }
  private List<Path> files() throws IOException {
    try (var s = Files.list(dir)) { return s.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).filter(p -> p.getFileName().toString().matches("[0-9a-f]{64}\\.(episode|part)")).toList(); }
  }
  public synchronized long bytes() throws IOException { long n=0; for (Path p:files()) n=Math.addExact(n, Files.size(p)); return n; }
  public synchronized void protect(Collection<String> keys) { pins.clear(); for(String k:keys) pins.add(id(k)); }
  private boolean pinned(Path p) { return pins.contains(p.getFileName().toString().substring(0,64)); }
  private void recover() throws IOException {
    long now=System.currentTimeMillis();
    for(Path p:files()) if(p.toString().endsWith(".part") || now-Files.getLastModifiedTime(p).toMillis()>ttl) Files.deleteIfExists(p);
    makeRoom(0, null);
  }
  private boolean makeRoom(long add, Path active) throws IOException {
    if(add>limit) return false;
    List<Path> candidates=new ArrayList<>();
    for(Path p:files()) if(!p.equals(active) && !pinned(p) && p.toString().endsWith(".episode")) candidates.add(p);
    Map<Path,Long> access=new HashMap<>(); for(Path p:candidates) access.put(p,Files.getLastModifiedTime(p).toMillis());
    candidates.sort(Comparator.comparingLong(access::get));
    long used=bytes(); long reclaimable=0; for(Path p:candidates) reclaimable=Math.addExact(reclaimable,Files.size(p));
    if(used-reclaimable>limit-add) return false;
    for(Path p:candidates) { if(used<=limit-add) break; long n=Files.size(p); Files.delete(p); used-=n; }
    return used<=limit-add;
  }
  /** Call with already authorized media bytes and verified expected size. */
  public synchronized boolean store(String key, long length, InputStream in) throws IOException {
    if(length<0 || length>limit) return false;
    String hash=id(key); Path target=dir.resolve(hash+".episode"), part=dir.resolve(hash+".part");
    if(Files.exists(target)) { Files.setLastModifiedTime(target,FileTime.fromMillis(System.currentTimeMillis())); return Files.size(target)==length; }
    if(!makeRoom(length,null)) return false;
    try {
      try(FileOutputStream out=new FileOutputStream(part.toFile())) {
        byte[] buf=new byte[65536]; long left=length;
        while(left>0) { int n=in.read(buf,0,(int)Math.min(buf.length,left)); if(n<0) throw new EOFException("incomplete episode"); if(n==0) continue; out.write(buf,0,n); left-=n; }
        if(in.read()!=-1) throw new IOException("unexpected extra data");
        out.getFD().sync();
      }
      Files.move(part,target,ATOMIC_MOVE); return true;
    } finally { Files.deleteIfExists(part); }
  }
  /** Caller must protect the currently read episode before opening it. */
  public synchronized InputStream open(String key) throws IOException {
    Path p=dir.resolve(id(key)+".episode"); if(!Files.exists(p)) return null;
    Files.setLastModifiedTime(p,FileTime.fromMillis(System.currentTimeMillis())); return Files.newInputStream(p);
  }
}
