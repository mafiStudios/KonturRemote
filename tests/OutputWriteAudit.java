package local.kontur.remote;
import java.io.*;import java.net.Socket;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.util.*;
public class OutputWriteAudit{
 static final HexFormat H=HexFormat.of();
 static void require(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
 static void exact(String hex,byte[] actual){require(Arrays.equals(H.parseHex(hex),actual),"packet mismatch: "+Protocol.hex(actual));}
 static final class Session extends Socket{final ByteArrayInputStream input;final ByteArrayOutputStream output=new ByteArrayOutputStream();int lastTimeout;Session(byte[] b){input=new ByteArrayInputStream(b);}@Override public InputStream getInputStream(){return input;}@Override public OutputStream getOutputStream(){return output;}@Override public void setSoTimeout(int timeout){lastTimeout=timeout;}}
 static byte[] model(){return DiagnosticsTest.model();}
 static byte[] status()throws IOException{byte[] b=new byte[108];long c=Protocol.crc(b,4);for(int i=0;i<4;i++)b[i]=(byte)(c>>>(8*i));return b;}
 static byte[] settingsResponse(byte[] snapshot)throws IOException{ByteArrayOutputStream bytes=new ByteArrayOutputStream();bytes.write(new byte[]{(byte)0x9d,0x3a,0,0});for(int i=0;i<30;i++){int n=Math.min(506,snapshot.length-i*506);byte[] b=new byte[n+6];b[4]=(byte)i;System.arraycopy(snapshot,i*506,b,6,n);long crc=Protocol.crc(b,4);for(int j=0;j<4;j++)b[j]=(byte)(crc>>>(8*j));bytes.write(b);}return bytes.toByteArray();}
 static Session writeSession(byte[] snapshot,byte[] reply)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(model());b.write(settingsResponse(snapshot));b.write(status());b.write(reply);return new Session(b.toByteArray());}
 static void readQueue(Queue<Session> q,byte[] snapshot)throws IOException{q.add(new Session(model()));q.add(new Session(settingsResponse(snapshot)));}
 static byte[] snapshot(String file)throws Exception{ByteArrayOutputStream bytes=new ByteArrayOutputStream();int n=0;for(String line:Files.readAllLines(Path.of(file))){String[] a=line.trim().split("\\s+");if(a.length!=2)continue;byte[] p=H.parseHex(a[1]);if(p.length!=512&&p.length!=337)continue;if((p[4]&255)!=n||p[5]!=0)continue;Protocol.check(p);bytes.write(p,6,p.length-6);if(++n==30)break;}require(n==30&&bytes.size()==15005,"snapshot fixture incomplete");return bytes.toByteArray();}
 static byte[] applyFilter(byte[] orig,byte[] p,int c,boolean hp){byte[] b=orig.clone();int o=OutputControl.offset(c,hp);for(int i=0;i<4;i++)System.arraycopy(p,10+30*i,b,o+2+20*i,20);System.arraycopy(p,128,b,o+82,11);return b;}
 static void assertSessionPrefix(Session s,byte[] tail)throws IOException{byte[] sent=s.output.toByteArray();exact("7b3032beecaf0000000000000000000000000000000000000000000000000000",Arrays.copyOfRange(sent,0,32));exact("7b4132beecaf0000000000000000000000000000000000000000000000000000",Arrays.copyOfRange(sent,32,64));for(int i=64;i<95;i++)require(sent[i]==1,"missing settings ACK at "+i);exact("7b24b03a32790043030000000000000000000000000000000000000000000000",Arrays.copyOfRange(sent,95,127));require(sent.length==127+tail.length,"unexpected write-session length "+sent.length);require(Arrays.equals(Arrays.copyOfRange(sent,127,sent.length),tail),"write packet sequence mismatch");}
 interface Op{byte[] run(Protocol.Connect connect)throws IOException;}
 static void exchange(byte[] before,byte[] after,byte[] header,byte[] packet,byte[] reply,boolean success,Op op)throws Exception{Queue<Session> q=new ArrayDeque<>();Session write=writeSession(before,reply);q.add(write);readQueue(q,after);try{byte[] actual=op.run(()->{if(q.isEmpty())throw new AssertionError("unexpected connect");return q.remove();});require(success&&Arrays.equals(actual,after),"false success or wrong snapshot");}catch(IOException expected){require(!success,"write failed: "+expected);}ByteArrayOutputStream wire=new ByteArrayOutputStream();wire.write(header);wire.write(packet);assertSessionPrefix(write,wire.toByteArray());require(q.isEmpty(),"incomplete readback");}
 static Session presetList(String[] names)throws IOException{
  byte[] reply=new byte[326];
  for(int i=0;i<names.length;i++){
   byte[] name=names[i].getBytes(StandardCharsets.US_ASCII);
   System.arraycopy(name,0,reply,6+i*32,name.length);
  }
  long crc=Protocol.crc(reply,4);
  for(int i=0;i<4;i++)reply[i]=(byte)(crc>>>(8*i));
  ByteArrayOutputStream wire=new ByteArrayOutputStream();
  wire.write(1);wire.write(reply);
  return new Session(wire.toByteArray());
 }
 static void testPresetManagement(byte[] active)throws Exception{
  String[] names=new String[10];
  ByteArrayOutputStream replies=new ByteArrayOutputStream(),sent=new ByteArrayOutputStream();
  for(int i=0;i<names.length;i++){
   names[i]="Preset "+(i+1);
   byte[] snapshot=active.clone();
   Arrays.fill(snapshot,2,34,(byte)0);
   byte[] name=names[i].getBytes(StandardCharsets.US_ASCII);
   System.arraycopy(name,0,snapshot,2,name.length);
   replies.write(settingsResponse(snapshot));
   sent.write(Protocol.frame(0x41,new byte[]{(byte)(i+1),0}));
   for(int ack=0;ack<31;ack++)sent.write(1);
  }
  Session export=writeSession(active,replies.toByteArray());
  Queue<Session> sessions=new ArrayDeque<>();
  sessions.add(presetList(names));sessions.add(export);sessions.add(presetList(names));
  byte[] file=Protocol.exportPresets(sessions::remove,active,null);
  require(sessions.isEmpty(),"archive confirmation missing");
  assertSessionPrefix(export,sent.toByteArray());
  byte[][] archive=PresetArchive.read(new ByteArrayInputStream(file));
  for(int i=0;i<10;i++)require(Protocol.activeSlot(archive[i])==i+1&&Snapshot.name(archive[i],2,32).equals(names[i]),"wrong archive record "+i);
  exact("7b44436a11372000000001000000000000000000000000000000000000000000",Protocol.presetNameHeader(1));
  exact("3c4c41ca3120eff0e5f1e5f2000000000000000000000000000000000000000000000000",Protocol.presetNamePacket("1 пресет"));
  String[] updated=names.clone();updated[2]="New name";
  Session rename=writeSession(active,new byte[]{1,1});
  sessions.add(presetList(names));sessions.add(rename);sessions.add(presetList(updated));
  require(Arrays.equals(Protocol.renamePreset(sessions::remove,active,names,3,"New name",null),updated),"name not confirmed");
  require(sessions.isEmpty(),"name verification missing");
  sent.reset();sent.write(Protocol.presetNameHeader(3));sent.write(Protocol.presetNamePacket("New name"));
  assertSessionPrefix(rename,sent.toByteArray());
 }
 static void testPresetRestore(byte[] active)throws Exception{
  exact("7b400f6e95a09f3a000002000000000000000000000000000000000000000000",Protocol.storedPresetHeader(2));
  byte[] replacement=active.clone();
  Arrays.fill(replacement,2,34,(byte)0);
  replacement[2]='X';
  ByteArrayOutputStream responses=new ByteArrayOutputStream();
  responses.write(settingsResponse(active));
  for(int i=0;i<31;i++)responses.write(1);
  Session write=writeSession(active,responses.toByteArray());
  Session check=writeSession(active,settingsResponse(replacement));
  Queue<Session> sessions=new ArrayDeque<>(Arrays.asList(write,check));
  Path folder=Files.createTempDirectory("kontur-preset");
  try{
   byte[] result=Protocol.restorePreset(sessions::remove,active,2,Snapshot.name(active,2,32),replacement,folder.toFile(),null);
   require(Arrays.equals(result,replacement),"restored slot readback");
   require(sessions.isEmpty(),"restore verification missing");
   byte[] sent=write.output.toByteArray();
   exact("7b415df5a6ba0200000000000000000000000000000000000000000000000000",Arrays.copyOfRange(sent,127,159));
   exact("7b400f6e95a09f3a000002000000000000000000000000000000000000000000",Arrays.copyOfRange(sent,190,222));
   ByteArrayOutputStream payload=new ByteArrayOutputStream();
   int offset=222;
   for(int block=0;block<30;block++){
    int size=block==29?339:512;
    byte[] packet=Arrays.copyOfRange(sent,offset,offset+size);
    Protocol.check(packet);
    require(packet[4]==block&&packet[5]==0,"wrong restore block number");
    payload.write(packet,6,packet.length-6);
    offset+=size;
   }
   byte[] stored=payload.toByteArray();
   require(offset==sent.length&&Protocol.le(stored,0)==15007,"wrong restore length");
   require(Arrays.equals(Arrays.copyOfRange(stored,4,stored.length),Arrays.copyOfRange(replacement,2,replacement.length)),"restore payload mismatch");
   try(java.util.stream.Stream<Path> files=Files.list(folder)){
    Path file=files.findFirst().orElseThrow();
    require(Arrays.equals(Files.readAllBytes(file),Arrays.copyOfRange(active,2,active.length)),"missing prior slot backup");
   }
  }finally{
   try(java.util.stream.Stream<Path> files=Files.list(folder)){
    for(Path file:files.toList())Files.delete(file);
   }
   Files.delete(folder);
  }
 }
 static void testActiveRestore(byte[] active)throws Exception{
  exact("7b488fa7c58e9f3a000000000000000000000000000000000000000000000000",Protocol.activePresetHeader());
  byte[] replacement=active.clone();
  Arrays.fill(replacement,2,34,(byte)0);
  replacement[2]='Y';
  byte[] acks=new byte[31];
  Arrays.fill(acks,(byte)1);
  Session write=writeSession(active,acks);
  Queue<Session> sessions=new ArrayDeque<>();
  sessions.add(write);readQueue(sessions,replacement);
  Path folder=Files.createTempDirectory("kontur-active");
  try{
   byte[] result=Protocol.restoreActivePreset(sessions::remove,active,replacement,folder.toFile(),null);
   require(Arrays.equals(result,replacement)&&sessions.isEmpty(),"active preset readback");
   byte[] sent=write.output.toByteArray();
   exact("7b488fa7c58e9f3a000000000000000000000000000000000000000000000000",Arrays.copyOfRange(sent,127,159));
   ByteArrayOutputStream body=new ByteArrayOutputStream();
   int offset=159;
   for(int block=0;block<30;block++){
    int size=block==29?339:512;
    byte[] packet=Arrays.copyOfRange(sent,offset,offset+size);
    Protocol.check(packet);
    require(packet[4]==block&&packet[5]==0,"active restore block number");
    body.write(packet,6,packet.length-6);
    offset+=size;
   }
   byte[] payload=body.toByteArray();
   require(offset==sent.length&&Protocol.le(payload,0)==15007,"active restore length");
   require(Arrays.equals(Arrays.copyOfRange(payload,4,payload.length),Arrays.copyOfRange(replacement,2,replacement.length)),"active restore payload");
   try(java.util.stream.Stream<Path> files=Files.list(folder)){
    Path backup=files.findFirst().orElseThrow();
    require(backup.getFileName().toString().startsWith("Kontur-active-"),"active backup name");
    require(Arrays.equals(Files.readAllBytes(backup),Arrays.copyOfRange(active,2,active.length)),"active backup content");
   }
   Session stale=writeSession(replacement,new byte[0]);
   try{
    Protocol.restoreActivePreset(()->stale,active,replacement,folder.toFile(),null);
    throw new AssertionError("stale active snapshot accepted");
   }catch(IOException expected){
    assertSessionPrefix(stale,new byte[0]);
   }
  }finally{
   try(java.util.stream.Stream<Path> files=Files.list(folder)){
    for(Path file:files.toList())Files.delete(file);
   }
   Files.delete(folder);
  }
 }
 static void checkChannelWrites(byte[] original)throws Exception{
  int peqCases=0;
  for(int channel=0;channel<16;channel++){
   final int index=channel;
   int count=channel<8?10:15;
   int firstRecord=channel<8?152+558*channel:4636+1279*(channel-8);
   int firstAddress=channel<8?0x0050+50*channel:0x04fd-75*(channel-8);
   require(Snapshot.channels(original)[channel].eqBands.length==count,"PEQ band count "+channel);
   for(int band=1;band<=count;band++){
    final int number=band;
    int offset=firstRecord+48*(band-1);
    byte[] before=original.clone();
    // Normalize only the mode flags to the captured editable PEQ mode.
    before[offset+22]=0;before[offset+23]=0;
    require(Snapshot.supportsLivePeq(channel,Snapshot.channels(before)[channel].eqBands[band-1]),"editable PEQ mode");
    double hz=502+band*31,q=1.125,db=-2.25;
    byte[] packet=channel<8?PeqPreview.inputPayload(channel,band,hz,q,db):PeqPreview.payload(channel-7,band,hz,q,db,0,0);
    Protocol.check(packet);
    require(((packet[4]&255)|((packet[5]&255)<<8))==offset,"PEQ wire offset");
    require(Snapshot.id(packet,32)==firstAddress+5*(band-1),"PEQ wire address");
    byte[] after=before.clone();
    System.arraycopy(packet,10,after,offset+2,20);
    System.arraycopy(packet,38,after,offset+22,26);
    exchange(before,after,PeqPreview.header(),packet,new byte[]{1,1},true,
     c->Protocol.setVerifiedPeq(c,before,index,number,hz,q,db,null));
    peqCases++;
   }
  }
  for(int channel:new int[]{0,8,9,10,11,12,13,14,15}){
   final int index=channel;
   int offset=channel==0?121:4605+1279*(channel-8);
   for(boolean inverted:new boolean[]{false,true}){
    for(int value=0;value<=1;value++){
     final int submitted=value;
     byte[] before=original.clone();
     before[offset]=(byte)(value==1?0:inverted?255:1);
     before[offset+4]=(byte)(inverted?1:0);
     byte[] after=before.clone();
     after[offset]=(byte)(value==0?0:inverted?255:1);
     byte[] packet;
     if(inverted)packet=Protocol.polarityPacket(channel,value==0,true,0x0a);
     else if(channel==0)packet=WritePreview.raw(WritePreview.Parameter.IN1_MUTE,0x10,(long)value<<24);
     else packet=OutputControl.mute(channel,value);
     require(Snapshot.channels(after)[channel].isMuted()==(value==0),"Mute state from snapshot");
     exchange(before,after,new byte[0],packet,new byte[]{1,10},true,
      c->Protocol.setVerifiedMute(c,before,index,submitted,null));
    }
   }
  }
  for(int channel=8;channel<16;channel++){
   final int index=channel;
   int start=5582+1279*(channel-8);
   Protocol.CompressorSettings profile=new Protocol.CompressorSettings(-12.5,4,10);
   byte[] packet=Protocol.compressorPacket(original,channel,profile);
   require(((packet[4]&255)|((packet[5]&255)<<8))==start+1,"compressor wire offset");
   require(Snapshot.id(packet,8)==0x0550+57*(channel-8),"compressor wire address");
   byte[] actual=original.clone();
   System.arraycopy(packet,7,actual,start,240);
   Protocol.CompressorSettings read=Protocol.compressorSettings(actual,channel);
   require(read!=null&&read.threshold==profile.threshold&&read.ratio==profile.ratio&&read.knee==profile.knee,"compressor readback values");
   exchange(original,actual,Protocol.compressorHeader(),packet,new byte[]{1,1},true,
    c->Protocol.setVerifiedCompressor(c,original,index,profile,null));
   byte[] unrelated=actual.clone();unrelated[100]^=1;
   exchange(original,unrelated,Protocol.compressorHeader(),packet,new byte[]{1,1},false,
    c->Protocol.setVerifiedCompressor(c,original,index,profile,null));
  }
  require(peqCases==200,"unexpected number of PEQ cases");
  System.out.println("PASS: 200 PEQ positions, 36 Mute cases and compressor readback on all eight outputs");
 }
 static void checkMetersAndOptionalAck(byte[] original)throws Exception{
  String statusCommand="7b24b03a32790043030000000000000000000000000000000000000000000000";
  byte[] captured=H.parseHex("3d76dc120000c0f00000d0b10000188b000000000000000000000001000000010000000100000000000000000000023d000001d90000963800009e0f000000000000351f00000000000000000100000001000000010000000100000001000000010000000100000001000000");
  Protocol.MeterReading actual=Protocol.MeterReading.decode(captured);
  require(actual.levels.length==18&&actual.compression.length==8,"meter channel counts");
  require(Math.abs(actual.levels[0]-(-26.511))<0.03,"captured IN1 RMS");
  require(Math.abs(actual.levels[10]-(-65.221))<0.1,"captured OUT3 RMS");
  require(actual.levels[17]==Double.NEGATIVE_INFINITY&&actual.compression[0]==0,"silence and no compression");

  byte[] next=status();
  java.nio.ByteBuffer words=java.nio.ByteBuffer.wrap(next);
  words.putInt(4+7*4,1677722);words.putInt(4+17*4,167772);
  words.putInt(76,8388608);
  long checksum=Protocol.crc(next,4);
  for(int i=0;i<4;i++)next[i]=(byte)(checksum>>>(i*8));
  ByteArrayOutputStream responses=new ByteArrayOutputStream();
  responses.write(model());responses.write(captured);responses.write(next);
  Session socket=new Session(responses.toByteArray());
  try(Protocol.MeterSession meter=new Protocol.MeterSession(()->socket)){
   require(meter.poll().levels[0]==actual.levels[0],"first poll");
   Protocol.MeterReading second=meter.poll();
   require(Math.abs(second.levels[7]-4.11)<0.001,"IN8 mapping");
   require(Math.abs(second.levels[17]-(-15.89))<0.001,"OUT10 mapping");
   require(Math.abs(second.compression[0]-6.0206)<0.001,"gain reduction");
  }
  exact("7b3032beecaf0000000000000000000000000000000000000000000000000000"+statusCommand+statusCommand,socket.output.toByteArray());
  next[20]^=1;
  try{
   Protocol.MeterReading.decode(next);
   throw new AssertionError("corrupt meter response accepted");
  }catch(IOException expected){require(expected.getMessage().contains("CRC"),"unexpected meter error");}

  byte[] before=original.clone();before[4605]=0;before[4609]=0;
  byte[] after=before.clone();after[4605]=1;
  Session noAck=writeSession(before,new byte[0]);
  Queue<Session> sessions=new ArrayDeque<>();sessions.add(noAck);readQueue(sessions,after);
  byte[] verified=Protocol.setVerifiedMute(sessions::remove,before,8,1,null);
  require(Arrays.equals(verified,after)&&sessions.isEmpty(),"missing optional ACK must use independent readback");
  require(noAck.lastTimeout>0&&noAck.lastTimeout<=400,"optional ACK timeout exceeds 400 ms");
  assertSessionPrefix(noAck,OutputControl.mute(8,1));
  System.out.println("PASS: captured RMS telemetry, polling, CRC, and bounded optional ACK with independent readback");
 }
 private static void checkGuardedIdentity()throws Exception{
  for(boolean c8:new boolean[]{false,true}){
   byte[] original=model();
   if(c8)original[42]='C';
   Protocol.SessionIdentity identity=new Protocol.SessionIdentity();
   identity.accept(original);
   for(int offset:new int[]{20,24}){
    byte[] changed=original.clone();
    changed[offset]^=1;
    Session wire=new Session(changed);
    Protocol.Connect guarded=Protocol.guardOpen(identity.bind(()->wire),()->false,"cancelled");
    Protocol.Connect checked=Protocol.forDevice(guarded,c8,Protocol.le(original,4),Protocol.firmwareVersion(original));
    checked.verifyIdentity(original);
    try{
     Protocol.switchPreset(checked,new byte[Protocol.SIZE],1,c8,null);
     throw new AssertionError("Changed identity accepted");
    }catch(IOException expected){
     require(Arrays.equals(wire.output.toByteArray(),Protocol.frame(0x30,new byte[0])),
      "FW or ADAU change must stop after identification");
    }
   }
  }
 }

 private static void checkLiveSessionFailure(byte[] baseline)throws Exception{
  byte[] before=baseline.clone();
  before[Snapshot.muteOffset(0)]=1;
  before[Snapshot.muteOffset(0)+4]=0;
  for(int mode=0;mode<3;mode++){
   byte[] id=model();
   Session idWire=new Session(id),dataWire=new Session(mode==1?new byte[0]:settingsResponse(before));
   int[] opens={0};
   try{
    byte[] actual=Protocol.readSplitRecovery(()->{
     if(++opens[0]>2)throw new AssertionError("Repeated read");
     return opens[0]==1?idWire:dataWire;
    },null,false,Protocol.le(id,4)+(mode==2?1:0),Protocol.firmwareVersion(id));
    require(mode==0&&Arrays.equals(actual,before),"Wrong fallback state");
   }catch(IOException ex){if(mode==0)throw ex;}
   require(opens[0]==(mode==2?1:2)&&idWire.output.size()==32,"Wrong split connection count");
   if(mode!=2)require(dataWire.output.toByteArray()[1]==0x41&&dataWire.output.size()<=63,"Unexpected fallback traffic");
  }
  for(int mode=0;mode<2;mode++){
   byte[] id=model(),duplicate=id.clone();
   if(mode==1)duplicate[4]^=1;
   ByteArrayOutputStream data=new ByteArrayOutputStream();
   data.write(id);data.write(duplicate);data.write(settingsResponse(before));
   Session channel=new Session(data.toByteArray());
   try(Protocol.LiveChannels restored=new Protocol.LiveChannels(()->channel,null,before,false,Protocol.le(id,4),Protocol.firmwareVersion(id))){
    try{
     if(restored.checkReopened(true,null)!=null||mode!=0)throw new AssertionError("Wrong identity handling");
    }catch(IOException mismatch){if(mode==0)throw mismatch;}
    require(!restored.payloadAttempted(),"Identity check must not write");
   }
  }
  for(byte[] reply:new byte[][]{new byte[0],new byte[]{1,0x33}}){
   Session wire=writeSession(before,reply);
   try(Protocol.LiveChannels live=new Protocol.LiveChannels(()->wire,null)){
    Protocol.ChannelChanges edits=live.edit();
    edits.mute(0,true);
    edits.gain(0,5);
    try{live.apply(edits);throw new AssertionError("unconfirmed write reported as successful");}
    catch(IOException expected){}
    try{live.snapshot();throw new AssertionError("stale snapshot delivered as confirmed");}
    catch(IOException expected){}
    require(live.payloadAttempted(),"Missing ACK must trigger read-only recovery");
    require(wire.isClosed(),"uncertain stream must be closed");
    assertSessionPrefix(wire,Protocol.mutePacket(0,0,0x0a));
   }
  }
 }

 static void disconnectCancelsBatch(byte[] original)throws Exception{
  byte[] base=original.clone();
  base[Snapshot.muteOffset(0)]=1;
  base[Snapshot.muteOffset(0)+4]=0;
  Session interrupted=writeSession(base,new byte[]{1,10});
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(()->interrupted,null)){
   Protocol.ChannelChanges edits=live.edit();
   edits.mute(0,true);
   edits.gain(0,5);
   require(edits.isBatch(),"two packets must be recognized as a batch");
   java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
   try{live.apply(edits,()->checks.getAndIncrement()>0);throw new AssertionError("cancelled batch reported successful");}
   catch(IOException expected){require(interrupted.isClosed(),"cancelled stream must close");}
   assertSessionPrefix(interrupted,Protocol.mutePacket(0,0,10));
  }
 }

 static void c8UsesSnapshotAddress(byte[] original,Path addressFixture)throws Exception{
  byte[] model=model();
  model[42]='C';
  model[4]=1;
  require("KonturAudio C8".equals(Protocol.identificationModel(model)),"C8 identification fixture");
  byte[] before=original.clone();
  for(String line:Files.readAllLines(addressFixture)){
   if(line.startsWith("#"))continue;
   String[] fields=line.split(" ");
   putAddress(before,Integer.parseInt(fields[0]),Integer.parseInt(fields[1],16));
  }
  int mute=Snapshot.muteOffset(8);
  before[mute]=1;before[mute+4]=0;
  byte[] after=before.clone();after[mute]=0;
  assertUnsafePresetNeverActivates(original,model(),false);
  assertUnsafePresetNeverActivates(before,model,true);
  ByteArrayOutputStream responses=new ByteArrayOutputStream();
  responses.write(model);responses.write(settingsResponse(before));responses.write(status());responses.write(new byte[]{1,10});
  Session write=new Session(responses.toByteArray());
  Queue<Session> sessions=new ArrayDeque<>(Arrays.asList(write,new Session(model),new Session(settingsResponse(after))));
  require(Arrays.equals(after,Protocol.applyC8Changes(sessions::remove,before,ch->ch.mute(8,true),null)),"C8 readback");
  require(sessions.isEmpty()&&write.isClosed(),"C8 session left open");
  byte[] request=write.output.toByteArray();
  require(request.length==159&&request[128]==0x29&&Snapshot.id(request,139)==0x4535,"C8 must write to its approved snapshot address");
  responses.reset();
  responses.write(model);responses.write(settingsResponse(before));responses.write(status());responses.write(new byte[]{1,11});
  Session rejected=new Session(responses.toByteArray());
  sessions.add(rejected);
  try{
   Protocol.applyC8Changes(sessions::remove,before,ch->{ch.mute(8,true);ch.gain(8,-5);},null);
   throw new AssertionError("C8 write with wrong ACK was accepted");
  }catch(Protocol.C8WriteFailure expected){
   require(rejected.isClosed()&&rejected.output.size()==159&&sessions.isEmpty(),"C8 must stop after the first rejected packet");
   responses.reset();
   responses.write(model);responses.write(settingsResponse(before));responses.write(status());
   Session verifyOnly=new Session(responses.toByteArray());
   Protocol.C8Recovery result=Protocol.recoverC8(()->verifyOnly,expected,true,null,()->false);
   require(Arrays.equals(result.observed,before)&&!result.complete&&result.remaining!=null,"missing ACK needs explicit retry");
   require(verifyOnly.output.size()==127,"a sent payload must not be repeated automatically");
  }
  byte[] selected=before.clone();
  int slot=Protocol.activeSlot(before)==2?3:2;
  selected[0]=(byte)slot;selected[1]=0;
  responses.reset();
  responses.write(model);responses.write(settingsResponse(before));responses.write(status());
  responses.write(settingsResponse(before));
  responses.write(settingsResponse(selected));
  Session switching=new Session(responses.toByteArray());
  require(Arrays.equals(selected,Protocol.switchPreset(()->switching,before,slot,true,null)),"C8 preset switch");
  require(switching.isClosed(),"C8 preset socket left open");
  Session cancelled=new Session(responses.toByteArray());
  try{
   Protocol.switchPreset(()->cancelled,before,slot,true,null,()->true);
   throw new AssertionError("cancelled C8 preset was activated");
  }catch(IOException expected){
   require(cancelled.isClosed()&&cancelled.output.size()==190,"cancelled preset sent activation or left socket open");
  }
  byte[] presetBlock=new byte[326];
  byte[] name="Preset 1".getBytes(StandardCharsets.US_ASCII);
  System.arraycopy(name,0,presetBlock,6,name.length);
  long crc=Protocol.crc(presetBlock,4);
  for(int i=0;i<4;i++)presetBlock[i]=(byte)(crc>>>(8*i));
  responses.reset();
  responses.write(model);responses.write(new byte[]{64,1,0,0});responses.write(presetBlock);
  Session listing=new Session(responses.toByteArray());
  String[] names=Protocol.readC8PresetNames(()->listing,null);
  require(names.length==10&&names[0].equals("Preset 1")&&names[9].isEmpty(),"C8 preset names");
  byte[] listed=listing.output.toByteArray();
  require(listed.length==66&&listed[33]==0x43&&listed[64]==1&&listed[65]==1,"C8 block list handshake");
  responses.reset();
  responses.write(model);responses.write(1);responses.write(presetBlock);
  Session readyListing=new Session(responses.toByteArray());
  require(Arrays.equals(names,Protocol.readC8PresetNames(()->readyListing,null)),"C8 READY list names");
  require(Arrays.equals(listed,readyListing.output.toByteArray()),"C8 READY list handshake");
  responses.reset();
  responses.write(model);responses.write(settingsResponse(before));responses.write(status());
  responses.write(new byte[]{1,10,1,10});
  Session fast=new Session(responses.toByteArray());
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(()->fast,null,true)){
   Protocol.ChannelChanges muteEdit=live.edit();
   muteEdit.mute(8,true);
   require(Arrays.equals(after,live.apply(muteEdit)),"fast C8 Mute");
   Protocol.ChannelChanges unmute=live.edit();
   unmute.mute(8,false);
   require(Arrays.equals(before,live.apply(unmute)),"fast C8 next edit");
  }
  require(fast.output.size()==127+64,"fast C8 must send two edits without rereading settings");

  responses.reset();
  responses.write(model);responses.write(settingsResponse(before));responses.write(status());
  responses.write(new byte[]{1,1});responses.write(status());
  Session noSecondReady=new Session(responses.toByteArray());
  byte[] firstFilter=OutputControl.filter(before,8,true,true,350,OutputControl.BESSEL,4);
  byte[] onlyFirst=before.clone();
  OutputControl.applyFilter(onlyFirst,firstFilter);
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(()->noSecondReady,null,true)){
   Protocol.ChannelChanges filters=live.edit();
   filters.filter(8,true,true,350,OutputControl.BESSEL,4);
   filters.filter(8,false,true,3000,OutputControl.BUTTERWORTH,4);
   try{live.apply(filters);throw new AssertionError("second filter accepted without READY");}
   catch(Protocol.WriteNotSent error){
    require(Arrays.equals(error.expected,onlyFirst),"reconnect snapshot must include only the acknowledged first filter");
    require(noSecondReady.isClosed(),"partial C8 session must close");
    require(live.payloadAttempted(),"Partial batch must trigger recovery");
    ByteArrayOutputStream recoveredBytes=new ByteArrayOutputStream();
    recoveredBytes.write(model);recoveredBytes.write(settingsResponse(onlyFirst));
    Session recoveredWire=new Session(recoveredBytes.toByteArray());
    try(Protocol.LiveChannels fastRecovery=new Protocol.LiveChannels(()->recoveredWire,null,before,true,live.serial(),live.firmware())){
     require(Arrays.equals(onlyFirst,fastRecovery.checkReopened(true,null)),"Missing first filter");
     require(!fastRecovery.payloadAttempted()&&fastRecovery.checkReopened(true,null)==null,"No auto retry or second read");
    }
    byte[] secondFilter=OutputControl.filter(onlyFirst,8,false,true,3000,OutputControl.BUTTERWORTH,4);
    byte[] both=onlyFirst.clone();
    OutputControl.applyFilter(both,secondFilter);
    responses.reset();
    responses.write(model);responses.write(settingsResponse(onlyFirst));responses.write(status());
    responses.write(new byte[]{1,1});responses.write(settingsResponse(both));
    Session reconnect=new Session(responses.toByteArray());
    Protocol.C8Recovery recovered=Protocol.recoverC8(()->reconnect,error,true,null,()->false);
    require(Arrays.equals(recovered.observed,both)&&recovered.complete,"C8 did not finish the pending filter");
    byte[] continued=reconnect.output.toByteArray();
    require(Arrays.equals(secondFilter,Arrays.copyOfRange(continued,159,298))&&continued[299]==0x41,
     "C8 must only send the missing filter and then read back");
   }
  }
  byte[] writes=noSecondReady.output.toByteArray();
  int poll=127+32+139;
  require(writes.length==poll+32+32,"second payload must not be sent");
  require(writes[poll+1]==0x24&&writes[poll+33]==0x28,"status poll must separate the filter headers");
 }

 static void assertUnsafePresetNeverActivates(byte[] before,byte[] identity,boolean c8)throws Exception{
  int slot=Protocol.activeSlot(before)==2?3:2;
  byte[] unsafe=before.clone();
  int band=Snapshot.peqOffset(0,1);
  Arrays.fill(unsafe,band+2,band+22,(byte)0);
  unsafe[band+18]=0x01;
  unsafe[band+22]=0;
  ByteArrayOutputStream responses=new ByteArrayOutputStream();
  responses.write(identity);responses.write(settingsResponse(before));responses.write(status());
  responses.write(settingsResponse(unsafe));
  Session wire=new Session(responses.toByteArray());
  try{
   Protocol.switchPreset(()->wire,before,slot,c8,null);
   throw new AssertionError("unsafe preset activated");
  }catch(IOException expected){
   require(expected.getMessage().contains("Неустойчив"),"wrong rejection: "+expected);
   require(wire.output.size()==190,"unexpected commands after preset inspection");
   require(wire.output.toByteArray()[128]==0x41,"preset should be read without activating");
  }
  for(int pos:new int[]{band+2,band+10,OutputControl.offset(8,true)+2,OutputControl.offset(8,false)+62}){
   unsafe=before.clone();unsafe[pos]^=0x40;
   responses.reset();
   responses.write(identity);responses.write(settingsResponse(before));responses.write(status());
   responses.write(settingsResponse(unsafe));
   Session corrupt=new Session(responses.toByteArray());
   try{Protocol.switchPreset(()->corrupt,before,slot,c8,null);throw new AssertionError("Inconsistent Q24 activated");}
   catch(IOException expected){
    require(corrupt.output.size()==190&&corrupt.output.toByteArray()[128]==0x41,"Write after bad Q24");
   }
  }
  unsafe=before.clone();
  int gain=Snapshot.gainOffset(8)+4;
  Arrays.fill(unsafe,gain,gain+4,(byte)0xff);
  responses.reset();
  responses.write(identity);responses.write(settingsResponse(before));responses.write(status());
  responses.write(settingsResponse(unsafe));
  Session excessGain=new Session(responses.toByteArray());
  try{
   Protocol.switchPreset(()->excessGain,before,slot,c8,null);
   throw new AssertionError("excess gain preset activated");
  }catch(IOException expected){
   require(expected.getMessage().contains("Усиление")&&excessGain.output.size()==190,"excess gain should fail before activation");
  }
  unsafe=before.clone();
  int firstCompressorPoint=Protocol.compressorTimingOffset(8)-237;
  unsafe[firstCompressorPoint]=2;
  try{
   Snapshot.requireSafePreset(unsafe);
   throw new AssertionError("amplifying compressor curve accepted");
  }catch(IOException expected){
   require(expected.getMessage().contains("Кривая компрессора"),"wrong compressor rejection");
  }
 }

 static void putAddress(byte[] snapshot,int offset,int address){
  snapshot[offset]=(byte)(address>>>8);
  snapshot[offset+1]=(byte)address;
 }

 static void rejectsUnsafeAddressMaps(byte[] original)throws Exception{
  int channel=8,gain=Snapshot.gainAddress(original,channel);
  int high=OutputControl.offset(channel,true),low=OutputControl.offset(channel,false);
  int timing=Protocol.compressorTimingOffset(channel),curve=timing-239;
  byte[] filterAlias=original.clone(),delayAlias=original.clone(),timingAlias=original.clone(),curveAlias=original.clone();
  putAddress(filterAlias,high,gain-19);
  putAddress(filterAlias,low,gain+1);
  putAddress(delayAlias,Snapshot.gainOffset(channel)+12,gain);
  putAddress(timingAlias,timing,gain-2);
  putAddress(timingAlias,timing+14,gain);
  putAddress(curveAlias,curve,0xffe0);
  byte[] shifted=original.clone();
  putAddress(shifted,Snapshot.gainOffset(channel)+2,0x7400);
  require(Snapshot.channels(shifted).length==18,"unknown nonoverlapping map should still be readable");
  for(byte[] suspect:new byte[][]{filterAlias,delayAlias,timingAlias,curveAlias,shifted}){
   Session wire=writeSession(suspect,new byte[0]);
   try{
    Protocol.setChannelGain(()->wire,original,channel,-5,null);
    throw new AssertionError("unsafe map accepted for writing");
   }catch(IOException expected){
    require(wire.isClosed(),"unsafe session left open");
    assertSessionPrefix(wire,new byte[0]);
   }
  }
  try{
   Snapshot.requireWritableMap(original,true);
   throw new AssertionError("A8 address map accepted for C8");
  }catch(IOException expected){}
  byte[] newer=original.clone();
  newer[Snapshot.nameOffset(0)]='Z';
  Session wire=writeSession(newer,new byte[0]);
  try{
   Protocol.setChannelGain(()->wire,original,channel,-5,null);
   throw new AssertionError("stale displayed snapshot accepted");
  }catch(IOException expected){
   require(wire.isClosed(),"stale session left open");
   assertSessionPrefix(wire,new byte[0]);
  }
 }

 static void a8RejectsAcknowledgedButUnchangedState(byte[] original)throws Exception{
  byte[] before=original.clone();
  before[Snapshot.muteOffset(0)]=1;
  before[Snapshot.muteOffset(0)+4]=0;
  ByteArrayOutputStream responses=new ByteArrayOutputStream();
  responses.write(new byte[]{1,10});
  responses.write(settingsResponse(before));
  Session wire=writeSession(before,responses.toByteArray());
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(()->wire,null)){
   Protocol.ChannelChanges edits=live.edit();
   edits.mute(0,true);
   live.apply(edits);
   try{live.verifySnapshot(null);throw new AssertionError("ACK was treated as successful write");}
   catch(IOException expected){require(wire.isClosed(),"mismatched readback must close the socket");}
  }
 }

 public static void main(String[] args)throws Exception{
  byte[] base=snapshot(args[0]);
  rejectsUnsafeAddressMaps(base);
  disconnectCancelsBatch(base);
  a8RejectsAcknowledgedButUnchangedState(base);
  c8UsesSnapshotAddress(base,Path.of(args[0]).resolveSibling("c8-addresses.txt"));
  try{
   PeqPreview.requireStableFeedback(new int[]{0,0,0,0,1<<24});
   throw new AssertionError("unstable filter accepted");
  }catch(IllegalArgumentException expected){}
  byte[] orig=snapshot(args[0]);exact("7b289c72de0f8700000087000000000000000000000000000000000000000000",OutputControl.filterHeader());exact("7b281b835c313c0000003c000000000000000000000000000000000000000000",PeqPreview.header());exact("7b24b03a32790043030000000000000000000000000000000000000000000000",Protocol.frame(0x24,new byte[]{0,0x43,3}));
  exact("d880abeced140405600000ff3b27fe0189b300ff3b27ff01891b01fe75b60000600700000005600000000000000000000100000000000000000000000000600c000000056000000000000000000001000000000000000000000000006011000000056000000000000000000001000000000000000000000000006016000000050001024050400000000000",OutputControl.filter(8,true,true,65,2));
  exact("5af00aaaed140405600000ff952ffe00d5a200ff952fff00d50b01ff29c60000600700000005600000feff21fe0201bd00feff21ff02012601fdfdac0000600c000000056000000000000000000001000000000000000000000000006011000000056000000000000000000001000000000000000000000000006016000000050001044050400000000000",OutputControl.filter(8,true,true,65,4));
  exact("213b0b51491a04056000000002ca00000594000002caff03544301fca09500006043000000056000000000000001aa260001aa260000000000fcabb40000604800000005600000000000000000000100000000000000000000000000604d000000056000000000000000000001000000000000000000000000006052000000050001034069000000000000",OutputControl.filter(9,false,true,200,3));
  exact("063c49b7491a0405600000010b420002168400010b42ff185e8f01e37469000060430000000560000000fa670001f4cf0000fa67ff371f5a01c4f7090000604800000005600000000000000000000100000000000000000000000000604d00000005600000000000000000000100000000000000000000000000605200000005000104409f440000000000",OutputControl.filter(9,false,true,2001,4));
  exact("d5b90e79ed140405600000000000000000000100000000000000000000000000600700000005600000000000000000000100000000000000000000000000600c000000056000000000000000000001000000000000000000000000006011000000056000000000000000000001000000000000000000000000006016000000050101044050400000000000",OutputControl.filter(8,true,false,65,4));
  exact("998bd55b1b170105600000fbf52cfe04e5df01003b81ff03cf5301fb1a21000004b2000000050000408f400000000000401172b020c49ba63ff0000000000000",PeqPreview.payload(2,1,1000,4.362,1,0,0));
  exact("7b297d7141ad100afb1104004525010000001180000000000000000000000000",OutputControl.mute(8,1));
  for(int c=8;c<16;c++)for(boolean hp:new boolean[]{false,true}){require(OutputControl.filterSupported(orig,c,hp),"original unsupported "+c+" "+hp);byte[] p=OutputControl.filter(c,hp,true,300,4),after=applyFilter(orig,p,c,hp);final int cc=c;final boolean hh=hp;exchange(orig,after,OutputControl.filterHeader(),p,new byte[]{1,1},true,cn->Protocol.setVerifiedFilter(cn,orig,cc,hh,true,300,4,null));}
  byte[] p=OutputControl.filter(8,true,true,300,4),after=applyFilter(orig,p,8,true);exchange(orig,orig,OutputControl.filterHeader(),p,new byte[]{1,1},false,cn->Protocol.setVerifiedFilter(cn,orig,8,true,true,300,4,null));
  byte[] extra=after.clone();extra[100]^=1;exchange(orig,extra,OutputControl.filterHeader(),p,new byte[]{1,1},false,cn->Protocol.setVerifiedFilter(cn,orig,8,true,true,300,4,null));
  byte[] peq=PeqPreview.payload(2,1,1000,4.362,1,0,0),peqAfter=Snapshot.editPeqPreview(orig,9,1,1000,4.362,1);exchange(orig,peqAfter,PeqPreview.header(),peq,new byte[]{1,1},true,cn->Protocol.setVerifiedPeq(cn,orig,9,1,1000,4.362,1,null));
  byte[] mute=orig.clone();mute[4605]=1;
  require(Snapshot.channels(orig)[8].isMuted(),"OUT1 raw 0 must be shown as muted");
  require(!Snapshot.channels(mute)[8].isMuted(),"OUT1 raw 1 must be shown as playing");exchange(orig,mute,new byte[0],OutputControl.mute(8,1),new byte[]{1,16},true,cn->Protocol.setVerifiedMute(cn,orig,8,1,null));
  byte[] gainBefore=orig.clone();
  byte[] gainAfter=gainBefore.clone();
  System.arraycopy(H.parseHex("0139241a"),0,gainBefore,4614,4);
  System.arraycopy(H.parseHex("014248f0"),0,gainAfter,4614,4);
  byte[] gainPacket=WritePreview.raw(WritePreview.Parameter.OUT1_GAIN,0x0a,0x014248f0L);
  exchange(gainBefore,gainAfter,new byte[0],gainPacket,new byte[]{1,10},true,cn->Protocol.setVerifiedOutputGain(cn,gainBefore,8,2.00,null));
  byte[] delayBefore=orig.clone();Arrays.fill(delayBefore,4624,4628,(byte)0);
  byte[] delayAfter=delayBefore.clone();delayAfter[4627]=2;
  byte[] delayPacket=WritePreview.raw(WritePreview.Parameter.OUT1_DELAY,0x0a,2);
  exchange(delayBefore,delayAfter,new byte[0],delayPacket,new byte[]{1,10},true,cn->Protocol.setVerifiedDelay(cn,delayBefore,8,2,null));
  exchange(mute,orig,new byte[0],OutputControl.mute(8,0),new byte[]{1,16},true,cn->Protocol.setVerifiedMute(cn,mute,8,0,null));
  byte[] preset=orig.clone();preset[0]=10;preset[1]=0;
  byte[] displayed=orig.clone();displayed[0]=1;displayed[1]=0;
  ByteArrayOutputStream acks=new ByteArrayOutputStream();
  acks.write(Protocol.frame(0x41,new byte[]{10,0}));
  for(int i=0;i<31;i++)acks.write(1);
  acks.write(H.parseHex("7b45e1d88fef0a00000000000000000000000000000000000000000000000000"));
  for(int i=0;i<31;i++)acks.write(1);
  ByteArrayOutputStream switchReplies=new ByteArrayOutputStream();
  switchReplies.write(settingsResponse(displayed));switchReplies.write(settingsResponse(preset));
  Session switchSession=writeSession(displayed,switchReplies.toByteArray());
  require(Arrays.equals(preset,Protocol.switchPreset(()->switchSession,displayed,10,null)),"wrong preset snapshot");
  assertSessionPrefix(switchSession,acks.toByteArray());
  switchReplies.reset();
  switchReplies.write(settingsResponse(displayed));switchReplies.write(settingsResponse(displayed));
  Session wrongSlot=writeSession(displayed,switchReplies.toByteArray());
  try{
   Protocol.switchPreset(()->wrongSlot,displayed,10,null);
   throw new AssertionError("incorrect slot accepted");
  }catch(IOException expected){
   require(expected.getMessage().contains("другой активный слот"),"unexpected preset failure: "+expected);
  }
  assertSessionPrefix(wrongSlot,acks.toByteArray());
  exact("7b294af216440b0aab1504000200000000000780000000000000000000000000",Protocol.mixerPacket(0,false,0x0b));
  exact("7b29d979633d190ac71504000207010000000780000000000000000000000000",Protocol.mixerPacket(7,true,0x19));
  for(int channel=8;channel<18;channel++)require(Snapshot.mixerLevels(orig,channel).length==8,"missing mixer record "+channel);
  byte[] routed=orig.clone();int route=Snapshot.mixerOffset(orig,8)+4;
  require(routed[route]==0,"mixer test expects an inactive route");
  routed[route]=1;
  exchange(orig,routed,new byte[0],Protocol.mixerPacket(1,true,0x0a),new byte[]{1,10},true,cn->Protocol.setMixerRoute(cn,orig,1,true,null));

  byte[] nameHeader=H.parseHex("7b47af1ebc932200000022000000000000000000000000000000000000000000");
  byte[] name=Protocol.channelNamePacket(0,"Передний левый 1");
  exact("829b85745100cfe5f0e5e4ede8e920ebe5e2fbe9203100000000000000000000000000000000",name);
  exact("f4c4c229d511e0ecef20ebe5e2fbe92031000000000000000000000000000000000000000000",Protocol.channelNamePacket(8,"амп левый 1"));
  byte[] renamed=orig.clone();
  System.arraycopy(name,6,renamed,Snapshot.channelNameOffset(orig,0),32);
  exchange(orig,renamed,nameHeader,name,new byte[]{1,1},true,cn->Protocol.renameChannel(cn,orig,0,"Передний левый 1",null));
  byte[] invert=Protocol.polarityPacket(0,false,true,0x0a);
  exact("7b2981ab75720a0b7700050044d5ff0000000112000000000000000000000000",invert);
  exact("7b2969502455230bfb1105004525000000000112800000000000000000000000",
   Protocol.polarityPacket(8,true,true,0x23));
  byte[] inverted=orig.clone();
  inverted[121]=(byte)255;inverted[125]=1;
  require(Snapshot.channels(inverted)[0].inverted&&!Snapshot.channels(inverted)[0].isMuted(),"inverted input is playing");
  exchange(orig,inverted,new byte[0],invert,new byte[]{1,10},true,
   cn->Protocol.setVerifiedPolarity(cn,orig,0,true,null));
  byte[] invertedMuted=inverted.clone();
  invertedMuted[121]=0;
  exchange(inverted,invertedMuted,new byte[0],Protocol.polarityPacket(0,true,true,0x0a),new byte[]{1,10},true,
   cn->Protocol.setVerifiedMute(cn,inverted,0,0,null));
  byte[] unrelated=inverted.clone();
  unrelated[100]^=1;
  exchange(orig,unrelated,new byte[0],invert,new byte[]{1,10},false,
   cn->Protocol.setVerifiedPolarity(cn,orig,0,true,null));
  byte[] compHeader=Protocol.compressorHeader();
  exact("7b21ed009073f3000000f3000000000000000000000000000000000000000000",compHeader);
  for(int channel=8;channel<16;channel++)require(Protocol.compressorSettings(orig,channel)!=null,"compressor layout OUT"+(channel-7));
  Protocol.CompressorSettings high=new Protocol.CompressorSettings(19.50,1,20);
  byte[] out1=Protocol.compressorPacket(orig,8,high);
  require(Protocol.hash(out1).equals("bf7f844aca6742fb4f3c674f6666d32a8b805e38d88aa9d55f21fc3c833ee842"),"OUT1 compressor payload");
  Protocol.CompressorSettings[] profiles={
   new Protocol.CompressorSettings(19.75,2,20),new Protocol.CompressorSettings(19.75,3,20),
   new Protocol.CompressorSettings(19.75,3,19),new Protocol.CompressorSettings(-20,3,19)
  };
  String[] captured={
   "29fb9b9f9b27f6c2bade26e99038a5dc01396e6d359d8a0fa0e82dd86787be84",
   "367ec276a4c5afc6187199497657bf6e3d575b2724191e07ba6806f6be3f746a",
   "743ad5f7660067b928ba33cfa4c46b2cc98bf54f2f82d70aa9c116a792c392b4",
   "20c1a7026b08d279250fcd7b2b71303974be459939a7bdb7b3104fa16f7c826c"
  };
  for(int i=0;i<profiles.length;i++){
   Protocol.CompressorSettings profile=profiles[i];
   byte[] packet=Protocol.compressorPacket(orig,9,profile);
   require(Protocol.hash(packet).equals(captured[i]),"KADSP OUT2 compression table "+i);
   byte[] compressed=orig.clone();
   System.arraycopy(packet,7,compressed,6861,240);
   require(Protocol.compressorSettings(compressed,9).threshold==profile.threshold,"OUT2 threshold readback");
   exchange(orig,compressed,compHeader,packet,new byte[]{1,1},true,
    cn->Protocol.setVerifiedCompressor(cn,orig,9,profile,null));
   exchange(orig,orig,compHeader,packet,new byte[]{1,1},false,
    cn->Protocol.setVerifiedCompressor(cn,orig,9,profile,null));
  }
  byte[] optical=Protocol.digitalInputPacket(false),coaxial=Protocol.digitalInputPacket(true);
  exact("7b706b91cf700d3f0000000001ffffff00000000000000000000000000000000",optical);
  exact("7b70bf7bbceb0d3f0001000001ffffff00000000000000000000000000000000",coaxial);
  byte[] opticalSnapshot=orig.clone();opticalSnapshot[65]=0;
  byte[] coaxialSnapshot=opticalSnapshot.clone();coaxialSnapshot[65]=1;
  exchange(opticalSnapshot,coaxialSnapshot,new byte[0],coaxial,new byte[]{1},true,
   cn->Protocol.setVerifiedDigitalInput(cn,opticalSnapshot,true,null));
  exchange(coaxialSnapshot,opticalSnapshot,new byte[0],optical,new byte[]{1},true,
   cn->Protocol.setVerifiedDigitalInput(cn,coaxialSnapshot,false,null));
  byte[] sourceWithSideEffect=coaxialSnapshot.clone();sourceWithSideEffect[100]^=1;
  exchange(opticalSnapshot,sourceWithSideEffect,new byte[0],coaxial,new byte[]{1},false,
   cn->Protocol.setVerifiedDigitalInput(cn,opticalSnapshot,true,null));
  double inputQ=Snapshot.channels(orig)[0].eqBands[0].q;
  byte[] inputPeq=PeqPreview.inputPayload(0,1,1000,inputQ,1);
  exact("fd5ecf9b98000105600000fbf52cfe04e5df01003b81ff03cf5301fb1a2100000050000000050000408f400000000000401172b020c49ba63ff0000000000000",inputPeq);
  byte[] inputAfter=Snapshot.editPeqPreview(orig,0,1,1000,inputQ,1);
  exchange(orig,inputAfter,PeqPreview.header(),inputPeq,new byte[]{1,1},true,
   cn->Protocol.setVerifiedPeq(cn,orig,0,1,1000,inputQ,1,null));
  checkChannelWrites(orig);
  checkMetersAndOptionalAck(orig);
  checkGuardedIdentity();
  checkLiveSessionFailure(orig);
  testPresetManagement(displayed);
  testPresetRestore(displayed);
  testActiveRestore(displayed);
  System.out.println("PASS: KADSP session init (0x30/0x41/0x24), output crossover/PEQ/Mute bytes, readback and side-effect guards");
 }
}
