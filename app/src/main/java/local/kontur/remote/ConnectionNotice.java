package local.kontur.remote;

/** UI wording for observed connection results; never decides compatibility. */
final class ConnectionNotice {
 private ConnectionNotice(){}
 static String readComplete(boolean presetsAvailable){
  return presetsAvailable?"Настройки считаны. Можно менять звук.":"Каналы доступны. Список пресетов не считан.";
 }
 static String readFailed(String detail,String fallback,String compatibilityNotice){
  if(compatibilityNotice!=null)return compatibilityNotice;
  if(detail!=null&&detail.contains(" Ответ:"))detail=detail.substring(0,detail.indexOf(" Ответ:"));
  if(detail==null||detail.trim().isEmpty())detail=fallback;
  return "Настройки недоступны: "+(detail==null||detail.trim().isEmpty()?"без дополнительной информации":detail);
 }
}
