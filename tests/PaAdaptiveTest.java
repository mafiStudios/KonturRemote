package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.*;
public class PaAdaptiveTest {
 static class Wire extends Socket {
  final InputStream in;
  final ByteArrayOutputStream out=new ByteArrayOutputStream();
  Wire(byte[] data){in=new ByteArrayInputStream(data);}
  public InputStream getInputStream(){return in;}
  public OutputStream getOutputStream(){return out;}
  public void setSoTimeout(int ms){}
  public void setTcpNoDelay(boolean on){}
 }
 static byte[] ack(int type,int seq,int id){
  return new byte[]{(byte)174,(byte)type,(byte)seq,(byte)id,(byte)(174+type+seq+id)};
 }
 static byte[] frame(int n,int size,int slotPos)throws Exception{
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  out.write(ack(5,n,0));
  byte[] len=ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).putInt(size).array();
  len[4]=(byte)(len[0]+len[1]+len[2]+len[3]);out.write(len);
  byte[] data=new byte[size+4];if(slotPos+2<=size)data[slotPos+4]=1;
  ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt((int)Protocol.crc(data,4));
  out.write(data);out.write(ack(7,n+1,0));return out.toByteArray();
 }
 static void test(int model,int size,int status,boolean valid)throws Exception{
  PaDemoDevice dev=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin"));
  PaProtocol.State s=dev.state();
  ByteArrayOutputStream input=new ByteArrayOutputStream();
  input.write(s.identity);
  input.write(frame(10,size,model==6?96:104));
  input.write(ack(8,12,0));
  input.write(ack(status,13,11));
  Wire wire=new Wire(input.toByteArray());
  try(PaProtocol.Live live=new PaProtocol.Live(()->wire,null)){
   if(live.poll(s).length!=size)throw new AssertionError("meter length");
   PaEditor.Change filter=new PaEditor(s).filter(14,true,500,0,2,true);
   try{
    PaProtocol.State result=live.edit(s,filter,()->false);
    if(!valid||!Arrays.equals(result.settings,filter.data))throw new AssertionError("status "+status);
   }catch(IOException e){if(valid)throw e;}
  }
 }
 static void checkSlotsAndTimeout()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  for(int count:new int[]{1,6,10,12,16}){
   byte[] id=s.identity.clone();id[28]=(byte)count;
   PaProtocol.State test=new PaProtocol.State(id,s.settings,new byte[count*32],s.meters);
   if(test.names.length!=count)throw new AssertionError();
   try{new PaProtocol.State(id,s.settings,new byte[count*32+1],s.meters);throw new AssertionError();}
   catch(IOException expected){}
  }
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
      PaProtocol.Live live=new PaProtocol.Live(()->new Socket(server.getInetAddress(),server.getLocalPort()),null)){
   long start=System.nanoTime();
   try{live.edit(s,new PaEditor(s).mute(14,true),()->false);throw new AssertionError();}
   catch(PaProtocol.NotSent expected){
    long ms=(System.nanoTime()-start)/1000000;
    if(ms>2000)throw new AssertionError("Reconnect blocked queue: "+ms);
    System.out.println("Silent peer, no write: "+ms+" ms");
   }
  }
 }
 static void interruptedReadAndAck()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  byte[] f=frame(10,142,96);
  byte[] bad=f.clone();bad[29]^=1;
  for(byte[] data:new byte[][]{bad,Arrays.copyOf(f,24),new byte[0]}){
   Wire wire=new Wire(data);
   try{new PaProtocol(wire).readData(0x24,0);throw new AssertionError("Bad packet");}
   catch(IOException expected){}
  }
  for(int mode=0;mode<3;mode++){
   ByteArrayOutputStream input=new ByteArrayOutputStream();
   input.write(s.identity);input.write(f);input.write(ack(8,12,0));
   if(mode==1)input.write(ack(9,14,11));
   if(mode==2)input.write(ack(9,13,12));
   Wire wire=new Wire(input.toByteArray());
   int[] opens={0};
   try(PaProtocol.Live live=new PaProtocol.Live(()->{opens[0]++;return wire;},null)){
    PaEditor.Change filter=new PaEditor(s).filter(14,true,500,0,2,true);
    try{live.edit(s,filter,()->false);throw new AssertionError("Wrong ACK accepted");}
    catch(PaProtocol.NotSent wrong){throw new AssertionError("Write was sent");}
    catch(IOException expected){}
    if(opens[0]!=1)throw new AssertionError("Replayed uncertain write");
   }
  }
 }
 static void feedbackAndSchedule()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  byte[] data=new byte[138];data[96]=8;data[98]=1;data[99]=12;
  data[113]=3;data[124]=4;data[129]=5;data[130]=6;
  if(PaProtocol.activeSlot(s.identity,data)!=8 ||
     !PaProtocol.feedback(s.identity,data).equals(" 1/12 3/10 4/4 5/6"))throw new AssertionError();
  data[98]=(byte)200;
  if(!PaProtocol.feedback(s.identity,data).contains("?200"))throw new AssertionError();
  try(PaProtocol.Live live=new PaProtocol.Live(()->{throw new AssertionError();},null)){
   if(live.meterCommand(1)!=36||live.meterCommand(3000000000L)!=37||
      live.meterCommand(3100000000L)!=36)throw new AssertionError();
  }
 }
 static void restartInitialRead()throws Exception{
  PaProtocol.State s=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa6.bin")).state();
  // Simulate a disconnected first read. A second failure must not loop.
  int[] opens={0};
  try{
   PaProtocol.download(()->{opens[0]++;return new Wire(s.identity);},s.identity);
   throw new AssertionError();
  }catch(EOFException expected){}
  if(opens[0]!=2)throw new AssertionError("Restart count "+opens[0]);
  byte[] other=s.identity.clone();other[4]^=1;
  opens[0]=0;
  try{
   PaProtocol.download(()->{opens[0]++;return new Wire(other);},s.identity);
   throw new AssertionError();
  }catch(IOException expected){}
  if(opens[0]!=1)throw new AssertionError("Identity mismatch must stop reconnect");
 }
 public static void main(String[] args)throws Exception{
  restartInitialRead();
  interruptedReadAndAck();
  feedbackAndSchedule();
  checkSlotsAndTimeout();
  for(int size:new int[]{123,125,138,142,161})test(6,size,9,true);
  test(8,133,9,true);test(8,133,7,true);test(6,123,8,false);
  System.out.println("PA meter lengths and filter acknowledgements OK");
 }
}