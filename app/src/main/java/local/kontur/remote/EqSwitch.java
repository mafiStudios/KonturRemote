package local.kontur.remote;

import java.util.ArrayList;
import java.util.List;

/** Session-local bypass history. No band data or DSP addresses are shared across channels. */
final class EqSwitch {
 private final int[] saved=new int[32];
 private int slot=-1;

 static int enabled(Snapshot.EqBand[] bands){
  int mask=0;
  for(int i=0;i<bands.length;i++)if(!bands[i].bypassed)mask|=1<<i;
  return mask;
 }

 void reconcile(int current,Snapshot.Channel[] channels){
  if(current!=slot){java.util.Arrays.fill(saved,0);slot=current;}
  for(int c=0;c<channels.length;c++)if(enabled(channels[c].eqBands)!=0)saved[c]=0;
 }

 boolean suspended(int channel){return saved[channel]!=0;}

 static final class Plan {
  final int[] remember=new int[32],expected=new int[32];
  final List<Protocol.PeqEdit> source=new ArrayList<>();
  final List<Step> steps=new ArrayList<>();
  int affected;
  void prepare(Protocol.EditSet batch)throws java.io.IOException{
   for(Step step:steps)batch.equalizer(step.channel,step.edit);
  }
 }
 static final class Step {
  final int channel;
  final Protocol.PeqEdit edit;
  Step(int c,Snapshot.EqBand band,boolean off){
   channel=c;
   edit=new Protocol.PeqEdit(band.number,band.frequencyHz,band.q,band.gainDb,band.type,off);
  }
 }

 Plan plan(Snapshot.Channel[] channels,int source,int linked,int band,boolean pa){
  Plan plan=new Plan();
  boolean whole=band<0;
  boolean off=whole?!suspended(source):!channels[source].eqBands[band].bypassed;
  for(int c=0;c<channels.length;c++){
   if(c!=source&&(linked&(1<<c))==0)continue;
   Snapshot.EqBand[] bands=channels[c].eqBands;
   int before=enabled(bands);
   int change=whole?(off?before:saved[c]):1<<band;
   int after=off?before&~change:before|change;
   for(int i=0;i<bands.length;i++){
    if(((before^after)&(1<<i))==0)continue;
    Snapshot.EqBand b=bands[i];
    if(b.type==null||(!pa&&!Snapshot.supportsLivePeq(c,b)))
     throw new IllegalArgumentException("Недоступная полоса EQ в канале "+(c+1));
    Step step=new Step(c,b,off);
    plan.steps.add(step);
    if(c==source)plan.source.add(step.edit);
    plan.affected|=1<<c;
   }
   plan.expected[c]=after;
   plan.remember[c]=whole&&off?before:0;
  }
  return plan;
 }

 void confirm(Plan plan,int current,Snapshot.Channel[] channels){
  boolean same=current==slot;
  reconcile(current,channels);
  if(!same||plan==null)return;
  for(int c=0;c<channels.length;c++)
   if((plan.affected&(1<<c))!=0&&enabled(channels[c].eqBands)==plan.expected[c])
    saved[c]=plan.remember[c];
 }
}
