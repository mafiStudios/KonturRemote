package local.kontur.remote;

import java.io.*;
import java.util.Arrays;

public final class PaImportBoundaryTest {
 interface Operation {void run() throws IOException;}
 static void reject(String reason,Operation action)throws IOException{
  try{action.run();throw new AssertionError(reason);}
  catch(IOException expected){}
 }
 static PaProtocol.State profile(int model)throws IOException{
  return new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin")).state();
 }
 public static void main(String[] args)throws IOException{
  for(int model:new int[]{6,8}){
   PaProtocol.State state=profile(model);
   byte[] original=state.settings.clone();
   PaEditor editor=new PaEditor(state);
   byte[] asw=editor.asw("boundary");
   for(int pos:new int[]{71,state.gainTag(0)-1,state.gainTag(14)-5,state.gainTag(14)-4}){
    byte[] invalid=asw.clone();invalid[pos-2]=2;
    reject("invalid PA status",()->PaProtocol.importSnapshot(state,invalid));
    reject("invalid PA recall",()->editor.recall(editor.readAsw(new ByteArrayInputStream(invalid))));
    if(!Arrays.equals(original,state.settings))throw new AssertionError("Active settings changed");
   }
   byte[] foreign=new PaEditor(profile(14-model)).asw("foreign");
   for(byte[] malformed:new byte[][]{foreign,new byte[0],Arrays.copyOf(asw,asw.length-1),Arrays.copyOf(asw,asw.length+1)}){
    reject("wrong ASW size",()->editor.readAsw(new ByteArrayInputStream(malformed)));
   }
   reject("revoked file access",()->editor.readAsw(new InputStream(){
    public int read()throws IOException{throw new IOException("access lost");}
   }));
   byte[] packed=editor.packCurrent();
   for(int index:new int[]{0,4,132,packed.length-1}){
    byte[] broken=packed.clone();
    broken[index]^=1;
    reject("damaged local preset",()->editor.unpack(broken));
   }
   for(int offset:new int[]{4,16,95}){
    byte[] identity=state.identity.clone();
    identity[offset]^=1;
    byte[] other=packed.clone();
    System.arraycopy(identity,0,other,4,128);
    java.nio.ByteBuffer.wrap(other).putInt(0,(int)Protocol.crc(other,4));
    reject("wrong identity",()->editor.unpack(other));
   }
   if(!Arrays.equals(original,state.settings))throw new AssertionError("Rejected import changed live settings");
   if(editor.recall(editor.readAsw(new ByteArrayInputStream(asw))).packets.length!=0)
    throw new AssertionError("Unchanged preset issued commands after rejected imports");
  }
 }
}
