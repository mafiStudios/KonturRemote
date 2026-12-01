package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
public class RecoveryReplay {
 static byte[] snapshot;
 static void require(boolean b,String msg)throws IOException{if(!b)throw new IOException(msg);}
 static byte[] packet(int n){
  int off=n*506,len=Math.min(506,snapshot.length-off);
  byte[] b=new byte[len+6];b[4]=(byte)n;b[5]=(byte)(n>>>8);System.arraycopy(snapshot,off,b,6,len);
  long crc=Protocol.crc(b,4);for(int i=0;i<4;i++)b[i]=(byte)(crc>>>(8*i));return b;
 }
 static void emit(OutputStream out,byte[] b)throws IOException{out.write(b,0,3);out.flush();out.write(b,3,b.length-3);out.flush();}
 static void command(DataInputStream in,int c)throws IOException{require(Arrays.equals(Protocol.read(in,32),Protocol.frame(c,new byte[0])),"unexpected command "+c);}
 static Socket accept(ServerSocket server)throws IOException{Socket s=server.accept();s.setSoTimeout(4000);return s;}
 static void model(ServerSocket server)throws IOException{
  try(Socket s=accept(server)){
   command(new DataInputStream(s.getInputStream()),0x30);byte[] b=new byte[128];byte[] label="KonturAudio A8".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
   System.arraycopy(label,0,b,30,label.length);emit(s.getOutputStream(),b);
  }
 }
 static void noAck(Socket s,DataInputStream in)throws IOException{
  s.setSoTimeout(80);try{require(in.read()==-1,"bad block ACKed");throw new IOException("premature close");}catch(SocketTimeoutException expected){}finally{s.setSoTimeout(4000);}
 }
 static void settings(ServerSocket server,int mode)throws IOException{
  try(Socket s=accept(server)){
   DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();command(in,0x41);
   emit(out,new byte[]{(byte)0x9d,0x3a,0,0});require(in.read()==1,"header ACK");
   for(int i=0;i<30;i++){
    if(i==26&&mode!=0){
     byte[] damaged=packet(i);damaged[80]^=1;emit(out,damaged);noAck(s,in);
     if(mode==2){require(in.read()==-1,"failed transfer not closed");return;}
    }
    emit(out,packet(i));require(in.read()==1,"block ACK "+i);
    if(i==22){emit(out,packet(i));require(in.read()==1,"duplicate ACK");}
   }
  }
 }
 static void stale(ServerSocket server)throws IOException{
  try(Socket s=accept(server)){
   DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
   command(in,0x30);
   for(int i=28;i<30;i++){emit(out,packet(i));require(in.read()==1,"stale ACK "+i);}
  }
 }
 static void run(int mode)throws Exception{
  AtomicReference<Throwable> error=new AtomicReference<>();
  try(ServerSocket server=new ServerSocket(0)){
   server.setSoTimeout(6000);
   Thread peer=new Thread(()->{try{model(server);settings(server,mode);if(mode==2){stale(server);model(server);settings(server,0);}}catch(Throwable e){error.set(e);}});peer.setDaemon(true);peer.start();
   List<String> log=new ArrayList<>();
   byte[] received=Protocol.download(()->new Socket("127.0.0.1",server.getLocalPort()),log::add,1500,1500,500,12000,20000,3);
   peer.join(6000);require(!peer.isAlive(),"server stuck");if(error.get()!=null)throw new AssertionError(error.get());
   require(Arrays.equals(snapshot,received),"snapshot differs");
   String joined=String.join("\n",log);
   require(joined.contains("ACK не отправлен"),"missing CRC diagnostic");
   if(mode==2)require(joined.contains("остаточный блок 28 CRC OK")&&joined.contains("остаточный блок 29 CRC OK"),"missing stale recovery log");
  }
 }
 public static void main(String[] args)throws Exception{
  ByteArrayOutputStream data=new ByteArrayOutputStream();
  int n=0;for(String line:Files.readAllLines(Path.of(args[0]))){
   String[] parts=line.trim().split("\\s+");if(parts.length!=2)continue;
   byte[] b=HexFormat.of().parseHex(parts[1]);if(b.length!=512&&b.length!=337)continue;
   int id=(b[4]&255)|((b[5]&255)<<8);if(id!=n)continue;
   Protocol.check(b);data.write(b,6,b.length-6);n++;if(n==30)break;
  }
  snapshot=data.toByteArray();require(n==30&&snapshot.length==15005,"fixture incomplete");
  require(Protocol.le(packet(26),0)==0x055e78dfL,"block 26 fixture CRC differs");
  require(Protocol.le(packet(28),0)==0xebb720e8L,"block 28 fixture CRC differs");
  run(1);run(2);System.out.println("PASS: CRC retransmit without ACK; stale 28/29 cleanup; exact fresh snapshot");
 }
}
