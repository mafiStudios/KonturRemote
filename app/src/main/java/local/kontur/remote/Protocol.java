package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.CRC32;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

public final class Protocol {
 public interface Log { void add(String text); }
 public interface Connect { Socket open() throws IOException; }
 public static final int SIZE=15005, BLOCK=506;
 public static byte[] frame(int cmd,byte[] payload){
  if(cmd!=0x30&&cmd!=0x41&&cmd!=0x24&&cmd!=0x43)throw new IllegalArgumentException("Read only");
  if(payload.length>26)throw new IllegalArgumentException();
  byte[] b=new byte[32];b[0]=0x7b;b[1]=(byte)cmd;System.arraycopy(payload,0,b,6,payload.length);
  long c=crc(b,6);for(int i=0;i<4;i++)b[2+i]=(byte)(c>>>(8*i));return b;
 }
 static long crc(byte[] b,int start){CRC32 c=new CRC32();c.update(b,start,b.length-start);return c.getValue();}
 static long le(byte[] b,int off){long n=0;for(int i=0;i<4;i++)n|=(long)(b[off+i]&255)<<(8*i);return n;}
 static void check(byte[] b)throws IOException{if(le(b,0)!=crc(b,4))throw new IOException("CRC mismatch");}
 static byte[] read(DataInputStream in,int n)throws IOException{byte[] b=new byte[n];in.readFully(b);return b;}
 static void send(OutputStream out,byte[] data)throws IOException{out.write(data);out.flush();}
 static void ack(OutputStream out)throws IOException{send(out,new byte[]{1});}
 static void log(Log l,String s){if(l!=null)l.add(s);}
 static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
 static byte[] identify(DataInputStream in,OutputStream out)throws IOException{
  send(out,frame(0x30,new byte[0]));byte[] info=read(in,128);
  if(!new String(info,StandardCharsets.US_ASCII).contains("KonturAudio A8"))throw new IOException("Неизвестная модель: "+hex(info));
  return info;
 }
 static byte[] settings(DataInputStream in,OutputStream out,byte[] model,Log l)throws IOException{
  send(out,frame(0x41,new byte[0]));byte[] header=read(in,4);
  for(int i=0;model!=null&&Arrays.equals(header,Arrays.copyOf(model,4));i++){
   if(i>=3)throw new IOException("Повторы модели");
   byte[] repeated=read(in,124);
   if(!Arrays.equals(repeated,Arrays.copyOfRange(model,4,128)))throw new IOException("Неизвестный повтор модели");
   header=read(in,4);log(l,"Повтор модели пропущен");
  }
  if(le(header,0)!=SIZE)throw new IOException("Размер настроек: "+le(header,0));
  byte[][] accepted=new byte[30][];ByteArrayOutputStream data=new ByteArrayOutputStream(SIZE);
  int next=0,dup=0;ack(out);
  while(next<30){
   byte[] h=read(in,6);int num=(h[4]&255)|((h[5]&255)<<8);
   if(num>next||num>=30)throw new IOException("Порядок блоков: "+num+" вместо "+next);
   int n=Math.min(BLOCK,SIZE-num*BLOCK);
   byte[] payload=read(in,n);byte[] packet=Arrays.copyOf(h,n+6);System.arraycopy(payload,0,packet,6,n);
   if(le(packet,0)!=crc(packet,4))throw new IOException("CRC блока "+num);
   if(num==next){accepted[num]=payload;data.write(payload);next++;log(l,"Блок "+num+" / 29: CRC OK");}
   else {if(!Arrays.equals(accepted[num],payload)||++dup>64)throw new IOException("Неверный повтор "+num);log(l,"Дубликат "+num+" пропущен");}
   ack(out);
  }
  byte[] result=data.toByteArray();if(result.length!=SIZE)throw new IOException("Неполный дамп");return result;
 }
 // Match the phone experiment: identify on one socket, read on a fresh socket.
 public static byte[] download(Connect connect,Log l)throws IOException{
  IOException last=null;
  for(int attempt=1;attempt<=3;attempt++){
   log(l,"Попытка "+attempt+" / 3");
   try{
    byte[] model;
    try(Socket s=connect.open()){s.setSoTimeout(10000);model=identify(new DataInputStream(s.getInputStream()),s.getOutputStream());log(l,"KonturAudio A8 подтверждён");}
    try(Socket s=connect.open()){s.setSoTimeout(10000);byte[] result=settings(new DataInputStream(s.getInputStream()),s.getOutputStream(),model,l);log(l,"Получено "+result.length+" байт; SHA-256 "+hash(result));return result;}
   }catch(IOException e){last=e;log(l,"Ошибка: "+e);if(attempt<3)try{Thread.sleep(1200);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IOException("Прервано",interrupted);}}
  }
  throw last;
 }
 private static byte[] readBeforeDeadline(DataInputStream in,Socket socket,int count,int timeoutMs,String stage)throws IOException{
  if(timeoutMs<1)throw new IllegalArgumentException("timeoutMs");
  long deadline=System.nanoTime()+timeoutMs*1000000L;
  byte[] data=new byte[count];int offset=0;
  while(offset<count){
   long remaining=deadline-System.nanoTime();
   if(remaining<=0)throw new SocketTimeoutException("Тайм-аут "+stage+": получено "+offset+" из "+count+" байт");
   long millis=(remaining+999999L)/1000000L;
   socket.setSoTimeout((int)Math.max(1L,Math.min(2147483647L,millis)));
   int n=in.read(data,offset,count-offset);
   if(n<0)throw new EOFException("Соединение закрыто на этапе "+stage+": получено "+offset+" из "+count+" байт");
   if(n==0)continue;
   offset+=n;
  }
  return data;
 }
 public static String[] presets(Connect connect)throws IOException{return presets(connect,null);}
 public static String[] presets(Connect connect,Log logger)throws IOException{return presets(connect,logger,10000,10000);}
 static String[] presets(Connect connect,Log logger,int readyTimeoutMs,int responseTimeoutMs)throws IOException{
  String stage="подключение";
  try(Socket s=connect.open()){
   log(logger,"Пресеты: TCP-соединение установлено");
   DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
   stage="отправка команды 0x43";send(out,frame(0x43,new byte[0]));
   log(logger,"Пресеты: команда 0x43 отправлена; ожидание READY (1 байт)");
   stage="ожидание READY";byte[] ready=readBeforeDeadline(in,s,1,readyTimeoutMs,stage);
   if((ready[0]&255)!=1)throw new IOException("READY списка пресетов: ожидался 0x01, получено 0x"+hex(ready));
   log(logger,"Пресеты: READY 0x01 получен");
   stage="отправка ACK READY";ack(out);
   log(logger,"Пресеты: ACK отправлен; ожидание ответа 326 байт");
   stage="чтение ответа 326 байт";byte[] reply=readBeforeDeadline(in,s,326,responseTimeoutMs,stage);
   log(logger,"Пресеты: получено 326 байт; проверка CRC");
   check(reply);
   String[] names=new String[10];
   for(int i=0;i<10;i++){int start=6+i*32,end=start;while(end<start+32&&reply[end]!=0)end++;names[i]=new String(reply,start,end-start,java.nio.charset.Charset.forName("windows-1251"));}
   stage="отправка финального ACK";ack(out);
   log(logger,"Пресеты: CRC OK, 10 названий разобраны, финальный ACK отправлен");
   return names;
  }catch(IOException e){log(logger,"Пресеты: ошибка на этапе "+stage+": "+e.getClass().getSimpleName()+": "+e.getMessage());throw e;}
 }
 public static String hash(byte[] data)throws IOException{try{return hex(MessageDigest.getInstance("SHA-256").digest(data));}catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}}
 // Compatibility with original desktop replay fixture, including its status poll.
 public static String inspect(Socket s,File folder)throws IOException{
  s.setSoTimeout(10000);DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
  byte[] info=identify(in,out);byte[] result=settings(in,out,info,null);
  send(out,frame(0x24,new byte[]{0,0x43,3}));check(read(in,108));
  try(FileOutputStream f=new FileOutputStream(new File(folder,"settings.bin"))){f.write(result);}
  return "KonturAudio A8 / "+result.length+" bytes / CRC OK";
 }
}
