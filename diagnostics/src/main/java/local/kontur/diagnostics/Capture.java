package local.kontur.diagnostics;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;

final class Capture {
 interface Connection { Socket open() throws IOException; }
 final StringBuilder journal = new StringBuilder();
 final Map<String,byte[]> files = new LinkedHashMap<>();
 private final long started = System.nanoTime();
 private static final int BLOCK = 506, MAX_BYTES = 65536;

 void collect(Connection connection) {
  byte[] model = attempt(connection,"30 · Идентификация", link -> {
   link.command(0x30);
   byte[] info = link.read(128);
   files.put("model.bin",info);
   note("Модель: "+name(info,30));
   return info;
  });
  attempt(connection,"41 · Активные настройки",link -> {
   link.command(0x41);
   byte[] header = link.read(4);
   if(model!=null && Arrays.equals(header,Arrays.copyOf(model,4))){
    byte[] repeated=link.read(124);
    if(!Arrays.equals(repeated,Arrays.copyOfRange(model,4,128)))throw new IOException("Повтор идентификации изменился");
    header=link.read(4);
   }
   files.put("settings-header.bin",header);
   long size=le(header);
   // Accept changes to payload size within the established block framing.
   if(size<1||size>MAX_BYTES)throw new IOException("Неизвестный размер: "+size);
   link.ack();
   ByteArrayOutputStream data=new ByteArrayOutputStream((int)size);
   int blocks=((int)size+BLOCK-1)/BLOCK;
   byte[][] accepted=new byte[blocks][];
   int next=0;
   for(int attempts=0;next<blocks&&attempts<blocks+12;attempts++){
    byte[] h=link.read(6);
    int index=(h[4]&255)|((h[5]&255)<<8);
    if(index>next||index>=blocks)throw new IOException("Нарушена последовательность блоков: "+index);
    byte[] body=link.read(Math.min(BLOCK,(int)size-index*BLOCK));
    if(!valid(h,body)){note("CRC блока "+index+" не совпала. Ожидание повтора.");continue;}
    if(index==next){
     accepted[index]=body;
     data.write(body,0,body.length);
     files.put("settings.bin",data.toByteArray());
     next++;
    }else if(!Arrays.equals(accepted[index],body))throw new IOException("Повтор блока изменился");
    link.ack();
   }
   if(data.size()!=size)throw new IOException("Получено "+data.size()+" из "+size+" байт");
   note("Настройки: "+size+" байт, все блоки прошли CRC");
   return data.toByteArray();
  });
  attempt(connection,"43 · Список пресетов",link -> {
   link.command(0x30);
   link.read(128);
   link.command(0x43);
   byte[] first=link.read(1);
   if(first[0]==2){link.command(0x43);first=link.read(1);}
   if(first[0]==1){link.ack();}
   else {
    byte[] tail=link.read(3);
    byte[] header={first[0],tail[0],tail[1],tail[2]};
    files.put("presets-header.bin",header);
    if(le(header)!=320)throw new IOException("Неизвестный заголовок пресетов");
    link.ack();
   }
   byte[] packet=link.read(326);
   files.put("presets.bin",packet);
   byte[] header=Arrays.copyOf(packet,6),body=Arrays.copyOfRange(packet,6,packet.length);
   if(!valid(header,body))throw new IOException("CRC списка пресетов не совпала");
   link.ack();
   note("Список пресетов считан");
   return packet;
  });
 }
 private interface Exchange { byte[] read(Link link) throws IOException; }
 private byte[] attempt(Connection connection,String label,Exchange exchange){
  note(label);
  try(Socket socket=connection.open()){
   Link link=new Link(socket);
   try{return exchange.read(link);}
   catch(IOException error){
    if(link.received.size()>0)files.put("partial-"+label.substring(0,2)+".bin",link.received.toByteArray());
    throw error;
   }
  }catch(IOException error){note("Ошибка: "+error.getMessage());return null;}
 }
 private void note(String message){journal.append((System.nanoTime()-started)/1000000).append(" мс  ").append(message).append('\n');}
 private static String name(byte[] bytes,int start){
  int end=start;
  while(end<start+32&&bytes[end]!=0)end++;
  return new String(bytes,start,end-start,Charset.forName("windows-1251")).replaceAll("[\\p{Cntrl}]","?");
 }
 private static long le(byte[] b){
  return (b[0]&255L)|((b[1]&255L)<<8)|((b[2]&255L)<<16)|((b[3]&255L)<<24);
 }
 private static boolean valid(byte[] h,byte[] body){
  CRC32 crc=new CRC32();
  crc.update(h,4,2);
  crc.update(body);
  return crc.getValue()==le(h);
 }
 private static final class Link {
  final Socket socket;
  final long deadline=System.nanoTime()+45000000000L;
  final ByteArrayOutputStream received=new ByteArrayOutputStream();
  Link(Socket socket){this.socket=socket;}
  void command(int id)throws IOException{
   if(id!=0x30&&id!=0x41&&id!=0x43)throw new IOException("Разрешены только команды чтения");
   byte[] frame=new byte[32];
   frame[0]=0x7b;frame[1]=(byte)id;
   CRC32 crc=new CRC32();
   crc.update(frame,6,26);
   long value=crc.getValue();
   for(int i=0;i<4;i++)frame[2+i]=(byte)(value>>>(8*i));
   socket.getOutputStream().write(frame);
  }
  void ack()throws IOException{socket.getOutputStream().write(1);}
  byte[] read(int count)throws IOException{
   if(received.size()+count>MAX_BYTES+4096)throw new IOException("Превышен размер отчёта");
   byte[] bytes=new byte[count];
   InputStream input=socket.getInputStream();
   int offset=0;
   while(offset<count){
    long remaining=deadline-System.nanoTime();
    if(remaining<=0)throw new IOException("Истекло время чтения");
    socket.setSoTimeout((int)Math.min(8000,Math.max(1,remaining/1000000)));
    int n=input.read(bytes,offset,count-offset);
    if(n<0)throw new IOException("Соединение закрыто устройством");
    received.write(bytes,offset,n);
    offset+=n;
   }
   return bytes;
  }
 }
}
