package local.kontur.remote;

import java.util.Locale;

/** Sanitized outcomes from user journals. No captured packets or simulated device I/O. */
public final class DiagnosticPresentationTest {
 public static void main(String[] args){
  // Earlier A8 and KonturRemote logs: completed read, valid preset list.
  for(String successful:new String[]{"KonturRemote-0.131-log.txt","KonturRemote-log.txt"}){
   if(!ConnectionNotice.readComplete(true).equals("Настройки считаны. Можно менять звук."))throw new AssertionError(successful);
   if(!ConnectionNotice.readComplete(false).contains("не считан"))throw new AssertionError("Partial read wording");
  }
  // December 18: 1.5.3, device replied but compatibility not confirmed.
  String rejected=ConnectionNotice.readFailed("Устройство ответило, но совместимость не подтверждена. Ответ: [данные]","IOException",null);
  if(!rejected.startsWith("Настройки недоступны:")||!rejected.contains("совместимость не подтверждена")||rejected.contains("Ответ:")||rejected.contains("[данные]"))throw new AssertionError(rejected);
  // December 23: PA6 40020101_11, compatibility rejected before read.
  String pa=PaCompatibilityNotice.forError("Обнаружен Kontur Audio PA6","40020101_11","Неизвестная конфигурация PA");
  String shown=ConnectionNotice.readFailed("Неизвестная конфигурация PA","IOException",pa);
  if(!shown.contains("40020101_11")||!shown.contains("запись не разрешена"))throw new AssertionError(shown);
  // PA8: repeated missing meter readings are not zero, late confirmation must not change restored local UI state.
  for(int n=0;n<19;n++)if(!MeterPresentation.label(MeterPresentation.key(Double.NaN,false),false,Locale.US).equals("Нет данных"))throw new AssertionError("Meter failure");
  VolumeSession session=new VolumeSession();session.restore(new int[]{0,0});session.request(0,-4);VolumeSession.Ticket interrupted=session.begin(0,session.consume(0));session.cancel();
  if(session.confirm(interrupted)||session.offset(0)!=0)throw new AssertionError("Interrupted display state");
  if(!ConnectionNotice.readFailed(null,"IOException",null).contains("IOException"))throw new AssertionError("Missing detail");
  String stage="Тайм-аут этапа «PA» сначала получено 3 из 5 байт";
  if(!stage.equals(ConnectionNotice.describe(new java.net.SocketTimeoutException(stage))))throw new AssertionError();
  Exception[] failures={new SecurityException(),new java.net.NoRouteToHostException(),
    new java.net.ConnectException(),new java.net.SocketTimeoutException(),new java.io.EOFException()};
  String[] hints={"разрешения","маршрута","IP-адрес","время ожидания","окончания чтения"};
  for(int i=0;i<failures.length;i++)
   if(!ConnectionNotice.describe(failures[i]).contains(hints[i]))throw new AssertionError(failures[i]);
  if(!"Карта PA".equals(ConnectionNotice.describe(new java.io.IOException("Карта PA"))))throw new AssertionError();
  Exception denied=new java.io.IOException("socket",new SecurityException());
  String restricted=ConnectionNotice.readFailed(ConnectionNotice.describe(denied),"IOException",null,false,true);
  if(!restricted.contains("разрешения")||!restricted.contains("VPN"))throw new AssertionError(restricted);
  String noRoute=ConnectionNotice.readFailed(ConnectionNotice.describe(new java.net.NoRouteToHostException()),"IOException",null,false,true);
  if(!noRoute.contains("маршрута")||!noRoute.contains("VPN"))throw new AssertionError(noRoute);
  for(String code:new String[]{"EPERM","EACCES"}){
   Exception wrapped=new java.io.IOException(new java.io.IOException(new java.net.ConnectException("failed: "+code)));
   String hint=ConnectionNotice.readFailed(ConnectionNotice.describe(wrapped),"IOException",null,true,true);
   if(!hint.contains("Android запретил")||hint.contains("мобильные данные")||!hint.contains("VPN"))throw new AssertionError(hint);
  }
  String silent=ConnectionNotice.describe(new java.net.SocketTimeoutException());
  for(int flags=0;flags<4;flags++){
   String hint=ConnectionNotice.readFailed(silent,"IOException",null,(flags&1)!=0,(flags&2)!=0);
   if(!hint.contains("доступ к локальной сети")||!hint.contains(silent)||hint.contains("запретил")
      ||hint.contains("VPN")!=((flags&2)!=0)||hint.contains("мобильные данные")!=((flags&1)!=0))throw new AssertionError(hint);
  }
  String detail="Тайм-аут соединения";
  String both=ConnectionNotice.readFailed(detail,"IOException",null,true,true);
  if(!both.contains(detail)||!both.contains("мобильные данные")||!both.contains("VPN"))throw new AssertionError(both);
  String cellular=ConnectionNotice.readFailed(detail,"IOException",null,true,false);
  if(!cellular.contains("мобильные данные")||cellular.contains("VPN"))throw new AssertionError(cellular);
  String vpn=ConnectionNotice.readFailed(detail,"IOException",null,false,true);
  if(!vpn.contains("VPN")||vpn.contains("мобильные данные"))throw new AssertionError(vpn);
  if(!ConnectionNotice.readFailed(detail,"IOException",null,false,false).startsWith("Настройки недоступны: "+detail))throw new AssertionError("Unobserved network state");
  if(!ConnectionNotice.readFailed("Неизвестная конфигурация PA","IOException",pa,true,true).equals(shown))throw new AssertionError("Compatibility must take precedence");
  if(ConnectionNotice.readFailed("Совместимость не подтверждена","IOException",null,true,true).contains("мобильные данные"))throw new AssertionError("No misleading connection hint");
 }
}
