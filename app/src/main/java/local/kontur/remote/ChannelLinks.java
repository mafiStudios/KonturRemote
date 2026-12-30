package local.kontur.remote;

import java.util.ArrayList;
import java.util.List;

final class ChannelLinks {
 enum Parameter {
  MUTE("Mute"), GAIN("Усиление"), POLARITY("Полярность"), DELAY("Задержка"),
  EQ("Эквалайзер"), CROSSOVER("Кроссовер"), COMPRESSOR("Компрессор");
  final String label;
  Parameter(String label){this.label=label;}
 }

 static final class Link {
  boolean enabled;
  int channels,parameters;

  Link(String stored){this(stored,0x3ffff);}
  Link(String stored,int mask){
   String[] fields=stored.split(",");
   if(fields.length!=3)return;
   try{
    channels=Integer.parseInt(fields[0])&mask;
    parameters=Integer.parseInt(fields[1])&0x7f;
    enabled="1".equals(fields[2]);
   }catch(NumberFormatException ignored){}
  }

  String encode(){return channels+","+parameters+","+(enabled?1:0);}
 }

 // Each bit denotes a band writable on at least one member of this link.
 static int missingBands(int members,int[] writable,int channel){
  if((members&(1<<channel))==0)return 0;
  int union=0;
  for(int i=0;i<writable.length;i++)if((members&(1<<i))!=0)union|=writable[i];
  return union&~writable[channel];
 }
 static String bandRanges(int mask){
  StringBuilder result=new StringBuilder();
  for(int bit=0;bit<31;bit++){
   if((mask&(1<<bit))==0)continue;
   int first=bit;
   while(bit<30&&(mask&(1<<(bit+1)))!=0)bit++;
   if(result.length()>0)result.append(", ");
   result.append(first+1);
   if(first!=bit)result.append('–').append(bit+1);
  }
  return result.toString();
 }

 final List<Link> sync=new ArrayList<>();
 static final int GROUP_COUNT=5;
 private final int inputCount;
 private final int[] groups;

 int group(int channel){return groups[channel];}
 int members(int source){
  int group=groups[source],mask=0;
  if(group==0)return 0;
  for(int c=0;c<groups.length;c++)
   if(c!=source&&groups[c]==group&&(c<inputCount)==(source<inputCount))mask|=1<<c;
  return mask;
 }

 List<Integer> conflicts(int channel){
  List<Integer> result=new ArrayList<>();
  for(int i=0;i<sync.size();i++){
   Link rule=sync.get(i);
   if(rule.enabled&&rule.parameters!=0&&(rule.channels&(1<<channel))!=0)result.add(i);
  }
  return result;
 }

 int grouped(int mask){
  int result=0;
  for(int c=0;c<groups.length;c++)if(groups[c]!=0)result|=1<<c;
  return result&mask;
 }

 void assign(int channel,int group){
  if(group<0||group>GROUP_COUNT)throw new IllegalArgumentException("Линк группы 1–5");
  if(group!=0&&!conflicts(channel).isEmpty())throw new IllegalArgumentException("Конфликт синхронизации");
  groups[channel]=group;
 }

 static double shiftedGain(boolean pa,double from,double to,double requested){
  if(!Double.isFinite(from)||!Double.isFinite(to)||!Double.isFinite(requested))
   throw new IllegalArgumentException("Усиление канала не распознано");
  double value=(Math.round(to*100)+Math.round(requested*100)-Math.round(from*100))/100.0;
  return Math.max(ControlBounds.minGain(pa),Math.min(ControlBounds.maxGain(pa),value));
 }

 static int shiftedDelay(boolean pa,boolean output,long from,long to,int samples){
  return shiftedDelay(pa,output,false,from,to,samples);
 }
 static int shiftedDelay(boolean pa,boolean output,boolean c8,long from,long to,int samples){
  long max=Math.round(ControlBounds.delayMax(pa,output,c8)*96);
  if(from<0||to<0||from>max||to>max)throw new IllegalArgumentException("Задержка канала вне диапазона");
  return (int)Math.max(0,Math.min(max,to+samples-from));
 }


 ChannelLinks(String stored){this(stored,8,18);}
 ChannelLinks(String stored,int inputs,int count){
  inputCount=inputs;groups=new int[count];
  int mask=(1<<count)-1;
  String[] rows=stored.split(";");
  // Never reactivate legacy three-mask gain links.
  for(int i=1;i<rows.length;i++)sync.add(new Link(rows[i],mask));
  if(rows.length==0)return;
  String[] fields=rows[0].split(",",-1);
  if(fields.length!=GROUP_COUNT)return;
  int[] masks=new int[GROUP_COUNT];
  int seen=0;
  for(int i=0;i<fields.length;i++){
   try{masks[i]=Integer.parseInt(fields[i]);}catch(NumberFormatException malformed){return;}
   if((masks[i]&~mask)!=0||(seen&masks[i])!=0)return;
   seen|=masks[i];
  }
  for(int c=0;c<count;c++){
   if(!conflicts(c).isEmpty())continue;
   for(int g=0;g<GROUP_COUNT;g++)if((masks[g]&(1<<c))!=0)groups[c]=g+1;
  }
 }

 String encode(){
  StringBuilder out=new StringBuilder();
  if(grouped(-1)==0)out.append("0,0,0");
  else for(int g=1;g<=GROUP_COUNT;g++){
   int mask=0;
   for(int c=0;c<groups.length;c++)if(groups[c]==g)mask|=1<<c;
   if(g>1)out.append(',');
   out.append(mask);
  }
  for(Link link:sync)out.append(';').append(link.encode());
  return out.toString();
 }

 int synchronizedChannels(int source,Parameter parameter){
  if(groups[source]!=0)return members(source);
  int result=1<<source,previous;
  do{
   previous=result;
   for(Link link:sync)
    if(link.enabled&&(link.parameters&(1<<parameter.ordinal()))!=0&&(link.channels&result)!=0)result|=link.channels;
  }while(result!=previous);
  return result&~(1<<source);
 }

}
