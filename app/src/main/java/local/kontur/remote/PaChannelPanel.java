package local.kontur.remote;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.Toast;
import android.util.Base64;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.Locale;
import static local.kontur.remote.FriendlyUi.*;

/** Starts in local mode. Direct parameter editing requires an explicit session choice. */
final class PaChannelPanel extends LinearLayout {
    private PaProtocol.State state;
    private final Protocol.Connect link;
    interface Export { void save(byte[] asw); }
    private final Export export;
    private final Executor worker;
    private final boolean bench;
    private boolean busy,dirty,direct,uncertain,localCopy;
    private volatile boolean detached;
    private int detailOffset;
    private AlertDialog popup;
    private final boolean tablet;
    private final Runnable close;
    private final int[] positions = new int[2];
    private Colors colors;
    private boolean wide, outputs = true, mixer;
    private int selected = -1;
    private ScrollView scroll;

    PaChannelPanel(Context context, PaProtocol.State state, boolean tablet, Runnable close,
                   Protocol.Connect link, Executor worker, Export export) {
        super(context);
        this.state = state;
        this.link = link;
        this.export = export;
        this.worker = worker;
        this.bench = PaProtocol.bench(state);
        this.tablet = tablet;
        this.close = close;
        setOrientation(VERTICAL);
        render();
    }

    private int d(int n) { return dp(getContext(), n); }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        boolean landscape = tablet && w >= d(700) && w > h;
        if (wide != landscape) {
            remember();
            wide = landscape;
            post(this::render);
        }
    }

    private void remember() {
        if (selected < 0 && scroll != null) positions[outputs ? 1 : 0] = scroll.getScrollY();
    }

    boolean back() {
        if (busy) return true;
        if (selected < 0) {
            if (dirty) confirm("Закрыть без сохранения изменений?",close);
            else close.run();
            return true;
        }
        selected = -1;
        render();
        return true;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row,new LayoutParams(-1,-2));
        return row;
    }

    private TextView label(LinearLayout parent,String value,int size,int color,boolean bold,float weight) {
        TextView view = text(getContext(),value,size,color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setPadding(d(5),d(4),d(5),d(4));
        parent.addView(view,new LayoutParams(weight == 0 ? -2 : 0,-2,weight));
        return view;
    }

    private Button action(LinearLayout parent,String title,boolean active,Runnable onClick) {
        Button b = button(getContext(),title,active);
        if (!active) paintButton(b,colors.tint,colors.tint,colors.accent,colors.tint);
        b.setOnClickListener(v -> onClick.run());
        LayoutParams lp = new LayoutParams(0,-2,1);
        lp.setMargins(d(3),d(2),d(3),d(2));
        parent.addView(b,lp);
        return b;
    }

    private void group(boolean out) {
        if (outputs == out) return;
        remember();
        outputs = out;
        render();
    }

    private void render() {
        removeAllViews();
        colors = wide ? TABLET_DARK : colors(getContext());
        setBackgroundColor(colors.paper);
        setPadding(d(9),d(4),d(9),0);
        LinearLayout header = row(this);
        Button arrow = button(getContext(),"←",false);
        arrow.setContentDescription("Назад");
        arrow.setTextSize(21);
        arrow.setPadding(0,0,0,0);
        arrow.setTextColor(colors.ink);
        arrow.setBackgroundColor(colors.paper);
        arrow.setOnClickListener(v -> back());
        header.addView(arrow,new LayoutParams(d(48),d(48)));
        LinearLayout title = column(getContext());
        header.addView(title,new LayoutParams(0,-2,1));
        label(title,"Kontur Remote",18,colors.ink,true,0);
        label(title,(state.outputs == 12 ? "PA8" : "PA6")+" · "+
                (bench||direct?"Пресет "+state.settings[0]:PaProtocol.name(state.settings,2)),
                14,colors.muted,false,0);
        TextView badge = label(header,busy?"Проверка…":(bench?"Имитатор":direct?"DSP":uncertain?"Нет связи":"Локально ▾")+(dirty?" *":""),
                13,colors.dark ? 0xfffdd797 : 0xff805000,true,0);
        badge.setPadding(d(9),d(6),d(9),d(6));
        badge.setBackground(surface(getContext(),colors.dark ? 0xff493e2b : 0xffffefd0,16,0));
        if(!bench){
            badge.setMinimumHeight(d(44));
            badge.setGravity(Gravity.CENTER);
            badge.setOnClickListener(v->mode());
        }
        if (selected < 0) {
            LinearLayout tabs = row(this);
            action(tabs,"Входы   14",!outputs,()->group(false)).setSelected(!outputs);
            action(tabs,"Выходы   "+state.outputs,outputs,()->group(true)).setSelected(outputs);
            LinearLayout presets=row(this);
            action(presets,"Пульт",false,this::remote);
            action(presets,"Пресеты",false,()->slots(false));
            action(presets,"Сохранить",false,()->slots(true));
        }
        scroll = new ScrollView(getContext());
        addView(scroll,new LayoutParams(-1,0,1));
        LinearLayout body = column(getContext());
        scroll.addView(body);
        if (selected >= 0) {
            details(card(body),selected);
            ScrollView detail=scroll;
            detail.post(()->detail.scrollTo(0,detailOffset));
            return;
        }
        int count = outputs ? state.outputs : 14;
        LinearLayout left = body, right = body;
        if (wide) {
            LinearLayout columns = row(body);
            columns.setGravity(Gravity.TOP);
            left = column(getContext());
            right = column(getContext());
            columns.addView(left,new LayoutParams(0,-2,1));
            columns.addView(right,new LayoutParams(0,-2,1));
        }
        for (int i=0;i<count;i++) channel(card(i<count/2 ? left : right),i+(outputs ? 14 : 0));
        ScrollView target = scroll;
        int offset = positions[outputs ? 1 : 0];
        target.post(()->target.scrollTo(0,offset));
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = column(getContext());
        c.setBackground(surface(getContext(),colors.surface,15,0));
        c.setPadding(d(8),d(7),d(8),d(8));
        LayoutParams lp = new LayoutParams(-1,-2);
        lp.setMargins(d(4),d(9),d(4),d(2));
        parent.addView(c,lp);
        return c;
    }

    private String code(int i) { return i<14 ? "IN "+(i+1) : "OUT "+(i-13); }
    private String number(double value,int places) {
        return String.format(new Locale("ru"),"%."+places+"f",value);
    }
    private void channel(LinearLayout card,int i) {
        LinearLayout top = row(card);
        label(top,code(i),13,colors.accent,true,0).setBackground(surface(getContext(),colors.tint,7,0));
        label(top,state.channelName(i),16,colors.ink,true,1);
        ImageView mute = new ImageView(getContext());
        mute.setImageResource(state.muted(i) ? android.R.drawable.ic_lock_silent_mode :
                android.R.drawable.ic_lock_silent_mode_off);
        mute.setColorFilter(state.muted(i) ? colors.red : colors.muted);
        mute.setContentDescription(state.muted(i) ? "Звук выключен" : "Звук включён");
        mute.setPadding(d(10),d(10),d(10),d(10));
        mute.setOnClickListener(v->apply(e->e.mute(i,!state.muted(i))));
        top.addView(mute,new LayoutParams(d(48),d(48)));
        LinearLayout summary = row(card);
        double delay = state.delayMs(i);
        String gain = state.gainDb(i)==Double.NEGATIVE_INFINITY ? "−∞" : number(state.gainDb(i),1);
        label(summary,gain+" дБ"+(Double.isNaN(delay) ? "" : "   ·   "+number(delay,2)+" мс"),
                15,colors.muted,false,1);
        label(summary,state.inverted(i) ? "Фаза 180°" : "Фаза 0°",14,colors.muted,false,0);
        LinearLayout actions = row(card);
        if (i>=14) action(actions,"Микшер",false,()->open(i,true));
        action(actions,"Настройка",false,()->open(i,false));
    }

    private void open(int i,boolean routes) {
        if(busy)return;
        detailOffset=0;
        remember();
        selected = i;
        mixer = routes;
        render();
    }

    @Override protected void onDetachedFromWindow(){
        detached=true;
        if(popup!=null)popup.dismiss();
        super.onDetachedFromWindow();
    }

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
        remember();
        if(selected>=0)detailOffset=scroll.getScrollY();
        busy=true;
        render();
        worker.execute(()->{
            try{
                PaProtocol.State result=op.run();
                post(()->{
                    busy=false;
                    state=result;
                    dirty=changed;
                    render();
                    if(success!=null)note(success);
                });
            }catch(IOException|RuntimeException error){
                post(()->{
                    busy=false;
                    if(direct){direct=false;uncertain=true;}
                    render();
                    note(uncertain?"Запись не подтверждена. Подключитесь снова. "+error.getMessage():error.getMessage());
                });
            }
        });
    }

    private void apply(Edit edit){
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
                if(send)return PaProtocol.directEdit(link,before,change,()->detached);
                return bench?PaProtocol.edit(link,before,change):editor.copy(change.data);
            },!send,send?"DSP · Изменение проверено":!bench&&!dirty?"Изменения только на телефоне. DSP не изменён.":null);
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

    private double read(EditText text){
        try{
            double value=Double.parseDouble(text.getText().toString().trim().replace(',','.'));
            if(Double.isFinite(value))return value;
        }catch(NumberFormatException ignored){}
        throw new IllegalArgumentException("Введите число");
    }

    private Spinner choice(LinearLayout form,String[] options,int current){
        Spinner list=new Spinner(getContext());
        list.setAdapter(new ArrayAdapter<>(getContext(),android.R.layout.simple_spinner_dropdown_item,options));
        list.setSelection(current);
        list.setMinimumHeight(d(48));
        form.addView(list);
        return list;
    }

    private CheckBox enabled(LinearLayout form,boolean checked){
        CheckBox b=new CheckBox(getContext());
        b.setText("Включено");
        b.setChecked(checked);
        form.addView(b);
        return b;
    }

    private void ask(String title,LinearLayout content,Runnable accept){
        ask(title,content,bench?"На имитатор":direct?"В DSP":"Локально",accept);
    }

    private void ask(String title,LinearLayout content,String action,Runnable accept){
        if(busy)return;
        ScrollView view=new ScrollView(getContext());
        view.addView(content);
        popup=new AlertDialog.Builder(getContext()).setTitle(title).setView(view)
            .setNegativeButton("Отмена",null).setPositiveButton(action,
                (dialog,n)->{try{accept.run();}catch(IllegalArgumentException error){note(error.getMessage());}}).show();
    }

    private void value(int i,boolean delay){
        LinearLayout f=form();
        EditText input=field(f,delay?"Задержка, мс":"Усиление, дБ",
                number(delay?state.delayMs(i):state.gainDb(i),delay?3:2),true);
        ask(code(i),f,()->apply(e->delay?e.delay(i,read(input)):e.gain(i,read(input))));
    }

    private void band(int i,int j){
        int p=new PaEditor(state).eqPosition(i,j);
        LinearLayout f=form();
        CheckBox on=enabled(f,state.settings[p+20]==0);
        Spinner type=choice(f,new String[]{"PEQ","High Shelf","Low Shelf","All Pass 2","All Pass 1"},state.settings[p+21]);
        EditText hz=field(f,"Частота, Гц",Double.toString(state.eq(i,j,0)),true);
        EditText q=field(f,"Q",Double.toString(state.eq(i,j,1)),true);
        EditText gain=field(f,"Усиление, дБ",Double.toString(state.eq(i,j,2)),true);
        ask(code(i)+" · EQ "+(j+1),f,()->apply(e->e.eq(i,j,read(hz),read(q),read(gain),
                type.getSelectedItemPosition(),!on.isChecked())));
    }

    private void filter(int i,boolean hp){
        int p=new PaEditor(state).filterPosition(i,hp);
        LinearLayout f=form();
        CheckBox on=enabled(f,state.settings[p+80]==0);
        Spinner family=choice(f,new String[]{"Linkwitz–Riley","Butterworth","Bessel"},state.settings[p+81]);
        EditText hz=field(f,"Частота, Гц",Double.toString(state.crossoverHz(i,hp)),true);
        EditText order=field(f,"Порядок",Integer.toString(state.settings[p+82]),true);
        ask(code(i)+(hp?" · ФВЧ":" · ФНЧ"),f,()->apply(e->{
            double n=read(order);
            if(n!=Math.rint(n))throw new IllegalArgumentException("Укажите целый порядок");
            return e.filter(i,hp,read(hz),family.getSelectedItemPosition(),(int)n,on.isChecked());
        }));
    }

    private android.content.SharedPreferences storage(){
        return getContext().getSharedPreferences("pa-"+state.firmware+"-"+state.serial,Context.MODE_PRIVATE);
    }

    private String key(int slot){return "preset-"+slot;}

    private void remote(){
        if(busy)return;
        popup=new AlertDialog.Builder(getContext()).setTitle("Пульт · "+(bench?"Имитатор":direct?"DSP":"На телефоне"))
            .setItems(new String[]{"Общая громкость","Источники · активные входы"},(dialog,n)->{
                if(n==0){
                    LinearLayout f=form();
                    EditText delta=field(f,"Изменить все выходы на одинаковое число дБ. Баланс сохраняется.","-1",true);
                    ask("Общая громкость",f,()->apply(e->e.volume(read(delta))));
                }else inputSelection();
            }).setNegativeButton("Отмена",null).show();
    }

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
            apply(e->e.inputs(enabledMask));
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
            (bench?" · Имитатор":" · На телефоне")).setItems(names,(dialog,n)->{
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
        execute(()->bench?PaProtocol.preset(link,before,slot,null):
                new PaEditor(before).unpack(Base64.decode(storage().getString(key(slot),""),Base64.NO_WRAP)),
                false,(bench?"Имитатор":"Локальная копия")+" · Слот "+slot);
    }

    private void saveSlot(int slot){
        if(bench && (slot==1 || slot==state.settings[0])){note("Выберите неактивный слот 2–10");return;}
        PaProtocol.State before=state;
        PaEditor editor=new PaEditor(before);
        LinearLayout f=form();
        EditText name=field(f,"Название пресета",PaProtocol.name(before.settings,2),false);
        boolean replace=bench||storage().contains(key(slot));
        ask((replace?"Перезаписать":"Сохранить")+" · Слот "+slot,f,bench?"На имитатор":"На телефон",()->{
            String title=name.getText().toString().trim();
            byte[] data=editor.pack(title);
            execute(()->{
                if(bench)return PaProtocol.preset(link,before,slot,title);
                if(!storage().edit().putString(key(slot),Base64.encodeToString(data,Base64.NO_WRAP))
                    .putString(key(slot)+"-name",title).commit())throw new IOException("Не удалось сохранить пресет");
                PaProtocol.State saved=editor.unpack(Base64.decode(storage().getString(key(slot),""),Base64.NO_WRAP));
                return localCopy?saved:before;
            },false,"Слот "+slot+" сохранён "+(bench?"на имитаторе":"на телефоне"));
        });
    }

    private void details(LinearLayout parent,int i) {
        label(parent,code(i)+" · "+state.channelName(i),18,colors.ink,true,0);
        if (mixer) {
            label(parent,"Микшер",16,colors.accent,true,0);
            for (int j=0;j<14;j++) {
                LinearLayout line = row(parent);
                label(line,code(j)+" · "+state.channelName(j),15,colors.ink,false,1);
                boolean on = state.routed(j,i);
                final int input=j;
                Button toggle=button(getContext(),on ? "Вкл" : "Выкл",on);
                toggle.setOnClickListener(v->apply(e->e.route(input,i,!on)));
                line.addView(toggle);
            }
            return;
        }
        LinearLayout controls=row(parent);
        action(controls,"Усиление "+number(state.gainDb(i),1)+" дБ",false,()->value(i,false));
        if(!Double.isNaN(state.delayMs(i)))
            action(controls,"Задержка "+number(state.delayMs(i),2)+" мс",false,()->value(i,true));
        LinearLayout switches=row(parent);
        action(switches,state.muted(i)?"Звук выкл":"Звук вкл",state.muted(i),()->apply(e->e.mute(i,!state.muted(i))));
        action(switches,state.inverted(i)?"Фаза 180°":"Фаза 0°",state.inverted(i),()->apply(e->e.polarity(i,!state.inverted(i))));
        if (i>=14) {
            label(parent,"Частоты фильтров",16,colors.accent,true,0);
            LinearLayout cuts=row(parent);
            for(boolean hp:new boolean[]{true,false}){
                boolean on=state.settings[new PaEditor(state).filterPosition(i,hp)+80]==0;
                action(cuts,(hp?"ФВЧ ":"ФНЧ ")+number(state.crossoverHz(i,hp),1)+" Гц"+(on?"":" · выкл"),
                    on,()->filter(i,hp));
            }
        }
        label(parent,"Эквалайзер",16,colors.accent,true,0);
        for (int j=-1;j<state.bands(i);j++) {
            LinearLayout line = row(parent);
            boolean heading = j<0;
            int color = heading ? colors.muted : colors.ink;
            label(line,heading ? "№" : ""+(j+1),14,color,heading,0.5f);
            label(line,heading ? "Гц" : number(state.eq(i,j,0),1),14,color,heading,1.4f);
            label(line,heading ? "Q" : number(state.eq(i,j,1),2),14,color,heading,1);
            label(line,heading ? "дБ" : number(state.eq(i,j,2),1),14,color,heading,1);
            if(!heading){
                final int band=j;
                line.setMinimumHeight(d(48));
                line.setOnClickListener(v->band(i,band));
                if(state.settings[new PaEditor(state).eqPosition(i,j)+20]!=0)line.setAlpha(0.55f);
            }
        }
    }
}
