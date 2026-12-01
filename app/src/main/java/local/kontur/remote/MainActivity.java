package local.kontur.remote;
import android.app.Activity;
import android.os.Bundle;
import android.content.*;
import android.net.*;
import android.widget.*;
import java.net.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
 private static final int SAVE=41, ORIGINAL=42, COMPARE=43;
 private EditText ip;
 private TextView status,log;
 private Button read,save,original,compareFile,showSettings,showPresets,gainControl;
 private byte[] settings;
 private String[] presetNames;
 private volatile boolean closing;
 public void onCreate(Bundle state){
  super.onCreate(state);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,48,24,24);
  TextView title=new TextView(this);title.setText("KONTUR A8 · Remote "+BuildConfig.VERSION_NAME+" (эксп.)");title.setTextSize(24);root.addView(title);
  ip=new EditText(this);ip.setSingleLine(true);ip.setText("192.168.1.10");root.addView(ip);
  read=new Button(this);read.setText("Подключиться и считать настройки");root.addView(read);
  showSettings=new Button(this);showSettings.setText("Показать считанные каналы");showSettings.setEnabled(false);root.addView(showSettings);
  showPresets=new Button(this);showPresets.setText("Показать список пресетов");showPresets.setEnabled(false);root.addView(showPresets);
  save=new Button(this);save.setText("Экспорт считанного BIN");save.setEnabled(false);root.addView(save);
  original=new Button(this);original.setText("Экспорт исходного снимка ZIP");original.setEnabled(false);root.addView(original);
  compareFile=new Button(this);compareFile.setText("Сравнить BIN-файл с текущим чтением");compareFile.setEnabled(false);root.addView(compareFile);
  gainControl=new Button(this);gainControl.setText("Изменить Gain IN1");root.addView(gainControl);
  gainControl.setOnClickListener(v->chooseIn1Gain());
  Button preview=new Button(this);preview.setText("Проверить регулировку (офлайн)");root.addView(preview);
  preview.setOnClickListener(v->previewGain());
  Button copy=new Button(this);copy.setText("Скопировать журнал");root.addView(copy);
  status=new TextView(this);status.setText("Подключись к Wi-Fi процессора.");root.addView(status);
  ScrollView scroll=new ScrollView(this);log=new TextView(this);log.setTextIsSelectable(true);scroll.addView(log);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
  read.setOnClickListener(v->start());save.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_settings.bin");startActivityForResult(i,SAVE);});
  original.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_ORIGINAL.zip");startActivityForResult(i,ORIGINAL);});
  compareFile.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/octet-stream","application/x-binary","application/macbinary"});startActivityForResult(i,COMPARE);});
  showSettings.setOnClickListener(v->showSettings());
  showPresets.setOnClickListener(v->showPresets());
  try{Backup.load(getFilesDir());original.setEnabled(true);status.setText("Исходный снимок сохранён. Восстановление пока не проверено.");}catch(IOException ignored){}
  copy.setOnClickListener(v->{ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("Kontur log",log.getText()));Toast.makeText(this,"Скопировано",Toast.LENGTH_SHORT).show();});
 }
 private void previewGain(){
  LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(24,16,24,16);
  Spinner ch=new Spinner(this);ch.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Вход 1","Выход 1","Выход 2"}));form.addView(ch);
  EditText gain=new EditText(this);gain.setInputType(8194|4096);gain.setHint("дБ (-30…+3)");gain.setText("0");form.addView(gain);
  new android.app.AlertDialog.Builder(this).setTitle("Только расчёт — не отправляется").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Рассчитать",(d,w)->{
   try{WritePreview.Parameter[] p={WritePreview.Parameter.IN1_GAIN,WritePreview.Parameter.OUT1_GAIN,WritePreview.Parameter.OUT2_GAIN};
    byte[] packet=WritePreview.gain(p[ch.getSelectedItemPosition()],10,Double.parseDouble(gain.getText().toString().replace(',','.')));
    WritePreview.Frame frame=WritePreview.inspect(packet);
    line("ОФЛАЙН · "+frame.parameter+" · seq="+frame.sequence+" · raw="+frame.rawValue+" · CRC OK: "+Protocol.hex(packet));
   }catch(Exception e){line("Ошибка расчёта: "+e.getMessage());}
  }).show();
 }
 private void line(String s){
  String stamp=new SimpleDateFormat("HH:mm:ss.SSS",Locale.getDefault()).format(new Date());
  String message=stamp+"  "+s;
  runOnUiThread(()->{if(!closing)log.append(message+"\n");});
 }
 private void showSettings(){
  if(settings==null)return;
  try{
   String details=Snapshot.describe(settings)
    +"\nПримечание: Mute показан как raw-значение; его семантика пока не подтверждена."
    +"\nDelay показан в raw-значениях; единица измерения пока не подтверждена."
    +"\nПоля PEQ и фильтров пока являются кандидатной расшифровкой и требуют сверки с KADSP."
    +"\nЭто экран чтения — изменения в DSP не отправляются.";
   TextView content=new TextView(this);content.setText(details);content.setTextIsSelectable(true);content.setTextSize(15);content.setPadding(28,20,28,20);
   ScrollView scroll=new ScrollView(this);scroll.addView(content);
   new android.app.AlertDialog.Builder(this).setTitle("Считанные каналы · только чтение").setView(scroll).setPositiveButton("Закрыть",null).show();
  }catch(IOException e){Toast.makeText(this,"Не удалось разобрать снимок: "+e.getMessage(),Toast.LENGTH_LONG).show();}
 }
 private void showPresets(){
  if(presetNames==null)return;
  StringBuilder text=new StringBuilder();
  for(int i=0;i<presetNames.length;i++)text.append("Слот ").append(i+1).append(": ").append(presetNames[i]==null||presetNames[i].isEmpty()?"(пустое имя)":presetNames[i]).append('\n');
  text.append("\nЭто только список. Переключение пресетов пока не включено.");
  new android.app.AlertDialog.Builder(this).setTitle("Пресеты процессора").setMessage(text.toString()).setPositiveButton("Закрыть",null).show();
 }
 private Network selectWifiNetwork(ConnectivityManager cm,InetAddress target)throws IOException{
  Network best=null,onlyWifi=null;int wifiCount=0,bestPrefix=-1;boolean ambiguous=false;
  for(Network n:cm.getAllNetworks()){
   NetworkCapabilities caps=cm.getNetworkCapabilities(n);
   if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
   wifiCount++;onlyWifi=n;
   LinkProperties lp=cm.getLinkProperties(n);
   if(lp==null){line("Wi-Fi "+n+": параметры маршрутизации недоступны");continue;}
   line("Wi-Fi "+n+" · интерфейс "+lp.getInterfaceName()+" · адреса "+lp.getLinkAddresses()+" · маршруты "+lp.getRoutes());
   for(RouteInfo route:lp.getRoutes()){
    int prefix=route.getDestination().getPrefixLength();
    if(prefix<=0||!route.matches(target))continue;
    if(prefix>bestPrefix){best=n;bestPrefix=prefix;ambiguous=false;}
    else if(prefix==bestPrefix&&best!=n)ambiguous=true;
   }
  }
  if(best!=null&&!ambiguous){line("Выбрана Wi-Fi сеть с наиболее точным маршрутом к DSP: "+best+" (/ "+bestPrefix+")");return best;}
  if(ambiguous)throw new IOException("Несколько Wi-Fi сетей имеют одинаковый маршрут к "+target.getHostAddress()+". Отключи лишнюю Wi-Fi сеть.");
  if(wifiCount==1){line("Предупреждение: точный маршрут не найден; используется единственная Wi-Fi сеть.");return onlyWifi;}
  if(wifiCount==0)throw new IOException("Wi-Fi не подключён. Подключись к точке доступа Kontur A8.");
  throw new IOException("Не удалось выбрать Wi-Fi сеть для "+target.getHostAddress()+". Подключись к Kontur A8 и отключи другие Wi-Fi сети.");
 }
 private Protocol.Connect connectTo(InetAddress target)throws IOException{
    ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
    final Network network=selectWifiNetwork(cm,target);
    line("Для соединений с DSP выбрана сеть "+network);
    return ()->{
     line("TCP: подключение к "+target.getHostAddress()+":7001 (тайм-аут "+Protocol.TCP_CONNECT_TIMEOUT_MS+" мс)");
     Socket s=network.getSocketFactory().createSocket();
     try{s.connect(new InetSocketAddress(target,7001),Protocol.TCP_CONNECT_TIMEOUT_MS);line("TCP: соединение с "+target.getHostAddress()+":7001 установлено");return s;}
     catch(IOException e){line("TCP: соединение не установлено: "+e.getClass().getSimpleName()+": "+e.getMessage());try{s.close();}catch(IOException ignored){}throw e;}
    };
 }
 private void chooseIn1Gain(){
  String[] choices={"+2,75 дБ","+3,00 дБ"};
  new android.app.AlertDialog.Builder(this).setTitle("Gain входа IN1")
   .setItems(choices,(dialog,index)->applyIn1Gain(index==0?Protocol.IN1_GAIN_275:Protocol.IN1_GAIN_300,choices[index]))
   .setNegativeButton("Отмена",null).show();
 }
 private void applyIn1Gain(long targetGain,String label){
  final InetAddress target;
  try{target=Ipv4Address.parse(ip.getText().toString().trim());}
  catch(IOException invalid){status.setText(invalid.getMessage());return;}
  read.setEnabled(false);gainControl.setEnabled(false);ip.setEnabled(false);
  save.setEnabled(false);compareFile.setEnabled(false);showSettings.setEnabled(false);showPresets.setEnabled(false);
  settings=null;presetNames=null;status.setText("Проверка Gain IN1…");
  new Thread(()->{
   byte[] verified=null;
   String result;
   try{
    verified=Protocol.setVerifiedIn1Gain(connectTo(target),targetGain,this::line);
    result="Gain IN1 "+label+" · подтверждено чтением";
   }catch(IOException error){
    result=error.getMessage();
   }
   final byte[] snapshot=verified;
   final String message=result;
   runOnUiThread(()->{
    if(closing)return;
    settings=snapshot;status.setText(message);
    save.setEnabled(snapshot!=null);compareFile.setEnabled(snapshot!=null);showSettings.setEnabled(snapshot!=null);
    read.setEnabled(true);gainControl.setEnabled(true);ip.setEnabled(true);
   });
  }).start();
 }
 private void start(){
  String host=ip.getText().toString().trim();
  final InetAddress target;
  try{target=Ipv4Address.parse(host);}catch(IOException invalid){status.setText(invalid.getMessage());return;}
  read.setEnabled(false);gainControl.setEnabled(false);save.setEnabled(false);compareFile.setEnabled(false);showSettings.setEnabled(false);showPresets.setEnabled(false);settings=null;presetNames=null;log.setText("");status.setText("Подключение…");
  new Thread(()->{
   boolean presetsAvailable=false;
   String[] names=null;
   try{
    line("========== НОВОЕ ЧТЕНИЕ KONTUR A8 ==========");
    line("Цель: "+host+":7001; тайм-аут TCP "+Protocol.TCP_CONNECT_TIMEOUT_MS+" мс");
    Protocol.Connect connect=connectTo(target);
    runOnUiThread(()->status.setText("Считывание настроек…"));
    byte[] result=Protocol.download(connect,this::line);
    line("Основные настройки считаны: "+result.length+" байт");
    File folder=getFilesDir();
    if(!new File(folder,"original.bin").exists()&&!new File(folder,"original.sha256").exists()){
     line("Создание исходного снимка: выполняется контрольное второе чтение");
     try{byte[] second=Protocol.download(connect,this::line);Backup.preserve(folder,result,second);line("Исходный снимок сохранён и проверен");}
     catch(IOException backupError){line("ПРЕДУПРЕЖДЕНИЕ: исходный снимок пока не создан: "+backupError.getClass().getSimpleName()+": "+backupError.getMessage());}
    }
    byte[] initial=null;
    try{initial=Backup.load(folder);line("Исходный снимок доступен; SHA-256 "+Protocol.hash(initial));}
    catch(IOException backupError){line("Исходный снимок недоступен для сравнения: "+backupError.getMessage());}
    if(initial!=null){
     int differences=0;for(int i=0;i<result.length;i++)if(result[i]!=initial[i])differences++;
     line("Сравнение с исходным снимком: отличий "+differences+" байт");
    }else line("Сравнение с исходным снимком пропущено");
    line("========== ЧТЕНИЕ СПИСКА ПРЕСЕТОВ ==========");
    try{
     names=Protocol.presets(connect,this::line);presetsAvailable=true;
     line("СПИСОК ПРЕСЕТОВ ДОСТУПЕН: получено "+names.length+" названий");
     for(int i=0;i<names.length;i++)line("Слот "+(i+1)+": "+names[i]);
    }catch(IOException e){
     line("ИТОГ: ОСНОВНЫЕ НАСТРОЙКИ ДОСТУПНЫ, НО СПИСОК ПРЕСЕТОВ НЕДОСТУПЕН: "+e.getClass().getSimpleName()+": "+e.getMessage());
    }
    try{line(Snapshot.describe(result));if(initial!=null)line(Snapshot.compare(initial,result));}
    catch(IOException unknown){line("Декодирование части настроек недоступно: "+unknown.getMessage());}
    final boolean presetResult=presetsAvailable;
    final String[] presetResultNames=names;
    runOnUiThread(()->{if(closing)return;settings=result;presetNames=presetResultNames;status.setText(presetResult?"Настройки считаны · список пресетов доступен":"Настройки считаны · список пресетов недоступен");save.setEnabled(true);original.setEnabled(true);compareFile.setEnabled(true);showSettings.setEnabled(true);showPresets.setEnabled(presetResult);read.setEnabled(true);gainControl.setEnabled(true);});
    line("========== ИТОГ: ЧТЕНИЕ НАСТРОЕК УСПЕШНО ==========");
   }catch(Exception e){
    String message=e.getClass().getSimpleName()+": "+(e.getMessage()==null?"без дополнительной информации":e.getMessage());
    line("========== ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ ==========");
    line(message);
    runOnUiThread(()->{if(!closing){status.setText("Настройки недоступны: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));read.setEnabled(true);gainControl.setEnabled(true);}});
   }
  }).start();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==ORIGINAL&&result==RESULT_OK&&data!=null){try{byte[] initial=Backup.load(getFilesDir());try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException("Нет файла");Backup.export(out,initial);}Toast.makeText(this,"Исходный ZIP сохранён",Toast.LENGTH_LONG).show();}catch(Exception e){line(e.toString());}}
  if(request==COMPARE&&result==RESULT_OK&&data!=null){
   if(settings==null){Toast.makeText(this,"Сначала считай настройки процессора",Toast.LENGTH_LONG).show();return;}
   try(InputStream in=getContentResolver().openInputStream(data.getData());ByteArrayOutputStream out=new ByteArrayOutputStream()){
    if(in==null)throw new IOException("Не удалось открыть BIN-файл");
    byte[] buffer=new byte[4096];int n;
    while((n=in.read(buffer))!=-1){if(out.size()+n>Protocol.SIZE)throw new IOException("Файл больше "+Protocol.SIZE+" байт");out.write(buffer,0,n);}
    byte[] reference=out.toByteArray();
    if(reference.length!=Protocol.SIZE)throw new IOException("Неверный размер BIN: "+reference.length+" байт, ожидалось "+Protocol.SIZE);
    line("========== СРАВНЕНИЕ ВНЕШНЕГО BIN С ТЕКУЩИМ ==========");
    line("Файл: "+data.getData());
    line(Snapshot.compare(reference,settings));
    line("========== СРАВНЕНИЕ ЗАВЕРШЕНО ==========");
    Toast.makeText(this,"Сравнение добавлено в журнал",Toast.LENGTH_LONG).show();
   }catch(Exception e){line("Ошибка сравнения BIN: "+e.getClass().getSimpleName()+": "+e.getMessage());Toast.makeText(this,"Не удалось сравнить BIN: "+e.getMessage(),Toast.LENGTH_LONG).show();}
  }
  if(request==SAVE&&result==RESULT_OK&&data!=null&&settings!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException("Нет файла");out.write(settings);Toast.makeText(this,"BIN сохранён",Toast.LENGTH_SHORT).show();}catch(Exception e){line(e.toString());}}
 }
 @Override protected void onDestroy(){closing=true;super.onDestroy();}
}
