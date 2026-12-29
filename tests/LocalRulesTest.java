package local.kontur.remote;

import java.io.IOException;

public final class LocalRulesTest {
 public static void main(String[] args)throws Exception{
  String header="KonturRemote groups 1\nc8:1067\n";
  String body="768,0,0;768,3,1\n768\n";
  LocalRules rules=LocalRules.parse((header+body).replace("\n","\r\n"));
  if(!rules.source.equals("c8:1067")||rules.subwoofer!=768||!rules.links.equals("0,0,0;768,3,1"))
   throw new AssertionError("Legacy group ignored, synchronization retained");
  String updated="1,2,4,8,768;48,3,1";
  if(!LocalRules.parse(header+updated+"\n0").links.equals(updated))throw new AssertionError("Five groups");
  for(String invalid:new String[]{"1,1,0,0,0\n0","0,0,0,0,262144\n0","1,0,0,0,0;3,1,1\n0","0,0,0;1,1,1\n0","0,0,0\n1","0,0,0;768,128,1\n0",";\n0","0,0,0\n0\nextra"}){
   try{LocalRules.parse(header+invalid);throw new AssertionError(invalid);}
   catch(IOException expected){}
  }
 }
}
