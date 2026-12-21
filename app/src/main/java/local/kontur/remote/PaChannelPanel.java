package local.kontur.remote;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.Toast;
import android.util.Base64;
import java.io.IOException;
import java.util.concurrent.Executor;
import static local.kontur.remote.FriendlyUi.*;

/** Starts in local mode. Direct parameter editing requires an explicit session choice. */
final class PaChannelPanel {
    PaProtocol.State state;
    private final Protocol.Connect link;
    interface Export { void save(byte[] asw); }
    private final Export export;
    private final Executor worker;
    private final boolean bench;
    boolean busy,dirty,direct,uncertain,localCopy;
    private volatile boolean detached;
    private AlertDialog popup;

    private final android.app.Activity context;
    private final PaDemoDevice demo;
    private final Runnable update;
    private Context getContext(){return context;}
    private void post(Runnable r){context.runOnUiThread(()->{if(!detached)r.run();});}
    private void render(){update.run();}
    boolean demo(){return demo!=null;}
    void close(){detached=true;if(popup!=null)popup.dismiss();}
    String label(){return state.model+" · "+(demo()?"Демо":bench?"Имитатор":uncertain?"Подключитесь снова":direct?"Управление DSP":"Локально");}
    void menu(){
        if(busy)return;
        String[] items={"Выбрать пресет","Сохранить пресет","Источники",direct?"Редактировать локально":"Управлять DSP"};
        popup=new AlertDialog.Builder(context).setTitle(label()).setItems(
            java.util.Arrays.copyOf(items,bench?3:4),(dialog,n)->{
                if(n<2)slots(n==1);else if(n==2)inputSelection();else mode();
            }).setNegativeButton("Отмена",null).show();
    }
    PaChannelPanel(android.app.Activity context, PaProtocol.State state, PaDemoDevice demo, Runnable update,
                   Protocol.Connect link, Executor worker, Export export) {
        this.context=context;this.demo=demo;this.update=update;
        this.state = state;
        this.link = link;
        this.export = export;
        this.worker = worker;
        this.bench = demo!=null||PaProtocol.bench(state);

    }
    void write(ChannelPanel panel,byte[] before,ChannelPanel.Operation ignored,ChannelPanel.FastEdit fast){
        if(busy||detached||before!=state.settings||fast==null||uncertain){
            panel.showWriteRejected();return;
        }
        try{
            PaEditor.Batch batch=new PaEditor.Batch(state,direct);
            fast.prepare(batch);
            PaEditor.Change change=batch.finish();
            if(java.util.Arrays.equals(before,change.data)){panel.paResult(state);return;}
            if((direct&&!change.mapped)||(bench&&!demo()&&change.packets.length==0)){
                panel.showWriteRejected();return;
            }
            apply(e->change,panel);
        }catch(IOException|IllegalArgumentException e){panel.showWriteRejected();note(e.getMessage());}
    }

    private int d(int n) { return dp(getContext(), n); }
    private String code(int i) { return i<14 ? "IN "+(i+1) : "OUT "+(i-13); }
    private void note(String message){
        Toast.makeText(getContext(),message==null?"Ошибка PA":message,Toast.LENGTH_LONG).show();
    }

    private void mode(){
        if(busy)return;
        if(uncertain){note("Состояние DSP не подтверждено. Подключитесь снова.");return;}
        if(direct){direct=false;render();note("Дальнейшие изменения останутся на телефоне");return;}
        if(localCopy){note("Открыта локальная копия. Подключитесь снова для управления DSP.");return;}
        try{PaProtocol.requireMap(state);}catch(IOException e){note(e.getMessage());return;}
        popup=new AlertDialog.Builder(getContext()).setTitle("Управление DSP · "+state.firmware)
            .setMessage("Экспериментальный режим. Перед первой проверкой выключите усилители. "+
                "Изменения сразу отправляются процессору. На физическом устройстве запись ещё не проверена. "+
                "Кодирование каналов кроме OUT1 перенесено с A8 и C8. Групповые команды выполняются последовательно. "+
                "Пресеты сохраняются на телефоне. Перезапись памяти DSP отключена.")
            .setNegativeButton("Отмена",null).setPositiveButton("Управлять DSP",(dialog,n)->{
                direct=true;render();
            }).show();
    }

    private void confirm(String question,Runnable yes){
        popup=new AlertDialog.Builder(getContext()).setMessage(question)
            .setNegativeButton("Отмена",null).setPositiveButton("Да",(dialog,n)->yes.run()).show();
    }

    private interface Edit { PaEditor.Change make(PaEditor e); }
    private interface Operation { PaProtocol.State run() throws IOException; }

    private void execute(Operation op,boolean changed,String success){
        if(busy)return;
        execute(op,changed,success,null);
    }

    private void execute(Operation op,boolean changed,String success,ChannelPanel panel){
        if(busy||detached)return;
        busy=true;
        render();
        worker.execute(()->{
            try{
                PaProtocol.State result=op.run();
                post(()->{
                    busy=false;
                    state=result;
                    dirty=changed;
                    if(panel!=null)try{panel.paResult(state);}catch(IOException e){panel.showFailure(e.getMessage());}
                    render();
                    if(success!=null)note(success);
                });
            }catch(IOException|RuntimeException error){
                post(()->{
                    busy=false;
                    if(direct){direct=false;uncertain=true;}
                    if(panel!=null)panel.showFailure(error.getMessage());
                    render();
                    note(uncertain?"Запись не подтверждена. Подключитесь снова. "+error.getMessage():error.getMessage());
                });
            }
        });
    }

    private void apply(Edit edit,ChannelPanel panel){
        if(busy)return;
        PaProtocol.State before=state;
        PaEditor editor=new PaEditor(before);
        try{
            PaEditor.Change change=edit.make(editor);
            if(java.util.Arrays.equals(before.settings,change.data))return;
            boolean send=direct;
            if(send&&!change.mapped){note("Эта команда не подтверждена. Доступно локальное редактирование.");return;}
            if(!bench&&!send)localCopy=true;
            execute(()->{
                if(detached)throw new IOException("Сеанс закрыт");
                if(demo()){demo.apply(change);return demo.state();}
                if(send)return PaProtocol.directEdit(link,before,change,()->detached);
                return bench?PaProtocol.edit(link,before,change):editor.copy(change.data);
            },!send,send?"DSP · Изменение проверено":!bench&&!dirty?"Изменения только на телефоне. DSP не изменён.":null,panel);
        }catch(IllegalArgumentException ex){note(ex.getMessage());}
    }

    private LinearLayout form(){
        LinearLayout form=column(getContext());
        form.setPadding(d(18),d(6),d(18),d(10));
        return form;
    }

    private EditText field(LinearLayout form,String title,String value,boolean numeric){
        TextView caption=new TextView(getContext());
        caption.setText(title);
        form.addView(caption);
        EditText text=new EditText(getContext());
        text.setSingleLine();
        if(numeric)text.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789-.,"));
        text.setText(value);
        text.setSelectAllOnFocus(true);
        form.addView(text);
        return text;
    }

    private CheckBox enabled(LinearLayout form,boolean checked){
        CheckBox b=new CheckBox(getContext());
        b.setText("Включено");
        b.setChecked(checked);
        form.addView(b);
        return b;
    }

    private void ask(String title,LinearLayout content,Runnable accept){
        ask(title,content,demo()?"В демо":bench?"На имитатор":direct?"В DSP":"Локально",accept);
    }

    private void ask(String title,LinearLayout content,String action,Runnable accept){
        if(busy)return;
        ScrollView view=new ScrollView(getContext());
        view.addView(content);
        popup=new AlertDialog.Builder(getContext()).setTitle(title).setView(view)
            .setNegativeButton("Отмена",null).setPositiveButton(action,
                (dialog,n)->{try{accept.run();}catch(IllegalArgumentException error){note(error.getMessage());}}).show();
    }

    private android.content.SharedPreferences storage(){
        return getContext().getSharedPreferences("pa-"+state.firmware+"-"+state.serial,Context.MODE_PRIVATE);
    }

    private String key(int slot){return "preset-"+slot;}

    private void inputSelection(){
        LinearLayout f=form();
        TextView info=new TextView(getContext());
        info.setText("Отмеченные входы будут включены, остальные заглушены. Маршруты микшера сохранятся. Тип разъёма SPDIF не изменится.");
        f.addView(info);
        CheckBox[] active=new CheckBox[14];
        for(int i=0;i<14;i++){
            active[i]=enabled(f,!state.muted(i));
            active[i].setText(code(i)+" · "+state.channelName(i));
        }
        ask("Источники",f,()->{
            int mask=0;
            for(int i=0;i<14;i++)if(active[i].isChecked())mask|=1<<i;
            final int enabledMask=mask;
            apply(e->e.inputs(enabledMask),null);
        });
    }

    private void recallLocal(){
        String[] list=new String[10];
        for(int i=0;i<10;i++)list[i]=(i+1)+" · "+storage().getString(key(i+1)+"-name","Пусто");
        popup=new AlertDialog.Builder(getContext()).setTitle("Пресеты телефона")
            .setItems(list,(dialog,n)->{
                String packed=storage().getString(key(n+1),null);
                if(packed==null){note("Пустой слот");return;}
                try{
                    PaProtocol.State before=state;
                    PaEditor editor=new PaEditor(before);
                    PaEditor.Change change=editor.recall(editor.unpack(Base64.decode(packed,Base64.NO_WRAP)));
                    if(change.packets.length==0){note("Параметры уже совпадают");return;}
                    confirm("Применить «"+list[n]+"» к активному DSP? Команд: "+change.packets.length+
                        ". Выключите усилители. При обрыве часть изменений может сохраниться. Память слотов DSP не перезаписывается.",
                        ()->execute(()->PaProtocol.directEdit(link,before,change,()->detached),false,"Параметры DSP проверены"));
                }catch(IOException|IllegalArgumentException ex){note(ex.getMessage());}
            }).setNegativeButton("Отмена",null).show();
    }

    private void slots(boolean save){
        if(busy)return;
        if(direct&&!save){
            String[] deviceNames=new String[11];
            deviceNames[10]="Применить пресет с телефона…";
            for(int i=0;i<10;i++)deviceNames[i]=(i+1)+" · "+state.names[i]+(state.settings[0]==i+1?"  ✓":"");
            popup=new AlertDialog.Builder(getContext()).setTitle("Пресеты DSP")
                .setItems(deviceNames,(dialog,n)->{
                    if(n==10){recallLocal();return;}
                    if(state.settings[0]==n+1)return;
                    PaProtocol.State before=state;
                    confirm("Переключить DSP на пресет "+(n+1)+"? Несохранённые изменения могут быть потеряны.",
                        ()->execute(()->PaProtocol.switchSlot(link,before,n+1,()->detached),false,"Пресет DSP проверен"));
                }).setNegativeButton("Отмена",null).show();
            return;
        }
        String[] names=new String[save?11:10];
        if(save)names[10]="Экспорт файла ASW…";
        for(int i=0;i<10;i++){
            int slot=i+1;
            String name=bench?state.names[i]:storage().getString(key(slot)+"-name","");
            names[i]=slot+" · "+(name.isEmpty()?"Пусто":name)+(bench && state.settings[0]==slot?"  ✓":"");
        }
        popup=new AlertDialog.Builder(getContext()).setTitle((save?"Сохранить":"Открыть")+
            (demo()?" · Демо":bench?" · Имитатор":" · На телефоне")).setItems(names,(dialog,n)->{
                int slot=n+1;
                if(slot==11){
                    LinearLayout f=form();
                    EditText name=field(f,"Название пресета",PaProtocol.name(state.settings,2),false);
                    ask("Экспорт ASW",f,"Выбрать файл",()->export.save(new PaEditor(state).asw(name.getText().toString())));
                    return;
                }
                if(save)saveSlot(slot);
                else if(!bench&&!storage().contains(key(slot)))note("Пустой слот");
                else if(dirty)confirm("Заменить несохранённые настройки?",()->load(slot));
                else load(slot);
            }).setNegativeButton("Отмена",null).show();
    }

    private void load(int slot){
        if(!bench){direct=false;localCopy=true;}
        PaProtocol.State before=state;
        if(demo()){execute(()->{demo.select(slot);return demo.state();},false,null);return;}
        execute(()->bench?PaProtocol.preset(link,before,slot,null):
                new PaEditor(before).unpack(Base64.decode(storage().getString(key(slot),""),Base64.NO_WRAP)),
                false,(bench?"Имитатор":"Локальная копия")+" · Слот "+slot);
    }

    private void saveSlot(int slot){
        if(bench&&!demo() && (slot==1 || slot==state.settings[0])){note("Выберите неактивный слот 2–10");return;}
        PaProtocol.State before=state;
        PaEditor editor=new PaEditor(before);
        LinearLayout f=form();
        EditText name=field(f,"Название пресета",PaProtocol.name(before.settings,2),false);
        boolean replace=bench||storage().contains(key(slot));
        ask((replace?"Перезаписать":"Сохранить")+" · Слот "+slot,f,demo()?"В демо":bench?"На имитатор":"На телефон",()->{
            String title=name.getText().toString().trim();
            byte[] data=editor.pack(title);
            execute(()->{
                if(demo()){demo.save(slot,title);return demo.state();}
                if(bench)return PaProtocol.preset(link,before,slot,title);
                if(!storage().edit().putString(key(slot),Base64.encodeToString(data,Base64.NO_WRAP))
                    .putString(key(slot)+"-name",title).commit())throw new IOException("Не удалось сохранить пресет");
                PaProtocol.State saved=editor.unpack(Base64.decode(storage().getString(key(slot),""),Base64.NO_WRAP));
                return localCopy?saved:before;
            },false,"Слот "+slot+" сохранён "+(demo()?"в демо":bench?"на имитаторе":"на телефоне"));
        });
    }

}
