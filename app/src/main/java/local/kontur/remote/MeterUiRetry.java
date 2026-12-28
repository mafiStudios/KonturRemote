package local.kontur.remote;

/** Meter failure must never stop the command session. */
final class MeterUiRetry {
 // Schedule only after a reply. The time on the wire already counts toward the period.
 static long afterSample(long elapsedMs){return Math.max(0,50-elapsedMs);}
 long failedDelay(){return 2000;}
 long skippedDelay(){return 350;}
}
