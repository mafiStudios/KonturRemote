package local.kontur.remote;
import java.io.*;
import java.util.*;
public final class DemoProfilesTest {
 public static void main(String[] args)throws Exception{
  String dir="app/src/main/assets/demo/";
  for(boolean isC8:new boolean[]{false,true}){
   DemoDevice device=isC8?new DemoDevice(new FileInputStream(dir+"c8-addresses.txt")):new DemoDevice();
   byte[] snapshot;
   long serial;
   String firmware;
   try(Protocol.LiveChannels first=new Protocol.LiveChannels(device::open,null,true)){
    snapshot=first.snapshot();
    serial=first.serial();
    firmware=first.firmware();
   }
   Protocol.Log noDownload=message->{if(message.contains("0x41"))throw new AssertionError(message);};
   try(Protocol.LiveChannels wrong=new Protocol.LiveChannels(device::open,noDownload,snapshot,isC8,serial+1,firmware)){
    throw new AssertionError("Wrong serial accepted");
   }catch(IOException expected){}
   byte[] previous=snapshot.clone();
   previous[0]=(byte)(snapshot[0]==1?2:1);
   try(Protocol.LiveChannels check=new Protocol.LiveChannels(device::open,null,previous,isC8,serial,firmware)){
    if(check.checkReopened(false,noDownload)!=null)throw new AssertionError("Unexpected read");
    if(!Arrays.equals(snapshot,check.checkReopened(true,null)))throw new AssertionError("Missed changed slot");
    if(check.checkReopened(true,noDownload)!=null||check.payloadAttempted())throw new AssertionError("Repeated read or write");
   }
   try(Protocol.LiveChannels check=new Protocol.LiveChannels(device::open,null,snapshot,isC8,serial,firmware)){
    if(check.checkReopened(true,null)!=null)throw new AssertionError("Unchanged snapshot rejected");
   }
   try(Protocol.LiveChannels restored=new Protocol.LiveChannels(device::open,noDownload,snapshot,isC8,serial,firmware)){
    Protocol.ChannelChanges edits=restored.edit();
    edits.mute(8,!Snapshot.channels(snapshot)[8].isMuted());
    edits.gain(9,-1.37);
    byte[] updated=restored.apply(edits);
    if(!Arrays.equals(updated,Protocol.downloadForDisplay(device::open,null).data))throw new AssertionError("Lost reconnect edits");
   }
  }
  DemoDevice c8=new DemoDevice(new FileInputStream(dir+"c8-addresses.txt"));
  try(Protocol.LiveChannels c=new Protocol.LiveChannels(c8::open,null,true)){
   if(!c.isC8())throw new AssertionError();
   byte[] before=c.snapshot();
   Protocol.ChannelChanges changes=c.edit();
   changes.mute(8,!Snapshot.channels(before)[8].isMuted());
   byte[] after=c.apply(changes);
   if(Snapshot.channels(after)[8].isMuted()==Snapshot.channels(before)[8].isMuted())throw new AssertionError();
   System.out.println("C8 OK");
  }
  for(int m:new int[]{6,8}){
   PaDemoDevice demo=new PaDemoDevice(new FileInputStream(dir+"pa"+m+".bin"));
   demo.apply(new PaEditor(demo.state()).mute(14,true));
   demo.save(2,"Test");
   demo.select(1);
   if(demo.state().muted(14))throw new AssertionError();
   demo.select(2);
   PaProtocol.State p=demo.state();
   if(!p.muted(14)||!p.names[1].equals("Test"))throw new AssertionError();
   if(!PaProtocol.canControl(p))throw new AssertionError("Verified PA must allow controls immediately");
   for(int version:new int[]{1,11,37,99}){
    byte[] id=p.identity.clone();
    id[8]=(byte)version;
    byte[] meters=Arrays.copyOf(p.meters,m==6?123:133);
    PaProtocol.requireMap(new PaProtocol.State(id,p.settings,p.slots,meters));
    PaProtocol.requireMap(new PaProtocol.State(id,p.settings,p.slots,new byte[0]));
    id[95]=0;
    try{new PaProtocol.State(id,p.settings,p.slots,meters);throw new AssertionError("Wrong revision");}
    catch(IOException expected){}
   }
   if(PaProtocol.knownLevels(p.outputs,4*(14+p.outputs)+1))throw new AssertionError("Short levels");
   byte[] changed=p.settings.clone();
   changed[p.gainTag(14)+4]^=1;
   PaProtocol.State other=new PaProtocol.State(p.identity,changed,p.slots,p.meters);
   if(PaProtocol.canControl(other))throw new AssertionError("Unknown gain address accepted");
   try{
    PaProtocol.directEdit(()->{throw new AssertionError("Opened connection with invalid map");},
      other,new PaEditor(other).gain(14,-1),()->false);
    throw new AssertionError("Unverified PA edit accepted");
   }catch(IOException expected){}
   PaEditor.Batch single=new PaEditor.Batch(p,true);
   single.gain(14,-1);
   if(single.finish().packets.length!=1)throw new AssertionError("Expected one gain command");
   int last=13+p.outputs;
   PaEditor.Batch batch=new PaEditor.Batch(p,false);
   int group=(1<<14)|(1<<last);
   ChannelLinks links=new ChannelLinks(group+",0,0",14,last+1);
   if(links.synchronizedChannels(14,ChannelLinks.Parameter.GAIN)!=0||!links.encode().equals("0,0,0"))throw new AssertionError("Legacy group influences PA");
   ChannelLinks linked=new ChannelLinks("0,0,0;"+group+","+(1<<ChannelLinks.Parameter.GAIN.ordinal())+",1",14,last+1);
   if(linked.synchronizedChannels(14,ChannelLinks.Parameter.GAIN)!=(1<<last))throw new AssertionError("PA gain synchronization missing");
   batch.filter(last,true,true,100,OutputControl.BUTTERWORTH,2);
   batch.gain(last,-4);batch.delay(last,96);batch.mute(last,true);
   batch.equalizer(last,new Protocol.PeqEdit(15,9000,1,3,PeqPreview.Type.PEQ,false));
   long[] matrix=new long[14];matrix[13]=1<<24;
   batch.mixer(last,matrix);
   demo.apply(batch.finish());
   p=demo.state();
   Snapshot.Channel c=Snapshot.paChannels(p.settings,last+1)[last];
   if(!Snapshot.hasHighPass(c)||c.filterFrequencyAHz!=100||!c.isMuted()||Math.abs(c.gainDb+4)>.01||c.delayRaw!=96||!p.routed(13,last)||c.eqBands[14].frequencyHz!=9000)throw new AssertionError();
   PaProtocol.requireMap(p);System.out.println(p.model+" OK");
  }
 }
}
