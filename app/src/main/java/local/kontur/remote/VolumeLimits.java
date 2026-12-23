package local.kontur.remote;

/** Common available relative gain range. Values on the remote use quarter-dB units. */
final class VolumeLimits {
 final int floor,ceiling,lowerLimiting,upperLimiting,invalidChannel;
 final boolean hasChannels,adjustable;
 private VolumeLimits(int floor,int ceiling,int lower,int upper,int invalid,boolean hasChannels,boolean adjustable){
  this.floor=floor;this.ceiling=ceiling;lowerLimiting=lower;upperLimiting=upper;invalidChannel=invalid;this.hasChannels=hasChannels;this.adjustable=adjustable;
 }
 static VolumeLimits calculate(int current,double[] gains,int mask,int firstOutput,double minGain,double maxGain){
  int low=-VolumeHistory.MAX_OFFSET,high=VolumeHistory.MAX_OFFSET,lower=-1,upper=-1,invalid=-1;
  boolean selected=false;
  for(int channel=firstOutput;channel<gains.length;channel++){
   if((mask&(1<<channel))==0)continue;
   selected=true;
   double gain=gains[channel];
   // A selected output without a valid measured gain must not disappear
   // from the common range calculation. Keep the fader non-adjustable.
   if(!Double.isFinite(gain)){if(invalid<0)invalid=channel;continue;}
   if((gain<minGain-.0001||gain>maxGain+.0001)&&invalid<0)invalid=channel;
   int min=current+(int)Math.ceil((minGain-gain)*4-.0001);
   int max=current+(int)Math.floor((maxGain-gain)*4+.0001);
   if(min>low){low=min;lower=channel;}
   if(max<high){high=max;upper=channel;}
  }
  boolean adjustable=selected&&invalid<0&&high>low;
  return new VolumeLimits(adjustable?low:current,adjustable?high:current,lower,upper,invalid,selected,adjustable);
 }
}
