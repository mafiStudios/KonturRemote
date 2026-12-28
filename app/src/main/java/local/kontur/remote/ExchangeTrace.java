package local.kontur.remote;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Records bytes at the socket boundary, including partial reads before a timeout. */
final class ExchangeTrace {
 private final File bytesFile,indexFile,journalFile;
 private OutputStream bytes;
 private Writer index;
 private Writer journal;
 private String failure="";
 private int nextConnection;
 private long offset;
 private long lastRecord=System.currentTimeMillis();
 private static final long HOUR=3600000L;
 private static final String[] PARTS={"exchange.bin","exchange-index.tsv","journal.txt","closed.dat"};
 private static final java.util.Set<File> active=java.util.Collections.synchronizedSet(new java.util.HashSet<>());


 ExchangeTrace(File directory)throws IOException {
  this(new File(directory,"session-"+System.currentTimeMillis()+"-"+java.util.UUID.randomUUID()),false);
 }

 private ExchangeTrace(File dir,boolean archived)throws IOException{
  bytesFile=new File(dir,"exchange.bin");
  indexFile=new File(dir,"exchange-index.tsv");
  journalFile=new File(dir,"journal.txt");
  if(archived){
   if(!bytesFile.isFile()||!indexFile.isFile()||!journalFile.isFile())throw new IOException("Журнал недоступен");
   offset=bytesFile.length();
   try(DataInputStream in=new DataInputStream(new FileInputStream(new File(dir,"closed.dat")))){
    lastRecord=in.readLong();
    if(offset!=in.readLong()||indexFile.length()!=in.readLong()||journalFile.length()!=in.readLong()||!in.readBoolean())
     failure="Запись сеанса неполная";
   }catch(IOException incomplete){failure="Завершение записи не подтверждено";}
   return;
  }
  if(!dir.mkdir())throw new IOException("Не удалось создать каталог диагностики");
  try{
  bytes=new BufferedOutputStream(new FileOutputStream(bytesFile));
  index=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(indexFile),StandardCharsets.UTF_8));
  journal=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(journalFile),StandardCharsets.UTF_8));
  index.write("epoch_ms\tconnection\tdirection\toffset\tlength\n");
  active.add(dir);
  }catch(IOException error){
   for(Closeable part:new Closeable[]{bytes,index,journal})if(part!=null)try{part.close();}catch(IOException ignored){}
   throw error;
  }
 }

 static long lastActivity(File dir){
  try(DataInputStream in=new DataInputStream(new FileInputStream(new File(dir,"closed.dat")))){
   long time=in.readLong();
   if(time>0)return time;
  }catch(IOException ignored){}
  long time=dir.lastModified();
  for(String part:PARTS)time=Math.max(time,new File(dir,part).lastModified());
  return time;
 }

 static boolean sessionFolder(File root,File dir){
  if(!dir.isDirectory()||!dir.getName().matches("session-[0-9]+-[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return false;
  try{return dir.getCanonicalFile().equals(new File(root.getCanonicalFile(),dir.getName()));}
  catch(IOException invalid){return false;}
 }

 static int expire(File root,long now){
  File[] dirs=root.listFiles();
  if(dirs==null)return 0;
  int remaining=0;
  for(File dir:dirs){
   if(!sessionFolder(root,dir)||active.contains(dir))continue;
   long last=lastActivity(dir);
   if(last<=0||now-last<=HOUR)continue;
   if(!removeSession(dir)){
    remaining++;
    // Without a valid closed.dat, deleting a part advances the fallback date.
    if(lastActivity(dir)!=last&&!dir.setLastModified(last))
     System.err.println("Не удалось восстановить дату каталога диагностики");
   }
  }
  return remaining;
 }
 private static boolean removeSession(File dir){
  // Keep the original timestamp until only the closing record remains.
  for(String name:PARTS){
   if(name.equals("closed.dat"))continue;
   File part=new File(dir,name);
   if(part.exists()&&!part.delete())return false;
  }
  String[] other=dir.list((folder,name)->!name.equals("closed.dat"));
  if(other==null||other.length!=0)return false;
  File record=new File(dir,"closed.dat");
  if(record.exists()&&!record.delete())return false;
  return dir.delete()||!dir.exists();
 }
 File directory(){return bytesFile.getParentFile();}
 static ExchangeTrace archived(File folder)throws IOException{return new ExchangeTrace(folder,true);}
 synchronized void flushLog(){
  if(bytes==null)return;
  try{bytes.flush();index.flush();journal.flush();}
  catch(IOException error){failure="Ошибка записи диагностики";close();}
 }

 synchronized Socket attach(Socket socket) {
  int connection=++nextConnection;
  return new Socket(){
   private InputStream input;
   private OutputStream output;
   @Override public InputStream getInputStream()throws IOException {
    if(input==null)input=new FilterInputStream(socket.getInputStream()){
     @Override public int read()throws IOException {
      int value=in.read();
      if(value>=0)append(connection,"RX",new byte[]{(byte)value},0,1);
      return value;
     }
     @Override public int read(byte[] b,int off,int len)throws IOException {
      int count=in.read(b,off,len);
      if(count>0)append(connection,"RX",b,off,count);
      return count;
     }
    };
    return input;
   }
   @Override public OutputStream getOutputStream()throws IOException {
    if(output==null)output=new FilterOutputStream(socket.getOutputStream()){
     @Override public void write(int value)throws IOException {
      write(new byte[]{(byte)value},0,1);
     }
     @Override public void write(byte[] b,int off,int len)throws IOException {
      append(connection,"TX-ATTEMPT",b,off,len);
      out.write(b,off,len);
     append(connection,"TX-OK",b,off,0);
     }
    };
    return output;
   }
   @Override public java.net.InetAddress getInetAddress(){return socket.getInetAddress();}
   @Override public void setTcpNoDelay(boolean on)throws java.net.SocketException {socket.setTcpNoDelay(on);}
   @Override public void setSoTimeout(int millis)throws java.net.SocketException {socket.setSoTimeout(millis);}
   @Override public void close()throws IOException {socket.close();}
  };
 }

 private synchronized void append(int connection,String direction,byte[] buffer,int start,int length){
  if(bytes==null)return;
  try{
   lastRecord=System.currentTimeMillis();
   bytes.write(buffer,start,length);
   index.write(System.currentTimeMillis()+"\t"+connection+"\t"+direction+"\t"+offset+"\t"+length+"\n");
   offset+=length;
  }catch(IOException error){
   failure="Запись обмена остановлена: "+error.getMessage();
   close();
  }
 }

 synchronized void log(String line){
  if(journal==null)return;
  lastRecord=System.currentTimeMillis();
  try{journal.write(line);}
  catch(IOException error){failure="Запись журнала остановлена: "+error.getMessage();close();}
 }

 boolean export(OutputStream destination,String reportHeader)throws IOException {
  long byteLength,indexLength,journalLength;
  String note;
  synchronized(this){
   if(bytes!=null){bytes.flush();index.flush();journal.flush();}
   byteLength=offset;
   indexLength=indexFile.length();
   journalLength=journalFile.length();
   note=failure;
  }
  try(ZipOutputStream zip=new ZipOutputStream(destination)){
   zip.putNextEntry(new ZipEntry("journal.txt"));
   zip.write((reportHeader+"\n"+note+"\n\n").getBytes(StandardCharsets.UTF_8));
   transfer(zip,journalFile,journalLength);
   zip.closeEntry();
   copy(zip,bytesFile,"exchange.bin",byteLength);
   copy(zip,indexFile,"exchange-index.tsv",indexLength);
  }
  return note.isEmpty();
 }

 private static void copy(ZipOutputStream zip,File file,String name,long length)throws IOException {
  zip.putNextEntry(new ZipEntry(name));
  transfer(zip,file,length);
  zip.closeEntry();
 }

 private static void transfer(ZipOutputStream zip,File file,long length)throws IOException {
  try(InputStream input=new FileInputStream(file)){
   byte[] buffer=new byte[8192];
   while(length>0){
    int count=input.read(buffer,0,(int)Math.min(buffer.length,length));
    if(count<0)throw new EOFException(file.getName());
    zip.write(buffer,0,count);
    length-=count;
   }
  }
 }

 synchronized void close(){
  if(bytes==null)return;
  for(Closeable part:new Closeable[]{bytes,index,journal}){
   try{part.close();}catch(IOException error){failure="Ошибка завершения журнала";}
  }
  try(DataOutputStream out=new DataOutputStream(new FileOutputStream(new File(directory(),"closed.dat")))){
   out.writeLong(lastRecord);out.writeLong(offset);out.writeLong(indexFile.length());
   out.writeLong(journalFile.length());out.writeBoolean(failure.isEmpty());
  }catch(IOException error){failure="Не удалось сохранить состояние журнала";}
  finally{active.remove(directory());}
  bytes=null;
  index=null;
  journal=null;
 }
}
