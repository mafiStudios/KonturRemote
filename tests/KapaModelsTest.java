package local.kontur.remote;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.CRC32;

public final class KapaModelsTest {
 private interface Attempt {void run()throws IOException;}
 private static void reject(Attempt action)throws IOException{
  try{action.run();throw new AssertionError("Invalid archive accepted");}catch(IOException expected){}
 }
 private static void require(boolean valid){if(!valid)throw new AssertionError();}
 private static void checksum(byte[] file){
  CRC32 crc=new CRC32();
  crc.update(file,4,file.length-4);
  ByteBuffer.wrap(file).putInt((int)crc.getValue());
 }
 private static byte[][] read(String model,byte[] file)throws IOException{
  return PresetArchive.readKapaAsw(model,new ByteArrayInputStream(file));
 }
 public static void main(String[] args)throws Exception{
  String[] models={"A8","C8","PA6","PA8"};
  int[] lengths={15003,15003,15029,17121};
  for(int m=0;m<models.length;m++){
   String model=models[m];
   int size=lengths[m];
   byte[][] files=new byte[10][size];
   ByteBuffer buffer=ByteBuffer.allocate(10+10*(size+6));
   buffer.position(9);buffer.put((byte)10);
   for(int i=0;i<10;i++){
    for(int j=0;j<size;j++)files[i][j]=(byte)(i*17+j);
    buffer.order(ByteOrder.BIG_ENDIAN).putShort((short)(i+1));
    buffer.order(ByteOrder.LITTLE_ENDIAN).putInt(size+4).put(files[i]);
   }
   byte[] file=buffer.array();
   checksum(file);
   require(Arrays.equals(file,PresetArchive.encodeAsw(model,files)));
   require(Arrays.deepEquals(files,read(model,file)));
   if(m<2){
    byte[][] classic=PresetArchive.read(new ByteArrayInputStream(file));
    require(Arrays.equals(file,PresetArchive.encode(classic)));
   }else reject(()->PresetArchive.read(new ByteArrayInputStream(file)));
   reject(()->read(model,Arrays.copyOf(file,file.length-1)));
   reject(()->read(model,Arrays.copyOf(file,file.length+1)));
   reject(()->read(model.equals("PA8")?"PA6":"PA8",file));
   reject(()->PresetArchive.encodeAsw("OTHER",files));
   reject(()->PresetArchive.encodeAsw(model,Arrays.copyOf(files,9)));
   files[9]=new byte[size-1];
   reject(()->PresetArchive.encodeAsw(model,files));
   files[9]=null;
   reject(()->PresetArchive.encodeAsw(model,files));
   for(int index:new int[]{0,9,11,12,file.length-size-5,file.length-size-4}){
    byte[] bad=file.clone();
    bad[index]^=1;
    if(index!=0)checksum(bad);
    reject(()->read(model,bad));
   }
   if(args.length>0){
    Path original=Path.of(args[0],"kapatest"+model.toLowerCase(Locale.ROOT)+".kapa");
    byte[] kadsp=Files.readAllBytes(original);
    require(Arrays.equals(kadsp,PresetArchive.encodeAsw(model,read(model,kadsp))));
    System.out.println(model+" original KADSP round trip "+kadsp.length);
   }
  }
  System.out.println("PASS: KAPA four models, all ten records, CRC, lengths and legacy format");
 }
}
