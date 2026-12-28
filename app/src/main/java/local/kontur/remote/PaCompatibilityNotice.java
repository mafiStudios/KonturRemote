package local.kontur.remote;

/** Presentation only: does not determine device compatibility or enable editing. */
final class PaCompatibilityNotice {
 private PaCompatibilityNotice(){}
 static String forError(String detected,String firmware,String error){
  return forError(detected,firmware,error,"");
 }
 static String forError(String detected,String firmware,String error,String details){
  if(!"Неизвестная конфигурация PA".equals(error))return null;
  String model="Обнаружен Kontur Audio PA6".equals(detected)?"PA6":
   "Обнаружен Kontur Audio PA8".equals(detected)?"PA8":"PA";
  boolean known=firmware!=null&&firmware.matches("[0-9]{8}_[0-9]{1,5}");
  String version=!details.isEmpty()?" "+details+".":known?" HW / выходной протокол "+firmware+".":" Версия ПО не определена.";
  return model+" распознан, но конфигурация не подтверждена. Настройки недоступны; запись не разрешена."+version+
   (known?" Передайте журнал диагностики; проверьте совместимость со штатным KADSP.":" Проверьте версию ПО в штатном KADSP и передайте её вместе с журналом диагностики.");
 }
}
