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
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledFuture;
import android.view.Gravity;
import android.view.View;
import static local.kontur.remote.FriendlyUi.*;

public class MainActivity extends Activity {
 private static final int SAVE=41, ORIGINAL=42, COMPARE=43, OPEN_BIN=46, SAVE_LOG=47, SAVE_KAPA=48, OPEN_PRESET=49, SAVE_PRESET_BACKUP=50, OPEN_KAPA_BATCH=51;
 private String ip;
 private InetAddress settingsTarget;
 private String logToSave;
 private byte[] kapaToSave;
 private int restoreSlot=-1;
 private String backupToSave;
 private TextView status,homeTitle,activePreset;
 private ProgressBar connecting;
 private LinearLayout homeActions,firstConnection;
 private final StringBuilder journal=new StringBuilder();
 private static final int JOURNAL_LIMIT=100000;

 private final ScheduledThreadPoolExecutor deviceWorker=new ScheduledThreadPoolExecutor(1);
 private interface MeterUpdates {void update(Protocol.MeterReading sample);}
 private MeterMonitor monitor;
 private boolean foreground=true, channelWrite;
 private Button showLevels;
 private Button read,save,original,compareFile,showSettings,showPresets;
 private byte[] settings;
 private String[] presetNames;
 private volatile boolean closing;
 public void onCreate(Bundle state){
  super.onCreate(state);
  deviceWorker.setRemoveOnCancelPolicy(true);
  if(state!=null){logToSave=state.getString("logToSave");kapaToSave=state.getByteArray("kapaToSave");restoreSlot=state.getInt("restoreSlot",-1);backupToSave=state.getString("backupToSave");}
  LinearLayout root=FriendlyUi.column(this);
  root.setPadding(dp(20),dp(14),dp(20),dp(20));
  root.setBackgroundColor(PAPER);
  root.setFocusableInTouchMode(true);
  ScrollView scroll=new ScrollView(this);
  scroll.setBackgroundColor(PAPER);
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
  TextView brand=homeLabel("Kontur Remote",21,INK);
  header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
  Button options=homeButton("Ещё",false);
  options.setContentDescription("Ещё: файлы и диагностика");
  header.addView(options,new LinearLayout.LayoutParams(-2,dp(48)));
  root.addView(header);

  LinearLayout device=homeSection(root,"");
  device.setPadding(dp(18),dp(16),dp(18),dp(16));
  device.setBackground(FriendlyUi.surface(this,TEAL_SOFT,24,0xffd0e8d9));
  homeTitle=homeLabel("Подключи свой A8",29,INK);
  device.addView(homeTitle);
  activePreset=homeLabel("",15,TEAL);
  activePreset.setPadding(0,dp(3),0,0);
  device.addView(activePreset);
  status=homeLabel("Телефон и процессор должны быть в одной Wi‑Fi сети.",15,MUTED);
  status.setPadding(0,dp(6),0,dp(12));
  status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  device.addView(status);
  connecting=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
  connecting.setIndeterminate(true);
  connecting.setVisibility(View.GONE);
  connecting.setContentDescription("Чтение настроек A8");
  device.addView(connecting,new LinearLayout.LayoutParams(-1,dp(6)));

  firstConnection=FriendlyUi.column(this);
  Button wifi=homeButton("Открыть настройки Wi‑Fi",false);
  FriendlyUi.colorButton(wifi,WHITE,TEAL,14);
  wifi.setOnClickListener(v->{
   try{startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));}
   catch(ActivityNotFoundException error){Toast.makeText(this,"Открой Wi‑Fi в настройках телефона",Toast.LENGTH_SHORT).show();}
  });
  firstConnection.addView(wifi,new LinearLayout.LayoutParams(-1,-2));
  device.addView(firstConnection);
  ip=getPreferences(MODE_PRIVATE).getString("address","192.168.1.10");

  read=homeButton("Подключиться к A8",true);
  addHomeAction(device,read);
  read.setOnClickListener(v->start());

  homeActions=homeSection(root,"Настройка звука");
  TextView description=homeLabel("Выбери канал, чтобы настроить усиление, эквалайзер и срезы.",15,MUTED);
  description.setPadding(0,dp(3),0,dp(8));
  homeActions.addView(description);
  showSettings=homeButton("Настроить каналы  ›",true);
  addHomeAction(homeActions,showSettings);
  LinearLayout secondary=new LinearLayout(this);
  LinearLayout.LayoutParams pair=new LinearLayout.LayoutParams(-1,-2);
  pair.topMargin=dp(10);
  homeActions.addView(secondary,pair);
  showLevels=homeButton("Уровни сигнала",false);
  showPresets=homeButton("Пресеты",false);
  showPresets.setContentDescription("Пресеты: сохранённые настройки звука");
  LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-1,1);
  left.setMarginEnd(dp(6));
  secondary.addView(showLevels,left);
  LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);
  right.setMarginStart(dp(6));
  secondary.addView(showPresets,right);
  for(Button action:new Button[]{showSettings,showLevels,showPresets})action.setEnabled(false);
  showSettings.setOnClickListener(v->showSettings());
  showLevels.setOnClickListener(v->showLevels());
  showPresets.setOnClickListener(v->showPresets());

  // These actions appear in the overflow menu and keep their enabled state during I/O.
  save=homeButton("Экспорт текущего BIN",false);
  original=homeButton("Экспорт исходного ZIP",false);
  compareFile=homeButton("Сравнить с текущим снимком",false);
  for(Button action:new Button[]{save,original,compareFile})action.setEnabled(false);
  save.setOnClickListener(v->createFile("application/octet-stream","KonturA8_settings.bin",SAVE));
  original.setOnClickListener(v->createFile("application/zip","KonturA8_ORIGINAL.zip",ORIGINAL));
  compareFile.setOnClickListener(v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
   .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),COMPARE));
  try{Backup.load(getFilesDir());original.setEnabled(true);}catch(IOException ignored){}
  options.setOnClickListener(v->showTools(options));
  refreshHome();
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
  homeTitle.setText(ready?"Твой звук A8":"Подключи свой A8");
  firstConnection.setVisibility(ready?View.GONE:View.VISIBLE);
  activePreset.setVisibility(ready?View.VISIBLE:View.GONE);
  homeActions.setVisibility(ready?View.VISIBLE:View.GONE);
  read.setText(ready?"Обновить настройки":"Подключиться к A8");
  FriendlyUi.colorButton(read,ready?WHITE:TEAL,ready?TEAL:WHITE,14);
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
  form.addView(homeLabel("По умолчанию используется 192.168.1.10. Измени адрес, если он другой у твоего A8.",14,MUTED));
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

 private void showTools(android.view.View anchor){
  PopupMenu menu=new PopupMenu(this,anchor);
  String[] labels={"Открыть BIN / ASW / KAPA","Экспорт текущего BIN","Экспорт исходного ZIP",
   "Сравнить с текущим снимком","Резервные копии","Журнал диагностики","Адрес процессора"};
  for(int i=0;i<labels.length;i++)menu.getMenu().add(0,i,i,labels[i]);
  menu.getMenu().findItem(1).setEnabled(save.isEnabled());
  menu.getMenu().findItem(2).setEnabled(original.isEnabled());
  menu.getMenu().findItem(3).setEnabled(compareFile.isEnabled());
  menu.setOnMenuItemClickListener(item->{
   switch(item.getItemId()){
    case 0:startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN_BIN);break;
    case 1:save.performClick();break;
    case 2:original.performClick();break;
    case 3:compareFile.performClick();break;
    case 4:showPresetBackups();break;
    case 5:showJournal();break;
    case 6:showAddress();break;
    default:return false;
   }
   return true;
  });
  menu.show();
 }

 private void showJournal(){
  TextView text=homeLabel(journalText(),12,MUTED);
  text.setTypeface(android.graphics.Typeface.MONOSPACE);
  text.setTextIsSelectable(true);
  text.setPadding(dp(18),dp(10),dp(18),dp(10));
  ScrollView scroll=new ScrollView(this);scroll.addView(text);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Журнал диагностики").setView(scroll)
   .setPositiveButton("Сохранить TXT",(d,w)->{
    logToSave=journalText();
    createFile("text/plain","KonturRemote-log.txt",SAVE_LOG);
   }).setNeutralButton("Копировать",null).setNegativeButton("Закрыть",null).create();
  dialog.setOnShowListener(v->dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(button->{
   ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
   clipboard.setPrimaryClip(ClipData.newPlainText("Kontur Remote",journalText()));
   Toast.makeText(this,"Журнал скопирован",Toast.LENGTH_SHORT).show();
  }));
  dialog.show();
 }

 private int dp(int size){return FriendlyUi.dp(this,size);}

 private LinearLayout homeSection(LinearLayout root,String label){
  LinearLayout section=new LinearLayout(this);
  section.setOrientation(LinearLayout.VERTICAL);
  section.setPadding(dp(16),dp(14),dp(16),dp(16));
  section.setBackground(FriendlyUi.surface(this,WHITE,22,LINE));
  LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);
  size.topMargin=dp(14);
  root.addView(section,size);
  if(!label.isEmpty())section.addView(homeLabel(label,20,INK));
  return section;
 }

 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  state.putString("logToSave",logToSave);
  state.putByteArray("kapaToSave",kapaToSave);
  state.putInt("restoreSlot",restoreSlot);
  state.putString("backupToSave",backupToSave);
 }
 private synchronized String journalText(){return journal.toString();}
 private synchronized void clearJournal(){journal.setLength(0);}
 private synchronized void line(String entry){
  String stamp=new SimpleDateFormat("HH:mm:ss.SSS",Locale.getDefault()).format(new Date());
  journal.append(stamp).append("  ").append(entry).append('\n');
  if(journal.length()>JOURNAL_LIMIT){
   int boundary=journal.indexOf("\n",journal.length()-JOURNAL_LIMIT);
   journal.delete(0,boundary<0?journal.length()-JOURNAL_LIMIT:boundary+1);
  }
 }

 private void showSettings(){
  if(settings!=null)showSnapshot(settings,"Настройка звука",settingsTarget);
 }

 private android.app.Dialog fullScreen(LinearLayout layout){
  android.app.Dialog screen=new android.app.Dialog(this,android.R.style.Theme_Material_Light_NoActionBar);
  layout.setOrientation(LinearLayout.VERTICAL);
  layout.setBackgroundColor(PAPER);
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
   screen.getWindow().setStatusBarColor(PAPER);
   screen.getWindow().setNavigationBarColor(0xff17352b);
   View decor=screen.getWindow().getDecorView();
   decor.setSystemUiVisibility(decor.getSystemUiVisibility()|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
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
  TextView heading=homeLabel(title,20,INK);
  heading.setGravity(android.view.Gravity.END|android.view.Gravity.CENTER_VERTICAL);
  heading.setPadding(dp(12),0,dp(4),0);
  toolbar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
  layout.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));
 }

 private void showSnapshot(byte[] snapshot,String title,InetAddress target){
  try{
   Snapshot.Channel[] channels=Snapshot.channels(snapshot);
   LinearLayout layout=new LinearLayout(this);
   android.app.Dialog screen=fullScreen(layout);
   addToolbar(layout,screen,title);
   ChannelPanel panel=new ChannelPanel(this,snapshot,channels,target==null?null:
    (view,operation)->writeOutput(view,target,operation));
   layout.addView(panel,new LinearLayout.LayoutParams(-1,0,1));
   showFullScreen(screen);
   if(target!=null)attachMeters(screen,target,panel::showReading);
  }catch(IOException error){
   Toast.makeText(this,"Не удалось разобрать снимок: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private void showLevels(){
  if(settings==null||settingsTarget==null)return;
  try{
   Snapshot.Channel[] channels=Snapshot.channels(settings);
   LinearLayout layout=new LinearLayout(this);
   android.app.Dialog screen=fullScreen(layout);
   addToolbar(layout,screen,"Уровни A8");
   ScrollView scroll=new ScrollView(this);
   LinearLayout body=new LinearLayout(this);
   body.setOrientation(LinearLayout.VERTICAL);
   body.setPadding(dp(16),0,dp(16),dp(20));
   TextView state=homeLabel("Получение данных…",14,MUTED);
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
   attachMeters(screen,settingsTarget,reading->{
    state.setText(reading==null?"Нет свежих данных с A8":"Уровень RMS · dBu");
    for(int i=0;i<bars.length;i++)bars[i].update(reading,i);
   });
  }catch(IOException error){
   Toast.makeText(this,"Не удалось открыть индикаторы: "+error.getMessage(),Toast.LENGTH_LONG).show();
  }
 }

 private void attachMeters(android.app.Dialog screen,InetAddress target,MeterUpdates updates){
  if(monitor!=null)monitor.stop();
  MeterMonitor active=new MeterMonitor(target,updates);
  monitor=active;
  screen.setOnDismissListener(dialog->{
   if(monitor==active)monitor=null;
   active.stop();
  });
 }

 private final class MeterMonitor {
  private final ScheduledFuture<?> ticks;
  private final InetAddress target;
  private final MeterUpdates updates;
  private Protocol.MeterSession session;
  private long nextAttempt;
  private volatile boolean paused,stopped;
  private boolean unavailable;

  MeterMonitor(InetAddress target,MeterUpdates updates){
   this.target=target;this.updates=updates;
   ticks=deviceWorker.scheduleWithFixedDelay(this::poll,0,350,TimeUnit.MILLISECONDS);
  }

  private void poll(){
   if(paused||stopped||android.os.SystemClock.elapsedRealtime()<nextAttempt)return;
   try{
    if(session==null)session=new Protocol.MeterSession(connection(target,true));
    Protocol.MeterReading reading=session.poll();
    unavailable=false;
    publish(reading);
   }catch(IOException|RuntimeException error){
    disconnect();
    nextAttempt=android.os.SystemClock.elapsedRealtime()+1800;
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
   updates.update(null);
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
   ticks.cancel(false);
   deviceWorker.execute(this::disconnect);
  }
 }

 private void writeOutput(ChannelPanel panel,InetAddress target,ChannelPanel.Operation operation){
  if(channelWrite)return;
  channelWrite=true;
  setPresetControls(false);
  status.setText("Запись параметра…");
  MeterMonitor active=monitor;
  Runnable work=()->{
   try{
    byte[] result=operation.write(connection(target),this::line);
    runOnUiThread(()->{
     if(closing)return;
     try{
      panel.showResult(result);
      settings=result;
      status.setText("Готово · изменение проверено");
      setPresetControls(true);
     }catch(IOException error){
      channelError(panel,error);
     }finally{
      channelWrite=false;
      if(foreground&&active!=null)active.resume();
     }
    });
   }catch(IOException|IllegalArgumentException error){
    line("Запись параметра: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     channelWrite=false;
     channelError(panel,error);
     if(foreground&&active!=null)active.resume();
    });
   }
  };
  if(active!=null)active.runWrite(work);
  else deviceWorker.execute(work);
 }

 private void channelError(ChannelPanel panel,Exception error){
  settings=null;
  setPresetControls(false);
  read.setEnabled(true);
  status.setText("Запись не подтверждена · считай настройки заново");
  panel.showFailure(error.getMessage());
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
  deviceWorker.execute(()->{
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
  deviceWorker.execute(()->{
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
  });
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
  deviceWorker.execute(()->{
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
  });
 }

 private void exportPresets(){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  setPresetControls(false);
  status.setText("Чтение 10 пресетов…");
  deviceWorker.execute(()->{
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
  });
 }

 private void setPresetControls(boolean enabled){
  read.setEnabled(enabled);showSettings.setEnabled(enabled);showLevels.setEnabled(enabled);
  showPresets.setEnabled(enabled&&presetNames!=null);save.setEnabled(enabled);compareFile.setEnabled(enabled);
  refreshHome();
 }

 private void switchPreset(int slot){
  byte[] displayed=settings;
  InetAddress target=settingsTarget;
  if(displayed==null||target==null)return;
  read.setEnabled(false);showSettings.setEnabled(false);showLevels.setEnabled(false);
  showPresets.setEnabled(false);save.setEnabled(false);compareFile.setEnabled(false);
  status.setText("Переключение пресета…");
  deviceWorker.execute(()->{
   try{
    byte[] result=Protocol.switchPreset(connection(target),displayed,slot,this::line);
    runOnUiThread(()->{
     if(closing)return;
     settings=result;
     read.setEnabled(true);showSettings.setEnabled(true);showLevels.setEnabled(true);
     showPresets.setEnabled(true);save.setEnabled(true);compareFile.setEnabled(true);
     status.setText("Активен пресет "+slot);
     refreshHome();
    });
   }catch(IOException error){
    line("Пресет: "+error.getMessage());
    runOnUiThread(()->{
     if(closing)return;
     settings=null;
     refreshHome();
     read.setEnabled(true);
     status.setText("Переключение не подтверждено. Считай настройки заново.");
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
  if(wifiCount==0)throw new IOException("Wi-Fi не подключён. Подключись к точке доступа Kontur A8.");
  throw new IOException("Не удалось выбрать Wi-Fi сеть для "+target.getHostAddress()+". Подключись к Kontur A8 и отключи другие Wi-Fi сети.");
 }
 private Protocol.Connect connection(InetAddress target)throws IOException{return connection(target,false);}
 private Protocol.Connect connection(InetAddress target,boolean meters)throws IOException{
    ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
    final Network network=selectWifiNetwork(cm,target,meters);
    if(!meters)line("Для соединений с DSP выбрана сеть "+network);
    return ()->{
     if(!meters)line("TCP: подключение к "+target.getHostAddress()+":7001");
     Socket s=network.getSocketFactory().createSocket();
     try{s.setTcpNoDelay(true);s.connect(new InetSocketAddress(target,7001),meters?700:Protocol.TCP_CONNECT_TIMEOUT_MS);if(!meters)line("TCP: соединение с "+target.getHostAddress()+":7001 установлено");return s;}
     catch(IOException e){if(!meters)line("TCP: соединение не установлено: "+e.getClass().getSimpleName()+": "+e.getMessage());try{s.close();}catch(IOException ignored){}throw e;}
    };
 }
 private void start(){
  String host=ip;
  final InetAddress target;
  try{target=Ipv4Address.parse(host);}catch(IOException invalid){status.setText(invalid.getMessage());return;}
  getPreferences(MODE_PRIVATE).edit().putString("address",host).apply();
  read.setEnabled(false);save.setEnabled(false);compareFile.setEnabled(false);showSettings.setEnabled(false);showLevels.setEnabled(false);showPresets.setEnabled(false);settings=null;presetNames=null;clearJournal();refreshHome();connecting.setVisibility(View.VISIBLE);status.setText("Подключаемся к A8…");
  deviceWorker.execute(()->{
   boolean presetsAvailable=false;
   String[] names=null;
   try{
    line("========== НОВОЕ ЧТЕНИЕ KONTUR A8 ==========");
    line("Цель: "+host+":7001; тайм-аут TCP "+Protocol.TCP_CONNECT_TIMEOUT_MS+" мс");
    Protocol.Connect connect=connection(target);
    runOnUiThread(()->{if(!closing)status.setText("Считывание настроек…");});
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
    runOnUiThread(()->{if(closing)return;settings=result;settingsTarget=target;presetNames=presetResultNames;connecting.setVisibility(View.GONE);status.setText(presetResult?"Настройки считаны. Можно менять звук.":"Каналы доступны. Список пресетов не считан.");save.setEnabled(true);original.setEnabled(true);compareFile.setEnabled(true);showSettings.setEnabled(true);showLevels.setEnabled(true);showPresets.setEnabled(presetResult);read.setEnabled(true);refreshHome();});
    line("========== ИТОГ: ЧТЕНИЕ НАСТРОЕК УСПЕШНО ==========");
   }catch(Exception e){
    String message=e.getClass().getSimpleName()+": "+(e.getMessage()==null?"без дополнительной информации":e.getMessage());
    line("========== ИТОГ: НАСТРОЙКИ НЕДОСТУПНЫ ==========");
    line(message);
    runOnUiThread(()->{if(!closing){connecting.setVisibility(View.GONE);status.setText("Настройки недоступны: "+(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));read.setEnabled(true);}});
   }
  });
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
  deviceWorker.shutdown();
  super.onDestroy();
 }
}

