package local.kontur.remote;

import java.io.IOException;

public final class LocalRulesTest {
 public static void main(String[] args)throws Exception{
  String header="KonturRemote groups 1\nc8:1067\n";
  String body="768,0,0;768,3,1\n768\n";
  LocalRules rules=LocalRules.parse((header+body).replace("\n","\r\n"));
  if(!rules.source.equals("c8:1067")||rules.subwoofer!=768||!rules.links.equals("0,0,0;768,3,1"))
   throw new AssertionError("Legacy group ignored, synchronization retained");
  for(String invalid:new String[]{"0,0,0;1,1,1\n0","0,0,0\n1","0,0,0;768,128,1\n0",";\n0","0,0,0\n0\nextra"}){
   try{LocalRules.parse(header+invalid);throw new AssertionError(invalid);}
   catch(IOException expected){}
  }
 }
}
