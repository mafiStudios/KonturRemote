package local.kontur.remote;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.zip.ZipInputStream;

public final class ExchangeTraceTest {
 static void check(boolean condition,String message){
  if(!condition)throw new AssertionError(message);
 }
 static void checkPartialExpiry(File root)throws IOException{
  ExchangeTrace trace=new ExchangeTrace(root);
  trace.log("old session");
  trace.close();
  File dir=trace.directory();
  long now=System.currentTimeMillis();
  long last=now-3600001L;
  try(RandomAccessFile record=new RandomAccessFile(new File(dir,"closed.dat"),"rw")){
   record.writeLong(last);
  }
  Path index=dir.toPath().resolve("exchange-index.tsv");
  Files.delete(index);
  Files.createDirectory(index);
  Path blocker=Files.createFile(index.resolve("keep"));
  Path foreign=Files.createFile(dir.toPath().resolve("user.zip"));
  check(ExchangeTrace.expire(root,now)==1,"Partial failure must count once");
  check(!new File(dir,"exchange.bin").exists()&&Files.exists(blocker),"Partial deletion scope");
  check(ExchangeTrace.lastActivity(dir)==last,"Partial deletion changed session date");
  Files.delete(blocker);
  Files.delete(index);
  check(ExchangeTrace.expire(root,now+1)==1,"Foreign file must prevent directory removal");
  check(Files.exists(foreign)&&ExchangeTrace.lastActivity(dir)==last,"Foreign file or date lost");
  Files.delete(foreign);
  check(ExchangeTrace.expire(root,now+2)==0&&!dir.exists(),"Retry delayed or counted missing files");
 }
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("kontur-log-test").toFile();
  ExchangeTrace first=new ExchangeTrace(root);
  first.log("Kontur Remote test-version · Android test-os\n");
  first.log("first device");
  boolean[] configured={false};
  try(Socket socket=first.attach(new Socket(){
   public void setTcpNoDelay(boolean on){configured[0]=on;}
   public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
  })){
   socket.setTcpNoDelay(true);
   check(configured[0],"TCP option applied to trace wrapper instead of DSP connection");
   socket.getOutputStream().write(new byte[]{1,2,3});
  }
  first.close();
  File dir=first.directory();
  long last=ExchangeTrace.lastActivity(dir);
  ExchangeTrace second=new ExchangeTrace(root);
  second.log("second device");second.flushLog();
  try{
   ExchangeTrace.archived(dir).export(new OutputStream(){
    int left=64;
    public void write(int b)throws IOException{if(--left<0)throw new IOException("full");}
   },"report");
   throw new AssertionError("Reported success on interrupted export");
  }catch(IOException expected){check("full".equals(expected.getMessage()),"Unexpected export error");}
  File exported=new File(root,"saved.zip");
  try(OutputStream out=new FileOutputStream(exported)){
   check(ExchangeTrace.archived(dir).export(out,"report"),"Archive not complete");
  }
  try(ZipInputStream zip=new ZipInputStream(new FileInputStream(exported))){
   zip.getNextEntry();
   String journal=new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
   check(journal.contains("test-version"),"Missing original version after retry");
   check(journal.contains("first device")&&!journal.contains("second device"),"Session mix");
   zip.getNextEntry();check(java.util.Arrays.equals(zip.readAllBytes(),new byte[]{1,2,3}),"Lost wire data");
  }
  ExchangeTrace.expire(root,last+3600000L);
  check(dir.exists(),"Expired at exact boundary");
  ExchangeTrace.expire(root,last+3600001L);
  check(!dir.exists()&&exported.length()>0,"Expiry scope");
  check(ExchangeTrace.expire(root,last+7200000L)==0,"Active session counted as failure");
  check(new File(second.directory(),"journal.txt").length()>0,"Deleted active session data");
  checkPartialExpiry(root);
  second.close();
  Files.write(new File(second.directory(),"exchange.bin").toPath(),new byte[]{4});
  check(!ExchangeTrace.archived(second.directory()).export(new ByteArrayOutputStream(),"report"),"Damaged trace reported complete");
  ExchangeTrace.expire(root,ExchangeTrace.lastActivity(second.directory())+3600001L);
  Files.delete(exported.toPath());Files.delete(root.toPath());
  System.out.println("Trace expiry, archive integrity and session isolation OK");
 }
}
