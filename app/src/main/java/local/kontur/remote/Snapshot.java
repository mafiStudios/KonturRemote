package local.kontur.remote;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;
public final class Snapshot {
 private static final int[] OFF={126,684,1242,1800,2358,2916,3474,4032,4610,5889,7168,8447,9726,11005,12284,13563,14842,14933};
 private static final int[] GAIN={0x44f5,0x44f9,0x44fd,0x4501,0x4505,0x4509,0x450d,0x4511,0x4561,0x455d,0x4559,0x4555,0x4551,0x454d,0x4549,0x4545,0x4521,0x451d};
 private static final int[] MUTE={0x44d5,0x44d9,0x44dd,0x44e1,0x44e5,0x44e9,0x44ed,0x44f1,0x4525,0x4529,0x452d,0x4531,0x4535,0x4539,0x453d,0x4541,0x4515,0x4519};
 static int u(byte[] b,int i){return b[i]&255;}
 static int id(byte[] b,int i){return (u(b,i)<<8)|u(b,i+1);}
 static long value(byte[] b,int i){return ((long)u(b,i)<<24)|((long)u(b,i+1)<<16)|((long)u(b,i+2)<<8)|u(b,i+3);}
 static String name(byte[] b,int i,int n){int end=i;while(end<i+n&&b[end]!=0)end++;return new String(b,i,end-i,Charset.forName("windows-1251")).trim();}
 public static double db(long v){return v==0?Double.NEGATIVE_INFINITY:20*Math.log10(v/16777216.0);}
 public static long encode(double db){if(!Double.isFinite(db)||db< -100||db>18)throw new IllegalArgumentException("Gain outside offline calculation range");return Math.round(16777216.0*Math.pow(10,db/20));}
 public static String compare(byte[] original,byte[] now)throws IOException{
  describe(original);describe(now);StringBuilder s=new StringBuilder("Изменённые параметры каналов:\n");int changes=0;
  if(original[0]!=now[0]||original[1]!=now[1])s.append("Номер пресета отличается\n");
  for(int i=0;i<OFF.length;i++){int p=OFF[i];long a=value(original,p+4),b=value(now,p+4);int m=u(original,p-5),k=u(now,p-5);
   if(a!=b||m!=k){changes++;s.append(String.format(Locale.ROOT,"%s: gain %.2f → %.2f дБ; Mute raw %d → %d\n",name(now,p-43,32),db(a),db(b),m,k));}
  }
  if(changes==0)s.append("Усиление и Mute совпадают. Другие параметры проверяются только побайтно.\n");return s.toString();
 }
 public static String describe(byte[] b)throws IOException{
  if(b.length!=Protocol.SIZE)throw new IOException("Unknown snapshot size");
  StringBuilder s=new StringBuilder("Пресет (заголовок): "+id(new byte[]{b[1],b[0]},0)+" · "+name(b,2,32)+"\n");
  for(int i=0;i<OFF.length;i++){
   int p=OFF[i];
   if(u(b,p)!=0x10||id(b,p+2)!=GAIN[i]||u(b,p-9)!=0x11||id(b,p-7)!=MUTE[i]||u(b,p-5)>1)throw new IOException("Unknown channel record "+(i+1));
   if(i==0||i==8||i==16)s.append(i==0?"\nВходные записи\n":i==8?"\nВыходные записи\n":"\nTOSLINK\n");
   String label=name(b,p-43,32);long raw=value(b,p+4);
   s.append(String.format(Locale.ROOT,"%s: %s дБ · Mute raw=%d\n",label,raw==0?"−∞":String.format(Locale.ROOT,"%+.2f",db(raw)),u(b,p-5)));
  }
  return s.toString();
 }
}
