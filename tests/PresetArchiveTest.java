package local.kontur.remote;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

public final class PresetArchiveTest {
 public static void main(String[] args)throws Exception{
  byte[] bin=SnapshotTest.capturedSnapshot(Path.of(args[0]));
  byte[] asw=Arrays.copyOfRange(bin,2,bin.length);
  for(int size:new int[]{15115,15161,17263}){
   try{read(new byte[size]);throw new AssertionError("Unexpected import "+size);}
   catch(IOException expected){require(expected.getMessage().contains("зашифрован"),"Missing ASW information");}
  }
  testResponse(bin);
  testEditing(bin);
  require(Arrays.equals(read(bin)[0],bin),"BIN");
  require(Arrays.equals(body(read(asw)[0]),asw),"ASW");
  byte[] kapa=new byte[150100];kapa[9]=10;
  for(int i=0;i<10;i++){
   int offset=10+i*15009;
   kapa[offset+1]=(byte)(i+1);
   kapa[offset+2]=(byte)0x9f;kapa[offset+3]=0x3a;
   System.arraycopy(asw,0,kapa,offset+6,asw.length);
  }
  writeCrc(kapa);
  byte[][] presets=read(kapa);
  require(presets.length==10,"KAPA slots");
  for(int i=0;i<presets.length;i++){
   require(presets[i][0]==i+1&&presets[i][1]==0&&Arrays.equals(body(presets[i]),asw),"KAPA slot "+(i+1));
  }
  kapa[42]^=1;reject(kapa);
  kapa[42]^=1;kapa[11]=9;writeCrc(kapa);reject(kapa);
  reject(Arrays.copyOf(kapa,kapa.length-1));
  System.out.println("PASS: BIN, ASW, ten KAPA slots, CRC, invalid slot and truncated file");
 }
 private static void testResponse(byte[] original)throws IOException{
  byte[] bin=original.clone();
  for(int band=0;band<10;band++){
   int offset=154+48*band;
   Arrays.fill(bin,offset,offset+22,(byte)0);
   bin[offset+8]=1; // Q24 b0 = 1.0; remaining coefficients and flags are zero.
  }
  require(Math.abs(Snapshot.peqResponseDb(Snapshot.channels(bin)[0],1000))<1e-10,"Flat PEQ response");
  bin[154+8]=2;
  require(Math.abs(Snapshot.peqResponseDb(Snapshot.channels(bin)[0],1000)-20*Math.log10(2))<1e-10,"PEQ coefficient gain");
  bin[154+20]=1;
  require(Double.isNaN(Snapshot.peqResponseDb(Snapshot.channels(bin)[0],1000)),"Unknown band flags");
 }
 private static void testEditing(byte[] original)throws IOException{
  byte[] bin=original.clone();
  for(int band=0;band<10;band++){
   int offset=154+48*band;
   Arrays.fill(bin,offset,offset+22,(byte)0);
   bin[offset+8]=1;
  }
  byte[] revised=Snapshot.editPeqPreview(bin,0,1,1000,1,3);
  Snapshot.Channel result=Snapshot.channels(revised)[0];
  require(Math.abs(result.eqBands[0].gainDb-3)<1e-10,"Edited gain field");
  require(Math.abs(Snapshot.peqResponseDb(result,1000)-3)<0.02,"Edited response");
  require(Snapshot.channels(bin)[0].eqBands[0].gainDb!=3,"Original not modified");
  Snapshot.Channel output=Snapshot.channels(original)[8];
  require(Snapshot.hasHighPass(output)&&Snapshot.hasLowPass(output),"Captured OUT1 enabled HP and LP");
  Snapshot.Channel[] channels=Snapshot.channels(original);
  require(Snapshot.hasHighPass(channels[14])&&Snapshot.hasLowPass(channels[14]),"Captured OUT7 filters");
  require(!Snapshot.hasHighPass(channels[15])&&Snapshot.hasLowPass(channels[15]),"Captured OUT8 disabled HP");
  require(Snapshot.responseDb(channels[14],45,true)>Snapshot.responseDb(channels[14],300,true)+20,"OUT7 subwoofer curve");
  require(Snapshot.responseDb(channels[15],30,true)>Snapshot.responseDb(channels[15],300,true)+20,"OUT8 subwoofer curve");
  require(Snapshot.responseDb(output,125,true)>Snapshot.responseDb(output,1000,true)+25,"Captured output passband");
 }
 private static void writeCrc(byte[] data){
  long crc=Protocol.crc(data,4);
  for(int i=0;i<4;i++)data[i]=(byte)(crc>>>(24-8*i));
 }
 private static byte[][] read(byte[] data)throws IOException{return PresetArchive.read(new ByteArrayInputStream(data));}
 private static byte[] body(byte[] data){return Arrays.copyOfRange(data,2,data.length);}
 private static void reject(byte[] data)throws Exception{
  try{read(data);throw new AssertionError("Invalid archive accepted");}catch(IOException expected){}
 }
 private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
