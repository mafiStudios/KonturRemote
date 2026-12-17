package local.kontur.remote;

/** One-based segment index. Zero means no visible peak. */
final class PeakHold {
 private int peak;
 private long expires;

 int update(int lit,boolean missing,long now){
  if(missing){peak=0;expires=0;}
  else if(lit>=peak||now>=expires){peak=lit;expires=now+800;}
  return peak;
 }
}
