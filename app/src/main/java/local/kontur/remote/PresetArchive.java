package local.kontur.remote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.CRC32;

final class PresetArchive {
 static final int SLOT_COUNT=10;
 private static final int ASW_SIZE=Protocol.SIZE-2;
 private static final int HEADER_SIZE=10;
 private static final int RECORD_HEADER=6;
 private static final int RECORD_SIZE=RECORD_HEADER+ASW_SIZE;
 private static final int KAPA_SIZE=HEADER_SIZE+SLOT_COUNT*RECORD_SIZE;

 private PresetArchive(){}

 interface Reader {byte[] read(int slot)throws IOException;}
 static byte[][] collect(int count,Reader reader)throws IOException{
  byte[][] files=new byte[count][];
  for(int i=0;i<count;i++)files[i]=reader.read(i+1);
  return files;
 }

 static byte[][] read(InputStream input)throws IOException{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  byte[] buffer=new byte[4096];
  for(int n;(n=input.read(buffer))!=-1;){
   if(bytes.size()+n>KAPA_SIZE)throw new IOException("Файл превышает размер экспорта KAPA");
   bytes.write(buffer,0,n);
  }
  byte[] file=bytes.toByteArray();
  if(file.length==Protocol.SIZE)return new byte[][]{file};
  if(file.length==ASW_SIZE)return new byte[][]{snapshot(file,0,0)};
  if(file.length!=KAPA_SIZE)throw new IOException("Неподдерживаемый размер BIN, ASW или KAPA");
  CRC32 crc=new CRC32();
  crc.update(file,4,file.length-4);
  if(crc.getValue()!=Snapshot.value(file,0)||Snapshot.u(file,HEADER_SIZE-1)!=SLOT_COUNT)
   throw new IOException("Повреждён заголовок KAPA или неверная CRC32");
  byte[][] results=new byte[SLOT_COUNT][];
  for(int i=0;i<SLOT_COUNT;i++){
   int offset=HEADER_SIZE+i*RECORD_SIZE;
   int slot=Snapshot.id(file,offset);
   if(slot!=i+1||Protocol.le(file,offset+2)!=ASW_SIZE+4)
    throw new IOException("Некорректная запись слота "+(i+1)+" в KAPA");
   results[i]=snapshot(file,offset+RECORD_HEADER,slot);
  }
  return results;
 }

 static byte[] encode(byte[][] presets)throws IOException{
  if(presets.length!=SLOT_COUNT)throw new IOException("KAPA требует 10 слотов");
  byte[] file=new byte[KAPA_SIZE];
  file[HEADER_SIZE-1]=SLOT_COUNT;
  for(int i=0;i<SLOT_COUNT;i++){
   byte[] snapshot=presets[i];
   if(snapshot.length!=Protocol.SIZE)throw new IOException("Неверный размер снимка пресета");
   int offset=HEADER_SIZE+i*RECORD_SIZE;
   file[offset+1]=(byte)(i+1);
   int length=ASW_SIZE+4;
   for(int b=0;b<4;b++)file[offset+2+b]=(byte)(length>>>(8*b));
   System.arraycopy(snapshot,2,file,offset+RECORD_HEADER,ASW_SIZE);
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
