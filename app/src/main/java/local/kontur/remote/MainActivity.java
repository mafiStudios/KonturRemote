package local.kontur.remote;
import android.app.Activity;
import android.os.Bundle;
import android.content.*;
import android.content.res.Configuration;
import android.net.*;
import android.widget.*;
import java.net.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.view.Gravity;
import android.view.View;
import static local.kontur.remote.FriendlyUi.*;

public class MainActivity extends Activity {
 private static final int SAVE=41, ORIGINAL=42, COMPARE=43, OPEN_BIN=46, SAVE_LOG=47, SAVE_KAPA=48, OPEN_PRESET=49, SAVE_PRESET_BACKUP=50, OPEN_KAPA_BATCH=51;
 private static final int SAVE_FULL_LOG=52;
 private String ip,firmware="";
 private long deviceSerial;
 private ExchangeTrace exchangeTrace;
 private FriendlyUi.Colors colors;
 private interface DeviceTarget {Protocol.Connect connect(boolean meters)throws IOException;}
 private DeviceTarget settingsTarget,c8Target;
 private boolean c8Connected;
 private volatile boolean writableLayout;
 private InetAddress settingsAddress;
 private LinearLayout homeColumns;
 private DemoDevice demo;
 private String logToSave;
 private byte[] kapaToSave;
 private int restoreSlot=-1;
 private String backupToSave;
 private boolean demoFileToSave;
 private TextView status,homeTitle,activePreset,firmwareLabel;
 private ProgressBar connecting;
 private LinearLayout homeActions,firstConnection;
 private final StringBuilder journal=new StringBuilder();
 private static final int JOURNAL_LIMIT=100000;

 private final ScheduledThreadPoolExecutor deviceWorker=new ScheduledThreadPoolExecutor(1);
 private final ExecutorService fileWorker=Executors.newSingleThreadExecutor();
 private interface FileTask<T>{T run()throws IOException;}
 private interface FileResult<T>{void accept(T result);}
 // Owned by deviceWorker. The UI receives copies of the latest settings.
 private Protocol.LiveChannels live;
 private DeviceTarget liveTarget,legacyTarget;
 private final Map<Integer,Double> mixerMemory=new HashMap<>();
 private interface MeterUpdates {void update(Protocol.MeterReading sample);}
 private MeterMonitor monitor;
 private boolean foreground=true, channelWrite;
 private Button showLevels,showVolume;
 private Button read,demoMode,disconnectButton,save,original,compareFile,showSettings,showPresets;
 private volatile boolean disconnecting;
 private boolean writeUnconfirmed;
 private volatile boolean writesBlocked;
 private static final String WRITE_BLOCKED="writeBlocked-1.3.1", FAILURE_LOG="lastWriteFailure";
 private static final String PENDING_WRITE="pendingDeviceWrite";
 private static final String C8_RECONNECT_CHECK="c8ReconnectCheck";
 private byte[] settings;
 private String[] presetNames;
 private volatile boolean closing;

 private static final String APPEARANCE="appearance", THEME_MODE="themeMode", TABLET_MODE="tabletMode";

 @Override protected void attachBaseContext(Context base){
  int mode=base.getSharedPreferences(APPEARANCE,MODE_PRIVATE).getInt(THEME_MODE,0);
  if(mode==0){super.attachBaseContext(base);return;}
  Configuration config=new Configuration(base.getResources().getConfiguration());
  config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(mode==2?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
  super.attachBaseContext(base.createConfigurationContext(config));
 }

 private static final class LastSession {
  final byte[] settings;
  final boolean c8Connected;
  final boolean writableLayout;
  final String firmware;
  final long serial;
  final String[] presets;
  final DemoDevice demo;
  final InetAddress address;
  final String journal;
  final Map<Integer,Double> mixerMemory;
  LastSession(MainActivity activity){
   c8Connected=activity.c8Connected;
   writableLayout=activity.writableLayout;
   firmware=activity.firmware;
   serial=activity.deviceSerial;
   settings=activity.settings;presets=activity.presetNames;demo=activity.demo;address=activity.settingsAddress;
   journal=activity.journalText();mixerMemory=new HashMap<>(activity.mixerMemory);
  }
 }

 @Override public Object onRetainNonConfigurationInstance(){
  return read!=null&&read.isEnabled()?new LastSession(this):null;
 }

 public void onCreate(Bundle state){
  super.onCreate(state);
  try{exchangeTrace=new ExchangeTrace(getCacheDir());}
  catch(IOException error){line("Полный журнал недоступен: "+error.getMessage());}
  writesBlocked=getPreferences(MODE_PRIVATE).getBoolean(WRITE_BLOCKED,false);
  String interruptedWrite=getPreferences(MODE_PRIVATE).getString(PENDING_WRITE,"");
  colors=FriendlyUi.colors(this);
  deviceWorker.setRemoveOnCancelPolicy(true);
  if(state!=null){logToSave=state.getString("logToSave");kapaToSave=state.getByteArray("kapaToSave");restoreSlot=state.getInt("restoreSlot",-1);backupToSave=state.getString("backupToSave");demoFileToSave=state.getBoolean("demoFileToSave");}
  LinearLayout root=FriendlyUi.column(this);
  root.setPadding(dp(20),dp(14),dp(20),dp(20));
  root.setBackgroundColor(colors.paper);
  root.setFocusableInTouchMode(true);
  ScrollView scroll=new ScrollView(this);
  scroll.setBackgroundColor(colors.paper);
  scroll.setFillViewport(true);
  scroll.setClipToPadding(false);
  scroll.addView(root);
  scroll.setOnApplyWindowInsetsListener((view,insets)->{
   root.setPadding(dp(20)+insets.getSystemWindowInsetLeft(),dp(12)+insets.getSystemWindowInsetTop(),
    dp(20)+insets.getSystemWindowInsetRight(),dp(20)+insets.getSystemWindowInsetBottom());
   return insets;
  });
  setContentView(scroll);

  LinearLayout header=new LinearLayout(this);
  header.setGravity(Gravity.CENTER_VERTICAL);
  TextView brand=homeLabel("Kontur Remote",24,colors.ink);
  header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
  Button options=homeButton("Ещё",false);
  options.setContentDescription("Ещё: оформление, файлы и диагностика");
  header.addView(options,new LinearLayout.LayoutParams(-2,dp(48)));
  root.addView(header);

  homeColumns=FriendlyUi.column(this);
  homeColumns.setGravity(android.view.Gravity.TOP);
  root.addView(homeColumns);
  LinearLayout device=homeSection(homeColumns,"");
  device.setPadding(dp(18),dp(16),dp(18),dp(16));
  device.setBackground(FriendlyUi.gradient(this,colors.tint,colors.surface,12,colors.line));
  homeTitle=homeLabel("Подключи Контур",29,colors.ink);
  device.addView(homeTitle);
  activePreset=homeLabel("",15,colors.accent);
  activePreset.setPadding(0,dp(3),0,0);
  device.addView(activePreset);
  status=homeLabel("Телефон и процессор должны быть в одной Wi‑Fi сети.",15,colors.muted);
  status.setPadding(0,dp(6),0,dp(12));
  status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  device.addView(status);
  firmwareLabel=homeLabel("",14,colors.muted);
  device.addView(firmwareLabel);
  connecting=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
  connecting.setIndeterminate(true);
  connecting.setVisibility(View.GONE);
  connecting.setContentDescription("Чтение настроек");
  device.addView(connecting,new LinearLayout.LayoutParams(-1,dp(6)));

  firstConnection=FriendlyUi.column(this);
  Button wifi=homeButton("Открыть настройки Wi‑Fi",false);
  wifi.setOnClickListener(v->{
   try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}
   catch(ActivityNotFoundException error){Toast.makeText(this,"Открой Wi‑Fi в настройках телефона",Toast.LENGTH_SHORT).show();}
  });
  firstConnection.addView(wifi,new LinearLayout.LayoutParams(-1,-2));
  device.addView(firstConnection);
  ip=getPreferences(MODE_PRIVATE).getString("address","192.168.1.10");

  read=homeButton("Подключиться",true);
  addHomeAction(device,read);
  read.setOnClickListener(v->{if(demo==null)start();else loadDemo();});
  disconnectButton=homeButton("Отключиться",false);
  addHomeAction(device,disconnectButton);
  disconnectButton.setOnClickListener(v->disconnectDevice(null,false));
  demoMode=homeButton("Попробовать демо",false);
  addHomeAction(device,demoMode);
  demoMode.setOnClickListener(v->{if(demo==null)enterDemo();else exitDemo();});

  homeActions=homeSection(homeColumns,"Настройка звука");
  layoutHomeColumns();
  TextView description=homeLabel("Выбери канал, чтобы настроить усиление, эквалайзер и срезы.",15,colors.muted);
  description.setPadding(0,dp(3),0,dp(8));
  homeActions.addView(description);
  showSettings=homeButton("Настроить каналы  ›",true);
  addHomeAction(homeActions,showSettings);
  LinearLayout secondary=new LinearLayout(this);
  LinearLayout.LayoutParams pair=new LinearLayout.LayoutParams(-1,-2);
  pair.topMargin=dp(10);
  homeActions.addView(secondary,pair);
  showLevels=homeButton("Уровни сигнала",false);
  showVolume=homeButton("Громкость",false);
  showPresets=homeButton("Пресеты",false);
  showPresets.setContentDescription("Пресеты: сохранённые настройки звука");
  LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1);
  left.setMarginEnd(dp(6));
  secondary.addView(showLevels,left);
  LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);
  right.setMarginStart(dp(6));
  secondary.addView(showVolume,right);
  addHomeAction(homeActions,showPresets);
  for(Button action:new Button[]{showSettings,showLevels,showVolume,showPresets})action.setEnabled(false);
  showSettings.setOnClickListener(v->showSettings());
  showLevels.setOnClickListener(v->showLevels());
  showVolume.setOnClickListener(v->{if(settings!=null)showSnapshot(settings,"Громкость",viewTarget(),true);});
  showPresets.setOnClickListener(v->showPresets());

  // These actions appear in the overflow menu and keep their enabled state during I/O.
  save=homeButton("Экспорт текущего BIN",false);
  original=homeButton("Экспорт исходного ZIP",false);
  compareFile=homeButton("Сравнить с текущим снимком",false);
  for(Button action:new Button[]{save,original,compareFile})action.setEnabled(false);
  save.setOnClickListener(v->createFile("application/octet-stream",demo==null?"Kontur_settings.bin":"Kontur_Demo_settings.bin",SAVE));
  original.setOnClickListener(v->{
   demoFileToSave=demo!=null;
   createFile("application/zip",demoFileToSave?"Kontur_Demo_ORIGINAL.zip":"Kontur_ORIGINAL.zip",ORIGINAL);
  });
  compareFile.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),COMPARE));
  Object retained=getLastNonConfigurationInstance();
  if(retained instanceof LastSession){
   LastSession previous=(LastSession)retained;
   c8Connected=previous.c8Connected;
   writableLayout=previous.writableLayout;
   firmware=previous.firmware;
   deviceSerial=previous.serial;
   settings=previous.settings;presetNames=previous.presets;demo=previous.demo;settingsAddress=previous.address;
   journal.append(previous.journal);
   mixerMemory.putAll(previous.mixerMemory);
   if(demo!=null){DemoDevice local=demo;settingsTarget=meters->local::open;}
   else if(settingsAddress!=null){
    InetAddress address=settingsAddress;
    DeviceTarget target=meters->connection(address,meters);
    if(c8Connected)c8Target=target;else settingsTarget=target;
   }
   if(settings!=null){status.setText(c8Connected?"C8 подключён · настройки считаны":demo==null?"Настройки считаны. Можно менять звук.":"Можно пробовать настройки и следить за уровнем тестового сигнала.");setPresetControls(true);}
  }
  try{Backup.load(backupFolder(demo!=null));original.setEnabled(true);}catch(IOException ignored){}
  options.setOnClickListener(v->showTools(options));
  refreshHome();
  if(!interruptedWrite.isEmpty()){
   stopWrites("Обнаружена незавершённая запись",new IOException(interruptedWrite));
  }else if(writesBlocked&&demo==null){
   status.setText("Запись заблокирована · проверь настройки в KADSP");
  }
 }

 private TextView homeLabel(String value,int sp,int color){return FriendlyUi.text(this,value,sp,color);}

 private Button homeButton(String title,boolean primary){return FriendlyUi.button(this,title,primary);}

 private void addHomeAction(LinearLayout parent,Button button){
  LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
  size.topMargin=dp(8);
  parent.addView(button,size);
 }

 private void refreshHome(){
  boolean ready=settings!=null;
  boolean preview=demo!=null;
  homeTitle.setText(preview?"Демо-режим":ready?"Твой звук":"Подключи Контур");
  firstConnection.setVisibility(ready||preview?View.GONE:View.VISIBLE);
  activePreset.setVisibility(ready?View.VISIBLE:View.GONE);
  homeActions.setVisibility(ready?View.VISIBLE:View.GONE);
  read.setText(preview?"Обновить демо":ready?"Обновить настройки":"Подключиться");
  disconnectButton.setVisibility(!preview&&viewTarget()!=null?View.VISIBLE:View.GONE);
  disconnectButton.setEnabled(!disconnecting&&(read.isEnabled()||channelWrite));
  FriendlyUi.styleButton(read,!ready);
  demoMode.setText(preview?"Выйти из демо":"Попробовать демо · без процессора");
  if(ready){
   int slot=Protocol.activeSlot(settings);
   String name=slot>=1&&presetNames!=null&&slot<=presetNames.length?presetNames[slot-1]:
    Snapshot.name(settings,2,32);
   activePreset.setText(slot<=0?"Активные настройки":
    "Пресет "+slot+(name==null||name.isEmpty()?"":" · "+name));
  }
 }

 private void showAddress(){
  LinearLayout form=FriendlyUi.column(this);
  form.setPadding(dp(24),dp(8),dp(24),0);
  form.addView(homeLabel("По умолчанию используется 192.168.1.10. Измени адрес, если он другой у твоего процессора.",14,colors.muted));
  EditText address=new EditText(this);
  address.setSingleLine(true);
  address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
  address.setContentDescription("IP-адрес процессора");
  address.setText(ip);
  form.addView(address);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Адрес процессора")
   .setView(form).setPositiveButton("Готово",null).setNegativeButton("Отмена",null).create();
  dialog.setOnShowListener(v->dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
   String next=address.getText().toString().trim();
   try{Ipv4Address.parse(next);}
   catch(IOException error){address.setError("Проверь IP-адрес");return;}
   ip=next;
   getPreferences(MODE_PRIVATE).edit().putString("address",next).apply();
   dialog.dismiss();
  }));
  dialog.show();
 }

 private void createFile(String mime,String name,int request){
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
   .setType(mime).putExtra(Intent.EXTRA_TITLE,name),request);
 }

 private <T> void fileJob(FileTask<T> task,FileResult<T> success,FileResult<IOException> failure){
  fileWorker.execute(()->{
   try{
    T result=task.run();
    runOnUiThread(()->{if(!closing)success.accept(result);});
   }catch(IOException|SecurityException error){
    IOException problem=error instanceof IOException?(IOException)error:new IOException("Android не дал доступ к файлу",error);
    runOnUiThread(()->{if(!closing)failure.accept(problem);});
   }
  });
 }

 private void fileError(IOException error){
  Toast.makeText(this,error.getMessage(),Toast.LENGTH_LONG).show();
 }

 private byte[][] readPresets(android.net.Uri uri)throws IOException{
  try(InputStream input=getContentResolver().openInputStream(uri)){
   if(input==null)throw new IOException("Не удалось открыть файл");
   byte[][] records=PresetArchive.read(input);
   for(byte[] record:records)Snapshot.channels(record);
   return records;
  }
 }

 private void saveBytes(android.net.Uri uri, byte[] bytes, Runnable saved){
  fileJob(()->{
   try(OutputStream out=getContentResolver().openOutputStream(uri)){
    if(out==null)throw new IOException("Не удалось открыть файл");
    out.write(bytes);
   }
   return null;
  },result->saved.run(),this::fileError);
 }

 private void showTools(android.view.View anchor){
  PopupMenu menu=new PopupMenu(this,anchor);
  String[] labels={"Экспорт логов ZIP","Журнал диагностики","Адрес процессора","Оформление",
    "Режим планшета","Полная проверка записи"};
  for(int i=0;i<labels.length;i++)menu.getMenu().add(0,i,i,labels[i]);
  menu.getMenu().findItem(0).setEnabled(exchangeTrace!=null);
  menu.getMenu().findItem(2).setEnabled(demo==null);
  menu.getMenu().findItem(3).setEnabled(read.isEnabled());
  menu.getMenu().findItem(4).setCheckable(true).setChecked(tabletMode());
  menu.getMenu().findItem(5).setCheckable(true).setChecked(fullWriteVerification()).setEnabled(!channelWrite);
  menu.setOnMenuItemClickListener(item->{
   switch(item.getItemId()){
    case 0:createFile("application/zip","KonturRemote-diagnostics.zip",SAVE_FULL_LOG);break;
    case 1:showJournal();break;
    case 2:showAddress();break;
    case 3:showAppearance();break;
    case 4:setTabletMode(!tabletMode());break;
    case 5:
     boolean enabled=!fullWriteVerification();
     getPreferences(MODE_PRIVATE).edit().putBoolean("fullWriteVerification",enabled).apply();
     toast(enabled?"Полная проверка записи включена":"Быстрый режим записи включён");
     break;
    default:return false;
   }
   return true;
  });
  menu.show();
 }

 private boolean fullWriteVerification(){return getPreferences(MODE_PRIVATE).getBoolean("fullWriteVerification",false);}

 private boolean tabletMode(){
  return getSharedPreferences(APPEARANCE,MODE_PRIVATE).getBoolean(TABLET_MODE,true);
 }

 private void setTabletMode(boolean enabled){
  getSharedPreferences(APPEARANCE,MODE_PRIVATE).edit().putBoolean(TABLET_MODE,enabled).apply();
  if(homeColumns!=null)layoutHomeColumns();
 }

 private void showAppearance(){
  SharedPreferences prefs=getSharedPreferences(APPEARANCE,MODE_PRIVATE);
  int mode=prefs.getInt(THEME_MODE,0);
  new android.app.AlertDialog.Builder(this).setTitle("Оформление")
   .setSingleChoiceItems(new String[]{"Как в системе","Светлое","Тёмное"},mode,(dialog,selected)->{
    dialog.dismiss();
    if(selected!=mode){prefs.edit().putInt(THEME_MODE,selected).apply();recreate();}
   }).setNegativeButton("Закрыть",null).show();
 }

 private String diagnosticReport(){
  return diagnosticHeader()+"\n\n"+journalText();
 }

 private String diagnosticHeader(){
  String version="";
  try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName+" ";}
  catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
  return "Kontur Remote "+version+"· Android "+android.os.Build.VERSION.RELEASE+"\n"
   +(demo!=null?"Демо":c8Connected?"Контур C8":settingsTarget!=null?"Контур A8":"Подключение не установлено")
   +(firmware.isEmpty()?"":" · ПО "+firmware);
 }

 private void shareDiagnostics(){
  String previous=getPreferences(MODE_PRIVATE).getString(FAILURE_LOG,"");
  Intent report=new Intent(Intent.ACTION_SEND).setType("text/plain")
   .putExtra(Intent.EXTRA_SUBJECT,"Диагностика Kontur Remote")
   .putExtra(Intent.EXTRA_TEXT,writesBlocked&&!previous.isEmpty()?previous:diagnosticReport());
  startActivity(Intent.createChooser(report,"Поделиться диагностикой"));
 }

 private void showJournal(){
  String previous=getPreferences(MODE_PRIVATE).getString(FAILURE_LOG,"");
  String journal=writesBlocked&&!previous.isEmpty()?previous+"\n\nТекущий сеанс\n"+diagnosticReport():diagnosticReport();
  LinearLayout layout=FriendlyUi.column(this);
  android.app.Dialog screen=fullScreen(layout);
  addToolbar(layout,screen,"Журнал диагностики");
  TextView text=homeLabel(journal,12,colors.muted);
  text.setTypeface(android.graphics.Typeface.MONOSPACE);
  text.setTextIsSelectable(true);
  text.setContentDescription("Записи диагностики");
  text.setPadding(dp(18),dp(10),dp(18),dp(10));
  ScrollView scroll=new ScrollView(this);scroll.addView(text);
  layout.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
  boolean stacked=getResources().getConfiguration().screenWidthDp<345||getResources().getConfiguration().fontScale>=1.2f;
  LinearLayout actions=new LinearLayout(this);
  actions.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
  actions.setPadding(dp(16),dp(8),dp(16),dp(12));
  Button copy=homeButton("Копировать",false);
  Button export=homeButton("Сохранить TXT",true);
  copy.setOnClickListener(button->{
   ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
   clipboard.setPrimaryClip(ClipData.newPlainText("Kontur Remote",journal));
   toast("Журнал скопирован");
  });
  export.setOnClickListener(button->{
   logToSave=journal;
   createFile("text/plain","KonturRemote-log.txt",SAVE_LOG);
  });
  if(stacked){
   actions.addView(copy,new LinearLayout.LayoutParams(-1,-2));
   addHomeAction(actions,export);
  }else{
   actions.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
   LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(0,-2,1);
   spacing.setMarginStart(dp(8));
   actions.addView(export,spacing);
  }
  layout.addView(actions);
  showFullScreen(screen);
 }

 private int dp(int size){return FriendlyUi.dp(this,size);}

 @Override public void onConfigurationChanged(android.content.res.Configuration config){
  super.onConfigurationChanged(config);
  if(homeColumns!=null)layoutHomeColumns();
 }

 private void layoutHomeColumns(){
  android.content.res.Configuration config=getResources().getConfiguration();
  boolean wide=tabletMode()&&config.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
   &&config.screenWidthDp>=600;
  homeColumns.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
  for(int i=0;i<homeColumns.getChildCount();i++){
   View card=homeColumns.getChildAt(i);
   LinearLayout.LayoutParams size=(LinearLayout.LayoutParams)card.getLayoutParams();
   size.width=wide?0:-1;size.weight=wide?1:0;
   size.setMarginStart(wide&&i>0?dp(12):0);
   card.setLayoutParams(size);
  }
 }

 private LinearLayout homeSection(LinearLayout root,String label){
  LinearLayout section=new LinearLayout(this);
  section.setOrientation(LinearLayout.VERTICAL);
  section.setPadding(dp(16),dp(14),dp(16),dp(16));
  section.setBackground(FriendlyUi.gradient(this,colors.surface,colors.cardEnd,12,colors.line));
  LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
  size.topMargin=dp(14);
  root.addView(section,size);
  if(!label.isEmpty())section.addView(homeLabel(label,20,colors.ink));
  return section;
 }

 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  state.putString("logToSave",logToSave);
  state.putByteArray("kapaToSave",kapaToSave);
  state.putInt("restoreSlot",restoreSlot);
  state.putString("backupToSave",backupToSave);
  state.putBoolean("demoFileToSave",demoFileToSave);
 }
 private synchronized String journalText(){return journal.toString();}
 private synchronized void clearJournal(){journal.setLength(0);}
 private synchronized void line(String entry){
  String stamp=new SimpleDateFormat("HH:mm:ss.SSS",Locale.getDefault()).format(new Date());
  String record=stamp+"  "+entry+"\n";
  journal.append(record);
  if(exchangeTrace!=null)exchangeTrace.log(record);
  if(journal.length()>JOURNAL_LIMIT){
   int boundary=journal.indexOf("\n",journal.length()-JOURNAL_LIMIT);
   journal.delete(0,boundary<0?journal.length()-JOURNAL_LIMIT:boundary+1);
  }
 }

 private void showSettings(){
  if(settings!=null)showSnapshot(settings,"Настройка звука",viewTarget());
 }

 private android.app.Dialog fullScreen(LinearLayout layout){
  android.app.Dialog screen=new android.app.Dialog(this,colors.dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
  layout.setOrientation(LinearLayout.VERTICAL);
  layout.setBackgroundColor(colors.paper);
  layout.setOnApplyWindowInsetsListener((view,insets)->{
   view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
   return insets;
  });
  screen.setContentView(layout);
  return screen;
 }

 private void showFullScreen(android.app.Dialog screen){
  screen.show();
  if(screen.getWindow()!=null){
   screen.getWindow().setLayout(-1,-1);
   screen.getWindow().setStatusBarColor(colors.paper);
   screen.getWindow().setNavigationBarColor(colors.dark?colors.paper:0xff10243b);
   View decor=screen.getWindow().getDecorView();
   int flags=decor.getSystemUiVisibility();
   decor.setSystemUiVisibility(colors.dark?flags&~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR:flags|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
  }
 }

 private void addToolbar(LinearLayout layout,android.app.Dialog screen,String title){
  LinearLayout toolbar=new LinearLayout(this);
  toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
  toolbar.setPadding(dp(16),dp(6),dp(12),dp(6));
  Button close=homeButton("‹ Назад",false);
  close.setContentDescription("Вернуться на главный экран");
  close.setOnClickListener(v->screen.dismiss());
  toolbar.addView(close,new LinearLayout.LayoutParams(-2,dp(48)));
  TextView heading=homeLabel(title,20,colors.ink);
  heading.setGravity(android.view.Gravity.END|android.view.Gravity.CENTER_VERTICAL);
  heading.setPadding(dp(12),0,dp(4),0);
  toolbar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
  layout.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));
 }

 private void showSnapshot(byte[] snapshot,String title,DeviceTarget target){
  showSnapshot(snapshot,title,target,false);
 }

 private void showSnapshot(byte[] snapshot,String title,DeviceTarget target,boolean volume){
  try{
   boolean c8=target!=null&&c8Connected;
   Snapshot.Channel[] channels=Snapshot.channels(snapshot);
   LinearLayout layout=new LinearLayout(this);
   android.app.Dialog screen=fullScreen(layout);
   ChannelPanel.Apply apply=null;
   if(canWrite()&&c8)apply=(view,before,operation,fast)->applyC8Changes(view,target,before,fast);
   else if(canWrite()&&target!=null)apply=(view,before,operation,fast)->writeOutput(view,target,before,operation,fast);
   ChannelPanel panel=new ChannelPanel(this,snapshot,channels,apply,screen::dismiss,demo!=null&&target!=null,
    c8?"Каналы C8":title,mixerMemory,
    demo!=null?"demo":settingsAddress==null?"offline":settingsAddress.getHostAddress(),tabletMode(),c8);
   if(volume)panel.openVolume(demo!=null?"demo-volume":(c8?"c8":"a8")+"-volume-"+deviceSerial,
    demo!=null?"demo":deviceSerial==0?null:firmware);
   screen.setOnKeyListener((dialog,key,event)->key==android.view.KeyEvent.KEYCODE_BACK
    &&event.getAction()==android.view.KeyEvent.ACTION_UP&&panel.backToChannels());
   layout.addView(panel,new LinearLayout.LayoutParams(-1,0,1));
    if(target!=null&&demo==null)panel.setDisconnectAction(()->disconnectDevice(screen,false));
   showFullScreen(screen);
   if(target!=null)attachMeters(screen,target,panel::showReading);
  }catch(IOException error){
   Toast.makeText(this,"Не удалось разобрать снимок: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private DeviceTarget viewTarget(){return c8Connected?c8Target:settingsTarget;}

 private void showLevels(){
  DeviceTarget target=viewTarget();
  if(settings==null||target==null)return;
  try{
   Snapshot.Channel[] channels=Snapshot.channels(settings);
   LinearLayout layout=new LinearLayout(this);
   android.app.Dialog screen=fullScreen(layout);
   boolean preview=demo!=null;
   addToolbar(layout,screen,preview?"Уровни · Демо":"Уровни сигнала");
   ScrollView scroll=new ScrollView(this);
   LinearLayout body=new LinearLayout(this);
   body.setOrientation(LinearLayout.VERTICAL);
   body.setPadding(dp(16),0,dp(16),dp(20));
   TextView state=homeLabel("Получение данных…",14,colors.muted);
   body.addView(state);
   LinearLayout inputs=homeSection(body,"Входы");
   LinearLayout outputs=homeSection(body,"Выходы");
   SignalMeter[] bars=new SignalMeter[channels.length];
   for(int i=0;i<bars.length;i++){
    String label=i<8?"IN "+(i+1):"OUT "+(i-7);
    if(!channels[i].name.isEmpty())label+=" · "+channels[i].name;
    SignalMeter bar=new SignalMeter(this,label,i>=8&&i<16);
    (i<8?inputs:outputs).addView(bar);
    bars[i]=bar;
   }
   scroll.addView(body);
   layout.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
   showFullScreen(screen);
   attachMeters(screen,target,reading->{
    state.setText(reading==null?"Нет свежих показаний":preview?"Тестовый сигнал · RMS, dBu":"Уровень RMS · dBu");
    for(int i=0;i<bars.length;i++)bars[i].update(reading,i);
   });
  }catch(IOException error){
   Toast.makeText(this,"Не удалось открыть индикаторы: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private void attachMeters(android.app.Dialog screen,DeviceTarget target,MeterUpdates updates){
  if(monitor!=null)monitor.stop();
   MeterMonitor active=new MeterMonitor(screen,target,updates);
  monitor=active;
  screen.setOnDismissListener(dialog->{
   if(monitor==active)monitor=null;
   active.stop();
  });
 }

 private final class MeterMonitor {
   private final android.app.Dialog screen;
  private volatile ScheduledFuture<?> ticks;
  private final DeviceTarget target;
  private final MeterUpdates updates;
   private final boolean simulated;
  private Protocol.MeterSession session;
  private long pollInterval=350;
  private volatile boolean paused,stopped;
  private boolean unavailable;
  private int consecutiveFailures;
   private boolean receivedSample;

   MeterMonitor(android.app.Dialog screen,DeviceTarget target,MeterUpdates updates){
    this.screen=screen;this.target=target;this.updates=updates;
    simulated=demo!=null;
   schedulePoll(0);
  }

  private void schedulePoll(long delay){
   if(!stopped&&!closing)ticks=deviceWorker.schedule(this::poll,delay,TimeUnit.MILLISECONDS);
  }

  private void poll(){
   if(stopped)return;
   if(paused){schedulePoll(350);return;}
   long started=android.os.SystemClock.elapsedRealtime();
   try{
    Protocol.MeterReading reading;
    if(live!=null&&liveTarget==target)reading=live.poll();
    else{
     if(session==null)session=new Protocol.MeterSession(target.connect(true));
     reading=session.poll();
    }
    unavailable=false;
    consecutiveFailures=0;
     receivedSample=true;
    publish(reading);
    long elapsed=android.os.SystemClock.elapsedRealtime()-started;
    pollInterval=simulated?350:Math.max(pollInterval/2,Math.max(50,Math.min(1200,2*elapsed)));
    schedulePoll(Math.max(0,pollInterval-elapsed));
   }catch(IOException|RuntimeException error){
    if(liveTarget==target)closeLive();
    disconnect();
    if(!simulated)line("Индикаторы: "+error.getClass().getSimpleName()+": "+error.getMessage());
     if(receivedSample&&!simulated&&++consecutiveFailures>=3){
      paused=true;
      runOnUiThread(()->{
       if(!closing&&!stopped&&monitor==this&&viewTarget()==target)disconnectDevice(screen,true);
      });
      return;
     }
    pollInterval=700;
    schedulePoll(receivedSample?700:1800);
    if(!unavailable){
     unavailable=true;
     publish(null);
    }
   }
  }

  private void publish(Protocol.MeterReading reading){
   runOnUiThread(()->{
    if(!closing&&!stopped&&!paused&&monitor==this)updates.update(reading);
   });
  }

  private void disconnect(){
   if(session!=null){try{session.close();}catch(IOException ignored){}session=null;}
  }

  void pause(){
   paused=true;
   if(!stopped)deviceWorker.execute(()->{disconnect();unavailable=false;});
  }

  void runWrite(Runnable action){
   paused=true;
   deviceWorker.execute(()->{
    disconnect();
    unavailable=false;
    action.run();
   });
  }

  void resume(){if(!stopped)paused=false;}

  void stop(){
   if(stopped)return;
   stopped=true;
   ScheduledFuture<?> scheduled=ticks;
   if(scheduled!=null)scheduled.cancel(false);
   deviceWorker.execute(this::disconnect);
  }
 }

 private void disconnectDevice(android.app.Dialog screen,boolean lost){
  if(closing||disconnecting||demo!=null||viewTarget()==null)return;
  disconnecting=true;
  if(screen!=null)screen.dismiss();
  if(monitor!=null){monitor.stop();monitor=null;}
  setPresetControls(false);
  status.setText(lost?"Связь с процессором потеряна…":"Завершаем соединение…");
  deviceWorker.execute(()->{
   closeLive();
   legacyTarget=null;
   runOnUiThread(()->{
    if(closing)return;
    disconnecting=false;channelWrite=false;
    settings=null;settingsTarget=null;c8Target=null;c8Connected=false;presetNames=null;firmware="";
    setPresetControls(false);allowSessionChoice();
    String message=lost?"Связь с процессором потеряна.":"Соединение с процессором закрыто.";
    status.setText(writeUnconfirmed?message+" Последняя запись не подтверждена.":message);
   });
  });
 }

 private void writeOutput(ChannelPanel panel,DeviceTarget target,byte[] before,ChannelPanel.Operation operation,ChannelPanel.FastEdit fast){
   if(!canWrite()||channelWrite||disconnecting||target!=viewTarget())return;
  boolean c8=target==c8Target;
  boolean verify=fullWriteVerification();
  channelWrite=true;
   writeUnconfirmed=true;
  setPresetControls(false);
  status.setText("Запись параметра…");
  MeterMonitor active=monitor;
  Runnable work=()->{
   try{
    Protocol.LiveChannels session=preferredSession(target,c8);
    if(session==null){
      if(c8){
       beginDeviceWrite("Запись параметра C8");
       byte[] result=Protocol.applyC8Changes(target.connect(false),before,fast::prepare,backupFolder(false),
        this::line,()->disconnecting||closing);
       finishChannelWrite(panel,result,active);
       return;
      }
      if(operation==null)throw new IOException("Для связанных каналов нужно постоянное соединение с процессором. Обнови настройки.");
      Protocol.ChannelChanges edits=new Protocol.ChannelChanges(before);
      fast.prepare(edits);
      if(edits.isBatch()){
       byte[] observed=Protocol.download(target.connect(false),this::line);
       if(!Arrays.equals(before,observed))throw new IOException("Настройки изменились. Считай их повторно.");
       Protocol.backupPreset(observed,"active",backupFolder(demo!=null),this::line);
      }
      if(disconnecting||closing)throw new IOException("Запись отменена");
      Protocol.Connect connect=target.connect(false);
      beginDeviceWrite("Запись параметра A8");
      finishChannelWrite(panel,operation.write(()->{
       if(disconnecting||closing)throw new IOException("Запись отменена");
       return connect.open();
      },this::line),active);
     return;
    }
    byte[] fresh=session.snapshot();
    if(!Arrays.equals(before,fresh))throw new IOException("Настройки изменились перед записью");
    Protocol.ChannelChanges edits=session.edit();
    fast.prepare(edits);
    if(verify)session.verifySnapshot(this::line);
    if(edits.isBatch()||edits.rewritesBlock()){
     Protocol.backupPreset(fresh,"active",backupFolder(demo!=null),this::line);
    }
    beginDeviceWrite("Запись параметра "+(c8?"C8":"A8"));
    byte[] result=session.apply(edits,()->disconnecting||closing||!canWrite());
    if(verify)result=session.verifySnapshot(this::line);
    finishChannelWrite(panel,result,active,verify);
   }catch(IOException|RuntimeException error){
    closeLive();
    line("Запись параметра: "+error.getMessage());
    if(error instanceof Protocol.C8WriteFailure&&recoverC8(panel,target,active,(Protocol.C8WriteFailure)error))return;
    runOnUiThread(()->{
     if(closing)return;
     channelWrite=false;
     channelError(panel,error);
    });
   }
  };
  if(active!=null)active.runWrite(work);
  else deviceWorker.execute(work);
 }

 private void applyC8Changes(ChannelPanel panel,DeviceTarget target,byte[] before,ChannelPanel.FastEdit fast){
   if(!fullWriteVerification()){
    writeOutput(panel,target,before,null,fast);
    return;
   }
   runC8Write(panel,target,()->Protocol.applyC8Changes(target.connect(false),before,fast::prepare,
    backupFolder(false),this::line,()->disconnecting||closing));
 }

 private interface C8Write {byte[] run()throws IOException;}
 private void runC8Write(ChannelPanel panel,DeviceTarget target,C8Write operation){
   if(!canWrite()||channelWrite||disconnecting||target!=c8Target)return;
  channelWrite=true;
   writeUnconfirmed=true;
   setPresetControls(false);
  MeterMonitor active=monitor;
  Runnable work=()->{
   boolean started=false;
   try{
    if(liveTarget==target)closeLive();
    beginDeviceWrite("Запись параметра C8");
    started=true;
    byte[] result=operation.run();
    finishChannelWrite(panel,result,active);
   }catch(IOException|RuntimeException error){
    closeLive();
    line("Запись C8: "+error.getMessage());
    if(!started&&(disconnecting||closing)){
     line("Команда C8 не отправлялась: сеанс уже закрывается");
     return;
    }
    if(error instanceof Protocol.C8WriteFailure&&recoverC8(panel,target,active,(Protocol.C8WriteFailure)error))return;
    runOnUiThread(()->{
     channelWrite=false;
     if(!closing)channelError(panel,error);
    });
   }
  };
  if(active!=null)active.runWrite(work);else deviceWorker.execute(work);
 }

 private boolean recoverC8(ChannelPanel panel,DeviceTarget target,MeterMonitor active,Protocol.C8WriteFailure failure){
  if(cancelWrite())return false;
  runOnUiThread(()->{
   if(!closing&&!disconnecting){
    status.setText("Восстанавливаем связь…");
    panel.showReconnecting();
   }
  });
  try{
   Protocol.C8Recovery recovery;
   try{
    recovery=Protocol.recoverC8(target.connect(false),failure,true,this::line,this::cancelWrite);
   }catch(Protocol.C8WriteFailure interruptedAgain){
    line("C8: повтор прервался; перечитываем настройки без отправки команд");
    recovery=Protocol.recoverC8(target.connect(false),interruptedAgain,false,this::line,this::cancelWrite);
   }
   if(recovery.complete){
    finishChannelWrite(panel,recovery.observed,active);
    return true;
   }
   completeDeviceWrite();
   Protocol.C8Recovery result=recovery;
   runOnUiThread(()->{
    if(closing)return;
    writeUnconfirmed=false;
    try{
     if(disconnecting)return;
     settings=result.observed;
     ChannelPanel.FastEdit retry=result.remaining==null?null:edits->edits.reuse(result.remaining);
     String message=retry==null?"Считаны текущие настройки. Проверь значения перед новой правкой."
      :"Считаны текущие настройки. Оставшиеся изменения можно отправить повторно.";
     panel.showRecovered(result.observed,retry,message);
     status.setText(message);
     setPresetControls(true);
    }catch(IOException error){
     channelError(panel,error);
    }finally{
     channelWrite=false;
     if(foreground&&active!=null)active.resume();
    }
   });
   return true;
  }catch(IOException|RuntimeException error){
   failure.addSuppressed(error);
   line("C8: восстановить связь не удалось: "+error.getMessage());
   return false;
  }
 }

 private void finishChannelWrite(ChannelPanel panel,byte[] result,MeterMonitor active)throws IOException{
  finishChannelWrite(panel,result,active,true);
 }

 private void finishChannelWrite(ChannelPanel panel,byte[] result,MeterMonitor active,boolean verified)throws IOException{
  completeDeviceWrite();
  line(verified?"Запись подтверждена обратным чтением":"Процессор подтвердил приём команды (ACK)");
  runOnUiThread(()->{
   if(closing)return;
    writeUnconfirmed=false;
   try{
     if(disconnecting)return;
    panel.showResult(result,verified);
    settings=result;
    status.setText(verified?"Готово · изменение проверено":"Готово · команда принята");
    setPresetControls(true);
   }catch(IOException error){
    channelError(panel,error);
   }finally{
    channelWrite=false;
    if(foreground&&active!=null)active.resume();
   }
  });
 }

 private void closeLive(){
  if(live!=null){try{live.close();}catch(IOException ignored){}}
  live=null;liveTarget=null;
 }

 private Protocol.LiveChannels preferredSession(DeviceTarget target){return preferredSession(target,false);}
 private Protocol.LiveChannels preferredSession(DeviceTarget target,boolean allowC8){
  if(live!=null&&liveTarget==target)return live;
  closeLive();
  if(legacyTarget==target)return null;
  try{
   live=new Protocol.LiveChannels(target.connect(false),this::line,allowC8);
   liveTarget=target;
   return live;
  }catch(IOException error){
   closeLive();
   legacyTarget=target;
   line("Совместимый обмен: "+error.getMessage());
   return null;
  }
 }

 private byte[] readChannels(DeviceTarget target)throws IOException{
  Protocol.LiveChannels session=preferredSession(target);
  return session!=null?session.snapshot():Protocol.download(target.connect(false),this::line);
 }

 private String[] readChannelPresetNames(DeviceTarget target)throws IOException{
  if(live!=null&&liveTarget==target){
   try{return live.presets(this::line);}
   catch(IOException error){closeLive();line("Список пресетов по отдельному соединению: "+error.getMessage());}
  }
  return Protocol.presets(target.connect(false),this::line);
 }

 private Protocol.Connect exclusiveConnection(DeviceTarget target)throws IOException{
  if(closing||disconnecting)throw new IOException("Сеанс завершён");
  closeLive();
  return target.connect(false);
 }

 private void channelError(ChannelPanel panel,Exception error){
  panel.showFailure(error.getMessage());
  stopWrites("Ошибка записи параметра",error);
 }

 private boolean canWrite(){return demo!=null||writableLayout&&!writesBlocked;}
 private boolean cancelWrite(){return closing||disconnecting||!canWrite();}

 // Store this on the device worker before transmission so a killed process
 // cannot make an uncertain write look like a fresh session on restart.
 private void beginDeviceWrite(String operation)throws IOException{
  if(cancelWrite())throw new IOException("Сеанс записи завершён");
  if(demo!=null)return;
  String destination=settingsAddress==null?"": " · "+settingsAddress.getHostAddress();
  if(!getPreferences(MODE_PRIVATE).edit().putString(PENDING_WRITE,operation+destination).commit())
   throw new IOException("Не удалось сохранить отметку о начале записи");
 }

 private void completeDeviceWrite()throws IOException{
  if(demo==null&&!getPreferences(MODE_PRIVATE).edit().remove(PENDING_WRITE).commit())
   throw new IOException("Не удалось сохранить подтверждение записи");
 }

 private void stopWrites(String operation,Exception error){
  if(monitor!=null){monitor.stop();monitor=null;}
  deviceWorker.execute(this::closeLive);
  settings=null;
  presetNames=null;
  setPresetControls(false);
  allowSessionChoice();
  if(demo!=null){
   status.setText("Демо: действие прервано. Обнови настройки демо.");
   return;
  }
  writesBlocked=true;
  writeUnconfirmed=true;
  line("Защита записи: "+operation+" · "+error.getMessage());
  String report=diagnosticReport();
  SharedPreferences.Editor state=getPreferences(MODE_PRIVATE).edit()
   .putBoolean(WRITE_BLOCKED,true).putString(FAILURE_LOG,report).remove(PENDING_WRITE);
  boolean recoverable=error instanceof Protocol.WriteNotSent;
  if(recoverable){
   Protocol.WriteNotSent interrupted=(Protocol.WriteNotSent)error;
   state.putString(C8_RECONNECT_CHECK,reconnectKey(interrupted.serial,interrupted.firmware,interrupted.expected));
  }else state.remove(C8_RECONNECT_CHECK);
  state.apply();
  String message=recoverable?"Последняя команда не отправлена. Подключись снова, чтобы обновить настройки и восстановить управление."
   :"Запись в этом сеансе остановлена. Подключись снова, чтобы считать текущее состояние процессора.";
  status.setText(message);
  boolean copied=false;
  try{
   ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
   if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("Диагностика Kontur Remote",report));copied=true;}
  }catch(RuntimeException clipboardError){line("Буфер обмена: "+clipboardError.getMessage());}
  new android.app.AlertDialog.Builder(this).setTitle("Операция остановлена")
   .setMessage(operation+". "+message+(copied?" Диагностика скопирована.":" Диагностика сохранена в журнале."))
   .setPositiveButton("Понятно",null).show();
 }

 private static String reconnectKey(long serial,String firmware,byte[] settings){
  return serial+":"+firmware+":"+android.util.Base64.encodeToString(settings,android.util.Base64.NO_WRAP);
 }

 private void restoreWritesAfterReconnect(Protocol.ReadSnapshot observed)throws IOException{
  if(!writesBlocked)return;
  SharedPreferences preferences=getPreferences(MODE_PRIVATE);
  String expected=preferences.getString(C8_RECONNECT_CHECK,"");
  if(!expected.isEmpty()){
   boolean matches=observed.c8&&expected.equals(reconnectKey(observed.serial,observed.firmware,observed.data));
   line(matches?"Переподключение C8: снимок совпал с состоянием до неотправленной команды"
    :"Переподключение: считано текущее состояние, оно отличается от ожидавшегося до сбоя");
  }
  if(!preferences.edit().remove(C8_RECONNECT_CHECK).remove(WRITE_BLOCKED).remove(PENDING_WRITE).commit())
   throw new IOException("Не удалось сохранить состояние нового сеанса");
  writesBlocked=false;
  line("Запись восстановлена после ручного подключения: текущие настройки считаны, карта адресов подтверждена");
 }

 private void showPresets(){
  if(presetNames==null||settings==null||viewTarget()==null)return;
  String[] slots=new String[presetNames.length];
  int active=Protocol.activeSlot(settings);
  for(int i=0;i<slots.length;i++){
   String name=presetNames[i];
   slots[i]=(i+1)+" · "+(name==null||name.isEmpty()?"Без имени":name)+(i+1==active?" · Активен":"");
  }
  if(c8Connected){
   new android.app.AlertDialog.Builder(this).setTitle("Пресеты C8")
    .setItems(slots,(dialog,index)->{if(index+1!=active)confirmActivation(index+1);})
    .setNegativeButton("Закрыть",null).show();
   return;
  }
  new android.app.AlertDialog.Builder(this).setTitle(demo==null?"Пресеты процессора":"Пресеты · Демо")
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
   Toast.makeText(this,"Считай настройки процессора повторно перед записью",Toast.LENGTH_LONG).show();
   return;
  }
  byte[] before=settings;
  fileJob(()->{
   byte[][] slots=readPresets(uri);
   if(slots.length!=PresetArchive.SLOT_COUNT)throw new IOException("Выбери KAPA с десятью пресетами");
   return slots;
  },slots->{
   if(settings!=before||presetNames==null){fileError(new IOException("Настройки изменились. Выбери файл ещё раз."));return;}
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
    .setPositiveButton("Восстановить",(dialog,which)->{
     if(settings==before)restoreArchive(slots);
     else fileError(new IOException("Настройки изменились. Выбери файл ещё раз."));
    }).show();
  },this::fileError);
 }

 private void restoreArchive(byte[][] slots){
  byte[] displayed=settings;
  DeviceTarget target=settingsTarget;
  String[] names=presetNames;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null||names==null)return;
  File backups=backupFolder(demo!=null);
  setPresetControls(false);
  status.setText("Восстановление пресетов…");
  deviceWorker.execute(()->{
   java.util.List<Integer> confirmed=new java.util.ArrayList<>();
   int current=0;
   try{
    Protocol.Connect connect=exclusiveConnection(target);
    int active=Protocol.activeSlot(displayed);
    for(int slot=2;slot<=slots.length;slot++){
     if(slot==active)continue;
     current=slot;
     Snapshot.requireCompatiblePreset(displayed,slots[slot-1]);
     Snapshot.requireSafePreset(slots[slot-1]);
    }
    beginDeviceWrite("Импорт архива пресетов");
    for(int slot=2;slot<=slots.length;slot++){
     if(slot==active)continue;
     if(closing||disconnecting)throw new IOException("Импорт прерван перед записью следующего слота");
     final int progress=slot;
     current=slot;
     runOnUiThread(()->{if(!closing)status.setText("Проверка и запись слота "+progress+"…");});
     Protocol.restorePreset(connect,displayed,slot,names[slot-1],slots[slot-1],backups,this::line,this::cancelWrite);
     confirmed.add(slot);
    }
    String[] updated=Protocol.presets(connect,this::line);
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing)return;
     presetNames=updated;
     setPresetControls(true);
     status.setText("Проверены слоты "+confirmed);
    });
   }catch(IOException|RuntimeException error){
    int failed=current;
    line("Импорт KAPA: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     stopWrites("Импорт остановлен на слоте "+failed+". Подтверждены "+(confirmed.isEmpty()?"ни одного":confirmed),error);
    });
   }
  });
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
   Toast.makeText(this,"Считай настройки процессора повторно перед записью",Toast.LENGTH_LONG).show();
   return;
  }
  byte[] before=settings;
  fileJob(()->readPresets(uri),presets->{
   if(settings!=before){fileError(new IOException("Настройки изменились. Выбери файл ещё раз."));return;}
   if(presets.length==1){confirmRestore(slot,presets[0],before);return;}
   String[] names=new String[presets.length];
   for(int i=0;i<names.length;i++)names[i]=(i+1)+" · "+Snapshot.name(presets[i],2,32);
   new android.app.AlertDialog.Builder(this).setTitle("Пресет из файла")
    .setItems(names,(dialog,which)->confirmRestore(slot,presets[which],before)).setNegativeButton("Отмена",null).show();
  },this::fileError);
 }

 private void confirmRestore(int slot,byte[] preset,byte[] before){
  boolean active=slot==0;
  new android.app.AlertDialog.Builder(this).setTitle(active?"Применить файл к активным настройкам?":"Перезаписать слот "+slot+"?")
   .setMessage(Snapshot.name(preset,2,32)+(active?"\nНастройки звука изменятся сразу. Прежние настройки будут сохранены в ASW."
    :"\nТекущее содержимое слота будет сохранено в резервную копию ASW."))
   .setNegativeButton("Отмена",null).setPositiveButton("Перезаписать",(dialog,which)->{
    if(settings==before)restorePreset(slot,preset);
    else fileError(new IOException("Настройки изменились. Выбери файл ещё раз."));
   }).show();
 }

 private void restorePreset(int slot,byte[] preset){
  byte[] displayed=settings;
  DeviceTarget target=settingsTarget;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null||presetNames==null)return;
  if(slot<0||slot>presetNames.length)return;
  File backups=backupFolder(demo!=null);
  String previousName=slot==0?null:presetNames[slot-1];
  setPresetControls(false);
  status.setText(slot==0?"Применение активных настроек…":"Запись пресета "+slot+"…");
  deviceWorker.execute(()->{
   try{
    Protocol.Connect connect=exclusiveConnection(target);
    beginDeviceWrite("Запись пресета "+slot);
    byte[] active=slot==0?Protocol.restoreActivePreset(connect,displayed,preset,backups,this::line,this::cancelWrite):displayed;
    if(slot!=0)Protocol.restorePreset(connect,displayed,slot,previousName,preset,backups,this::line,this::cancelWrite);
    String[] updated=Protocol.presets(connect,this::line);
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing)return;
     presetNames=updated;
     settings=active;
     if(slot==0)mixerMemory.clear();
     setPresetControls(true);
     status.setText(slot==0?"Активные настройки проверены чтением":"Слот "+slot+" записан и проверен чтением");
    });
   }catch(IOException|RuntimeException error){
    line("Запись пресета: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     stopWrites("Запись пресета не подтверждена",error);
    });
   }
  });
 }

 private void showPresetBackups(){
  File[] files=backupFolder(demo!=null).listFiles((dir,name)->(name.startsWith("Kontur-slot-")||name.startsWith("Kontur-active-")
   ||name.startsWith("KonturA8-slot-")||name.startsWith("KonturA8-active-"))&&name.endsWith(".asw"));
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
    demoFileToSave=demo!=null;
    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,demoFileToSave?"Demo-"+backupToSave:backupToSave),SAVE_PRESET_BACKUP);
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
  DeviceTarget target=settingsTarget;
  String[] names=presetNames;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null||names==null)return;
  if(slot<1||slot>names.length)return;
  setPresetControls(false);
  status.setText("Переименование пресета…");
  deviceWorker.execute(()->{
   try{
    beginDeviceWrite("Переименование пресета "+slot);
    String[] updated=Protocol.renamePreset(exclusiveConnection(target),displayed,names,slot,name,this::line,this::cancelWrite);
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing)return;
     presetNames=updated;
     setPresetControls(true);
     status.setText("Название пресета "+slot+" сохранено");
    });
   }catch(IOException|RuntimeException error){
    line("Пресеты: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     stopWrites("Переименование пресета не подтверждено",error);
    });
   }
  });
 }

 private void exportPresets(){
  byte[] displayed=settings;
  DeviceTarget target=settingsTarget;
  setPresetControls(false);
  status.setText("Чтение 10 пресетов…");
  deviceWorker.execute(()->{
   try{
    byte[] archive=Protocol.exportPresets(exclusiveConnection(target),displayed,this::line);
    runOnUiThread(()->{
     if(closing)return;
     kapaToSave=archive;
     status.setText("Выбери файл для сохранения KAPA");
     startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
      .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,demo==null?"Kontur.kapa":"Kontur_Demo.kapa"),SAVE_KAPA);
    });
   }catch(IOException error){
    line("Экспорт KAPA: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;presetNames=null;
     setPresetControls(false);allowSessionChoice();
     status.setText("Экспорт пресетов прерван. Считай настройки заново.");
    });
   }
  });
 }

 private void setPresetControls(boolean enabled){
  firmwareLabel.setText("Контур "+(c8Connected?"C8":"A8")+" · ПО "+firmware);
  firmwareLabel.setVisibility(firmware.isEmpty()||demo!=null?View.GONE:View.VISIBLE);
  read.setEnabled(enabled);demoMode.setEnabled(enabled);showSettings.setEnabled(enabled);showLevels.setEnabled(enabled);showVolume.setEnabled(enabled);
  showPresets.setEnabled(enabled&&canWrite()&&presetNames!=null);save.setEnabled(enabled);compareFile.setEnabled(enabled&&!c8Connected);
   if(enabled&&!canWrite())status.setText(writesBlocked?"Запись остановлена · подключись снова"
    :"Только чтение · запись для этой карты адресов не проверена");
  refreshHome();
 }

 private void allowSessionChoice(){read.setEnabled(true);demoMode.setEnabled(true);}

 private File backupFolder(boolean preview){return preview?getDir("konturDemo",MODE_PRIVATE):getFilesDir();}

 private void switchPreset(int slot){
  byte[] displayed=settings;
  DeviceTarget target=viewTarget();
  boolean c8=c8Connected;
  if(!canWrite()||!read.isEnabled()||displayed==null||target==null)return;
  setPresetControls(false);
  status.setText("Переключение пресета…");
  deviceWorker.execute(()->{
   try{
    beginDeviceWrite("Активация пресета "+slot);
    byte[] result=Protocol.switchPreset(exclusiveConnection(target),displayed,slot,c8,this::line,this::cancelWrite);
    completeDeviceWrite();
    runOnUiThread(()->{
     if(closing)return;
     settings=result;
     status.setText("Активен пресет "+slot);
     setPresetControls(true);
    });
   }catch(IOException|RuntimeException error){
    line("Пресет: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     stopWrites("Переключение пресета не подтверждено",error);
    });
   }
  });
 }
 private Network selectWifiNetwork(ConnectivityManager cm,InetAddress target,boolean quiet)throws IOException{
  Network best=null,onlyWifi=null;int wifiCount=0,bestPrefix=-1;boolean ambiguous=false;
  for(Network n:cm.getAllNetworks()){
   NetworkCapabilities caps=cm.getNetworkCapabilities(n);
   if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
   wifiCount++;onlyWifi=n;
   LinkProperties lp=cm.getLinkProperties(n);
   if(lp==null){if(!quiet)line("Wi-Fi "+n+": параметры маршрутизации недоступны");continue;}
   if(!quiet)line("Wi-Fi "+n+" · интерфейс "+lp.getInterfaceName()+" · адреса "+lp.getLinkAddresses()+" · маршруты "+lp.getRoutes());
   for(RouteInfo route:lp.getRoutes()){
    int prefix=route.getDestination().getPrefixLength();
    if(prefix<=0||!route.matches(target))continue;
    if(prefix>bestPrefix){best=n;bestPrefix=prefix;ambiguous=false;}
    else if(prefix==bestPrefix&&best!=n)ambiguous=true;
   }
  }
  if(best!=null&&!ambiguous){if(!quiet)line("Выбрана Wi-Fi сеть с наиболее точным маршрутом к DSP: "+best+" (/ "+bestPrefix+")");return best;}
  if(ambiguous)throw new IOException("Несколько Wi-Fi сетей имеют одинаковый маршрут к "+target.getHostAddress()+". Отключи лишнюю Wi-Fi сеть.");
  if(wifiCount==1){if(!quiet)line("Предупреждение: точный маршрут не найден; используется единственная Wi-Fi сеть.");return onlyWifi;}
  if(wifiCount==0)throw new IOException("Wi-Fi не подключён. Подключись к точке доступа Контур.");
  throw new IOException("Не удалось выбрать Wi-Fi сеть для "+target.getHostAddress()+". Подключись к Контур и отключи другие Wi-Fi сети.");
 }
 private Protocol.Connect connection(InetAddress target)throws IOException{return connection(target,false);}
 private Protocol.Connect connection(InetAddress target,boolean meters)throws IOException{
    ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
    final Network network=selectWifiNetwork(cm,target,meters);
    if(!meters)line("Для соединений с DSP выбрана сеть "+network);
    return ()->{
     if(!meters)line("TCP: подключение к "+target.getHostAddress()+":7001");
     Socket s=network.getSocketFactory().createSocket();
     try{s.setTcpNoDelay(true);s.connect(new InetSocketAddress(target,7001),meters?700:Protocol.TCP_CONNECT_TIMEOUT_MS);if(!meters)line("TCP: соединение с "+target.getHostAddress()+":7001 установлено");return exchangeTrace==null?s:exchangeTrace.attach(s);}
     catch(IOException e){if(!meters)line("TCP: соединение не установлено: "+e.getClass().getSimpleName()+": "+e.getMessage());try{s.close();}catch(IOException ignored){}throw e;}
    };
 }

 private void enterDemo(){
  demo=new DemoDevice();
  firmware="";
  mixerMemory.clear();
  settingsAddress=null;
  DemoDevice local=demo;
  c8Connected=false;
  c8Target=null;
  settingsTarget=meters->local::open;
  settings=null;
  presetNames=null;
  original.setEnabled(false);
  clearJournal();
  line("Демо-режим: сетевые этапы в журнале имитируются локально");
  loadDemo();
 }

 private void loadDemo(){
  DeviceTarget target=settingsTarget;
  setPresetControls(false);
  status.setText("Загружаем тестовые каналы…");
  deviceWorker.execute(()->{
   try{
    closeLive();
    legacyTarget=null;
    byte[] result=readChannels(target);
    String[] names=readChannelPresetNames(target);
    File folder=backupFolder(true);
    boolean canExportOriginal=false;
    try{
     Backup.preserveRead(folder,result);
     Backup.load(folder);
     canExportOriginal=true;
    }catch(IOException error){line("Исходный снимок демо: "+error.getMessage());}
    boolean originalAvailable=canExportOriginal;
    runOnUiThread(()->{
     if(closing)return;
     settings=result;
     presetNames=names;
     original.setEnabled(originalAvailable);
     status.setText("Можно пробовать настройки и следить за уровнем тестового сигнала.");
     setPresetControls(true);
    });
   }catch(IOException error){
    line("Чтение демо: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     status.setText("Не удалось загрузить тестовые каналы.");
     allowSessionChoice();
    });
   }
  });
 }

 private void exitDemo(){
  deviceWorker.execute(this::closeLive);
  demo=null;
  mixerMemory.clear();
  settingsAddress=null;
  settingsTarget=null;
  settings=null;
  presetNames=null;
  clearJournal();
  original.setEnabled(false);
  try{Backup.load(getFilesDir());original.setEnabled(true);}catch(IOException ignored){}
  status.setText("Телефон и процессор должны быть в одной Wi‑Fi сети.");
  setPresetControls(false);
  allowSessionChoice();
 }

 private void start(){
   if(disconnecting)return;
   writeUnconfirmed=false;
  String host=ip;
  final InetAddress target;
  try{target=Ipv4Address.parse(host);}catch(IOException invalid){status.setText(invalid.getMessage());return;}
  if(!target.equals(settingsAddress))mixerMemory.clear();
  DeviceTarget device=meters->connection(target,meters);
  getPreferences(MODE_PRIVATE).edit().putString("address",host).apply();
  settings=null;presetNames=null;settingsTarget=null;c8Target=null;settingsAddress=null;c8Connected=false;writableLayout=false;firmware="";clearJournal();setPresetControls(false);
  connecting.setVisibility(View.VISIBLE);status.setText("Подключаемся к Контуру…");
  deviceWorker.execute(()->{
   boolean presetsAvailable=false;
   String[] names=null;
   try{
    line("========== НОВОЕ ЧТЕНИЕ КОНТУР ==========");
    line("Цель: "+host+":7001; тайм-аут TCP "+Protocol.TCP_CONNECT_TIMEOUT_MS+" мс");
    closeLive();
    legacyTarget=null;
    runOnUiThread(()->{if(!closing)status.setText("Считывание настроек…");});
    Protocol.LiveChannels session=preferredSession(device,true);
    Protocol.ReadSnapshot observed=session==null?Protocol.downloadForDisplay(device.connect(false),this::line)
     :new Protocol.ReadSnapshot(session.snapshot(),session.isC8(),session.firmware(),session.serial());
    byte[] result=observed.data;
    try{Snapshot.channels(result);}
    catch(IOException unknownLayout){
     closeLive();
     runOnUiThread(()->{
      if(closing)return;
      connecting.setVisibility(View.GONE);
      stopWrites("Структура настроек "+(observed.c8?"C8":"A8")+" не распознана",unknownLayout);
     });
     return;
    }
    boolean knownMap;
    try{Snapshot.requireWritableMap(result,observed.c8);knownMap=true;}
    catch(IOException error){knownMap=false;line("Только чтение: "+error.getMessage());}
    final boolean allowWrites=knownMap;
    if(allowWrites)restoreWritesAfterReconnect(observed);
    if(observed.c8){
     String[] readNames=null;
     try{readNames=session!=null?session.presets(this::line):Protocol.readC8PresetNames(device.connect(false),this::line);}
     catch(IOException error){closeLive();line("Список пресетов C8: "+error.getMessage());}
     final String[] c8Names=readNames;
     runOnUiThread(()->{
      if(closing)return;
      c8Connected=true;writableLayout=allowWrites;settings=result;settingsAddress=target;c8Target=device;presetNames=c8Names;firmware=observed.firmware;deviceSerial=observed.serial;
      connecting.setVisibility(View.GONE);status.setText("C8 подключён · настройки считаны");setPresetControls(true);
     });
     return;
    }
    line("Основные настройки считаны: "+result.length+" байт");
    File folder=getFilesDir();
    byte[] initial=null;
    try{initial=Backup.preserveRead(folder,result);line("Исходный снимок доступен; SHA-256 "+Protocol.hash(initial));}
    catch(IOException backupError){line("Исходный снимок недоступен для сравнения: "+backupError.getMessage());}
    if(initial!=null){
     int differences=0;for(int i=0;i<result.length;i++)if(result[i]!=initial[i])differences++;
     line("Сравнение с исходным снимком: отличий "+differences+" байт");
    }else line("Сравнение с исходным снимком пропущено");
    line("========== ЧТЕНИЕ СПИСКА ПРЕСЕТОВ ==========");
    try{
     names=readChannelPresetNames(device);presetsAvailable=true;
     line("СПИСОК ПРЕСЕТОВ ДОСТУПЕН: получено "+names.length+" названий");
     for(int i=0;i<names.length;i++)line("Слот "+(i+1)+": "+names[i]);
    }catch(IOException e){
     line("ИТОГ: ОСНОВНЫЕ НАСТРОЙКИ ДОСТУПНЫ, НО СПИСОК ПРЕСЕТОВ НЕДОСТУПЕН: "+e.getClass().getSimpleName()+": "+e.getMessage());
    }
    try{line(Snapshot.describe(result));if(initial!=null)line(Snapshot.compare(initial,result));}
    catch(IOException unknown){line("Декодирование части настроек недоступно: "+unknown.getMessage());}
    final boolean presetResult=presetsAvailable;
    final boolean backupAvailable=initial!=null;
    final String[] presetResultNames=names;
    runOnUiThread(()->{if(closing)return;writableLayout=allowWrites;settings=result;settingsAddress=target;settingsTarget=device;presetNames=presetResultNames;firmware=observed.firmware;deviceSerial=observed.serial;connecting.setVisibility(View.GONE);status.setText(presetResult?"Настройки считаны. Можно менять звук.":"Каналы доступны. Список пресетов не считан.");original.setEnabled(backupAvailable);setPresetControls(true);});
    line("========== ИТОГ: ЧТЕНИЕ НАСТРОЕК УСПЕШНО ==========");
   }catch(Exception e){
     closeLive();
    String message=e.getClass().getSimpleName()+": "+(e.getMessage()==null?"без дополнительной информации":e.getMessage());
    line("========== ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ ==========");
    line(message);
     runOnUiThread(()->{if(!closing){
      connecting.setVisibility(View.GONE);
      String detail=e.getMessage();
      if(detail!=null&&detail.contains(" Ответ:"))detail=detail.substring(0,detail.indexOf(" Ответ:"));
      status.setText("Настройки недоступны: "+(detail==null?e.getClass().getSimpleName():detail));allowSessionChoice();
     }});
   }
  });
 }
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  android.net.Uri uri=result==RESULT_OK&&data!=null?data.getData():null;
  if(request==OPEN_PRESET){
   int slot=restoreSlot;
   restoreSlot=-1;
   if(uri!=null&&slot>=0)choosePresetFromFile(slot,uri);
   return;
  }
  if(request==SAVE_KAPA){
   byte[] archive=kapaToSave;kapaToSave=null;
   if(uri!=null&&archive!=null)saveBytes(uri,archive,()->toast("Экспортировано 10 пресетов"));
   else status.setText("Сохранение KAPA отменено");
   setPresetControls(settings!=null);allowSessionChoice();
   return;
  }
  if(request==SAVE_LOG){
   String journal=logToSave;logToSave=null;
   if(uri!=null&&journal!=null)saveBytes(uri,journal.getBytes(java.nio.charset.StandardCharsets.UTF_8),()->toast("Журнал сохранён"));
   return;
  }
  if(request==SAVE_FULL_LOG){
   if(uri!=null&&exchangeTrace!=null){
    String report=diagnosticHeader();
    fileJob(()->{
     try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
      if(out==null)throw new IOException("Не удалось открыть файл");
      exchangeTrace.export(out,report);
     }
     return null;
    },saved->toast("Полный отчёт сохранён"),this::fileError);
   }
   return;
  }
  if(request==SAVE_PRESET_BACKUP){
   String name=backupToSave;backupToSave=null;
   if(uri!=null&&name!=null){
    File source=new File(backupFolder(demoFileToSave),name);
    fileJob(()->{
     try(InputStream input=new FileInputStream(source);OutputStream out=getContentResolver().openOutputStream(uri)){
      if(out==null)throw new IOException("Не удалось открыть файл");
      byte[] buffer=new byte[4096];
      for(int n;(n=input.read(buffer))!=-1;)out.write(buffer,0,n);
     }
     return null;
    },unused->toast("Резервная копия сохранена"),this::fileError);
   }
   return;
  }
  if(uri==null)return;
  switch(request){
   case OPEN_KAPA_BATCH:confirmArchiveRestore(uri);break;
   case OPEN_BIN:
    fileJob(()->{
     try(InputStream input=getContentResolver().openInputStream(uri)){
      if(input==null)throw new IOException("Не удалось открыть файл");
      return PresetArchive.read(input);
     }
    },records->{
     if(records.length==1){showSnapshot(records[0],"Настройки из файла",null);return;}
     String[] presets=new String[records.length];
     for(int i=0;i<records.length;i++)presets[i]=(i+1)+" · "+Snapshot.name(records[i],2,32);
     new android.app.AlertDialog.Builder(this).setTitle("Пресеты из KAPA")
      .setItems(presets,(dialog,slot)->showSnapshot(records[slot],"Настройки из файла",null)).show();
    },this::fileError);
    break;
   case ORIGINAL:
    File folder=backupFolder(demoFileToSave);
    fileJob(()->{
     byte[] initial=Backup.load(folder);
     try(OutputStream out=getContentResolver().openOutputStream(uri)){
      if(out==null)throw new IOException("Не удалось открыть файл");
      Backup.export(out,initial);
     }
     return null;
    },unused->toast("Исходный ZIP сохранён"),this::fileError);
    break;
   case COMPARE:
    byte[] snapshot=settings;
    if(snapshot==null){toast("Сначала считай настройки процессора");return;}
    fileJob(()->{
     try(InputStream in=getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
      if(in==null)throw new IOException("Не удалось открыть BIN-файл");
      byte[] buffer=new byte[4096];
      for(int n;(n=in.read(buffer))!=-1;){
       if(out.size()+n>Protocol.SIZE)throw new IOException("Файл больше "+Protocol.SIZE+" байт");
       out.write(buffer,0,n);
      }
      return Snapshot.compare(out.toByteArray(),snapshot);
     }
    },difference->{
     line("Сравнение внешнего BIN с текущим");
     line(difference);
     toast("Сравнение добавлено в журнал");
    },this::fileError);
    break;
   case SAVE:
    if(settings!=null)saveBytes(uri,settings,()->toast("BIN сохранён"));
    break;
  }
 }
 private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
 @Override protected void onStart(){
  super.onStart();foreground=true;
  if(monitor!=null&&!channelWrite)monitor.resume();
 }
 @Override protected void onStop(){
  foreground=false;
  if(monitor!=null)monitor.pause();
  super.onStop();
 }
 @Override protected void onDestroy(){
  closing=true;
  if(monitor!=null){monitor.stop();monitor=null;}
  deviceWorker.execute(()->{
   closeLive();
   if(exchangeTrace!=null)exchangeTrace.close();
  });
  deviceWorker.shutdown();
  fileWorker.shutdown();
  super.onDestroy();
 }
}

