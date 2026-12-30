package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.FutureTask;
public class PaAdaptiveTest {
 static class Wire extends Socket {
  final InputStream in;
  final ByteArrayOutputStream out=new ByteArrayOutputStream();
  Wire(byte[] data){in=new ByteArrayInputStream(data);}
  public InputStream getInputStream(){return in;}
  public OutputStream getOutputStream(){return out;}
  public void setSoTimeout(int ms){}
  public void setTcpNoDelay(boolean on){}
 }
 static byte[] ack(int type,int seq,int id){
  return new byte[]{(byte)174,(byte)type,(byte)seq,(byte)id,(byte)(174+type+seq+id)};
 }
 static byte[] frame(int n,int size,int slotPos)throws Exception{
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  out.write(ack(5,n,0));
  byte[] len=ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).putInt(size).array();
  len[4]=(byte)(len[0]+len[1]+len[2]+len[3]);out.write(len);
  byte[] data=new byte[size+4];if(slotPos+2<=size)data[slotPos+4]=1;
  ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt((int)Protocol.crc(data,4));
  out.write(data);out.write(ack(7,n+1,0));return out.toByteArray();
 }
 static void test(int model,int size,int status,boolean valid)throws Exception{
  PaDemoDevice dev=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin"));
  PaProtocol.State s=dev.state();
  ByteArrayOutputStream input=new ByteArrayOutputStream();
  input.write(s.identity);
  input.write(frame(10,size,model==6?96:104));
  input.write(ack(8,12,0));
  input.write(ack(status,13,11));
  Wire wire=new Wire(input.toByteArray());
  try(PaProtocol.Live live=new PaProtocol.Live(()->wire,null)){
   if(live.poll(s).length!=size)throw new AssertionError("meter length");
   PaEditor.Change filter=new PaEditor(s).filter(14,true,500,0,2,true);
   try{
    PaProtocol.State result=live.edit(s,filter,()->false);
    if(!valid||!Arrays.equals(result.settings,filter.data))throw new AssertionError("status "+status);
   }catch(IOException e){if(valid)throw e;}
  }
 }
 static void checkSlotsAndTimeout()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  for(int count:new int[]{1,6,10,12,16}){
   byte[] id=s.identity.clone();id[28]=(byte)count;
   PaProtocol.State test=new PaProtocol.State(id,s.settings,new byte[count*32],s.meters);
   if(test.names.length!=count)throw new AssertionError();
   try{new PaProtocol.State(id,s.settings,new byte[count*32+1],s.meters);throw new AssertionError();}
   catch(IOException expected){}
  }
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
      PaProtocol.Live live=new PaProtocol.Live(()->new Socket(server.getInetAddress(),server.getLocalPort()),null)){
   long start=System.nanoTime();
   try{live.edit(s,new PaEditor(s).mute(14,true),()->false);throw new AssertionError();}
   catch(PaProtocol.NotSent expected){
    if(!expected.getMessage().contains("Слот PA не подтверждён"))throw new AssertionError("Missing slot warning");
    long ms=(System.nanoTime()-start)/1000000;
    if(ms>2000)throw new AssertionError("Reconnect blocked queue: "+ms);
    System.out.println("Silent peer, no write: "+ms+" ms");
   }
  }
 }
 static void writeAck(int model,boolean delayedAck)throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
      Socket client=new Socket(server.getInetAddress(),server.getLocalPort());
      Socket peer=server.accept()){
   int[] opens={0};
   try(PaProtocol.Live live=new PaProtocol.Live(()->{opens[0]++;return client;},null)){
    peer.setSoTimeout(2000);
    OutputStream out=peer.getOutputStream();
    out.write(s.identity);out.write(frame(10,model==6?123:133,model==6?96:104));
    live.poll(s);
    DataInputStream rx=new DataInputStream(peer.getInputStream());
    rx.readFully(new byte[69]); // identify, meter request, final service ACK
    PaEditor.Change change=new PaEditor(s).mute(14,!s.muted(14));
    FutureTask<byte[]> peerCommand=new FutureTask<>(()->{
     byte[] cmd=new byte[32];
     rx.readFully(cmd);
     if(delayedAck){
      Thread.sleep(739);
      out.write(ack(8,cmd[6]&255,0));
     }
     return cmd;
    });
    new Thread(peerCommand,"PA test peer").start();
    long start=System.nanoTime();
    try{
     PaProtocol.State result=live.edit(s,change,()->false);
     if(!delayedAck||!Arrays.equals(result.settings,change.data))throw new AssertionError("Unexpected write result");
    }catch(SocketTimeoutException expected){if(delayedAck)throw expected;}
    long ms=(System.nanoTime()-start)/1000000;
    byte[] cmd=peerCommand.get();
    if(!delayedAck && (ms<950||ms>1800))throw new AssertionError("Lost ACK timeout "+ms);
    if(delayedAck)live.close();
    if(opens[0]!=1||cmd[1]!=0x20||cmd[19]!=0x11||rx.read()!=-1)throw new AssertionError("Expected one mute command");
    System.out.println("PA"+model+(delayedAck?" delayed":" lost")+" ACK: "+ms+" ms, one command");
   }
  }
 }
 static void interruptedReadAndAck()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  byte[] f=frame(10,142,96);
  byte[] bad=f.clone();bad[29]^=1;
  for(byte[] data:new byte[][]{bad,Arrays.copyOf(f,24),new byte[0]}){
   Wire wire=new Wire(data);
   try{new PaProtocol(wire).readData(0x24,0);throw new AssertionError("Bad packet");}
   catch(IOException expected){}
  }
  for(int mode=0;mode<3;mode++){
   ByteArrayOutputStream input=new ByteArrayOutputStream();
   input.write(s.identity);input.write(f);input.write(ack(8,12,0));
   if(mode==1)input.write(ack(9,14,11));
   if(mode==2)input.write(ack(9,13,12));
   Wire wire=new Wire(input.toByteArray());
   int[] opens={0};
   try(PaProtocol.Live live=new PaProtocol.Live(()->{opens[0]++;return wire;},null)){
    PaEditor.Change filter=new PaEditor(s).filter(14,true,500,0,2,true);
    try{live.edit(s,filter,()->false);throw new AssertionError("Wrong ACK accepted");}
    catch(PaProtocol.NotSent wrong){throw new AssertionError("Write was sent");}
    catch(IOException expected){}
    if(opens[0]!=1)throw new AssertionError("Replayed uncertain write");
   }
  }
 }
 static void feedbackAndSchedule()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  byte[] data=new byte[138];data[96]=8;data[98]=1;data[99]=12;
  data[113]=3;data[124]=4;data[129]=5;data[130]=6;
  if(PaProtocol.activeSlot(s.identity,data)!=8 ||
     !PaProtocol.feedback(s.identity,data).equals(" 1/12 3/10 4/4 5/6"))throw new AssertionError();
  data[98]=(byte)200;
  if(!PaProtocol.feedback(s.identity,data).contains("?200"))throw new AssertionError();
  try(PaProtocol.Live live=new PaProtocol.Live(()->{throw new AssertionError();},null)){
   if(live.meterCommand(1)!=36||live.meterCommand(3000000000L)!=37||
      live.meterCommand(3100000000L)!=36)throw new AssertionError();
  }
 }
 static void restartInitialRead()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  PaEditor ed=new PaEditor(s);
  PaEditor.Batch all=new PaEditor.Batch(s,true);
  for(int j=0;j<s.bands(14);j++){
   all.equalizer(14,new Protocol.PeqEdit(j+1,100+j*50,1,1,PeqPreview.Type.PEQ,true));
  }
  if(all.finish().packets.length!=15)throw new AssertionError("Missing linked EQ commands");
  byte[] asw=ed.asw("roundtrip");
  if(ed.recall(ed.readAsw(new ByteArrayInputStream(asw))).packets.length!=0)throw new AssertionError("Unexpected commands");
  asw[32]^=1;
  try{ed.readAsw(new ByteArrayInputStream(asw));throw new AssertionError("Changed map");}
  catch(IOException expected){}
  byte[] partial=s.settings.clone();
  ByteBuffer.wrap(partial).putInt(s.gainTag(14)+944,1<<23);
  if(!new PaEditor(s).copy(partial).routed(0,14))throw new AssertionError("Low mixer gain lost");
  Protocol.SessionIdentity guard=new Protocol.SessionIdentity();
  guard.accept(s.identity);
  byte[] updated=s.identity.clone();updated[20]^=1;
  try{guard.accept(updated);throw new AssertionError("FW change ignored");}
  catch(IOException expected){}
  new Protocol.SessionIdentity().accept(updated);
  byte[] unknown=s.identity.clone();unknown[66]=88;
  PaProtocol.State changed=new PaProtocol.State(unknown,s.settings,s.slots,new byte[0]);
  if(PaProtocol.supportedMeters(unknown,changed.outputs))throw new AssertionError("Unknown format accepted");
  PaProtocol.requireMap(changed);
  byte[] revised=s.identity.clone();revised[8]++;revised[20]++;
  PaProtocol.State newer=new PaProtocol.State(revised,s.settings,s.slots,s.meters);
  byte[] packed=new PaEditor(s).pack("revision");
  PaEditor current=new PaEditor(newer);
  current.recall(current.unpack(packed));
  revised[4]^=1;
  PaProtocol.State foreign=new PaProtocol.State(revised,s.settings,s.slots,s.meters);
  try{new PaEditor(foreign).unpack(packed);throw new AssertionError("Wrong serial");}
  catch(IOException expected){}
  // Simulate a disconnected first read. A second failure must not loop.
  int[] opens={0};
  try{
   PaProtocol.download(()->{opens[0]++;return new Wire(s.identity);},s.identity);
   throw new AssertionError();
  }catch(EOFException expected){}
  if(opens[0]!=2)throw new AssertionError("Restart count "+opens[0]);
  byte[] other=s.identity.clone();other[4]^=1;
  opens[0]=0;
  try{
   PaProtocol.download(()->{opens[0]++;return new Wire(other);},s.identity);
   throw new AssertionError();
  }catch(IOException expected){}
  if(opens[0]!=1)throw new AssertionError("Identity mismatch must stop reconnect");
 }
 static int transfer(ByteArrayOutputStream rx,int seq,byte[] data)throws IOException{
  rx.write(ack(5,seq,0));
  byte[] size=ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).putInt(data.length).array();
  size[4]=(byte)(size[0]+size[1]+size[2]+size[3]);rx.write(size);
  int n=0;
  for(int pos=0;pos<data.length;){
   if(n>0)rx.write(ack(5,seq,10+n));
   int count=Math.min(data.length-pos,n==0?498:503);
   byte[] block=new byte[count+4];System.arraycopy(data,pos,block,4,count);
   ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).putInt((int)Protocol.crc(block,4));
   rx.write(block);pos+=count;seq++;n++;
  }
  rx.write(ack(7,seq,0));return seq+1;
 }
 static void retryExtended(int model)throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  long[] time={0};
  Wire[] sockets=new Wire[2];
  for(int i=0;i<2;i++){
   ByteArrayOutputStream input=new ByteArrayOutputStream();input.write(s.identity);
   input.write(frame(10,model==6?123:133,model==6?96:104));
   if(i==1)input.write(frame(12,model==6?138:148,model==6?96:104));
   sockets[i]=new Wire(input.toByteArray());
  }
  int[] count={0};
  try(PaProtocol.Live live=new PaProtocol.Live(()->sockets[count[0]++],null,()->time[0])){
   live.poll(s);
   time[0]+=3000000000L;
   try{live.poll(s);throw new AssertionError("Missing transfer");}catch(EOFException expected){}
   live.poll(s);
   time[0]+=3000000000L;
   live.poll(s);
   for(Wire wire:sockets){
    byte[] sent=wire.out.toByteArray();
    if(sent[33]!=0x24||sent[70]!=0x25)throw new AssertionError("Extended polling not restored");
   }
  }
 }
 static void optionalTelemetry(int model)throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  for(int mode=0;mode<5;mode++){
   int fault=mode;
   int[] opens={0,0};
   Protocol.Connect settings=()->{
    ByteArrayOutputStream reply=new ByteArrayOutputStream();
    reply.write(s.identity);
    try{transfer(reply,10,opens[0]++==0?s.settings:s.slots);}
    catch(Exception e){throw new IOException(e);}
    return new Wire(reply.toByteArray());
   };
   Protocol.Connect levels=()->{
    opens[1]++;
    byte[] id=s.identity.clone();
    if(fault==4)id[4]^=1;
    ByteArrayOutputStream reply=new ByteArrayOutputStream();
    reply.write(id);
    byte[] frame;
    try{frame=frame(10,model==6?123:133,model==6?96:104);}
    catch(Exception e){throw new IOException(e);}
    frame[new int[]{0,5,15,frame.length-1,0}[fault]]^=1;
    reply.write(frame);
    return new Wire(reply.toByteArray());
   };
   try{
    PaProtocol.State result=PaProtocol.download(settings,levels,s.identity,null);
    if(mode==4||result.meters.length!=0||!Arrays.equals(result.settings,s.settings))throw new AssertionError("Optional meter failure "+mode);
    PaProtocol.requireMap(result);
   }catch(IOException e){if(mode!=4||!e.getMessage().contains("идентификации"))throw e;}
   if(opens[0]!=2||opens[1]!=1)throw new AssertionError("Unexpected reread");
  }
 }
 static void switchAndInterrupt(int model)throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  ByteArrayOutputStream rx=new ByteArrayOutputStream();rx.write(s.identity);
  byte[] selected=s.settings.clone();selected[0]=2;
  byte[] levels=new byte[model==6?123:133];levels[model==6?96:104]=2;
  ByteArrayOutputStream changed=new ByteArrayOutputStream();changed.write(s.identity);
  transfer(changed,10,levels);
  Wire changedSlot=new Wire(changed.toByteArray());
  try(PaProtocol.Live live=new PaProtocol.Live(()->changedSlot,null)){
   try{live.edit(s,new PaEditor(s).mute(14,true),()->false);throw new AssertionError("Stale slot");}
   catch(PaProtocol.SlotChanged expected){}
   if(changedSlot.out.size()!=69)throw new AssertionError("Wrote to changed slot");
  }
  byte[] target=s.settings.clone();System.arraycopy(s.slots,32,target,2,32);
  selected=target.clone();selected[0]=2;
  int start=transfer(rx,10,target),select=64+(start-11)*5;
  int next=transfer(rx,start,selected);transfer(rx,next,s.slots);
  Wire w=new Wire(rx.toByteArray());
  PaProtocol.State result=PaProtocol.switchSlot(()->w,s,2,()->false);
  byte[] sent=w.out.toByteArray();
  int list=select+32+(next-start-1)*5;
  if(!Arrays.equals(result.settings,selected)||sent[33]!=0x41||sent[39]!=2||sent[select+1]!=0x45||sent[select+7]!=2||
     sent[list+1]!=0x43||sent.length!=list+37||w.in.available()!=0)throw new AssertionError("Unexpected slot traffic");
  rx.reset();rx.write(s.identity);rx.write(frame(10,model==6?123:133,model==6?96:104));
  rx.write(ack(8,12,0));
  Wire batch=new Wire(rx.toByteArray());
  int[] opens={0};
  try(PaProtocol.Live live=new PaProtocol.Live(()->{opens[0]++;return batch;},null)){
   live.poll(s);
   PaEditor.Batch edits=new PaEditor.Batch(s,true);
   for(int i=14;i<17;i++)edits.mute(i,!s.muted(i));
   try{live.edit(s,edits.finish(),()->false);throw new AssertionError("Partial commit");}
   catch(EOFException expected){}
   if(!live.consumePendingWrite()||live.consumePendingWrite())throw new AssertionError("Lost batch acknowledgement");
   if(opens[0]!=1||batch.out.size()!=69+64)throw new AssertionError("Wrong partial batch length");
  }
  System.out.println("PA"+model+" slot switch and interrupted batch OK");
 }
 static void lostSlotReply(int model)throws Exception{
  PaProtocol.State before=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  byte[] selected=before.settings.clone();
  selected[0]=2;
  ByteArrayOutputStream reply=new ByteArrayOutputStream();
  reply.write(before.identity);
  byte[] target=before.settings.clone();System.arraycopy(before.slots,32,target,2,32);
  selected=target.clone();selected[0]=2;
  int start=transfer(reply,10,target),select=64+(start-11)*5;
  int preflight=reply.size();
  int next=transfer(reply,start,selected);
  byte[] complete=reply.toByteArray();
  int listOffset=select+32+(next-start-1)*5;
  // No initial ACK, no final ACK, or no names after a successful selection.
  for(int received:new int[]{preflight,complete.length-5,complete.length}){
   Wire wire=new Wire(Arrays.copyOf(complete,received));
   int[] opens={0};
   try{
    PaProtocol.switchSlot(()->{opens[0]++;return wire;},before,2,()->false);
    throw new AssertionError("Unconfirmed selection accepted");
   }catch(PaProtocol.SlotChanged recovery){
    if(recovery.current!=null||!(recovery.getCause() instanceof EOFException))
     throw new AssertionError("Expected active preset recovery",recovery);
   }
   byte[] sent=wire.out.toByteArray();
   int expected=received==preflight?select+32:listOffset;
   if(received==complete.length)expected+=32;
   if(opens[0]!=1||sent.length!=expected||sent[33]!=0x41||sent[39]!=2||sent[select+1]!=0x45||sent[select+7]!=2||
      (received==complete.length&&sent[listOffset+1]!=0x43))throw new AssertionError("Unexpected selection retry");
  }
  if(!(Protocol.settingsSizeError(15117,15005,"unknown") instanceof Protocol.ProtectedPresetHint)
     ||!Protocol.settingsSizeError(15117,15031,"unknown").getMessage().equals("unknown"))
   throw new AssertionError("Wrong classic preset size hint");
  try{
   new PaProtocol.State(before.identity,Arrays.copyOf(selected,model==6?15163:17265),before.slots,new byte[0]);
   throw new AssertionError("Extended preset opened as normal");
  }catch(IOException ex){if(!(ex instanceof Protocol.ProtectedPresetHint)||!ex.getMessage().contains("зашифрован"))throw ex;}
  // Lengths from the KADSP slot simulator (ASW plus slot id). No protected content.
  ByteArrayOutputStream extended=new ByteArrayOutputStream();
  extended.write(before.identity);
  transfer(extended,10,Arrays.copyOf(selected,model==6?15163:17265));
  Wire unknown=new Wire(extended.toByteArray());
  int[] attempts={0};
  try{
   PaProtocol.switchSlot(()->{attempts[0]++;return unknown;},before,2,()->false);
   throw new AssertionError("Extended slot accepted as normal");
  }catch(PaProtocol.NotSent expected){if(!(expected.getCause() instanceof Protocol.ProtectedPresetHint))throw expected;}
  byte[] commands=unknown.out.toByteArray();
  if(attempts[0]!=1||commands.length!=64||commands[33]!=0x41||commands[39]!=2)
   throw new AssertionError("Unexpected commands after extended slot header");
  for(int off:new int[]{-1,-5,-4,-71,5,16,944,53,836,31,31+14*48+16,753,846+60}){
   byte[] malformed=target.clone();
   int at=before.gainTag(14)+off;
   if(off<0)malformed[off==-71?71:at]=2;
   else if(off==53||off==836)ByteBuffer.wrap(malformed).putDouble(at,Double.NaN);
   else if(off==31||off==31+14*48+16||off==753||off==846+60)malformed[at]^=0x40;
   else ByteBuffer.wrap(malformed).putInt(at,-1);
   ByteArrayOutputStream data=new ByteArrayOutputStream();data.write(before.identity);
   transfer(data,10,malformed);
   Wire invalid=new Wire(data.toByteArray());
   try{PaProtocol.switchSlot(()->invalid,before,2,()->false);throw new AssertionError("Accepted invalid field "+off);}
   catch(IOException rejected){if(rejected instanceof PaProtocol.SlotChanged||rejected instanceof EOFException)throw rejected;}
   if(invalid.out.size()!=select||invalid.out.toByteArray()[33]!=0x41)throw new AssertionError("Sent 0x45 on invalid preset "+off);
  }
  byte[] foreign=before.identity.clone();
  foreign[4]^=1;
  Wire refused=new Wire(foreign);
  try{
   PaProtocol.switchSlot(()->refused,before,2,()->false);
   throw new AssertionError("Foreign PA accepted");
  }catch(IOException failure){
   if(failure instanceof PaProtocol.SlotChanged||refused.out.size()!=32)
    throw new AssertionError("Recovery or selection before identity check",failure);
  }
 }
 static void manualReconnect(int model)throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  int pos=model==6?96:104,size=model==6?142:133;
  PaEditor.Change change=new PaEditor(s).mute(14,!s.muted(14));
  int[] attempts={0};
  try(PaProtocol.Live live=new PaProtocol.Live(()->{attempts[0]++;throw new IOException("Wi-Fi unavailable");},null)){
   try{live.edit(s,change,()->false);throw new AssertionError("Offline edit accepted");}
   catch(PaProtocol.NotSent expected){
    if(attempts[0]!=1)throw new AssertionError("Retried offline edit");
   }
  }
  for(boolean noInitialMeters:new boolean[]{false,true})for(int mode=0;mode<5;mode++){
   PaProtocol.State initial=noInitialMeters?new PaProtocol.State(s.identity,s.settings,s.slots,new byte[0]):s;
   ByteArrayOutputStream data=new ByteArrayOutputStream();
   data.write(s.identity);data.write(frame(10,pos+1,pos));
   byte[] snapshot=s.settings.clone();
   if(mode==1)snapshot[0]=(byte)(snapshot[0]==1?2:1);
   if(mode==2)snapshot[s.gainTag(14)+4]^=1;
   if(mode==4)snapshot=new PaEditor(initial).mute(15,!initial.muted(15)).data;
   int seq=transfer(data,12,snapshot);
   if(mode==3)data.reset();
   if(mode==3){data.write(s.identity);data.write(frame(10,pos+1,pos));}
   if(mode==0){data.write(ack(8,seq,0));data.write(ack(8,seq+1,0));}
   Wire wire=new Wire(data.toByteArray());
   int[] calls={0};
   Protocol.Connect connect=new Protocol.Connect(){
    public Socket open()throws IOException{
     if(!noInitialMeters)throw new AssertionError("Unexpected background connection");
     ByteArrayOutputStream first=new ByteArrayOutputStream();
     first.write(s.identity);
     try{first.write(frame(10,pos+1,pos));}catch(Exception e){throw new IOException(e);}
     return new Wire(first.toByteArray());
    }
    public Socket openForEdit(){calls[0]++;return wire;}
   };
   try(PaProtocol.Live live=new PaProtocol.Live(connect,null)){
    try{
     if(noInitialMeters){
      if(live.poll(initial).length!=0)throw new AssertionError("Unexpected slot");
      try{live.poll(initial);throw new AssertionError("Expected disconnect");}catch(EOFException expected){}
     }
     PaProtocol.State edited=live.edit(initial,new PaEditor(initial).mute(14,!s.muted(14)),()->false);
     if(mode!=0)throw new AssertionError("Unconfirmed slot or changed map");
     int length=wire.out.size();
     live.edit(edited,new PaEditor(edited).mute(14,s.muted(14)),()->false);
     if(wire.out.size()!=length+32)throw new AssertionError("Repeated snapshot");
    }catch(PaProtocol.SlotChanged changed){
     if((mode!=1&&mode!=4)||changed.current==null||!Arrays.equals(changed.current.settings,snapshot))throw changed;
    }catch(PaProtocol.NotSent blocked){
     if(mode!=3)throw blocked;
    }catch(IOException invalid){
     if(mode!=2)throw invalid;
    }
    if(live.consumePendingWrite())throw new AssertionError("Unexpected write recovery");
    byte[] sent=wire.out.toByteArray();
    if(calls[0]!=1||sent[70]!=0x41)throw new AssertionError("Missing recovery snapshot");
    int expected=69+32+(mode==3?0:(seq-13)*5)+(mode==0?64:0);
    if(sent.length!=expected)throw new AssertionError("Unexpected traffic "+sent.length+" vs "+expected);
   }
  }
  for(int mode=0;mode<3;mode++){
   ByteArrayOutputStream data=new ByteArrayOutputStream();
   byte[] id=s.identity.clone(),snapshot=s.settings.clone();
   snapshot[0]=(byte)(snapshot[0]==1?2:1);
   if(mode==1)id[4]^=1;
   if(mode==2)snapshot[s.gainTag(14)+4]^=1;
   data.write(id);
   int seq=transfer(data,10,snapshot);
   Wire wire=new Wire(data.toByteArray());
   int[] calls={0};
   try{
    PaProtocol.State actual=PaProtocol.refreshActive(()->{calls[0]++;return wire;},s);
    if(mode!=0||!Arrays.equals(actual.settings,snapshot))throw new AssertionError("Invalid PA refresh");
   }catch(IOException invalid){if(mode==0)throw invalid;}
   if(calls[0]!=1||wire.out.size()!=(mode==1?32:64+5*(seq-11)))throw new AssertionError("Repeated read or possible replay");
  }
  // Connection time is separate from the shared identity + meter deadline.
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
      Socket client=new Socket(server.getInetAddress(),server.getLocalPort());
      Socket peer=server.accept()){
   Protocol.Connect delayed=new Protocol.Connect(){
    public Socket open(){throw new AssertionError("Wrong connect path");}
    public Socket openForEdit()throws IOException{
     try{Thread.sleep(340);}catch(InterruptedException e){throw new IOException(e);}
     return client;
    }
   };
   peer.setSoTimeout(3000);
   java.util.concurrent.FutureTask<Void> dsp=new java.util.concurrent.FutureTask<>(()->{
    DataInputStream in=new DataInputStream(peer.getInputStream());
    OutputStream out=peer.getOutputStream();
    in.readFully(new byte[32]);Thread.sleep(739);out.write(s.identity);
    in.readFully(new byte[32]);out.write(frame(10,size,pos));
    in.readFully(new byte[5]);byte[] cmd=new byte[32];in.readFully(cmd);
    if(cmd[1]!=0x20)throw new AssertionError("Wrong command");
    out.write(ack(8,12,0));return null;
   });
   new Thread(dsp).start();
   try(PaProtocol.Live live=new PaProtocol.Live(delayed,null)){
    live.edit(s,change,()->false);dsp.get();
   }
   if(peer.getInputStream().read()!=-1)throw new AssertionError("Repeated write");
  }
 }
 static void protectedExit(int model)throws Exception{
  PaProtocol.State state=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  byte[] id=state.identity.clone();
  if(Protocol.le(id,4)==0)id[4]=1;
  byte[] names=state.slots.clone(), preset=state.settings.clone();
  System.arraycopy(preset,2,names,32,32);
  String title=PaProtocol.name(names,32);
  for(String mode:new String[]{"list","ok","cancel","protected","lost","changed","map","gain","eq","hpf","lpf","source","mute","polarity","mismatch"}){
   ByteArrayOutputStream rx=new ByteArrayOutputStream();
   byte[] replyId=id.clone();
   if(mode.equals("changed"))replyId[4]^=1;
   rx.write(replyId);
   int seq=transfer(rx,10,names);
   byte[] data=preset.clone();
   if(mode.equals("protected"))data=Arrays.copyOf(data,model==6?15163:17265);
   if(mode.equals("map"))data[34]^=1;
   if(mode.equals("gain"))ByteBuffer.wrap(data).putInt(state.gainTag(14)+5,-1);
   if(mode.equals("source"))data[71]=2;
   if(mode.equals("mute"))data[state.gainTag(14)-5]=2;
   if(mode.equals("polarity"))data[state.gainTag(14)-1]=2;
   if(mode.equals("eq"))data[state.gainTag(14)+31]^=0x40;
   if(mode.equals("hpf"))data[state.gainTag(14)+753]^=0x40;
   if(mode.equals("lpf"))data[state.gainTag(14)+846+60]^=0x40;
   seq=transfer(rx,seq,data);
   if(mode.equals("mismatch"))data[2]^=1;
   if(!mode.equals("lost")){data[0]=2;transfer(rx,seq,data);}
   Wire wire=new Wire(rx.toByteArray());
   int[] opens={0};
   Protocol.Connect con=()->{opens[0]++;return wire;};
   try{
    if(mode.equals("list")){
     if(!Protocol.protectedMenu(con,id,null)[1].equals(title))throw new AssertionError("Wrong list");
    }else{
     Protocol.protectedAccess(con,id,2,title,null,()->mode.equals("cancel"));
     if(!mode.equals("ok"))throw new AssertionError("Unexpected success "+mode);
    }
   }catch(IOException ex){
    if(mode.equals("ok")||mode.equals("list")||mode.equals("protected")&&!(ex instanceof Protocol.ProtectedPresetHint))throw ex;
   }
   int count=0;
   byte[] sent=wire.out.toByteArray();
   for(int k=0;k<sent.length;){
    if(sent[k]==(byte)174){k+=5;continue;}
    if(sent[k]!=123)throw new AssertionError("Bad request");
    int op=sent[k+1]&255;
    if(op==0x45)count++;
    else if(op!=0x30&&op!=0x41&&op!=0x43)throw new AssertionError("Unexpected write");
    k+=32;
   }
   if(opens[0]!=1||count!=(mode.equals("ok")||mode.equals("lost")||mode.equals("mismatch")?1:0))throw new AssertionError(mode);
  }
 }
 static void classicExit(boolean c8)throws Exception{
  DemoDevice demo=c8?new DemoDevice(new FileInputStream("app/src/main/assets/demo/c8-addresses.txt")):new DemoDevice();
  Protocol.SessionIdentity guard=new Protocol.SessionIdentity();
  Protocol.Connect con=guard.bind(demo::open);
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(con,null,true)){live.snapshot();}
  String[] names=Protocol.protectedMenu(con,guard.snapshot(),null);
  try{Protocol.protectedAccess(con,guard.snapshot(),2,names[1],null,()->true);throw new AssertionError("cancel");}
  catch(IOException expected){}
  Protocol.protectedAccess(con,guard.snapshot(),2,names[1],null,()->false);
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(con,null,true)){
   if(Protocol.activeSlot(live.snapshot())!=2)throw new AssertionError("classic switch");
  }
 }
 public static void main(String[] args)throws Exception{
  protectedExit(6);protectedExit(8);classicExit(false);classicExit(true);
  retryExtended(6);retryExtended(8);
  optionalTelemetry(6);optionalTelemetry(8);
  switchAndInterrupt(6);switchAndInterrupt(8);
  for(int model:new int[]{6,8}){
    lostSlotReply(model);
   manualReconnect(model);
   writeAck(model,true);
   writeAck(model,false);
  }
  restartInitialRead();
  interruptedReadAndAck();
  feedbackAndSchedule();
  checkSlotsAndTimeout();
  for(int size:new int[]{123,125,138,142,161})test(6,size,9,true);
  test(8,133,9,true);test(8,133,7,true);test(6,123,8,false);
  System.out.println("PA meter lengths and filter acknowledgements OK");
 }
}
