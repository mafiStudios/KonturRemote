package local.kontur.remote;

/** The entire visible travel corresponds exactly to the current available range. */
final class VolumeScale {
 private VolumeScale(){}
 // Slider offsets use quarter-dB units. Numeric input and buttons bypass this.
 static int snapDrag(int low,int high,int value){
  return low<=0&&high>=0&&value>=-2&&value<=2?0:value;
 }
 static int length(int low,int high){return Math.max(0,high-low);}
 static int progress(int low,int high,int value){return Math.max(0,Math.min(length(low,high),value-low));}
 static int value(int low,int high,int progress){return low+Math.max(0,Math.min(length(low,high),progress));}
}
