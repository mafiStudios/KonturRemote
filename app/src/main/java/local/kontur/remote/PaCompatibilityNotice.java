package local.kontur.remote;

/** Presentation only: does not determine device compatibility or enable editing. */
final class PaCompatibilityNotice {
 private PaCompatibilityNotice(){}
 static String forError(String detected,String error){
  if(!"Неизвестная конфигурация PA".equals(error))return null;
  String model="Обнаружен Kontur Audio PA6".equals(detected)?"PA6":
   "Обнаружен Kontur Audio PA8".equals(detected)?"PA8":"PA";
  return model+" распознан, но конфигурация не подтверждена. Настройки недоступны; запись не разрешена. Проверьте версию ПО в штатном KADSP и передайте её вместе с журналом диагностики.";
 }
}
