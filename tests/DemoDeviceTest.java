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
  for(Protocol.Connect other:new Protocol.Connect[]{
   Protocol.forDevice(connect,false,1,""),Protocol.forDevice(connect,false,0,"20010301_18"),
   Protocol.forDevice(connect,true,0,"")}){
   try{
    Protocol.switchPreset(other,initial,2,null);
    throw new AssertionError("Preset activation accepted a different device");
   }catch(java.io.IOException expected){
    require(expected.getMessage().contains("другой процессор"),"Rejected by identity check");
   }
   require(Arrays.equals(initial,Protocol.download(connect,null)),"Rejected activation left the preset unchanged");
  }
  require(Arrays.equals(initial,Protocol.switchPreset(Protocol.forDevice(connect,false,0,""),initial,1,null)),
   "Matching identity can open the same preset");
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
  revisedEqualizer(connect,Protocol.download(connect,null));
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
  liveChannels();
  System.out.println("DemoDeviceTest passed");
 }

 private static void liveChannels()throws Exception{
  DemoDevice device=new DemoDevice();
  int[] connections={0},reads={0};
  Protocol.Connect connect=()->{connections[0]++;return device.open();};
  Protocol.Log count=message->{if(message.contains("0x41")&&message.contains("(4 байта)"))reads[0]++;};
  byte[] confirmed;
  try(Protocol.LiveChannels session=new Protocol.LiveChannels(connect,count)){
   byte[] initial=session.snapshot();
   require(session.presets(null).length==10,"preset names share the live endpoint");
   Protocol.ChannelChanges mute=session.edit();
   mute.mute(0,true);
   require(Snapshot.channels(session.apply(mute))[0].isMuted(),"live Mute");
   require(session.poll().levels[0]==Double.NEGATIVE_INFINITY,"meter after live Mute");
   try{session.apply(mute);throw new AssertionError("stale batch accepted");}
   catch(java.io.IOException expected){}
   Protocol.ChannelChanges batch=session.edit();
   batch.gain(8,3);
   batch.delay(8,96);
   batch.polarity(8,true);
   batch.equalizer(8,new Protocol.PeqEdit(2,1200,2,3,PeqPreview.Type.LOW_SHELF,false));
   batch.filter(8,true,true,110,OutputControl.LINKWITZ,2);
   long[] levels=Snapshot.mixerLevels(initial,8);
   levels[1]=Snapshot.encode(-2);
   batch.mixer(8,levels);
   batch.compressor(8,new Protocol.CompressorSettings(10,4,19));
   batch.compressorTime(8,new double[]{20,90,0.2});
   batch.rename(0,"Микрофон");
   batch.digitalInput(true);
   confirmed=session.apply(batch);
   require(Snapshot.channels(confirmed)[8].delayRaw==96,"live batch delay");
   require(batch.recover(confirmed)==Protocol.Recovery.COMPLETE,"full read can verify a missing final answer");
   byte[] partial=confirmed.clone();
   partial[Snapshot.muteOffset(8)+4]=initial[Snapshot.muteOffset(8)+4];
   require(batch.recover(partial)==Protocol.Recovery.RETRYABLE,"partial write can preserve remaining changes");
   partial[0]++;
   require(batch.recover(partial)==Protocol.Recovery.CONFLICT,"preset changes prevent retry");
   require(connections[0]==1&&reads[0]==1,"one live connection and one full snapshot");
  }
  require(Arrays.equals(confirmed,Protocol.download(device::open,null)),"confirmed live snapshot matches independent read");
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

 private static void revisedEqualizer(Protocol.Connect connect,byte[] before)throws Exception{
  String[] exact={
   "e83515f8c6020105600001bda8a5fc7e27fa01c5a11cff05fa2201f8942200000082000000050001408f400000000000401172b020c49ba64014000000000000",
   "00a0de17c6020105600000fae90ffe05a15c0100e8a0ff047f8301faafd600000082000000050002408f400000000000401172b020c49ba64014000000000000",
   "f2c0b0b8c6020105600001000000fe06456100fad06aff052f9601f9ba9f00000082000000050003408f400000000000401172b020c49ba64014000000000000",
   "ffec4265c602010560000000000001000000ff101cd90000000000efe32700000082000000050004408f400000000000401172b020c49ba64014000000000000"
  };
  for(int type=1;type<=exact.length;type++)require(exact[type-1].equals(Protocol.hex(
   PeqPreview.bandPayload(1,1,1000,4.362,5,PeqPreview.Type.fromCode(type),false))),"KADSP alternate band type "+type);
  require(PeqPreview.coefficients(PeqPreview.Type.ALL_PASS_1,2000,4.362,0)[4]==0x00e0c9ec
   &&PeqPreview.coefficients(PeqPreview.Type.ALL_PASS_1,20000,4.362,0)[4]==0x0045c1b9
   &&PeqPreview.coefficients(PeqPreview.Type.ALL_PASS_1,22000,4.362,0)[4]==0x003d4087,"KADSP first-order all-pass pole");
  require("35c923dbc6020105600000f7464efe0ae9b500fe9e56ff09cb1001f4c5ff00000082000000050002408f4000000000004002e5604189374cc014000000000000".equals(Protocol.hex(
   PeqPreview.bandPayload(1,1,1000,2.362,-5,PeqPreview.Type.LOW_SHELF,false))),"KADSP shelf cut");
  require("2f7ee126c6020105600000ea8a3bfe0e885e01097658ff0d0a3201f2826700000082000000050002408f4000000000004002e5604189374c402e000000000000".equals(Protocol.hex(
   PeqPreview.bandPayload(1,1,1000,2.362,15,PeqPreview.Type.LOW_SHELF,false))),"KADSP shelf at +15 dB");

  java.util.List<Protocol.PeqEdit> batch=Arrays.asList(
   new Protocol.PeqEdit(1,5,0.182,15,PeqPreview.Type.LOW_SHELF,false),
   new Protocol.PeqEdit(15,22000,72.134,-40,PeqPreview.Type.HIGH_SHELF,true));
  byte[] changed=Protocol.setVerifiedPeqBands(connect,before,15,batch,null);
  Snapshot.Channel selected=Snapshot.channels(changed)[15];
  require(selected.eqBands[0].frequencyHz==5&&selected.eqBands[0].q==0.182&&selected.eqBands[0].gainDb==15,"minimum PEQ frequency and Q");
  require(selected.eqBands[14].frequencyHz==22000&&selected.eqBands[14].bypassed&&selected.eqBands[14].type==PeqPreview.Type.HIGH_SHELF,"last band, maximum frequency and bypass");
  require(!Snapshot.samePeqBand(before,changed,15,1)&&Snapshot.samePeqBand(before,changed,14,1),"edit only selected channel");
  double lower=Snapshot.channelResponseDb(selected,1000,-10),raised=Snapshot.channelResponseDb(selected,1000,15);
  require(Math.abs(raised-lower-25)<0.00001,"channel gain shifts response at the same frequency");

  java.util.List<Protocol.PeqEdit> reset=Arrays.asList(
   new Protocol.PeqEdit(1,1000,4.362,0,PeqPreview.Type.PEQ,false),
   new Protocol.PeqEdit(15,1000,4.362,0,PeqPreview.Type.PEQ,false));
  byte[] actual=Protocol.setVerifiedPeqBands(connect,changed,15,reset,null);
  require(Snapshot.channels(actual)[15].eqBands[14].type==PeqPreview.Type.PEQ,"reset last band");
  require(Snapshot.samePeqBand(before,actual,14,1),"reset preserves neighboring channels");
  require(OutputControl.filterEnabled(actual,15,false)
   &&Snapshot.channels(actual)[15].filterFrequencyBHz==Snapshot.channels(before)[15].filterFrequencyBHz,
   "reset preserves the active crossover");
  actual=Protocol.setChannelDelay(connect,actual,15,980,null);
  require(Snapshot.channels(actual)[15].delayRaw==980,"10.208 ms delay boundary");
  try{Protocol.setChannelDelay(connect,actual,15,981,null);throw new AssertionError("delay above boundary accepted");}
  catch(IllegalArgumentException expected){}
  actual=Protocol.setChannelGain(connect,actual,15,15,null);
  require(Math.abs(Snapshot.channels(actual)[15].gainDb-15)<0.001,"channel +15 dB");
  long[] mixer=Snapshot.mixerLevels(actual,15);
  mixer[0]=Snapshot.encode(-40);
  actual=Protocol.setMixerLevels(connect,actual,15,mixer,null);
  require(Snapshot.mixerLevels(actual,15)[0]==mixer[0],"mixer at −40 dB");
  mixer[0]=Snapshot.encode(-41);
  try{Protocol.setMixerLevels(connect,actual,15,mixer,null);throw new AssertionError("mixer below −40 accepted");}
  catch(IllegalArgumentException expected){}
 }
}
