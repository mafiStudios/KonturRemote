package local.kontur.remote;

public final class MeterUiRetryTest {
 private static void equal(long expected,long actual){
  if(expected!=actual)throw new AssertionError("Expected "+expected+"; got "+actual);
 }
 public static void main(String[] args){
  MeterUiRetry p=new MeterUiRetry();
  equal(2000,p.failedDelay()); equal(350,p.skippedDelay());
  equal(4000,p.failedDelay()); equal(8000,p.failedDelay()); equal(15000,p.failedDelay());
  for(int i=0;i<10000;i++){equal(15000,p.failedDelay());equal(350,p.skippedDelay());}
  p.succeeded(); equal(2000,p.failedDelay()); p.succeeded();
  equal(350,p.skippedDelay());equal(2000,p.failedDelay());
  System.out.println("Meter UI retry: 20008 assertions passed; skipped polls do not change streak");
 }
}
