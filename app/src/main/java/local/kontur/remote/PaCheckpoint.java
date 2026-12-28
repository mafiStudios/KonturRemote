package local.kontur.remote;

import java.io.*;
import java.util.Arrays;

/** Last local state before an explicit preset application or EQ reset, separate from manual slots. */
final class PaCheckpoint {
 private final File file;
 private final PaEditor editor;
 PaCheckpoint(File dir,PaProtocol.State state){
  editor=new PaEditor(state);
  file=new File(dir,"before-pa-"+state.outputs+"-"+state.serial+"-"+Protocol.le(state.identity,16)
    +"-"+Protocol.le(state.identity,20)+"-"+Protocol.le(state.identity,24)+"-"+(state.settings[0]&255)+".bin");
 }
 void save()throws IOException{
  byte[] data=editor.packCurrent();
  File temp=File.createTempFile("pa-checkpoint-", ".tmp",file.getParentFile());
  try{
   try(FileOutputStream out=new FileOutputStream(temp)){
    out.write(data);
    out.getFD().sync();
   }
   if(!Arrays.equals(read(temp).settings,editor.state.settings))throw new IOException("Копия не совпала");
   if(!temp.renameTo(file)){
    // Some file systems do not replace an existing destination on rename.
    // Keep the previous copy readable even if interrupted between the two moves.
    File old=previous();
    if(!file.isFile()||(old.exists()&&!old.delete())||!file.renameTo(old))
     throw new IOException("Не удалось заменить копию PA");
    if(!temp.renameTo(file))throw new IOException("Не удалось завершить сохранение копии PA");
   }
  }finally{
   if(temp.exists()&&!temp.delete())System.err.println("Не удалось удалить временный файл копии PA");
  }
 }
 private File previous(){return new File(file.getPath()+".previous");}
 PaProtocol.State load()throws IOException{return read(file.exists()?file:previous());}
 private PaProtocol.State read(File source)throws IOException{
  byte[] bytes=new byte[132+editor.state.settings.length];
  try(DataInputStream in=new DataInputStream(new FileInputStream(source))){
   in.readFully(bytes);
   if(in.read()!=-1)throw new IOException("Неверная длина копии");
  }
  PaProtocol.State result=editor.unpack(bytes);
  if(bytes[132]!=editor.state.settings[0])throw new IOException("Копия другого слота");
  return result;
 }
}
