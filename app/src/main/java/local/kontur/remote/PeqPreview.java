package local.kontur.remote;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Offline encoder for the two-stage PEQ profile. No socket or hardware write API. */
public final class PeqPreview {
 private PeqPreview() {}
 public static final double SAMPLE_RATE = 96000.0;
 private static final double SCALE = 16777216.0;

 /** Signed Q24 coefficients in the observed order: b2, b1, b0, -a2, -a1. */
 public static int[] coefficients(double frequency, double q, double gain) {
  // Conservative offline bounds, NOT claimed device limits.
  if (!Double.isFinite(frequency) || frequency < 20 || frequency > 20000 ||
      !Double.isFinite(q) || q < 0.1 || q > 72.134 ||
      !Double.isFinite(gain) || gain < -9 || gain > 5)
   throw new IllegalArgumentException("PEQ outside offline research bounds");
  if (gain == 0) return new int[]{0, 0, (int) SCALE, 0, 0};
  double w = 2 * Math.PI * frequency / SAMPLE_RATE;
  double t = Math.sin(w) / (2*q);
  double a = Math.pow(10, gain/20);
  double n = gain > 0 ? t*a : t;
  double d = gain > 0 ? t : t/a;
  double den = 1+d, cos = Math.cos(w);
  double[] values = {(1-n)/den, -2*cos/den, (1+n)/den, -(1-d)/den, 2*cos/den};
  int[] out = new int[5];
  for (int i=0;i<5;i++) {
   long value = Math.round(values[i]*SCALE);
   if (value<Integer.MIN_VALUE || value>Integer.MAX_VALUE) throw new IllegalArgumentException("Q24 overflow");
   out[i]=(int)value;
  }
  return out;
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

 /** Generates a 64-byte packet for the eight output records in the snapshot.
  * The two raw flags are intentionally unnamed; only observed combinations are accepted.
  */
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

 private static byte[] payloadAt(int offset,int address,double frequency,double q,double gain,int flagA,int flagB){
  if(flagA<0||flagA>1||flagB<0||flagB>1||flagA+flagB>1)throw new IllegalArgumentException("Unobserved flag combination");
  int[] c=coefficients(frequency,q,gain);
  if(flagA==1)c=new int[]{0,0,(int)SCALE,0,0};
  byte[] b=new byte[64];ByteBuffer v=ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN);
  b[4]=(byte)offset;b[5]=(byte)(offset>>>8);b[6]=1;b[7]=5;b[8]=0x60;
  for(int i=0;i<5;i++)v.putInt(10+i*4,c[i]);
  v.putShort(32,(short)address);b[37]=5;b[38]=(byte)flagA;b[39]=(byte)flagB;
  v.putDouble(40,frequency);v.putDouble(48,q);v.putDouble(56,gain);
  putCrc(b,0,4);return b;
 }
}
