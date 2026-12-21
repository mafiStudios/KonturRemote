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

 final List<Link> sync=new ArrayList<>();
 final int[] gainGroups=new int[3];

 ChannelLinks(String stored){this(stored,8,18);}
 ChannelLinks(String stored,int inputs,int count){
  int mask=(1<<count)-1;
  String[] rows=stored.split(";");
  String[] groups=rows[0].split(",");
  for(int i=0;i<Math.min(groups.length,gainGroups.length);i++){
   try{gainGroups[i]=Integer.parseInt(groups[i])&mask&(-1<<inputs);}
   catch(NumberFormatException ignored){}
  }
  for(int i=1;i<rows.length;i++)sync.add(new Link(rows[i],mask));
 }

 String encode(){
  StringBuilder out=new StringBuilder(gainGroups[0]+","+gainGroups[1]+","+gainGroups[2]);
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

 int groupedOutputs(int source){
  int bit=1<<source,targets=0;
  for(int members:gainGroups)if((members&bit)!=0)targets|=members;
  return targets&~bit;
 }

 static double shiftedGain(double gain,double change){
  return Math.round(Math.max(-40,Math.min(15,gain+change))*100)/100.0;
 }
}
