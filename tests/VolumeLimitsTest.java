package local.kontur.remote;
public final class VolumeLimitsTest {
 public static void main(String[] args){
  // Synthetic values, not a claim about a fixed KADSP volume limit.
  VolumeLimits a8=VolumeLimits.calculate(0,new double[]{0,-28.75,3.75},6,1,-40,15);
  check(a8,-45,45,true); // -11.25 and +11.25 dB dynamic range
  if(a8.lowerLimiting!=1||a8.upperLimiting!=2)throw new AssertionError("Limit attribution");
  check(VolumeLimits.calculate(10,new double[]{0,-26.25,6.25},6,1,-40,15),-45,45,true);
  check(VolumeLimits.calculate(0,new double[]{0,-40,15},6,1,-40,15),0,0,false);
  double[] bassAtMinimum={0,-40,0};
  check(VolumeLimits.calculate(0,bassAtMinimum,VolumeSession.masterTargets(6,2,2,true),1,-40,15),0,60,true);
  check(VolumeLimits.calculate(0,bassAtMinimum,VolumeSession.masterTargets(6,2,2,false),1,-40,15),-160,60,true);
  check(VolumeLimits.calculate(0,new double[]{0,-30,20},6,1,-40,15),0,0,false);
  check(VolumeLimits.calculate(0,new double[]{0,Double.NEGATIVE_INFINITY,0},2,1,-40,15),0,0,false);
  check(VolumeLimits.calculate(0,new double[]{0,-60,0},6,1,-60,12),0,48,true);
  check(VolumeLimits.calculate(0,new double[]{100,-1,-5},6,1,-40,15),-140,64,true);
 }
 private static void check(VolumeLimits v,int lo,int hi,boolean allowed){if(v.floor!=lo||v.ceiling!=hi||v.adjustable!=allowed)throw new AssertionError(v.floor+".."+v.ceiling+" enabled="+v.adjustable);}
}
