package local.kontur.remote;

/** A relative volume reading is valid only for the matching output state. */
final class VolumeHistory {
 static final int MAX_OFFSET=288;
 private VolumeHistory(){}
 static String encode(int master,int sub,String signature){
  return master+"|"+sub+"|"+signature;
 }
 static int[] restore(String saved,String signature){
  int[] result=confirmed(saved,signature);return result==null?new int[2]:result;
 }
 static int[] confirmed(String saved,String signature){
  if(saved!=null){
   String[] fields=saved.split("\\|",3);
   if(fields.length==3&&fields[2].equals(signature))try{
    int master=Integer.parseInt(fields[0]),sub=Integer.parseInt(fields[1]);
    if(Math.abs((long)master)<=MAX_OFFSET&&Math.abs((long)sub)<=MAX_OFFSET)return new int[]{master,sub};
   }catch(NumberFormatException ignored){}
  }
  return null;
 }
 static String signature(int subMask,long[] outputGains){
  StringBuilder out=new StringBuilder().append(subMask);
  for(long gain:outputGains)out.append(':').append(gain);
  return out.toString();
 }
}
