package local.kontur.remote;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** KADSP band coefficients and the corresponding snapshot/wire layout. */
public final class PeqPreview {
 private PeqPreview() {}
 public static final double SAMPLE_RATE = 96000.0;
 static final double MIN_HZ=5,MAX_HZ=22000,MIN_Q=0.182,MAX_Q=72.134,MIN_GAIN=-40,MAX_GAIN=15;
 private static final double SCALE = 16777216.0;
 // First-order pole exponent measured from the KADSP Q24 packets at 1, 2, 20 and 22 kHz.
 private static final double ALL_PASS_1_DECAY=6.240785;
 private static final int[] IDENTITY={0,0,(int)SCALE,0,0};

 enum Type {
  PEQ("PEQ"), HIGH_SHELF("High-shelf"), LOW_SHELF("Low-shelf"), ALL_PASS_2("All-Pass 2"), ALL_PASS_1("All-Pass 1");
  final String label;
  Type(String label){this.label=label;}
  static Type fromCode(int code){return code>=0&&code<TYPES.length?TYPES[code]:null;}
  boolean usesGain(){return this!=ALL_PASS_1&&this!=ALL_PASS_2;}
  boolean usesQuality(){return this!=ALL_PASS_1;}
 }

 private static final Type[] TYPES=Type.values();

 /** Signed Q24 coefficients in the observed order: b2, b1, b0, -a2, -a1. */
 public static int[] coefficients(double frequency, double q, double gain) {
  return coefficients(Type.PEQ,frequency,q,gain);
 }

 static void validate(Type type,double frequency,double q,double gain){
  if(type==null||!Double.isFinite(frequency)||frequency<MIN_HZ||frequency>MAX_HZ
   ||!Double.isFinite(q)||!Double.isFinite(gain)
   ||(type.usesQuality()&&(q<MIN_Q||q>MAX_Q))||(type.usesGain()&&(gain<MIN_GAIN||gain>MAX_GAIN)))
   throw new IllegalArgumentException("EQ: 5–22 000 Гц, Q 0,182–72,134, усиление −40…+15 дБ");
 }
 static int[] coefficients(Type type,double frequency,double q,double gain){
  validate(type,frequency,q,gain);
  if(type.usesGain()&&gain==0)return IDENTITY.clone();
  double w = 2 * Math.PI * frequency / SAMPLE_RATE;
  double sin=Math.sin(w),cos=Math.cos(w);
  if(type==Type.ALL_PASS_1){
   double coefficient=Math.exp(-ALL_PASS_1_DECAY*frequency/SAMPLE_RATE);
   return quantize(new double[]{0,1,-coefficient,0,coefficient});
  }
  double t = sin / (2*q);
  if(type!=Type.PEQ){
   double a=Math.pow(10,gain/40),boost=Math.max(a,1/a);
   double delta=boost-1,scaled=boost/q;
   double damping=sin*Math.sqrt(scaled*scaled+delta*delta*delta);
   if(type==Type.ALL_PASS_2){
    double alpha=damping/(2*Math.sqrt(boost)),den=1+alpha;
    double a2=(1-alpha)/den,a1=2*cos/den;
    return quantize(new double[]{1,-a1,a2,-a2,a1});
   }
   damping*=Math.min(1,a);
   int sign=type==Type.HIGH_SHELF?1:-1;
   double shelf=sign*(a-1),sum=a+1,shift=shelf*cos,den=sum-shift+damping;
   return quantize(new double[]{a*(sum+shift-damping)/den,-2*a*(shelf+sum*cos)/den,
    a*(sum+shift+damping)/den,-(sum-shift-damping)/den,2*(sum*cos-shelf)/den});
  }
  double a = Math.pow(10, gain/20);
  double n = gain > 0 ? t*a : t;
  double d = gain > 0 ? t : t/a;
  double den = 1+d;
  return quantize(new double[]{(1-n)/den,-2*cos/den,(1+n)/den,-(1-d)/den,2*cos/den});
 }

 private static int[] quantize(double[] values){
  int[] out = new int[5];
  for (int i=0;i<5;i++) {
   if(!Double.isFinite(values[i]))throw new IllegalArgumentException("Недопустимый коэффициент EQ");
   long value = Math.round(values[i]*SCALE);
   if (value<Integer.MIN_VALUE || value>Integer.MAX_VALUE) throw new IllegalArgumentException("Q24 overflow");
   out[i]=(int)value;
  }
  requireStableFeedback(out);
  return out;
 }

 static void requireStableFeedback(int[] coefficients){
  long a2=coefficients[3],a1=coefficients[4],unity=(long)SCALE;
  // The DSP denominator is 1 - a1*z^-1 - a2*z^-2.
  if(Math.abs(a2)>=unity||unity-a1-a2<=0||unity+a1-a2<=0)
   throw new IllegalArgumentException("Фильтр неустойчив после округления коэффициентов");
 }

 private static void putCrc(byte[] data, int offset, int start) {
  long c=Protocol.crc(data,start);
  for(int i=0;i<4;i++) data[offset+i]=(byte)(c>>>(8*i));
 }

 /** Exact captured 32-byte PEQ header, deliberately independent of Protocol.frame's allowlist. */
 public static byte[] header() {
  byte[] h=new byte[32];h[0]=0x7b;h[1]=0x28;h[6]=60;h[10]=60;
  putCrc(h,2,6);return h;
 }

 /** Generates a 64-byte packet for an output band. */
 public static byte[] payload(int output,int band,double frequency,double q,double gain,int flagA,int flagB) {
  if(output<1||output>8||band<1||band>15)throw new IllegalArgumentException("Unknown output or band");
  return payloadAt(4636+1279*(output-1)+48*(band-1),
   0x04fd-75*(output-1)+5*(band-1),frequency,q,gain,flagA,flagB);
 }

 static byte[] inputPayload(int channel,int band,double frequency,double q,double gain){
  return inputPayload(channel,band,frequency,q,gain,0);
 }

 static byte[] inputPayload(int channel,int band,double frequency,double q,double gain,int bypass){
  if(channel<0||channel>=8||band<1||band>10)throw new IllegalArgumentException("Unknown input or band");
  return payloadAt(Snapshot.peqOffset(channel,band),0x0050+50*channel+5*(band-1),frequency,q,gain,bypass,0);
 }

 static byte[] bandPayload(int channel,int band,double frequency,double q,double gain,Type type,boolean bypass){
  return bandPayload(null,channel,band,frequency,q,gain,type,bypass);
 }
 static byte[] bandPayload(byte[] snapshot,int channel,int band,double frequency,double q,double gain,Type type,boolean bypass){
  int flag=bypass?1:0;
  if(channel<0||channel>=16||band<1||band>(channel<8?10:15)||type==null)throw new IllegalArgumentException("Полоса EQ недоступна");
  int offset=Snapshot.peqOffset(channel,band);
  int address=snapshot!=null?Snapshot.id(snapshot,offset):(channel<8?0x0050+50*channel:0x04fd-75*(channel-8))+5*(band-1);
  if(address==0||address>0xfffb)throw new IllegalArgumentException("Адрес EQ не распознан");
  return payloadAt(offset,address,frequency,q,gain,flag,type.ordinal());
 }

 static void applyPacket(byte[] snapshot,byte[] packet){
  int offset=Snapshot.u(packet,4)|(Snapshot.u(packet,5)<<8);
  System.arraycopy(packet,10,snapshot,offset+2,20);
  System.arraycopy(packet,38,snapshot,offset+22,26);
 }

 private static byte[] payloadAt(int offset,int address,double frequency,double q,double gain,int flagA,int flagB){
  if(flagA<0||flagA>1||Type.fromCode(flagB)==null)throw new IllegalArgumentException("Неизвестный тип полосы");
  int[] c=coefficients(Type.fromCode(flagB),frequency,q,gain);
  if(flagA==1)c=IDENTITY;
  byte[] b=new byte[64];ByteBuffer v=ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN);
  b[4]=(byte)offset;b[5]=(byte)(offset>>>8);b[6]=1;b[7]=5;b[8]=0x60;
  for(int i=0;i<5;i++)v.putInt(10+i*4,c[i]);
  v.putShort(32,(short)address);b[37]=5;b[38]=(byte)flagA;b[39]=(byte)flagB;
  v.putDouble(40,frequency);v.putDouble(48,q);v.putDouble(56,gain);
  putCrc(b,0,4);return b;
 }
}
