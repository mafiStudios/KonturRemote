package local.kontur.remote;

/** Backoff for optional meter presentation refresh. Does not govern connection or writes. */
final class MeterUiRetry {
 private static final long[] FAIL_DELAYS_MS={2000,4000,8000,15000};
 private int failureStreak;
 long failedDelay(){
  int index=Math.min(failureStreak,FAIL_DELAYS_MS.length-1);
  if(failureStreak<FAIL_DELAYS_MS.length)failureStreak++;
  return FAIL_DELAYS_MS[index];
 }
 long skippedDelay(){return 350;}
 void succeeded(){failureStreak=0;}
}
