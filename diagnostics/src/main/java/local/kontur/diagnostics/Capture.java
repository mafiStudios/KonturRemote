package local.kontur.diagnostics;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

final class Capture {
 interface Connection { Socket open() throws IOException; }
 final StringBuilder journal = new StringBuilder();
 final Map<String,byte[]> files = new LinkedHashMap<>();
 private final ByteArrayOutputStream trace=new ByteArrayOutputStream();
 private final StringBuilder index=new StringBuilder("elapsed_ms\tconnection\tdirection\toffset\tlength\n");
 private int connectionNumber;
 private final long started = System.nanoTime();
 private static final int BLOCK = 506, MAX_BYTES = 65536;

 void collect(Connection connection) {
  note("Kontur Diagnostics 2.2");
  byte[] model = attempt(connection,"30 · Идентификация", link -> {
   link.command(0x30);
   byte[] info = link.read(128);
   files.put("model.bin",info);
   note("Модель: "+name(info,30));
   return info;
  });
  String identity=model==null?"":name(model,30).replace(" ","");
  boolean pa=identity.equalsIgnoreCase("KonturAudioPA8")||identity.equalsIgnoreCase("KonturAudioPA6");
  boolean settingsComplete=false;
  if(pa){
   for(int op:new int[]{0x41,0x43,0x24,0x25}){
    String tag=String.format(java.util.Locale.ROOT,"%02x",op);
    attempt(connection,tag+" · Чтение PA",link->{
     link.command(0x30);
     if(!Arrays.equals(model,link.read(128)))throw new IOException("Идентификация изменилась");
     byte[] payload=link.readService(op);
     files.put(op==0x41?"settings.bin":op==0x43?"preset-names.bin":"telemetry-"+tag+".bin",payload);
     note("Ответ "+tag+": "+payload.length+" байт, CRC проверена");
     return payload;
    });
   }
   settingsComplete=files.containsKey("settings.bin");
  }else{
  byte[] settingsResult=attempt(connection,"41 · Активные настройки",link -> {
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
  settingsComplete=settingsResult!=null;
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
  note(DiagnosticPresentation.settingsStatus(settingsComplete, files.containsKey("partial-41.bin")));
  files.put("exchange.bin",trace.toByteArray());
  files.put("exchange-index.tsv",index.toString().getBytes(StandardCharsets.UTF_8));
 }
 private interface Exchange { byte[] read(Link link) throws IOException; }
 private byte[] attempt(Connection connection,String label,Exchange exchange){
  note(label);
  int number=++connectionNumber;
  try(Socket socket=connection.open()){
   Link link=new Link(socket,number);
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
 private final class Link {
  final Socket socket;
  final int number;
  final long deadline=System.nanoTime()+45000000000L;
  final ByteArrayOutputStream received=new ByteArrayOutputStream();
  Link(Socket socket,int number){this.socket=socket;this.number=number;}
  void command(int id)throws IOException{command(id,0);}
  void command(int id,int sequence)throws IOException{
   if(id!=0x30&&id!=0x41&&id!=0x43&&id!=0x24&&id!=0x25)throw new IOException("Разрешены только команды чтения");
   byte[] frame=new byte[32];
   frame[0]=0x7b;frame[1]=(byte)id;
   frame[6]=(byte)sequence;
   CRC32 crc=new CRC32();
   crc.update(frame,6,26);
   long value=crc.getValue();
   for(int i=0;i<4;i++)frame[2+i]=(byte)(value>>>(8*i));
   send(frame);
  }
  void send(byte[] payload)throws IOException{
   record(number,"TX",payload,0,payload.length);
   socket.getOutputStream().write(payload);
  }
  void ack()throws IOException{send(new byte[]{1});}

  byte[] readService(int command)throws IOException{
   int sequence=10;
   command(command,sequence);
   byte[] first;
   try{first=read(5,1200);}
   catch(java.net.SocketTimeoutException timeout){
    if(received.size()!=128)throw timeout;
    service(4,sequence,0);
    first=read(5);
   }
   requireService(first,5,sequence,0);
   byte[] length=read(5);
   int sum=0;for(int i=0;i<4;i++)sum+=length[i]&255;
   long size=le(length);
   if((sum&255)!=(length[4]&255)||size<1||size>MAX_BYTES)
    throw new IOException("Некорректный заголовок длины PA");
   ByteArrayOutputStream payload=new ByteArrayOutputStream((int)size);
   int id=0;
   int count=Math.min((int)size,498);
   for(;;){
    byte[] block=read(count+4);
    CRC32 crc=new CRC32();crc.update(block,4,count);
    if(crc.getValue()!=le(block))throw new IOException("CRC блока PA не совпала");
    payload.write(block,4,count);
    if(payload.size()==size)break;
    sequence=nextSequence(sequence);id=sequence;
    service(5,sequence,id);
    requireService(read(5),5,sequence,id);
    count=Math.min((int)size-payload.size(),503);
   }
   sequence=nextSequence(sequence);
   service(7,sequence,id);
   requireService(read(5),7,sequence,id);
   return payload.toByteArray();
  }
  int nextSequence(int value){return value>=250?10:value+1;}
  void service(int status,int sequence,int id)throws IOException{
   send(new byte[]{(byte)0xae,(byte)status,(byte)sequence,(byte)id,(byte)(0xae+status+sequence+id)});
  }
  void requireService(byte[] b,int status,int sequence,int id)throws IOException{
   if((b[0]&255)!=0xae)throw DiagnosticPresentation.serviceError(DiagnosticPresentation.ServiceFailure.FORMAT);
   if((b[1]&255)!=status)throw DiagnosticPresentation.serviceError(DiagnosticPresentation.ServiceFailure.STATE);
   if((b[2]&255)!=sequence)throw DiagnosticPresentation.serviceError(DiagnosticPresentation.ServiceFailure.ORDER);
   if((b[3]&255)!=id)throw DiagnosticPresentation.serviceError(DiagnosticPresentation.ServiceFailure.ASSOCIATION);
   if((b[4]&255)!=((0xae+status+sequence+id)&255))throw DiagnosticPresentation.serviceError(DiagnosticPresentation.ServiceFailure.INTEGRITY);
  }
  byte[] read(int count)throws IOException{
   return read(count,8000);
  }
  byte[] read(int count,int timeout)throws IOException{
   if(received.size()+count>MAX_BYTES+4096)throw new IOException("Превышен размер отчёта");
   byte[] bytes=new byte[count];
   InputStream input=socket.getInputStream();
   int offset=0;
   while(offset<count){
    long remaining=deadline-System.nanoTime();
    if(remaining<=0)throw new IOException("Истекло время чтения");
    socket.setSoTimeout((int)Math.min(timeout,Math.max(1,remaining/1000000)));
    int n=input.read(bytes,offset,count-offset);
    if(n<0)throw new IOException("Соединение закрыто устройством");
    received.write(bytes,offset,n);
    record(number,"RX",bytes,offset,n);
    offset+=n;
   }
   return bytes;
  }
 }
 private void record(int number,String direction,byte[] buffer,int start,int length)throws IOException{
  if(trace.size()+length>1024*1024)throw new IOException("Достигнут предел диагностического отчёта");
  index.append((System.nanoTime()-started)/1000000).append('\t').append(number).append('\t')
   .append(direction).append('\t').append(trace.size()).append('\t').append(length).append('\n');
  trace.write(buffer,start,length);
 }
}
