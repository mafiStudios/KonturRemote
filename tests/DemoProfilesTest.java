package local.kontur.remote;
import java.io.*;
import java.util.*;
public final class DemoProfilesTest {
 public static void main(String[] args)throws Exception{
  String dir="app/src/main/assets/demo/";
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
   int last=13+p.outputs;
   PaEditor.Batch batch=new PaEditor.Batch(p,false);
   int group=(1<<14)|(1<<last);
   ChannelLinks links=new ChannelLinks(group+",0,0",14,last+1);
   if(links.groupedOutputs(14)!=(1<<last))throw new AssertionError();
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
