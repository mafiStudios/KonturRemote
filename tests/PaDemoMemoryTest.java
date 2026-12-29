package local.kontur.remote;
import java.io.*;
import java.util.Arrays;
public class PaDemoMemoryTest {
 public static void main(String[] args)throws Exception{
  for(int model:new int[]{6,8}){
   PaDemoDevice demo=new PaDemoDevice(new FileInputStream("app/src/main/assets/demo/pa"+model+".bin"));
   demo.save(2,"Длинное имя");
   byte[] stored=demo.exportSlot(2);
   demo.apply(new PaEditor(demo.state()).gain(14,-17));
   PaProtocol.State before=demo.state();
   byte[] oldNames=before.slots.clone();
   demo.rename(2,"Тест");
   byte[] result=demo.exportSlot(2);
   if(!Arrays.equals(before.settings,demo.state().settings)||!Arrays.equals(oldNames,before.slots)
      ||!Arrays.equals(Arrays.copyOfRange(stored,32,stored.length),Arrays.copyOfRange(result,32,result.length))
      ||!demo.state().names[1].equals("Тест"))throw new AssertionError("Rename changed audio");
   demo.select(2);
   if(!PaProtocol.name(demo.state().settings,2).equals("Тест"))throw new AssertionError("Rename missing");
   for(int slot:new int[]{0,1,2,11}){
    try{demo.rename(slot,"x");throw new AssertionError("Invalid slot accepted");}catch(IOException expected){}
   }
  }
 }
}
