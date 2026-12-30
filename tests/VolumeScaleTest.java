package local.kontur.remote;
public final class VolumeScaleTest {
 public static void main(String[] args){
  for(int q=-8;q<=8;q++){
   int snapped=VolumeScale.snapDrag(-160,60,q);
   if(snapped!=(Math.abs(q)<=2?0:q))throw new AssertionError("Drag "+q);
   if(VolumeScale.value(-160,60,VolumeScale.progress(-160,60,q))!=q)throw new AssertionError("Exact input");
  }
  if(VolumeScale.snapDrag(1,10,2)!=2||VolumeScale.snapDrag(-20,-1,-1)!=-1)throw new AssertionError("Out of range zero");
  if(VolumeScale.dragStep(-160,60,-3,3)!=0||VolumeScale.dragStep(-160,60,3,-3)!=0||
     VolumeScale.dragStep(-160,60,3,4)!=4||VolumeScale.dragStep(-160,60,-100,60)!=60)
    throw new AssertionError("Skipped zero or trapped swipe");
  int low=-160,high=60;
  if(VolumeScale.progress(low,high,low)!=0||VolumeScale.progress(low,high,high)!=220)throw new AssertionError("Endpoints");
  if(VolumeScale.value(low,high,0)!=low||VolumeScale.value(low,high,220)!=high)throw new AssertionError("Inverse endpoints");
  if(VolumeScale.value(-80,20,VolumeScale.progress(-80,20,-40))!=-40)throw new AssertionError("Changed range");
  if(VolumeScale.value(4,4,50)!=4||VolumeScale.progress(4,4,5)!=0)throw new AssertionError("Blocked range");
 }
}
