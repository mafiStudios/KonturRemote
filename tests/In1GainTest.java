package local.kontur.remote;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class In1GainTest {
 private static final long LOWER=Protocol.IN1_GAIN_275, UPPER=Protocol.IN1_GAIN_300;
 private static final HexFormat HEX=HexFormat.of();

 private static class Session extends Socket {
  final ByteArrayOutputStream request=new ByteArrayOutputStream();
  final ByteArrayInputStream response;
  Session(byte[] response){this.response=new ByteArrayInputStream(response);}
  @Override public InputStream getInputStream(){return response;}
  @Override public OutputStream getOutputStream(){return request;}
  @Override public void setSoTimeout(int ms){}
 }

 private static void require(boolean condition,String message){
  if(!condition)throw new AssertionError(message);
 }

 private static byte[] snapshot(long gain)throws Exception{
  byte[] data=SnapshotTest.capturedSnapshot(java.nio.file.Path.of("tests/replay.txt"));
  for(int i=0;i<4;i++)data[130+i]=(byte)(gain>>>(24-i*8));
  return data;
 }

 private static void queueRead(Queue<Session> sessions,byte[] data)throws IOException{
  byte[] model=Arrays.copyOf("KonturAudio A8".getBytes(StandardCharsets.US_ASCII),128);
  sessions.add(new Session(model));
  ByteArrayOutputStream reply=new ByteArrayOutputStream();
  reply.write(new byte[]{(byte)0x9d,0x3a,0,0});
  for(int offset=0,index=0;offset<data.length;index++){
   int count=Math.min(506,data.length-offset);
   byte[] block=new byte[count+6];
   block[4]=(byte)index;
   System.arraycopy(data,offset,block,6,count);
   long crc=Protocol.crc(block,4);
   for(int i=0;i<4;i++)block[i]=(byte)(crc>>>(8*i));
   reply.write(block);
   offset+=count;
  }
  sessions.add(new Session(reply.toByteArray()));
 }

 private static void transition(long before,long target,long after,byte[] ack,String expected,boolean success)throws Exception{
  Queue<Session> sessions=new ArrayDeque<>();
  queueRead(sessions,snapshot(before));
  Session write=new Session(ack);
  sessions.add(write);
  queueRead(sessions,snapshot(after));
  try{
   byte[] result=Protocol.setVerifiedIn1Gain(sessions::remove,target,null);
   require(success&&Arrays.equals(result,snapshot(after)),"Unexpected successful readback");
  }catch(IOException error){
   require(!success&&error.getMessage().contains("не подтверждена"),"Unexpected failure: "+error);
  }
  require(Arrays.equals(write.request.toByteArray(),HEX.parseHex(expected)),"Write frame differed from capture");
  require(sessions.isEmpty(),"Unexpected readback or repeat write");
 }

 private static void peq()throws Exception{
  byte[] before=snapshot(UPPER);
  byte[] expected=Snapshot.editPeqPreview(before,8,2,1000,1.5,3);
  Queue<Session> sessions=new ArrayDeque<>();
  queueRead(sessions,before);
  Session write=new Session(new byte[]{1,1});
  sessions.add(write);queueRead(sessions,expected);
  byte[] readback=Protocol.setVerifiedPeq(sessions::remove,before,8,2,1000,1.5,3,null);
  require(Arrays.equals(expected,readback)&&sessions.isEmpty(),"PEQ fresh readback");
  byte[] sent=write.request.toByteArray();
  require(sent.length==96&&Arrays.equals(Arrays.copyOfRange(sent,0,32),PeqPreview.header())&&
   Arrays.equals(Arrays.copyOfRange(sent,32,96),PeqPreview.payload(1,2,1000,1.5,3,0,0)),"PEQ command bytes");
  queueRead(sessions,expected);
  try{
   Protocol.setVerifiedPeq(sessions::remove,before,8,2,1000,1.5,3,null);
   throw new AssertionError("Stale band accepted");
  }catch(IOException expectedError){require(sessions.isEmpty(),"Stale band should stop before writing");}
  queueRead(sessions,before);sessions.add(new Session(new byte[]{1,1}));queueRead(sessions,before);
  try{
   Protocol.setVerifiedPeq(sessions::remove,before,8,2,1000,1.5,3,null);
   throw new AssertionError("PEQ accepted unchanged readback");
  }catch(IOException expectedError){require(sessions.isEmpty(),"Unexpected retry after mismatch");}
 }

 private static void outputWrites()throws Exception{
  byte[] before=snapshot(UPPER);
  Queue<Session> sessions=new ArrayDeque<>();
  int newMute=1-Snapshot.channels(before)[8].muteRaw;
  byte[] muted=Snapshot.editDraft(before,8,0,Snapshot.DraftField.MUTE_RAW,newMute);
  queueRead(sessions,before);
  Session muteWrite=new Session(new byte[]{1,0x10});
  sessions.add(muteWrite);queueRead(sessions,muted);
  require(Arrays.equals(muted,Protocol.setVerifiedMute(sessions::remove,before,8,newMute,null)),"Mute readback");
  require(Arrays.equals(muteWrite.request.toByteArray(),OutputControl.mute(8,newMute))&&sessions.isEmpty(),"Mute wire");

  byte[] filter=OutputControl.filter(8,true,false,65);
  byte[] bypass=before.clone();
  int offset=5357;
  for(int stage=0;stage<4;stage++)System.arraycopy(filter,10+30*stage,bypass,offset+2+20*stage,20);
  System.arraycopy(filter,128,bypass,offset+82,11);
  queueRead(sessions,before);
  Session filterWrite=new Session(new byte[]{1,1});
  sessions.add(filterWrite);queueRead(sessions,bypass);
  require(Arrays.equals(bypass,Protocol.setVerifiedFilter(sessions::remove,before,8,true,false,65,null)),"Crossover readback");
  require(filterWrite.request.size()==171&&sessions.isEmpty(),"Crossover wire length");
  require(!Snapshot.hasHighPass(Snapshot.channels(bypass)[8]),"Bypass should disappear from response");
 }
 public static void main(String[] args)throws Exception{
  peq();outputWrites();
  String lower="7b29d0183672100a8000040044f5015f599a1000000000000000000000000000";
  String upper="7b29c0fe1f2f130a8000040044f501699c0f1000000000000000000000000000";
  transition(UPPER,LOWER,LOWER,new byte[]{1,0x10},lower,true);
  transition(0x01699c10L,LOWER,LOWER,new byte[]{1,0x10},lower,true);
  transition(LOWER,UPPER,0x01699c10L,new byte[]{1,0x13},upper,true);
  transition(LOWER,UPPER,UPPER,new byte[]{1,0x13},upper,true);
  transition(UPPER,LOWER,LOWER,new byte[0],lower,true);
  transition(UPPER,LOWER,UPPER,new byte[]{1,0x10},lower,false);
  Queue<Session> sessions=new ArrayDeque<>();
  queueRead(sessions,snapshot(UPPER));
  require(Arrays.equals(Protocol.setVerifiedIn1Gain(sessions::remove,UPPER,null),snapshot(UPPER)),"No-op snapshot");
  require(sessions.isEmpty(),"No-op opened extra connection");
  queueRead(sessions,snapshot(0x01000000L));
  try{
   Protocol.setVerifiedIn1Gain(sessions::remove,UPPER,null);
   throw new AssertionError("Unexpected baseline accepted");
  }catch(IOException expected){
   require(expected.getMessage().contains("вне проверенной пары"),"Incorrect baseline failure");
  }
  require(sessions.isEmpty(),"Unsupported baseline opened extra connection");
  try{
   Protocol.setVerifiedIn1Gain(sessions::remove,0x01000000L,null);
   throw new AssertionError("Unexpected target accepted");
  }catch(IllegalArgumentException expected){}
  System.out.println("PASS: verified IN1 write, restore, missing ACK, wrong readback, no-op and bounds");
 }
}

