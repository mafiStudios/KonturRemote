package local.kontur.remote;
import java.io.*;import java.net.*;import java.util.*;import java.util.zip.CRC32;
public final class Protocol {
 public static byte[] frame(int cmd,byte[] payload){if(cmd!=0x30&&cmd!=0x41&&cmd!=0x24)throw new IllegalArgumentException("Read only");if(payload.length>26)throw new IllegalArgumentException();byte[] b=new byte[32];b[0]=0x7b;b[1]=(byte)cmd;System.arraycopy(payload,0,b,6,payload.length);long c=crc(b,6);for(int i=0;i<4;i++)b[2+i]=(byte)(c>>>(8*i));return b;}
 static long crc(byte[] b,int start){CRC32 c=new CRC32();c.update(b,start,b.length-start);return c.getValue();}
 static long le(byte[] b,int off){long n=0;for(int i=0;i<4;i++)n|=(long)(b[off+i]&255)<<(8*i);return n;}
 static void check(byte[] b)throws IOException{if(le(b,0)!=crc(b,4))throw new IOException("CRC mismatch");}
 static byte[] read(DataInputStream in,int n)throws IOException{byte[] b=new byte[n];in.readFully(b);return b;}
 public static String inspect(Socket s,File folder)throws IOException {s.setSoTimeout(5000);DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();out.write(frame(0x30,new byte[0]));out.flush();byte[] info=read(in,128);String model=new String(info,30,32,java.nio.charset.StandardCharsets.US_ASCII).split("\u0000",2)[0];if(!model.equals("KonturAudio A8"))throw new IOException("Unexpected model: "+model);
 out.write(frame(0x41,new byte[0]));out.flush();long size=le(read(in,4),0);if(size!=15005)throw new IOException("Unexpected settings length: "+size);ByteArrayOutputStream config=new ByteArrayOutputStream();int index=0;while(config.size()<size){out.write(1);out.flush();int n=(int)Math.min(506,size-config.size());byte[] block=read(in,n+6);check(block);if(((block[4]&255)|((block[5]&255)<<8))!=index++)throw new IOException("Block order");config.write(block,6,n);}out.write(1);out.flush();out.write(frame(0x24,new byte[]{0,0x43,3}));out.flush();byte[] poll=read(in,108);check(poll);try(FileOutputStream f=new FileOutputStream(new File(folder,"settings.bin"))){config.writeTo(f);}return model+"\nНастройки: "+size+" байт\nБлоки: "+index+"\nОпрос: CRC OK\nРежим: только чтение"; }
}
