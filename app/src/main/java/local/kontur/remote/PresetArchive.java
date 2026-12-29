package local.kontur.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

final class PresetArchive {
 static final int SLOT_COUNT=10;
 private static final int ASW_SIZE=Protocol.SIZE-2;
 private static final int HEADER_SIZE=10;
 private static final int RECORD_HEADER=6;

 private PresetArchive(){}

 interface Reader {byte[] read(int slot)throws IOException;}
 static byte[][] collect(int count,Reader reader)throws IOException{
  byte[][] files=new byte[count][];
  for(int i=0;i<count;i++)files[i]=reader.read(i+1);
  return files;
 }

 // KAPA has no model ID. Validate the map of each decoded preset before applying it.
 private static int aswSize(String model)throws IOException{
  if("A8".equals(model)||"C8".equals(model))return ASW_SIZE;
  if("PA6".equals(model))return 15029;
  if("PA8".equals(model))return 17121;
  throw new IOException("Неизвестная модель для KAPA");
 }

 private static int archiveSize(int size){return HEADER_SIZE+SLOT_COUNT*(RECORD_HEADER+size);}

 private static byte[] readBounded(InputStream input,int limit)throws IOException{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  byte[] buffer=new byte[4096];
  for(int n;(n=input.read(buffer))!=-1;){
   if(bytes.size()+n>limit)throw new IOException("Файл превышает размер экспорта KAPA");
   bytes.write(buffer,0,n);
  }
  return bytes.toByteArray();
 }

 static byte[][] read(InputStream input)throws IOException{
  byte[] file=readBounded(input,archiveSize(ASW_SIZE));
  if(file.length==Protocol.SIZE)return new byte[][]{file};
  if(file.length==ASW_SIZE)return new byte[][]{snapshot(file,0,0)};
  return decode(file,ASW_SIZE,true);
 }

 static byte[][] readKapaAsw(String model,InputStream input)throws IOException{
  int size=aswSize(model);
  return decode(readBounded(input,archiveSize(size)),size,false);
 }

 private static byte[][] decode(byte[] file,int size,boolean withSlot)throws IOException{
  if(file.length!=archiveSize(size)){
   // Size is a hint only. Reject the same unsupported files as before.
   if(file.length==15115||file.length==15161||file.length==17263)
    throw new IOException("Похоже, пресет зашифрован. Загрузка и редактирование недоступны. Откройте файл в KADSP. Запись не выполнялась.");
   throw new IOException("Неподдерживаемый размер BIN, ASW или KAPA");
  }
  if(Protocol.crc(file,4)!=Snapshot.value(file,0)||Snapshot.u(file,HEADER_SIZE-1)!=SLOT_COUNT)
   throw new IOException("Повреждён заголовок KAPA или неверная CRC32");
  byte[][] results=new byte[SLOT_COUNT][];
  for(int i=0;i<SLOT_COUNT;i++){
   int offset=HEADER_SIZE+i*(RECORD_HEADER+size);
   int slot=Snapshot.id(file,offset);
   if(slot!=i+1||Protocol.le(file,offset+2)!=size+4)
    throw new IOException("Некорректная запись слота "+(i+1)+" в KAPA");
   int start=offset+RECORD_HEADER;
   results[i]=withSlot?snapshot(file,start,slot):java.util.Arrays.copyOfRange(file,start,start+size);
  }
  return results;
 }

 static byte[] encode(byte[][] presets)throws IOException{
  return encodeRecords(presets,ASW_SIZE,2);
 }

 static byte[] encodeAsw(String model,byte[][] files)throws IOException{
  return encodeRecords(files,aswSize(model),0);
 }

 private static byte[] encodeRecords(byte[][] presets,int size,int prefix)throws IOException{
  if(presets==null||presets.length!=SLOT_COUNT)throw new IOException("KAPA требует 10 слотов");
  byte[] file=new byte[archiveSize(size)];
  file[HEADER_SIZE-1]=SLOT_COUNT;
  for(int i=0;i<SLOT_COUNT;i++){
   byte[] snapshot=presets[i];
   if(snapshot==null||snapshot.length!=size+prefix)throw new IOException("Неверный размер снимка пресета");
   int offset=HEADER_SIZE+i*(RECORD_HEADER+size);
   file[offset+1]=(byte)(i+1);
   int length=size+4;
   for(int b=0;b<4;b++)file[offset+2+b]=(byte)(length>>>(8*b));
   System.arraycopy(snapshot,prefix,file,offset+RECORD_HEADER,size);
  }
  long checksum=Protocol.crc(file,4);
  for(int b=0;b<4;b++)file[b]=(byte)(checksum>>>(24-8*b));
  return file;
 }

 private static byte[] snapshot(byte[] data,int offset,int slot){
  byte[] result=new byte[Protocol.SIZE];
  result[0]=(byte)slot;
  System.arraycopy(data,offset,result,2,ASW_SIZE);
  return result;
 }
}
