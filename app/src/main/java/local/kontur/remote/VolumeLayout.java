package local.kontur.remote;

import java.util.ArrayList;
import java.util.List;

/** User-local display order and visibility; never changes the DSP configuration. */
final class VolumeLayout {
 final List<Integer> order=new ArrayList<>();
 final boolean[] visible;
 VolumeLayout(int count,String saved){
  visible=new boolean[count];java.util.Arrays.fill(visible,true);
  if(saved!=null&&!saved.isEmpty())for(String item:saved.split(",")){
   String[] fields=item.split(":",-1);if(fields.length!=2)continue;
   try{int n=Integer.parseInt(fields[0]);
    if(n<0||n>=count||order.contains(n)||(!fields[1].equals("0")&&!fields[1].equals("1")))continue;
    order.add(n);visible[n]=fields[1].equals("1");
   }catch(NumberFormatException ignored){}
  }
  for(int n=0;n<count;n++)if(!order.contains(n))order.add(n);
 }
 void move(int position,int delta){int next=position+delta;if(position>=0&&position<order.size()&&next>=0&&next<order.size())java.util.Collections.swap(order,position,next);}
 List<Integer> shown(){List<Integer> result=new ArrayList<>();for(int n:order)if(visible[n])result.add(n);return result;}
 String encode(){StringBuilder out=new StringBuilder();for(int n:order){if(out.length()>0)out.append(',');out.append(n).append(':').append(visible[n]?1:0);}return out.toString();}
}
