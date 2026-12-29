package local.kontur.remote;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
import static local.kontur.remote.PaAdaptiveTest.*;

/** Scripted TCP peer. Every operation must use a single connection and one upload at most. */
public final class PaStoredPresetTest {
 enum Outcome { OK, FINAL9, BACKUP_FAILED, SKIP, SWITCH, LOST_MIDDLE, LOST_FINAL, WRONG_RESULT }
 static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static void scenario(int model,boolean rename,Outcome outcome)throws Exception{
  String label="PA"+model+" "+(rename?"rename":"store")+" "+outcome;
  PaDemoDevice demo=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin"));
  PaProtocol.State state=demo.state();
  byte[] initial=state.settings.clone(),names=state.slots.clone();
  PaEditor ed=new PaEditor(state);
  byte[] stored=ed.gain(14,-7.25).data.clone();
  System.arraycopy(names,32,stored,2,32);
  String title="Тест "+model;
  byte[] desired=ed.named(title);
  if(rename)System.arraycopy(stored,34,desired,34,stored.length-34);
  byte[] updated=names.clone();
  System.arraycopy(desired,2,updated,32,32);
  ByteArrayOutputStream rx=new ByteArrayOutputStream();
  rx.write(state.identity);
  int seq=transfer(rx,10,names);
  int start=32+32+(seq-11)*5;
  int next=transfer(rx,seq,stored);
  start+=32+(next-seq-1)*5;
  byte[] active=initial.clone();
  if(outcome==Outcome.SWITCH)active[0]=3;
  seq=transfer(rx,next,active);
  int writeAt=start+32+(seq-next-1)*5;
  rx.write(ack(8,seq,0));
  int length=rename?32:desired.length+2;
  int blocks=(length+502)/503;
  int attempted=0;
  for(int id=0;id<blocks;id++){
   attempted++;
   boolean last=id==blocks-1;
   if((outcome==Outcome.LOST_MIDDLE&&id==2)||(outcome==Outcome.LOST_FINAL&&last))break;
   rx.write(ack(last&&outcome!=Outcome.FINAL9?7:9,++seq,11+id));
   if(last){
    seq=transfer(rx,seq+1,outcome==Outcome.WRONG_RESULT?stored:desired);
    seq=transfer(rx,seq,initial);
    transfer(rx,seq,updated);
   }
  }
  Wire wire=new Wire(rx.toByteArray());
  File dir=Files.createTempDirectory("pa-slot-").toFile();
  try{
   int[] calls={0};
   Protocol.Connect connect=()->{calls[0]++;return wire;};
   boolean skip=outcome==Outcome.SKIP;
   boolean success=outcome==Outcome.OK||outcome==Outcome.FINAL9||skip;
   try{
    File folder=skip||outcome==Outcome.BACKUP_FAILED?new File(dir,"missing"):dir;
    PaProtocol.State after=PaProtocol.storeSlot(connect,state,2,title,rename,folder,skip,null,()->false);
    require(success&&Arrays.equals(updated,after.slots)&&Arrays.equals(initial,after.settings),label);
    require(wire.in.available()==0,label+" incomplete verification");
   }catch(Protocol.BackupFailure e){require(outcome==Outcome.BACKUP_FAILED,label);}
   catch(PaProtocol.SlotChanged e){require(outcome==Outcome.SWITCH,label);}
   catch(IOException e){
    if(success||e instanceof PaProtocol.NotSent||!e.getMessage().contains("не подтверждена"))throw e;
   }
   require(calls[0]==1&&Arrays.equals(initial,state.settings)&&Arrays.equals(names,state.slots),label+" stale state");
   File[] files=dir.listFiles();
   require(files!=null&&files.length==(skip||outcome==Outcome.BACKUP_FAILED?0:1),label+" backup count");
   if(files.length!=0)require(files[0].getName().startsWith("Kontur-slot-PA"+model+"-")&&
     Arrays.equals(Files.readAllBytes(files[0].toPath()),Arrays.copyOfRange(stored,2,stored.length)),label+" backup");
   byte[] sent=wire.out.toByteArray();
   if(outcome==Outcome.BACKUP_FAILED||outcome==Outcome.SWITCH){
    require(sent.length==(outcome==Outcome.BACKUP_FAILED?start:writeAt),label+" unexpected write");
    return;
   }
   require(sent[writeAt+1]==(rename?0x44:0x40)&&Protocol.le(sent,writeAt+7)==length&&Protocol.le(sent,writeAt+11)==2,label);
   ByteArrayOutputStream payload=new ByteArrayOutputStream();
   int p=writeAt+32;
   for(int i=0;i<attempted;i++){
    int size=Math.min(503,length-i*503);
    require(sent[p+1]==6&&sent[p+3]==11+i,label+" packet number");
    byte[] packet=Arrays.copyOfRange(sent,p+5,p+9+size);
    Protocol.check(packet);
    payload.write(packet,4,size);
    p+=9+size;
   }
   if(outcome==Outcome.LOST_MIDDLE||outcome==Outcome.LOST_FINAL)require(sent.length==p,label+" repeated write");
   if(outcome!=Outcome.LOST_MIDDLE){
    byte[] bytes=payload.toByteArray();
    if(!rename)require(Protocol.le(bytes,0)==length,label+" length");
    require(Arrays.equals(Arrays.copyOfRange(bytes,rename?0:4,bytes.length),
      Arrays.copyOfRange(desired,2,rename?34:desired.length)),label+" payload");
   }
  }finally{
   for(File f:dir.listFiles())Files.delete(f.toPath());
   Files.delete(dir.toPath());
  }
 }
 static void guards(int model)throws Exception{
  PaDemoDevice demo=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin"));
  demo.select(3);
  PaProtocol.State state=demo.state();
  Protocol.Connect never=()->{throw new AssertionError("PA"+model+" opened a connection");};
  for(boolean rename:new boolean[]{false,true}){
   for(int slot:new int[]{0,1,3,state.names.length+1}){
    try{
     PaProtocol.storeSlot(never,state,slot,"Name",rename,null,true,null,()->false);
     throw new AssertionError("Unprotected slot "+slot);
    }catch(IOException expected){}
   }
   try{
    PaProtocol.storeSlot(never,state,2,"Name",rename,null,true,null,()->true);
    throw new AssertionError("Cancelled call accepted");
   }catch(PaProtocol.NotSent expected){}
   ByteArrayOutputStream rx=new ByteArrayOutputStream();
   byte[] foreign=state.identity.clone();
   foreign[4]^=1;
   rx.write(foreign);
   Wire wire=new Wire(rx.toByteArray());
   try{
    PaProtocol.storeSlot(()->wire,state,2,"Name",rename,null,true,null,()->false);
    throw new AssertionError("Foreign PA accepted");
   }catch(PaProtocol.NotSent expected){
    require(wire.out.size()==32&&wire.out.toByteArray()[1]==0x30,"Unexpected traffic to foreign DSP");
   }
  }
 }
 public static void main(String[] args)throws Exception{
  guards(6);guards(8);
  if(args.length==1&&args[0].equals("guards"))return;
  for(int model:new int[]{6,8})for(boolean rename:new boolean[]{false,true})for(Outcome outcome:Outcome.values()){
   if(rename&&(outcome==Outcome.FINAL9||outcome==Outcome.LOST_MIDDLE))continue;
   scenario(model,rename,outcome);
  }
 }
}
