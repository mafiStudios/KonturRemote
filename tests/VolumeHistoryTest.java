package local.kontur.remote;

import java.util.Arrays;

public final class VolumeHistoryTest {
 public static void main(String[] args){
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
