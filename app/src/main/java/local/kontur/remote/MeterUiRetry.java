package local.kontur.remote;

/** Retry state for optional meter presentation; connection and write decisions stay elsewhere. */
final class MeterUiRetry {
 static final long PAUSED=-1;
 private static final long[] FAIL_DELAYS_MS={2000,4000,8000};
 private int failureStreak;
 long failedDelay(){
  if(failureStreak>=FAIL_DELAYS_MS.length)return PAUSED;
  return FAIL_DELAYS_MS[failureStreak++];
 }
 long skippedDelay(){return 350;}
 void succeeded(){failureStreak=0;}
}
