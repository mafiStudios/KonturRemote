package local.kontur.remote;

public class GlobalMuteTest {
 public static void main(String[] args){
  for(int count:new int[]{8,10,12}){
   int offset=count==8?8:14;
   int all=((1<<count)-1)<<offset;
   for(int bits=0;bits<(1<<count);bits++){
    int initial=bits<<offset;
    GlobalMute apply=new GlobalMute("slot",all,initial,-1);
    if(apply.restore||apply.changes!=(all^initial)||!apply.confirmed("slot",all)
      ||apply.confirmed("other",all)||apply.confirmed("slot",all^(1<<offset)))
     throw new AssertionError("Invalid Mute "+bits);
    GlobalMute undo=new GlobalMute("slot",all,all,apply.previous);
    if(!undo.restore||undo.changes!=apply.changes||!undo.confirmed("slot",initial)
      ||undo.matches("other",all)||undo.matches("slot",all^(1<<offset)))
     throw new AssertionError("Invalid restore "+bits);
    if(initial!=all){
     GlobalMute stale=new GlobalMute("slot",all,initial,0);
     if(stale.restore||stale.previous!=initial)throw new AssertionError("Stale mask");
    }
   }
  }
 }
}
