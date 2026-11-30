package local.kontur.remote;
import java.io.*;import java.net.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;
public class PhoneReplay {
 static byte[] data=new byte[15005];
 static void require(boolean b)throws IOException{if(!b)throw new IOException("Assertion failed");}
 static void cmd(DataInputStream in,int c)throws IOException{require(Arrays.equals(Protocol.read(in,32),Protocol.frame(c,new byte[0])));}
 static void block(OutputStream out,int n,boolean corrupt)throws IOException{
  int off=n*506,len=Math.min(506,data.length-off);byte[] b=new byte[len+6];b[4]=(byte)n;b[5]=(byte)(n>>>8);System.arraycopy(data,off,b,6,len);long crc=Protocol.crc(b,4);for(int i=0;i<4;i++)b[i]=(byte)(crc>>>(8*i));if(corrupt)b[6]^=1;out.write(b,0,3);out.flush();out.write(b,3,b.length-3);out.flush();
 }
 public static void main(String[] args)throws Exception{
  new Random(123).nextBytes(data);AtomicReference<Throwable> error=new AtomicReference<>();
  try(ServerSocket server=new ServerSocket(0)){
   server.setSoTimeout(15000);
   Thread t=new Thread(()->{try{
    for(int attempt=0;attempt<2;attempt++){
     try(Socket s=server.accept()){s.setSoTimeout(12000);cmd(new DataInputStream(s.getInputStream()),0x30);byte[] model=new byte[128];byte[] label="KonturAudio A8".getBytes("US-ASCII");System.arraycopy(label,0,model,30,label.length);s.getOutputStream().write(model);}
     try(Socket s=server.accept()){s.setSoTimeout(12000);DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();cmd(in,0x41);out.write(new byte[]{(byte)0x9d,0x3a,0,0});out.flush();require(in.read()==1);
      for(int n=0;n<30;n++){block(out,n,attempt==0&&n==25);if(attempt==0&&n==25){require(in.read()==-1);break;}require(in.read()==1);if(n==25){block(out,25,false);require(in.read()==1);}}
     }
    }
   }catch(Throwable e){error.set(e);}});t.setDaemon(true);t.start();
   byte[] result=Protocol.download(()->new Socket("127.0.0.1",server.getLocalPort()),System.out::println);
   t.join(15000);require(!t.isAlive());if(error.get()!=null)throw new AssertionError(error.get());require(Arrays.equals(data,result));System.out.println("PASS: independent sockets, CRC retry, duplicates, exact data");
  }
 }
}
