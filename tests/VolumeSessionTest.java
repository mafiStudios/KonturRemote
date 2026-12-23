package local.kontur.remote;

public final class VolumeSessionTest {
 public static void main(String[] args){
  VolumeSession s=new VolumeSession();
  s.restore(new int[]{-40,8});
  s.request(0,-44);s.request(0,-48);s.request(1,12);
  if(s.consume(0)!=-48||s.requested(1)!=12)throw new AssertionError("Latest request lost");
  VolumeSession.Ticket master=s.begin(0,-48);
  s.request(0,-52);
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
