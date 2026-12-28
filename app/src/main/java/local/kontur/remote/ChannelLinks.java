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

 ChannelLinks(String stored){this(stored,8,18);}
 ChannelLinks(String stored,int inputs,int count){
  int mask=(1<<count)-1;
  String[] rows=stored.split(";");
  // First field is the legacy group record. Keep the file format, ignore old gain groups.
  for(int i=1;i<rows.length;i++)sync.add(new Link(rows[i],mask));
 }

 String encode(){
  StringBuilder out=new StringBuilder("0,0,0");
  for(Link link:sync)out.append(';').append(link.encode());
  return out.toString();
 }

 int synchronizedChannels(int source,Parameter parameter){
  int result=1<<source,previous;
  do{
   previous=result;
   for(Link link:sync)
    if(link.enabled&&(link.parameters&(1<<parameter.ordinal()))!=0&&(link.channels&result)!=0)result|=link.channels;
  }while(result!=previous);
  return result&~(1<<source);
 }

}
