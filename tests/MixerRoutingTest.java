package local.kontur.remote;

public final class MixerRoutingTest {
 public static void main(String[] args){
  byte[] base={1,2,3};
  if(MixerRouting.samePreset(false,base,base)||MixerRouting.samePreset(true,null,null)
     ||MixerRouting.samePreset(true,base,new byte[]{1,2,4})||!MixerRouting.samePreset(true,base,base.clone()))
   throw new AssertionError("Mixer state crossed devices or preset replacements");
  if(MixerRouting.resume(null)!=0||MixerRouting.resume(-40.0)!=0||MixerRouting.resume(-11.25)!=-11.25
     ||MixerRouting.resume(-39.75)!=-39.75)throw new AssertionError("Mixer toggle");
  for(int[] model:new int[][]{{8,10},{14,10},{14,12}}){
   java.util.Set<Integer> seen=new java.util.HashSet<>();
   for(int slot=0;slot<=10;slot++)for(int out=0;out<model[1];out++)for(int in=0;in<model[0];in++)
    if(!seen.add(MixerRouting.key(slot,model[1],out,model[0],in)))throw new AssertionError("Mixer key collision");
  }
 }
}
