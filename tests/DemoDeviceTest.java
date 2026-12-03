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
  newChannelControls(connect,current);
  current=Protocol.download(connect,null);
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

 private static void newChannelControls(Protocol.Connect connect,byte[] before)throws Exception{
  String mixer="7b29bfc702430a0aae1a0400020900f8bc9c0781000000000000000000000000";
  require(mixer.equals(Protocol.hex(Protocol.mixerPacket(9,1,Snapshot.encode(-0.25),10))),"KADSP OUT2 mixer −0.25 dB");
  require("6d6baab9930f494e382074657374000000000000000000000000000000000000000000000000".equals(
   Protocol.hex(Protocol.channelNamePacket(7,"IN8 test"))),"KADSP IN8 channel name");
  require("7b29d8d2fd880f0a4e3a04004519010000001189000000000000000000000000".equals(
   Protocol.hex(Protocol.mutePacket(17,1,15))),"KADSP OUT10 unmute");
  require("c4a122e51b17010560000000000000000000010000000000000000000000000004b2000000050100408f400000000000401172b020c49ba60000000000000000".equals(
   Protocol.hex(PeqPreview.payload(2,1,1000,4.362,0,1,0))),"KADSP PEQ bypass");
  String linkwitz="4a5e9777ec190405600000000000ff008b1b00ff74e50000000000fee9c90000602f00000005600000000000ff008b1b00ff74e50000000000fee9c90000603400000005600000000000000000000100000000000000000000000000603900000005600000000000000000000100000000000000000000000000603e000000050000024050400000000000";
  require(linkwitz.equals(Protocol.hex(OutputControl.filter(9,true,true,65,OutputControl.LINKWITZ,2))),"KADSP Linkwitz 12");
  String steepLinkwitz="a8fd3f0eec190405600000ff952ffe00d5a200ff952fff00d50b01ff29c60000602f00000005600000feff21fe0201bd00feff21ff02012601fdfdac0000603400000005600000ff952ffe00d5a200ff952fff00d50b01ff29c60000603900000005600000feff21fe0201bd00feff21ff02012601fdfdac0000603e000000050000084050400000000000";
  require(steepLinkwitz.equals(Protocol.hex(OutputControl.filter(9,true,true,65,OutputControl.LINKWITZ,8))),"KADSP Linkwitz 48");
  String bessel="c45a4072ec190405600000ff0f23fe01e1b900ff0f23ff01e12201fe1db00000602f00000005600000000000ff008b1b00ff74e50000000000fee9c90000603400000005600000000000000000000100000000000000000000000000603900000005600000000000000000000100000000000000000000000000603e000000050002034050400000000000";
  require(bessel.equals(Protocol.hex(OutputControl.filter(9,true,true,65,OutputControl.BESSEL,3))),"KADSP Bessel 18");
  require(Protocol.attackWord(100)==0x88ad&&Protocol.attackWord(200)==0x444d,"KADSP attack coefficients");
  require(Protocol.releaseWord(2)==0x134d5&&Protocol.releaseWord(10)==0x3dc4&&Protocol.releaseWord(1500)==105&&Protocol.releaseWord(1700)==93,"KADSP release coefficients");

  byte[] current=Protocol.renameChannel(connect,before,7,"Тест 8",null);
  current=Protocol.renameChannel(connect,current,17,"Оптика правая",null);
  require("Оптика правая".equals(Snapshot.channels(current)[17].name),"rename TOSLINK");
  current=Protocol.setVerifiedMute(connect,current,17,0,null);
  require(Snapshot.channels(current)[17].isMuted(),"mute TOSLINK");
  current=Protocol.setVerifiedMute(connect,current,17,1,null);
  long[] levels=Snapshot.mixerLevels(current,17);
  levels[0]=Snapshot.encode(-10.25);
  levels[1]=Snapshot.encode(-0.25);
  levels[7]=0;
  current=Protocol.setMixerLevels(connect,current,17,levels,null);
  require(Arrays.equals(levels,Snapshot.mixerLevels(current,17)),"apply multiple fader levels and bypasses in one output");
  current=Protocol.setChannelDelay(connect,current,7,10,null);
  require(Snapshot.channels(current)[7].delayRaw==10,"input delay 0.104 ms");
  current=Protocol.setChannelGain(connect,current,17,-4.5,null);
  require(Math.abs(Snapshot.channels(current)[17].gainDb+4.5)<0.001,"TOSLINK gain");
  current=Protocol.setVerifiedPeq(connect,current,15,15,9000,1.2,-4,true,null);
  require(Snapshot.channels(current)[15].eqBands[14].bypassed,"bypass band 15");
  current=Protocol.setVerifiedPeq(connect,current,15,15,9000,1.2,-4,false,null);
  require(!Snapshot.channels(current)[15].eqBands[14].bypassed,"enable band 15 with saved values");
  current=Protocol.setVerifiedFilter(connect,current,9,true,true,65,OutputControl.LINKWITZ,2,null);
  require(OutputControl.filterFamily(current,9,true)==OutputControl.LINKWITZ,"apply Linkwitz HPF");
  current=Protocol.setVerifiedCompressor(connect,current,9,new Protocol.CompressorSettings(20,16,20),null);
  require(Protocol.compressorSettings(current,9).ratio==16,"limiter mode");
  double[] times={20,90,0.2};
  byte[][] timingPackets=Protocol.compressorTimingPackets(current,9,times);
  require("12bd1b080045c40000444d000021c000c80384".equals(Protocol.hex(Arrays.copyOfRange(timingPackets[0],7,26))),"KADSP attack and hold packet body");
  require("0ccb1b040045c6000134d50002".equals(Protocol.hex(Arrays.copyOfRange(timingPackets[1],7,20))),"KADSP release packet body");
  current=Protocol.setCompressorTimes(connect,current,9,times,null);
  require(Arrays.equals(times,Protocol.compressorTimes(current,9)),"write and read all compressor times");
 }
}
