package local.kontur.remote;

public final class MeterUiRetryTest {
 private static int assertions;
 private static void equal(long expected,long actual){
  assertions++;
  if(expected!=actual)throw new AssertionError("Expected "+expected+"; got "+actual);
 }
 public static void main(String[] args){
  MeterUiRetry p=new MeterUiRetry();
  equal(2000,p.failedDelay()); equal(350,p.skippedDelay());
  equal(4000,p.failedDelay()); equal(8000,p.failedDelay()); equal(MeterUiRetry.PAUSED,p.failedDelay());
  for(int i=0;i<10000;i++){equal(MeterUiRetry.PAUSED,p.failedDelay());equal(350,p.skippedDelay());}
  p.succeeded(); equal(2000,p.failedDelay()); p.succeeded();
  equal(2000,p.failedDelay()); equal(4000,p.failedDelay()); equal(8000,p.failedDelay()); equal(MeterUiRetry.PAUSED,p.failedDelay());
  System.out.println("Meter UI retry: "+assertions+" assertions passed; repeated failures pause optional refresh");
 }
}
