package local.kontur.remote;

public final class ChannelLinksTest {
 public static void main(String[] args){
  int out1=1<<8,out2=1<<9,out3=1<<10,in1=1;
  int mute=1<<ChannelLinks.Parameter.MUTE.ordinal();
  ChannelLinks links=new ChannelLinks((out1|out2)+","+(out1|out3)+",0;"
   +(out1|out2)+","+mute+",1;"+(out2|out3)+","+mute+",1;"+(out3|in1)+","+mute+",0");
  if(!links.encode().startsWith("0,0,0;"))throw new AssertionError("Legacy gain groups must be ignored");
  if(links.synchronizedChannels(8,ChannelLinks.Parameter.MUTE)!=(out2|out3))throw new AssertionError("Overlapping enabled links");
  if(links.synchronizedChannels(8,ChannelLinks.Parameter.GAIN)!=0)throw new AssertionError("Parameter disabled");
  if(links.synchronizedChannels(0,ChannelLinks.Parameter.MUTE)!=0)throw new AssertionError("Disabled link propagated");
  if(!new ChannelLinks(links.encode()).encode().equals(links.encode()))throw new AssertionError("Rules round trip");
  System.out.println("Channel links test passed");
 }
}
