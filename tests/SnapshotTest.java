package local.kontur.remote;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class SnapshotTest{
 static byte[] capturedSnapshot(Path path)throws Exception{
  List<String> lines=Files.readAllLines(path,StandardCharsets.US_ASCII);
  byte[] data=new byte[Protocol.SIZE];int offset=0,expectedBlock=0;
  for(int i=2;i<lines.size()&&expectedBlock<30;i++){
   String line=lines.get(i).trim();if(line.isEmpty())continue;
   String[] parts=line.split("\\s+");if(parts.length<2)continue;
   byte[] packet=HexFormat.of().parseHex(parts[1]);
   if(packet.length<6)continue;
   int block=(packet[4]&255)|((packet[5]&255)<<8);
   if(block!=expectedBlock)continue;
   Protocol.check(packet);
   int n=packet.length-6;
   if(offset+n>data.length)throw new IOException("Replay exceeds snapshot size");
   System.arraycopy(packet,6,data,offset,n);offset+=n;expectedBlock++;
  }
  if(expectedBlock!=30||offset!=Protocol.SIZE)throw new IOException("Replay snapshot incomplete: "+expectedBlock+" blocks, "+offset+" bytes");
  return data;
 }
 private static void putDoubleBE(byte[] b,int offset,double value){
  long bits=Double.doubleToLongBits(value);
  for(int i=0;i<8;i++)b[offset+i]=(byte)(bits>>>(56-i*8));
 }
 private static int count(String text,String token){int n=0,p=0;while((p=text.indexOf(token,p))>=0){n++;p+=token.length();}return n;}
 public static void main(String[] args)throws Exception{
  double[] d={0,1.75,2,2.5,2.75,3};long[] v={0x1000000,0x139241a,0x14248f0,0x15561a9,0x15f599a,0x1699c0f};
  for(int i=0;i<d.length;i++){if(Snapshot.encode(d[i])!=v[i]||Math.abs(Snapshot.db(v[i])-d[i])>0.00001)throw new AssertionError("Gain "+d[i]);}
  try{Snapshot.describe(new byte[Protocol.SIZE]);throw new AssertionError("Invalid layout accepted");}catch(IOException expected){}
  if(args.length==0)throw new AssertionError("Supply tests/replay.txt");
  byte[] original=capturedSnapshot(Paths.get(args[0]));
  testDraftEdits(original);
  byte[] relocated=original.clone();
  int gain=Snapshot.gainOffset(0), mute=Snapshot.muteOffset(0);
  relocated[gain+3]++;
  relocated[mute-1]++;
  int band=Snapshot.peqOffset(8,1);
  for(int i=0;i<15;i++){relocated[band+48*i]=0x26;relocated[band+48*i+1]=(byte)(5*i);}
  int filter=OutputControl.offset(8,true);
  int lowFilter=OutputControl.offset(8,false);
  relocated[filter]=0x74;relocated[filter+1]=0;
  relocated[lowFilter]=0x74;relocated[lowFilter+1]=20;
  if(Snapshot.channels(relocated)[8].eqBands.length!=15||!OutputControl.filterSupported(relocated,8,true))
   throw new AssertionError("A valid snapshot with shifted addresses was rejected");
  byte[] eqPacket=PeqPreview.bandPayload(relocated,8,1,1000,1,0,PeqPreview.Type.PEQ,false);
  byte[] filterPacket=OutputControl.filter(relocated,8,true,true,80,OutputControl.BUTTERWORTH,2);
  if(Snapshot.id(eqPacket,32)!=Snapshot.id(relocated,band)||Snapshot.id(filterPacket,32)!=Snapshot.id(relocated,filter))
   throw new AssertionError("Packet used a fixed address instead of the address in the snapshot");
  Snapshot.requireCompatiblePreset(original,original);
  try{
   Snapshot.requireCompatiblePreset(original,relocated);
   throw new AssertionError("Preset with mismatched addresses was allowed");
  }catch(IOException expected){}
  String report=Snapshot.describe(original);
  Snapshot.Channel[] channels=Snapshot.channels(original);
  if(channels.length!=18)throw new AssertionError("Expected 18 channels");
  if(count(report,"Delay raw=")!=16)throw new AssertionError("Expected 16 decoded delay raw records");
  for(int i=0;i<16;i++){
   if(!channels[i].hasDelay||channels[i].delayRaw!=0)throw new AssertionError("Unexpected delay raw for channel "+i);
  }
  if(channels[16].hasDelay||channels[17].hasDelay)throw new AssertionError("TOSLINK layout incorrectly classified as delay");
  if(channels[0].eqBands.length!=10||channels[8].eqBands.length!=15||channels[16].eqBands.length!=0)
   throw new AssertionError("Unexpected PEQ slot counts");
  Snapshot.EqBand inputBand=channels[0].eqBands[0],outBand=channels[12].eqBands[0],subBand=channels[15].eqBands[0];
  if(inputBand.frequencyHz!=1000.0||Math.abs(inputBand.q-4.362)>0.000001||inputBand.gainDb!=0.0)
   throw new AssertionError("Input PEQ neutral pattern mismatch");
  if(outBand.frequencyHz!=140.0||outBand.q!=5.0||outBand.gainDb!=-9.0)
   throw new AssertionError("Output PEQ candidate tuple mismatch");
  if(subBand.frequencyHz!=49.0||Math.abs(subBand.q-1.4)>0.000001||subBand.gainDb!=-7.0)
   throw new AssertionError("Output 8 PEQ candidate tuple mismatch");
  if(!channels[8].hasFilterFrequencyCandidates||channels[8].filterFrequencyAHz!=65.0||channels[8].filterFrequencyBHz!=200.0)
   throw new AssertionError("Output 1 filter frequency candidates mismatch");
  if(channels[10].filterFrequencyAHz!=8000.0||channels[10].filterFrequencyBHz!=6300.0)
   throw new AssertionError("Output 3 filter frequency candidates mismatch");
  if(channels[15].filterFrequencyAHz!=10.0||channels[15].filterFrequencyBHz!=65.0)
   throw new AssertionError("Output 8 filter frequency candidates mismatch");
  if(!report.contains("единица не подтверждена"))throw new AssertionError("Delay unit caveat missing");
  byte[] changed=original.clone();changed[126+17]=1;
  String diff=Snapshot.compare(original,changed);
  if(!diff.contains("Delay raw 0 → 1"))throw new AssertionError("Delay change not reported: "+diff);
  if(!diff.contains("0x008F–0x008F (1 байт)"))throw new AssertionError("Raw byte offset missing: "+diff);
  if(!diff.contains("[Входы / "))throw new AssertionError("Raw diff channel label missing: "+diff);
  if(!Snapshot.rawDiff(original,original).contains("отличий нет"))throw new AssertionError("Identical raw diff should be empty");
  String raw=Snapshot.rawDiff(original,changed);
  if(!raw.contains("0x008F–0x008F (1 байт)"))throw new AssertionError("Raw diff offset missing: "+raw);
  if(raw.contains("\\n"))throw new AssertionError("Raw diff contains literal newline escape: "+raw);
  byte[] eqChanged=original.clone();putDoubleBE(eqChanged,9726+50,141.0);
  String eqDiff=Snapshot.compare(original,eqChanged);
  if(!eqDiff.contains("PEQ B1: 140.000 → 141.000 Hz"))throw new AssertionError("PEQ change not reported: "+eqDiff);
  if(!eqDiff.contains("BIN F/Q/G: 0x2630/0x2638/0x2640"))
   throw new AssertionError("PEQ field offsets missing: "+eqDiff);
  byte[] qChanged=original.clone();
  putDoubleBE(qChanged,4610+58,4.80033);
  putDoubleBE(qChanged,5889+58,4.80033);
  String qDiff=Snapshot.compare(qChanged,original);
  if(count(qDiff,"Q 4.80033 → 4.362")!=2||count(qDiff,"PEQ B1:")!=2)
   throw new AssertionError("Expected both synthetic output B1 Q differences: "+qDiff);
  byte[] unknownEqHeader=original.clone();
  unknownEqHeader[126+24]=9;
  byte[] unknownEqAddress=original.clone();
  unknownEqAddress[9726+27+14*48]^=1;
  if(Snapshot.channels(unknownEqHeader)[0].eqLayoutRecognized||Snapshot.channels(unknownEqAddress)[12].eqLayoutRecognized)
   throw new AssertionError("Plausible PEQ values cannot override an unfamiliar header or slot address");
  if(!Snapshot.compare(original,unknownEqAddress).contains("PEQ-поля второго BIN не распознаны")
    ||!Snapshot.compare(unknownEqAddress,original).contains("PEQ-поля первого BIN не распознаны"))
   throw new AssertionError("Unrecognized PEQ layout must be reported in either comparison direction");
  byte[] filterChanged=original.clone();putDoubleBE(filterChanged,4610+832,66.0);
  String filterDiff=Snapshot.compare(original,filterChanged);
  if(!filterDiff.contains("Filter frequency candidates A/B: 65.000/200.000 → 66.000/200.000 Hz"))
   throw new AssertionError("Filter candidate change not reported: "+filterDiff);
  byte[] unknown=original.clone();unknown[126+10]=0x05;
  Snapshot.Channel unknownChannel=Snapshot.channels(unknown)[0];
  if(unknownChannel.hasDelay||unknownChannel.gainRaw!=channels[0].gainRaw)
   throw new AssertionError("Unknown delay record should not block known channel fields");
  if(!Snapshot.describe(unknown).contains("Delay record не распознан"))
   throw new AssertionError("Unknown delay record warning missing");
  byte[] unknownEq=original.clone();putDoubleBE(unknownEq,9726+50,Double.NaN);
  Snapshot.Channel unknownEqChannel=Snapshot.channels(unknownEq)[12];
  if(unknownEqChannel.eqLayoutRecognized||unknownEqChannel.eqBands.length!=0)
   throw new AssertionError("Unknown PEQ record should be skipped, not reject the snapshot");
  byte[] unknownFilter=original.clone();putDoubleBE(unknownFilter,4610+832,Double.NaN);
  if(Snapshot.channels(unknownFilter)[8].hasFilterFrequencyCandidates)
   throw new AssertionError("Unknown filter candidate should be skipped");
  if(!Snapshot.compare(original,unknownFilter).contains("Частоты фильтров второго BIN не распознаны"))
   throw new AssertionError("Unrecognized filter layout must be reported");
  if(!Snapshot.describe(unknownFilter).contains("PEQ-кандидат"))
   throw new AssertionError("Unknown filter candidate should not block PEQ decoding");
  System.out.println("PASS: captured 15005-byte replay, 18 channels, 16 delay raw records, 10/15 EQ-like slots, filter-frequency candidates, EQ/delay/filter diff and unknown-layout rejection");
 }
 private static void testDraftEdits(byte[] original)throws Exception{
  byte[] before=original.clone();
  byte[] expected=original.clone();
  byte[] draft=original;
  Snapshot.DraftField[] fields=Snapshot.DraftField.values();
  int[] offsets={4610+50,4610+58,4610+66,4610+832,4610+925,4610-5};
  double[] values={1234.5,4.80033,-3.25,70,190,1};
  for(int i=0;i<fields.length;i++){
   draft=Snapshot.editDraft(draft,8,1,fields[i],values[i]);
   if(fields[i]==Snapshot.DraftField.MUTE_RAW)expected[offsets[i]]=1;
   else putDoubleBE(expected,offsets[i],values[i]);
   if(!Arrays.equals(draft,expected)||!Arrays.equals(original,before))
    throw new AssertionError("Unexpected draft bytes or mutated original: "+fields[i]);
  }
  Snapshot.Channel selected=Snapshot.channels(draft)[8];
  if(selected.eqBands[0].frequencyHz!=1234.5||selected.eqBands[0].q!=4.80033
    ||selected.eqBands[0].gainDb!=-3.25||selected.filterFrequencyAHz!=70
    ||selected.filterFrequencyBHz!=190||selected.muteRaw!=1)
   throw new AssertionError("Draft fields did not round-trip");
  assertDraftRejected(original,16,1,Snapshot.DraftField.EQ_Q,4);
  assertDraftRejected(original,0,1,Snapshot.DraftField.FILTER_A,70);
  assertDraftRejected(original,8,16,Snapshot.DraftField.EQ_GAIN,-3);
  assertDraftRejected(original,8,1,Snapshot.DraftField.EQ_Q,Double.NaN);
  assertDraftRejected(original,8,1,Snapshot.DraftField.MUTE_RAW,2);
 }
 private static void assertDraftRejected(byte[] source,int channel,int band,Snapshot.DraftField field,double value)throws Exception{
  try{
   Snapshot.editDraft(source,channel,band,field,value);
   throw new AssertionError("Invalid draft edit accepted: "+field);
  }catch(IllegalArgumentException expected){}
 }
}
