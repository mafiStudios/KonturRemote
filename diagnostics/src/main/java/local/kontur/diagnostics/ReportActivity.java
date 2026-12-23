package local.kontur.diagnostics;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.zip.ZipInputStream;

public final class ReportActivity extends Activity {
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final List<String> lines=new ArrayList<>();
 private final List<String> packedLines=new ArrayList<>();
 private List<String> visibleLines,visiblePackedLines;
 private TextView heading, pageText, position;
 private static final int SAVE_REPORT=1, SAVE_ARCHIVE=2;
 private Button previous, next, save, format;
 private boolean packed=true;
 private int page, rows=8;
 private String reportId="", report="";
 private byte[] archive;
 private String archiveName;
 private String journalText="";
 private boolean disposed;

 @Override public void onCreate(Bundle state){
  super.onCreate(state);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  getWindow().getDecorView().setSystemUiVisibility(5894);
  if(state!=null&&state.getString("archiveName")!=null){
   reportId=state.getString("reportId","");
   archiveName=state.getString("archiveName");
   page=state.getInt("page");
   packed=state.getBoolean("packed",true);
   if(restoreReport(state.getString("address","")))showReport();
   else showSetup();
  }else showSetup();
 }
 private String reportAddress="";

 private LinearLayout screen(){
  LinearLayout layout=new LinearLayout(this);
  layout.setOrientation(LinearLayout.VERTICAL);
  int padding=dp(12);
  layout.setPadding(padding,padding,padding,padding);
  layout.setBackgroundColor(0xff102034);
  setContentView(layout);
  return layout;
 }

 private void showSetup(){
  LinearLayout layout=screen();
  TextView title=label(26);
  title.setText("Диагностика Контур 2.2");
  layout.addView(title);
  EditText address=new EditText(this);
  address.setSingleLine();
  address.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
  address.setText("192.168.1.10");
  address.setContentDescription("IP-адрес процессора");
  layout.addView(address);
  LinearLayout controls=new LinearLayout(this);
  layout.addView(controls);
  addButton(controls,"Подключиться к Контуру",()->start(address.getText().toString()));
  TextView instructions=label(16);
  instructions.setText("Подключитесь к Wi-Fi процессора. Сфотографируйте каждую страницу отчёта, включая первую и последнюю.");
  layout.addView(instructions);
 }

 private void start(String address){
  final InetAddress target;
  try{target=parseIpv4(address);}
  catch(IOException error){
   android.widget.Toast.makeText(this,error.getMessage(),android.widget.Toast.LENGTH_LONG).show();
   return;
  }
  reportId=new SimpleDateFormat("dd.MM.yyyy HH:mm:ss",Locale.ROOT).format(new Date());
  report="";
  archive=null;
  archiveName=null;
  packed=true;
  page=0;
  clearReportLines();
  lines.add("Чтение процессора…");
  showReport();
  worker.execute(()->{
   Capture capture=new Capture();
   try{
    capture.collect(()->open(target));
   }catch(RuntimeException unexpected){
    capture.journal.append("Диагностика прервана внутренней ошибкой; полнота снимка не подтверждена.\n");
    capture.journal.append("Тип ошибки: ").append(unexpected.getClass().getSimpleName()).append('\n');
   }
   runOnUiThread(()->{
    if(disposed)return;
    try{
     buildReport(address,capture,true);
    }catch(RuntimeException reportError){
     // Preserve the text journal even if formatting the full report fails.
     archive=null;
     archiveName=null;
     clearReportLines();
     lines.add("Не удалось сформировать полный отчёт. Доступен текстовый журнал.");
     journalText=reportId+"\n"+capture.journal;
     report=journalText;
     for(String entry:journalText.split("\n"))lines.add(entry);
    }
    render();
   });
  });
 }

 private void buildReport(String address,Capture capture,boolean createArchive){
  reportAddress=address;
  clearReportLines();
  lines.add("Контур · "+address+":7001");
  for(String entry:capture.journal.toString().split("\n")) lines.add(entry);
  journalText=reportId+"\n"+TextUtils.join("\n",lines);
  lines.add("");
  lines.add("Размеры и SHA-256 исходных данных");
  for(Map.Entry<String,byte[]> file:capture.files.entrySet()){
   lines.add(file.getKey()+" · "+file.getValue().length+" байт");
   String hash=sha256(file.getValue());
   lines.add(hash.substring(0,32));
   lines.add(hash.substring(32));
  }
  packedLines.addAll(lines);
  for(Map.Entry<String,byte[]> file:capture.files.entrySet()){
   byte[] data=file.getValue();
   if(file.getKey().startsWith("exchange"))continue;
   lines.add("");
   lines.add(file.getKey()+" · "+data.length+" байт");
   for(int offset=0;offset<data.length;offset+=16){
    int limit=Math.min(data.length,offset+16);
    lines.add(String.format(Locale.ROOT,"%05X  %s",offset,toHex(data,offset,limit,true)));
   }
   appendPacked(file.getKey(),data);
  }
  lines.add("КОНЕЦ ОТЧЁТА");
  packedLines.add("КОНЕЦ ОТЧЁТА");
  report=reportId+"\n"+TextUtils.join("\n",lines);
  if(!createArchive)return;
  try{
   ByteArrayOutputStream bytes=new ByteArrayOutputStream();
   try(ZipOutputStream zip=new ZipOutputStream(bytes)){
    zip.putNextEntry(new ZipEntry("journal.txt"));zip.write((reportId+"\n"+address+"\n"+capture.journal).getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    for(Map.Entry<String,byte[]> file:capture.files.entrySet()){
     zip.putNextEntry(new ZipEntry(file.getKey()));zip.write(file.getValue());zip.closeEntry();
    }
   }
   archive=bytes.toByteArray();
   File file=File.createTempFile("Kontur-",".zip",getCacheDir());
   try(FileOutputStream output=new FileOutputStream(file)){output.write(archive);}
   archiveName=file.getName();
  }catch(IOException|RuntimeException error){
   archiveName=null;
   android.widget.Toast.makeText(this,archive==null?"Не удалось создать ZIP. Сохраните текстовый журнал.":"Не удалось создать файл для быстрого обмена. Сохраните ZIP вручную через Экспорт.",android.widget.Toast.LENGTH_LONG).show();
  }
 }

 private boolean restoreReport(String address){
  if(!DiagnosticsShareProvider.validName(archiveName))return false;
  File file=new File(getCacheDir(),archiveName);
  try(FileInputStream input=new FileInputStream(file)){
   archive=readBytes(input);
   Capture capture=new Capture();
   try(ZipInputStream zip=new ZipInputStream(new java.io.ByteArrayInputStream(archive))){
    for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
     byte[] bytes=readBytes(zip);
     if("journal.txt".equals(entry.getName())){
      String[] parts=new String(bytes,StandardCharsets.UTF_8).split("\n",3);
      if(parts.length==3)capture.journal.append(parts[2]);
     }else capture.files.put(entry.getName(),bytes);
    }
   }
   buildReport(address,capture,false);
   return true;
  }catch(IOException error){return false;}
 }

 private static byte[] readBytes(java.io.InputStream input)throws IOException{
  ByteArrayOutputStream output=new ByteArrayOutputStream();
  byte[] buffer=new byte[8192];
  for(int n;(n=input.read(buffer))!=-1;)output.write(buffer,0,n);
  return output.toByteArray();
 }

 private void appendPacked(String name,byte[] data){
  try{
   ByteArrayOutputStream bytes=new ByteArrayOutputStream();
   try(GZIPOutputStream gzip=new GZIPOutputStream(bytes)){gzip.write(data);}
   String encoded=android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP);
   packedLines.add("");
   packedLines.add(name+" · GZIP + Base64");
   for(int offset=0;offset<encoded.length();offset+=44){
    packedLines.add(String.format(Locale.ROOT,"%04d  %s",offset/44+1,
     encoded.substring(offset,Math.min(offset+44,encoded.length()))));
   }
  }catch(IOException impossible){throw new IllegalStateException(impossible);}
 }

 private void showReport(){
  LinearLayout layout=screen();
  heading=label(20);
  layout.addView(heading);
  pageText=label(17);
  pageText.setTypeface(Typeface.MONOSPACE);
  pageText.setTextIsSelectable(false);
  pageText.setGravity(Gravity.TOP);
  layout.addView(pageText,new LinearLayout.LayoutParams(-1,0,1));
  pageText.addOnLayoutChangeListener((view,left,top,right,bottom,ol,ot,or,ob)->{
   if(right-left<=0||bottom-top<=0)return;
   float fontSize=dp(18);
   pageText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,fontSize);
   float lineWidth=pageText.getPaint().measureText("00000  00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00");
   if(lineWidth>right-left)
    pageText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,fontSize*(right-left-3)/lineWidth);
   rows=Math.max(1,(bottom-top-4)/pageText.getLineHeight());
   render();
  });
  LinearLayout footer=new LinearLayout(this);
  footer.setGravity(Gravity.CENTER_VERTICAL);
  layout.addView(footer);
  previous=addButton(footer,"Назад",()->{page--;render();});
  position=label(16);
  position.setGravity(Gravity.CENTER);
  footer.addView(position,new LinearLayout.LayoutParams(0,-2,1));
  next=addButton(footer,"Далее",()->{page++;render();});
  LinearLayout files=new LinearLayout(this);
  layout.addView(files);
  save=addButton(files,"Экспорт",this::exportMenu);
  format=addButton(footer,"HEX",()->{packed=!packed;page=0;render();});
  addButton(files,"Новый отчёт",()->{if(!report.isEmpty())showSetup();});
  render();
 }

 private void clearReportLines(){
  lines.clear();
  packedLines.clear();
  visibleLines=null;
  visiblePackedLines=null;
 }

 private void render(){
  List<String> visible;
  if(packed&&!packedLines.isEmpty()){
   if(visiblePackedLines==null)visiblePackedLines=ReportPages.wrap(packedLines,52);
   visible=visiblePackedLines;
  }else{
   if(visibleLines==null)visibleLines=ReportPages.wrap(lines,52);
   visible=visibleLines;
  }
  int pages=ReportPages.count(visible.size(),rows);
  page=ReportPages.clampPage(page,visible.size(),rows);
  heading.setText(reportId+"   ·   "+(page+1)+" / "+pages);
  position.setText((page+1)+" / "+pages);
  pageText.setText(TextUtils.join("\n",ReportPages.slice(visible,page,rows)));
  previous.setEnabled(page>0);
  next.setEnabled(page+1<pages);
  save.setEnabled(!report.isEmpty());
  format.setEnabled(!report.isEmpty());
  format.setText(packed?"HEX":"Компактно");
 }

 private void exportMenu(){
  List<String> options=new ArrayList<>();
  if(archiveName!=null)options.add("Поделиться ZIP");
  if(archive!=null)options.add("Сохранить ZIP с данными");
  options.add("Сохранить TXT");
  options.add("Скопировать журнал");
  new android.app.AlertDialog.Builder(this).setTitle("Диагностика").setItems(options.toArray(new String[0]),(dialog,which)->{
   String chosen=options.get(which);
   if(chosen.equals("Поделиться ZIP")){
    Uri uri=Uri.parse("content://"+getPackageName()+".exports/"+archiveName);
    Intent send=new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,uri);
    send.setClipData(android.content.ClipData.newRawUri("Диагностика Контур",uri));
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    try{startActivity(Intent.createChooser(send,"Поделиться диагностикой"));}
    catch(android.content.ActivityNotFoundException error){saveReport(true);}
   }else if(chosen.startsWith("Скопировать")){
    android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
    if(clipboard==null)return;
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Диагностика Контур",journalText));
    android.widget.Toast.makeText(this,"Журнал скопирован",android.widget.Toast.LENGTH_SHORT).show();
   }else saveReport(chosen.startsWith("Сохранить ZIP"));
  }).show();
 }

 private void saveReport(boolean zip){
  Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
   .setType(zip?"application/zip":"text/plain").putExtra(Intent.EXTRA_TITLE,"Kontur-"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date())+(zip?".zip":".txt"));
  try{startActivityForResult(intent,zip?SAVE_ARCHIVE:SAVE_REPORT);}
  catch(android.content.ActivityNotFoundException error){
   android.widget.Toast.makeText(this,"На магнитоле нет выбора файла. Сфотографируйте страницы отчёта.",
    android.widget.Toast.LENGTH_LONG).show();
  }
 }

 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if((request!=SAVE_REPORT&&request!=SAVE_ARCHIVE)||result!=RESULT_OK||data==null||data.getData()==null||report.isEmpty())return;
  byte[] content=request==SAVE_ARCHIVE?archive:report.getBytes(StandardCharsets.UTF_8);
  if(content==null)return;
  worker.execute(()->{
   String message="Диагностика сохранена";
   try(OutputStream stream=getContentResolver().openOutputStream(data.getData(),"w")){
    if(stream==null)throw new IOException("Файл не открыт");
    stream.write(content);
   }catch(IOException|RuntimeException error){message="Не удалось сохранить диагностику: "+error.getMessage();}
   String status=message;
   runOnUiThread(()->{if(!disposed)android.widget.Toast.makeText(this,status,android.widget.Toast.LENGTH_LONG).show();});
  });
 }

 @Override protected void onSaveInstanceState(Bundle state){
  super.onSaveInstanceState(state);
  if(archiveName!=null){
   state.putString("archiveName",archiveName);
   state.putString("address",reportAddress);
   state.putString("reportId",reportId);
   state.putInt("page",page);
   state.putBoolean("packed",packed);
  }
 }

 private Socket open(InetAddress target)throws IOException{
  ConnectivityManager manager=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
  Network selected=null;
  Network active=manager.getActiveNetwork();
  for(Network network:manager.getAllNetworks()){
   NetworkCapabilities caps=manager.getNetworkCapabilities(network);
   if(caps==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
   selected=network;
   if(network.equals(active))break;
  }
  if(selected==null)throw new IOException("Подключитесь к Wi-Fi процессора");
  Socket socket=selected.getSocketFactory().createSocket();
  try{socket.connect(new InetSocketAddress(target,7001),4000);return socket;}
  catch(IOException error){socket.close();throw error;}
 }

 private static InetAddress parseIpv4(String text)throws IOException{
  String[] parts=text.trim().split("\\.",-1);
  byte[] address=new byte[4];
  if(parts.length!=4)throw new IOException("Введите IPv4 процессора");
  for(int i=0;i<4;i++){
   if(!parts[i].matches("[0-9]{1,3}"))throw new IOException("Введите IPv4 процессора");
   int value=Integer.parseInt(parts[i]);
   if(value>255)throw new IOException("Введите IPv4 процессора");
   address[i]=(byte)value;
  }
  return InetAddress.getByAddress(address);
 }

 private static String sha256(byte[] data){
  try{
   byte[] hash=MessageDigest.getInstance("SHA-256").digest(data);
   return toHex(hash,0,hash.length,false);
  }catch(NoSuchAlgorithmException error){throw new AssertionError(error);}
 }

 private static String toHex(byte[] data,int start,int end,boolean spaced){
  final String digits="0123456789ABCDEF";
  StringBuilder out=new StringBuilder((end-start)*3);
  for(int i=start;i<end;i++){
   if(spaced&&i>start)out.append(' ');
   int value=data[i]&255;
   out.append(digits.charAt(value>>>4)).append(digits.charAt(value&15));
  }
  return out.toString();
 }

 private TextView label(int size){
  TextView text=new TextView(this);
  text.setTextColor(Color.WHITE);
  text.setTextSize(size);
  return text;
 }
 private Button addButton(LinearLayout parent,String text,Runnable action){
  Button button=new Button(this);
  button.setText(text);
  button.setOnClickListener(v->action.run());
  parent.addView(button);
  return button;
 }
 private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
 @Override protected void onDestroy(){
  disposed=true;
  worker.shutdown();
  super.onDestroy();
 }
}
