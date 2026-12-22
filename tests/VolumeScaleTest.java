package local.kontur.remote;
public final class VolumeScaleTest {
 public static void main(String[] args){
  int low=-160,high=60;
  if(VolumeScale.progress(low,high,low)!=0||VolumeScale.progress(low,high,high)!=220)throw new AssertionError("Endpoints");
  if(VolumeScale.value(low,high,0)!=low||VolumeScale.value(low,high,220)!=high)throw new AssertionError("Inverse endpoints");
  if(VolumeScale.value(-80,20,VolumeScale.progress(-80,20,-40))!=-40)throw new AssertionError("Changed range");
  if(VolumeScale.value(4,4,50)!=4||VolumeScale.progress(4,4,5)!=0)throw new AssertionError("Blocked range");
 }
}
