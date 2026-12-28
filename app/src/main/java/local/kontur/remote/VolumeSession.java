package local.kontur.remote;

import java.util.Arrays;

/** UI-independent state for one selected processor/preset's relative volume. */
final class VolumeSession {
 static final int NO_REQUEST=Integer.MIN_VALUE;
 private final int[] confirmed=new int[2];
 private boolean known;
 private final int[] desired={NO_REQUEST,NO_REQUEST};
 private Ticket active;
 static final class Ticket {
  final int fader,value;
  private final int otherOffset;
  private Ticket(int fader,int value,int otherOffset){
   this.fader=fader;this.value=value;this.otherOffset=otherOffset;
  }
 }
 int offset(int fader){return confirmed[fader];}
 boolean hasReference(){return known;}
 int position(int fader){
  int next=requested(fader);
  return next==NO_REQUEST?offset(fader):next;
 }
 int requested(int fader){
  if(desired[fader]!=NO_REQUEST)return desired[fader];
  return active!=null&&active.fader==fader?active.value:NO_REQUEST;
 }
 void request(int fader,int value){
  if(value<-VolumeHistory.MAX_OFFSET||value>VolumeHistory.MAX_OFFSET)throw new IllegalArgumentException("Громкость вне диапазона");
  desired[fader]=value;
 }
 boolean pending(){return desired[0]!=NO_REQUEST||desired[1]!=NO_REQUEST;}
 boolean canRetarget(){return active==null&&!pending();}
 // The stored mask contains outputs muted before the global action.
 static int muteChanges(int outputs,int muted,boolean restore,int previous){
  return outputs & (restore ? muted & ~previous : ~muted);
 }

 /** Scope of the next master adjustment; changing the mode never modifies gain. */
 static int masterTargets(int outputs,int configuredSubwoofer,int confirmedSubwoofer,boolean includeSubwoofer){
  if(includeSubwoofer||(configuredSubwoofer&outputs)==0)return outputs;
  int selected=configuredSubwoofer&outputs;
  int confirmed=confirmedSubwoofer&selected;
  // Old or partially confirmed channel selection is unsafe for the
  // exclude-subwoofer control. Do not silently include uncertain outputs.
  return confirmed!=selected?0:outputs&~confirmed;
 }
 int consume(int fader){int value=desired[fader];desired[fader]=NO_REQUEST;return value;}
 void discard(int fader){desired[fader]=NO_REQUEST;}
 Ticket begin(int fader,int value){
  return begin(fader,value,confirmed[1-fader]);
 }
 // Only the explicit C8 retry can finish an interrupted batch against its checked base.
 Ticket resume(Ticket interrupted){
  return begin(interrupted.fader,interrupted.value,interrupted.otherOffset);
 }
 private Ticket begin(int fader,int value,int otherOffset){
  if(active!=null)throw new IllegalStateException("Предыдущее изменение громкости ещё не завершено");
  active=new Ticket(fader,value,otherOffset);return active;
 }
 boolean confirm(Ticket ticket){
  if(ticket==null||ticket!=active)return false;
  confirmed[ticket.fader]=ticket.value;
  confirmed[1-ticket.fader]=ticket.otherOffset;
  known=true;active=null;return true;
 }
 void cancel(){Arrays.fill(desired,NO_REQUEST);active=null;}
 void restore(int[] offsets){
  if(offsets!=null&&offsets.length!=2)throw new IllegalArgumentException("Ожидаются два значения громкости");
  cancel();
  known=offsets!=null;
  // Zero is only a starting point for the next relative adjustment until confirmed.
  if(known)System.arraycopy(offsets,0,confirmed,0,2);
  else Arrays.fill(confirmed,0);
 }
 void resetBass(){discard(1);confirmed[1]=0;}
}
