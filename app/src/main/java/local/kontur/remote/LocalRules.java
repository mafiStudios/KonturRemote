package local.kontur.remote;

import java.io.IOException;

final class LocalRules {
 final String source,links;
 final int subwoofer;

 private LocalRules(String source,String links,int subwoofer){
  this.source=source;
  this.links=links;
  this.subwoofer=subwoofer;
 }

 static LocalRules parse(String text)throws IOException{
  String[] rows=text.replace("\r\n","\n").split("\n",-1);
  if(rows.length==5&&rows[4].isEmpty())rows=java.util.Arrays.copyOf(rows,4);
  if(rows.length!=4||!rows[0].equals("KonturRemote groups 1")||!rows[1].matches("(a8|c8):[1-9][0-9]{0,18}"))
   throw new IOException("Неизвестный формат файла групп");
  if(rows[2].isEmpty()||!rows[2].matches("[0-9,;]+")||rows[2].startsWith(";"))
   throw new IOException("Повреждены группы каналов");
  ChannelLinks decoded=new ChannelLinks(rows[2]);
  if(!decoded.encode().equals(rows[2]))throw new IOException("Некорректные группы каналов");
  for(ChannelLinks.Link link:decoded.sync)
   if(link.enabled&&(Integer.bitCount(link.channels)<2||link.parameters==0))throw new IOException("Некорректная связь каналов");
  int mask;
  try{mask=Integer.parseInt(rows[3]);}
  catch(NumberFormatException e){throw new IOException("Некорректный выбор сабвуфера",e);}
  if((mask&~0x3ff00)!=0)throw new IOException("Неизвестный выход сабвуфера");
  return new LocalRules(rows[1],rows[2],mask);
 }
}
