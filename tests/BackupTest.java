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
