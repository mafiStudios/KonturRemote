package local.kontur.remote;
import java.nio.file.*;import java.util.*;
public class WritePreviewTest{
 public static void main(String[] args)throws Exception{
  int n=0;
  for(String line:Files.readAllLines(Paths.get("tests/write-vectors.txt"))){
   if(line.isEmpty()||line.startsWith("#"))continue;
   String[] parts=line.split(" ");WritePreview.Parameter p=WritePreview.Parameter.valueOf(parts[0]);
   byte[] expected=HexFormat.of().parseHex(parts[1]);int seq=expected[6]&255;long val=Snapshot.value(expected,14);
   byte[] actual=p.type==0x10?WritePreview.gain(p,seq,Math.rint(Snapshot.db(val)*4)/4):WritePreview.raw(p,seq,val);
   if(!Arrays.equals(expected,actual))throw new AssertionError(line+" got "+Protocol.hex(actual));n++;
   if(!WritePreview.ackMatches(new byte[]{1,(byte)seq},seq)||WritePreview.ackMatches(new byte[]{1,(byte)(seq+1)},seq))throw new AssertionError("ACK");
  }
  if(n!=23)throw new AssertionError(n);
  try{Protocol.frame(0x29,new byte[0]);throw new AssertionError("Write enabled");}catch(IllegalArgumentException expected){}
  try{WritePreview.raw(WritePreview.Parameter.IN1_MUTE,1,1);throw new AssertionError("Bad raw mute");}catch(IllegalArgumentException expected){}
  try{WritePreview.gain(WritePreview.Parameter.IN1_GAIN,1,4);throw new AssertionError("Bad gain");}catch(IllegalArgumentException expected){}
  System.out.println("PASS: "+n+" exact captured frames; ACK matching; guards");
 }
}
