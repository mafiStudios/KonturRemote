package local.kontur.remote;

import java.io.*;
import java.net.Socket;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class OutputWriteAudit {
 static final HexFormat H=HexFormat.of();
 static void require(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
 static void exact(String hex,byte[] actual){require(Arrays.equals(H.parseHex(hex),actual),"packet mismatch: "+H.formatHex(actual));}
 static final class Session extends Socket{
  final ByteArrayInputStream input;final ByteArrayOutputStream output=new ByteArrayOutputStream();
  Session(byte[] b){input=new ByteArrayInputStream(b);}
  @Override public InputStream getInputStream(){return input;}
  @Override public OutputStream getOutputStream(){return output;}
  @Override public void setSoTimeout(int timeout){}
 }
 static void readQueue(Queue<Session> q,byte[] snapshot)throws IOException{
  q.add(new Session(Arrays.copyOf("KonturAudio A8".getBytes(StandardCharsets.US_ASCII),128)));
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();bytes.write(new byte[]{(byte)0x9d,0x3a,0,0});
  for(int i=0;i<30;i++){
   int n=Math.min(506,snapshot.length-i*506);byte[] b=new byte[n+6];b[4]=(byte)i;
   System.arraycopy(snapshot,i*506,b,6,n);
   long crc=Protocol.crc(b,4);for(int j=0;j<4;j++)b[j]=(byte)(crc>>>(8*j));bytes.write(b);
  }
  q.add(new Session(bytes.toByteArray()));
 }
 static byte[] snapshot(String file)throws Exception{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();int n=0;
  for(String line:Files.readAllLines(Path.of(file))){
   String[] a=line.trim().split("\\s+");if(a.length!=2)continue;
   byte[] p=H.parseHex(a[1]);if(p.length!=512&&p.length!=337)continue;
   if((p[4]&255)!=n||p[5]!=0)continue;Protocol.check(p);bytes.write(p,6,p.length-6);if(++n==30)break;
  }
  require(n==30&&bytes.size()==15005,"snapshot fixture incomplete");return bytes.toByteArray();
 }
 static byte[] applyFilter(byte[] orig,byte[] p,int c,boolean hp){
  byte[] b=orig.clone();int o=OutputControl.offset(c,hp);
  for(int i=0;i<4;i++)System.arraycopy(p,10+30*i,b,o+2+20*i,20);
  System.arraycopy(p,128,b,o+82,11);return b;
 }
 interface Op{byte[] run(Protocol.Connect connect)throws IOException;}
 static void exchange(byte[] before,byte[] after,byte[] header,byte[] packet,byte[] reply,boolean success,Op op)throws Exception{
  Queue<Session> q=new ArrayDeque<>();readQueue(q,before);
  Session write=new Session(reply);q.add(write);readQueue(q,after);
  try{byte[] actual=op.run(()->{if(q.isEmpty())throw new AssertionError("unexpected connect");return q.remove();});
   require(success&&Arrays.equals(actual,after),"false success or wrong snapshot");}
  catch(IOException expected){require(!success,"write failed: "+expected);}
  ByteArrayOutputStream wire=new ByteArrayOutputStream();wire.write(header);wire.write(packet);
  require(Arrays.equals(wire.toByteArray(),write.output.toByteArray()),"wrong write transport");require(q.isEmpty(),"incomplete readback");
 }
 public static void main(String[] args)throws Exception{
  byte[] orig=snapshot(args[0]);
  exact("7b289c72de0f8700000087000000000000000000000000000000000000000000",OutputControl.filterHeader());
  exact("d880abeced140405600000ff3b27fe0189b300ff3b27ff01891b01fe75b60000600700000005600000000000000000000100000000000000000000000000600c000000056000000000000000000001000000000000000000000000006011000000056000000000000000000001000000000000000000000000006016000000050001024050400000000000",OutputControl.filter(8,true,true,65,2));
  exact("5af00aaaed140405600000ff952ffe00d5a200ff952fff00d50b01ff29c60000600700000005600000feff21fe0201bd00feff21ff02012601fdfdac0000600c000000056000000000000000000001000000000000000000000000006011000000056000000000000000000001000000000000000000000000006016000000050001044050400000000000",OutputControl.filter(8,true,true,65,4));
  exact("213b0b51491a04056000000002ca00000594000002caff03544301fca09500006043000000056000000000000001aa260001aa260000000000fcabb40000604800000005600000000000000000000100000000000000000000000000604d000000056000000000000000000001000000000000000000000000006052000000050001034069000000000000",OutputControl.filter(9,false,true,200,3));
  exact("063c49b7491a0405600000010b420002168400010b42ff185e8f01e37469000060430000000560000000fa670001f4cf0000fa67ff371f5a01c4f7090000604800000005600000000000000000000100000000000000000000000000604d00000005600000000000000000000100000000000000000000000000605200000005000104409f440000000000",OutputControl.filter(9,false,true,2001,4));
  exact("d5b90e79ed140405600000000000000000000100000000000000000000000000600700000005600000000000000000000100000000000000000000000000600c000000056000000000000000000001000000000000000000000000006011000000056000000000000000000001000000000000000000000000006016000000050101044050400000000000",OutputControl.filter(8,true,false,65,4));
  exact("998bd55b1b170105600000fbf52cfe04e5df01003b81ff03cf5301fb1a21000004b2000000050000408f400000000000401172b020c49ba63ff0000000000000",PeqPreview.payload(2,1,1000,4.362,1,0,0));
  exact("7b297d7141ad100afb1104004525010000001180000000000000000000000000",OutputControl.mute(8,1));
  for(int c=8;c<16;c++)for(boolean hp:new boolean[]{false,true}){
   require(OutputControl.filterSupported(orig,c,hp),"original unsupported "+c+" "+hp);
   byte[] p=OutputControl.filter(c,hp,true,300,4),after=applyFilter(orig,p,c,hp);
   final int cc=c;final boolean hh=hp;
   exchange(orig,after,OutputControl.filterHeader(),p,new byte[]{1,1},true,cn->Protocol.setVerifiedFilter(cn,orig,cc,hh,true,300,4,null));
  }
  byte[] p=OutputControl.filter(8,true,true,300,4),after=applyFilter(orig,p,8,true);
  exchange(orig,orig,OutputControl.filterHeader(),p,new byte[]{1,1},false,cn->Protocol.setVerifiedFilter(cn,orig,8,true,true,300,4,null));
  byte[] extra=after.clone();extra[100]^=1;
  exchange(orig,extra,OutputControl.filterHeader(),p,new byte[]{1,1},false,cn->Protocol.setVerifiedFilter(cn,orig,8,true,true,300,4,null));
  byte[] peq=PeqPreview.payload(2,1,1000,4.362,1,0,0);
  byte[] peqAfter=Snapshot.editPeqPreview(orig,9,1,1000,4.362,1);
  exchange(orig,peqAfter,PeqPreview.header(),peq,new byte[]{1,1},true,cn->Protocol.setVerifiedPeq(cn,orig,9,1,1000,4.362,1,null));
  byte[] mute=orig.clone();mute[4605]=1;require(orig[4605]==0,"mute fixture");
  exchange(orig,mute,new byte[0],OutputControl.mute(8,1),new byte[]{1,16},true,cn->Protocol.setVerifiedMute(cn,orig,8,1,null));
  System.out.println("PASS: captured crossover/PEQ/Mute bytes; 16 crossover round trips; negative readback and side-effect cases; PEQ/Mute transport");
 }
}
