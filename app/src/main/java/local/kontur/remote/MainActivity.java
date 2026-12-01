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
 private static final int SAVE=41, ORIGINAL=42, COMPARE=43, OPEN_DRAFT=44, SAVE_DRAFT=45, OPEN_BIN=46, SAVE_LOG=47;
 private EditText ip;
 private Button gainProbe;
 private String logToSave;
 private TextView status,log;
 private Button read,save,original,compareFile,showSettings,showPresets;
 private byte[] settings;
 private byte[] draftToSave;
 private String[] presetNames;
 private volatile boolean closing;
 public void onCreate(Bundle state){
  super.onCreate(state);
  if(state!=null){draftToSave=state.getByteArray("draftToSave");logToSave=state.getString("logToSave");}
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,48,24,24);
  TextView title=new TextView(this);title.setText("KONTUR A8 · Remote 0.133 (эксп.)");title.setTextSize(24);root.addView(title);
  ip=new EditText(this);ip.setSingleLine(true);ip.setText("192.168.1.10");root.addView(ip);
  read=new Button(this);read.setText("Считать настройки A8");root.addView(read);
  gainProbe=new Button(this);gainProbe.setText("Проба Gain · вход 1");gainProbe.setEnabled(false);root.addView(gainProbe);
  gainProbe.setOnClickListener(v->chooseGainProbe());
  showSettings=new Button(this);showSettings.setText("Каналы · АЧХ · редактор");showSettings.setEnabled(false);root.addView(showSettings);
  showPresets=new Button(this);showPresets.setText("Показать список пресетов");showPresets.setEnabled(false);root.addView(showPresets);
  save=new Button(this);save.setText("Экспорт считанного BIN");save.setEnabled(false);root.addView(save);
  original=new Button(this);original.setText("Экспорт исходного снимка ZIP");original.setEnabled(false);root.addView(original);
  compareFile=new Button(this);compareFile.setText("Сравнить BIN-файл с текущим чтением");compareFile.setEnabled(false);root.addView(compareFile);
  Button open=new Button(this);open.setText("Открыть BIN / ASW / KAPA");root.addView(open);
  open.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_BIN));
  Button edit=new Button(this);edit.setText("Редактировать копию BIN офлайн");root.addView(edit);
  edit.setOnClickListener(v->{
   Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
   startActivityForResult(picker,OPEN_DRAFT);
  });
  Button preview=new Button(this);preview.setText("Проверить регулировку (офлайн)");root.addView(preview);
  preview.setOnClickListener(v->previewGain());
  Button copy=new Button(this);copy.setText("Скопировать журнал");root.addView(copy);
  Button saveLog=new Button(this);saveLog.setText("Сохранить журнал TXT");root.addView(saveLog);
  saveLog.setOnClickListener(v->{
   logToSave=log.getText().toString();
   startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"KonturRemote-0.133-log.txt"),SAVE_LOG);
  });
  status=new TextView(this);status.setText("Подключись к Wi-Fi процессора или открой BIN с телефона.");root.addView(status);
  log=new TextView(this);log.setTextIsSelectable(true);root.addView(log);ScrollView scroll=new ScrollView(this);scroll.addView(root);setContentView(scroll);
  read.setOnClickListener(v->start());save.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_settings.bin");startActivityForResult(i,SAVE);});
  original.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_ORIGINAL.zip");startActivityForResult(i,ORIGINAL);});
  compareFile.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/octet-stream","application/x-binary","application/macbinary"});startActivityForResult(i,COMPARE);});
  showSettings.setOnClickListener(v->showSettings());
  showPresets.setOnClickListener(v->showPresets());
  try{Backup.load(getFilesDir());original.setEnabled(true);status.setText("Исходный снимок сохранён. Восстановление пока не проверено.");}catch(IOException ignored){}
  copy.setOnClickListener(v->{ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("Kontur log",log.getText()));Toast.makeText(this,"Скопировано",Toast.LENGTH_SHORT).show();});
 }
 private void editDraft(byte[] source,byte[] draft)throws IOException{
  Snapshot.Channel[] channels=Snapshot.channels(draft);
  String[] labels=new String[channels.length];
  for(int i=0;i<channels.length;i++)labels[i]=(i+1)+" · "+channels[i].group+" / "+channels[i].name;
  new android.app.AlertDialog.Builder(this).setTitle("Офлайн-черновик · выбери канал")
   .setItems(labels,(d,channel)->chooseDraftField(source,draft,channel,channels[channel]))
   .setNegativeButton("Отмена",null).show();
 }
 private void chooseDraftField(byte[] source,byte[] draft,int channel,Snapshot.Channel selected){
  java.util.List<String> labels=new java.util.ArrayList<>();
  java.util.List<Snapshot.DraftField> fields=new java.util.ArrayList<>();
  if(selected.eqLayoutRecognized){
   labels.add("PEQ · частота, Гц");fields.add(Snapshot.DraftField.EQ_FREQUENCY);
   labels.add("PEQ · добротность Q");fields.add(Snapshot.DraftField.EQ_Q);
   labels.add("PEQ · усиление, дБ");fields.add(Snapshot.DraftField.EQ_GAIN);
  }
  if(selected.hasFilterFrequencyCandidates){
   labels.add("Фильтр A · частота, Гц");fields.add(Snapshot.DraftField.FILTER_A);
   labels.add("Фильтр B · частота, Гц");fields.add(Snapshot.DraftField.FILTER_B);
  }
  labels.add("Mute raw · 0 или 1");fields.add(Snapshot.DraftField.MUTE_RAW);
  new android.app.AlertDialog.Builder(this).setTitle("Выбери поле")
   .setItems(labels.toArray(new String[0]),(d,index)->{
    Snapshot.DraftField field=fields.get(index);
    if(field==Snapshot.DraftField.EQ_FREQUENCY||field==Snapshot.DraftField.EQ_Q||field==Snapshot.DraftField.EQ_GAIN){
     String[] bands=new String[selected.eqBands.length];
     for(int i=0;i<bands.length;i++){
      Snapshot.EqBand band=selected.eqBands[i];
      bands[i]="B"+band.number+" · "+draftBandValue(band,field);
     }
     new android.app.AlertDialog.Builder(this).setTitle(labels.get(index)).setItems(bands,(dialog,band)->
      enterDraftValue(source,draft,channel,band+1,field,labels.get(index),draftBandValue(selected.eqBands[band],field)))
      .setNegativeButton("Отмена",null).show();
    }else{
     double current=field==Snapshot.DraftField.FILTER_A?selected.filterFrequencyAHz:
      field==Snapshot.DraftField.FILTER_B?selected.filterFrequencyBHz:selected.muteRaw;
     enterDraftValue(source,draft,channel,0,field,labels.get(index),current);
    }
   }).setNegativeButton("Отмена",null).show();
 }
 private static double draftBandValue(Snapshot.EqBand band,Snapshot.DraftField field){
  if(field==Snapshot.DraftField.EQ_FREQUENCY)return band.frequencyHz;
  return field==Snapshot.DraftField.EQ_Q?band.q:band.gainDb;
 }
 private void enterDraftValue(byte[] source,byte[] draft,int channel,int band,Snapshot.DraftField field,String label,double current){
  EditText input=new EditText(this);
  input.setSingleLine(true);input.setText(Double.toString(current));input.setSelectAllOnFocus(true);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(label).setView(input)
   .setNegativeButton("Отмена",null).setPositiveButton("Проверить",null).create();
  dialog.show();
  dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   try{
    double value=Double.parseDouble(input.getText().toString().trim().replace(',','.'));
    byte[] updated=Snapshot.editDraft(draft,channel,band,field,value);
    String diff=Snapshot.compare(source,updated);
    dialog.dismiss();
    new android.app.AlertDialog.Builder(this).setTitle("Проверка черновика")
     .setMessage("Копия для побайтового сравнения. Коэффициенты DSP не пересчитаны.\n\n"+diff)
     .setNegativeButton("Закрыть",null)
     .setNeutralButton("Ещё правка",(d,w)->{
      try{editDraft(source,updated);}catch(IOException e){line(e.toString());}
     }).setPositiveButton("Экспорт черновика",(d,w)->{
      draftToSave=updated;
      Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
       .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"KonturA8.bin-draft");
      startActivityForResult(picker,SAVE_DRAFT);
     }).show();
   }catch(IOException|IllegalArgumentException e){input.setError(e.getMessage());}
  });
 }

 private byte[] readSnapshot(Uri uri)throws IOException{
  try(InputStream in=getContentResolver().openInputStream(uri)){
   if(in==null)throw new IOException("Не удалось открыть BIN-файл");
   byte[] snapshot=new byte[Protocol.SIZE];
   DataInputStream reader=new DataInputStream(in);
   reader.readFully(snapshot);
   if(reader.read()!=-1)throw new IOException("Файл больше "+Protocol.SIZE+" байт");
   return snapshot;
  }
 }

 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  state.putByteArray("draftToSave",draftToSave);
  state.putString("logToSave",logToSave);
 }
 private void previewGain(){
  LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(24,16,24,16);
  Spinner ch=new Spinner(this);ch.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Вход 1","Выход 1","Выход 2"}));form.addView(ch);
  EditText gain=new EditText(this);gain.setInputType(8194|4096);gain.setHint("дБ (-30…+3)");gain.setText("0");form.addView(gain);
  new android.app.AlertDialog.Builder(this).setTitle("Только расчёт — не отправляется").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Рассчитать",(d,w)->{
   try{WritePreview.Parameter[] p={WritePreview.Parameter.IN1_GAIN,WritePreview.Parameter.OUT1_GAIN,WritePreview.Parameter.OUT2_GAIN};
    byte[] packet=WritePreview.gain(p[ch.getSelectedItemPosition()],10,Double.parseDouble(gain.getText().toString().replace(',','.')));
    line("ОФЛАЙН (не отправлено): "+Protocol.hex(packet));
   }catch(Exception e){line("Ошибка расчёта: "+e.getMessage());}
  }).show();
 }
 private void line(String s){
  String stamp=new SimpleDateFormat("HH:mm:ss.SSS",Locale.getDefault()).format(new Date());
  String message=stamp+"  "+s;
  runOnUiThread(()->{if(!closing)log.append(message+"\n");});
 }
 private void showSettings(){
  if(settings!=null)showSnapshot(settings,"Считанные каналы");
 }
 private void showSnapshot(byte[] snapshot,String title){
  try{
   Snapshot.Channel[] channels=Snapshot.channels(snapshot);
   android.app.Dialog screen=new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar);
   LinearLayout layout=new LinearLayout(this);
   layout.setOrientation(LinearLayout.VERTICAL);
   layout.setBackgroundColor(android.graphics.Color.rgb(20,29,42));
   LinearLayout toolbar=new LinearLayout(this);
   toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
   int pad=Math.round(16*getResources().getDisplayMetrics().density);
   toolbar.setPadding(pad,pad/2,pad,pad/2);
   TextView heading=new TextView(this);
   heading.setText(title);heading.setTextSize(20);
   toolbar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
   Button close=new Button(this);
   close.setText("Назад");
   close.setOnClickListener(v->screen.dismiss());
   toolbar.addView(close);
   layout.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));
   layout.addView(new ChannelPanel(this,snapshot,channels,this::savePeqDraft),new LinearLayout.LayoutParams(-1,0,1));
   screen.setContentView(layout);
   screen.show();
   if(screen.getWindow()!=null)screen.getWindow().setLayout(-1,-1);
  }catch(IOException error){
   Toast.makeText(this,"Не удалось разобрать снимок: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }
 private void savePeqDraft(byte[] snapshot){
  draftToSave=snapshot;
  Intent picker=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
   .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"KonturA8-PEQ-draft.bin");
  startActivityForResult(picker,SAVE_DRAFT);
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
 private Protocol.Connect connection(InetAddress target)throws IOException{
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
 private void chooseGainProbe(){
  if(settings==null||!gainProbe.isEnabled())return;
  new android.app.AlertDialog.Builder(this).setTitle("Проба Gain · вход 1")
   .setMessage("Приложение считает исходное значение, запишет выбранный Gain и прочитает его снова. Выбранное значение останется до следующей пробы.")
   .setNegativeButton("Отмена",null)
   .setNeutralButton("+2,75 дБ",(d,w)->runGainProbe(Protocol.IN1_GAIN_275))
   .setPositiveButton("+3,00 дБ",(d,w)->runGainProbe(Protocol.IN1_GAIN_300)).show();
 }
 private void runGainProbe(long gain){
  final InetAddress target;
  try{target=Ipv4Address.parse(ip.getText().toString().trim());}
  catch(IOException error){status.setText(error.getMessage());return;}
  read.setEnabled(false);gainProbe.setEnabled(false);save.setEnabled(false);
  compareFile.setEnabled(false);showSettings.setEnabled(false);
  settings=null;status.setText("Проверка Gain IN1…");
  new Thread(()->{
   line("========== ПРОБА GAIN IN1 · "+Protocol.gainLabel(gain)+" ==========");
   try{
    byte[] result=Protocol.setVerifiedIn1Gain(connection(target),gain,this::line);
    runOnUiThread(()->{
     if(closing)return;
     settings=result;status.setText("Gain проверен чтением · "+Protocol.gainLabel(gain));
     read.setEnabled(true);gainProbe.setEnabled(true);save.setEnabled(true);
     compareFile.setEnabled(true);showSettings.setEnabled(true);
    });
   }catch(IOException error){
    line("ИТОГ ПРОБЫ: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     status.setText("Проба не подтверждена · снова считай настройки");
     read.setEnabled(true);
    });
   }
  }).start();
 }
 private void start(){
  String host=ip.getText().toString().trim();
  final InetAddress target;
  try{target=Ipv4Address.parse(host);}catch(IOException invalid){status.setText(invalid.getMessage());return;}
  read.setEnabled(false);gainProbe.setEnabled(false);save.setEnabled(false);compareFile.setEnabled(false);showSettings.setEnabled(false);showPresets.setEnabled(false);settings=null;presetNames=null;log.setText("");status.setText("Подключение…");
  new Thread(()->{
   boolean presetsAvailable=false;
   String[] names=null;
   try{
    line("========== НОВОЕ ЧТЕНИЕ KONTUR A8 ==========");
    line("Цель: "+host+":7001; тайм-аут TCP "+Protocol.TCP_CONNECT_TIMEOUT_MS+" мс");
    Protocol.Connect connect=connection(target);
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
    runOnUiThread(()->{if(closing)return;settings=result;presetNames=presetResultNames;status.setText(presetResult?"Настройки считаны · список пресетов доступен":"Настройки считаны · список пресетов недоступен");save.setEnabled(true);original.setEnabled(true);compareFile.setEnabled(true);showSettings.setEnabled(true);showPresets.setEnabled(presetResult);read.setEnabled(true);gainProbe.setEnabled(true);});
    line("========== ИТОГ: ЧТЕНИЕ НАСТРОЕК УСПЕШНО ==========");
   }catch(Exception e){
    String message=e.getClass().getSimpleName()+": "+(e.getMessage()==null?"без дополнительной информации":e.getMessage());
    line("========== ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ ==========");
    line(message);
    runOnUiThread(()->{if(!closing){status.setText("Настройки недоступны: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));read.setEnabled(true);}});
   }
  }).start();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==OPEN_BIN&&result==RESULT_OK&&data!=null&&data.getData()!=null){
   try(InputStream input=getContentResolver().openInputStream(data.getData())){
    if(input==null)throw new IOException("Не удалось открыть файл");
    byte[][] records=PresetArchive.read(input);
    if(records.length==1)showSnapshot(records[0],"Настройки из файла");
    else{
     String[] presets=new String[records.length];
     for(int i=0;i<records.length;i++)presets[i]=(i+1)+" · "+Snapshot.name(records[i],2,32);
     new android.app.AlertDialog.Builder(this).setTitle("Пресеты из KAPA")
      .setItems(presets,(dialog,slot)->showSnapshot(records[slot],"Настройки из файла")).show();
    }
   }catch(IOException error){Toast.makeText(this,"Не удалось открыть файл: "+error.getMessage(),Toast.LENGTH_LONG).show();}
  }
  if(request==SAVE_LOG){
   String journal=logToSave;logToSave=null;
   if(result==RESULT_OK&&data!=null&&data.getData()!=null&&journal!=null){
    try(OutputStream out=getContentResolver().openOutputStream(data.getData())){
     if(out==null)throw new IOException("Не удалось открыть файл");
     out.write(journal.getBytes(java.nio.charset.StandardCharsets.UTF_8));
     Toast.makeText(this,"Журнал сохранён",Toast.LENGTH_SHORT).show();
    }catch(IOException error){line("Ошибка экспорта журнала: "+error.getMessage());}
   }
  }
  if(request==OPEN_DRAFT&&result==RESULT_OK&&data!=null&&data.getData()!=null){
   try{byte[] source=readSnapshot(data.getData());editDraft(source,source);}
   catch(IOException e){Toast.makeText(this,"Не удалось открыть снимок: "+e.getMessage(),Toast.LENGTH_LONG).show();}
  }
  if(request==SAVE_DRAFT){
   byte[] draft=draftToSave;draftToSave=null;
   if(result==RESULT_OK&&data!=null&&data.getData()!=null&&draft!=null){
    try(OutputStream out=getContentResolver().openOutputStream(data.getData())){
     if(out==null)throw new IOException("Не удалось открыть файл для записи");
     out.write(draft);
    }catch(IOException e){
     Toast.makeText(this,"Не удалось сохранить черновик: "+e.getMessage(),Toast.LENGTH_LONG).show();
     return;
    }
    Toast.makeText(this,"Офлайн-черновик сохранён",Toast.LENGTH_SHORT).show();
   }
  }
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
