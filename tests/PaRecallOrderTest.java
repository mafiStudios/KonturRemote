package local.kontur.remote;

import java.io.*;
import java.util.Arrays;

public final class PaRecallOrderTest {
 static PaEditor advance(PaEditor e,PaEditor.Change c)throws IOException{
  return new PaEditor(e.copy(c.data));
 }
 static void check(int model)throws Exception{
  PaEditor base=new PaEditor(new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state());
  base=advance(base,base.gain(14,-12));
  base=advance(base,base.gain(15,-3));
  base=advance(base,base.route(0,14,true));
  base=advance(base,base.route(1,14,false));
  base=advance(base,base.mute(15,true));
  base=advance(base,base.filter(14,true,500,0,2,true));
  PaEditor e=base;
  PaEditor.Change down=e.route(0,14,false);e=advance(e,down);
  PaEditor.Change cut=e.gain(15,-12);e=advance(e,cut);
  PaEditor.Change filter=e.filter(14,true,800,0,2,true);e=advance(e,filter);
  PaEditor.Change source=e.digitalInput(PaEditor.digitalInput(e.state.settings)==0);e=advance(e,source);
  PaEditor.Change raise=e.gain(14,-3);e=advance(e,raise);
  PaEditor.Change open=e.route(1,14,true);e=advance(e,open);
  PaEditor.Change unmute=e.mute(15,false);e=advance(e,unmute);
  PaEditor.Change plan=base.recall(e.state);
  PaEditor.Change[] steps={down,cut,filter,source,raise,open,unmute};
  if(plan.packets.length!=steps.length||!Arrays.equals(plan.data,e.state.settings))throw new AssertionError("PA"+model+" recall");
  for(int i=0;i<steps.length;i++){
   // Rebuild after each possible interruption from what the DSP actually accepted.
   PaEditor observed=i==0?base:advance(base,steps[i-1]);
   byte[][] rest=observed.recall(e.state).packets;
   if(!Arrays.deepEquals(rest,Arrays.copyOfRange(plan.packets,i,steps.length)))
    throw new AssertionError("PA"+model+" repeated or skipped command after "+i);
   byte[] actual=plan.packets[i],expected=steps[i].packets[0];
   if(actual.length!=expected.length||!Arrays.equals(actual,expected))throw new AssertionError("PA"+model+" step "+i);
  }
 }
 public static void main(String[] args)throws Exception{check(6);check(8);}
}
