package local.kontur.remote;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

public class DiagnosticsTest {
 static void require(boolean b,String m){if(!b)throw new AssertionError(m);}
 static byte[] model(){
  byte[] m=new byte[128];byte[] label="KonturAudio A8".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  System.arraycopy(label,0,m,30,label.length);return m;
 }
 static void command(DataInputStream in,int cmd)throws Exception{
  require(Arrays.equals(Protocol.read(in,32),Protocol.frame(cmd,new byte[0])),"unexpected command "+cmd);
 }
 static void runTimeoutTest(boolean blockStage)throws Exception{
  try(ServerSocket server=new ServerSocket(0)){
   server.setSoTimeout(3000);AtomicReference<Throwable> serverError=new AtomicReference<>();
   Thread peer=new Thread(()->{try{
    try(Socket identify=server.accept()){
     identify.setSoTimeout(2000);DataInputStream in=new DataInputStream(identify.getInputStream());
     command(in,0x30);identify.getOutputStream().write(model());identify.getOutputStream().flush();
    }
    try(Socket settings=server.accept()){
     settings.setSoTimeout(2000);DataInputStream in=new DataInputStream(settings.getInputStream());OutputStream out=settings.getOutputStream();
     command(in,0x41);
     if(blockStage){
      out.write(new byte[]{(byte)0x9d,0x3a,0,0});out.flush();
      require(in.read()==1,"missing initial ACK");
      out.write(new byte[]{0,0});out.flush();
     }
     Thread.sleep(600);
    }
   }catch(SocketException expected){}catch(Throwable e){serverError.set(e);}});peer.setDaemon(true);peer.start();
   List<String> logs=Collections.synchronizedList(new ArrayList<>());
   boolean timeout=false;long start=System.nanoTime();
   try{Protocol.download(()->new Socket("127.0.0.1",server.getLocalPort()),logs::add,200,200,200,1200,2500,1);}
   catch(SocketTimeoutException expected){timeout=true;}
   long elapsed=(System.nanoTime()-start)/1000000L;
   require(timeout,"expected timeout for "+(blockStage?"settings block":"settings header"));
   require(elapsed<1500,"timeout not bounded: "+elapsed+"ms");
   String joined=String.join("\n",logs);
   require(joined.contains(blockStage?"блок 0 / 29":"заголовок ответа 0x41"),"missing failed stage in logs: "+joined);
   require(joined.contains("НАСТРОЙКИ НЕДОСТУПНЫ"),"missing unavailable summary");
   peer.join(2000);require(!peer.isAlive(),"peer thread stuck");if(serverError.get()!=null)throw new AssertionError(serverError.get());
  }
 }
 static void identifyTimeout()throws Exception{
  try(ServerSocket server=new ServerSocket(0)){
   server.setSoTimeout(3000);Thread peer=new Thread(()->{try(Socket s=server.accept()){
    s.setSoTimeout(2000);command(new DataInputStream(s.getInputStream()),0x30);Thread.sleep(600);
   }catch(SocketException expected){}catch(Exception e){throw new RuntimeException(e);}});peer.setDaemon(true);peer.start();
   List<String> logs=Collections.synchronizedList(new ArrayList<>());boolean timeout=false;
   try{Protocol.download(()->new Socket("127.0.0.1",server.getLocalPort()),logs::add,200,200,200,1200,2500,1);}
   catch(SocketTimeoutException expected){timeout=true;}
   require(timeout,"expected identify timeout");
   String joined=String.join("\n",logs);
   require(joined.contains("ответ идентификации 0x30"),"missing identify stage");
   require(joined.contains("ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ"),"missing unavailable result");
   peer.join(1500);require(!peer.isAlive(),"identify peer stuck");
  }
 }
 public static void main(String[] args)throws Exception{
  byte[] response=model();
  byte[] renamed="KonturAudio C8".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
  System.arraycopy(renamed,0,response,64,renamed.length);
  require(Protocol.identificationModel(response).equals("KonturAudio A8"),"Device label must not override model");
  identifyTimeout();runTimeoutTest(false);runTimeoutTest(true);
  System.out.println("PASS: stage logs and bounded identify/header/block timeouts");
 }
}
