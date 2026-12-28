package local.kontur.remote;

/** UI wording for observed connection results; never decides compatibility. */
final class ConnectionNotice {
 private ConnectionNotice(){}
 static String readComplete(boolean presetsAvailable){
  return presetsAvailable?"Настройки считаны. Можно менять звук.":"Каналы доступны. Список пресетов не считан.";
 }
 static String describe(Exception error){
  String detail=error.getMessage();
  // Preserve the protocol stage and byte counts in localized errors.
  if(detail!=null&&(detail.startsWith("Тайм-аут этапа")||detail.startsWith("Общий тайм-аут")))return detail;
  Throwable cause=error;
  for(int i=0;i<8&&cause!=null;i++,cause=cause.getCause()){
   if(cause instanceof SecurityException||cause instanceof java.net.SocketException&&
      (String.valueOf(cause.getMessage()).contains("EACCES")||String.valueOf(cause.getMessage()).contains("EPERM")))
   return "Android запретил доступ к сети. Проверь разрешения приложения и доступ к локальной сети.";
  }
  if(error instanceof java.net.NoRouteToHostException)
   return "Нет маршрута к процессору. Проверь Wi-Fi Контура и IP-адрес.";
  if(error instanceof java.net.ConnectException)
   return "Соединение с DSP не установлено. Проверь IP-адрес, питание и Wi-Fi Контура.";
  if(error instanceof java.net.SocketTimeoutException)
   return "Истекло время ожидания ответа от DSP.";
  if(error instanceof java.io.EOFException)
   return "Соединение закрылось до окончания чтения ответа DSP.";
  return error.getMessage();
 }
 static String readFailed(String detail,String fallback,String compatibilityNotice){
  return readFailed(detail,fallback,compatibilityNotice,false,false);
 }
 static String readFailed(String detail,String fallback,String compatibilityNotice,boolean mobile,boolean vpn){
  if(compatibilityNotice!=null)return compatibilityNotice;
  if(detail!=null&&detail.contains(" Ответ:"))detail=detail.substring(0,detail.indexOf(" Ответ:"));
  if(detail==null||detail.trim().isEmpty())detail=fallback;
  String result="Настройки недоступны: "+(detail==null||detail.trim().isEmpty()?"без дополнительной информации":detail);
  String reason=detail==null?"":detail.toLowerCase(java.util.Locale.ROOT);
  if(reason.contains("конфигурац")||reason.contains("совместим")||reason.contains("размер"))return result;
  if(reason.contains("android запретил"))return result+(vpn?" Проверьте правила VPN для локальной сети.":"");
  if(reason.startsWith("истекло время ожидания ответа от dsp")||reason.startsWith("тайм-аут соединения")){
   result+="\n\nПроверьте питание DSP, IP-адрес и доступ к локальной сети в настройках Android.";
   if(vpn)result+=" Проверьте, разрешает ли VPN доступ к Wi-Fi процессора.";
   if(mobile)result+=" Для проверки можно временно отключить мобильные данные.";
   return result;
  }
  if(mobile&&vpn)return result+"\n\nПроверьте Wi-Fi процессора. Обнаружены мобильная сеть и VPN: попробуйте временно отключить мобильные данные и разрешить локальную сеть в VPN (или временно отключить VPN, если это допустимо).";
  if(mobile)return result+"\n\nПроверьте Wi-Fi процессора. Обнаружена мобильная сеть: попробуйте временно отключить мобильные данные и подключиться снова.";
  if(vpn)return result+"\n\nПроверьте Wi-Fi процессора и доступ к локальной сети в VPN. Если это допустимо, попробуйте временно отключить VPN и подключиться снова.";
  return result;
 }
}
