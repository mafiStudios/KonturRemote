package local.kontur.remote;
import java.util.zip.CRC32;
public final class WritePreview {
 private WritePreview(){}
 // Only exact parameter tuples independently observed in the supplied captures.
 public enum Parameter {
  IN1_GAIN(0x8000,0x44f5,0x10,0x00),
  OUT1_GAIN(0x0412,0x4561,0x10,0x80),
  OUT2_GAIN(0x0317,0x455d,0x10,0x81),
  IN1_MUTE(0x7700,0x44d5,0x11,0x00),
  OUT1_MUTE(0xfb11,0x4525,0x11,0x80),
  OUT2_MUTE(0xfa16,0x4529,0x11,0x81),
  OUT1_DELAY(0x0e12,0x0548,0x04,0x80),
  OUT2_DELAY(0x0d17,0x0549,0x04,0x81);
  final int object,address,type,channel;
  Parameter(int o,int a,int t,int c){object=o;address=a;type=t;channel=c;}
 }
 // This class has no network access. It cannot enable hardware writes.
 public static byte[] gain(Parameter p,int sequence,double db){
  if(p.type!=0x10||!Double.isFinite(db)||db< -30||db>3)throw new IllegalArgumentException("Offline gain range -30..3 dB");
  return raw(p,sequence,Snapshot.encode(db));
 }
 public static byte[] raw(Parameter p,int sequence,long value){
  if(sequence<0||sequence>255||value<0||value>0xffffffffL)throw new IllegalArgumentException("Value");
  if(p.type==0x11&&value!=0&&value!=0x01000000L)throw new IllegalArgumentException("Mute raw value");
  if(p.type==0x04&&value>2)throw new IllegalArgumentException("Only observed delay units 0..2");
  if(p.type==0x10&&(value<Snapshot.encode(-30)||(value>Snapshot.encode(3)&&value!=0x01699c10L)))throw new IllegalArgumentException("Gain range");
  byte[] b=new byte[32];b[0]=0x7b;b[1]=0x29;b[6]=(byte)sequence;b[7]=0x0a;
  b[8]=(byte)(p.object>>>8);b[9]=(byte)p.object;b[10]=4;
  b[12]=(byte)(p.address>>>8);b[13]=(byte)p.address;
  for(int i=0;i<4;i++)b[14+i]=(byte)(value>>>(24-i*8));
  b[18]=(byte)p.type;b[19]=(byte)p.channel;
  CRC32 crc=new CRC32();crc.update(b,6,26);long c=crc.getValue();
  for(int i=0;i<4;i++)b[2+i]=(byte)(c>>>(i*8));return b;
 }
 public static boolean ackMatches(byte[] ack,int seq){return seq>=0&&seq<=255&&ack!=null&&ack.length==2&&ack[0]==1&&(ack[1]&255)==seq;}
}
