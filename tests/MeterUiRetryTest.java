package local.kontur.remote;

public final class MeterUiRetryTest {
 private static int assertions;
 private static void equal(long expected,long actual){
  assertions++;
  if(expected!=actual)throw new AssertionError("Expected "+expected+"; got "+actual);
 }
 public static void main(String[] args){
  MeterUiRetry p=new MeterUiRetry();
  for(long elapsed:new long[]{0,1,44,49,50,51,106,222,531,739,1200})
   equal(Math.max(50,elapsed),elapsed+MeterUiRetry.afterSample(elapsed));
  equal(2000,p.failedDelay()); equal(350,p.skippedDelay());
  equal(2000,p.failedDelay()); equal(2000,p.failedDelay()); equal(2000,p.failedDelay());
  for(int i=0;i<10000;i++){equal(2000,p.failedDelay());equal(350,p.skippedDelay());}
  equal(2000,p.failedDelay());
  equal(2000,p.failedDelay()); equal(2000,p.failedDelay()); equal(2000,p.failedDelay()); equal(2000,p.failedDelay());
  System.out.println("Meter UI retry: "+assertions+" assertions passed; repeated failures keep automatic recovery");
 }
}
