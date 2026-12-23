package local.kontur.remote;
import java.util.Arrays;
public final class FavoritePresetsTest {
 public static void main(String[] args){
  if(!FavoritePresets.slots(0,3).equals(Arrays.asList(1,2,3)))throw new AssertionError("Empty fallback");
  if(!FavoritePresets.slots((1<<1)|(1<<3)|(1<<18),5).equals(Arrays.asList(2,4)))throw new AssertionError("Slot filtering");
  if(FavoritePresets.valid(-1,4)!=15||!FavoritePresets.slots(3,0).isEmpty())throw new AssertionError("Bounds");
  for(int count=0;count<=10;count++)for(int mask=0;mask<1024;mask++){
   int valid=FavoritePresets.valid(mask,count);
   java.util.List<Integer> expected=new java.util.ArrayList<>();
   for(int slot=1;slot<=count;slot++)if(valid==0||(valid&(1<<(slot-1)))!=0)expected.add(slot);
   if(!FavoritePresets.slots(mask,count).equals(expected))throw new AssertionError("Favorite slots "+count+":"+mask);
  }
 }
}
