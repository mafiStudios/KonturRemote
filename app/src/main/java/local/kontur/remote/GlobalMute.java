package local.kontur.remote;

/** One explicit action, bound to the observed outputs of one DSP and preset. */
final class GlobalMute {
 final String key;
 final int before, previous, changes;
 final boolean restore;

 GlobalMute(String key,int outputs,int muted,int saved){
  this.key=key;
  before=muted;
  restore=muted==outputs&&saved>=0;
  previous=restore?saved:muted;
  changes=VolumeSession.muteChanges(outputs,muted,restore,previous);
 }

 boolean matches(String currentKey,int muted){
  return key.equals(currentKey)&&before==muted;
 }

 boolean confirmed(String currentKey,int muted){
  return matches(currentKey,muted^changes);
 }
}
