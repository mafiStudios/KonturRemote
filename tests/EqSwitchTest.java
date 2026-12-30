package local.kontur.remote;
import java.io.FileInputStream;

public final class EqSwitchTest {
 private static final String DEMO="app/src/main/assets/demo/";
 private interface Apply { Snapshot.Channel[] run(EqSwitch.Plan plan)throws Exception; }
 private static void check(boolean ok){if(!ok)throw new AssertionError();}
 private static void exercise(Snapshot.Channel[] a,int c,boolean pa,Apply apply)throws Exception{
  EqSwitch sw=new EqSwitch();
  sw.reconcile(1,a);
  int b=c+1;
  int i=Integer.numberOfTrailingZeros(EqSwitch.enabled(a[c].eqBands));
  check(i<15);
  EqSwitch.Plan single=sw.plan(a,c,0,i,pa);
  check(single.steps.size()==1);
  a=apply.run(single);sw.confirm(single,1,a);
  check(a[c].eqBands[i].bypassed);
  int first=EqSwitch.enabled(a[c].eqBands),second=EqSwitch.enabled(a[b].eqBands);
  check(first!=0&&second!=0);
  EqSwitch.Plan off=sw.plan(a,c,1<<b,-1,pa);
  check(!sw.suspended(c)&&off.steps.size()==Integer.bitCount(first)+Integer.bitCount(second));
  Snapshot.Channel[] muted=apply.run(off);
  sw.confirm(off,1,muted);
  check(sw.suspended(c)&&sw.suspended(b));
  check(EqSwitch.enabled(muted[c].eqBands)==0&&EqSwitch.enabled(muted[b].eqBands)==0);
  EqSwitch.Plan on=sw.plan(muted,c,1<<b,-1,pa);
  check(on.steps.size()==off.steps.size());
  Snapshot.Channel[] restored=apply.run(on);
  sw.confirm(on,1,restored);
  check(!sw.suspended(c)&&!sw.suspended(b));
  for(int target=c;target<=b;target++)for(int k=0;k<a[target].eqBands.length;k++){
   Snapshot.EqBand x=a[target].eqBands[k],y=restored[target].eqBands[k];
   check(x.bypassed==y.bypassed&&x.type==y.type&&x.gainDb==y.gainDb&&x.frequencyHz==y.frequencyHz&&x.q==y.q);
  }
  sw.confirm(off,1,muted);sw.reconcile(2,muted);check(!sw.suspended(c));
  check(sw.plan(muted,c,0,-1,pa).steps.isEmpty());
 }
 public static void main(String[] args)throws Exception{
  for(boolean c8:new boolean[]{false,true}){
   DemoDevice demo=c8?new DemoDevice(new FileInputStream(DEMO+"c8-addresses.txt")):new DemoDevice();
   try(Protocol.LiveChannels live=new Protocol.LiveChannels(demo::open,null,true)){
    for(int c:new int[]{0,8})exercise(Snapshot.channels(live.snapshot()),c,false,plan->{
     Protocol.ChannelChanges edits=live.edit();plan.prepare(edits);return Snapshot.channels(live.apply(edits));
    });
   }
  }
  for(int model:new int[]{6,8}){
   PaDemoDevice demo=new PaDemoDevice(new FileInputStream(DEMO+"pa"+model+".bin"));
   for(int c:new int[]{0,14})exercise(Snapshot.paChannels(demo.state().settings,14+demo.state().outputs),c,true,plan->{
    PaEditor.Batch batch=new PaEditor.Batch(demo.state(),true);plan.prepare(batch);demo.apply(batch.finish());
    return Snapshot.paChannels(demo.state().settings,14+demo.state().outputs);
   });
  }
  System.out.println("EQ single, linked, bypass, restore, slot change passed on A8/C8/PA6/PA8");
 }
}
