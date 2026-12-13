package local.kontur.remote;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class OutputControl {
 static final int LINKWITZ=0, BUTTERWORTH=1, BESSEL=2;
 private static final int[] MUTE_OBJECT={0xfb11,0xfa16,0xf91b,0xf820,0xf725,0xf62a,0xf52f,0xf434};
 private static final int UNITY=1<<24;

 private OutputControl(){}

 static boolean supported(int channel){return channel>=8&&channel<16;}

 static byte[] mute(int channel,int value){
  if(!supported(channel)||value<0||value>1)throw new IllegalArgumentException("Mute для этого выхода недоступен");
  int out=channel-8;
  byte[] request=new byte[32];
  request[0]=0x7b;request[1]=0x29;request[6]=0x10;request[7]=0x0a;
  request[8]=(byte)(MUTE_OBJECT[out]>>>8);request[9]=(byte)MUTE_OBJECT[out];request[10]=4;
  int address=0x4525+4*out;
  request[12]=(byte)(address>>>8);request[13]=(byte)address;
  request[14]=(byte)value;request[18]=0x11;request[19]=(byte)(0x80+out);
  crc(request,2,6);
  return request;
 }

 static boolean filterSupported(byte[] snapshot,int channel,boolean highPass){
  return filterSupported(snapshot,channel,highPass,false);
 }

 static boolean filterSupported(byte[] snapshot,int channel,boolean highPass,boolean c8){
  if(!supported(channel))return false;
  int offset=offset(channel,highPass);
  int address=(c8?Snapshot.C8_CROSSOVER[channel-8]:0x6007+40*(channel-8))+(highPass?0:20);
  return Snapshot.id(snapshot,offset)==address&&Snapshot.u(snapshot,offset+82)<=1
   &&supportedFilterType(filterFamily(snapshot,channel,highPass),filterOrder(snapshot,channel,highPass));
 }

 static int filterFamily(byte[] snapshot,int channel,boolean highPass){
  return supported(channel)?Snapshot.u(snapshot,offset(channel,highPass)+83):-1;
 }

 static boolean supportedFilterType(int family,int order){
  return family==BUTTERWORTH&&order>=1&&order<=4||family==LINKWITZ&&order>=2&&order<=8&&order%2==0
   ||family==BESSEL&&order>=2&&order<=4;
 }

 static int filterOrder(byte[] snapshot,int channel,boolean highPass){
  return supported(channel)?Snapshot.u(snapshot,offset(channel,highPass)+84):0;
 }

 static boolean filterEnabled(byte[] snapshot,int channel,boolean highPass){return filterEnabled(snapshot,channel,highPass,false);}
 static boolean filterEnabled(byte[] snapshot,int channel,boolean highPass,boolean c8){
  return filterSupported(snapshot,channel,highPass,c8)&&Snapshot.u(snapshot,offset(channel,highPass)+82)==0;
 }

 static byte[] filterHeader(){
  byte[] request=new byte[32];
  request[0]=0x7b;request[1]=0x28;request[6]=(byte)135;request[10]=(byte)135;
  crc(request,2,6);
  return request;
 }

 static byte[] filter(int channel,boolean highPass,boolean enabled,double hz){
  return filter(channel,highPass,enabled,hz,4);
 }

 static byte[] filter(int channel,boolean highPass,boolean enabled,double hz,int order){
  return filter(channel,highPass,enabled,hz,BUTTERWORTH,order);
 }

 static byte[] filter(int channel,boolean highPass,boolean enabled,double hz,int family,int order){
  return filter(channel,highPass,enabled,hz,family,order,false);
 }
 static byte[] filter(int channel,boolean highPass,boolean enabled,double hz,int family,int order,boolean c8){
  if(!supportedFilterType(family,order))throw new IllegalArgumentException("Тип среза недоступен");
  if(!supported(channel)||!Double.isFinite(hz)||hz<PeqPreview.MIN_HZ||hz>PeqPreview.MAX_HZ)
   throw new IllegalArgumentException("Частота среза: 5–22 000 Гц");
  int address=(c8?Snapshot.C8_CROSSOVER[channel-8]:0x6007+40*(channel-8))+(highPass?0:20);
  int offset=offset(channel,highPass);
  byte[] packet=new byte[139];
  ByteBuffer wire=ByteBuffer.wrap(packet).order(ByteOrder.BIG_ENDIAN);
  packet[4]=(byte)offset;packet[5]=(byte)(offset>>>8);packet[6]=4;
  for(int stage=0;stage<4;stage++){
   int cursor=7+30*stage;
   packet[cursor]=5;packet[cursor+1]=0x60;
   int[] k=filterCoefficients(hz,highPass,enabled,family,order,stage);
   for(int term=0;term<5;term++)wire.putInt(cursor+3+4*term,k[term]);
   wire.putShort(cursor+25,(short)(address+stage*5));
  }
  packet[127]=5;packet[128]=(byte)(enabled?0:1);packet[129]=(byte)family;packet[130]=(byte)order;
  wire.putDouble(131,hz);
  crc(packet,0,4);
  return packet;
 }

 private static int[] filterCoefficients(double hz,boolean highPass,boolean enabled,int family,int order,int stage){
  int baseOrder=family==LINKWITZ?order/2:order;
  int baseStages=(baseOrder+1)/2;
  int stageCount=family==LINKWITZ?2*baseStages:baseStages;
  if(!enabled||stage>=stageCount)return new int[]{0,0,UNITY,0,0};
  int baseStage=stage%baseStages;
  double angle=2*Math.PI*hz/96000;
  if(baseOrder==1||baseOrder==3&&baseStage==1){
   double tangent=Math.tan(angle/2),divisor=1+tangent;
   double gain=highPass?1:tangent;
   return new int[]{0,q24((highPass?-gain:gain)/divisor),q24(gain/divisor),0,q24((1-tangent)/divisor)};
  }
  double q=family==BESSEL?1/Math.sqrt(3):baseOrder==2?Math.sqrt(0.5):baseOrder==3?1:
   1/(2*Math.cos((baseStage==0?3:1)*Math.PI/8));
  return butterworth(highPass,angle,q);
 }

 private static int[] butterworth(boolean highPass,double angle,double q){
  double cos=Math.cos(angle);
  double alpha=Math.sin(angle)/(2*q);
  double gain=(highPass?1+cos:1-cos)/2;
  double middle=(highPass?-2:2)*gain;
  double divisor=1+alpha;
  return new int[]{q24(gain/divisor),q24(middle/divisor),q24(gain/divisor),
   q24((alpha-1)/divisor),q24(2*cos/divisor)};
 }

 private static int q24(double value){return (int)Math.round(value*UNITY);}
 static int offset(int channel,boolean highPass){
  return 4610+1279*(channel-8)+(highPass?747:840);
 }

 static void applyFilter(byte[] snapshot,byte[] packet){
  int at=Snapshot.u(packet,4)|(Snapshot.u(packet,5)<<8);
  for(int stage=0;stage<4;stage++)System.arraycopy(packet,10+30*stage,snapshot,at+2+20*stage,20);
  System.arraycopy(packet,128,snapshot,at+82,11);
 }

 static boolean sameFilter(byte[] a,byte[] b,int channel,boolean hp){
  int offset=offset(channel,hp);
  for(int i=offset;i<offset+93;i++)if(a[i]!=b[i])return false;
  return true;
 }

 static String filterDifference(byte[] snapshot,byte[] packet,int channel,boolean hp){
  int o=offset(channel,hp),dif=0;
  for(int stage=0;stage<4;stage++)for(int term=0;term<20;term++)if(snapshot[o+2+20*stage+term]!=packet[10+30*stage+term])dif++;
  return "фактически "+Snapshot.doubleBE(snapshot,o+85)+" Гц, флаги "+Protocol.hex(java.util.Arrays.copyOfRange(snapshot,o+82,o+85))+
   "; ожидалось "+Snapshot.doubleBE(packet,131)+" Гц, флаги "+Protocol.hex(java.util.Arrays.copyOfRange(packet,128,131))+
   "; несовпадающих байтов коэффициентов: "+dif;
 }

 static boolean matchesFilter(byte[] snapshot,byte[] packet,int channel,boolean hp)throws IOException{
  return matchesFilter(snapshot,packet,channel,hp,false);
 }
 static boolean matchesFilter(byte[] snapshot,byte[] packet,int channel,boolean hp,boolean c8)throws IOException{
  int offset=offset(channel,hp);
  if(!filterSupported(snapshot,channel,hp,c8))throw new IOException("Фильтр в новом снимке не распознан");
  for(int stage=0;stage<4;stage++)
   for(int term=0;term<20;term++)
    if(snapshot[offset+2+20*stage+term]!=packet[10+30*stage+term])return false;
  for(int i=0;i<11;i++)if(snapshot[offset+82+i]!=packet[128+i])return false;
  return true;
 }

 private static void crc(byte[] packet,int offset,int start){
  long crc=Protocol.crc(packet,start);
  for(int i=0;i<4;i++)packet[offset+i]=(byte)(crc>>>(8*i));
 }
}



