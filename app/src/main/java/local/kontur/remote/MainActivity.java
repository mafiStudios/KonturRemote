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
 private static final int SAVE=41, ORIGINAL=42, COMPARE=43, OPEN_BIN=46, SAVE_LOG=47, SAVE_KAPA=48, OPEN_PRESET=49, SAVE_PRESET_BACKUP=50, OPEN_KAPA_BATCH=51;
 private EditText ip;
 private Button gainProbe;
 private InetAddress settingsTarget;
 private String logToSave;
 private byte[] kapaToSave;
 private int restoreSlot=-1;
 private String backupToSave;
 private TextView status,log;
 private Button read,save,original,compareFile,showSettings,showPresets;
 private byte[] settings;
 private String[] presetNames;
 private volatile boolean closing;
 public void onCreate(Bundle state){
  super.onCreate(state);
  if(state!=null){logToSave=state.getString("logToSave");kapaToSave=state.getByteArray("kapaToSave");restoreSlot=state.getInt("restoreSlot",-1);backupToSave=state.getString("backupToSave");}
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(26),dp(20),dp(24));root.setBackgroundColor(0xff101823);
  TextView title=new TextView(this);title.setText("Kontur A8");title.setTextSize(34);title.setTextColor(0xffedf5ff);root.addView(title);
  LinearLayout connection=homeSection(root,"Подключение");
  status=new TextView(this);status.setText("Подключись к Wi-Fi процессора или открой файл настроек.");status.setTextColor(0xffafc4da);connection.addView(status);
  ip=new EditText(this);ip.setSingleLine(true);ip.setText("192.168.1.10");ip.setContentDescription("IP-адрес процессора");connection.addView(ip);
  read=new Button(this);read.setText("Считать настройки A8");connection.addView(read);read.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff76e4d7));read.setTextColor(0xff132c30);
  LinearLayout controls=homeSection(root,"Настройки A8");
  gainProbe=new Button(this);gainProbe.setText("Проба Gain · вход 1");gainProbe.setEnabled(false);controls.addView(gainProbe);
  gainProbe.setOnClickListener(v->chooseGainProbe());
  showSettings=new Button(this);showSettings.setText("Каналы и эквалайзер");showSettings.setEnabled(false);controls.addView(showSettings);
  showPresets=new Button(this);showPresets.setText("Пресеты");showPresets.setEnabled(false);controls.addView(showPresets);
  LinearLayout files=homeSection(root,"Файлы настроек");
  save=new Button(this);save.setText("Экспорт считанного BIN");save.setEnabled(false);files.addView(save);
  original=new Button(this);original.setText("Экспорт исходного снимка ZIP");original.setEnabled(false);files.addView(original);
  compareFile=new Button(this);compareFile.setText("Сравнить BIN-файл с текущим чтением");compareFile.setEnabled(false);files.addView(compareFile);
  Button backups=new Button(this);backups.setText("Резервные копии слотов");files.addView(backups);
  backups.setOnClickListener(v->showPresetBackups());
  Button open=new Button(this);open.setText("Открыть BIN / ASW / KAPA");files.addView(open);
  open.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_BIN));
  LinearLayout diagnostics=homeSection(root,"Диагностика");
  Button toggleJournal=new Button(this);
  toggleJournal.setText("Показать журнал");
  diagnostics.addView(toggleJournal);
  LinearLayout journal=new LinearLayout(this);
  journal.setOrientation(LinearLayout.VERTICAL);
  journal.setVisibility(android.view.View.GONE);
  diagnostics.addView(journal);
  toggleJournal.setOnClickListener(v->{
   boolean visible=journal.getVisibility()==android.view.View.VISIBLE;
   journal.setVisibility(visible?android.view.View.GONE:android.view.View.VISIBLE);
   toggleJournal.setText(visible?"Показать журнал":"Свернуть журнал");
  });
  Button copy=new Button(this);copy.setText("Скопировать журнал");journal.addView(copy);
  Button saveLog=new Button(this);saveLog.setText("Сохранить журнал TXT");journal.addView(saveLog);
  saveLog.setOnClickListener(v->{
   logToSave=log.getText().toString();
   startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"KonturRemote-log.txt"),SAVE_LOG);
  });
  log=new TextView(this);
  log.setTypeface(android.graphics.Typeface.MONOSPACE);
  log.setTextColor(0xffafc4da);
  log.setTextIsSelectable(true);
  journal.addView(log);
  for(LinearLayout section:new LinearLayout[]{connection,controls,files,diagnostics,journal}){
   for(int i=0;i<section.getChildCount();i++){
    if(section.getChildAt(i) instanceof Button){
     Button key=(Button)section.getChildAt(i);
     key.setAllCaps(false);
     key.setMinHeight(dp(48));
     if(key!=read)key.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff2a4158));
    }
   }
  }
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.addView(root);setContentView(scroll);
  read.setOnClickListener(v->start());save.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_settings.bin");startActivityForResult(i,SAVE);});
  original.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_ORIGINAL.zip");startActivityForResult(i,ORIGINAL);});
  compareFile.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/octet-stream","application/x-binary","application/macbinary"});startActivityForResult(i,COMPARE);});
  showSettings.setOnClickListener(v->showSettings());
  showPresets.setOnClickListener(v->showPresets());
  try{Backup.load(getFilesDir());original.setEnabled(true);status.setText("Исходный снимок сохранён. Восстановление пока не проверено.");}catch(IOException ignored){}
  copy.setOnClickListener(v->{ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cm.setPrimaryClip(ClipData.newPlainText("Kontur log",log.getText()));Toast.makeText(this,"Скопировано",Toast.LENGTH_SHORT).show();});
 }
 private int dp(int size){return Math.round(size*getResources().getDisplayMetrics().density);}

 private LinearLayout homeSection(LinearLayout root,String label){
  LinearLayout section=new LinearLayout(this);
  section.setOrientation(LinearLayout.VERTICAL);
  section.setPadding(dp(14),dp(12),dp(14),dp(12));
  android.graphics.drawable.GradientDrawable surface=new android.graphics.drawable.GradientDrawable();
  surface.setColor(0xff19283a);
  surface.setCornerRadius(dp(18));
  surface.setStroke(dp(1),0xff2b4056);
  section.setBackground(surface);
  LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
  size.topMargin=dp(14);
  root.addView(section,size);
  TextView title=new TextView(this);
  title.setText(label);
  title.setTextSize(18);
  title.setTextColor(0xffedf5ff);
  section.addView(title);
  return section;
 }

 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  state.putString("logToSave",logToSave);
  state.putByteArray("kapaToSave",kapaToSave);
  state.putInt("restoreSlot",restoreSlot);
  state.putString("backupToSave",backupToSave);
 }
 private void line(String s){
  String stamp=new SimpleDateFormat("HH:mm:ss.SSS",Locale.getDefault()).format(new Date());
  String message=stamp+"  "+s;
  runOnUiThread(()->{if(!closing)log.append(message+"\n");});
 }
 private void showSettings(){
  if(settings!=null)showSnapshot(settings,"Каналы A8",settingsTarget);
 }
 private void showSnapshot(byte[] snapshot,String title,InetAddress target){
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
   close.setOnClickListener(v->screen.onBackPressed());
   toolbar.addView(close);
   layout.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));
   layout.addView(new ChannelPanel(this,snapshot,channels,target==null?null:(panel,operation)->writeOutput(screen,panel,target,operation)),new LinearLayout.LayoutParams(-1,0,1));
   screen.setContentView(layout);
   screen.show();
   if(screen.getWindow()!=null)screen.getWindow().setLayout(-1,-1);
  }catch(IOException error){
   Toast.makeText(this,"Не удалось разобрать снимок: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }
 private void writeOutput(android.app.Dialog screen,ChannelPanel panel,InetAddress target,ChannelPanel.Operation operation){
  screen.setCancelable(false);
  read.setEnabled(false);gainProbe.setEnabled(false);showSettings.setEnabled(false);showPresets.setEnabled(false);save.setEnabled(false);compareFile.setEnabled(false);
  new Thread(()->{
   try{
    byte[] result=operation.write(connection(target),this::line);
    runOnUiThread(()->{
     if(closing)return;
     screen.setCancelable(true);
     settings=result;
     read.setEnabled(true);gainProbe.setEnabled(true);showSettings.setEnabled(true);save.setEnabled(true);compareFile.setEnabled(true);
     showPresets.setEnabled(presetNames!=null);
     try{panel.showResult(result);}catch(IOException error){panel.showFailure(error.getMessage());}
    });
   }catch(IOException|IllegalArgumentException error){
    line("Запись выхода: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;
     read.setEnabled(true);
     screen.setCancelable(true);
     panel.showFailure(error.getMessage());
    });
   }
  }).start();
 }
 private void showPresets(){
  if(presetNames==null||settings==null||settingsTarget==null)return;
  String[] slots=new String[presetNames.length];
  int active=Protocol.activeSlot(settings);
  for(int i=0;i<slots.length;i++){
   String name=presetNames[i];
   slots[i]=(i+1)+" · "+(name==null||name.isEmpty()?"Без имени":name)+(i+1==active?" · Активен":"");
  }
  new android.app.AlertDialog.Builder(this).setTitle("Пресеты процессора")
   .setItems(slots,(dialog,index)->{
    int slot=index+1;
    java.util.List<String> labels=new java.util.ArrayList<>();
    java.util.List<Runnable> actions=new java.util.ArrayList<>();
    if(slot!=active){
     labels.add("Активировать");actions.add(()->confirmActivation(slot));
     if(slot>=2){labels.add("Записать из файла");actions.add(()->pickPresetFile(slot));}
    }
    if(slot==active){labels.add("Загрузить в активные настройки");actions.add(()->pickPresetFile(0));}
    labels.add("Переименовать");actions.add(()->showPresetRename(slot));
    new android.app.AlertDialog.Builder(this).setTitle(slots[index])
     .setItems(labels.toArray(new String[0]),(action,which)->actions.get(which).run())
     .setNegativeButton("Отмена",null).show();
   }).setNeutralButton("Экспорт KAPA",(dialog,which)->exportPresets())
   .setPositiveButton("Импорт KAPA",(dialog,which)->pickArchive())
   .setNegativeButton("Закрыть",null).show();
 }

 private void pickArchive(){
  startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_KAPA_BATCH);
 }

 private void confirmArchiveRestore(android.net.Uri uri){
  if(settings==null||settingsTarget==null||presetNames==null){
   Toast.makeText(this,"Считай настройки A8 повторно перед записью",Toast.LENGTH_LONG).show();
   return;
  }
  try(InputStream input=getContentResolver().openInputStream(uri)){
   if(input==null)throw new IOException("Не удалось открыть файл");
   byte[][] slots=PresetArchive.read(input);
   if(slots.length!=PresetArchive.SLOT_COUNT)throw new IOException("Выбери KAPA с десятью пресетами");
   for(byte[] slot:slots)Snapshot.channels(slot);
   int active=Protocol.activeSlot(settings);
   StringBuilder names=new StringBuilder("Будут заменены:\n");
   for(int slot=2;slot<=slots.length;slot++){
    if(slot==active)continue;
    names.append(slot).append(" · ").append(presetNames[slot-1]).append(" → ")
     .append(Snapshot.name(slots[slot-1],2,32)).append('\n');
   }
   names.append("\nСлот 1 и активный слот пропускаются. Перед каждой перезаписью сохраняется копия ASW.");
   new android.app.AlertDialog.Builder(this).setTitle("Восстановить слоты из KAPA?")
    .setMessage(names.toString()).setNegativeButton("Отмена",null)
    .setPositiveButton("Восстановить",(dialog,which)->restoreArchive(slots)).show();
  }catch(IOException error){
   Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private void restoreArchive(byte[][] slots){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  String[] names=presetNames;
  if(displayed==null||target==null||names==null)return;
  setPresetControls(false);
  status.setText("Восстановление пресетов…");
  new Thread(()->{
   java.util.List<Integer> confirmed=new java.util.ArrayList<>();
   int current=0;
   try{
    Protocol.Connect connect=connection(target);
    int active=Protocol.activeSlot(displayed);
    for(int slot=2;slot<=slots.length;slot++){
     if(slot==active)continue;
     final int progress=slot;
     current=slot;
     runOnUiThread(()->{if(!closing)status.setText("Проверка и запись слота "+progress+"…");});
     Protocol.restorePreset(connect,displayed,slot,names[slot-1],slots[slot-1],getFilesDir(),this::line);
     confirmed.add(slot);
    }
    String[] updated=Protocol.presets(connect,this::line);
    runOnUiThread(()->{
     if(closing)return;
     presetNames=updated;
     setPresetControls(true);
     status.setText("Проверены слоты "+confirmed);
    });
   }catch(IOException|IllegalArgumentException error){
    int failed=current;
    line("Импорт KAPA: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;presetNames=null;
     setPresetControls(false);read.setEnabled(true);
     status.setText("Импорт прерван при проверке слота "+failed+". Подтверждены: "+(confirmed.isEmpty()?"нет":confirmed));
    });
   }
  }).start();
 }

 private void confirmActivation(int slot){
  new android.app.AlertDialog.Builder(this).setTitle("Активировать пресет "+slot+"?")
   .setNegativeButton("Отмена",null).setPositiveButton("Активировать",(dialog,which)->switchPreset(slot)).show();
 }

 private void pickPresetFile(int slot){
  restoreSlot=slot;
  startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_PRESET);
 }

 private void choosePresetFromFile(int slot,android.net.Uri uri){
  if(settings==null||settingsTarget==null||presetNames==null){
   Toast.makeText(this,"Считай настройки A8 повторно перед записью",Toast.LENGTH_LONG).show();
   return;
  }
  try(InputStream input=getContentResolver().openInputStream(uri)){
   if(input==null)throw new IOException("Не удалось открыть файл");
   byte[][] presets=PresetArchive.read(input);
   if(presets.length==1){confirmRestore(slot,presets[0]);return;}
   String[] names=new String[presets.length];
   for(int i=0;i<names.length;i++)names[i]=(i+1)+" · "+Snapshot.name(presets[i],2,32);
   new android.app.AlertDialog.Builder(this).setTitle("Пресет из файла")
    .setItems(names,(dialog,which)->confirmRestore(slot,presets[which])).setNegativeButton("Отмена",null).show();
  }catch(IOException error){
   Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private void confirmRestore(int slot,byte[] preset){
  boolean active=slot==0;
  new android.app.AlertDialog.Builder(this).setTitle(active?"Применить файл к активным настройкам?":"Перезаписать слот "+slot+"?")
   .setMessage(Snapshot.name(preset,2,32)+(active?"\nНастройки звука изменятся сразу. Прежние настройки будут сохранены в ASW."
    :"\nТекущее содержимое слота будет сохранено в резервную копию ASW."))
   .setNegativeButton("Отмена",null).setPositiveButton("Перезаписать",(dialog,which)->restorePreset(slot,preset)).show();
 }

 private void restorePreset(int slot,byte[] preset){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  if(displayed==null||target==null||presetNames==null)return;
  String previousName=slot==0?null:presetNames[slot-1];
  setPresetControls(false);
  status.setText(slot==0?"Применение активных настроек…":"Запись пресета "+slot+"…");
  new Thread(()->{
   try{
    Protocol.Connect connect=connection(target);
    byte[] active=slot==0?Protocol.restoreActivePreset(connect,displayed,preset,getFilesDir(),this::line):displayed;
    if(slot!=0)Protocol.restorePreset(connect,displayed,slot,previousName,preset,getFilesDir(),this::line);
    String[] updated=Protocol.presets(connect,this::line);
    runOnUiThread(()->{
     if(closing)return;
     presetNames=updated;
     setPresetControls(true);
     settings=active;
     status.setText(slot==0?"Активные настройки проверены чтением":"Слот "+slot+" записан и проверен чтением");
    });
   }catch(IOException|IllegalArgumentException error){
    line("Запись пресета: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;presetNames=null;
     setPresetControls(false);read.setEnabled(true);
     status.setText("Запись слота не подтверждена. Считай настройки заново.");
    });
   }
  }).start();
 }

 private void showPresetBackups(){
  File[] files=getFilesDir().listFiles((dir,name)->(name.startsWith("KonturA8-slot-")||name.startsWith("KonturA8-active-"))&&name.endsWith(".asw"));
  if(files==null||files.length==0){
   Toast.makeText(this,"Резервные копии пока отсутствуют",Toast.LENGTH_SHORT).show();
   return;
  }
  java.util.Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
  String[] labels=new String[files.length];
  for(int i=0;i<files.length;i++)labels[i]=files[i].getName();
  new android.app.AlertDialog.Builder(this).setTitle("Экспорт резервной копии")
   .setItems(labels,(dialog,index)->{
    backupToSave=labels[index];
    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,backupToSave),SAVE_PRESET_BACKUP);
   }).setNegativeButton("Закрыть",null).show();
 }

 private void showPresetRename(int slot){
  EditText field=new EditText(this);
  field.setSingleLine(true);
  field.setText(presetNames[slot-1]);
  field.setSelectAllOnFocus(true);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Название пресета "+slot)
   .setView(field).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",null).create();
  dialog.setOnShowListener(event->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
   String name=field.getText().toString();
   try{
    Protocol.presetNamePacket(name);
    dialog.dismiss();
    changePresetName(slot,name);
   }catch(IllegalArgumentException error){
    field.setError(error.getMessage());
   }
  }));
  dialog.show();
 }

 private void changePresetName(int slot,String name){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  String[] names=presetNames;
  setPresetControls(false);
  status.setText("Переименование пресета…");
  new Thread(()->{
   try{
    String[] updated=Protocol.renamePreset(connection(target),displayed,names,slot,name,this::line);
    runOnUiThread(()->{
     if(closing)return;
     presetNames=updated;
     setPresetControls(true);
     status.setText("Название пресета "+slot+" сохранено");
    });
   }catch(IOException error){
    line("Пресеты: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;presetNames=null;
     setPresetControls(false);read.setEnabled(true);
     status.setText("Название пресета не подтверждено. Считай настройки заново.");
    });
   }
  }).start();
 }

 private void exportPresets(){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  setPresetControls(false);
  status.setText("Чтение 10 пресетов…");
  new Thread(()->{
   try{
    byte[] archive=Protocol.exportPresets(connection(target),displayed,this::line);
    runOnUiThread(()->{
     if(closing)return;
     kapaToSave=archive;
     status.setText("Выбери файл для сохранения KAPA");
     startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
      .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"KonturA8.kapa"),SAVE_KAPA);
    });
   }catch(IOException error){
    line("Экспорт KAPA: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;presetNames=null;
     setPresetControls(false);read.setEnabled(true);
     status.setText("Экспорт пресетов прерван. Считай настройки заново.");
    });
   }
  }).start();
 }

 private void setPresetControls(boolean enabled){
  read.setEnabled(enabled);gainProbe.setEnabled(enabled);showSettings.setEnabled(enabled);
  showPresets.setEnabled(enabled);save.setEnabled(enabled);compareFile.setEnabled(enabled);
 }

 private void switchPreset(int slot){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  if(displayed==null||target==null)return;
  read.setEnabled(false);gainProbe.setEnabled(false);showSettings.setEnabled(false);
  showPresets.setEnabled(false);save.setEnabled(false);compareFile.setEnabled(false);
  status.setText("Переключение пресета…");
  new Thread(()->{
   try{
    byte[] result=Protocol.switchPreset(connection(target),displayed,slot,this::line);
    runOnUiThread(()->{
     if(closing)return;
     settings=result;
     read.setEnabled(true);gainProbe.setEnabled(true);showSettings.setEnabled(true);
     showPresets.setEnabled(true);save.setEnabled(true);compareFile.setEnabled(true);
     status.setText("Активен пресет "+slot);
    });
   }catch(IOException error){
    line("Пресет: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;
     read.setEnabled(true);
     status.setText("Переключение не подтверждено. Считай настройки заново.");
    });
   }
  }).start();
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
     settings=result;settingsTarget=target;status.setText("Gain проверен чтением · "+Protocol.gainLabel(gain));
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
    runOnUiThread(()->{if(closing)return;settings=result;settingsTarget=target;presetNames=presetResultNames;status.setText(presetResult?"Настройки считаны · список пресетов доступен":"Настройки считаны · список пресетов недоступен");save.setEnabled(true);original.setEnabled(true);compareFile.setEnabled(true);showSettings.setEnabled(true);showPresets.setEnabled(presetResult);read.setEnabled(true);gainProbe.setEnabled(true);});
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
  if(request==OPEN_KAPA_BATCH){
   if(result==RESULT_OK&&data!=null&&data.getData()!=null)confirmArchiveRestore(data.getData());
   return;
  }
  if(request==OPEN_PRESET){
   int slot=restoreSlot;
   restoreSlot=-1;
   if(result==RESULT_OK&&data!=null&&data.getData()!=null&&slot>=0)
    choosePresetFromFile(slot,data.getData());
   return;
  }
  if(request==SAVE_PRESET_BACKUP){
   String backup=backupToSave;
   backupToSave=null;
   if(result==RESULT_OK&&data!=null&&backup!=null){
    try(InputStream input=openFileInput(backup);OutputStream out=getContentResolver().openOutputStream(data.getData())){
     if(out==null)throw new IOException("Нет файла");
     byte[] buffer=new byte[4096];
     for(int n;(n=input.read(buffer))!=-1;)out.write(buffer,0,n);
     Toast.makeText(this,"Резервная копия сохранена",Toast.LENGTH_SHORT).show();
    }catch(IOException error){
     Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();
    }
   }
   return;
  }
  if(request==SAVE_KAPA){
   byte[] archive=kapaToSave;
   kapaToSave=null;
   if(result==RESULT_OK&&data!=null&&archive!=null){
    try(OutputStream out=getContentResolver().openOutputStream(data.getData())){
     if(out==null)throw new IOException("Нет файла");
     out.write(archive);
     status.setText("Экспортировано 10 пресетов");
    }catch(IOException error){
     line("Экспорт KAPA: "+error.getMessage());
     status.setText("Не удалось сохранить файл KAPA");
    }
   }else status.setText("Сохранение KAPA отменено");
   setPresetControls(settings!=null);
   read.setEnabled(true);
   return;
  }
  if(request==OPEN_BIN&&result==RESULT_OK&&data!=null&&data.getData()!=null){
   try(InputStream input=getContentResolver().openInputStream(data.getData())){
    if(input==null)throw new IOException("Не удалось открыть файл");
    byte[][] records=PresetArchive.read(input);
    if(records.length==1)showSnapshot(records[0],"Настройки из файла",null);
    else{
     String[] presets=new String[records.length];
     for(int i=0;i<records.length;i++)presets[i]=(i+1)+" · "+Snapshot.name(records[i],2,32);
     new android.app.AlertDialog.Builder(this).setTitle("Пресеты из KAPA")
      .setItems(presets,(dialog,slot)->showSnapshot(records[slot],"Настройки из файла",null)).show();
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

