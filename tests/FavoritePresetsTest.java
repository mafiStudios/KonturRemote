package local.kontur.remote;
import java.util.Arrays;
public final class FavoritePresetsTest {
 public static void main(String[] args){
  if(!FavoritePresets.slots(0,3).equals(Arrays.asList(1,2,3)))throw new AssertionError("Empty fallback");
  if(!FavoritePresets.slots((1<<1)|(1<<3)|(1<<18),5).equals(Arrays.asList(2,4)))throw new AssertionError("Slot filtering");
  if(FavoritePresets.valid(-1,4)!=15||!FavoritePresets.slots(3,0).isEmpty())throw new AssertionError("Bounds");
 }
}
