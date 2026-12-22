package local.kontur.remote;

import java.util.ArrayList;
import java.util.List;

/** A local selection of slot numbers. No device action is coupled to editing favorites. */
final class FavoritePresets {
 private FavoritePresets(){}
 static int valid(int mask,int count){int n=Math.max(0,Math.min(10,count));return mask&((1<<n)-1);}
 static List<Integer> slots(int mask,int count){
  int bounded=valid(mask,count);List<Integer> slots=new ArrayList<>();
  for(int n=0;n<Math.min(10,count);n++)if(bounded==0||(bounded&(1<<n))!=0)slots.add(n+1);
  return slots;
 }
}
