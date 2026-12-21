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

 ExchangeTrace(File directory)throws IOException {
  bytesFile=File.createTempFile("kontur-wire-", ".bin",directory);
  indexFile=File.createTempFile("kontur-wire-", ".txt",directory);
  journalFile=File.createTempFile("kontur-journal-", ".txt",directory);
  bytes=new BufferedOutputStream(new FileOutputStream(bytesFile));
  index=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(indexFile),StandardCharsets.UTF_8));
  journal=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(journalFile),StandardCharsets.UTF_8));
  index.write("epoch_ms\tconnection\tdirection\toffset\tlength\n");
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
   @Override public void setSoTimeout(int millis)throws java.net.SocketException {socket.setSoTimeout(millis);}
   @Override public void close()throws IOException {socket.close();}
  };
 }

 private synchronized void append(int connection,String direction,byte[] buffer,int start,int length){
  if(bytes==null)return;
  try{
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
  try{journal.write(line);}
  catch(IOException error){failure="Запись журнала остановлена: "+error.getMessage();close();}
 }

 void export(OutputStream destination,String reportHeader)throws IOException {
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
  try{bytes.close();}catch(IOException ignored){}
  try{index.close();}catch(IOException ignored){}
  try{journal.close();}catch(IOException ignored){}
  bytes=null;
  index=null;
  journal=null;
 }
}
