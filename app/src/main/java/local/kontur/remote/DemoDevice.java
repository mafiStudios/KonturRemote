package local.kontur.remote;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Local, synthetic A8/C8 session. No socket is bound or connected. */
final class DemoDevice {
 private static final byte[] ACK={1};
 private static final int UNITY=1<<24, CHANNELS=18;
 private static final String[] PRESETS={"Старт", "Мягкий бас", "Голос", "Дорога", "Вечер", "Ровный звук",
  "Профиль 7", "Профиль 8", "Профиль 9", "Профиль 10"};
 private static final int[] FREQUENCIES={32,50,80,125,200,315,500,800,1250,2000,3150,5000,8000,12500,16000};
 private static final String[] CHANNEL_NAMES={"Передний левый","Передний правый","Задний левый","Задний правый",
  "SPDIF левый","SPDIF правый","AUX левый","AUX правый","ВЧ левый","ВЧ правый","СЧ левый","СЧ правый",
  "НЧ левый","НЧ правый","Сабвуфер 1","Сабвуфер 2","TOSLINK левый","TOSLINK правый"};
 private final byte[][] stored=new byte[PresetArchive.SLOT_COUNT][];
 private byte[] active;
 private int slot=1;
 private long samples;
 private boolean c8;

 DemoDevice(){
  for(int i=0;i<stored.length;i++)stored[i]=makePreset(i);
  activate(1);
 }

 DemoDevice(InputStream c8Addresses)throws IOException{
  this();
  try(java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(c8Addresses,StandardCharsets.US_ASCII))){
   for(String line;(line=reader.readLine())!=null;){
    if(line.startsWith("#")||line.trim().isEmpty())continue;
    String[] pair=line.trim().split("\\s+");
    int at=Integer.parseInt(pair[0]),id=Integer.parseInt(pair[1],16);
    for(byte[] preset:stored)ByteBuffer.wrap(preset).putShort(at,(short)id);
   }
  }
  Snapshot.requireWritableMap(stored[0],true);
  c8=true;
  activate(1);
 }

 Socket open(){return new Session();}

 private static byte[] makePreset(int index){
  byte[] snapshot=new byte[Protocol.SIZE];
  ByteBuffer data=ByteBuffer.wrap(snapshot);
  System.arraycopy(Protocol.presetNamePacket(PRESETS[index]),4,snapshot,2,32);
  for(int c=0;c<CHANNELS;c++){
   int base=Snapshot.gainOffset(c);
   String name=CHANNEL_NAMES[c];
   byte[] encoded=Protocol.presetNamePacket(name);
   System.arraycopy(encoded,4,snapshot,Snapshot.nameOffset(c),32);
   snapshot[base-9]=0x11;
   data.putShort(base-7,(short)Snapshot.muteAddress(c));
   snapshot[Snapshot.muteOffset(c)]=1;
   snapshot[base]=0x10;
   data.putShort(base+2,(short)Snapshot.gainAddress(c));
   data.putInt(base+4,c==0?(int)Protocol.IN1_GAIN_300:UNITY);
   if(c<16){
    snapshot[base+10]=4;
    data.putShort(base+12,(short)(c<8?0x0048+c:0x0548+c-8));
    int bands=c<8?10:15;
    snapshot[base+22]=5;
    data.putShort(base+23,(short)bands);
    for(int k=0;k<bands;k++){
     double gain=c==8&&k==index%bands&&index>0?2.0:0;
     byte[] packet=c<8?PeqPreview.inputPayload(c,k+1,FREQUENCIES[k],1,0)
      :PeqPreview.payload(c-7,k+1,FREQUENCIES[k],1,gain,0,0);
     data.putShort(Snapshot.peqOffset(c,k+1),(short)Snapshot.id(packet,32));
     PeqPreview.applyPacket(snapshot,packet);
    }
   }
   if(c>=8){
    int mixer=Snapshot.mixerRecord(c);
    snapshot[mixer]=7;
    snapshot[mixer+2]=8;
    data.putShort(mixer+4,(short)Snapshot.mixerAddress(c));
    data.putInt(mixer+6+4*((c-8)%8),UNITY);
   }
   if(OutputControl.supported(c)){
    for(boolean hp:new boolean[]{true,false}){
     int filter=OutputControl.offset(c,hp);
     data.putShort(filter,(short)(0x6007+40*(c-8)+(hp?0:20)));
     OutputControl.applyFilter(snapshot,OutputControl.filter(c,hp,false,hp?80:12000));
    }
    int compressor=5582+1279*(c-8);
    data.putShort(compressor+1,(short)(0x0550+57*(c-8)));
    for(int point=0;point<53;point++)data.putInt(compressor+3+4*point,UNITY);
    data.putLong(compressor+215,0xc01070a3d70a3d6fL);
    data.putDouble(compressor+223,1.0);
    data.putDouble(compressor+231,1.0);
    snapshot[compressor+239]=20;
    int timing=Protocol.compressorTimingOffset(c),address=Protocol.compressorTimingAddress(c);
    data.putShort(timing,(short)address);
    data.putInt(timing+2,(int)Protocol.attackWord(100));
    data.putInt(timing+6,7680);
    data.putShort(timing+10,(short)100);
    data.putShort(timing+12,(short)800);
    data.putShort(timing+14,(short)(address+2));
    data.putInt(timing+16,(int)Protocol.releaseWord(1600));
    data.putShort(timing+20,(short)1600);
   }
  }
  return snapshot;
 }

 private void activate(int next){slot=next;active=stored[slot-1].clone();}

 private byte[] snapshot(int requested){
  byte[] copy=(requested==0?active:stored[requested-1]).clone();
  copy[0]=(byte)slot;
  copy[1]=0;
  return copy;
 }

 private byte[] presetList(){
  byte[] response=new byte[6+32*stored.length];
  for(int i=0;i<stored.length;i++)System.arraycopy(stored[i],2,response,6+32*i,32);
  return stamped(response);
 }

 private byte[] meters()throws IOException{
  byte[] response=new byte[108];
  ByteBuffer data=ByteBuffer.wrap(response);
  Snapshot.Channel[] channels=Snapshot.channels(active);
  double[] levels=new double[CHANNELS];
  double time=samples++*0.49;
  for(int i=0;i<levels.length;i++){
   double level=-11+9*Math.sin(time+0.69*i)+5*Math.sin(1.7*time+0.43*i);
   if(i>=8){
    double routed=0;
    long[] routes=Snapshot.mixerLevels(active,i);
    for(int input=0;input<routes.length;input++){
     if(Double.isFinite(levels[input]))routed+=Math.pow(10,levels[input]/10)*routes[input]/UNITY;
    }
    if(routes.length>0)level=10*Math.log10(routed);
   }
   level+=Snapshot.db(channels[i].gainRaw);
   double reduction=0;
   Protocol.CompressorSettings comp=Protocol.compressorSettings(active,i);
   if(channels[i].isMuted())level=Double.NEGATIVE_INFINITY;
   if(comp!=null&&Double.isFinite(level))reduction=Math.max(0,level-comp.threshold)*(1-1/Protocol.effectiveRatio(comp.ratio));
   levels[i]=level-reduction;
   data.putInt(4+4*i,(int)Math.round(UNITY*Math.pow(10,(levels[i]-24.11)/20)));
   if(i>=8&&i<16)data.putInt(76+4*(i-8),(int)Math.round(UNITY*Math.pow(10,-reduction/20)));
  }
  return stamped(response);
 }

 private void writeScalar(byte[] frame)throws IOException{
  int size=Snapshot.u(frame,10);
  int mode=Snapshot.u(frame,7);
  if(mode==0x12||mode==0x0c){
   int offset=shortLE(frame,8);
   System.arraycopy(frame,14,active,offset+2,mode==0x12?12:6);
   return;
  }
  if(size!=4&&size!=5)throw new IOException("Некорректный размер параметра демо");
  int type=Snapshot.u(frame,14+size),address=Snapshot.id(frame,12);
  if(type==7){
   int output=8+Snapshot.u(frame,19)-0x80;
   int input=address-Snapshot.id(active,Snapshot.mixerRecord(output)+4);
   System.arraycopy(frame,14,active,Snapshot.mixerOffset(active,output)+4*input,4);
   return;
  }
  for(int c=0;c<CHANNELS;c++){
   int offset=Snapshot.gainOffset(c);
   if(type==0x10&&address==Snapshot.gainAddress(active,c)){
    System.arraycopy(frame,14,active,offset+4,4);
    return;
   }
   if((type==0x11||type==0x12)&&address==Snapshot.muteAddress(active,c)){
    System.arraycopy(frame,14,active,Snapshot.muteOffset(c),size);
    return;
   }
   if(type==4&&c<16&&address==Snapshot.id(active,offset+12)){
    System.arraycopy(frame,14,active,offset+14,4);
    return;
   }
  }
  throw new IOException("Неизвестный параметр в демо");
 }


 private static int shortLE(byte[] data,int at){return Snapshot.u(data,at)|(Snapshot.u(data,at+1)<<8);}

 private static byte[] stamped(byte[] packet){putLE(packet,0,Protocol.crc(packet,4));return packet;}

 private static void putLE(byte[] data,int at,long value){
  for(int i=0;i<4;i++)data[at+i]=(byte)(value>>>(8*i));
 }

 @FunctionalInterface
 private interface Exchange {byte[] send(byte[] request)throws IOException;}

 @FunctionalInterface
 private interface Change {void apply(byte[] packet);}

 private final class Session extends Socket {
  private ByteArrayInputStream response=new ByteArrayInputStream(new byte[0]);
  private final ByteArrayOutputStream request=new ByteArrayOutputStream();
  private Exchange next=this::command;
  private final InputStream input=new InputStream(){
   @Override public int read(){return response.read();}
   @Override public int read(byte[] b,int at,int len){return response.read(b,at,len);}
  };
  private final OutputStream output=new OutputStream(){
   @Override public void write(int value){request.write(value);}
   @Override public void write(byte[] b,int at,int len){request.write(b,at,len);}
   @Override public void flush()throws IOException{
    synchronized(DemoDevice.this){
     if(isClosed()||response.available()!=0)throw new IOException("Сеанс демо недоступен");
     byte[] message=request.toByteArray();
     request.reset();
     byte[] reply=next.send(message);
     response=new ByteArrayInputStream(reply==null?new byte[0]:reply);
    }
   }
  };

  @Override public InputStream getInputStream(){return input;}
  @Override public OutputStream getOutputStream(){return output;}
  @Override public void setSoTimeout(int millis){/* Replies are available immediately. */}
  @Override public void bind(SocketAddress address)throws IOException{throw new IOException("Демо работает локально");}
  @Override public void connect(SocketAddress address)throws IOException{connect(address,0);}
  @Override public void connect(SocketAddress address,int timeout)throws IOException{throw new IOException("Демо работает локально");}

  private byte[] command(byte[] frame)throws IOException{
   if(frame.length!=32||frame[0]!=0x7b||Protocol.le(frame,2)!=Protocol.crc(frame,6))
    throw new IOException("Некорректная команда демо");
   int selected=Snapshot.u(frame,6);
   switch(Snapshot.u(frame,1)){
    case 0x30:
     byte[] info=new byte[128],model=(c8?"KonturAudio C8":"KonturAudio A8").getBytes(StandardCharsets.US_ASCII);
     System.arraycopy(model,0,info,30,model.length);
     return info;
    case 0x24:return meters();
    case 0x41:return download(snapshot(selected));
    case 0x45:activate(selected);return download(snapshot(0));
    case 0x43:
     next=ack->{
      requireAck(ack);
      next=done->{requireAck(done);next=this::command;return null;};
      return presetList();
     };
     return ACK;
    case 0x29:writeScalar(frame);return new byte[]{1,frame[6]};
    case 0x70:active[65]=frame[9];return ACK;
    case 0x28:
     if(selected==60)return write(64,packet->PeqPreview.applyPacket(active,packet));
     return write(139,packet->OutputControl.applyFilter(active,packet));
    case 0x21:return write(247,packet->System.arraycopy(packet,7,active,shortLE(packet,4)-1,240));
    case 0x47:return write(38,packet->{
     System.arraycopy(packet,6,active,shortLE(packet,4)+2,32);
    });
    case 0x44:return write(36,packet->{
     int named=Snapshot.u(frame,10);
     System.arraycopy(packet,4,stored[named-1],2,32);
     if(named==slot)System.arraycopy(packet,4,active,2,32);
    });
    case 0x40:return upload(Snapshot.u(frame,10));
    case 0x48:return upload(0);
    default:throw new IOException("Неизвестная команда демо");
   }
  }

  private byte[] write(int size,Change change){
   next=packet->{
    if(packet.length!=size)throw new IOException("Некорректный пакет записи демо");
    Protocol.check(packet);
    change.apply(packet);
    next=this::command;
    return ACK;
   };
   return ACK;
  }

  private byte[] download(byte[] bytes){
   next=new Exchange(){
    int offset;
    @Override public byte[] send(byte[] ack)throws IOException{
     requireAck(ack);
     if(offset==bytes.length){next=Session.this::command;return null;}
     int size=Math.min(Protocol.BLOCK,bytes.length-offset);
     byte[] packet=new byte[6+size];
     packet[4]=(byte)(offset/Protocol.BLOCK);
     System.arraycopy(bytes,offset,packet,6,size);
     offset+=size;
     return stamped(packet);
    }
   };
   byte[] size=new byte[4];
   putLE(size,0,bytes.length);
   return size;
  }

  private byte[] upload(int destination){
   next=new Exchange(){
    final byte[] payload=new byte[Protocol.SIZE+2];
    int offset;
    @Override public byte[] send(byte[] packet)throws IOException{
     Protocol.check(packet);
     int size=Math.min(Protocol.BLOCK,payload.length-offset);
     if(packet.length!=size+6||shortLE(packet,4)!=offset/Protocol.BLOCK)throw new IOException("Некорректный блок пресета демо");
     System.arraycopy(packet,6,payload,offset,size);
     offset+=size;
     if(offset==payload.length){
      byte[] imported=new byte[Protocol.SIZE];
      System.arraycopy(payload,4,imported,2,imported.length-2);
      Snapshot.channels(imported);
      if(destination==0)active=imported;else stored[destination-1]=imported;
      next=Session.this::command;
     }
     return ACK;
    }
   };
   return ACK;
  }
 }

 private static void requireAck(byte[] ack)throws IOException{
  if(ack.length!=1||ack[0]!=1)throw new IOException("Нет подтверждения в сеансе демо");
 }
}
