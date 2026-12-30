package local.kontur.remote;

/** The entire visible travel corresponds exactly to the current available range. */
final class VolumeScale {
 private VolumeScale(){}
 // Slider offsets use quarter-dB units. Numeric input and buttons bypass this.
 static int snapDrag(int low,int high,int value){
  return low<=0&&high>=0&&value>=-2&&value<=2?0:value;
 }
 // A short drag can pass right across the detent between two touch samples.
 // Hold at zero for that sample only. A long swipe must still reach its target.
 static int dragStep(int low,int high,int previous,int raw){
  if(low<=0&&high>=0&&Math.abs(raw-previous)<=8&&
      ((previous<-2&&raw>2)||(previous>2&&raw<-2)))return 0;
  return snapDrag(low,high,raw);
 }
 static int length(int low,int high){return Math.max(0,high-low);}
 static int progress(int low,int high,int value){return Math.max(0,Math.min(length(low,high),value-low));}
 static int value(int low,int high,int progress){return low+Math.max(0,Math.min(length(low,high),progress));}
}
