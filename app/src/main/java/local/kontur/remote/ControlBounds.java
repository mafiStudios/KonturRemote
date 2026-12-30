package local.kontur.remote;

/** Conservative edit limits: never widen the existing device write contract
 * using only the values displayed by an offline KADSP preset. */
final class ControlBounds {
 private ControlBounds(){}
 static double minGain(boolean pa){return -40;}
 static double maxGain(boolean pa){return pa?12:15;}
 static double delayMax(boolean pa,boolean output){return pa?(output?50.833:9.917):10.208;}
 static double delayMax(boolean pa,boolean output,boolean c8){
  return !pa&&c8&&output?30:delayMax(pa,output);
 }
 static double timingMin(int parameter){return parameter==2?0.2:0.1;}
 static double timingMax(int parameter){return 1000;}
}
