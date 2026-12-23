package local.kontur.remote;

public final class PaCompatibilityNoticeTest {
 public static void main(String[] args){
  for(String model:new String[]{"PA6","PA8"}){
   String message=PaCompatibilityNotice.forError("Обнаружен Kontur Audio "+model,"Неизвестная конфигурация PA");
   if(!message.startsWith(model+" распознан")||!message.contains("конфигурация не подтверждена")||!message.contains("запись не разрешена")||!message.contains("KADSP")||!message.contains("версию ПО"))throw new AssertionError(message);
  }
  if(!PaCompatibilityNotice.forError(null,"Неизвестная конфигурация PA").startsWith("PA распознан"))throw new AssertionError("Generic PA");
  if(PaCompatibilityNotice.forError("Обнаружен Kontur Audio PA8","Тайм-аут")!=null||PaCompatibilityNotice.forError(null,null)!=null)throw new AssertionError("Unrelated error");
 }
}
