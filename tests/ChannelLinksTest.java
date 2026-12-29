package local.kontur.remote;

public final class ChannelLinksTest {
 public static void main(String[] args){
  int[] bands={1023,32767,5,65535};
  if(!"11–15".equals(ChannelLinks.bandRanges(ChannelLinks.missingBands(7,bands,0)))
    ||!"2, 4–15".equals(ChannelLinks.bandRanges(ChannelLinks.missingBands(7,bands,2)))
    ||ChannelLinks.missingBands(7,bands,1)!=0||ChannelLinks.missingBands(3,bands,2)!=0)
   throw new AssertionError("EQ restrictions must follow selected channels");
  int out1=1<<8,out2=1<<9,out3=1<<10,in1=1;
  int mute=1<<ChannelLinks.Parameter.MUTE.ordinal();
  ChannelLinks links=new ChannelLinks((out1|out2)+","+(out1|out3)+",0;"
   +(out1|out2)+","+mute+",1;"+(out2|out3)+","+mute+",1;"+(out3|in1)+","+mute+",0");
  if(!links.encode().startsWith("0,0,0;"))throw new AssertionError("Legacy gain groups must be ignored");
  if(links.synchronizedChannels(8,ChannelLinks.Parameter.MUTE)!=(out2|out3))throw new AssertionError("Overlapping enabled links");
  if(links.synchronizedChannels(8,ChannelLinks.Parameter.GAIN)!=0)throw new AssertionError("Parameter disabled");
  if(links.synchronizedChannels(0,ChannelLinks.Parameter.MUTE)!=0)throw new AssertionError("Disabled link propagated");
  if(!new ChannelLinks(links.encode()).encode().equals(links.encode()))throw new AssertionError("Rules round trip");
  for(int[] model:new int[][]{{8,18},{8,18},{14,24},{14,26}}){
   ChannelLinks quick=new ChannelLinks("",model[0],model[1]);
   int first=model[0],count=model[1],a=1<<first,b=1<<(count-1),outside=1<<count;
   for(int g=1;g<=5;g++){
    quick.assign(g-1,g);quick.assign(count-g,g);
   }
   quick.assign(5,5);quick.assign(count-6,5);
   ChannelLinks reopened=new ChannelLinks(quick.encode(),first,count);
   if(reopened.members(4)!=(1<<5)||reopened.members(count-5)!=(1<<(count-6)))throw new AssertionError("Group 5");
   for(int c=0;c<count;c++)if(reopened.group(c)!=quick.group(c))throw new AssertionError("Persistence");
   quick=new ChannelLinks("",first,count);
   quick.assign(0,1);quick.assign(1,1);
   quick.assign(first,1);quick.assign(first+1,1);
   if(quick.members(0)!=2||quick.members(first)!=(1<<(first+1)))throw new AssertionError("Group leakage");
   quick.assign(first+1,2);
   if(quick.members(first)!=0)throw new AssertionError("Old group retained");
   quick.assign(first+1,1);
   for(ChannelLinks.Parameter p:ChannelLinks.Parameter.values())
    if(quick.synchronizedChannels(first,p)!=(1<<(first+1)))throw new AssertionError(p);
   quick.assign(first+1,0);
   if(quick.members(first)!=0)throw new AssertionError("Did not detach");
   ChannelLinks mixed=new ChannelLinks("0,0,0;3,2,1",model[0],model[1]);
   if(mixed.conflicts(1).size()!=1)throw new AssertionError("No conflict");
   try{mixed.assign(0,1);throw new AssertionError("Conflict accepted");}catch(IllegalArgumentException expected){}
   mixed.sync.get(0).enabled=false;mixed.assign(0,1);
   if(mixed.grouped(3)!=1)throw new AssertionError("Reverse conflict");
   for(ChannelLinks.Parameter parameter:ChannelLinks.Parameter.values()){
    int bit=1<<parameter.ordinal();
    ChannelLinks perModel=new ChannelLinks("0,0,0;"+(a|b|outside)+","+bit+",1;malformed",first,count);
    if(perModel.synchronizedChannels(first,parameter)!=b)throw new AssertionError("Model/channel mask");
    for(ChannelLinks.Parameter other:ChannelLinks.Parameter.values())if(other!=parameter&&perModel.synchronizedChannels(first,other)!=0)throw new AssertionError("Unselected parameter propagation");
    if(!new ChannelLinks(perModel.encode(),first,count).encode().equals(perModel.encode()))throw new AssertionError("Round trip");
   }
  }
  if(ChannelLinks.shiftedGain(true,-3.48,-5.01,-3.73)!=-5.26||
     ChannelLinks.shiftedGain(true,0,-1.4,-8)!=-9.4||
     ChannelLinks.shiftedGain(true,0,-1.4,-40)!=-40||
     ChannelLinks.shiftedGain(false,0,14.9,1)!=15||
     ChannelLinks.shiftedGain(true,0,11.9,1)!=12||
     ChannelLinks.shiftedDelay(true,true,1993,1981,1992)!=1980||
     ChannelLinks.shiftedDelay(true,true,1993,1981,0)!=0||
     ChannelLinks.shiftedDelay(false,false,1,979,10)!=980)
   throw new AssertionError("Linked offsets or bounds");
  System.out.println("Channel links test passed");
 }
}
