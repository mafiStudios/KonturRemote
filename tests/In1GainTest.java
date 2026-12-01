package local.kontur.remote;
import java.io.*;import java.net.Socket;import java.nio.charset.StandardCharsets;import java.util.*;
public class In1GainTest{
 private static final long LOWER=Protocol.IN1_GAIN_275,UPPER=Protocol.IN1_GAIN_300;private static final HexFormat HEX=HexFormat.of();
 private static class Session extends Socket{final ByteArrayOutputStream request=new ByteArrayOutputStream();final ByteArrayInputStream response;Session(byte[] r){response=new ByteArrayInputStream(r);}@Override public InputStream getInputStream(){return response;}@Override public OutputStream getOutputStream(){return request;}@Override public void setSoTimeout(int ms){}}
 private static void require(boolean c,String m){if(!c)throw new AssertionError(m);}
 private static byte[] snapshot(long gain)throws Exception{byte[] d=SnapshotTest.capturedSnapshot(java.nio.file.Path.of("tests/replay.txt"));for(int i=0;i<4;i++)d[130+i]=(byte)(gain>>>(24-i*8));return d;}
 private static byte[] model(){return Arrays.copyOf("KonturAudio A8".getBytes(StandardCharsets.US_ASCII),128);}
 private static byte[] settingsResponse(byte[] data)throws IOException{ByteArrayOutputStream r=new ByteArrayOutputStream();r.write(new byte[]{(byte)0x9d,0x3a,0,0});for(int ix=0,off=0;off<data.length;ix++){int n=Math.min(506,data.length-off);byte[] b=new byte[n+6];b[4]=(byte)ix;System.arraycopy(data,off,b,6,n);long crc=Protocol.crc(b,4);for(int i=0;i<4;i++)b[i]=(byte)(crc>>>(8*i));r.write(b);off+=n;}return r.toByteArray();}
 private static Session writeSession(Queue<Session> q,byte[] data,byte[] ack)throws IOException{ByteArrayOutputStream r=new ByteArrayOutputStream();r.write(model());r.write(settingsResponse(data));byte[] status=new byte[108];long crc=Protocol.crc(status,4);for(int i=0;i<4;i++)status[i]=(byte)(crc>>>(8*i));r.write(status);r.write(ack);Session s=new Session(r.toByteArray());q.add(s);return s;}
 private static void queueRead(Queue<Session> q,byte[] data)throws IOException{q.add(new Session(model()));q.add(new Session(settingsResponse(data)));}
 private static void handshake(Session s)throws IOException{byte[] a=s.request.toByteArray();require(Arrays.equals(Arrays.copyOfRange(a,0,32),Protocol.frame(0x30,new byte[0])),"missing identify");require(Arrays.equals(Arrays.copyOfRange(a,32,64),Protocol.frame(0x41,new byte[0])),"missing settings");for(int i=64;i<95;i++)require(a[i]==1,"missing block ACK");require(Arrays.equals(Arrays.copyOfRange(a,95,127),Protocol.frame(0x24,new byte[]{0,0x43,3})),"missing status poll");}
 private static void tail(Session s,String expected)throws IOException{byte[] a=s.request.toByteArray(),w=HEX.parseHex(expected);require(a.length>=w.length&&Arrays.equals(Arrays.copyOfRange(a,a.length-w.length,a.length),w),"write tail mismatch: "+Protocol.hex(a));}
 private static void transition(long before,long target,long after,byte[] ack,String expected,boolean success)throws Exception{Queue<Session> q=new ArrayDeque<>();Session write=writeSession(q,snapshot(before),ack);queueRead(q,snapshot(after));try{byte[] result=Protocol.setVerifiedIn1Gain(q::remove,target,null);require(success&&Arrays.equals(result,snapshot(after)),"Unexpected successful readback");}catch(IOException e){require(!success&&e.getMessage().contains("не подтверждена"),"Unexpected failure: "+e);}handshake(write);tail(write,expected);require(q.isEmpty(),"Unexpected readback or repeat write");}
 private static void peq()throws Exception{
  byte[] before=snapshot(UPPER),expected=Snapshot.editPeqPreview(before,8,2,1000,1.5,3);Queue<Session> q=new ArrayDeque<>();Session write=writeSession(q,before,new byte[]{1,1});queueRead(q,expected);
  byte[] got=Protocol.setVerifiedPeq(q::remove,before,8,2,1000,1.5,3,null);require(Arrays.equals(expected,got)&&q.isEmpty(),"PEQ fresh readback");handshake(write);
  byte[] tail=new byte[96];System.arraycopy(PeqPreview.header(),0,tail,0,32);System.arraycopy(PeqPreview.payload(1,2,1000,1.5,3,0,0),0,tail,32,64);byte[] sent=write.request.toByteArray();require(Arrays.equals(Arrays.copyOfRange(sent,sent.length-96,sent.length),tail),"PEQ wire");
  writeSession(q,expected,new byte[0]);try{Protocol.setVerifiedPeq(q::remove,before,8,2,1000,1.5,3,null);throw new AssertionError("Stale band accepted");}catch(IOException expectedError){require(q.isEmpty(),"stale band wrote");}
  writeSession(q,before,new byte[]{1,1});queueRead(q,before);try{Protocol.setVerifiedPeq(q::remove,before,8,2,1000,1.5,3,null);throw new AssertionError("PEQ accepted unchanged readback");}catch(IOException expectedError){require(q.isEmpty(),"unexpected retry");}
 }
 private static void outputWrites()throws Exception{
  byte[] before=snapshot(UPPER);Queue<Session> q=new ArrayDeque<>();int newMute=1-Snapshot.channels(before)[8].muteRaw;byte[] muted=Snapshot.editDraft(before,8,0,Snapshot.DraftField.MUTE_RAW,newMute);
  Session mute=writeSession(q,before,new byte[]{1,0x10});queueRead(q,muted);require(Arrays.equals(muted,Protocol.setVerifiedMute(q::remove,before,8,newMute,null)),"Mute readback");handshake(mute);tail(mute,"7b297d7141ad100afb1104004525010000001180000000000000000000000000");require(q.isEmpty(),"Mute queue");
  byte[] packet=OutputControl.filter(8,true,false,65),bypass=before.clone();int off=5357;for(int st=0;st<4;st++)System.arraycopy(packet,10+30*st,bypass,off+2+20*st,20);System.arraycopy(packet,128,bypass,off+82,11);
  Session filter=writeSession(q,before,new byte[]{1,1});queueRead(q,bypass);require(Arrays.equals(bypass,Protocol.setVerifiedFilter(q::remove,before,8,true,false,65,null)),"Filter readback");handshake(filter);
  byte[] tail=new byte[171];System.arraycopy(OutputControl.filterHeader(),0,tail,0,32);System.arraycopy(packet,0,tail,32,139);byte[] sent=filter.request.toByteArray();require(Arrays.equals(Arrays.copyOfRange(sent,sent.length-171,sent.length),tail)&&q.isEmpty(),"Filter wire");
 }
 public static void main(String[] args)throws Exception{
  peq();outputWrites();String lower="7b29d0183672100a8000040044f5015f599a1000000000000000000000000000",upper="7b29c0fe1f2f130a8000040044f501699c0f1000000000000000000000000000";
  transition(UPPER,LOWER,LOWER,new byte[]{1,0x10},lower,true);transition(0x01699c10L,LOWER,LOWER,new byte[]{1,0x10},lower,true);transition(LOWER,UPPER,0x01699c10L,new byte[]{1,0x13},upper,true);transition(LOWER,UPPER,UPPER,new byte[]{1,0x13},upper,true);transition(UPPER,LOWER,LOWER,new byte[0],lower,true);transition(UPPER,LOWER,UPPER,new byte[]{1,0x10},lower,false);
  Queue<Session> q=new ArrayDeque<>();Session noop=writeSession(q,snapshot(UPPER),new byte[0]);require(Arrays.equals(Protocol.setVerifiedIn1Gain(q::remove,UPPER,null),snapshot(UPPER)),"No-op");handshake(noop);require(q.isEmpty(),"No-op queue");
  Session unsupported=writeSession(q,snapshot(0x01000000L),new byte[0]);try{Protocol.setVerifiedIn1Gain(q::remove,UPPER,null);throw new AssertionError("Unsupported baseline accepted");}catch(IOException e){require(e.getMessage().contains("вне проверенной пары"),"Wrong baseline error");}handshake(unsupported);require(q.isEmpty(),"Unsupported queue");
  try{Protocol.setVerifiedIn1Gain(q::remove,0x01000000L,null);throw new AssertionError("Bad target accepted");}catch(IllegalArgumentException expected){}
  System.out.println("PASS: KADSP session init, IN1 Gain, Mute, PEQ, crossover, readback and failure cases");
 }
}
