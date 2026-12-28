package local.kontur.remote;

import java.util.Arrays;

final class MixerRouting {
 private MixerRouting(){}
 static boolean samePreset(boolean sameProfile,byte[] previous,byte[] current){
  return sameProfile&&previous!=null&&Arrays.equals(previous,current);
 }
 static int key(int slot,int outputs,int output,int inputs,int input){
  return (slot*outputs+output)*inputs+input;
 }
 static double resume(Double value){
  return value!=null&&value>Protocol.MIXER_MIN_DB&&value<=0?value:0;
 }
}
