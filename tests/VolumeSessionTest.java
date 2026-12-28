package local.kontur.remote;

public final class VolumeSessionTest {
 private static void historyAndRecovery(){
  VolumeSession session=new VolumeSession();
  session.restore(null);
  if(session.hasReference()||session.position(0)!=0)throw new AssertionError("Invented zero");
  VolumeSession.Ticket unconfirmed=session.begin(0,4);
  session.cancel();
  if(session.hasReference()||session.confirm(unconfirmed))throw new AssertionError("Cancelled adjustment saved");
  session.restore(new int[]{0,0});
  if(!session.hasReference()||session.offset(0)!=0)throw new AssertionError("Confirmed zero lost");
  session.restore(new int[]{40,-40});
  VolumeSession.Ticket interrupted=session.begin(1,-36);
  session.restore(null);
  if(session.hasReference()||session.position(0)!=0||session.position(1)!=0)
   throw new AssertionError("Stale history after partial write");
  VolumeSession.Ticket retry=session.resume(interrupted);
  if(session.confirm(interrupted)||session.hasReference()||!session.confirm(retry))
   throw new AssertionError("Invalid manual retry acknowledgement");
  if(!session.hasReference()||session.offset(0)!=40||session.offset(1)!=-36)
   throw new AssertionError("Retry lost the independent master offset");
 }

 private static void rapidSteps(){
  VolumeSession session=new VolumeSession();
  session.restore(new int[]{0,0});
  VolumeSession.Ticket first=session.begin(0,-4);
  for(int step=1;step<=20;step++){
   session.request(0,session.position(0)-4);
   session.request(1,session.position(1)+4);
  }
  if(!session.confirm(first)||session.position(0)!=-84||session.position(1)!=80)
   throw new AssertionError("Alternating steps lost during acknowledgement");
  VolumeSession.Ticket master=session.begin(0,session.consume(0));
  session.cancel();
  if(session.confirm(master)||session.position(0)!=-4||session.position(1)!=0)
   throw new AssertionError("Pending steps survived disconnect");
 }

 private static void twentyMasterSteps(){
  VolumeSession session=new VolumeSession();
  session.restore(new int[]{0,8});
  VolumeSession.Ticket first=session.begin(0,-4);
  for(int step=2;step<=20;step++){
   session.request(0,session.position(0)-4);
   if(session.position(0)!=-4*step||session.offset(0)!=0||session.offset(1)!=8)
    throw new AssertionError("Wrong master preview before ACK at step "+step);
  }
  if(!session.confirm(first)||session.offset(0)!=-4||session.consume(0)!=-80)
   throw new AssertionError("First ACK lost the twentieth step");
  VolumeSession.Ticket last=session.begin(0,-80);
  if(!session.confirm(last)||session.offset(0)!=-80||session.offset(1)!=8||!session.canRetarget())
   throw new AssertionError("Master burst did not settle independently");
 }

 private static void alternatingDisconnects(){
  for(int cut=1;cut<=20;cut++){
   VolumeSession session=new VolumeSession();
   session.restore(new int[]{-8,-12});
   VolumeSession.Ticket active=session.begin(0,-12);
   for(int step=2;step<=cut;step++){
    int fader=step%2==0?1:0;
    session.request(fader,session.position(fader)+(fader==0?-4:4));
    if(step==10){
     if(!session.confirm(active))throw new AssertionError("Mid-burst ACK rejected");
     active=session.begin(1,session.consume(1));
    }
    if(session.position(0)!=-8-4*((step+1)/2)||session.position(1)!=-12+4*(step/2))
     throw new AssertionError("Alternating position lost at step "+step);
   }
   session.cancel();
   int confirmedMaster=cut<10?-8:-12;
   if(!session.canRetarget()||session.position(0)!=confirmedMaster||session.position(1)!=-12)
    throw new AssertionError("Disconnect retained queued steps at "+cut);
   VolumeSession.Ticket next=session.begin(active.fader,active.value);
   if(session.confirm(active)||!session.confirm(next))
    throw new AssertionError("Late ACK confused identical adjustments at "+cut);
  }
 }

 public static void main(String[] args){
  historyAndRecovery();
  rapidSteps();
  twentyMasterSteps();
  alternatingDisconnects();
  for(int[] model:new int[][]{{8,10},{14,10},{14,12}}){
   int inputs=model[0],n=model[1];
   int mask=((1<<n)-1)<<inputs;
   for(int bits=0;bits<(1<<n);bits++){
    int prior=bits<<inputs;
    int changed=VolumeSession.muteChanges(mask,prior,false,0);
    int restored=VolumeSession.muteChanges(mask,mask,true,prior);
    if(changed!=restored||(changed&prior)!=0||(changed|prior)!=mask)
     throw new AssertionError("Global mute ownership");
   }
  }
  VolumeSession s=new VolumeSession();
  s.restore(new int[]{-40,8});
  s.request(0,-44);s.request(0,-48);s.request(1,12);
  if(s.consume(0)!=-48||s.requested(1)!=12)throw new AssertionError("Latest request lost");
  VolumeSession.Ticket master=s.begin(0,-48);
  if(s.requested(0)!=-48||s.offset(0)!=-40)throw new AssertionError("In-flight value lost");
  s.request(0,-52);
  if(s.requested(0)!=-52)throw new AssertionError("Queued value hidden");
  if(!s.confirm(master)||s.offset(0)!=-48||s.offset(1)!=8||s.consume(0)!=-52)throw new AssertionError("Independent pending state");
  VolumeSession.Ticket bass=s.begin(1,s.consume(1));
  s.cancel();s.restore(new int[]{-20,4});
  if(s.confirm(bass)||s.offset(1)!=4||s.pending())throw new AssertionError("Stale acknowledgement affected new state");
  s.request(1,16);VolumeSession.Ticket newBass=s.begin(1,s.consume(1));
  if(s.confirm(bass)||!s.confirm(newBass)||s.offset(0)!=-20||s.offset(1)!=16)throw new AssertionError("Wrong ticket accepted");
  s.resetBass();if(s.offset(0)!=-20||s.offset(1)!=0)throw new AssertionError("Bass reset changes master");
  int outputs=0xFF00,bassMask=0x3000;
  if(VolumeSession.masterTargets(outputs,bassMask,bassMask,true)!=outputs)throw new AssertionError("Inclusive master scope");
  if(VolumeSession.masterTargets(outputs,bassMask,bassMask,false)!=(outputs&~bassMask))throw new AssertionError("Exclusive master scope");
  if(VolumeSession.masterTargets(outputs,bassMask,0,false)!=0)throw new AssertionError("Unconfirmed subwoofer selection");
  if(VolumeSession.masterTargets(outputs,bassMask,0x1000,false)!=0)throw new AssertionError("Partially confirmed subwoofer selection");
  if(VolumeSession.masterTargets(outputs,0,0,false)!=outputs)throw new AssertionError("No bass selection");
  if(VolumeSession.masterTargets(outputs,outputs,outputs,false)!=0)throw new AssertionError("All outputs are bass");
  if(!s.canRetarget())throw new AssertionError("Settled scope must be changeable");
  s.request(0,-24);if(s.canRetarget())throw new AssertionError("Pending scope must stay fixed");
  VolumeSession.Ticket inFlight=s.begin(0,s.consume(0));if(s.canRetarget())throw new AssertionError("Active scope must stay fixed");
  s.confirm(inFlight);if(!s.canRetarget()||s.offset(1)!=0)throw new AssertionError("Scope lock or bass position incorrect");
 }
}
