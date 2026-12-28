package local.kontur.remote;
import java.io.*;
import java.nio.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static local.kontur.remote.PaAdaptiveTest.*;

public class PaRecallTest {
 static PaEditor advance(PaEditor e,PaEditor.Change edit)throws IOException{
  return new PaEditor(e.copy(edit.data));
 }
 static void testRecall(int model)throws Exception{
  PaProtocol.State initial=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  PaEditor start=new PaEditor(initial);
  start=advance(start,start.mute(14,false));
  start=advance(start,start.mute(15,true));
  start=advance(start,start.route(0,14,true));
  start=advance(start,start.route(1,14,false));
  start=advance(start,start.gain(14,-1));
  PaEditor target=advance(start,start.mute(14,true));
  target=advance(target,target.mute(15,false));
  target=advance(target,target.route(0,14,false));
  target=advance(target,target.route(1,14,true));
  target=advance(target,target.gain(14,-2));
  PaProtocol.State source=start.state;
  byte[] original=source.settings.clone();
  PaEditor.Change change=start.recall(start.unpack(target.pack("restore")));
  for(String affected:new String[]{"Mute OUT1","Снять Mute OUT2","Микшер OUT1","Усиление OUT1"})
   if(!change.summary.contains(affected))throw new AssertionError(change.summary);
  if(change.summary.contains("OUT3")||change.summary.contains("Задержка"))throw new AssertionError(change.summary);
  if(change.packets.length!=5)throw new AssertionError("Recall size: "+change.packets.length);
  for(int replies=0;replies<=5;replies++){
   ByteArrayOutputStream rx=new ByteArrayOutputStream();
   rx.write(source.identity);
   rx.write(frame(10,model==6?123:133,model==6?96:104));
   for(int i=0;i<replies;i++)rx.write(ack(8,12+i,0));
   Wire wire=new Wire(rx.toByteArray());
   int[] opened={0};
   try(PaProtocol.Live live=new PaProtocol.Live(()->{opened[0]++;return wire;},null)){
    try{
     PaProtocol.State actual=live.edit(source,change,()->false);
     if(replies!=5||!Arrays.equals(actual.settings,change.data))throw new AssertionError("Premature success");
    }catch(EOFException e){if(replies==5)throw e;}
   }
   byte[] sent=wire.out.toByteArray();
   int attempted=Math.min(replies+1,5);
   if(opened[0]!=1||sent.length!=69+32*attempted||!Arrays.equals(original,source.settings))
    throw new AssertionError("Retry or stale snapshot mutation");
   // Lost ACK: simulate both possibilities on the next user-initiated read.
   for(int accepted=replies;accepted<=attempted;accepted++){
    byte[] read=original.clone();
    for(int i=0;i<accepted;i++){
     int p=69+32*i;
     int offset=(ByteBuffer.wrap(sent).order(ByteOrder.LITTLE_ENDIAN).getShort(p+8)&65535)+2;
     System.arraycopy(sent,p+15,read,offset,sent[p+10]);
    }
    PaProtocol.State actual=start.copy(read);
    if(actual.muted(14)!=(accepted>=1)||actual.routed(0,14)!=(accepted<2)
      ||actual.routed(1,14)!=(accepted>=4)||actual.muted(15)!=(accepted<5))
     throw new AssertionError("Mute or route order: "+accepted);
    if(new PaEditor(actual).recall(target.state).packets.length!=5-accepted)
     throw new AssertionError("Confirmed commands repeated after a new read");
   }
  }
 }
 // KADSP PA6/PA8 OUT1 HP, and PA8 OUT1 PEQ, from stage3-all ASW pairs.
 static void roundedDial(int model)throws Exception{
  PaProtocol.State initial=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  PaEditor e=new PaEditor(initial);
  for(boolean eq:new boolean[]{false,true}){
   int p=eq?e.eqPosition(14,0):e.filterPosition(14,true);
   byte[] wanted=(eq?e.eq(14,0,33,4.362,0.25,0,false):e.filter(14,true,3369,OutputControl.LINKWITZ,2,true)).data;
   java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(wanted);
   int[] values=eq?new int[]{16768732,-33545991,16777338,-16768854,33545991}:new int[]{0,-15105033,15105033,0,13432851};
   for(int j=0;j<(eq?1:2);j++)for(int k=0;k<5;k++)b.putInt(p+j*20+k*4,values[k]);
   PaEditor.Change change=e.recall(e.copy(wanted));
   if(change.packets.length!=1||!Arrays.equals(change.data,wanted))throw new AssertionError("Rounded dial");
   java.nio.ByteBuffer packet=java.nio.ByteBuffer.wrap(change.packets[0]);
   for(int k=0;k<5;k++)if(packet.getInt(7+4*k)!=values[k])throw new AssertionError("Wire coefficients");
   wanted[p]^=1;
   try{e.recall(e.copy(wanted));throw new AssertionError("Invalid coefficients accepted");}
   catch(IOException expected){}
  }
 }
 static void mixerLevel(int model)throws Exception{
  PaProtocol.State start=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  int out=13+start.outputs,pos=start.gainTag(out)+944;
  long[] levels=new long[14];
  for(int j=0;j<14;j++)levels[j]=Snapshot.value(start.settings,pos+4*j);
  levels[13]=Snapshot.encode(-0.25);
  PaEditor.Batch edit=new PaEditor.Batch(start,true);
  edit.mixer(out,levels);
  PaEditor.Change first=edit.finish();
  if(first.packets.length!=1)throw new AssertionError("Untouched route");
  byte[] expected=java.util.HexFormat.of().parseHex(model==6?
   "7b20fa05d61d800b993a040000027100f8bc9c07890000000000000000000000":
   "7b20d61b93748e0bc142040000028300f8bc9c078b0000000000000000000000");
  byte[] command=first.packets[0].clone();command[6]=expected[6];
  ByteBuffer.wrap(command).order(ByteOrder.LITTLE_ENDIAN).putInt(2,(int)Protocol.crc(command,6));
  if(!Arrays.equals(command,expected))throw new AssertionError("KADSP route mismatch");
  PaEditor e=new PaEditor(new PaEditor(start).copy(first.data));
  byte[] wanted=first.data.clone();ByteBuffer.wrap(wanted).putInt(pos+52,0x804dce);
  PaEditor.Change lower=e.recall(e.copy(wanted));
  if(lower.packets.length!=1||Snapshot.value(lower.packets[0],15)!=0x804dce)throw new AssertionError("Recall level");
  if(new PaEditor(e.copy(wanted)).recall(e.state).packets.length!=1)throw new AssertionError("Raise route");
  levels[13]=(1<<24)+1;
  try{new PaEditor.Batch(start,true).mixer(out,levels);throw new AssertionError("Above unity");}
  catch(IOException expectedFailure){}
 }
 // Windows KADSP 1.2.11.48, IN1 band 1, then optical/coax commands.
 static void captured(int model,String[] hex)throws Exception{
  PaProtocol.State state=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  PaEditor editor=new PaEditor(state);
  for(int i=0;i<hex.length;i++){
   byte[] raw=java.util.HexFormat.of().parseHex(hex[i]);
   PaEditor.Change c;
   if(i<4){
    ByteBuffer b=ByteBuffer.wrap(raw);
    c=editor.eq(0,0,b.getDouble(37),b.getDouble(45),b.getDouble(53),i+1,false);
   }else{
    c=editor.digitalInput(raw[9]==0);
    c.message[6]=raw[6];
    ByteBuffer.wrap(c.message).order(ByteOrder.LITTLE_ENDIAN).putInt(2,(int)Protocol.crc(c.message,6));
    if(PaEditor.digitalInput(c.data)!=1-raw[9])throw new AssertionError("SPDIF");
   }
   if(!c.mapped||!Arrays.equals(raw,c.message))throw new AssertionError("PA"+model+" sample "+i);
   if(!Arrays.equals(c.data,editor.recall(editor.copy(c.data)).data))throw new AssertionError("Recall");
  }
  byte[] bad=state.settings.clone();bad[71]=2;
  try{editor.recall(editor.copy(bad));throw new AssertionError("Unsupported SPDIF");}catch(IOException expected){}
 }
 static void interruptedReplacement(Path file,PaProtocol.State initial,PaProtocol.State changed)throws Exception{
  Path previous=file.resolveSibling(file.getFileName()+".previous");
  Files.move(file,previous,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
  PaCheckpoint backup=new PaCheckpoint(file.getParent().toFile(),initial);
  if(!Arrays.equals(backup.load().settings,changed.settings))throw new AssertionError("Interrupted replacement lost backup");

  // A directory at the destination prevents publishing the temporary file even as administrator.
  Files.createDirectory(file);
  try{
   try{backup.save();throw new AssertionError("Failed replacement reported success");}
   catch(IOException expected){}
   try(java.util.stream.Stream<Path> entries=Files.list(file.getParent())){
    if(entries.anyMatch(path->path.toString().endsWith(".tmp")))throw new AssertionError("Leaked temporary backup");
   }
  }finally{Files.delete(file);}
  PaCheckpoint reopened=new PaCheckpoint(file.getParent().toFile(),initial);
  PaEditor.Change restore=new PaEditor(initial).recall(reopened.load());
  if(restore.packets.length!=1||!Arrays.equals(restore.data,changed.settings))
   throw new AssertionError("Failed save damaged the previous restore point");
  reopened.save();
  if(!Arrays.equals(reopened.load().settings,initial.settings))throw new AssertionError("Stale backup after retry");
 }

 static void invalidCheckpoint(Path file,PaCheckpoint backup,PaProtocol.State initial)throws Exception{
  byte[] valid=Files.readAllBytes(file);
  byte[] wrongSlot=valid.clone();
  wrongSlot[132]=(byte)(initial.settings[0]==1?2:1);
  byte[] wrongDevice=valid.clone();
  wrongDevice[4+4]^=1; // Serial number in the embedded identity.
  for(byte[] foreign:new byte[][]{wrongSlot,wrongDevice})
   ByteBuffer.wrap(foreign).putInt(0,(int)Protocol.crc(foreign,4));
  for(byte[] invalid:new byte[][]{Arrays.copyOf(valid,valid.length-1),Arrays.copyOf(valid,valid.length+1),wrongSlot,wrongDevice}){
   Files.write(file,invalid);
   try{backup.load();throw new AssertionError("Invalid checkpoint or silent fallback to older settings");}
   catch(IOException expected){}
  }
  Files.write(file,valid);
 }

 static void checkpoint(int model)throws Exception{
  PaProtocol.State initial=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
  java.nio.file.Path dir=java.nio.file.Files.createTempDirectory("pa-before");
  try{
   PaCheckpoint backup=new PaCheckpoint(dir.toFile(),initial);
   backup.save();
   if(!Arrays.equals(initial.settings,backup.load().settings))throw new AssertionError("Original changed");
   PaEditor e=new PaEditor(initial);
   PaProtocol.State changed=e.copy(e.mute(14,!initial.muted(14)).data);
   PaCheckpoint next=new PaCheckpoint(dir.toFile(),changed);
   if(new PaEditor(changed).recall(next.load()).packets.length!=1)throw new AssertionError("Restore");
   next.save();
   if(!Arrays.equals(changed.settings,next.load().settings))throw new AssertionError("Replacement");
   byte[] settings=initial.settings.clone();settings[0]=(byte)(settings[0]==1?2:1);
   try{new PaCheckpoint(dir.toFile(),new PaProtocol.State(initial.identity,settings,initial.slots,new byte[0])).load();throw new AssertionError("Wrong slot");}
   catch(FileNotFoundException expected){}
   File file=dir.toFile().listFiles((folder,name)->name.endsWith(".bin"))[0];
   interruptedReplacement(file.toPath(),initial,changed);
   invalidCheckpoint(file.toPath(),backup,initial);
   try{new PaCheckpoint(file,initial).save();throw new AssertionError("Invalid directory accepted");}
   catch(IOException expected){}
   try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.seek(10);int original=out.read();out.seek(10);out.write(original^1);}
   try{backup.load();throw new AssertionError("Corruption accepted");}catch(IOException expected){}
  }finally{
   for(File file:dir.toFile().listFiles())java.nio.file.Files.delete(file.toPath());
   java.nio.file.Files.delete(dir);
  }
 }
 public static void main(String[] args)throws Exception{
  captured(6,new String[]{
   "b20001050060000107282bfdf1609101077916ff004fc301ffae6b000001bb0000000500014054000000000000401172b020c49ba63fd0000000000000",
   "b200010500600000ffb0d2fe00506b01000095ff004e9f01ffaf9c000001bb0000000500024054000000000000401172b020c49ba63fd0000000000000",
   "b200010500600001000000fe0050fc00ffb0d0ff004f3001ffaf04000001bb0000000500034054000000000000401172b020c49ba63fd0000000000000",
   "b20001050060000000000001000000ff0153f20000000000feac0e000001bb0000000500044054000000000000401172b020c49ba63fd0000000000000",
   "7b70c5abc1f65f450001000001ff000000000000000000000000000000000000",
   "7b706bf23eda6c450000000001ff000000000002000000000000000000000000"});
  captured(8,new String[]{
   "b20001050060000107282bfdf1609101077916ff004fc301ffae6b000001bf0000000500014054000000000000401172b020c49ba63fd0000000000000",
   "b200010500600000ffb0d2fe00506b01000095ff004e9f01ffaf9c000001bf0000000500024054000000000000401172b020c49ba63fd0000000000000",
   "b200010500600001000000fe0050fc00ffb0d0ff004f3001ffaf04000001bf0000000500034054000000000000401172b020c49ba63fd0000000000000",
   "b20001050060000000000001000000ff0153f20000000000feac0e000001bf0000000500044054000000000000401172b020c49ba63fd0000000000000",
   "7b709fd531145845000000000100000000000000000000000000000000000000",
   "7b7077c965326545000100000100000000000000000000000000000000000000"});
  checkpoint(6);checkpoint(8);
  testRecall(6);testRecall(8);roundedDial(6);roundedDial(8);mixerLevel(6);mixerLevel(8);
 }
}
