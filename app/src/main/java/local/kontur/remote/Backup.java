package local.kontur.remote;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

public final class Backup {
 private Backup(){}
 static File originalFolder(File base,long serial)throws IOException{
  if(serial<=0||serial>=0xffffffffL)throw new IOException("Серийный номер A8 не определён");
  File folder=new File(base,"A8-"+serial);
  if(!folder.isDirectory()&&!folder.mkdirs()&&!folder.isDirectory())throw new IOException("Папка исходной копии недоступна");
  return folder;
 }
 public static byte[] read(File file)throws IOException{
  if(file.length()!=Protocol.SIZE)throw new IOException("Invalid snapshot size");
  try(DataInputStream in=new DataInputStream(new FileInputStream(file))){byte[] b=new byte[Protocol.SIZE];in.readFully(b);if(in.read()!=-1)throw new IOException("Extra bytes");return b;}
 }
 public static synchronized byte[] preserve(File folder,byte[] first,byte[] second)throws IOException{
  if(first.length!=Protocol.SIZE||!Arrays.equals(first,second))throw new IOException("Two reads differ");
  return preserveRead(folder,first);
 }
 /** Stores a snapshot whose blocks have already been checked by the device protocol. */
 static synchronized byte[] preserveRead(File folder,byte[] snapshot)throws IOException{
  if(snapshot.length!=Protocol.SIZE)throw new IOException("Invalid snapshot size");
  File original=new File(folder,"original.bin"), digest=new File(folder,"original.sha256");
  boolean hasOriginal=original.exists(),hasDigest=digest.exists();
  if(hasOriginal&&hasDigest)return load(folder);
  byte[] checksum=Protocol.hash(snapshot).getBytes(StandardCharsets.US_ASCII);
  if(hasOriginal&&!Arrays.equals(read(original),snapshot))throw new IOException("Неполная исходная копия отличается от текущих настроек");
  if(hasDigest&&!Arrays.equals(readDigest(digest),checksum))throw new IOException("Контрольная сумма исходной копии отличается от текущих настроек");
  if(!hasOriginal)writeNew(folder,original,snapshot);
  if(!hasDigest)writeNew(folder,digest,checksum);
  return load(folder);
 }
 private static void writeNew(File folder,File target,byte[] bytes)throws IOException{
  File temp=File.createTempFile("snapshot-", ".tmp",folder);
  try{
   try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}
   if(target.exists()||!temp.renameTo(target))throw new IOException("Не удалось сохранить исходную копию");
  }finally{temp.delete();}
 }
 private static byte[] readDigest(File file)throws IOException{
  if(file.length()!=64)throw new IOException("Missing checksum");
  byte[] sum=new byte[64];try(DataInputStream in=new DataInputStream(new FileInputStream(file))){in.readFully(sum);}
  return sum;
 }
 public static synchronized byte[] load(File folder)throws IOException{
  byte[] b=read(new File(folder,"original.bin"));
  byte[] sum=readDigest(new File(folder,"original.sha256"));
  if(!Protocol.hash(b).equals(new String(sum,StandardCharsets.US_ASCII)))throw new IOException("Original SHA-256 mismatch");
  return b;
 }
 public static void export(OutputStream out,byte[] b)throws IOException{
  if(b.length!=Protocol.SIZE)throw new IOException("Invalid snapshot");
  try(ZipOutputStream zip=new ZipOutputStream(out)){
   zip.putNextEntry(new ZipEntry("original.bin"));zip.write(b);zip.closeEntry();
   zip.putNextEntry(new ZipEntry("SHA256.txt"));zip.write((Protocol.hash(b)+"  original.bin\n").getBytes(StandardCharsets.US_ASCII));zip.closeEntry();
   zip.putNextEntry(new ZipEntry("README.txt"));zip.write("Kontur, read-only snapshot (0x41). Restore format NOT verified. Do not upload this file to the DSP or rename it as a vendor preset. Keep a separate official preset export.\n".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
  }
 }
}
