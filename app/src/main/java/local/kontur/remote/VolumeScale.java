package local.kontur.remote;

/** The entire visible travel corresponds exactly to the current available range. */
final class VolumeScale {
 private VolumeScale(){}
 static int length(int low,int high){return Math.max(0,high-low);}
 static int progress(int low,int high,int value){return Math.max(0,Math.min(length(low,high),value-low));}
 static int value(int low,int high,int progress){return low+Math.max(0,Math.min(length(low,high),progress));}
}
