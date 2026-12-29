package local.kontur.remote;

import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.Arrays;

public final class SlotImportTest {
 private interface Attempt {void run()throws IOException;}
 private static void reject(Attempt attempt)throws IOException{
  try{attempt.run();throw new AssertionError("Invalid input accepted");}catch(IOException expected){}
 }
 private static void notSent(Attempt attempt)throws IOException{
  try{attempt.run();throw new AssertionError("Write accepted");}catch(Protocol.SlotNotSent expected){}
 }
 private static void check(boolean ok){if(!ok)throw new AssertionError();}
 private static final class Peer implements Protocol.Connect {
  final DemoDevice demo;
  final boolean c8;
  final byte[] displayed;
  String[] names;
  int opens;
  boolean dropVerification;
  Peer(boolean c8)throws IOException{
   this.c8=c8;
   demo=c8?new DemoDevice(new FileInputStream("app/src/main/assets/demo/c8-addresses.txt")):new DemoDevice();
   try(Protocol.LiveChannels live=new Protocol.LiveChannels(demo::open,null,true)){
    displayed=live.snapshot();
    names=live.presets(null);
   }
  }
  public Socket open()throws IOException{
   if(++opens==2&&dropVerification)throw new IOException("lost verification");
   return demo.open();
  }
  byte[] stored(int slot)throws IOException{
   return Protocol.exportSlot(demo::open,displayed,c8,slot,names[slot-1],null);
  }
  String[] apply(int slot,byte[] asw,File dir,boolean skip)throws IOException{
   return Protocol.importSlot(this,displayed,names,slot,asw,dir,skip,null,()->false);
  }
 }
 private static void test(boolean c8,Path dir)throws IOException{
  Peer peer=new Peer(c8);
  byte[][] archive=PresetArchive.collect(10,peer::stored);
  byte[] previous=archive[3].clone();
  ByteBuffer.wrap(archive[1]).putInt(Snapshot.gainOffset(0)+2,(int)Snapshot.encode(-6));
  String model=c8?"C8":"A8";
  byte[] file=PresetArchive.encodeAsw(model,archive);
  byte[] asw=PresetArchive.readKapaAsw(model,new ByteArrayInputStream(file))[1];
  String name=Protocol.validateImport(peer.displayed,c8,asw);
  check(name.equals(peer.names[1]));
  reject(()->Protocol.validateImport(peer.displayed,!c8,asw));
  byte[] map=asw.clone();map[Snapshot.gainOffset(0)]^=1;
  byte[] excessive=asw.clone();
  ByteBuffer.wrap(excessive).putInt(Snapshot.gainOffset(0)+2,(int)Snapshot.encode(18));
  byte[] blank=asw.clone();Arrays.fill(blank,0,32,(byte)0);
  for(byte[] invalid:new byte[][]{null,map,excessive,blank,new byte[15029],new Peer(!c8).stored(2)}){
   reject(()->Protocol.validateImport(peer.displayed,c8,invalid));
   notSent(()->peer.apply(4,invalid,dir.toFile(),false));
  }
  notSent(()->peer.apply(1,asw,dir.toFile(),false));
  byte[] active4=peer.displayed.clone();active4[0]=4;
  notSent(()->Protocol.importSlot(peer,active4,peer.names,4,asw,dir.toFile(),false,null,()->false));
  notSent(()->Protocol.importSlot(peer,peer.displayed,peer.names,4,asw,dir.toFile(),false,null,()->true));
  check(peer.opens==0);
  String[] stale=peer.names.clone();stale[1]="stale";
  notSent(()->Protocol.importSlot(peer,peer.displayed,stale,4,asw,dir.toFile(),false,null,()->false));
  try{peer.apply(4,asw,null,false);throw new AssertionError("Missing backup");}
  catch(Protocol.BackupFailure expected){}
  check(Arrays.equals(previous,peer.stored(4)));
  String[] expected=peer.names.clone();expected[3]=name;
  peer.names=peer.apply(4,asw,dir.toFile(),false);
  check(Arrays.equals(expected,peer.names)&&Arrays.equals(asw,peer.stored(4)));
  try(Protocol.LiveChannels live=new Protocol.LiveChannels(peer.demo::open,null,true)){
   check(Arrays.equals(peer.displayed,live.snapshot())&&Arrays.equals(peer.names,live.presets(null)));
  }
  File[] files=dir.toFile().listFiles();
  check(files!=null&&files.length==1&&Arrays.equals(previous,Files.readAllBytes(files[0].toPath())));
  Files.delete(files[0].toPath());
  Peer broken=new Peer(c8);
  broken.dropVerification=true;
  try{broken.apply(4,asw,null,true);throw new AssertionError("Missing verification");}
  catch(IOException expectedFailure){check(!(expectedFailure instanceof Protocol.SlotNotSent));}
  check(broken.opens==2);
  broken.names=expected;
  check(Arrays.equals(asw,broken.stored(4)));
  System.out.println(model+" ASW from KAPA: checks, copy, readback, failure without retry OK");
 }
 public static void main(String[] args)throws Exception{
  Path dir=Files.createTempDirectory("slot-import");
  try{test(false,dir);test(true,dir);}finally{Files.deleteIfExists(dir);}
 }
}
