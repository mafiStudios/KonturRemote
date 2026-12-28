package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
public class ReconnectCycleTest {
 static int peer(ServerSocket server,DemoDevice dsp)throws Exception {
  try(Socket client=server.accept();Socket engine=dsp.open()){
   client.setSoTimeout(5000);client.setTcpNoDelay(true);
   InputStream in=client.getInputStream();OutputStream out=client.getOutputStream();
   int next=32,acks=0,commands=0;
   while(true){
    byte[] msg=in.readNBytes(next);
    if(msg.length==0)return commands;
    if(msg.length!=next)throw new EOFException();
    Protocol.send(engine.getOutputStream(),msg);
    byte[] reply=engine.getInputStream().readAllBytes();
    out.write(reply);out.flush();
    if(next==32){
     if(msg[1]==0x41)throw new AssertionError("Unexpected snapshot");
     if(msg[1]==0x29)commands++;
    }else acks--;
    next=acks>0?1:32;
   }
  }
 }
 public static void main(String[] args)throws Exception{
  for(boolean c8:new boolean[]{false,true}){
   DemoDevice dsp=c8?new DemoDevice(new FileInputStream("app/src/main/assets/demo/c8-addresses.txt")):new DemoDevice();
   try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
    server.setSoTimeout(5000);

    long serial; String fw; byte[] before;
    try(Protocol.LiveChannels first=new Protocol.LiveChannels(dsp::open,null,true)){
     serial=first.serial();fw=first.firmware();before=first.snapshot();
    }
    long[] timings=new long[20];
    for(int i=0;i<timings.length;i++){
     FutureTask<Integer> result=new FutureTask<>(()->peer(server,dsp));
     Thread t=new Thread(result);t.setDaemon(true);t.start();
     long start=System.nanoTime();
     try(Protocol.LiveChannels live=new Protocol.LiveChannels(
       ()->new Socket(server.getInetAddress(),server.getLocalPort()),null,before,c8,serial,fw)){
      Protocol.ChannelChanges edits=live.edit();
      edits.mute(8,!Snapshot.channels(before)[8].isMuted());
      live.apply(edits);
      live.poll();
      before=live.snapshot();
     }
     timings[i]=(System.nanoTime()-start)/1000000;
     if(result.get(5,TimeUnit.SECONDS)!=1)throw new AssertionError("Expected one write per session");
     if(!java.util.Arrays.equals(before,Protocol.downloadForDisplay(dsp::open,null).data))
      throw new AssertionError("State mismatch at reconnect "+i);
    }
    java.util.Arrays.sort(timings);
    System.out.println((c8?"C8":"A8")+" TCP 20 cycles: median "+timings[10]+" ms, max "+timings[19]+" ms");
   }
  }
 }
}
