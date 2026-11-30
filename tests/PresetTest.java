package local.kontur.remote;
import java.io.*;import java.net.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;
public class PresetTest {
 public static void main(String[] args)throws Exception{
  try(ServerSocket server=new ServerSocket(0)){
   AtomicReference<Throwable> failure=new AtomicReference<>();
   Thread t=new Thread(()->{try(Socket s=server.accept()){
    s.setSoTimeout(5000);DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
    if(!Arrays.equals(Protocol.read(in,32),Protocol.frame(0x43,new byte[0])))throw new AssertionError();
    out.write(1);out.flush();if(in.read()!=1)throw new AssertionError();
    byte[] b=new byte[326];byte[] label="Default preset".getBytes("US-ASCII");
    for(int i=0;i<10;i++)System.arraycopy(label,0,b,6+32*i,label.length);
    long c=Protocol.crc(b,4);for(int i=0;i<4;i++)b[i]=(byte)(c>>>(i*8));
    if(c!=0xfe7c72bfL)throw new AssertionError("Captured CRC mismatch");
    out.write(b,0,208);out.flush();out.write(b,208,118);out.flush();
    if(in.read()!=1)throw new AssertionError();
   }catch(Throwable e){failure.set(e);}});t.setDaemon(true);t.start();
   String[] names=Protocol.presets(()->new Socket("127.0.0.1",server.getLocalPort()));
   t.join(6000);if(t.isAlive()||failure.get()!=null)throw new AssertionError(failure.get());if(names.length!=10)throw new AssertionError();
   for(String n:names)if(!"Default preset".equals(n))throw new AssertionError(n);
   System.out.println("PASS: captured preset list framing, CRC, split response");
  }
 }
}