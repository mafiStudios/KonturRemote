package local.kontur.remote;
public final class ControlBoundsTest {
 private static void endpoints(double low,double high){
  if(!ControlNumber.inRange(low,low,high)||!ControlNumber.inRange(high,low,high)||ControlNumber.inRange(Math.nextDown(low),low,high)||ControlNumber.inRange(Math.nextUp(high),low,high))throw new AssertionError("Endpoints "+low+"…"+high);
 }
 public static void main(String[] args){
  if(ControlBounds.minGain(false)!=-40||ControlBounds.maxGain(false)!=15||ControlBounds.minGain(true)!=-40||ControlBounds.maxGain(true)!=12)throw new AssertionError("Gain limits");
  if(ControlBounds.delayMax(false,false)!=10.208||ControlBounds.delayMax(false,true)!=10.208||ControlBounds.delayMax(true,false)!=9.917||ControlBounds.delayMax(true,true)!=50.833)throw new AssertionError("Delay limits");
  if(ControlBounds.timingMin(0)!=.1||ControlBounds.timingMin(1)!=.1||ControlBounds.timingMin(2)!=.2||ControlBounds.timingMax(0)!=1000||ControlBounds.timingMax(1)!=1000||ControlBounds.timingMax(2)!=1000)throw new AssertionError("Timing limits");
  for(boolean pa:new boolean[]{false,true}){
   endpoints(ControlBounds.minGain(pa),ControlBounds.maxGain(pa));
   endpoints(0,ControlBounds.delayMax(pa,false));
   endpoints(0,ControlBounds.delayMax(pa,true));
  }
  for(int i=0;i<3;i++)endpoints(ControlBounds.timingMin(i),ControlBounds.timingMax(i));
 }
}
