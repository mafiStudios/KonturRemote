package local.kontur.remote;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;

public final class Snapshot {
 private static final int[] OFF={126,684,1242,1800,2358,2916,3474,4032,4610,5889,7168,8447,9726,11005,12284,13563,14842,14933};
 private static final int[] GAIN={0x44f5,0x44f9,0x44fd,0x4501,0x4505,0x4509,0x450d,0x4511,0x4561,0x455d,0x4559,0x4555,0x4551,0x454d,0x4549,0x4545,0x4521,0x451d};
 private static final int[] MUTE={0x44d5,0x44d9,0x44dd,0x44e1,0x44e5,0x44e9,0x44ed,0x44f1,0x4525,0x4529,0x452d,0x4531,0x4535,0x4539,0x453d,0x4541,0x4515,0x4519};
 private static final int[] C8_GAIN={0x450d,0x4511,0x4515,0x4519,0x451d,0x4521,0x4525,0x4529,0x455d,0x4561,0x4565,0x4569,0x456d,0x4571,0x4575,0x4579,0x4555,0x4559};
 private static final int[] C8_MUTE={0x44ed,0x44f1,0x44f5,0x44f9,0x44fd,0x4501,0x4505,0x4509,0x4535,0x4539,0x453d,0x4541,0x4545,0x4549,0x454d,0x4551,0x452d,0x4531};
 static final int[] C8_CROSSOVER={0x60a7,0x607f,0x6057,0x602f,0x6007,0x60f7,0x60cf,0x611f};
 private static final int EQ_RECORD_START=26, EQ_RECORD_SIZE=48, EQ_FREQUENCY_OFFSET=24;
 private static final int FILTER_A_OFFSET=832, FILTER_B_OFFSET=925, MUTE_OFFSET=-5;
 private Snapshot(){}
 static int u(byte[] b,int i){return b[i]&255;}
 static int id(byte[] b,int i){return (u(b,i)<<8)|u(b,i+1);}
 static long value(byte[] b,int i){return ((long)u(b,i)<<24)|((long)u(b,i+1)<<16)|((long)u(b,i+2)<<8)|u(b,i+3);}
 static double doubleBE(byte[] b,int i){
  long bits=((long)u(b,i)<<56)|((long)u(b,i+1)<<48)|((long)u(b,i+2)<<40)|((long)u(b,i+3)<<32)
    |((long)u(b,i+4)<<24)|((long)u(b,i+5)<<16)|((long)u(b,i+6)<<8)|u(b,i+7);
  return Double.longBitsToDouble(bits);
 }
 static String name(byte[] b,int i,int n){int end=i;while(end<i+n&&b[end]!=0)end++;return new String(b,i,end-i,Charset.forName("windows-1251")).trim();}
 public static double db(long v){return v==0?Double.NEGATIVE_INFINITY:20*Math.log10(v/16777216.0);}
 public static long encode(double db){if(!Double.isFinite(db)||db< -100||db>18)throw new IllegalArgumentException("Gain outside offline calculation range");return Math.round(16777216.0*Math.pow(10,db/20));}

 public static final class EqBand {
  public final int number;
  public final double frequencyHz,q,gainDb;
  public final boolean bypassed;
  public final PeqPreview.Type type;
  private final int[] coefficients;
  private final boolean flagsKnown;
  private EqBand(int number,double frequencyHz,double q,double gainDb,int[] coefficients,int bypass,int type){
   this.number=number;this.frequencyHz=frequencyHz;this.q=q;this.gainDb=gainDb;
   this.coefficients=coefficients;
   bypassed=bypass==1&&isIdentity(coefficients);
   this.type=PeqPreview.Type.fromCode(type);
   flagsKnown=this.type!=null&&(bypass==0||bypassed);
  }
  private boolean differsFrom(EqBand other){
   return Double.compare(frequencyHz,other.frequencyHz)!=0
     ||Double.compare(q,other.q)!=0||Double.compare(gainDb,other.gainDb)!=0||bypassed!=other.bypassed||type!=other.type;
  }
  public boolean matchesNeutralPattern(){
   return Math.abs(frequencyHz-1000.0)<0.000001&&Math.abs(q-4.362)<0.000001&&Math.abs(gainDb)<0.000001;
  }
 }
 public static final class Channel {
  public final String group,name;
  public final long gainRaw;
  public final double gainDb;
  public final int muteRaw;
  public final boolean inverted;
  public boolean isMuted(){return muteRaw==0;}
  public final boolean hasDelay;
  public final long delayRaw;
  public final int delayAddress;
  public final EqBand[] eqBands;
  public final boolean eqLayoutRecognized;
  public final boolean hasFilterFrequencyCandidates;
  public final double filterFrequencyAHz,filterFrequencyBHz;
  private int[][] crossover=new int[0][];
  private boolean highPassActive,lowPassActive;
  private Channel(String group,String name,long gainRaw,int muteRaw,boolean inverted,boolean hasDelay,long delayRaw,int delayAddress,EqBand[] eqBands,boolean eqLayoutRecognized,boolean hasFilterFrequencyCandidates,double filterFrequencyAHz,double filterFrequencyBHz){
   this.group=group;this.name=name;this.gainRaw=gainRaw;this.gainDb=db(gainRaw);this.muteRaw=muteRaw;this.inverted=inverted;
   this.hasDelay=hasDelay;this.delayRaw=delayRaw;this.delayAddress=delayAddress;this.eqBands=eqBands;this.eqLayoutRecognized=eqLayoutRecognized;
   this.hasFilterFrequencyCandidates=hasFilterFrequencyCandidates;this.filterFrequencyAHz=filterFrequencyAHz;this.filterFrequencyBHz=filterFrequencyBHz;
  }
 }
 public enum DraftField {
  EQ_FREQUENCY, EQ_Q, EQ_GAIN, FILTER_A, FILTER_B, MUTE_RAW
 }

 // Edits snapshot metadata only. DSP coefficients and transport are outside this format.
 public static byte[] editDraft(byte[] source,int channel,int band,DraftField field,double value)throws IOException{
  Channel[] decoded=channels(source);
  if(channel<0||channel>=decoded.length)throw new IllegalArgumentException("Канал вне диапазона");
  if(!Double.isFinite(value))throw new IllegalArgumentException("Введите конечное число");
  Channel selected=decoded[channel];
  int offset=OFF[channel];
  double min=0,max=96000;
  switch(field){
   case MUTE_RAW:
    if(value!=0&&value!=1)throw new IllegalArgumentException("Mute raw: только 0 или 1");
    byte[] draft=source.clone();
    draft[offset+MUTE_OFFSET]=(byte)value;
    return draft;
   case FILTER_A:
   case FILTER_B:
    if(!selected.hasFilterFrequencyCandidates)throw new IllegalArgumentException("Частоты фильтров не распознаны");
    offset+=field==DraftField.FILTER_A?FILTER_A_OFFSET:FILTER_B_OFFSET;
    break;
   default:
    if(band<1||band>selected.eqBands.length)throw new IllegalArgumentException("Полоса PEQ не распознана");
    offset+=EQ_RECORD_START+(band-1)*EQ_RECORD_SIZE+EQ_FREQUENCY_OFFSET;
    if(field==DraftField.EQ_Q){offset+=8;max=1000;}
    if(field==DraftField.EQ_GAIN){offset+=16;min=-100;max=100;}
  }
  if(value<min||value>max)throw new IllegalArgumentException("Диапазон поля: "+min+"…"+max);
  byte[] draft=source.clone();
  long bits=Double.doubleToLongBits(value);
  for(int i=0;i<8;i++)draft[offset+i]=(byte)(bits>>>(56-8*i));
  return draft;
 }
 static int channelNameOffset(byte[] snapshot,int channel)throws IOException{
  channels(snapshot);
  return nameOffset(channel);
 }

 static int nameOffset(int channel){return OFF[channel]-43;}
 static int gainOffset(int channel){return OFF[channel];}
 static int gainAddress(int channel){return gainAddress(channel,false);}
 static int gainAddress(int channel,boolean c8){return (c8?C8_GAIN:GAIN)[channel];}
 static int muteAddress(int channel){return muteAddress(channel,false);}
 static int muteAddress(int channel,boolean c8){return (c8?C8_MUTE:MUTE)[channel];}

 private static final int[] MIXER_ADDRESSES={0x0200,0x0208,0x0210,0x0218,0x0220,0x0238,0x0230,0x0228,0x0240,0x0248};
 static int mixerAddress(int channel){return MIXER_ADDRESSES[channel-8];}
 static int mixerRecord(int channel){return OFF[channel]+(channel<16?933:10);}

 static int mixerOffset(byte[] snapshot,int channel)throws IOException{
  if(snapshot.length!=Protocol.SIZE||channel<8||channel>=OFF.length)return -1;
  int record=mixerRecord(channel);
  if(u(snapshot,record)!=7||u(snapshot,record+1)!=0||u(snapshot,record+2)!=8
   ||u(snapshot,record+3)!=0||id(snapshot,record+4)!=mixerAddress(channel))return -1;
  return record+6;
 }

 static long[] mixerLevels(byte[] snapshot,int channel)throws IOException{
  int offset=mixerOffset(snapshot,channel);
  if(offset<0)return new long[0];
  long[] levels=new long[8];
  for(int i=0;i<levels.length;i++)levels[i]=value(snapshot,offset+4*i);
  return levels;
 }

 static int muteOffset(int channel){return OFF[channel]+MUTE_OFFSET;}

 enum Scalar {
  MUTE(MUTE_OFFSET,1,"Mute"),
  DELAY(14,4,"Задержка"),
  GAIN(4,4,"Gain");

  final int offset,size;
  final String label;
  Scalar(int offset,int size,String label){
   this.offset=offset;this.size=size;this.label=label;
  }
 }
 static long scalarValue(byte[] snapshot,int channel,Scalar field)throws IOException{
  int offset=scalarOffset(snapshot,channel,field);
  return field.size==1?u(snapshot,offset):value(snapshot,offset);
 }
 static int scalarOffset(byte[] snapshot,int channel,Scalar field)throws IOException{
  Channel data=channels(snapshot)[channel];
  if(field==Scalar.DELAY&&!data.hasDelay)throw new IOException("Запись задержки недоступна для этого канала");
  return OFF[channel]+field.offset;
 }
 public static Channel[] channels(byte[] b)throws IOException{
  return channels(b,false);
 }
 static Channel[] channels(byte[] b,boolean c8)throws IOException{
  if(b==null||b.length!=Protocol.SIZE)throw new IOException("Unknown snapshot size");
  Channel[] result=new Channel[OFF.length];
  for(int i=0;i<OFF.length;i++)result[i]=channel(b,i,c8);
  return result;
 }
 static Channel channel(byte[] b,int i)throws IOException{return channel(b,i,false);}
 private static Channel channel(byte[] b,int i,boolean c8)throws IOException{
   if(b==null||b.length!=Protocol.SIZE||i<0||i>=OFF.length)throw new IOException("Unknown channel or snapshot size");
   int p=OFF[i];
   if(u(b,p)!=0x10||id(b,p+2)!=(c8?C8_GAIN:GAIN)[i]||u(b,p-9)!=0x11||id(b,p-7)!=(c8?C8_MUTE:MUTE)[i]||(u(b,p-5)>1&&(u(b,p-5)!=255||u(b,p-1)!=1)))
    throw new IOException("Unknown gain/mute record for channel "+(i+1));
   int expectedDelayAddress=c8?(i<8?0x004f-i:0x0540+i-8):(i<8?0x0048+i:0x0548+i-8);
   boolean hasDelay=i<16&&u(b,p+10)==0x04&&id(b,p+12)==expectedDelayAddress;
   long delay=hasDelay?value(b,p+14):0;int delayAddress=hasDelay?expectedDelayAddress:-1;
   int eqSlots=i<8?10:i<16?15:0;
   EqBand[] eq=new EqBand[eqSlots];
   boolean eqLayoutRecognized=eqSlots>0&&u(b,p+22)==0x05&&id(b,p+23)==eqSlots;
   // The captured input addresses increase by channel, while output addresses decrease.
   int firstEqAddress=i<8?0x0050+50*i:(c8?0x02e8+75*(i-8):0x04fd-75*(i-8));
   for(int k=0;eqLayoutRecognized&&k<eqSlots;k++){
    int record=p+EQ_RECORD_START+k*EQ_RECORD_SIZE;
    if(id(b,record)!=firstEqAddress+5*k){
     eqLayoutRecognized=false;
     break;
    }
    int at=record+EQ_FREQUENCY_OFFSET;
    double frequency=doubleBE(b,at),q=doubleBE(b,at+8),gain=doubleBE(b,at+16);
    if(!Double.isFinite(frequency)||frequency<0||frequency>96000||!Double.isFinite(q)||q<0||q>1000||!Double.isFinite(gain)||Math.abs(gain)>100){
     eqLayoutRecognized=false;break;
    }
    eq[k]=new EqBand(k+1,frequency,q,gain,coefficients(b,record+2),u(b,record+22),u(b,record+23));
   }
   if(!eqLayoutRecognized)eq=new EqBand[0];
   boolean hasFilterCandidates=i>=8&&i<16;double filterA=0,filterB=0;
   if(hasFilterCandidates){
    filterA=doubleBE(b,p+FILTER_A_OFFSET);filterB=doubleBE(b,p+FILTER_B_OFFSET);
    if(!Double.isFinite(filterA)||filterA<0||filterA>96000||!Double.isFinite(filterB)||filterB<0||filterB>96000){
     hasFilterCandidates=false;filterA=0;filterB=0;
    }
   }
   String group=i<8?"Входы":i<16?"Выходы":"TOSLINK";
   Channel result=new Channel(group,name(b,p-43,32),value(b,p+4),u(b,p-5),u(b,p-1)==1,hasDelay,delay,delayAddress,eq,eqLayoutRecognized,hasFilterCandidates,filterA,filterB);
   if(hasFilterCandidates){
    int startAddress=c8?C8_CROSSOVER[i-8]:0x6007+40*(i-8);
    if(id(b,p+747)==startAddress&&id(b,p+840)==startAddress+20){
     List<int[]> stages=new ArrayList<>(8);
     result.highPassActive=addEnabledStages(b,p+749,p+829,stages);
     result.lowPassActive=addEnabledStages(b,p+842,p+922,stages);
     result.crossover=stages.toArray(new int[0][]);
    }
   }
  return result;
 }
 private static String region(byte[] data,int offset){
  if(offset<OFF[0]-43)return "заголовок снимка";
  for(int i=0;i<OFF.length;i++){
   int start=OFF[i]-43,end=i+1<OFF.length?OFF[i+1]-43:Protocol.SIZE;
   if(offset>=start&&offset<end){
    String group=i<8?"Входы":i<16?"Выходы":"TOSLINK";
    return group+" / "+name(data,start,32);
   }
  }
  return "неразмеченная область";
 }
 public static String rawDiff(byte[] original,byte[] now)throws IOException{
  if(original==null||now==null||original.length!=Protocol.SIZE||now.length!=Protocol.SIZE)
   throw new IOException("BIN должен содержать ровно "+Protocol.SIZE+" байт");
  int changed=0,ranges=0,shown=0;StringBuilder s=new StringBuilder("Побайтовое сравнение: ");
  for(int i=0;i<original.length;i++)if(original[i]!=now[i])changed++;
  if(changed==0)return s.append("отличий нет (0 байт).\n").toString();
  s.append(changed).append(" изменённых байт.\n");
  int i=0;
  while(i<original.length){
   if(original[i]==now[i]){i++;continue;}
   int start=i;while(i<original.length&&original[i]!=now[i])i++;
   int end=i-1;ranges++;
   if(shown<40){
    int length=end-start+1,display=Math.min(length,24);
    s.append(String.format(Locale.ROOT,"0x%04X–0x%04X (%d байт) [%s]: OLD ",start,end,length,region(original,start)));
    for(int j=0;j<display;j++)s.append(String.format(Locale.ROOT,"%02X ",original[start+j]&255));
    if(length>display)s.append("…");
    s.append(" NEW ");
    for(int j=0;j<display;j++)s.append(String.format(Locale.ROOT,"%02X ",now[start+j]&255));
    if(length>display)s.append("…");
    s.append("\n");shown++;
   }
  }
  if(ranges>shown)s.append("Ещё диапазонов не показано: ").append(ranges-shown).append(".\n");
  s.append("Всего диапазонов: ").append(ranges).append(".\n");
  return s.toString();
 }
 public static String compare(byte[] original,byte[] now)throws IOException{
  Channel[] a=channels(original),b=channels(now);
  StringBuilder s=new StringBuilder("Изменённые параметры каналов:\n");int changes=0;
  if(original[0]!=now[0]||original[1]!=now[1])s.append("Номер пресета отличается\n");
  for(int i=0;i<a.length;i++){
   Channel x=a[i],y=b[i];
   boolean gainChanged=x.gainRaw!=y.gainRaw,muteChanged=x.muteRaw!=y.muteRaw;
   boolean delayChanged=x.hasDelay&&y.hasDelay&&x.delayRaw!=y.delayRaw;
   boolean eqChanged=false;
   boolean eqLayoutChanged=x.eqLayoutRecognized!=y.eqLayoutRecognized;
   boolean filterLayoutChanged=x.hasFilterFrequencyCandidates!=y.hasFilterFrequencyCandidates;
   boolean filterChanged=x.hasFilterFrequencyCandidates&&y.hasFilterFrequencyCandidates&&
     (Double.compare(x.filterFrequencyAHz,y.filterFrequencyAHz)!=0||Double.compare(x.filterFrequencyBHz,y.filterFrequencyBHz)!=0);
   for(int k=0;k<Math.min(x.eqBands.length,y.eqBands.length);k++){
    EqBand e=x.eqBands[k],n=y.eqBands[k];
    if(e.differsFrom(n)){eqChanged=true;break;}
   }
   if(gainChanged||muteChanged||delayChanged||eqChanged||filterChanged||eqLayoutChanged||filterLayoutChanged){
    changes++;
    s.append(y.group).append(" / ").append(y.name).append(": ");
    if(gainChanged)s.append(String.format(Locale.ROOT,"gain %.2f → %.2f дБ; ",x.gainDb,y.gainDb));
    if(muteChanged)s.append("Mute raw ").append(x.muteRaw).append(" → ").append(y.muteRaw).append("; ");
    if(delayChanged)s.append("Delay raw ").append(x.delayRaw).append(" → ").append(y.delayRaw).append(" (единица не подтверждена); ");
    if(filterChanged)s.append(String.format(Locale.ROOT,"Filter frequency candidates A/B: %.3f/%.3f → %.3f/%.3f Hz (HPF/LPF mapping unknown); ",x.filterFrequencyAHz,x.filterFrequencyBHz,y.filterFrequencyAHz,y.filterFrequencyBHz));
    if(eqLayoutChanged)
     s.append(x.eqLayoutRecognized?"PEQ-поля второго BIN не распознаны; ":"PEQ-поля первого BIN не распознаны; ");
    if(filterLayoutChanged)
     s.append(x.hasFilterFrequencyCandidates?"Частоты фильтров второго BIN не распознаны; ":"Частоты фильтров первого BIN не распознаны; ");
    for(int k=0;k<Math.min(x.eqBands.length,y.eqBands.length);k++){
     EqBand e=x.eqBands[k],n=y.eqBands[k];
     if(e.differsFrom(n)){
      int frequencyOffset=OFF[i]+EQ_RECORD_START+k*EQ_RECORD_SIZE+EQ_FREQUENCY_OFFSET;
      s.append(String.format(Locale.ROOT,"PEQ B%d: %.3f → %.3f Hz; Q %s → %s; gain %.2f → %.2f дБ; BIN F/Q/G: 0x%04X/0x%04X/0x%04X; ",
        k+1,e.frequencyHz,n.frequencyHz,Double.toString(e.q),Double.toString(n.q),e.gainDb,n.gainDb,
        frequencyOffset,frequencyOffset+8,frequencyOffset+16));
     }
    }
    s.append("\n");
   }
  }
  if(changes==0)s.append("Среди полей, распознанных в обоих BIN, различий нет.\n");
  s.append(rawDiff(original,now));
  return s.toString();
 }
 static final double PEQ_SAMPLE_RATE=96000.0;

 private static int[] coefficients(byte[] bytes,int offset){
  int[] result=new int[5];
  for(int index=0;index<result.length;index++)result[index]=(int)value(bytes,offset+4*index);
  return result;
 }

 private static boolean addEnabledStages(byte[] bytes,int start,int bypass,List<int[]> stages){
  if(u(bytes,bypass)!=0)return false;
  boolean active=false;
  for(int stage=0;stage<4;stage++){
   int[] values=coefficients(bytes,start+20*stage);
   if(isIdentity(values))continue;
   stages.add(values);
   active=true;
  }
  return active;
 }

 private static boolean isIdentity(int[] k){return k[0]==0&&k[1]==0&&k[2]==16777216&&k[3]==0&&k[4]==0;}

 static boolean hasCrossover(Channel channel){return channel.crossover.length>0;}
 static boolean hasHighPass(Channel channel){return channel.highPassActive;}
 static boolean hasLowPass(Channel channel){return channel.lowPassActive;}
 static boolean plotsBand(EqBand band){return band.flagsKnown&&!band.bypassed&&band.type.usesGain()&&!isIdentity(band.coefficients);}

 static boolean hasUnresolvedPeqFlags(Channel channel){
  for(EqBand band:channel.eqBands)if(!band.flagsKnown&&!isIdentity(band.coefficients))return true;
  return false;
 }

 static double peqResponseDb(Channel channel,double hz){
  for(EqBand band:channel.eqBands)if(!band.flagsKnown)return Double.NaN;
  return responseDb(channel,hz,false);
 }

 static double responseDb(Channel channel,double hz,boolean includeCrossover){
  if((channel.eqBands.length==0&&(!includeCrossover||!hasCrossover(channel)))||
     !Double.isFinite(hz)||hz<=0||hz>=PEQ_SAMPLE_RATE/2)return Double.NaN;
  double angle=2*Math.PI*hz/PEQ_SAMPLE_RATE;
  double c1=Math.cos(angle),s1=Math.sin(angle),c2=Math.cos(2*angle),s2=Math.sin(2*angle);
  double sum=0;
  for(EqBand band:channel.eqBands)if(band.flagsKnown)sum+=stageDb(band.coefficients,c1,s1,c2,s2);
  if(includeCrossover)
   for(int[] stage:channel.crossover)sum+=stageDb(stage,c1,s1,c2,s2);
  return sum;
 }

 static double channelResponseDb(Channel channel,double hz,double channelGain){
  double filters=responseDb(channel,hz,true);
  if(Double.isNaN(filters)&&channel.eqBands.length==0&&!hasCrossover(channel)&&Double.isFinite(hz)&&hz>0&&hz<PEQ_SAMPLE_RATE/2)filters=0;
  return filters+channelGain;
 }

 private static double stageDb(int[] k,double c1,double s1,double c2,double s2){
  // Stored order: b2, b1, b0, -a2, -a1. The common Q24 scale cancels.
  double numerator=Math.hypot(k[2]+k[1]*c1+k[0]*c2,k[1]*s1+k[0]*s2);
  double denominator=Math.hypot(16777216.0-k[4]*c1-k[3]*c2,k[4]*s1+k[3]*s2);
  if(denominator==0)return Double.NaN;
  return 20*Math.log10(Math.max(1e-12,numerator/denominator));
 }

 static boolean supportsLivePeq(int channel,EqBand band){
  return channel>=0&&channel<16&&band.number>=1&&band.number<=(channel<8?10:15)&&band.flagsKnown;
 }

 static int peqOffset(int channel,int band){
  return OFF[channel]+EQ_RECORD_START+(band-1)*EQ_RECORD_SIZE;
 }

 static boolean samePeqBand(byte[] first,byte[] second,int channel,int band){
  int offset=OFF[channel]+EQ_RECORD_START+(band-1)*EQ_RECORD_SIZE;
  for(int index=offset;index<offset+EQ_RECORD_SIZE;index++)
   if(first[index]!=second[index])return false;
  return true;
 }

 static byte[] editPeqPreview(byte[] source,int channel,int band,double hz,double q,double db)throws IOException{
  return editPeqPreview(source,channel,band,hz,q,db,false);
 }

 static byte[] editPeqPreview(byte[] source,int channel,int band,double hz,double q,double db,boolean bypass)throws IOException{
  return editPeqPreview(source,channel,band,hz,q,db,PeqPreview.Type.PEQ,bypass);
 }

 static byte[] editPeqPreview(byte[] source,int channel,int band,double hz,double q,double db,PeqPreview.Type type,boolean bypass)throws IOException{
  Channel selected=channel(source,channel);
  if(band<1||band>selected.eqBands.length||!selected.eqBands[band-1].flagsKnown)
   throw new IOException("Эта полоса пока недоступна для правки");
  byte[] result=source.clone();
  PeqPreview.applyPacket(result,PeqPreview.bandPayload(channel,band,hz,q,db,type,bypass));
  return result;
 }

 public static String describe(byte[] b)throws IOException{
  if(b==null||b.length!=Protocol.SIZE)throw new IOException("Unknown snapshot size");
  Channel[] channels=channels(b);
  StringBuilder s=new StringBuilder("Пресет (заголовок): "+id(new byte[]{b[1],b[0]},0)+" · "+name(b,2,32)+"\n");
  for(int i=0;i<channels.length;i++){
   Channel c=channels[i];
   if(i==0||i==8||i==16)s.append("\n").append(c.group).append("\n");
   s.append(String.format(Locale.ROOT,"%s: %s дБ · Mute raw=%d",c.name,c.gainRaw==0?"−∞":String.format(Locale.ROOT,"%+.2f",c.gainDb),c.muteRaw));
   if(c.hasDelay)s.append(" · Delay raw=").append(c.delayRaw).append(" (единица не подтверждена)");
   else if(i<16)s.append(" · Delay record не распознан");
   s.append("\n");
   if(i<16&&!c.eqLayoutRecognized)s.append("  PEQ-поля не распознаны; исходные байты сохранены.\n");
   if(c.hasFilterFrequencyCandidates)
    s.append(String.format(Locale.ROOT,"  Частоты фильтров-кандидаты A/B: %.3f / %.3f Hz (назначение HPF/LPF не установлено)\n",c.filterFrequencyAHz,c.filterFrequencyBHz));
   if(c.eqBands.length>0){
    int active=0;for(EqBand band:c.eqBands)if(!band.matchesNeutralPattern())active++;
    s.append("  PEQ-кандидат: ").append(c.eqBands.length).append(" слотов; не нейтральных по шаблону: ").append(active).append("\n");
    for(EqBand band:c.eqBands)if(!band.matchesNeutralPattern())
     s.append(String.format(Locale.ROOT,"    B%d: %.3f Hz · Q=%.3f · gain=%+.2f дБ\n",band.number,band.frequencyHz,band.q,band.gainDb));
    s.append("  Примечание: frequency/Q/gain — предварительная расшифровка; требуется сверка с изменением одного поля в KADSP.\n");
   }
  }
  return s.toString();
 }
}
