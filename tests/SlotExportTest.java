package local.kontur.remote;

import java.io.*;
import java.util.Arrays;

public final class SlotExportTest {
 public static void main(String[] args)throws Exception{
  int[] attempts={0};
  try{
   PresetArchive.collect(10,i->{attempts[0]++;if(i==4)throw new IOException("offline");return new byte[1];});
   throw new AssertionError("Partial export returned as complete");
  }catch(IOException expected){if(attempts[0]!=4)throw new AssertionError("Read continued after failure");}
  String dir="app/src/main/assets/demo/";
  for(boolean c8:new boolean[]{false,true}){
   DemoDevice demo=c8?new DemoDevice(new FileInputStream(dir+"c8-addresses.txt")):new DemoDevice();
   byte[] before;
   String[] names;
   try(Protocol.LiveChannels session=new Protocol.LiveChannels(demo::open,null,true)){
    before=session.snapshot();
    names=session.presets(null);
   }
   byte[][] files=PresetArchive.collect(names.length,i->Protocol.exportSlot(demo::open,before,c8,i,names[i-1],null));
   for(int slot=1;slot<=10;slot++){
    byte[] asw=files[slot-1];
    if(asw.length!=15003)throw new AssertionError("ASW size");
    byte[] result=PresetArchive.read(new ByteArrayInputStream(asw))[0];
    if(!Snapshot.name(result,2,32).equals(names[slot-1]))throw new AssertionError("Wrong slot");
    Snapshot.requireCompatiblePreset(before,result);
   }
   try{
    Protocol.exportSlot(demo::open,before,c8,2,"other",null);
    throw new AssertionError("Renamed slot accepted");
   }catch(IOException expected){}
   try(Protocol.LiveChannels session=new Protocol.LiveChannels(demo::open,null,true)){
    if(!Arrays.equals(before,session.snapshot()))throw new AssertionError("Changed active slot");
   }
  }
  for(int model:new int[]{6,8}){
   PaDemoDevice demo=new PaDemoDevice(new FileInputStream(dir+"pa"+model+".bin"));
   PaProtocol.State before=demo.state();
   for(int count:new int[]{1,4,10,12}){
    byte[] id=before.identity.clone(),slots=new byte[count*32],data=before.settings.clone();
    id[28]=(byte)count;id[29]=0;data[0]=(byte)count;
    slots[(count-1)*32]='Z';
    PaProtocol.State resized=new PaProtocol.State(id,data,slots,new byte[0]);
    if(resized.names.length!=count||!resized.names[count-1].equals("Z")||
       (count>1&&!resized.names[0].isEmpty()))throw new AssertionError("PA slot list "+count);
    id[28]=(byte)(count+1);
    try{new PaProtocol.State(id,data,slots,new byte[0]);throw new AssertionError("Truncated list accepted");}
    catch(IOException expected){}
    id[28]=(byte)count;data[0]=(byte)(count+1);
    try{new PaProtocol.State(id,data,slots,new byte[0]);throw new AssertionError("Invalid active slot accepted");}
    catch(IOException expected){}
   }
   byte[][] files=PresetArchive.collect(before.names.length,demo::exportSlot);
   for(int slot=1;slot<=10;slot++){
    byte[] asw=files[slot-1];
    PaProtocol.State result=new PaEditor(before).readAsw(new ByteArrayInputStream(asw));
    if(!before.names[slot-1].equals(PaProtocol.name(result.settings,2)))throw new AssertionError("Wrong PA slot");
   }
   if(before!=demo.state())throw new AssertionError("Demo changed on export");
  }
 }
}
