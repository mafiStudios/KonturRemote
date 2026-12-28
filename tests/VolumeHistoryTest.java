package local.kontur.remote;

import java.util.Arrays;

public final class VolumeHistoryTest {
 public static void main(String[] args){
  for(String model:new String[]{"PA6","PA8"}){
   for(long sn:new long[]{0,-1,0xffffffffL}){
    String a=VolumeHistory.paScope(model,sn,false,"one");
    String b=VolumeHistory.paScope(model,sn,false,"two");
    if(a.equals(b)||!a.equals(VolumeHistory.historyScope(a+"-volume",true,false)))throw new AssertionError("Session collision");
   }
   String stable=VolumeHistory.paScope(model,42,false,"one");
   if(!VolumeHistory.historyScope(stable+"-volume",true,false).equals(model+"-42"))throw new AssertionError("Lost PA history");
   String demo=VolumeHistory.paScope(model,42,true,"one")+"-volume";
   if(!VolumeHistory.historyScope(demo,true,true).equals("demo-"+model+"-volume"))throw new AssertionError("Demo collision");
  }
  if(!VolumeHistory.historyScope("a8-volume-42",false,false).equals("a8-volume-42"))throw new AssertionError();
  String sig=VolumeHistory.signature(4,new long[]{100,200,300});
  String saved=VolumeHistory.encode(-40,8,sig);
  check(VolumeHistory.restore(saved,sig),-40,8);
  check(VolumeHistory.restore(saved,VolumeHistory.signature(4,new long[]{100,200,301})),0,0);
  check(VolumeHistory.restore(saved,VolumeHistory.signature(2,new long[]{100,200,300})),0,0);
  check(VolumeHistory.restore("invalid",sig),0,0);
  check(VolumeHistory.restore(VolumeHistory.encode(Integer.MIN_VALUE,0,sig),sig),0,0);
  check(VolumeHistory.restore(null,sig),0,0);
  if(VolumeHistory.confirmed(saved,VolumeHistory.signature(4,new long[]{100,200,301}))!=null)throw new AssertionError("Stale widget reading");
 }
 private static void check(int[] actual,int master,int sub){
  if(!Arrays.equals(actual,new int[]{master,sub}))throw new AssertionError(Arrays.toString(actual));
 }
}
