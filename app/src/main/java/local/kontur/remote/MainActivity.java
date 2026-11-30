package local.kontur.remote;
import android.app.Activity;
import android.os.Bundle;
import android.content.*;
import android.net.*;
import android.widget.*;
import java.net.*;
import java.io.*;

public class MainActivity extends Activity {
 private static final int SAVE=41, ORIGINAL=42;
 private EditText ip;
 private TextView status,log;
 private Button read,save,original;
 private byte[] settings;
 private volatile boolean closing;
 public void onCreate(Bundle state){
  super.onCreate(state);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,48,24,24);
  TextView title=new TextView(this);title.setText("KONTUR A8 · Remote 0.7");title.setTextSize(24);root.addView(title);
  ip=new EditText(this);ip.setSingleLine(true);ip.setText("192.168.1.10");root.addView(ip);
  read=new Button(this);read.setText("Подключиться и считать настройки");root.addView(read);
  save=new Button(this);save.setText("Экспорт считанного BIN");save.setEnabled(false);root.addView(save);
  original=new Button(this);original.setText("Экспорт исходного снимка ZIP");original.setEnabled(false);root.addView(original);
  Button preview=new Button(this);preview.setText("Проверить регулировку (офлайн)");root.addView(preview);
  preview.setOnClickListener(v->previewGain());
  Button copy=new Button(this);copy.setText("Скопировать журнал");root.addView(copy);
  status=new TextView(this);status.setText("Только чтение. Подключись к Wi-Fi процессора.");root.addView(status);
  ScrollView scroll=new ScrollView(this);log=new TextView(this);log.setTextIsSelectable(true);scroll.addView(log);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
  read.setOnClickListener(v->start());save.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_settings.bin");startActivityForResult(i,SAVE);});
  original.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"KonturA8_ORIGINAL.zip");startActivityForResult(i,ORIGINAL);});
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
    log.append("\nОФЛАЙН (не отправлено): "+Protocol.hex(packet)+"\n");
   }catch(Exception e){log.append("\nОшибка расчёта: "+e.getMessage()+"\n");}
  }).show();
 }
 private void line(String s){runOnUiThread(()->{if(!closing)log.append(s+"\n");});}
 private void start(){
  String host=ip.getText().toString().trim();
  if(!host.matches("192\\.168\\.1\\.[0-9]{1,3}")||Integer.parseInt(host.substring(host.lastIndexOf('.')+1))>254||host.endsWith(".0")){status.setText("Укажи IP 192.168.1.x");return;}
  read.setEnabled(false);save.setEnabled(false);settings=null;log.setText("");status.setText("Подключение…");
  new Thread(()->{
   try{
    ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
    Network wifi=null;for(Network n:cm.getAllNetworks()){NetworkCapabilities c=cm.getNetworkCapabilities(n);if(c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)){wifi=n;break;}}
    if(wifi==null)throw new IOException("Wi-Fi не подключён");
    final Network network=wifi;
    Protocol.Connect connect=()->{if(closing)throw new IOException("Закрыто");Socket s=network.getSocketFactory().createSocket();try{s.connect(new InetSocketAddress(host,7001),5000);return s;}catch(IOException e){s.close();throw e;}};
    byte[] result=Protocol.download(connect,this::line);
    File folder=getFilesDir();
    if(!new File(folder,"original.bin").exists()&&!new File(folder,"original.sha256").exists()){
     line("Повторное чтение для исходной копии");byte[] second=Protocol.download(connect,this::line);Backup.preserve(folder,result,second);
    }
    byte[] initial=Backup.load(folder);line("Исходный снимок SHA-256: "+Protocol.hash(initial));
    int differences=0;for(int i=0;i<result.length;i++)if(result[i]!=initial[i])differences++;
    line("Отличий от исходного снимка: "+differences+" байт");
    line("Чтение списка пресетов: подключение к "+host+":7001");
    try{String[] names=Protocol.presets(connect,this::line);line("Список пресетов (только чтение):");for(int i=0;i<names.length;i++)line((i+1)+": "+names[i]);}
    catch(IOException e){line("Список пресетов недоступен: "+e.getClass().getSimpleName()+": "+e.getMessage());}
    try{line(Snapshot.describe(result));line(Snapshot.compare(initial,result));}catch(IOException unknown){line("Расшифровка недоступна: "+unknown.getMessage());}
    runOnUiThread(()->{if(closing)return;settings=result;status.setText("KonturAudio A8 · "+result.length+" байт · CRC OK");save.setEnabled(true);original.setEnabled(true);read.setEnabled(true);});
   }catch(Exception e){line(e.toString());runOnUiThread(()->{if(!closing){status.setText("Ошибка чтения. Скопируй журнал.");read.setEnabled(true);}});}
  }).start();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request==ORIGINAL&&result==RESULT_OK&&data!=null){try{byte[] initial=Backup.load(getFilesDir());try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException("Нет файла");Backup.export(out,initial);}Toast.makeText(this,"Исходный ZIP сохранён",Toast.LENGTH_LONG).show();}catch(Exception e){line(e.toString());}}
  if(request==SAVE&&result==RESULT_OK&&data!=null&&settings!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){if(out==null)throw new IOException("Нет файла");out.write(settings);Toast.makeText(this,"BIN сохранён",Toast.LENGTH_SHORT).show();}catch(Exception e){line(e.toString());}}
 }
 @Override protected void onDestroy(){closing=true;super.onDestroy();}
}
