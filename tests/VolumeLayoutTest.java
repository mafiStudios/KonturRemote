package local.kontur.remote;

import java.util.Arrays;

public final class VolumeLayoutTest {
 public static void main(String[] args){
  VolumeLayout layout=new VolumeLayout(4,"");
  layout.move(2,-1);layout.visible[1]=false;
  check(layout);
  check(new VolumeLayout(4,layout.encode()));
  VolumeLayout malformed=new VolumeLayout(4,"2:1,2:0,99:0,abc:1,1:0,3:oops");
  if(!malformed.shown().equals(Arrays.asList(2,0,3)))throw new AssertionError(malformed.shown());
 }
 private static void check(VolumeLayout layout){
  if(!layout.order.equals(Arrays.asList(0,2,1,3))||!layout.shown().equals(Arrays.asList(0,2,3)))throw new AssertionError(layout.encode());
 }
}
