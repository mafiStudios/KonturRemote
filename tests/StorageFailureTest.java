package local.kontur.remote;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

public class StorageFailureTest {
 public static void main(String[] args)throws Exception{
  File unavailable=Files.createTempFile("kontur-not-a-directory",".tmp").toFile();
  try{
   for(boolean c8:new boolean[]{false,true}){
    DemoDevice dsp=c8?new DemoDevice(new FileInputStream("app/src/main/assets/demo/c8-addresses.txt")):new DemoDevice();
    Protocol.Connect link=dsp::open;
    byte[] before=Protocol.downloadForDisplay(link,null).data;
    try{
     if(c8){
      Snapshot.Channel[] channels=Snapshot.channels(before);
      Protocol.applyC8Changes(link,before,batch->{
       for(int i=8;i<10;i++)batch.mute(i,!channels[i].isMuted());
      },unavailable,null,()->false);
     }else{
      byte[] imported=PresetArchive.read(new ByteArrayInputStream(Protocol.exportPresets(link,before,null)))[2];
      Protocol.restoreActivePreset(link,before,imported,unavailable,null);
     }
     throw new AssertionError("Expected failed backup");
    }catch(Protocol.BackupFailure expected){}
    if(!Arrays.equals(before,Protocol.downloadForDisplay(link,null).data))
     throw new AssertionError("Changed DSP before backup");
   }
  }finally{Files.delete(unavailable.toPath());}
 }
}
