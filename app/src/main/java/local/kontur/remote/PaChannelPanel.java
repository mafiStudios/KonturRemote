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

/** A verified device is controlled directly. Unknown address maps are read-only. */
final class PaChannelPanel {
    private final String volumeSessionId=java.util.UUID.randomUUID().toString();
    String volumeScope(){return VolumeHistory.paScope(state.model,state.serial,demo(),volumeSessionId);}
    volatile PaProtocol.State state;
    private final Protocol.Connect link;
    interface Export { void save(byte[] asw,int slot); }
    private final Export export;
    Runnable exportFolder,exportBackups,exportKapa,importArchive;
    private final Runnable openAsw;
    private final Executor worker;
    private final boolean bench;
    private final boolean direct,compatible;
    volatile boolean busy;
    boolean dirty;
    volatile boolean uncertain;
    final PaProtocol.Live live;
    private final Protocol.Log log;
    interface Recovery {void run(PaProtocol.State current,boolean lostAck);}
    Recovery slotChanged;
    PaProtocol.State refreshActive()throws IOException{
        if(live!=null)live.close();
        return PaProtocol.refreshActive(link,state);
    }
    void release(){if(live!=null)worker.execute(live::close);}
    boolean writable(){return compatible&&!uncertain&&!detached;}
    private volatile boolean detached;
    private AlertDialog popup;

    private final android.app.Activity context;
    private final PaDemoDevice demo;
    private final Runnable update;
    private Context getContext(){return context;}
    private void post(Runnable r){context.runOnUiThread(()->{if(!detached)r.run();});}
    private void render(){update.run();}
    boolean demo(){return demo!=null;}
    void close(){detached=true;release();if(popup!=null)popup.dismiss();}
    String label(){return state.model+" · "+(demo()?"Демо":bench?"Имитатор":uncertain?"Подключитесь снова":direct?"Управление DSP":"Только чтение · карта не подтверждена");}
    void menu(){
        if(busy||!writable())return;
        String[] items={"Выбрать пресет",direct?"Сохранить на телефон":"Сохранить пресет","Источники","Сохранить ячейку в ASW","Все ячейки в папку ASW","Один файл KAPA","Загрузить несколько пресетов на устройство"};
        popup=new AlertDialog.Builder(context).setTitle(label()).setItems(
            items,(dialog,n)->{
                if(n<2)slots(n==1);else if(n==2)inputSelection();else if(n==3)chooseExportSlot();else if(n==4)exportFolder.run();else if(n==5)exportKapa.run();else importArchive.run();
            }).setNegativeButton("Отмена",null).show();
    }
    PaChannelPanel(android.app.Activity context, PaProtocol.State state, PaDemoDevice demo, Runnable update,
                   Protocol.Connect link, Protocol.Connect liveLink, Executor worker, Export export, Runnable openAsw, Protocol.Log log) {
        this.context=context;this.demo=demo;this.update=update;
        this.state = state;
        this.link = link;
        this.export = export;this.openAsw=openAsw;
        this.worker = worker;
        this.bench = demo!=null||PaProtocol.bench(state);
        this.compatible = PaProtocol.canControl(state);
        this.direct = compatible&&!bench;
        this.log=log;
        live=direct?new PaProtocol.Live(liveLink,log):null;

    }
    void write(ChannelPanel panel,byte[] before,ChannelPanel.Operation ignored,ChannelPanel.FastEdit fast){
        if(busy||!writable()||before!=state.settings||!panel.isAttachedToWindow()||fast==null){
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
            if(direct&&fast.resetsEq())withCopy(state,panel,()->apply(e->change,panel));
            else apply(e->change,panel);
        }catch(IOException|IllegalArgumentException e){panel.showWriteRejected();note(e.getMessage());}
    }

    private int d(int n) { return dp(getContext(), n); }
    private String code(int i) { return i<14 ? "IN "+(i+1) : "OUT "+(i-13); }
    private void note(String message){
        Toast.makeText(getContext(),message==null?"Ошибка PA":message,Toast.LENGTH_LONG).show();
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
        execute(op,changed,success,panel,false);
    }

    private void execute(Operation op,boolean changed,String success,ChannelPanel panel,boolean localSave){
        if(busy||!writable())return;
        busy=true;
        render();
        long queued=System.nanoTime();
        worker.execute(()->{
            try{
                if(direct)Protocol.log(log,"PA: очередь "+(System.nanoTime()-queued)/1000000+" мс");
                if(uncertain&&!localSave)throw new PaProtocol.SlotChanged();
                PaProtocol.State result=op.run();
                post(()->{
                    state=result;
                    dirty=changed;
                    busy=false;
                    if(panel!=null)try{panel.paResult(state);}catch(IOException e){panel.showFailure(e.getMessage());}
                    render();
                    if(success!=null)note(success);
                });
            }catch(IOException|RuntimeException error){
                boolean lostAck=direct&&!localSave&&live.consumePendingWrite()&&!(error instanceof PaProtocol.SlotChanged);
                boolean changedBeforeWrite=error instanceof PaProtocol.SlotChanged&&error.getCause()==null;
                if(direct&&!localSave)Protocol.log(log,(changedBeforeWrite||error instanceof PaProtocol.NotSent?"PA, до отправки: ":"PA, результат не подтверждён: ")+error.getMessage());
                post(()->{
                    if(direct && !localSave && !(error instanceof PaProtocol.NotSent))uncertain=true;
                    busy=false;
                    if(error instanceof PaProtocol.SlotChanged&&slotChanged!=null){
                        if(changedBeforeWrite)note(error.getMessage());
                        slotChanged.run(((PaProtocol.SlotChanged)error).current,false);return;
                    }
                    if(lostAck&&slotChanged!=null){if(panel!=null)panel.forgetPendingMute();slotChanged.run(null,true);return;}
                    if(panel!=null){if(error instanceof PaProtocol.NotSent)panel.showNotSent(error.getMessage());else panel.showFailure(error.getMessage());}
                    render();
                    if(error instanceof PaProtocol.SlotChanged){note(error.getMessage());return;}
                    note(uncertain?"Запись не подтверждена. Подключитесь снова. "+error.getMessage():error.getMessage());
                });
            }
        });
    }

    private void apply(Edit edit,ChannelPanel panel){
        if(busy||!writable())return;
        PaProtocol.State before=state;
        PaEditor editor=new PaEditor(before);
        try{
            PaEditor.Change change=edit.make(editor);
            if(java.util.Arrays.equals(before.settings,change.data))return;
            if(direct&&!change.mapped){if(panel!=null)panel.showWriteRejected();note("Эта команда не подтверждена.");return;}
            execute(()->{
                if(detached)throw new IOException("Сеанс закрыт");
                if(demo()){demo.apply(change);return demo.state();}
                if(direct)return live.edit(before,change,()->detached);
                return PaProtocol.edit(link,before,change);
            },!direct,null,panel);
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
        ask(title,content,demo()?"В демо":bench?"На имитатор":"В DSP",accept);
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
        return getContext().getSharedPreferences("pa-local-"+state.outputs+"-"+Protocol.le(state.identity,16)+"-"+state.serial,Context.MODE_PRIVATE);
    }

    // Prefer a new save, then this version's original slot. Never overwrite legacy files.
    private android.content.SharedPreferences source(int slot){
        String key=key(slot);
        android.content.SharedPreferences current=storage();
        if(current.contains(key))return current;
        long hw=Protocol.le(state.identity,16);
        for(String profile:new String[]{state.firmware,hw+"_11",hw+"_12",hw+"_37"}){
            android.content.SharedPreferences legacy=getContext().getSharedPreferences("pa-"+profile+"-"+state.serial,Context.MODE_PRIVATE);
            if(legacy.contains(key))return legacy;
        }
        return current;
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

    private PaCheckpoint checkpoint(PaProtocol.State before){
        return new PaCheckpoint(context.getNoBackupFilesDir(),before);
    }

    private void withCopy(PaProtocol.State before,ChannelPanel panel,Runnable action){
        if(busy||state!=before||!writable()){if(panel!=null)panel.showWriteRejected();return;}
        busy=true;
        worker.execute(()->{
            boolean saved;
            try{checkpoint(before).save();saved=true;}
            catch(IOException|RuntimeException error){
                Protocol.log(log,"PA: не удалось сохранить копию "+error.getClass().getSimpleName());saved=false;
            }
            boolean ok=saved;
            post(()->{
                busy=false;
                Runnable cancel=()->{if(panel!=null)panel.showNotSent("Команда не отправлена.");render();};
                Runnable proceed=()->{
                    if(state!=before||busy||!writable()){cancel.run();note("Сеанс изменился");return;}
                    action.run();
                };
                if(ok){proceed.run();return;}
                popup=new AlertDialog.Builder(context).setTitle("Не удалось сохранить копию на телефоне")
                    .setMessage("Команды ещё не отправлены. Продолжить без новой копии?")
                    .setNegativeButton("Отмена",(dialog,n)->cancel.run())
                    .setOnCancelListener(dialog->cancel.run())
                    .setPositiveButton("Продолжить без копии",(dialog,n)->proceed.run()).show();
            });
        });
    }

    private void restoreCopy(){
        PaProtocol.State before=state;
        if(!direct||busy||!writable())return;
        busy=true;
        worker.execute(()->{
            try{
                PaEditor.Change change=new PaEditor(before).recall(checkpoint(before).load());
                post(()->{busy=false;offerRecall(before,change,"Последняя копия");});
            }catch(IOException|RuntimeException e){
                post(()->{busy=false;note(e instanceof java.io.FileNotFoundException?
                    "Нет копии этого слота":"Не удалось открыть копию. "+e.getMessage());});
            }
        });
    }

    private void recallLocal(){
        String[] list=new String[12];list[10]="Открыть файл ASW…";
        list[11]="Последняя копия перед изменением · слот "+(state.settings[0]&255);
        for(int i=0;i<10;i++)list[i]=(i+1)+" · "+source(i+1).getString(key(i+1)+"-name","Пусто");
        popup=new AlertDialog.Builder(getContext()).setTitle("Пресеты телефона")
            .setItems(list,(dialog,n)->{
                if(n==10){openAsw.run();return;}
                if(n==11){restoreCopy();return;}
                String packed=source(n+1).getString(key(n+1),null);
                if(packed==null){note("Пустой слот");return;}
                try{
                    PaProtocol.State before=state;
                    PaEditor editor=new PaEditor(before);
                    offerRecall(before,editor.recall(editor.unpack(Base64.decode(packed,Base64.NO_WRAP))),list[n]);
                }catch(IOException|IllegalArgumentException ex){note(ex.getMessage());}
            }).setNegativeButton("Отмена",null).show();
    }

    void offerRecall(PaProtocol.State before,PaEditor.Change change,String label){
        if(!direct||!writable()||state!=before||busy){note("Сеанс изменился. Выберите пресет повторно.");return;}
        if(change.packets.length==0){note("Параметры уже совпадают");return;}
        confirm("Применить «"+label+"» к активному DSP? Команд: "+change.packets.length+
            "."+change.summary+"\n\nВыключите усилители. При обрыве часть изменений может сохраниться. Память слотов DSP не перезаписывается.",
            ()->{
                if(state!=before||busy||!writable()){note("Сеанс изменился");return;}
                withCopy(before,null,()->execute(()->live.edit(before,change,()->detached),false,"DSP подтвердил команды"));
            });
    }

    private void chooseExportSlot(){
        String[] labels=new String[state.names.length];
        for(int i=0;i<labels.length;i++)labels[i]=(i+1)+" · "+state.names[i];
        popup=new AlertDialog.Builder(context).setTitle("Сохранить ячейку в ASW")
            .setItems(labels,(dialog,i)->exportSlot(i+1)).setNegativeButton("Отмена",null).show();
    }

    interface FilesReady {void accept(byte[][] files);}
    void exportAll(FilesReady ready){
        if(busy||!writable()){note("Проверьте подключение и повторите экспорт");return;}
        PaProtocol.State before=state;
        busy=true;render();
        worker.execute(()->{
            try{
                if(live!=null)live.close();
                byte[][] files=PresetArchive.collect(before.names.length,slot->{
                    if(detached)throw new IOException("Сеанс закрыт");
                    return demo()?demo.exportSlot(slot):PaProtocol.exportSlot(link,before,slot);
                });
                post(()->{busy=false;render();ready.accept(files);});
            }catch(IOException|RuntimeException error){
                post(()->{
                    busy=false;
                    if(error instanceof PaProtocol.SlotChanged&&slotChanged!=null){slotChanged.run(((PaProtocol.SlotChanged)error).current,false);return;}
                    render();note("Не удалось прочитать ячейки. "+error.getMessage());
                });
            }
        });
    }

    private void exportSlot(int slot){
        if(busy||detached)return;
        PaProtocol.State before=state;
        busy=true;
        render();
        worker.execute(()->{
            try{
                if(live!=null)live.close();
                byte[] file=demo()?demo.exportSlot(slot):PaProtocol.exportSlot(link,before,slot);
                post(()->{busy=false;render();export.save(file,slot);});
            }catch(IOException|RuntimeException error){
                Protocol.log(log,"PA ASW: "+error.getMessage());
                post(()->{
                    busy=false;
                    if(error instanceof PaProtocol.SlotChanged&&slotChanged!=null){slotChanged.run(((PaProtocol.SlotChanged)error).current,false);return;}
                    render();note("Ошибка чтения ASW. "+error.getMessage());
                });
            }
        });
    }

    private void slots(boolean save){
        if(busy)return;
        if((direct||demo())&&!save){
            PaProtocol.State before=state;
            int count=before.names.length;
            String[] deviceNames=new String[count+(demo()?0:1)];
            if(!demo())deviceNames[count]="Применить пресет с телефона…";
            int active=before.settings[0]&255;
            for(int i=0;i<count;i++)deviceNames[i]=(i+1)+" · "+before.names[i]+(active==i+1?"  ✓":"");
            popup=new AlertDialog.Builder(context).setTitle(demo()?"Пресеты · Демо":"Пресеты DSP")
                .setItems(deviceNames,(dialog,n)->{
                    if(state!=before||busy||detached)return;
                    if(n==count){recallLocal();return;}
                    int slot=n+1;
                    boolean available=slot>=2&&slot!=active;
                    PresetDialogs menu=new PresetDialogs(context,slot);
                    Runnable activate=()->confirm("Переключить DSP на пресет "+slot+"? Несохранённые изменения могут быть потеряны.",
                        ()->{if(state==before)switchRemotePreset(slot);});
                    popup=menu.show(deviceNames[n],slot==active?null:activate,()->exportSlot(slot),
                        available?()->editDeviceSlot(menu,before,slot,false):null,null,
                        available?()->editDeviceSlot(menu,before,slot,true):null,null,null,demo()?null:exportBackups);
                }).setNegativeButton("Отмена",null).show();
            return;
        }
        int count=bench?state.names.length:10;
        String[] names=new String[count+(save?1:0)];
        if(save)names[count]="Экспорт файла ASW…";
        for(int i=0;i<count;i++){
            int slot=i+1;
            String name=bench?state.names[i]:source(slot).getString(key(slot)+"-name","");
            names[i]=slot+" · "+(name.isEmpty()?"Пусто":name)+(bench && (state.settings[0]&255)==slot?"  ✓":"");
        }
        popup=new AlertDialog.Builder(getContext()).setTitle((save?"Сохранить":"Открыть")+
            (demo()?" · Демо":bench?" · Имитатор":" · На телефоне")).setItems(names,(dialog,n)->{
                int slot=n+1;
                if(slot==count+1){
                    LinearLayout f=form();
                    EditText name=field(f,"Название пресета",PaProtocol.name(state.settings,2),false);
                    ask("Экспорт ASW",f,"Выбрать файл",()->export.save(new PaEditor(state).asw(name.getText().toString()),0));
                    return;
                }
                if(save)saveSlot(slot);
                else if(dirty)confirm("Заменить несохранённые настройки?",()->load(slot));
                else load(slot);
            }).setNegativeButton("Отмена",null).show();
    }

    boolean canSwitchRemotePreset(){return writable()&&(direct||bench)&&!busy;}
    void switchRemotePreset(int slot){
        if(!canSwitchRemotePreset()||slot<1||slot>state.names.length||(state.settings[0]&255)==slot)return;
        if(direct){PaProtocol.State before=state;execute(()->{live.close();return PaProtocol.switchSlot(link,before,slot,()->detached);},false,"Пресет DSP проверен");}
        else load(slot);
    }

    private void load(int slot){
        if(!bench)return;
        PaProtocol.State before=state;
        if(demo()){execute(()->{demo.select(slot);return demo.state();},false,null);return;}
        execute(()->PaProtocol.preset(link,before,slot,null),false,"Имитатор · Слот "+slot);
    }

    private void editDeviceSlot(PresetDialogs menu,PaProtocol.State before,int slot,boolean rename){
        popup=menu.edit(before.names[slot-1],rename,demo(),before,(title,skip,failed)->{
            if(detached||state!=before||busy||!writable())return;
            if(demo())execute(()->{
                if(rename)demo.rename(slot,title);else demo.save(slot,title);
                return demo.state();
            },dirty,"Демо · ячейка "+slot);
            else storePaSlot(before,slot,title,rename,skip,failed);
        });
    }

    private void storePaSlot(PaProtocol.State before,int slot,String title,boolean renameOnly,
                             boolean skipBackup,Runnable backupFailed){
        storePaSlot(before,slot,title,renameOnly,skipBackup,backupFailed,null,null);
    }

    void importArchiveSlot(PaProtocol.State before,int slot,byte[] raw,boolean skip,Runnable next,Runnable noCopy){
        if(demo()){
            if(state!=before||busy||!writable())return;
            try{demo.importSlot(slot,raw);state=demo.state();render();next.run();}
            catch(IOException|IllegalArgumentException failure){note(failure.getMessage());}
        }else storePaSlot(before,slot,null,false,skip,noCopy,raw,next);
    }

    private void storePaSlot(PaProtocol.State before,int slot,String title,boolean renameOnly,
                             boolean skipBackup,Runnable backupFailed,byte[] raw,Runnable next){
        if(!direct||busy||!writable()||state!=before){
            note("Сеанс изменился. Команда не отправлена.");return;
        }
        busy=true;
        render();
        worker.execute(()->{
            try{
                live.close();
                PaProtocol.State result=raw!=null?PaProtocol.importSlot(link,before,slot,raw,
                    context.getFilesDir(),skipBackup,log,()->detached||uncertain||state!=before):
                    PaProtocol.storeSlot(link,before,slot,title,renameOnly,
                    context.getFilesDir(),skipBackup,log,()->detached||uncertain||state!=before);
                post(()->{
                    busy=false;state=result;render();
                    if(next!=null)next.run();else note("DSP · слот "+slot+(renameOnly?" переименован":" сохранён"));
                });
            }catch(Protocol.BackupFailure error){
                Protocol.log(log,error.getMessage());
                post(()->{busy=false;render();if(!skipBackup)backupFailed.run();else note(error.getMessage());});
            }catch(IOException|RuntimeException error){
                Protocol.log(log,"PA · слот "+slot+" · "+error.getMessage());
                post(()->{
                    busy=false;
                    if(error instanceof PaProtocol.SlotChanged&&slotChanged!=null){
                        uncertain=true;slotChanged.run(((PaProtocol.SlotChanged)error).current,false);return;
                    }
                    if(!(error instanceof PaProtocol.NotSent))uncertain=true;
                    render();
                    note(uncertain?"Результат не подтверждён. Подключись снова.":error.getMessage());
                });
            }
        });
    }

    private void saveSlot(int slot){
        if(bench&&!demo() && (slot==1 || slot==(state.settings[0]&255))){note("Выберите неактивный слот 2–10");return;}
        PaProtocol.State before=state;
        PaEditor editor=new PaEditor(before);
        LinearLayout f=form();
        EditText name=field(f,"Название пресета",PaProtocol.name(before.settings,2),false);
        boolean replace=bench||source(slot).contains(key(slot));
        ask((replace?"Перезаписать":"Сохранить")+" · Слот "+slot,f,demo()?"В демо":bench?"На имитатор":"На телефон",()->{
            String title=name.getText().toString().trim();
            byte[] data=editor.pack(title);
            execute(()->{
                if(demo()){demo.save(slot,title);return demo.state();}
                if(bench)return PaProtocol.preset(link,before,slot,title);
                if(!storage().edit().putString(key(slot),Base64.encodeToString(data,Base64.NO_WRAP))
                    .putString(key(slot)+"-name",title).commit())throw new IOException("Не удалось сохранить пресет");
                editor.unpack(Base64.decode(storage().getString(key(slot),""),Base64.NO_WRAP));
                return before;
            },false,"Слот "+slot+" сохранён "+(demo()?"в демо":bench?"на имитаторе":"на телефоне"),null,direct);
        });
    }

}
