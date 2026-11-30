package local.kontur.remote;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

public final class Backup {
 private Backup(){}
 public static byte[] read(File file)throws IOException{
  if(file.length()!=Protocol.SIZE)throw new IOException("Invalid snapshot size");
  try(DataInputStream in=new DataInputStream(new FileInputStream(file))){byte[] b=new byte[Protocol.SIZE];in.readFully(b);if(in.read()!=-1)throw new IOException("Extra bytes");return b;}
 }
 public static synchronized byte[] preserve(File folder,byte[] first,byte[] second)throws IOException{
  if(first.length!=Protocol.SIZE||!Arrays.equals(first,second))throw new IOException("Two reads differ");
  File original=new File(folder,"original.bin"), digest=new File(folder,"original.sha256");
  if(original.exists()||digest.exists())return load(folder);
  File tmp=File.createTempFile("snapshot-", ".tmp",folder), sum=File.createTempFile("digest-", ".tmp",folder);
  try{
   try(FileOutputStream out=new FileOutputStream(tmp)){out.write(first);out.getFD().sync();}
   if(!Arrays.equals(read(tmp),first))throw new IOException("Verification failed");
   try(FileOutputStream out=new FileOutputStream(sum)){out.write(Protocol.hash(first).getBytes(StandardCharsets.US_ASCII));out.getFD().sync();}
   if(!tmp.renameTo(original)||!sum.renameTo(digest))throw new IOException("Cannot preserve original; do not modify DSP");
   return load(folder);
  }finally{tmp.delete();sum.delete();}
 }
 public static synchronized byte[] load(File folder)throws IOException{
  byte[] b=read(new File(folder,"original.bin"));
  File f=new File(folder,"original.sha256");if(f.length()!=64)throw new IOException("Missing checksum");
  byte[] sum=new byte[64];try(DataInputStream in=new DataInputStream(new FileInputStream(f))){in.readFully(sum);}
  if(!Protocol.hash(b).equals(new String(sum,StandardCharsets.US_ASCII)))throw new IOException("Original SHA-256 mismatch");
  return b;
 }
 public static void export(OutputStream out,byte[] b)throws IOException{
  if(b.length!=Protocol.SIZE)throw new IOException("Invalid snapshot");
  try(ZipOutputStream zip=new ZipOutputStream(out)){
   zip.putNextEntry(new ZipEntry("original.bin"));zip.write(b);zip.closeEntry();
   zip.putNextEntry(new ZipEntry("SHA256.txt"));zip.write((Protocol.hash(b)+"  original.bin\n").getBytes(StandardCharsets.US_ASCII));zip.closeEntry();
   zip.putNextEntry(new ZipEntry("README.txt"));zip.write("KonturAudio A8, read-only snapshot (0x41). Restore format NOT verified. Do not upload this file to the DSP or rename it as a vendor preset. Keep a separate official preset export.\n".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
  }
 }
}
