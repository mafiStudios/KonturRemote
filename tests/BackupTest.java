package local.kontur.remote;
import java.io.*;import java.nio.file.*;import java.util.*;
public class BackupTest {
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("backup-test").toFile();
  byte[] a=new byte[Protocol.SIZE],b=a.clone();b[10]=1;
  try{Backup.preserve(dir,a,b);throw new AssertionError("Accepted different reads");}catch(IOException expected){}
  if(new File(dir,"original.bin").exists())throw new AssertionError("Saved invalid snapshot");
  if(!Arrays.equals(a,Backup.preserve(dir,a,a)))throw new AssertionError();
  if(!Arrays.equals(a,Backup.preserve(dir,b,b)))throw new AssertionError("Overwritten");
  for(int limit:new int[]{0,64,256}){
   try{
    Backup.export(new OutputStream(){
     int remaining=limit;
     public void write(int b)throws IOException{if(remaining--<=0)throw new IOException("No space left");}
    },Backup.load(dir));
    throw new AssertionError("Reported incomplete export as complete");
   }catch(IOException expected){
    if(!Arrays.equals(a,Backup.load(dir)))throw new AssertionError("Lost original during interrupted export");
   }
  }
  File first=Backup.originalFolder(dir,1),second=Backup.originalFolder(dir,2);
  Backup.preserveRead(first,a);Backup.preserveRead(second,b);
  if(!Arrays.equals(a,Backup.load(first))||!Arrays.equals(b,Backup.load(second)))throw new AssertionError("Serial scope");
  // An old unscoped original must never be attached to a device without a serial.
  for(long serial:new long[]{-1,0,0xffffffffL}){
   try{Backup.originalFolder(dir,serial);throw new AssertionError("Anonymous device accepted");}
   catch(IOException expected){}
  }
  if(!Arrays.equals(a,Backup.load(dir)))throw new AssertionError("Legacy original changed");
  File blocked=new File(dir,"A8-3");
  Files.write(blocked.toPath(),a);
  try{Backup.originalFolder(dir,3);throw new AssertionError("Storage failure ignored");}
  catch(IOException expected){}
  if(!Arrays.equals(a,Files.readAllBytes(blocked.toPath())))throw new AssertionError("Unexpected replacement");
  Files.delete(blocked.toPath());
  ByteArrayOutputStream exported=new ByteArrayOutputStream();
  Backup.export(exported,Backup.load(second));
  try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new ByteArrayInputStream(exported.toByteArray()))){
   if(!zip.getNextEntry().getName().equals("original.bin")||!Arrays.equals(zip.readAllBytes(),b))throw new AssertionError("Wrong serial in ZIP");
  }
  for(File f:new File[]{first,second}){
   Files.delete(new File(f,"original.bin").toPath());Files.delete(new File(f,"original.sha256").toPath());Files.delete(f.toPath());
  }
  ByteArrayOutputStream out=new ByteArrayOutputStream();Backup.export(out,a);
  try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(new ByteArrayInputStream(out.toByteArray()))){if(!zip.getNextEntry().getName().equals("original.bin")||!Arrays.equals(zip.readAllBytes(),a))throw new AssertionError();}
  Files.write(new File(dir,"original.bin").toPath(),b);
  try{Backup.load(dir);throw new AssertionError("Accepted corruption");}catch(IOException expected){}
  Files.delete(new File(dir,"original.sha256").toPath());
  try{Backup.preserveRead(dir,a);throw new AssertionError("Accepted incomplete original with different data");}catch(IOException expected){}
  if(!Arrays.equals(b,Backup.preserveRead(dir,b)))throw new AssertionError("Missing digest was not repaired");
  Files.delete(new File(dir,"original.bin").toPath());
  if(!Arrays.equals(b,Backup.preserveRead(dir,b)))throw new AssertionError("Missing original was not repaired");
  System.out.println("PASS: mismatch, immutable original, ZIP export, corruption detection");
 }
}
