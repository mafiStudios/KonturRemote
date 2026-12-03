package local.kontur.remote;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.net.Socket;
import java.nio.file.Files;
import java.util.Arrays;

public final class DemoDeviceTest {
 private static void require(boolean passed,String description){
  if(!passed)throw new AssertionError(description);
 }

 public static void main(String[] args)throws Exception{
  DemoDevice device=new DemoDevice();
  Protocol.Connect connect=device::open;
  try(Socket socket=connect.open()){
   require(!socket.isBound()&&!socket.isConnected(),"network isolation");
  }
  byte[] initial=Protocol.download(connect,null);
  byte[] current=initial;
  require(Protocol.activeSlot(current)==1,"initial slot");
  String[] names=Protocol.presets(connect);
  require(names.length==10&&"Старт".equals(names[0]),"preset list");
  try(Protocol.MeterSession meter=new Protocol.MeterSession(connect)){
   double first=meter.poll().levels[0];
   double second=meter.poll().levels[0];
   require(Double.isFinite(first)&&Double.isFinite(second)&&first!=second,"animated signal");
   current=Protocol.setVerifiedMute(connect,current,0,0,null);
   Protocol.MeterReading muted=meter.poll();
   require(Snapshot.channels(current)[0].isMuted()&&muted.levels[0]==Double.NEGATIVE_INFINITY,"input mute");
   require(muted.levels[8]==Double.NEGATIVE_INFINITY,"source mute follows routing");
   current=Protocol.setVerifiedMute(connect,current,0,1,null);
   require(!Snapshot.channels(current)[0].isMuted()&&Double.isFinite(meter.poll().levels[0]),"input unmute");
   current=Protocol.setVerifiedMute(connect,current,8,0,null);
   require(meter.poll().levels[8]==Double.NEGATIVE_INFINITY,"output mute");
   current=Protocol.setVerifiedMute(connect,current,8,1,null);
   current=Protocol.setMixerRoute(connect,current,0,false,null);
   require(meter.poll().levels[8]==Double.NEGATIVE_INFINITY,"routing disabled");
   current=Protocol.setMixerRoute(connect,current,1,true,null);
   require(Double.isFinite(meter.poll().levels[8]),"routing enabled");
   current=Protocol.setVerifiedCompressor(connect,current,8,new Protocol.CompressorSettings(-20,4,10),null);
   boolean compressed=false;
   for(int i=0;i<16;i++)compressed|=meter.poll().compression[0]>0;
   require(compressed,"compressor gain reduction");
  }
  current=Protocol.setVerifiedIn1Gain(connect,current,Protocol.IN1_GAIN_275,null);
  current=Protocol.setVerifiedOutputGain(connect,current,8,1.75,null);
  current=Protocol.setVerifiedOutputGain(connect,current,9,2,null);
  current=Protocol.setVerifiedDelay(connect,current,8,2,null);
  current=Protocol.setVerifiedDelay(connect,current,9,1,null);
  current=Protocol.setVerifiedPolarity(connect,current,0,true,null);
  current=Protocol.setVerifiedPolarity(connect,current,8,true,null);
  current=Protocol.setVerifiedMute(connect,current,8,0,null);
  current=Protocol.setVerifiedMute(connect,current,8,1,null);
  require(Snapshot.channels(current)[8].inverted,"inverted mute preserves polarity");
  current=Protocol.setVerifiedPeq(connect,current,0,1,80,0.8,3,null);
  current=Protocol.setVerifiedPeq(connect,current,15,15,10000,1.2,-4,null);
  current=Protocol.setVerifiedFilter(connect,current,8,true,true,90,3,null);
  current=Protocol.setVerifiedFilter(connect,current,15,false,true,8000,2,null);
  require(OutputControl.filterEnabled(current,8,true)&&OutputControl.filterEnabled(current,15,false),"filters");
  current=Protocol.setVerifiedDigitalInput(connect,current,true,null);
  current=Protocol.renameChannel(connect,current,0,"Микрофон",null);
  current=Protocol.renameChannel(connect,current,8,"Сабвуфер",null);
  Snapshot.Channel[] channels=Snapshot.channels(current);
  require("Микрофон".equals(channels[0].name)&&"Сабвуфер".equals(channels[8].name),"channel names");
  require(Protocol.digitalInput(current)==1,"digital input");
  require(Arrays.equals(current,Protocol.download(connect,null)),"refresh keeps changes");
  names=Protocol.renamePreset(connect,current,names,3,"Демо 3",null);
  require("Демо 3".equals(names[2]),"preset rename");
  byte[][] archive=PresetArchive.read(new ByteArrayInputStream(Protocol.exportPresets(connect,current,null)));
  require(archive.length==10&&"Демо 3".equals(Snapshot.name(archive[2],2,32)),"archive export");
  File backups=Files.createTempDirectory("kontur-demo-test-").toFile();
  try{
   byte[] imported=archive[2];
   byte[] restored=Protocol.restorePreset(connect,current,2,names[1],imported,backups,null);
   require("Демо 3".equals(Snapshot.name(restored,2,32)),"stored preset import");
   require(Arrays.equals(current,Protocol.download(connect,null)),"stored import leaves active settings");
   current=Protocol.switchPreset(connect,current,2,null);
   require(Protocol.activeSlot(current)==2&&"Демо 3".equals(Snapshot.name(current,2,32)),"activate stored preset");
   current=Protocol.restoreActivePreset(connect,current,archive[0],backups,null);
   require(Protocol.activeSlot(current)==2&&"Старт".equals(Snapshot.name(current,2,32)),"active preset import");
   require(backups.list().length==2,"backup before each import");
  }finally{
   for(File file:backups.listFiles())Files.delete(file.toPath());
   Files.delete(backups.toPath());
  }
  require(Arrays.equals(initial,Protocol.download(new DemoDevice()::open,null)),"new demo starts fresh");
  System.out.println("DemoDeviceTest passed");
 }
}
