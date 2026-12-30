package local.kontur.remote;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.util.Arrays;

/** Exercise the production slot transaction against the offline A8 and C8 peers. */
public final class C8StoredPresetTest {
 private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 private static final class Peer implements Protocol.Connect {
  final DemoDevice demo;
  final boolean c8;
  final byte[] active;
  final String[] names;
  int headers,packets,opens,dropAfter=-1;
  Peer(boolean c8)throws IOException{
   this.c8=c8;
   demo=c8?new DemoDevice(new FileInputStream("app/src/main/assets/demo/c8-addresses.txt")):new DemoDevice();
   try(Protocol.LiveChannels live=new Protocol.LiveChannels(demo::open,null,true)){
    active=live.snapshot();
    names=live.presets(null);
   }
  }
  byte[] stored(String name)throws IOException{return Protocol.exportSlot(demo::open,active,c8,4,name,null);}
  public Socket open()throws IOException{
   opens++;
   Socket peer=demo.open();
   return new Socket(){
    boolean uploading,drop;
    final OutputStream output=new ByteArrayOutputStream(){
     public void flush()throws IOException{
      byte[] message=toByteArray();reset();
      if(message.length==0)return;
      if(message.length==32){
       check(message[1]!=0x45&&message[1]!=0x48,"Active DSP write");
       if(message[1]==0x40||message[1]==0x44){
        check(message[10]==4,"Wrong slot");
        headers++;uploading=true;
       }
      }else if(uploading)packets++;
      peer.getOutputStream().write(message);
      peer.getOutputStream().flush();
      if(uploading&&packets==dropAfter)drop=true;
     }
    };
    public InputStream getInputStream()throws IOException{
     return new FilterInputStream(peer.getInputStream()){
      public int read(byte[] b,int at,int len)throws IOException{return drop?-1:super.read(b,at,len);}
      public int read()throws IOException{return drop?-1:super.read();}
     };
    }
    public OutputStream getOutputStream(){return output;}
    public void setSoTimeout(int millis){}
    public void close()throws IOException{peer.close();super.close();}
   };
  }
  String[] store(boolean rename,File dir,boolean skip)throws IOException{
   return Protocol.storeSlot(this,active,names,4,"Тест",rename,dir,skip,null,()->false);
  }
 }

 private static void successful(boolean c8,boolean rename,Path dir)throws IOException{
  Peer peer=new Peer(c8);
  byte[] previous=peer.stored(peer.names[3]);
  byte[] expected=rename?previous.clone():Arrays.copyOfRange(peer.active,2,Protocol.SIZE);
  System.arraycopy(Protocol.presetNamePacket("Тест"),4,expected,0,32);
  String[] updated=peer.store(rename,dir.toFile(),false);
  check("Тест".equals(updated[3])&&!updated[3].equals(peer.names[3]),"Reported name");
  check(Arrays.equals(expected,peer.stored("Тест")),"Wrong ASW after store");
  check(peer.headers==1&&peer.packets==(rename?1:30)&&peer.opens==2,"Unexpected transmission");
  File[] files=dir.toFile().listFiles();
  check(files!=null&&files.length==1&&Arrays.equals(previous,Files.readAllBytes(files[0].toPath())),"Backup mismatch");
  Files.delete(files[0].toPath());
 }

 private static void failures(boolean c8,Path dir)throws IOException{
  Peer peer=new Peer(c8);
  for(int slot:new int[]{0,1,11}){
   try{Protocol.storeSlot(peer,peer.active,peer.names,slot,"Test",false,dir.toFile(),false,null,()->false);
    throw new AssertionError("Invalid slot");}catch(Protocol.SlotNotSent expected){}
  }
  check(peer.opens==0,"Invalid slot opened socket");
  String[] changed=peer.names.clone();changed[3]="new";
  try{Protocol.storeSlot(peer,peer.active,changed,4,"Test",false,dir.toFile(),false,null,()->false);
   throw new AssertionError("Stale list");}catch(Protocol.SlotNotSent expected){}
  File unavailable=dir.resolve("missing").toFile();
  try{peer.store(false,unavailable,false);throw new AssertionError("Backup error ignored");}
  catch(Protocol.BackupFailure expected){}
  check(peer.headers==0,"Premature write");
  peer.store(false,unavailable,true);
  check(peer.headers==1,"Explicit skip");
  for(int cut:new int[]{0,1,14,30}){
   Peer broken=new Peer(c8);
   broken.dropAfter=cut;
   try{broken.store(cut==1,null,true);throw new AssertionError("Lost ACK confirmed");}
   catch(Protocol.SlotNotSent e){check(cut==0,"Lost payload ACK classified as not sent");}
   catch(IOException e){check(cut!=0&&e.getCause() instanceof EOFException,"Unexpected failure "+e);}
   check(broken.headers==1&&broken.opens==1&&broken.packets==cut,"Replay after disconnect");
  }
 }

 private static void delayBounds(boolean c8)throws IOException{
  byte[] before=new Peer(c8).active;
  int eq=Snapshot.peqOffset(8,1),hp=OutputControl.offset(8,true),lp=OutputControl.offset(8,false);
  Snapshot.requireSafePreset(before);
  for(int pos:new int[]{eq+2,eq+10,eq+22,eq+24,eq+40,hp+2,hp+62,lp+10,lp+85}){
   byte[] broken=before.clone();
   broken[pos]^=0x40;
   try{Snapshot.requireSafePreset(broken);throw new AssertionError("Unsafe preset "+pos);}
   catch(IOException expected){}
   try{Protocol.validateImport(before,c8,Arrays.copyOfRange(broken,2,broken.length));throw new AssertionError("Unsafe ASW "+pos);}
   catch(IOException expected){}
  }
    if(c8){
     check(ChannelLinks.shiftedDelay(false,true,true,0,2800,100)==2880,"C8 link limit");
     for(int i=8;i<16;i++){
      Protocol.ChannelChanges edits=new Protocol.ChannelChanges(before);
      edits.delay(i,2880);
      check(Snapshot.channels(before)[i].delayAddress==0x540+i-8,"C8 delay address "+i);
      byte[] imported=before.clone();
      java.nio.ByteBuffer.wrap(imported).putInt(Snapshot.gainOffset(i)+14,2880);
      Snapshot.requireSafePreset(imported);
      java.nio.ByteBuffer.wrap(imported).putInt(Snapshot.gainOffset(i)+14,2881);
      try{Snapshot.requireSafePreset(imported);throw new AssertionError("C8 excessive stored delay");}
      catch(IOException expected){}
      if(!Snapshot.validDelay(before,i,2880)||Snapshot.validDelay(before,i,2881))throw new AssertionError("C8 maximum");
     }
     if(Snapshot.validDelay(before,0,981)||Snapshot.validDelay(before,16,981))throw new AssertionError("Extended non-output");
    }else{
     try{new Protocol.ChannelChanges(before).delay(8,2880);throw new AssertionError("Extended A8");}
     catch(IllegalArgumentException expected){}
    }
 }
 public static void main(String[] args)throws Exception{
  delayBounds(false);delayBounds(true);
  Path dir=Files.createTempDirectory("slot-copy-");
  try{
   for(boolean c8:new boolean[]{false,true}){
    for(boolean rename:new boolean[]{false,true})successful(c8,rename,dir);
    failures(c8,dir);
   }
  }finally{Files.delete(dir);}
  System.out.println("PASS A8/C8 save, rename, copy, guard and interrupted write");
 }
}
