package local.kontur.diagnostics;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import java.util.zip.CRC32;

final class CaptureReplay {
 private static final class Peer extends Socket {
  final ByteArrayInputStream input;
  final ByteArrayOutputStream output=new ByteArrayOutputStream();
  Peer(byte[] replies){input=new ByteArrayInputStream(replies);}
  @Override public InputStream getInputStream(){return input;}
  @Override public OutputStream getOutputStream(){return output;}
  @Override public void setSoTimeout(int millis){}
 }
 private static void check(boolean condition,String message){
  if(!condition)throw new AssertionError(message);
 }
 private static byte[] service(int status,int sequence,int id){
  return new byte[]{(byte)0xae,(byte)status,(byte)sequence,(byte)id,(byte)(0xae+status+sequence+id)};
 }
 private static byte[] le(long value){
  return new byte[]{(byte)value,(byte)(value>>>8),(byte)(value>>>16),(byte)(value>>>24)};
 }
 private static void block(ByteArrayOutputStream bytes,byte[] payload,int offset,int size,boolean corrupt){
  CRC32 crc=new CRC32();
  crc.update(payload,offset,size);
  bytes.writeBytes(le(crc.getValue()^(corrupt?1:0)));
  bytes.write(payload,offset,size);
 }
 private static Peer replies(byte[] model, byte[] payload, boolean corrupt){
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  bytes.writeBytes(model);
  bytes.writeBytes(service(5,10,0));
  byte[] length=le(payload.length);
  bytes.writeBytes(length);
  bytes.write((length[0]&255)+(length[1]&255));
  block(bytes,payload,0,498,corrupt);
  bytes.writeBytes(service(5,11,11));
  block(bytes,payload,498,payload.length-498,false);
  bytes.writeBytes(service(7,12,11));
  return new Peer(bytes.toByteArray());
 }

 private static void replay(String modelName,boolean corrupt){
  byte[] model=new byte[128];
  byte[] name=modelName.getBytes(StandardCharsets.US_ASCII);
  System.arraycopy(name,0,model,30,name.length);
  byte[] payload=new byte[751];
  for(int index=0;index<payload.length;index++)payload[index]=(byte)(index*37);
  Peer identify=new Peer(model);
  Peer[] reads={replies(model,payload,corrupt),replies(model,payload,false),
   replies(model,payload,false),replies(model,payload,false)};
  Queue<Socket> peers=new ArrayDeque<>();
  peers.add(identify);
  peers.addAll(Arrays.asList(reads));
  Capture capture=new Capture();
  capture.collect(peers::remove);
  check(peers.isEmpty()&&identify.output.size()==32,"identify and four reads");
  String[] files={"settings.bin","preset-names.bin","telemetry-24.bin","telemetry-25.bin"};
  int[] operations={0x41,0x43,0x24,0x25};
  for(int i=0;i<reads.length;i++){
   byte[] sent=reads[i].output.toByteArray();
   check(sent[1]==0x30&&sent[33]==operations[i]&&sent[38]==10,"read-only operation");
   if(corrupt&&i==0){
    check(sent.length==64&&!capture.files.containsKey(files[i]),"bad CRC stops the transfer");
    check(capture.files.containsKey("partial-41.bin"),"preserve incomplete exchange");
   }else{
    check(sent.length==74,"continuation and completion");
    check(Arrays.equals(Arrays.copyOfRange(sent,64,69),service(5,11,11)),"continuation frame");
    check(Arrays.equals(Arrays.copyOfRange(sent,69,74),service(7,12,11)),"completion frame");
    check(Arrays.equals(payload,capture.files.get(files[i])),"exact captured payload");
   }
  }
  check(capture.files.get("exchange.bin").length>3000,"raw trace");
  check(new String(capture.files.get("exchange-index.tsv"),StandardCharsets.UTF_8).contains("\tRX\t"),"trace index");
 }

 public static void main(String[] args){
  replay("Kontur Audio PA8",false);
  replay("Kontur Audio PA6",false);
  replay("Kontur Audio PA8",true);
  System.out.println("PA8/PA6 replay, read-only frames, trace and CRC failure passed");
 }
}
