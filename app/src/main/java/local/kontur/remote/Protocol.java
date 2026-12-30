package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.zip.CRC32;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

public final class Protocol {
 public interface Log { void add(String text); }
 public interface Connect {
  Socket open() throws IOException;
  default Socket openForEdit() throws IOException{return open();}
  default void verifyIdentity(byte[] model)throws IOException{}
 }

 // One guard per user connection. All transport reopens share the original identity.
 static final class SessionIdentity {
  private byte[] original;
  synchronized byte[] snapshot(){return original==null?null:original.clone();}
  synchronized void accept(byte[] id)throws IOException{
   if(id.length!=128)throw new IOException("Неполный ответ DSP");
   if(original==null){original=id.clone();return;}
   if(!identificationModel(original).equals(identificationModel(id)) ||
      le(original,4)!=le(id,4)||le(original,8)!=le(id,8)||le(original,16)!=le(id,16)||
      le(original,20)!=le(id,20)||le(original,24)!=le(id,24)||original[95]!=id[95])
    throw new IOException("Изменился DSP или прошивка. Подключитесь снова для проверки карты.");
  }
  Connect bind(Connect connection){
   return new Connect(){
    public Socket open()throws IOException{return connection.open();}
    public void verifyIdentity(byte[] id)throws IOException{connection.verifyIdentity(id);accept(id);}
   };
  }
 }

 static Connect guardOpen(Connect delegate,WriteCancelled cancelled,String message){
  return new Connect(){
   public Socket open()throws IOException{
    if(cancelled.requested())throw new IOException(message);
    return delegate.open();
   }
   public void verifyIdentity(byte[] model)throws IOException{delegate.verifyIdentity(model);}
  };
 }

 static Connect forDevice(Connect delegate,boolean c8,long serial,String firmware){
  return new Connect(){
   public Socket open()throws IOException{return delegate.open();}
   public void verifyIdentity(byte[] model)throws IOException{
    delegate.verifyIdentity(model);
    if(c8Model(model)!=c8||le(model,4)!=serial||!firmwareVersion(model).equals(firmware))
     throw new IOException("Подключён другой процессор или изменилась прошивка. Подключись снова.");
   }
  };
 }
 interface WriteCancelled {boolean requested();}
 public static final int SIZE=15005, BLOCK=506;
 public static final int TCP_CONNECT_TIMEOUT_MS=5000;
 public static final int IDENTIFY_TIMEOUT_MS=8000;
 public static final int SETTINGS_HEADER_TIMEOUT_MS=8000;
 public static final int SETTINGS_BLOCK_TIMEOUT_MS=10000;
 public static final int SETTINGS_TOTAL_TIMEOUT_MS=60000;
 public static final int DOWNLOAD_TOTAL_TIMEOUT_MS=90000;
 public static final int PRESET_READY_TIMEOUT_MS=5000;
 public static final int PRESET_DATA_TIMEOUT_MS=10000;
 private static final int OPTIONAL_WRITE_REPLY_TIMEOUT_MS=400;
 private static final int METER_REPLY_TIMEOUT_MS=550;
 private static final byte[] METER_REQUEST={0,0x43,3};

 public static byte[] frame(int cmd,byte[] payload){
  if(cmd!=0x30&&cmd!=0x41&&cmd!=0x24&&cmd!=0x25&&cmd!=0x43)throw new IllegalArgumentException("Read only");
  return commandFrame(cmd,payload);
 }
 private static byte[] commandFrame(int cmd,byte[] payload){
  if(payload.length>26)throw new IllegalArgumentException();
  byte[] b=new byte[32];b[0]=0x7b;b[1]=(byte)cmd;System.arraycopy(payload,0,b,6,payload.length);
  long c=crc(b,6);for(int i=0;i<4;i++)b[2+i]=(byte)(c>>>(8*i));return b;
 }
 static long crc(byte[] b,int start){CRC32 c=new CRC32();c.update(b,start,b.length-start);return c.getValue();}
 static long le(byte[] b,int off){long n=0;for(int i=0;i<4;i++)n|=(long)(b[off+i]&255)<<(8*i);return n;}
 static void check(byte[] b)throws IOException{long actual=crc(b,4),expected=le(b,0);if(expected!=actual)throw new IOException("CRC mismatch: expected "+Long.toHexString(expected)+", calculated "+Long.toHexString(actual));}
 static byte[] read(DataInputStream in,int n)throws IOException{byte[] b=new byte[n];in.readFully(b);return b;}
 static void send(OutputStream out,byte[] data)throws IOException{out.write(data);out.flush();}
 static void ack(OutputStream out)throws IOException{send(out,new byte[]{1});}
 static void log(Log l,String s){if(l!=null)l.add(s);}
 static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(Locale.ROOT,"%02x",v&255));return s.toString();}
 private static long deadlineAfter(int ms){return System.nanoTime()+ms*1000000L;}
 private static long earlier(long a,long b){return Math.min(a,b);}
 private static byte[] readBeforeDeadline(DataInputStream in,Socket socket,int count,long deadline,String stage)throws IOException{
  byte[] data=new byte[count];int offset=0;
  while(offset<count){
   long remaining=deadline-System.nanoTime();
   if(remaining<=0)throw new SocketTimeoutException("Тайм-аут этапа «"+stage+"»: получено "+offset+" из "+count+" байт");
   long millis=(remaining+999999L)/1000000L;
   socket.setSoTimeout((int)Math.max(1L,Math.min(2147483647L,millis)));
   int n;
   try{n=in.read(data,offset,count-offset);}
   catch(SocketTimeoutException timeout){throw new SocketTimeoutException("Тайм-аут этапа «"+stage+"»: получено "+offset+" из "+count+" байт");}
   if(n<0)throw new EOFException("Соединение закрыто на этапе «"+stage+"»: получено "+offset+" из "+count+" байт");
   if(n==0)continue;
   offset+=n;
  }
  return data;
 }
 static byte[] readFor(DataInputStream in,Socket socket,int count,int timeoutMs,long operationDeadline,String stage)throws IOException{
  return readBeforeDeadline(in,socket,count,earlier(deadlineAfter(timeoutMs),operationDeadline),stage);
 }
 private static byte[] identify(Socket socket,Log l,long operationDeadline,int timeoutMs)throws IOException{
  return identify(socket,l,operationDeadline,timeoutMs,false);
 }
 static String identificationModel(byte[] info){
  if(info.length!=128)return "";
  int end=30;
  while(end<62&&info[end]!=0)end++;
  return new String(info,30,end-30,StandardCharsets.US_ASCII);
 }
 static String identityDetails(byte[] info){
  return "SN "+le(info,4)+" · HW "+le(info,16)+" · FW "+le(info,20)+" · ADAU "+le(info,24)
   +" · минимум ПО "+le(info,12)+" · выходной протокол "+le(info,8)+" · транспорт "+(info[95]&255);
 }
 static String firmwareVersion(byte[] info){
  if(info.length!=128)return "";
  long device=le(info,16),revision=le(info,8);
  return device>=10000000&&device<=99999999&&revision<=65535?device+"_"+revision:"";
 }
 private static boolean c8Model(byte[] info){return identificationModel(info).equals("KonturAudio C8");}
 static final class PaDetected extends IOException {
  final byte[] identity;
  PaDetected(byte[] info){super("Обнаружен "+identificationModel(info));identity=info.clone();}
 }
 private static byte[] identify(Socket socket,Log l,long operationDeadline,int timeoutMs,boolean allowC8)throws IOException{
  DataInputStream in=new DataInputStream(socket.getInputStream());OutputStream out=socket.getOutputStream();
  log(l,"Идентификация: отправка команды 0x30");
  send(out,frame(0x30,new byte[0]));
  log(l,"Идентификация: команда 0x30 отправлена; ожидание 128 байт");
  byte[] info=readFor(in,socket,128,timeoutMs,operationDeadline,"ответ идентификации 0x30 (128 байт)");
  log(l,"Идентификация: получено 128 байт");
  if(identificationModel(info).equals("Kontur Audio PA6")||identificationModel(info).equals("Kontur Audio PA8"))
   throw new PaDetected(info);
  if(c8Model(info)){
   if(!allowC8)throw new IOException("C8 распознан. Доступно чтение.");
   log(l,"Идентификация C8 · "+identityDetails(info));
   return info;
  }
  if(!identificationModel(info).equals("KonturAudio A8")){
   int block=blockNumber(info);
   if(block<30){
    // Some firmware sessions resume sending a previously interrupted settings transfer.
    // Never interpret its data as a model or a new snapshot; ACK only CRC-valid frames.
    finishStaleTransfer(in,out,socket,info,l,operationDeadline,timeoutMs);
    throw new IOException("Остаток старой передачи завершён; требуется новое чтение");
   }
   throw new IOException("Устройство ответило, но совместимость не подтверждена. Ответ: "+hex(info));
  }
  log(l,"Идентификация A8 · "+identityDetails(info));
  return info;
 }
 private static int blockNumber(byte[] b){return (b[4]&255)|((b[5]&255)<<8);}
 static final class ProtectedPresetHint extends IOException {
  ProtectedPresetHint(long actual,int expected){
   super("Похоже, пресет зашифрован и защищён паролем. Редактирование недоступно. Для работы с этим пресетом используйте KADSP. Размер ответа "+actual+" байт вместо "+expected+".");
  }
 }
 // Sizes observed on the KADSP simulator are a hint, never a compatibility decision.
 static IOException settingsSizeError(long actual,int expected,String fallback){
  if((expected==SIZE&&actual==15117)||(expected==15031&&actual==15163)||(expected==17123&&actual==17265))
   return new ProtectedPresetHint(actual,expected);
  return new IOException(fallback);
 }
 private static int packetSize(int block){return 6+Math.min(BLOCK,SIZE-block*BLOCK);}
 private static void finishStaleTransfer(DataInputStream in,OutputStream out,Socket socket,byte[] prefix,Log l,long operationDeadline,int timeoutMs)throws IOException{
  long recoveryDeadline=earlier(deadlineAfter(20000),operationDeadline);
  int previous=-1;byte[] previousPacket=null;
  for(int count=0;count<64;count++){
   int num=blockNumber(prefix);
   if(num>=30||(previous>=0&&num!=previous&&num!=previous+1))
    throw new IOException("Неожиданный номер остаточного блока "+num+"; ACK не отправлен");
   byte[] packet=Arrays.copyOf(prefix,packetSize(num));
   byte[] tail=readFor(in,socket,packet.length-prefix.length,timeoutMs,recoveryDeadline,"остаточный блок "+num);
   System.arraycopy(tail,0,packet,prefix.length,tail.length);
   check(packet);
   if(num==previous&&!Arrays.equals(packet,previousPacket))throw new IOException("Изменённый повтор остаточного блока; ACK не отправлен");
   ack(out);log(l,"Восстановление сеанса: остаточный блок "+num+" CRC OK, ACK; данные отброшены");
   if(num==29)return;
   previous=num;previousPacket=packet;
   prefix=readFor(in,socket,6,timeoutMs,recoveryDeadline,"заголовок остаточного блока");
  }
  throw new IOException("Слишком много остаточных блоков");
 }
 private static byte[] settings(Socket socket,byte[] model,Log l,long operationDeadline,int headerTimeoutMs,int blockTimeoutMs,int settingsTotalTimeoutMs)throws IOException{
  return transferSettings(socket,model,l,headerTimeoutMs,blockTimeoutMs,
   earlier(deadlineAfter(settingsTotalTimeoutMs),operationDeadline),0x41,new byte[0]);
 }
 private static byte[] transferSettings(Socket socket,byte[] model,Log l,int headerTimeoutMs,int blockTimeoutMs,long transferDeadline,int command,byte[] commandPayload)throws IOException{
  DataInputStream in=new DataInputStream(socket.getInputStream());OutputStream out=socket.getOutputStream();
  String commandLabel=String.format(Locale.ROOT,"0x%02x",command);
  log(l,"Настройки: отправка команды "+commandLabel);
  send(out,commandFrame(command,commandPayload));
  log(l,"Настройки: команда "+commandLabel+" отправлена; ожидание заголовка размера (4 байта)");
  byte[] header=readFor(in,socket,4,headerTimeoutMs,transferDeadline,"заголовок ответа "+commandLabel);
  for(int i=0;model!=null&&Arrays.equals(header,Arrays.copyOf(model,4));i++){
   if(i>=3)throw new IOException("Настройки: получено слишком много повторов заголовка модели");
   log(l,"Настройки: обнаружен повтор заголовка модели; чтение оставшихся 124 байт");
   byte[] repeated=readFor(in,socket,124,headerTimeoutMs,transferDeadline,"повтор данных модели");
   if(!Arrays.equals(repeated,Arrays.copyOfRange(model,4,128)))throw new IOException("Настройки: содержимое повтора модели не совпадает");
   header=readFor(in,socket,4,headerTimeoutMs,transferDeadline,"следующий заголовок размера");
   log(l,"Настройки: повтор модели пропущен");
  }
  long announced=le(header,0);
  if(announced!=SIZE)throw settingsSizeError(announced,SIZE,"Настройки недоступны: устройство объявило размер "+announced+" байт вместо "+SIZE);
  log(l,"Настройки: размер подтверждён — "+SIZE+" байт, ожидается 30 блоков");
  byte[][] accepted=new byte[30][];ByteArrayOutputStream data=new ByteArrayOutputStream(SIZE);
  int next=0,dup=0,bad=0;
  long retransmitDeadline=Long.MAX_VALUE;
  ack(out);log(l,"Настройки: стартовый ACK отправлен; ожидание блоков");
  while(next<30){
   long blockDeadline=earlier(earlier(deadlineAfter(blockTimeoutMs),transferDeadline),retransmitDeadline);
   String blockLabel="блок "+next+" / 29";
   byte[] h=readBeforeDeadline(in,socket,6,blockDeadline,blockLabel+" — заголовок (6 байт)");
   int num=(h[4]&255)|((h[5]&255)<<8);
   if(num>next||num>=30)throw new IOException("Неверный порядок блоков: получен "+num+", ожидался "+next);
   int n=Math.min(BLOCK,SIZE-num*BLOCK);
   byte[] payload=readBeforeDeadline(in,socket,n,blockDeadline,blockLabel+" — данные ("+n+" байт)");
   byte[] packet=Arrays.copyOf(h,n+6);System.arraycopy(payload,0,packet,6,n);
   long expected=le(packet,0),actual=crc(packet,4);
   if(expected!=actual){
    if(++bad>2)throw new IOException("Повторные ошибки CRC блока "+num+"; ACK не отправлен");
    log(l,"CRC блока "+num+" не совпала: ожидалась "+Long.toHexString(expected)+", вычислена "+Long.toHexString(actual)+"; ACK не отправлен, ожидаем повтор");
    retransmitDeadline=earlier(retransmitDeadline,deadlineAfter(2200));
    continue;
   }
   if(num==next){bad=0;retransmitDeadline=Long.MAX_VALUE;}
   boolean newBlock=(num==next);
   if(newBlock){accepted[num]=payload;data.write(payload);next++;}
   else {if(!Arrays.equals(accepted[num],payload)||++dup>64)throw new IOException("Некорректный повтор блока "+num); }
   ack(out);
   if(newBlock)log(l,"Блок "+num+" / 29: CRC OK; ACK отправлен; прогресс "+data.size()+" / "+SIZE+" байт");
   else log(l,"Дубликат блока "+num+" пропущен; ACK повторён");
  }
  byte[] result=data.toByteArray();
  if(result.length!=SIZE)throw new IOException("Неполный дамп: "+result.length+" из "+SIZE+" байт");
  log(l,"Настройки: все 30 блоков получены, CRC OK");
  return result;
 }
 static final class MeterReading {
  final double[] levels;
  MeterReading(){this(18);}
  MeterReading(int size){levels=new double[size];}
  final double[] compression=new double[8];

  static MeterReading decode(byte[] reply)throws IOException{
   if(reply.length!=108)throw new IOException("Некорректный размер пакета индикаторов");
   check(reply);
   MeterReading result=new MeterReading();
   for(int i=0;i<result.levels.length;i++){
    long raw=Snapshot.value(reply,4+4*i);
    result.levels[i]=raw==0?Double.NEGATIVE_INFINITY:20*Math.log10(raw/16777216.0)+24.11;
   }
   for(int i=0;i<result.compression.length;i++){
    long raw=Snapshot.value(reply,76+4*i);
    result.compression[i]=raw==0?Double.POSITIVE_INFINITY:Math.max(0,-20*Math.log10(raw/16777216.0));
   }
   return result;
  }
 }

 static final class MeterSession implements AutoCloseable {
  private final Socket socket;
  private final DataInputStream input;
  private final OutputStream output;

  MeterSession(Connect connect)throws IOException{
   socket=connect.open();
   try{
    connect.verifyIdentity(identify(socket,null,Long.MAX_VALUE,1000,true));
    input=new DataInputStream(socket.getInputStream());
    output=socket.getOutputStream();
   }catch(IOException|RuntimeException error){
    try{socket.close();}catch(IOException ignored){}
    throw error;
   }
  }

  MeterReading poll()throws IOException{
   send(output,frame(0x24,METER_REQUEST));
   return MeterReading.decode(readFor(input,socket,108,METER_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"индикаторы уровня"));
  }

  @Override public void close()throws IOException{socket.close();}
 }

 static final class CommandTiming {
  long sent,waited;
  void reset(){sent=waited=0;}
  void sendPacket(OutputStream out,byte[] data)throws IOException{
   long start=System.nanoTime();
   try{send(out,data);}finally{sent+=System.nanoTime()-start;}
  }
  byte[] reply(DataInputStream input,Socket socket,int size,int timeout,long deadline,String label)throws IOException{
   long start=System.nanoTime();
   try{return readFor(input,socket,size,timeout,deadline,label);}finally{waited+=System.nanoTime()-start;}
  }
  String report(){
   return "Отправка "+sent/1000000+" мс, ожидание ответа DSP "+waited/1000000+" мс";
  }
 }

 static final class WriteSession implements AutoCloseable {
  final CommandTiming timing=new CommandTiming();
  final Socket socket; final byte[] snapshot; final DataInputStream input; final OutputStream output;
  final boolean c8;
  final String firmware;
  final long serial;
  private boolean crossoverNeedsPoll, payloadAttempted;
  WriteSession(Socket socket,byte[] snapshot,boolean c8,String firmware,long serial)throws IOException{
   this.socket=socket;this.snapshot=snapshot;this.c8=c8;this.firmware=firmware;
   this.serial=serial;
   input=new DataInputStream(socket.getInputStream());output=socket.getOutputStream();
  }

  MeterReading poll()throws IOException{
   send(output,frame(0x24,METER_REQUEST));
   MeterReading reading=MeterReading.decode(readFor(input,socket,108,METER_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"индикаторы уровня"));
   crossoverNeedsPoll=false;
   return reading;
  }

  void write(ChannelChanges changes,int index,long deadline)throws IOException{
   ChannelPacket packet=changes.packets.get(index);
   boolean crossover=packet.header!=null&&packet.payload.length==139&&packet.header[1]==0x28;
   if(packet.header!=null){
    try{
     if(c8&&crossover&&crossoverNeedsPoll)poll();
     timing.sendPacket(output,packet.header);
     if(timing.reply(input,socket,1,PRESET_READY_TIMEOUT_MS,deadline,"готовность к записи канала")[0]!=1)
      throw new IOException("Контур не готов принять параметры канала");
    }catch(IOException error){
     if(c8)throw new WriteNotSent(serial,firmware,changes,index,error);
     throw error;
    }
   }
   try{
    payloadAttempted=true;
    timing.sendPacket(output,packet.payload);
    byte[] reply=timing.reply(input,socket,packet.sequence<0?1:2,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,deadline,"подтверждение записи канала");
    if(!(packet.sequence<0?reply[0]==1:WritePreview.ackMatches(reply,packet.sequence)))
     throw new IOException("Контур не подтвердил запись параметра канала");
   }catch(IOException error){
    if(c8)throw new C8WriteFailure("Применение команды не подтверждено",serial,firmware,changes,index,error);
    throw error;
   }
   if(crossover)crossoverNeedsPoll=true;
  }
  @Override public void close()throws IOException{socket.close();}
 }
 /** Mirrors the captured KADSP session before any mutating command is allowed. */
 private static WriteSession openWriteSession(Connect connect,Log logger,byte[] displayed)throws IOException{
  WriteSession session=openChannelSession(connect,logger,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
   SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,false);
  try{
   Snapshot.requireWritableMap(session.snapshot,false);
   if(displayed!=null&&!Arrays.equals(displayed,session.snapshot))
    throw new IOException("Настройки изменились перед записью. Считай их снова.");
   return session;
  }catch(IOException error){
   try{session.close();}catch(IOException closeError){error.addSuppressed(closeError);}
   throw error;
  }
 }
 private static WriteSession openChannelSession(Connect connect,Log logger,int identifyTimeout,int headerTimeout,int blockTimeout,
                                             int settingsTimeout,int sessionTimeout,Boolean expectedC8)throws IOException{
  Socket socket=connect.open();
  try{
   long deadline=deadlineAfter(sessionTimeout);
   log(logger,"Подготовка сеанса записи: идентификация 0x30");
   byte[] model=identify(socket,logger,deadline,identifyTimeout,!Boolean.FALSE.equals(expectedC8));
   connect.verifyIdentity(model);
   boolean c8=c8Model(model);
   if(expectedC8!=null&&c8!=expectedC8)throw new IOException("Подключён другой процессор");
   log(logger,"Подготовка сеанса записи: чтение актуального снимка 0x41");
   byte[] before=settings(socket,model,logger,deadline,headerTimeout,blockTimeout,settingsTimeout);
   DataInputStream in=new DataInputStream(socket.getInputStream());OutputStream out=socket.getOutputStream();
   log(logger,"Подготовка сеанса записи: контрольный опрос 0x24");
   send(out,frame(0x24,METER_REQUEST));
   byte[] status=readFor(in,socket,108,5000,deadline,"контрольный статус 0x24 перед записью");check(status);
   log(logger,"Контрольный статус: 108 байт, CRC OK");
   return new WriteSession(socket,before,c8,firmwareVersion(model),le(model,4));
  }catch(IOException|RuntimeException error){try{socket.close();}catch(IOException ignored){}throw error;}
 }

 /** A single-owner channel session. Meter reads and writes share the same ordered stream. */
 static final class LiveChannels implements AutoCloseable {
  private final WriteSession link;
  private byte[] confirmed;
  private byte[] resumedIdentity;
  private boolean closed;

  LiveChannels(Connect connect,Log logger)throws IOException{
   this(connect,logger,false);
  }

  LiveChannels(Connect connect,Log logger,boolean allowC8)throws IOException{
   link=openChannelSession(connect,logger,2500,2500,2000,6000,6500,allowC8?null:Boolean.FALSE);
   confirmed=link.snapshot;
  }

  // Reopen a lost transport within the current UI session. Never replay a write.
  LiveChannels(Connect connect,Log logger,byte[] lastConfirmed,boolean c8,long serial,String firmware)throws IOException{
   Snapshot.requireWritableMap(lastConfirmed,c8);
   Connect checked=forDevice(connect,c8,serial,firmware);
   Socket socket=checked.open();
   try{
    byte[] model=identify(socket,logger,deadlineAfter(2500),2500,c8);
    checked.verifyIdentity(model);
    confirmed=lastConfirmed.clone();
    resumedIdentity=model.clone();
    link=new WriteSession(socket,confirmed,c8,firmware,serial);
   }catch(IOException|RuntimeException error){
    try{socket.close();}catch(IOException ignored){}
    throw error;
   }
  }

  // The socket may have closed during a meter read. No command was in flight.
  byte[] confirmedCopy(){return confirmed.clone();}
  String timing(){return link.timing.report();}
  boolean isC8(){return link.c8;}
  String firmware(){return link.firmware;}
  long serial(){return link.serial;}

  byte[] snapshot()throws IOException{
   requireOpen();
   return confirmed.clone();
  }

  boolean reopened(){return resumedIdentity!=null;}
  void splitChecked(){resumedIdentity=null;}

  // Background meter reconnects defer this read until the first manual write.
  byte[] checkReopened(boolean hasRemote,Log logger)throws IOException{
   requireOpen();
   if(resumedIdentity==null||!hasRemote)return null;
   try{
    byte[] actual=settings(link.socket,resumedIdentity,logger,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),
     SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS);
    Snapshot.requireWritableMap(actual,link.c8);
    resumedIdentity=null;
    if(Arrays.equals(actual,confirmed))return null;
    confirmed=actual.clone();
    return actual;
   }catch(IOException error){throw closeOnFailure(error);}
  }

  boolean payloadAttempted(){return link.payloadAttempted;}

  byte[] verifySnapshot(Log logger)throws IOException{
   requireOpen();
   try{
    byte[] observed=settings(link.socket,null,null,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),
     SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS);
    if(!Arrays.equals(confirmed,observed))throw new IOException("Обратное чтение не подтвердило запись");
    log(logger,"Обратное чтение: снимок совпал");
    return observed;
   }catch(IOException error){throw closeOnFailure(error);}
  }

  MeterReading poll()throws IOException{
   requireOpen();
   try{return link.poll();}catch(IOException error){throw closeOnFailure(error);}
  }

  String[] presets(Log logger)throws IOException{
   requireOpen();
   try{return link.c8?readBlockPresetNames(link.socket,logger):readPresetNames(link.socket,logger,PRESET_READY_TIMEOUT_MS,PRESET_DATA_TIMEOUT_MS);}
   catch(IOException error){throw closeOnFailure(error);}
  }

  byte[] apply(ChannelChanges changes)throws IOException{
   return apply(changes,()->false);
  }

  byte[] apply(ChannelChanges changes,WriteCancelled cancelled)throws IOException{
   requireOpen();
   link.timing.reset();
   link.payloadAttempted=false;
   if(changes.base!=confirmed)throw new IOException("Настройки изменились после подготовки команды");
   if(changes.packets.isEmpty())return snapshot();
   try{
    Snapshot.requireWritableMap(confirmed,link.c8);
    for(int i=0;i<changes.packets.size();i++){
     checkWriteCancelled(cancelled);
     link.write(changes,i,Long.MAX_VALUE);
    }
   }catch(IOException error){throw closeOnFailure(error);}
   confirmed=changes.expected.clone();
   return snapshot();
  }

  ChannelChanges edit()throws IOException{
   requireOpen();
   return new ChannelChanges(confirmed);
  }

  private void requireOpen()throws IOException{
   if(closed)throw new IOException("Сеанс закрыт, требуется обновить настройки");
  }

  private IOException closeOnFailure(IOException error){
   try{close();}catch(IOException closeError){error.addSuppressed(closeError);}
   return error;
  }

  @Override public void close()throws IOException{
   if(!closed){closed=true;link.close();}
  }
 }

 private static void checkWriteCancelled(WriteCancelled cancelled)throws IOException{
  if(cancelled.requested())throw new IOException("Оставшиеся команды отменены");
 }

 private static final class ChannelPacket {
  final byte[] header,payload,before;
  final int sequence;
  ChannelPacket(byte[] header,byte[] payload,int sequence,byte[] before){
   this.header=header;this.payload=payload;this.sequence=sequence;this.before=before;
  }
 }

 static class C8WriteFailure extends IOException {
  final long serial;
  final String firmware;
  final byte[] expected;
  final ChannelChanges changes;
  final int index;
  C8WriteFailure(String stage,long serial,String firmware,ChannelChanges changes,int index,IOException cause){
   super(stage+": "+cause.getMessage(),cause);
   this.serial=serial;this.firmware=firmware;this.changes=changes;this.index=index;
   expected=changes.stateBefore(index);
  }
 }

 /** A write handshake failed before any effect-bearing payload was sent. */
 static final class WriteNotSent extends C8WriteFailure {
  WriteNotSent(long serial,String firmware,ChannelChanges changes,int index,IOException cause){
   super("Параметры команды не отправлены",serial,firmware,changes,index,cause);
  }
 }

 enum Recovery { COMPLETE, RETRYABLE, CONFLICT }

 /** Validates and prepares all edits before the first packet is sent. */
 static abstract class EditSet {
  abstract void mute(int channel,boolean muted)throws IOException;
  abstract void polarity(int channel,boolean inverted)throws IOException;
  abstract void gain(int channel,double db)throws IOException;
  abstract void delay(int channel,int samples)throws IOException;
  abstract void equalizer(int channel,PeqEdit edit)throws IOException;
  abstract void mixer(int channel,long[] levels)throws IOException;
  abstract void filter(int channel,boolean highPass,boolean enabled,double hz,int family,int order)throws IOException;
  abstract void compressor(int channel,CompressorSettings settings);
  abstract void compressorTime(int channel,double[] timing)throws IOException;
  abstract void rename(int channel,String name)throws IOException;
  abstract void digitalInput(boolean coaxial)throws IOException;
 }

 static final class ChannelChanges extends EditSet {
  private final byte[] base,expected;
  private final List<ChannelPacket> packets=new ArrayList<>();
  private int nextSequence=0x0a;

  ChannelChanges(byte[] base){this.base=base;expected=base.clone();}

  private byte[] stateBefore(int index){return index==packets.size()?expected:packets.get(index).before;}

  private ChannelChanges from(int index){
   ChannelChanges rest=new ChannelChanges(stateBefore(index));
   System.arraycopy(expected,0,rest.expected,0,expected.length);
   rest.packets.addAll(packets.subList(index,packets.size()));
   return rest;
  }

  void reuse(ChannelChanges remaining)throws IOException{
   if(!packets.isEmpty()||!Arrays.equals(base,remaining.base))throw new IOException("Настройки изменились перед повтором");
   System.arraycopy(remaining.expected,0,expected,0,expected.length);
   packets.addAll(remaining.packets);
  }

  boolean isBatch(){return packets.size()>1;}
  boolean rewritesBlock(){
   for(ChannelPacket packet:packets)if(packet.header!=null)return true;
   return false;
  }

  Recovery recover(byte[] actual){
   if(Arrays.equals(expected,actual))return Recovery.COMPLETE;
   if(actual.length!=base.length)return Recovery.CONFLICT;
   for(int i=0;i<actual.length;i++)
    if(actual[i]!=base[i]&&actual[i]!=expected[i])return Recovery.CONFLICT;
   return Recovery.RETRYABLE;
  }

  void mute(int channel,boolean muted)throws IOException{
   checkChannel(channel);
   Snapshot.Channel selected=Snapshot.channels(expected)[channel];
   if(selected.isMuted()==muted)return;
   int sequence=sequence();
   byte[] packet=selected.inverted?polarityPacket(expected,channel,muted,true,sequence):mutePacket(expected,channel,muted?0:1,sequence);
   scalar(packet);
   expected[Snapshot.muteOffset(channel)]=(byte)(muted?0:selected.inverted?255:1);
  }

  void polarity(int channel,boolean inverted)throws IOException{
   checkChannel(channel);
   Snapshot.Channel selected=Snapshot.channels(expected)[channel];
   if(selected.inverted==inverted)return;
   byte[] packet=polarityPacket(expected,channel,selected.isMuted(),inverted,sequence());
   scalar(packet);
   int offset=Snapshot.muteOffset(channel);
   expected[offset]=packet[14];
   expected[offset+4]=packet[18];
  }

  void gain(int channel,double db)throws IOException{
   checkChannel(channel);
   checkLayout();
   long raw=channelGainRaw(db);
   if(Snapshot.value(expected,Snapshot.gainOffset(channel)+4)==raw)return;
   int sequence=sequence();
   byte[] packet=scalarPacket(channel,Snapshot.gainOffset(channel)+2,Snapshot.gainAddress(expected,channel),0x10,raw,sequence);
   scalar(packet);
   putScalar(Snapshot.gainOffset(channel)+4,packet);
  }

  void delay(int channel,int samples)throws IOException{
   if(channel<0||channel>=16||!Snapshot.validDelay(expected,channel,samples))throw new IllegalArgumentException("Задержка вне диапазона канала");
   Snapshot.Channel selected=Snapshot.channels(expected)[channel];
   if(!selected.hasDelay)throw new IOException("Запись задержки недоступна для этого канала");
   if(selected.delayRaw==samples)return;
   int address=selected.delayAddress;
   byte[] packet=scalarPacket(channel,Snapshot.gainOffset(channel)+12,address,4,samples,sequence());
   scalar(packet);
   putScalar(Snapshot.gainOffset(channel)+14,packet);
  }

  void equalizer(int channel,PeqEdit edit)throws IOException{
   byte[] packet=edit.packet(expected,channel);
   Snapshot.EqBand[] bands=Snapshot.channels(expected)[channel].eqBands;
   if(edit.band>bands.length||!Snapshot.supportsLivePeq(channel,bands[edit.band-1]))throw new IOException("Тип полосы не распознан");
   byte[] updated=expected.clone();
   PeqPreview.applyPacket(updated,packet);
   if(Snapshot.samePeqBand(expected,updated,channel,edit.band))return;
   block(PeqPreview.header(),packet);
   PeqPreview.applyPacket(expected,packet);
  }

  void mixer(int channel,long[] levels)throws IOException{
   long[] previous=Snapshot.mixerLevels(expected,channel);
   if(previous.length!=8||levels.length!=8)throw new IOException("Формат матрицы микширования не распознан");
   long minimum=Snapshot.encode(MIXER_MIN_DB);
   int offset=Snapshot.mixerOffset(expected,channel);
   for(int route=0;route<levels.length;route++){
    long value=levels[route];
    if(previous[route]==value)continue;
    if(value!=0&&(value<minimum||value>0x01000000L))throw new IllegalArgumentException("Уровень маршрута: −40…0 дБ");
   }
   for(int route=0;route<levels.length;route++){
    if(previous[route]==levels[route])continue;
    byte[] packet=mixerPacket(expected,channel,route,levels[route],sequence());
    scalar(packet);
    putScalar(offset+4*route,packet);
   }
  }

  void filter(int channel,boolean highPass,boolean enabled,double hz,int family,int order)throws IOException{
   if(!OutputControl.filterSupported(expected,channel,highPass))throw new IOException("Тип среза не распознан");
   byte[] packet=OutputControl.filter(expected,channel,highPass,enabled,hz,family,order);
   if(OutputControl.matchesFilter(expected,packet,channel,highPass))return;
   block(OutputControl.filterHeader(),packet);
   OutputControl.applyFilter(expected,packet);
  }

  void compressor(int channel,CompressorSettings settings){
   byte[] packet=compressorPacket(expected,channel,settings);
   int offset=compressorOffset(channel);
   if(Arrays.equals(Arrays.copyOfRange(expected,offset,offset+COMPRESSOR_SIZE),Arrays.copyOfRange(packet,7,7+COMPRESSOR_SIZE)))return;
   block(compressorHeader(),packet);
   System.arraycopy(packet,7,expected,offset,COMPRESSOR_SIZE);
  }

  void compressorTime(int channel,double[] timing)throws IOException{
   byte[][] commands=compressorTimingPackets(expected,channel,timing);
   int offset=compressorTimingOffset(channel);
   for(int i=0;i<commands.length;i++){
    byte[] packet=commands[i];
    if(packet==null)continue;
    packet[6]=(byte)sequence();
    scalar(commandFrame(0x29,Arrays.copyOfRange(packet,6,packet.length)));
    System.arraycopy(packet,14,expected,offset+(i==0?2:16),i==0?12:6);
   }
  }

  void rename(int channel,String name)throws IOException{
   byte[] packet=channelNamePacket(channel,name);
   checkLayout();
   int offset=Snapshot.nameOffset(channel);
   if(Snapshot.name(expected,offset,32).equals(Snapshot.name(packet,6,32)))return;
   block(commandFrame(0x47,new byte[]{0x22,0,0,0,0x22,0}),packet);
   System.arraycopy(packet,6,expected,offset,32);
  }

  void digitalInput(boolean coaxial)throws IOException{
   int current=Protocol.digitalInput(expected),desired=coaxial?1:0;
   if(current<0)throw new IOException("Формат источника IN5/6 не распознан");
   if(current==desired)return;
   packets.add(new ChannelPacket(null,digitalInputPacket(coaxial),-1,expected.clone()));
   expected[DIGITAL_INPUT_OFFSET]=(byte)desired;
  }

  private void checkLayout()throws IOException{Snapshot.channels(expected);}

  private void scalar(byte[] packet){packets.add(new ChannelPacket(null,packet,packet[6]&255,expected.clone()));}
  private void block(byte[] header,byte[] packet){packets.add(new ChannelPacket(header,packet,-1,expected.clone()));}
  private void putScalar(int offset,byte[] packet){System.arraycopy(packet,14,expected,offset,4);}

  private int sequence(){int value=nextSequence;nextSequence=(nextSequence+1)&255;return value;}

  private static void checkChannel(int channel){
   if(channel<0||channel>=18)throw new IllegalArgumentException("Некорректный канал");
  }
 }

 // Match the phone experiment: identify on one socket, read on a fresh socket.
 static final long IN1_GAIN_275=0x015f599aL, IN1_GAIN_300=0x01699c10L;

 static boolean matchesIn1Gain(long value,long target){
  return value==target||(target==IN1_GAIN_300&&value==0x01699c0fL);
 }
 static String gainLabel(long raw){
  return String.format(Locale.ROOT,"%.2f дБ (0x%08x)",20*Math.log10(raw/16777216.0),raw);
 }
 /** Writes only the two IN1 values verified on an A8, with independent readback. */
 public static byte[] setVerifiedIn1Gain(Connect connect,long target,Log logger)throws IOException{
  return setVerifiedIn1Gain(connect,null,target,logger);
 }

 static byte[] setVerifiedIn1Gain(Connect connect,byte[] displayed,long target,Log logger)throws IOException{
  if(target!=IN1_GAIN_275&&target!=IN1_GAIN_300)throw new IllegalArgumentException("Unverified IN1 gain");
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;long previous=Snapshot.channels(before)[0].gainRaw;
   if(displayed!=null){
    requireSameSlot(displayed,before);
    if(previous!=Snapshot.channels(displayed)[0].gainRaw)throw new IOException("Усиление входа 1 изменилось. Считай настройки снова.");
   }
   log(logger,"Gain IN1 до: "+gainLabel(previous)+"; цель: "+gainLabel(target));
   if(matchesIn1Gain(previous,target)){log(logger,"ИТОГ: уже установлено, запись не требовалась");return before;}
   if(previous!=IN1_GAIN_275&&!matchesIn1Gain(previous,IN1_GAIN_300))throw new IOException("Текущий Gain IN1 вне проверенной пары +2,75 / +3,00 дБ. Запись не выполнялась.");
   int sequence=0x0a;byte[] packet=WritePreview.raw(WritePreview.Parameter.IN1_GAIN,sequence,target);send(session.output,packet);
   try{byte[] reply=readFor(session.input,session.socket,2,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись Gain IN1");log(logger,"Ответ на команду: "+hex(reply)+(WritePreview.ackMatches(reply,sequence)?" (ACK)":" (неожиданный ответ)"));}
   catch(IOException error){log(logger,"Ответ на запись Gain IN1 недоступен: "+error.getMessage());}
  }
  byte[] after;
  try{
   after=download(connect,logger);long observed=Snapshot.channels(after)[0].gainRaw;log(logger,"Gain IN1 после: "+gainLabel(observed));
   if(before[0]!=after[0]||before[1]!=after[1])throw new IOException("Активный пресет изменился");
   if(!matchesIn1Gain(observed,target))throw new IOException(observed==Snapshot.channels(before)[0].gainRaw?"Значение не изменилось":"Получено другое значение Gain IN1");
   int other=0;for(int i=0;i<before.length;i++)if((i<130||i>=134)&&before[i]!=after[i])other++;
   log(logger,"ИТОГ: изменение Gain IN1 подтверждено повторным чтением; отличий вне поля Gain: "+other);
  }catch(IOException error){throw new IOException("Запись Gain IN1 не подтверждена. Считай настройки повторно. "+error.getMessage(),error);}
  return after;
 }
static byte[] setVerifiedPeq(Connect connect,byte[] displayed,int channel,int number,double hz,double q,double db,Log logger)throws IOException{
  return setVerifiedPeq(connect,displayed,channel,number,hz,q,db,false,logger);
 }

 static byte[] setVerifiedPeq(Connect connect,byte[] displayed,int channel,int number,double hz,double q,double db,boolean bypass,Log logger)throws IOException{
  return setVerifiedPeqBands(connect,displayed,channel,Collections.singletonList(new PeqEdit(number,hz,q,db,PeqPreview.Type.PEQ,bypass)),logger);
 }

 static final class PeqEdit {
  final int band;
  final double hz,q,db;
  final PeqPreview.Type type;
  final boolean bypass;
  PeqEdit(int band,double hz,double q,double db,PeqPreview.Type type,boolean bypass){
   this.band=band;this.hz=hz;this.q=q;this.db=db;this.type=type;this.bypass=bypass;
  }
  byte[] packet(int channel){return packet(null,channel);}
  byte[] packet(byte[] snapshot,int channel){return PeqPreview.bandPayload(snapshot,channel,band,hz,q,db,type,bypass);}
 }

 static byte[] setVerifiedPeqBands(Connect connect,byte[] displayed,int channel,List<PeqEdit> edits,Log logger)throws IOException{
  if(channel<0||channel>=16)throw new IllegalArgumentException("Для этого канала запись EQ недоступна");
  if(edits.isEmpty())return displayed;
  byte[][] packets=new byte[channel<8?10:15][];
  for(PeqEdit edit:edits){
   byte[] packet=edit.packet(displayed,channel);
   if(packets[edit.band-1]!=null)throw new IllegalArgumentException("Полоса EQ повторяется");
   packets[edit.band-1]=packet;
  }
  byte[] expected;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   byte[] before=session.snapshot;
   requireSameSlot(displayed,before);
   Snapshot.EqBand[] bands=Snapshot.channels(before)[channel].eqBands;
   expected=before.clone();
   for(int i=0;i<packets.length;i++){
    if(packets[i]==null)continue;
    int position=Snapshot.peqOffset(channel,i+1);
    if(Snapshot.id(before,position)!=Snapshot.id(packets[i],32))throw new IOException("Адрес полосы EQ изменился");
    if(i>=bands.length||!Snapshot.supportsLivePeq(channel,bands[i]))throw new IOException("Тип полосы "+(i+1)+" не распознан");
    if(!Snapshot.samePeqBand(before,displayed,channel,i+1))throw new IOException("Полоса "+(i+1)+" изменилась. Обнови настройки.");
    PeqPreview.applyPacket(expected,packets[i]);
    if(Snapshot.samePeqBand(before,expected,channel,i+1))packets[i]=null;
   }
   if(Arrays.equals(expected,before))return before;
   for(byte[] packet:packets){
    if(packet==null)continue;
    send(session.output,PeqPreview.header());
    byte[] ready=readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"готовность к записи EQ");
    if(ready[0]!=1)throw new IOException("Контур не готов к записи EQ: "+hex(ready));
    send(session.output,packet);
    try{log(logger,"EQ: ответ "+hex(readFor(session.input,session.socket,1,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись EQ")));}
    catch(IOException error){log(logger,"EQ: ответ недоступен, проверяем чтением");}
   }
  }
  byte[] after=download(connect,logger);
  if(!Arrays.equals(expected,after))throw new IOException("Повторное чтение не подтвердило настройки EQ");
  log(logger,"EQ: изменения подтверждены повторным чтением");
  return after;
 }

 // The protected active snapshot is never decoded or used as a write baseline.
 static String[] protectedMenu(Connect link,byte[] id,Log log)throws IOException{
  return protectedAccess(link,id,0,null,log,()->false);
 }
 static String[] protectedAccess(Connect link,byte[] id,int slot,String expected,Log log,WriteCancelled cancelled)throws IOException{
  if(slot<0||slot>10||id==null||id.length!=128)throw new IOException("Нет данных процессора");
  String model=identificationModel(id);
  if(model.equals("Kontur Audio PA6")||model.equals("Kontur Audio PA8"))
   return PaProtocol.protectedAccess(link,id,slot,expected,cancelled);
  boolean c8=c8Model(id);
  if(!c8&&!model.equals("KonturAudio A8"))throw new IOException("Неизвестный процессор");
  try(Socket socket=link.open()){
   byte[] actual=identify(socket,log,deadlineAfter(IDENTIFY_TIMEOUT_MS),IDENTIFY_TIMEOUT_MS,true);
   link.verifyIdentity(actual);
   SessionIdentity guard=new SessionIdentity();guard.accept(id);guard.accept(actual);
   if(slot==0)return c8?readBlockPresetNames(socket,log):readPresetNames(socket,log,PRESET_READY_TIMEOUT_MS,PRESET_DATA_TIMEOUT_MS);
   byte[] candidate=transferSettings(socket,null,log,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
    deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),0x41,new byte[]{(byte)slot,0});
   if(activeSlot(candidate)<1||activeSlot(candidate)>10)throw new IOException("Неизвестный активный пресет");
   if(!Snapshot.name(candidate,2,32).equals(expected))throw new IOException("Название пресета изменилось. Обновите список.");
   Snapshot.requireWritableMap(candidate,c8);
   Snapshot.requireSafePreset(candidate);
   checkWriteCancelled(cancelled);
   byte[] result=transferSettings(socket,null,log,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
    deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),0x45,new byte[]{(byte)slot});
   if(activeSlot(result)!=slot||!Arrays.equals(Arrays.copyOfRange(candidate,2,SIZE),Arrays.copyOfRange(result,2,SIZE)))
    throw new IOException("Смена пресета не подтверждена");
   return null;
  }
 }

 static byte[] switchPreset(Connect connect,byte[] displayed,int slot,Log logger)throws IOException{
  return switchPreset(connect,displayed,slot,false,logger);
 }

 static byte[] switchPreset(Connect connect,byte[] displayed,int slot,boolean expectC8,Log logger)throws IOException{
  return switchPreset(connect,displayed,slot,expectC8,logger,()->false);
 }

 static byte[] switchPreset(Connect connect,byte[] displayed,int slot,boolean expectC8,Log logger,WriteCancelled cancelled)throws IOException{
  if(slot<1||slot>10)throw new IllegalArgumentException("Слот должен быть от 1 до 10");
  try(WriteSession session=openChannelSession(connect,logger,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,
   SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,expectC8)){
   Snapshot.requireWritableMap(session.snapshot,expectC8);
   requireSameSlot(displayed,session.snapshot);
   if(activeSlot(session.snapshot)==slot)return session.snapshot;
   if(!Arrays.equals(displayed,session.snapshot))throw new IOException("Активные настройки изменились перед переключением");
   byte[] candidate=transferSettings(session.socket,null,logger,SETTINGS_HEADER_TIMEOUT_MS,
    SETTINGS_BLOCK_TIMEOUT_MS,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),0x41,new byte[]{(byte)slot,0});
   requireSameSlot(session.snapshot,candidate);
   Snapshot.requireCompatiblePreset(session.snapshot,candidate);
   Snapshot.requireSafePreset(candidate);
   checkWriteCancelled(cancelled);
   byte[] snapshot=transferSettings(session.socket,null,logger,SETTINGS_HEADER_TIMEOUT_MS,
    SETTINGS_BLOCK_TIMEOUT_MS,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),0x45,new byte[]{(byte)slot});
   Snapshot.channels(snapshot);
   if(expectC8)Snapshot.requireCompatiblePreset(session.snapshot,snapshot);
   if(activeSlot(snapshot)!=slot)throw new IOException("Контур вернул другой активный слот");
   if(!Arrays.equals(Arrays.copyOfRange(candidate,2,SIZE),Arrays.copyOfRange(snapshot,2,SIZE)))
    throw new IOException("После переключения настройки отличаются от проверенного пресета");
   return snapshot;
  }
 }

 // Read a stored slot directly. Do not select the slot, fetch live settings or poll meters.
 static byte[] exportSlot(Connect connect,byte[] displayed,boolean c8,int slot,String name,Log logger)throws IOException{
  if(slot<1||slot>PresetArchive.SLOT_COUNT)throw new IOException("Нет такого слота");
  try(Socket socket=connect.open()){
   long deadline=deadlineAfter(DOWNLOAD_TOTAL_TIMEOUT_MS);
   byte[] model=identify(socket,logger,deadline,IDENTIFY_TIMEOUT_MS,c8);
   connect.verifyIdentity(model);
   if(c8Model(model)!=c8)throw new IOException("Изменился процессор");
   byte[] result=transferSettings(socket,model,logger,SETTINGS_HEADER_TIMEOUT_MS,
    SETTINGS_BLOCK_TIMEOUT_MS,earlier(deadline,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS)),0x41,new byte[]{(byte)slot,0});
   requireSameSlot(displayed,result);
   if(name==null||!Snapshot.name(result,2,32).equals(name.trim()))
    throw new IOException("Имя пресета изменилось. Обнови список.");
   return Arrays.copyOfRange(result,2,result.length);
  }
 }

 static byte[] exportPresets(Connect connect, byte[] displayed, Log logger)throws IOException{
  String[] names=presets(connect,logger);
  byte[][] results=new byte[PresetArchive.SLOT_COUNT][];
  long deadline=deadlineAfter(150000);
  try(WriteSession session=openChannelSession(connect,logger,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,
   SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,false)){
   requireSameSlot(displayed,session.snapshot);
   for(int i=0;i<results.length;i++){
    int slot=i+1;
    log(logger,"Экспорт пресета "+slot+" из "+results.length);
    byte[] result=transferSettings(session.socket,null,logger,SETTINGS_HEADER_TIMEOUT_MS,
     SETTINGS_BLOCK_TIMEOUT_MS,earlier(deadline,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS)),0x41,new byte[]{(byte)slot,0});
    requireSameSlot(session.snapshot,result);
    if(!Snapshot.name(result,2,32).equals(names[i].trim()))
     throw new IOException("Имя пресета "+slot+" в снимке отличается от списка");
    results[i]=result;
   }
  }
  if(!Arrays.equals(names,presets(connect,logger)))throw new IOException("Список пресетов изменился во время экспорта");
  return PresetArchive.encode(results);
 }

 static byte[] storedPresetHeader(int slot){
  if(slot<2||slot>PresetArchive.SLOT_COUNT)throw new IllegalArgumentException("Для записи доступны слоты 2–10");
  int storedSize=SIZE+2;
  return commandFrame(0x40,new byte[]{(byte)storedSize,(byte)(storedSize>>>8),0,0,(byte)slot,0});
 }

 static final class SlotNotSent extends IOException {
  SlotNotSent(IOException cause){super("Запись в слот не отправлена. "+cause.getMessage(),cause);}
 }

 // Explicitly save the displayed settings or only rename a non-active slot.
 // Never select the destination or retry an upload after a missing reply.
 static String[] storeSlot(Connect connect,byte[] displayed,String[] names,int slot,String title,boolean renameOnly,
                           File backupDir,boolean skipBackup,Log logger,WriteCancelled cancelled)throws IOException{
  return writeStoredSlot(connect,displayed,names,slot,title,renameOnly,null,backupDir,skipBackup,logger,cancelled);
 }

 // Raw ASW starts with the preset title. Its source slot is never the destination or the active slot.
 private static byte[] importSnapshot(byte[] displayed,byte[] asw)throws IOException{
  if(displayed==null||displayed.length!=SIZE||asw==null||asw.length!=SIZE-2)
   throw new IOException("Неверный размер ASW для A8/C8");
  byte[] imported=displayed.clone();
  System.arraycopy(asw,0,imported,2,asw.length);
  Snapshot.requireCompatiblePreset(displayed,imported);
  Snapshot.requireSafePreset(imported);
  return imported;
 }

 static String validateImport(byte[] displayed,boolean c8,byte[] asw)throws IOException{
  Snapshot.requireWritableMap(displayed,c8);
  byte[] imported=importSnapshot(displayed,asw);
  Snapshot.requireWritableMap(imported,c8);
  String title=Snapshot.name(imported,2,32);
  try{encodeName(title);}catch(IllegalArgumentException invalid){throw new IOException(invalid.getMessage(),invalid);}
  return title;
 }

 static String[] importSlot(Connect connect,byte[] displayed,String[] names,int slot,byte[] asw,
                            File backupDir,boolean skipBackup,Log logger,WriteCancelled cancelled)throws IOException{
  if(asw==null)throw new SlotNotSent(new IOException("Не выбран файл ASW"));
  return writeStoredSlot(connect,displayed,names,slot,null,false,asw,backupDir,skipBackup,logger,cancelled);
 }

 private static String[] writeStoredSlot(Connect connect,byte[] displayed,String[] names,int slot,String title,
                                        boolean renameOnly,byte[] asw,File backupDir,boolean skipBackup,
                                        Log logger,WriteCancelled cancelled)throws IOException{
  WriteSession first=null;
  try{
   if(displayed==null||displayed.length!=SIZE||names==null||names.length!=PresetArchive.SLOT_COUNT||
      slot<2||slot>names.length||activeSlot(displayed)<1||activeSlot(displayed)>names.length||activeSlot(displayed)==slot)
    throw new IOException("Выберите неактивный слот 2–10");
   byte[] imported=asw==null?null:importSnapshot(displayed,asw);
   if(imported!=null)title=Snapshot.name(imported,2,32);
   if(title==null)throw new IOException("Введите имя пресета");
   byte[] name;
   try{name=presetNamePacket(title);}catch(IllegalArgumentException invalid){throw new IOException(invalid.getMessage(),invalid);}
   String[] expected=names.clone();
   expected[slot-1]=Snapshot.name(name,4,32);
   Connect guarded=new SessionIdentity().bind(connect);
   checkWriteCancelled(cancelled);
   byte[] wanted;
   try(WriteSession session=openSlotSession(guarded,displayed,logger)){
    first=session;
    if(!Arrays.equals(names,slotNames(session,logger)))throw new IOException("Список пресетов изменился. Обновите настройки.");
    byte[] original=readStoredSlot(session,slot,logger);
    if(!Snapshot.name(original,2,32).equals(names[slot-1]))throw new IOException("Имя ячейки не совпадает со списком");
    // Preserve the wire representation, including factory compressor Knee = 100.
    if(imported!=null){
     Snapshot.requireWritableMap(imported,session.c8);
     Snapshot.requireCompatiblePreset(original,imported);
     wanted=imported;
    }else{
     wanted=(renameOnly?original:displayed).clone();
     System.arraycopy(name,4,wanted,2,32);
    }
    if(Arrays.equals(original,wanted))return expected;
    if(imported==null&&!renameOnly)Snapshot.requireSafePreset(wanted);
    if(!skipBackup){
     if(backupDir==null)throw new BackupFailure(new IOException("Папка копий недоступна"));
     backupPreset(original,"slot-"+slot+"-"+(session.c8?"C8":"A8")+"-"+session.serial,backupDir,logger);
    }
    checkWriteCancelled(cancelled);
    if(renameOnly){
     send(session.output,presetNameHeader(slot));
     if(readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"готовность к записи имени")[0]!=1)
      throw new IOException("Контур не готов принять имя");
     checkWriteCancelled(cancelled);
     session.payloadAttempted=true;
     send(session.output,name);
     if(readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"подтверждение имени")[0]!=1)
      throw new IOException("Имя не подтверждено");
    }else uploadPreset(session,storedPresetHeader(slot),wanted,deadlineAfter(DOWNLOAD_TOTAL_TIMEOUT_MS),logger,cancelled,false);
   }
   checkWriteCancelled(cancelled);
   try(WriteSession check=openSlotSession(guarded,displayed,logger)){
    if(!Arrays.equals(readStoredSlot(check,slot,logger),wanted)||!Arrays.equals(slotNames(check,logger),expected))
     throw new IOException("Результат сохранения не совпадает с выбранным пресетом. Обновите настройки.");
    return expected;
   }
  }catch(BackupFailure local){throw local;}
  catch(IOException failure){
   if(first==null||!first.payloadAttempted)throw new SlotNotSent(failure);
   throw new IOException("Слот "+slot+" мог измениться. Запись не подтверждена, команда не повторялась. "+failure.getMessage(),failure);
  }
 }

 private static WriteSession openSlotSession(Connect connect,byte[] displayed,Log logger)throws IOException{
  WriteSession session=openChannelSession(connect,logger,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,
   SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,null);
  try{
   Snapshot.requireWritableMap(session.snapshot,session.c8);
   if(!Arrays.equals(displayed,session.snapshot))throw new IOException("Активные настройки изменились. Обновите настройки.");
   return session;
  }catch(IOException|RuntimeException error){
   try{session.close();}catch(IOException closeError){error.addSuppressed(closeError);}
   throw error;
  }
 }

 private static String[] slotNames(WriteSession session,Log logger)throws IOException{
  return session.c8?readBlockPresetNames(session.socket,logger):
         readPresetNames(session.socket,logger,PRESET_READY_TIMEOUT_MS,PRESET_DATA_TIMEOUT_MS);
 }

 private static byte[] readStoredSlot(WriteSession session,int slot,Log logger)throws IOException{
  byte[] stored=transferSettings(session.socket,null,logger,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
   deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS),0x41,new byte[]{(byte)slot,0});
  requireSameSlot(session.snapshot,stored);
  Snapshot.requireCompatiblePreset(session.snapshot,stored);
  return stored;
 }

 static byte[] restorePreset(Connect connect,byte[] displayed,int slot,String previousName,byte[] imported,File backupDir,Log logger)throws IOException{
  return restorePreset(connect,displayed,slot,previousName,imported,backupDir,logger,()->false);
 }

 static byte[] restorePreset(Connect connect,byte[] displayed,int slot,String previousName,byte[] imported,File backupDir,
   Log logger,WriteCancelled cancelled)throws IOException{
  byte[] header=storedPresetHeader(slot);
  Snapshot.requireCompatiblePreset(displayed,imported);
  Snapshot.requireSafePreset(imported);
  if(activeSlot(displayed)==slot)throw new IOException("Сначала выбери другой активный пресет");
  byte[] before, activeBefore;
  long deadline=deadlineAfter(150000);
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   requireSameSlot(displayed,session.snapshot);
   activeBefore=session.snapshot;
   before=transferSettings(session.socket,null,logger,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
    earlier(deadline,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS)),0x41,new byte[]{(byte)slot,0});
   requireSameSlot(session.snapshot,before);
   Snapshot.requireCompatiblePreset(session.snapshot,imported);
   Snapshot.requireCompatiblePreset(before,imported);
   if(!Snapshot.name(before,2,32).equals(previousName.trim()))
    throw new IOException("Содержимое или имя целевого слота изменилось. Считай настройки снова.");
   if(Arrays.equals(Arrays.copyOfRange(before,2,SIZE),Arrays.copyOfRange(imported,2,SIZE)))return before;
   backupPreset(before,"slot-"+slot,backupDir,logger);
   checkWriteCancelled(cancelled);
   uploadPreset(session,header,imported,deadline,logger,cancelled);
  }
  try(WriteSession session=openWriteSession(connect,logger,activeBefore)){
   requireSameSlot(displayed,session.snapshot);
   byte[] after=transferSettings(session.socket,null,logger,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
    earlier(deadline,deadlineAfter(SETTINGS_TOTAL_TIMEOUT_MS)),0x41,new byte[]{(byte)slot,0});
   requireSameSlot(before,after);
   if(!Arrays.equals(Arrays.copyOfRange(after,2,SIZE),Arrays.copyOfRange(imported,2,SIZE)))
    throw new IOException("Содержимое сохранённого слота не совпало с файлом");
   return after;
  }
 }

 static byte[] activePresetHeader(){
  int size=SIZE+2;
  return commandFrame(0x48,new byte[]{(byte)size,(byte)(size>>>8),0,0});
 }

 static byte[] restoreActivePreset(Connect connect,byte[] displayed,byte[] imported,File backupDir,Log logger)throws IOException{
  return restoreActivePreset(connect,displayed,imported,backupDir,logger,()->false);
 }

 static byte[] restoreActivePreset(Connect connect,byte[] displayed,byte[] imported,File backupDir,
   Log logger,WriteCancelled cancelled)throws IOException{
  Snapshot.requireCompatiblePreset(displayed,imported);
  Snapshot.requireSafePreset(imported);
  long deadline=deadlineAfter(150000);
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   if(!Arrays.equals(displayed,session.snapshot))
    throw new IOException("Активные настройки изменились. Считай их повторно перед восстановлением.");
   if(Arrays.equals(Arrays.copyOfRange(displayed,2,SIZE),Arrays.copyOfRange(imported,2,SIZE)))return session.snapshot;
   backupPreset(session.snapshot,"active",backupDir,logger);
   checkWriteCancelled(cancelled);
   uploadPreset(session,activePresetHeader(),imported,deadline,logger,cancelled);
  }
  byte[] after=download(connect,logger);
  requireSameSlot(displayed,after);
  if(!Arrays.equals(Arrays.copyOfRange(after,2,SIZE),Arrays.copyOfRange(imported,2,SIZE)))
   throw new IOException("Активные настройки не совпали с файлом после записи");
  return after;
 }

 static final class BackupFailure extends IOException {
  BackupFailure(Exception cause){super("Не удалось сохранить копию ASW. Команда не отправлена. Проверьте память телефона.",cause);}
 }

 static void backupPreset(byte[] snapshot,String label,File directory,Log logger)throws IOException{
  try{writePresetCopy(snapshot,label,directory,logger);}
  catch(IOException|SecurityException error){throw new BackupFailure(error);}
 }
 private static void writePresetCopy(byte[] snapshot,String label,File directory,Log logger)throws IOException{
  File backup=File.createTempFile("Kontur-"+label+"-", ".asw",directory);
  try(FileOutputStream file=new FileOutputStream(backup)){
   file.write(snapshot,2,SIZE-2);
   file.getFD().sync();
  }catch(IOException error){
   if(!backup.delete())log(logger,"Неполная резервная копия: "+backup.getName());
   throw error;
  }
  log(logger,"Резервная копия: "+backup.getName());
 }

 private static void uploadPreset(WriteSession session,byte[] header,byte[] imported,long deadline,Log logger,WriteCancelled cancelled)throws IOException{
  uploadPreset(session,header,imported,deadline,logger,cancelled,true);
 }

 private static void uploadPreset(WriteSession session,byte[] header,byte[] imported,long deadline,Log logger,
                                  WriteCancelled cancelled,boolean retryReady)throws IOException{
  checkWriteCancelled(cancelled);
  send(session.output,header);
  byte[] ready=readFor(session.input,session.socket,1,5000,deadline,"готовность к записи слота");
  if(retryReady&&ready[0]==2){
   checkWriteCancelled(cancelled);
   send(session.output,header);
   ready=readFor(session.input,session.socket,1,5000,deadline,"повтор готовности к записи слота");
  }
  if(ready[0]!=1)throw new IOException("Контур не готов принять сохранённый пресет");
  byte[] payload=new byte[SIZE+2];
  payload[0]=(byte)payload.length;payload[1]=(byte)(payload.length>>>8);
  System.arraycopy(imported,2,payload,4,SIZE-2);
  for(int offset=0,block=0;offset<payload.length;offset+=BLOCK,block++){
   checkWriteCancelled(cancelled);
   int size=Math.min(BLOCK,payload.length-offset);
   byte[] packet=new byte[size+6];
   packet[4]=(byte)block;
   System.arraycopy(payload,offset,packet,6,size);
   long checksum=crc(packet,4);
   for(int i=0;i<4;i++)packet[i]=(byte)(checksum>>>(i*8));
   session.payloadAttempted=true;
   send(session.output,packet);
   if(readFor(session.input,session.socket,1,5000,deadline,"ACK блока "+block)[0]!=1)
    throw new IOException("Контур не подтвердил блок "+block);
  }
  log(logger,"Контур подтвердил приём 30 блоков");
 }

 static byte[] presetNameHeader(int slot){
  if(slot<1||slot>PresetArchive.SLOT_COUNT)throw new IllegalArgumentException("Некорректный слот пресета");
  return commandFrame(0x44,new byte[]{0x20,0,0,0,(byte)slot,0});
 }

 static byte[] presetNamePacket(String name){
  byte[] packet=new byte[36];
  byte[] encoded=encodeName(name);
  System.arraycopy(encoded,0,packet,4,encoded.length);
  stampPayload(packet);
  return packet;
 }

 static String[] renamePreset(Connect connect,byte[] displayed,String[] displayedNames,int slot,String name,Log logger)throws IOException{
  return renamePreset(connect,displayed,displayedNames,slot,name,logger,()->false);
 }

 static String[] renamePreset(Connect connect,byte[] displayed,String[] displayedNames,int slot,String name,
   Log logger,WriteCancelled cancelled)throws IOException{
  byte[] header=presetNameHeader(slot), packet=presetNamePacket(name);
  String[] names=presets(connect,logger);
  if(!Arrays.equals(names,displayedNames))throw new IOException("Список пресетов изменился. Считай настройки снова.");
  String expected=Snapshot.name(packet,4,32);
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   requireSameSlot(displayed,session.snapshot);
   if(names[slot-1].equals(expected))return names;
   checkWriteCancelled(cancelled);
   send(session.output,header);
   if(readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"готовность к записи имени пресета")[0]!=1)
    throw new IOException("Контур не готов принять имя пресета");
   checkWriteCancelled(cancelled);
   send(session.output,packet);
   try{log(logger,"Имя пресета: ответ "+hex(readFor(session.input,session.socket,1,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись имени пресета")));}
   catch(IOException error){log(logger,"Имя пресета: проверим результат повторным чтением");}
  }
  String[] after=presets(connect,logger);
  names[slot-1]=expected;
  if(!Arrays.equals(names,after))throw new IOException("Новое имя пресета не подтверждено или изменились другие слоты");
  return after;
 }

 static int activeSlot(byte[] snapshot){
  return Snapshot.u(snapshot,0)|(Snapshot.u(snapshot,1)<<8);
 }

 private static final int DIGITAL_INPUT_OFFSET=65;

 static int digitalInput(byte[] snapshot){
  if(snapshot.length!=SIZE)return -1;
  int source=Snapshot.u(snapshot,DIGITAL_INPUT_OFFSET);
  return source<=1?source:-1;
 }

 static byte[] digitalInputPacket(boolean coaxial){
  return commandFrame(0x70,new byte[]{0x0d,0x3f,0,(byte)(coaxial?1:0),0,0,1,(byte)255,(byte)255,(byte)255});
 }

 static byte[] setVerifiedDigitalInput(Connect connect,byte[] displayed,boolean coaxial,Log logger)throws IOException{
  int previous=digitalInput(displayed),target=coaxial?1:0;
  if(previous<0)throw new IOException("Формат источника IN5/6 не распознан");
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;
   requireSameSlot(displayed,before);
   if(digitalInput(before)!=previous)throw new IOException("Источник IN5/6 изменился. Считай настройки снова.");
   if(previous==target)return before;
   send(session.output,digitalInputPacket(coaxial));
   try{log(logger,"Источник IN5/6: ответ "+hex(readFor(session.input,session.socket,1,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на выбор источника")));}
   catch(IOException error){log(logger,"Источник IN5/6: проверим результат повторным чтением");}
  }
  byte[] after=download(connect,logger);
  requireSameSlot(before,after);
  if(digitalInput(after)!=target)throw new IOException("Источник IN5/6 не подтверждён повторным чтением");
  requireOnlyRange(before,after,DIGITAL_INPUT_OFFSET,1,"Источник IN5/6");
  return after;
 }

 static byte[] mixerPacket(int input,boolean enabled,int sequence){
  return mixerPacket(8,input,enabled?0x01000000L:0L,sequence);
 }

 static byte[] mixerPacket(int output,int input,long raw,int sequence){
  if(output<8||output>=18||input<0||input>=8)throw new IllegalArgumentException("Некорректный маршрут");
  return mixerPacket(null,output,input,raw,sequence);
 }
 private static byte[] mixerPacket(byte[] snapshot,int output,int input,long raw,int sequence){
  int object=Snapshot.mixerRecord(output)+4;
  int address=snapshot==null?Snapshot.mixerAddress(output):Snapshot.id(snapshot,object);
  return scalarPacket(output,object+4*input,address+input,7,raw,sequence);
 }

 static int wireChannel(int channel,int inputs){
  if(channel<0||inputs<1||inputs>128||channel>=inputs+128)throw new IllegalArgumentException("Канал вне диапазона");
  return channel<inputs?channel:0x80+channel-inputs;
 }
 private static int wireChannel(int channel){return wireChannel(channel,8);}

 private static byte[] scalarPacket(int channel,int object,int address,int type,long raw,int sequence){
  if(sequence<0||sequence>255||raw<0||raw>0xffffffffL)throw new IllegalArgumentException("Некорректное значение");
  return commandFrame(0x29,new byte[]{(byte)sequence,0x0a,(byte)object,(byte)(object>>>8),4,0,
   (byte)(address>>>8),(byte)address,(byte)(raw>>>24),(byte)(raw>>>16),(byte)(raw>>>8),(byte)raw,(byte)type,(byte)wireChannel(channel)});
 }

 static byte[] setMixerRoute(Connect connect,byte[] displayed,int input,boolean enabled,Log logger)throws IOException{
  long[] desired=Snapshot.mixerLevels(displayed,8);
  if(desired.length!=8)throw new IOException("Формат матрицы микширования не распознан");
  desired[input]=enabled?0x01000000L:0L;
  return setMixerLevels(connect,displayed,8,desired,logger);
 }

 static final double MIXER_MIN_DB=-40;

 static byte[] setMixerLevels(Connect connect,byte[] displayed,int output,long[] desired,Log logger)throws IOException{
  long[] previous=Snapshot.mixerLevels(displayed,output);
  if(previous.length!=8||desired.length!=8)throw new IOException("Формат матрицы микширования не распознан");
  long minLevel=Snapshot.encode(MIXER_MIN_DB);
  for(int i=0;i<desired.length;i++)if(previous[i]!=desired[i]&&desired[i]!=0&&(desired[i]<minLevel||desired[i]>0x01000000L))
   throw new IllegalArgumentException("Уровень маршрута: −40…0 дБ");
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;
   requireSameSlot(displayed,before);
   if(!Arrays.equals(Snapshot.mixerLevels(before,output),previous))throw new IOException("Микшер изменился. Считай настройки снова.");
   if(Arrays.equals(previous,desired))return before;
   int sequence=0x0a;
   for(int input=0;input<desired.length;input++){
    if(previous[input]==desired[input])continue;
    send(session.output,mixerPacket(before,output,input,desired[input],sequence++));
    try{log(logger,"Микшер: ответ "+hex(readFor(session.input,session.socket,2,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ микшера")));}
    catch(IOException error){log(logger,"Микшер: проверим результат повторным чтением");}
   }
  }
  byte[] after=download(connect,logger);
  requireSameSlot(before,after);
  if(!Arrays.equals(Snapshot.mixerLevels(after,output),desired))throw new IOException("Маршруты не подтверждены повторным чтением");
  requireOnlyRange(before,after,Snapshot.mixerOffset(before,output),32,"Микшер");
  return after;
 }

 static byte[] channelNamePacket(int channel,String name){
  if(channel<0||channel>=18)throw new IllegalArgumentException("Некорректный канал");
  int object=Snapshot.nameOffset(channel)-2;
  byte[] encoded=encodeName(name);
  byte[] packet=new byte[38];
  packet[4]=(byte)object;packet[5]=(byte)(object>>>8);
  System.arraycopy(encoded,0,packet,6,encoded.length);
  stampPayload(packet);
  return packet;
 }

 private static byte[] encodeName(String name){
  String checked=name.trim();
  java.nio.charset.Charset charset=java.nio.charset.Charset.forName("windows-1251");
  if(checked.isEmpty()||!charset.newEncoder().canEncode(checked))throw new IllegalArgumentException("Введи имя в кодировке Windows-1251");
  for(int i=0;i<checked.length();i++)if(Character.isISOControl(checked.charAt(i)))throw new IllegalArgumentException("Имя содержит управляющий символ");
  byte[] encoded=checked.getBytes(charset);
  if(encoded.length>32)throw new IllegalArgumentException("Имя должно занимать до 32 байт");
  return encoded;
 }

 private static void stampPayload(byte[] packet){
  long checksum=crc(packet,4);
  for(int i=0;i<4;i++)packet[i]=(byte)(checksum>>>(i*8));
 }

 static byte[] renameChannel(Connect connect,byte[] displayed,int channel,String name,Log logger)throws IOException{
  byte[] packet=channelNamePacket(channel,name);
  int offset=Snapshot.channelNameOffset(displayed,channel);
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;
   requireSameSlot(displayed,before);
   Snapshot.channelNameOffset(before,channel);
   for(int i=offset;i<offset+32;i++)if(displayed[i]!=before[i])throw new IOException("Имя изменилось. Считай настройки снова.");
   if(Snapshot.name(before,offset,32).equals(Snapshot.name(packet,6,32)))return before;
   send(session.output,commandFrame(0x47,new byte[]{0x22,0,0,0,0x22,0}));
   if(readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"готовность к записи имени")[0]!=1)
    throw new IOException("Контур не готов принять имя");
   send(session.output,packet);
   try{log(logger,"Имя канала: ответ "+hex(readFor(session.input,session.socket,1,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись имени")));}
   catch(IOException error){log(logger,"Имя канала: проверим результат повторным чтением");}
  }
  byte[] after=download(connect,logger);
  requireSameSlot(before,after);
  Snapshot.channelNameOffset(after,channel);
  if(!Snapshot.name(after,offset,32).equals(Snapshot.name(packet,6,32)))throw new IOException("Имя не подтверждено повторным чтением");
  requireOnlyRange(before,after,offset,32,"Имя канала");
  return after;
 }

 static byte[] polarityPacket(int channel,boolean muted,boolean inverted,int sequence){
  return polarityPacket(null,channel,muted,inverted,sequence);
 }
 private static byte[] polarityPacket(byte[] snapshot,int channel,boolean muted,boolean inverted,int sequence){
  byte[] packet=mutePacket(snapshot,channel,0,sequence);
  packet[6]=(byte)sequence;
  packet[7]=0x0b;
  packet[10]=5;
  packet[14]=(byte)(muted?0:inverted?255:1);
  packet[18]=(byte)(inverted?1:0);
  packet[20]=packet[19];
  packet[19]=0x12;
  return commandFrame(0x29,Arrays.copyOfRange(packet,6,packet.length));
 }

 static byte[] mutePacket(int channel,int raw,int sequence){
  return mutePacket(null,channel,raw,sequence);
 }
 private static byte[] mutePacket(byte[] snapshot,int channel,int raw,int sequence){
  if(channel<0||channel>=18||raw<0||raw>1)throw new IllegalArgumentException("Некорректный Mute");
  return scalarPacket(channel,Snapshot.muteOffset(channel)-2,(snapshot==null?Snapshot.muteAddress(channel):Snapshot.muteAddress(snapshot,channel)),0x11,(long)raw<<24,sequence);
 }

 interface PrepareChanges {void prepare(ChannelChanges changes)throws IOException;}

 static byte[] applyC8Changes(Connect connect,byte[] displayed,PrepareChanges prepare,Log logger)throws IOException{
  return applyC8Changes(connect,displayed,prepare,null,logger,()->false);
 }

 static byte[] applyC8Changes(Connect connect,byte[] displayed,PrepareChanges prepare,File backupDir,Log logger,WriteCancelled cancelled)throws IOException{
  return applyC8Changes(connect,displayed,prepare,backupDir,logger,cancelled,-1,null);
 }

 static byte[] applyC8Changes(Connect connect,byte[] displayed,PrepareChanges prepare,File backupDir,Log logger,
                              WriteCancelled cancelled,long serial,String firmware)throws IOException{
  Snapshot.channels(displayed);
  ChannelChanges changes=new ChannelChanges(displayed);
  prepare.prepare(changes);
  Snapshot.channels(changes.expected);
  if(changes.packets.isEmpty())return displayed;
  checkWriteCancelled(cancelled);
  try(WriteSession session=openChannelSession(connect,logger,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,
    SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,true)){
   if(serial>=0&&(serial!=session.serial||!session.firmware.equals(firmware)))
    throw new IOException("Подключён другой процессор или изменилась прошивка. Подключись снова.");
   Snapshot.requireWritableMap(session.snapshot,true);
   long deadline=deadlineAfter(DOWNLOAD_TOTAL_TIMEOUT_MS);
   if(!Arrays.equals(session.snapshot,displayed))throw new IOException("Настройки изменились. Подключись снова.");
   if(changes.isBatch()&&backupDir!=null)backupPreset(session.snapshot,"active",backupDir,logger);
   for(int i=0;i<changes.packets.size();i++){
    checkWriteCancelled(cancelled);
    session.write(changes,i,deadline);
   }
  }
  checkWriteCancelled(cancelled);
  ReadSnapshot observed=downloadForDisplay(connect,logger);
  if(!observed.c8||!Arrays.equals(changes.expected,observed.data))
   throw new IOException("Запись C8 не подтверждена. Проверь настройки в KADSP и подключись снова.");
  log(logger,"C8: изменения подтверждены по полному снимку");
  return observed.data;
 }

 static final class C8Recovery {
  final byte[] observed;
  final ChannelChanges remaining;
  final boolean complete;
  C8Recovery(byte[] observed,ChannelChanges remaining,boolean complete){
   this.observed=observed;this.remaining=remaining;this.complete=complete;
  }
 }

 static C8Recovery recoverC8(Connect connect,C8WriteFailure failure,boolean retry,Log logger,WriteCancelled cancelled)throws IOException{
  checkWriteCancelled(cancelled);
  long deadline=deadlineAfter(12000);
  try(WriteSession session=openChannelSession(connect,logger,2500,3500,2500,6500,8500,true)){
   Snapshot.requireWritableMap(session.snapshot,true);
   if(failure.serial==0||failure.serial!=session.serial||!failure.firmware.equals(session.firmware))
    throw new IOException("После переподключения идентификатор C8 отличается");
   if(Arrays.equals(session.snapshot,failure.changes.expected))return new C8Recovery(session.snapshot,null,true);
   int index=failure.index;
   boolean requestUnsent=failure instanceof WriteNotSent;
   if(!requestUnsent&&Arrays.equals(session.snapshot,failure.changes.stateBefore(index+1)))index++;
   else if(!Arrays.equals(session.snapshot,failure.expected))return new C8Recovery(session.snapshot,null,false);
   ChannelChanges remaining=failure.changes.from(index);
   if(!retry||!requestUnsent)return new C8Recovery(session.snapshot,remaining,false);
   for(int i=0;i<remaining.packets.size();i++){
    checkWriteCancelled(cancelled);
    session.write(remaining,i,deadline);
   }
   checkWriteCancelled(cancelled);
   byte[] actual=settings(session.socket,null,logger,deadline,3500,2500,6500);
   Snapshot.requireWritableMap(actual,true);
   return new C8Recovery(actual,null,Arrays.equals(actual,remaining.expected));
  }
 }

 static byte[] setVerifiedMute(Connect connect,byte[] displayed,int channel,int value,Log logger)throws IOException{
  if(value<0||value>1)throw new IllegalArgumentException("Некорректное значение Mute");
  Snapshot.Channel selected=Snapshot.channels(displayed)[channel];
  return setVerifiedMuteAndPolarity(connect,displayed,channel,value==0,selected.inverted,false,logger);
 }

 static byte[] setVerifiedPolarity(Connect connect,byte[] displayed,int channel,boolean inverted,Log logger)throws IOException{
  Snapshot.Channel selected=Snapshot.channels(displayed)[channel];
  return setVerifiedMuteAndPolarity(connect,displayed,channel,selected.isMuted(),inverted,true,logger);
 }

 private static byte[] setVerifiedMuteAndPolarity(Connect connect,byte[] displayed,int channel,boolean muted,boolean inverted,boolean writePolarity,Log logger)throws IOException{
  int raw=muted?0:inverted?255:1;
  byte[] packet;
  if(writePolarity||inverted)packet=polarityPacket(displayed,channel,muted,inverted,0x0a);
  else packet=mutePacket(displayed,channel,raw,0x10);
  Snapshot.channels(displayed);
  int offset=Snapshot.muteOffset(channel);
  String label=writePolarity?"Полярность":"Mute";
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;
   requireSameSlot(displayed,before);
   Snapshot.channels(before);
   if(Snapshot.muteAddress(before,channel)!=Snapshot.muteAddress(displayed,channel))throw new IOException("Адрес Mute изменился");
   for(int i=offset;i<offset+5;i++)if(before[i]!=displayed[i])throw new IOException("Mute или полярность изменились. Считай настройки снова.");
   if(Snapshot.u(before,offset+4)>1||before[offset+1]!=0||before[offset+2]!=0||before[offset+3]!=0)
    throw new IOException("Формат значения Mute и полярности не распознан");
   if(Snapshot.u(before,offset)==raw&&Snapshot.u(before,offset+4)==(inverted?1:0))return before;
   send(session.output,packet);
   try{log(logger,label+": ответ "+hex(readFor(session.input,session.socket,2,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись "+label)));}
   catch(IOException error){log(logger,label+": проверим результат повторным чтением");}
  }
  byte[] after=download(connect,logger);
  requireSameSlot(before,after);
  Snapshot.channels(after);
  if(Snapshot.u(after,offset)!=raw||Snapshot.u(after,offset+4)!=(inverted?1:0))
   throw new IOException("Повторное чтение не подтвердило "+label);
  byte[] expected=before.clone();
  expected[offset]=(byte)raw;expected[offset+4]=(byte)(inverted?1:0);
  if(!Arrays.equals(expected,after))throw new IOException(label+": замечены дополнительные изменения");
  return after;
 }

 private static final int COMPRESSOR_SIZE=240, COMPRESSOR_TABLE=3, COMPRESSOR_POINTS=53;
 private static final int COMPRESSOR_THRESHOLD=215, COMPRESSOR_RATIO=223, COMPRESSOR_KNEE=239;
 private static final double COMPRESSOR_REFERENCE=Double.longBitsToDouble(0xc01070a3d70a3d6fL);

 static final class CompressorSettings {
  final double threshold,ratio;
  final int knee;
  CompressorSettings(double threshold,double ratio,int knee){
   this.threshold=threshold;this.ratio=ratio;this.knee=knee;
  }
 }

 private static int compressorOffset(int channel){return 5582+1279*(channel-8);}

 private static boolean validCompressor(CompressorSettings settings){
  return Double.isFinite(settings.threshold)&&settings.threshold>=-20&&settings.threshold<=20
   &&Double.isFinite(settings.ratio)&&settings.ratio>=1&&settings.ratio<=16
   &&settings.knee>=1&&settings.knee<=20;
 }

 private static long compressorCoefficient(double threshold,double ratio,int knee,int point){
  double over=17.25+3*(point-52)-threshold;
  double half=knee/2.0, slope=1.0/effectiveRatio(ratio)-1.0;
  if(over<=-half)return 0x01000000L;
  double gain=over>=half?slope*over:slope*(over+half)*(over+half)/(2*knee);
  return Math.round(16777216.0*Math.pow(10,gain/20));
 }

 static double effectiveRatio(double ratio){return ratio==16?100:ratio;}

 static boolean sameCompressorAddresses(byte[] current,byte[] file,int channel){
  int curve=compressorOffset(channel)+1,timing=compressorTimingOffset(channel);
  return Snapshot.id(current,curve)==Snapshot.id(file,curve)
   &&Snapshot.id(current,timing)==Snapshot.id(file,timing)
   &&Snapshot.id(current,timing+14)==Snapshot.id(file,timing+14);
 }

 static int compressorTimingOffset(int channel){return compressorOffset(channel)+COMPRESSOR_SIZE;}

 static void reserveCompressorAddresses(byte[] snapshot,int channel,BitSet used,ByteArrayOutputStream addresses)throws IOException{
  int curve=Snapshot.id(snapshot,compressorOffset(channel)+1);
  int timingOffset=compressorTimingOffset(channel),timing=Snapshot.id(snapshot,timingOffset);
  int release=Snapshot.id(snapshot,timingOffset+14);
  if(curve!=0)Snapshot.reserve(used,addresses,curve,COMPRESSOR_POINTS,"кривая компрессора",channel);
  else if(addresses!=null)throw new IOException("Не распознана кривая компрессора, канал "+(channel+1));
  if(timing!=0&&release==timing+2)Snapshot.reserve(used,addresses,timing,3,"времена компрессора",channel);
  else if(addresses!=null)throw new IOException("Не распознаны времена компрессора, канал "+(channel+1));
 }

 static void requireSafePresetCompressor(byte[] snapshot,int channel)throws IOException{
  int start=compressorOffset(channel),timing=compressorTimingOffset(channel);
  for(int point=0;point<COMPRESSOR_POINTS;point++){
   if(Snapshot.value(snapshot,start+COMPRESSOR_TABLE+point*4)>0x01000000L)
    throw new IOException("Кривая компрессора пресета усиливает сигнал, выход "+(channel-7));
  }
  if(compressorTimes(snapshot,channel).length!=3
   ||Snapshot.id(snapshot,timing+10)>10000||Snapshot.id(snapshot,timing+12)>10000||Snapshot.id(snapshot,timing+20)>10000
   ||Snapshot.value(snapshot,timing+2)>attackWord(1)||Snapshot.value(snapshot,timing+6)>96000
   ||Snapshot.value(snapshot,timing+16)>releaseWord(1))
   throw new IOException("Времена компрессора пресета вне диапазона, выход "+(channel-7));
 }

 static int compressorTimingAddress(int channel){return 0x45bc+8*(channel-8);}

 static double[] compressorTimes(byte[] source,int channel){
  if(!OutputControl.supported(channel)||source.length!=SIZE)return new double[0];
  int at=compressorTimingOffset(channel),address=Snapshot.id(source,at);
  if(address==0||Snapshot.id(source,at+14)!=address+2)return new double[0];
  return new double[]{Snapshot.id(source,at+10)/10.0,Snapshot.id(source,at+12)/10.0,Snapshot.id(source,at+20)/10.0};
 }

 private static int timeTenths(double time,double min,double max){
  if(!Double.isFinite(time)||time<min||time>max)throw new IllegalArgumentException("Время: "+min+"…"+max+" мс");
  return (int)Math.round(time*10);
 }

 static long attackWord(int tenths){return Math.round(16777216.0*Math.expm1(10.0/(48*tenths)));}

 static long releaseWord(int tenths){return Math.round(16777216.0*3*Math.PI/(1000*tenths));}

 static byte[][] compressorTimingPackets(byte[] before,int channel,double[] requested)throws IOException{
  double[] old=compressorTimes(before,channel);
  if(old.length!=3||requested.length!=3)throw new IOException("Времена компрессора не распознаны");
  int at=compressorTimingOffset(channel),address=Snapshot.id(before,at);
  byte[] combined=null,release=null;
  if(requested[0]!=old[0]||requested[1]!=old[1]){
   int attack=requested[0]==old[0]?Snapshot.id(before,at+10):timeTenths(requested[0],0.1,1000);
   int hold=requested[1]==old[1]?Snapshot.id(before,at+12):timeTenths(requested[1],0.1,1000);
   long gain=requested[0]==old[0]?Snapshot.value(before,at+2):attackWord(attack);
   long samples=requested[1]==old[1]?Snapshot.value(before,at+6):Math.round(hold*9.6);
   byte[] payload=new byte[20];
   java.nio.ByteBuffer bytes=java.nio.ByteBuffer.wrap(payload);
   payload[0]=0x0a;payload[1]=0x12;payload[2]=(byte)at;payload[3]=(byte)(at>>>8);payload[4]=8;
   bytes.putShort(6,(short)address).putInt(8,(int)gain).putInt(12,(int)samples).putShort(16,(short)attack).putShort(18,(short)hold);
   combined=commandFrame(0x29,payload);
  }
  if(requested[2]!=old[2]){
   int tenths=timeTenths(requested[2],0.1,1000);
   int object=at+14;
   long raw=releaseWord(tenths);
   release=commandFrame(0x29,new byte[]{0x0b,0x0c,(byte)object,(byte)(object>>>8),4,0,
    (byte)((address+2)>>>8),(byte)(address+2),(byte)(raw>>>24),(byte)(raw>>>16),(byte)(raw>>>8),(byte)raw,(byte)(tenths>>>8),(byte)tenths});
  }
  return new byte[][]{combined,release};
 }

 static byte[] setCompressorTimes(Connect connect,byte[] displayed,int channel,double[] requested,Log logger)throws IOException{
  byte[][] packets=compressorTimingPackets(displayed,channel,requested);
  if(packets[0]==null&&packets[1]==null)return displayed;
  int at=compressorTimingOffset(channel);
  byte[] expected;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   byte[] before=session.snapshot;
   requireSameSlot(displayed,before);
   for(int i=at;i<at+22;i++)if(displayed[i]!=before[i])throw new IOException("Времена изменились. Обнови настройки.");
   expected=before.clone();
   for(int i=0;i<packets.length;i++){
    byte[] packet=packets[i];
    if(packet==null)continue;
    send(session.output,packet);
    System.arraycopy(packet,14,expected,at+(i==0?2:16),i==0?12:6);
    try{log(logger,"Времена: ответ "+hex(readFor(session.input,session.socket,2,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ компрессора")));}
    catch(IOException error){log(logger,"Времена: проверим результат повторным чтением");}
   }
  }
  byte[] after=download(connect,logger);
  if(!Arrays.equals(expected,after))throw new IOException("Времена компрессора не подтверждены повторным чтением");
  return after;
 }

 static CompressorSettings compressorSettings(byte[] snapshot,int channel){
  if(snapshot.length!=SIZE||!OutputControl.supported(channel))return null;
  int start=compressorOffset(channel);
  if(Snapshot.id(snapshot,start+1)==0)return null;
  java.nio.ByteBuffer data=java.nio.ByteBuffer.wrap(snapshot);
  double raw=data.getDouble(start+COMPRESSOR_THRESHOLD);
  double threshold=Math.round((20+(raw-COMPRESSOR_REFERENCE)/0.999)*100.0)/100.0;
  double ratio=data.getDouble(start+COMPRESSOR_RATIO);
  int knee=Snapshot.u(snapshot,start+COMPRESSOR_KNEE);
  if(raw==0.0){
   // KADSP shows 20 dBu for the factory threshold and preserves its wire value
   // when only the ratio or knee is edited.
   threshold=20;
   if(ratio==1.0&&knee==100)knee=20;
  }
  CompressorSettings result=new CompressorSettings(threshold,ratio,knee);
  if(!Double.isFinite(raw)||!validCompressor(result)||data.getDouble(start+231)!=1.0)return null;
  for(int point=0;point<COMPRESSOR_POINTS;point++){
   long stored=Snapshot.value(snapshot,start+COMPRESSOR_TABLE+point*4);
   if(Math.abs(stored-compressorCoefficient(raw,ratio,knee,point))>1)return null;
  }
  return result;
 }

 static byte[] compressorHeader(){
  return commandFrame(0x21,new byte[]{(byte)243,0,0,0,(byte)243,0});
 }

 static byte[] compressorPacket(byte[] before,int channel,CompressorSettings setting){
  CompressorSettings previous=compressorSettings(before,channel);
  if(previous==null||!validCompressor(setting))
   throw new IllegalArgumentException("Порог: −20…20 dBu, степень: 1…16, мягкость: 1…20");
  int start=compressorOffset(channel),address=start+1;
  byte[] payload=new byte[247];
  payload[4]=(byte)address;payload[5]=(byte)(address>>>8);payload[6]=(byte)0xd4;
  System.arraycopy(before,start,payload,7,COMPRESSOR_SIZE);
  java.nio.ByteBuffer data=java.nio.ByteBuffer.wrap(payload);
  double raw=data.getDouble(7+COMPRESSOR_THRESHOLD);
  if(previous.threshold!=setting.threshold){
   raw=COMPRESSOR_REFERENCE+(setting.threshold-20)*0.999;
   if(setting.threshold==19.75)raw=Double.longBitsToDouble(0xc01170624dd2f1a8L);
   if(setting.threshold==19.5)raw=Double.longBitsToDouble(0xc0127020c49ba5e1L);
   if(setting.threshold==-20)raw=Double.longBitsToDouble(0xc04608f5c28f5c28L);
  }
  data.putDouble(7+COMPRESSOR_THRESHOLD,raw);
  data.putDouble(7+COMPRESSOR_RATIO,setting.ratio);
  payload[7+COMPRESSOR_KNEE]=(byte)setting.knee;
  for(int point=0;point<COMPRESSOR_POINTS;point++)
   data.putInt(7+COMPRESSOR_TABLE+point*4,(int)compressorCoefficient(raw,setting.ratio,setting.knee,point));
  stampPayload(payload);
  return payload;
 }

 static byte[] setVerifiedCompressor(Connect connect,byte[] displayed,int channel,CompressorSettings setting,Log logger)throws IOException{
  byte[] packet=compressorPacket(displayed,channel,setting),expected;
  int start=compressorOffset(channel);
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   byte[] before=session.snapshot;
   requireSameSlot(displayed,before);
   for(int i=start;i<start+COMPRESSOR_SIZE;i++)
    if(before[i]!=displayed[i])throw new IOException("Компрессор изменился. Считай настройки снова.");
   expected=before.clone();
   System.arraycopy(packet,7,expected,start,COMPRESSOR_SIZE);
   if(Arrays.equals(expected,before))return before;
   send(session.output,compressorHeader());
   if(readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"готовность компрессора")[0]!=1)
    throw new IOException("Контур не готов принять параметры компрессора");
   send(session.output,packet);
   try{log(logger,"Компрессор: ответ "+hex(readFor(session.input,session.socket,1,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ компрессора")));}
   catch(IOException error){log(logger,"Компрессор: проверим результат повторным чтением");}
  }
  byte[] after=download(connect,logger);
  if(!Arrays.equals(expected,after))throw new IOException("Повторное чтение не подтвердило изменение только компрессора");
  return after;
 }

 static byte[] setVerifiedDelay(Connect connect,byte[] displayed,int channel,int value,Log logger)throws IOException{
  WritePreview.Parameter parameter;
  if(channel==8)parameter=WritePreview.Parameter.OUT1_DELAY;
  else if(channel==9)parameter=WritePreview.Parameter.OUT2_DELAY;
  else throw new IllegalArgumentException("Запись задержки доступна для выходов 1 и 2");
  return setVerifiedScalar(connect,displayed,channel,Snapshot.Scalar.DELAY,value,WritePreview.raw(parameter,0x0a,value),logger);
 }

 static byte[] setChannelDelay(Connect connect,byte[] displayed,int channel,int samples,Log logger)throws IOException{
  if(channel<0||channel>=16||!Snapshot.validDelay(displayed,channel,samples))throw new IllegalArgumentException("Задержка вне диапазона канала");
  int address=Snapshot.channels(displayed)[channel].delayAddress;
  byte[] request=scalarPacket(channel,Snapshot.gainOffset(channel)+12,address,4,samples,0x0a);
  return setVerifiedScalar(connect,displayed,channel,Snapshot.Scalar.DELAY,samples,request,logger);
 }

 static byte[] setChannelGain(Connect connect,byte[] displayed,int channel,double db,Log logger)throws IOException{
  if(channel<0||channel>=18)throw new IllegalArgumentException("Некорректный канал");
  long raw=channelGainRaw(db);
  byte[] request=scalarPacket(channel,Snapshot.gainOffset(channel)+2,Snapshot.gainAddress(displayed,channel),0x10,raw,0x0a);
  return setVerifiedScalar(connect,displayed,channel,Snapshot.Scalar.GAIN,raw,request,logger);
 }

 private static long channelGainRaw(double db){
  if(!Double.isFinite(db)||db< -40||db>15)throw new IllegalArgumentException("Усиление: −40…+15 дБ");
  return db==3.0?IN1_GAIN_300:Snapshot.encode(db);
 }

 static byte[] setVerifiedOutputGain(Connect connect,byte[] displayed,int channel,double db,Log logger)throws IOException{
  WritePreview.Parameter parameter;
  if(channel==8)parameter=WritePreview.Parameter.OUT1_GAIN;
  else if(channel==9)parameter=WritePreview.Parameter.OUT2_GAIN;
  else throw new IllegalArgumentException("Запись Gain доступна для выходов 1 и 2");
  long value;
  if(db==1.75)value=0x0139241aL;
  else if(db==2.00)value=0x014248f0L;
  else throw new IllegalArgumentException("Для этого выхода доступны +1,75 и +2,00 дБ");
  return setVerifiedScalar(connect,displayed,channel,Snapshot.Scalar.GAIN,value,WritePreview.raw(parameter,0x0a,value),logger);
 }

 private static byte[] setVerifiedScalar(Connect connect,byte[] displayed,int channel,Snapshot.Scalar field,long value,byte[] request,Log logger)throws IOException{
  int offset=Snapshot.scalarOffset(displayed,channel,field);
  int size=field.size;
  String label=field.label;
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;
   requireSameSlot(displayed,before);
   int address=field==Snapshot.Scalar.DELAY?Snapshot.channels(before)[channel].delayAddress:Snapshot.gainAddress(before,channel);
   if(Snapshot.id(request,12)!=address)throw new IOException("Адрес настройки изменился. Считай настройки снова.");
   long current=Snapshot.scalarValue(before,channel,field);
   long previous=Snapshot.scalarValue(displayed,channel,field);
   if(current!=previous)throw new IOException(label+" изменился. Считай настройки снова.");
   if(current==value)return before;
   send(session.output,request);
   try{
    byte[] reply=readFor(session.input,session.socket,2,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись "+label);
    log(logger,label+": ответ "+hex(reply));
   }catch(IOException error){
    log(logger,label+": ответ недоступен, проверяем чтением");
   }
  }
  byte[] after=download(connect,logger);
  requireSameSlot(before,after);
  long observed=Snapshot.scalarValue(after,channel,field);
  if(observed!=value)throw new IOException("Повторное чтение не подтвердило "+label);
  requireOnlyRange(before,after,offset,size,label);
  log(logger,label+": повторное чтение подтвердило "+observed);
  return after;
 }

static byte[] setVerifiedFilter(Connect connect,byte[] displayed,int channel,boolean highPass,boolean enabled,double hz,Log logger)throws IOException{
  return setVerifiedFilter(connect,displayed,channel,highPass,enabled,hz,4,logger);
 }

 static byte[] setVerifiedFilter(Connect connect,byte[] displayed,int channel,boolean highPass,boolean enabled,double hz,int order,Log logger)throws IOException{
  return setVerifiedFilter(connect,displayed,channel,highPass,enabled,hz,OutputControl.BUTTERWORTH,order,logger);
 }

 static byte[] setVerifiedFilter(Connect connect,byte[] displayed,int channel,boolean highPass,boolean enabled,double hz,int family,int order,Log logger)throws IOException{
  if(!OutputControl.filterSupported(displayed,channel,highPass))throw new IOException("Этот тип среза пока недоступен для записи");
  byte[] request=OutputControl.filter(displayed,channel,highPass,enabled,hz,family,order);
  log(logger,String.format(Locale.ROOT,"Срез OUT%d %s: %.6f Гц, порядок %d, включён=%s",channel-7,highPass?"HPF":"LPF",hz,order,enabled));log(logger,"Срез: пакет "+hex(request));
  byte[] before;
  try(WriteSession session=openWriteSession(connect,logger,displayed)){
   before=session.snapshot;requireSameSlot(displayed,before);
   if(!OutputControl.sameFilter(displayed,before,channel,highPass))throw new IOException("Срез изменился. Считай настройки снова.");
   if(OutputControl.matchesFilter(before,request,channel,highPass)){log(logger,"Срез: уже установлено, запись не требовалась");return before;}
   send(session.output,OutputControl.filterHeader());byte[] ready=readFor(session.input,session.socket,1,5000,Long.MAX_VALUE,"готовность к записи среза");
   log(logger,"Срез: READY "+hex(ready));if(ready[0]!=1)throw new IOException("Контур не готов к записи среза: "+hex(ready));
   send(session.output,request);
   try{byte[] ack=readFor(session.input,session.socket,1,OPTIONAL_WRITE_REPLY_TIMEOUT_MS,Long.MAX_VALUE,"ответ на запись среза");log(logger,"Срез: ответ "+hex(ack));}
   catch(IOException error){log(logger,"Срез: ответ недоступен, проверяем чтением");}
  }
  byte[] after=download(connect,logger);requireSameSlot(before,after);log(logger,"Срез: "+OutputControl.filterDifference(after,request,channel,highPass));
  if(!OutputControl.matchesFilter(after,request,channel,highPass))throw new IOException("Повторное чтение не подтвердило срез: "+OutputControl.filterDifference(after,request,channel,highPass));
  requireOnlyRange(before,after,OutputControl.offset(channel,highPass),93,"Срез");log(logger,"Срез: изменение подтверждено повторным чтением");return after;
 }

private static void requireOnlyRange(byte[] before,byte[] after,int offset,int size,String label)throws IOException{
  int count=0,first=-1;
  for(int i=0;i<before.length;i++)if((i<offset||i>=offset+size)&&before[i]!=after[i]){if(first<0)first=i;count++;}
  if(count>0)throw new IOException(label+": изменились посторонние байты: "+count+", первое смещение "+first+". Проверь настройки перед дальнейшей записью.");
 }

 private static void requireSameSlot(byte[] before,byte[] after)throws IOException{
  if(before[0]!=after[0]||before[1]!=after[1])throw new IOException("Активный слот изменился");
 }

 public static byte[] download(Connect connect,Log l)throws IOException{
  return download(connect,l,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,3);
 }
 static byte[] download(Connect connect,Log l,int identifyTimeoutMs,int headerTimeoutMs,int blockTimeoutMs,int settingsTotalTimeoutMs,int totalTimeoutMs,int attempts)throws IOException{
  return downloadSnapshot(connect,l,identifyTimeoutMs,headerTimeoutMs,blockTimeoutMs,settingsTotalTimeoutMs,totalTimeoutMs,attempts,false).data;
 }
 static final class ReadSnapshot {
  final byte[] data;
  final boolean c8;
  final String firmware;
  final long serial;
  ReadSnapshot(byte[] data,boolean c8,String firmware,long serial){this.data=data;this.c8=c8;this.firmware=firmware;this.serial=serial;}
 }
 // The fallback device expects identification and settings on separate sockets.
 // A lost ACK permits a single read, never the retry loop used for initial discovery.
 static byte[] readSplitRecovery(Connect connect,Log logger,boolean c8,long serial,String firmware)throws IOException{
  ReadSnapshot result=downloadSnapshot(forDevice(connect,c8,serial,firmware),logger,IDENTIFY_TIMEOUT_MS,
   SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,1,true);
  Snapshot.requireWritableMap(result.data,c8);
  return result.data;
 }
 static ReadSnapshot downloadForDisplay(Connect connect,Log log)throws IOException{
  return downloadSnapshot(connect,log,IDENTIFY_TIMEOUT_MS,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,
   SETTINGS_TOTAL_TIMEOUT_MS,DOWNLOAD_TOTAL_TIMEOUT_MS,3,true);
 }
 private static ReadSnapshot downloadSnapshot(Connect connect,Log l,int identifyTimeoutMs,int headerTimeoutMs,int blockTimeoutMs,
  int settingsTotalTimeoutMs,int totalTimeoutMs,int attempts,boolean allowC8)throws IOException{
  if(attempts<1)throw new IllegalArgumentException("attempts");
  long operationDeadline=deadlineAfter(totalTimeoutMs);IOException last=null;
  for(int attempt=1;attempt<=attempts;attempt++){
   if(System.nanoTime()>=operationDeadline){last=new SocketTimeoutException("Общий тайм-аут операции чтения настроек");break;}
   log(l,"========== ЧТЕНИЕ НАСТРОЕК: попытка "+attempt+" / "+attempts+" ==========");
   try{
    byte[] model;
    log(l,"Этап 1/2: подключение для идентификации");
    try(Socket s=connect.open()){
     log(l,"TCP: соединение для идентификации установлено");
     model=identify(s,l,operationDeadline,identifyTimeoutMs,allowC8);
     connect.verifyIdentity(model);
    }
    log(l,"Этап 2/2: подключение для чтения настроек");
    byte[] result;
    try(Socket s=connect.open()){
     log(l,"TCP: соединение для чтения настроек установлено");
     result=settings(s,model,l,operationDeadline,headerTimeoutMs,blockTimeoutMs,settingsTotalTimeoutMs);
    }
    log(l,"ЧТЕНИЕ НАСТРОЕК УСПЕШНО: "+result.length+" байт; SHA-256 "+hash(result));
    return new ReadSnapshot(result,c8Model(model),firmwareVersion(model),le(model,4));
   }catch(ProtectedPresetHint protectedFile){throw protectedFile;}catch(IOException e){
    last=e;log(l,"ПОПЫТКА "+attempt+" ЗАВЕРШИЛАСЬ ОШИБКОЙ: "+e.getClass().getSimpleName()+": "+e.getMessage());
    if(attempt<attempts&&System.nanoTime()<operationDeadline){
     log(l,"Повторное подключение через 1 секунду");
     try{Thread.sleep(1000);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IOException("Операция прервана пользователем",interrupted);}
    }
   }
  }
  if(last==null)last=new SocketTimeoutException("Общий тайм-аут операции чтения настроек");
  log(l,"ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ — "+last.getClass().getSimpleName()+": "+last.getMessage());
  throw last;
 }
 public static String[] presets(Connect connect)throws IOException{return presets(connect,null);}
 public static String[] presets(Connect connect,Log logger)throws IOException{return presets(connect,logger,PRESET_READY_TIMEOUT_MS,PRESET_DATA_TIMEOUT_MS);}
 static String[] presets(Connect connect,Log logger,int readyTimeoutMs,int responseTimeoutMs)throws IOException{
  try(Socket s=connect.open()){
   log(logger,"Пресеты: TCP-соединение установлено");
   return readPresetNames(s,logger,readyTimeoutMs,responseTimeoutMs);
  }
 }

 static String[] readC8PresetNames(Connect connect,Log logger)throws IOException{
  try(Socket socket=connect.open()){
   byte[] info=identify(socket,logger,deadlineAfter(IDENTIFY_TIMEOUT_MS),IDENTIFY_TIMEOUT_MS,true);
   if(!c8Model(info))throw new IOException("Ожидался процессор C8");
   return readBlockPresetNames(socket,logger);
  }
 }

 private static String[] readBlockPresetNames(Socket socket,Log logger)throws IOException{
  DataInputStream in=new DataInputStream(socket.getInputStream());
  OutputStream out=socket.getOutputStream();
  long deadline=deadlineAfter(PRESET_READY_TIMEOUT_MS+PRESET_DATA_TIMEOUT_MS);
  int dataSize=10*32;
  send(out,frame(0x43,new byte[0]));
  byte[] first=readFor(in,socket,1,PRESET_READY_TIMEOUT_MS,deadline,"первый байт списка пресетов C8");
  log(logger,"C8: первый байт списка пресетов 0x"+hex(first));
  if(first[0]==2){
   send(out,frame(0x43,new byte[0]));
   first=readFor(in,socket,1,PRESET_READY_TIMEOUT_MS,deadline,"повтор готовности списка пресетов C8");
   log(logger,"C8: ответ на повтор запроса пресетов 0x"+hex(first));
  }
  if(first[0]!=1){
   if((first[0]&255)!=(dataSize&255))throw new IOException("Неизвестный ответ списка пресетов C8: "+hex(first));
   byte[] tail=readFor(in,socket,3,PRESET_READY_TIMEOUT_MS,deadline,"остаток заголовка списка пресетов C8");
   if(le(new byte[]{first[0],tail[0],tail[1],tail[2]},0)!=dataSize)throw new IOException("Неизвестный размер списка пресетов C8");
  }
  ack(out);
  byte[] block=readFor(in,socket,dataSize+6,PRESET_DATA_TIMEOUT_MS,deadline,"блок списка пресетов C8");
  check(block);
  if(first[0]!=1&&(block[4]!=0||block[5]!=0))throw new IOException("Ожидался блок списка пресетов C8 с номером 0");
  String[] names=new String[10];
  for(int i=0;i<names.length;i++)names[i]=Snapshot.name(block,6+i*32,32);
  ack(out);
  log(logger,"C8: считаны 10 имён пресетов");
  return names;
 }

 private static String[] readPresetNames(Socket s,Log logger,int readyTimeoutMs,int responseTimeoutMs)throws IOException{
  String stage="начало чтения";
  try{
   DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
   stage="отправка команды 0x43";send(out,frame(0x43,new byte[0]));
   log(logger,"Пресеты: команда 0x43 отправлена; ожидание READY (1 байт), тайм-аут "+readyTimeoutMs+" мс");
   stage="ожидание READY";byte[] ready=readFor(in,s,1,readyTimeoutMs,Long.MAX_VALUE,stage);
   if((ready[0]&255)==2){
    log(logger,"Пресеты: получен 0x02, повторяем запрос один раз");
    stage="повтор команды 0x43";send(out,frame(0x43,new byte[0]));
    stage="ожидание READY после повтора";ready=readFor(in,s,1,readyTimeoutMs,Long.MAX_VALUE,stage);
   }
   if((ready[0]&255)!=1)throw new IOException("READY списка пресетов: ожидался 0x01, получено 0x"+hex(ready));
   log(logger,"Пресеты: READY 0x01 получен");
   stage="отправка ACK READY";ack(out);
   log(logger,"Пресеты: ACK отправлен; ожидание ответа 326 байт, тайм-аут "+responseTimeoutMs+" мс");
   stage="чтение ответа 326 байт";byte[] reply=readFor(in,s,326,responseTimeoutMs,Long.MAX_VALUE,stage);
   log(logger,"Пресеты: получено 326 байт; проверка CRC");
   check(reply);
   String[] names=new String[10];
   for(int i=0;i<10;i++){int start=6+i*32,end=start;while(end<start+32&&reply[end]!=0)end++;names[i]=new String(reply,start,end-start,java.nio.charset.Charset.forName("windows-1251"));}
   stage="отправка финального ACK";ack(out);
   log(logger,"Пресеты: CRC OK, 10 названий разобраны, финальный ACK отправлен");
   return names;
  }catch(IOException e){log(logger,"ПРЕСЕТЫ НЕДОСТУПНЫ. Этап: "+stage+". "+e.getClass().getSimpleName()+": "+e.getMessage());throw e;}
 }
 public static String hash(byte[] data)throws IOException{try{return hex(MessageDigest.getInstance("SHA-256").digest(data));}catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}}
 // Compatibility with original desktop replay fixture, including its status poll.
 public static String inspect(Socket s,File folder)throws IOException{
  s.setSoTimeout(10000);
  long deadline=deadlineAfter(DOWNLOAD_TOTAL_TIMEOUT_MS);
  byte[] info=identify(s,null,deadline,IDENTIFY_TIMEOUT_MS);
  byte[] result=settings(s,info,null,deadline,SETTINGS_HEADER_TIMEOUT_MS,SETTINGS_BLOCK_TIMEOUT_MS,SETTINGS_TOTAL_TIMEOUT_MS);
  DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
  send(out,frame(0x24,METER_REQUEST));check(read(in,108));
  try(FileOutputStream f=new FileOutputStream(new File(folder,"settings.bin"))){f.write(result);}
  return "Контур / "+result.length+" bytes / CRC OK";
 }
}

