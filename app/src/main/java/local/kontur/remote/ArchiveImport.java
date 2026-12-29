package local.kontur.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.*;
import java.io.*;
import java.util.*;

final class ArchiveImport {
    interface Validate { String title(byte[] raw) throws IOException; }
    interface Write { void send(int slot,byte[] raw,boolean skipBackup,Runnable confirmed,Runnable backupFailed); }

    static final class Row {
        final byte[] raw;
        final String label;
        final int original;
        final boolean valid;
        int slot;
        Row(byte[] data,int index,Validate validate){
            raw=data;
            original=index;
            String text;
            boolean ok;
            try { text=validate.title(data);ok=true; }
            catch(IOException|IllegalArgumentException ex){text="Недоступно · "+ex.getMessage();ok=false;}
            label=text;valid=ok;
        }
    }

    static void read(InputStream input,String model,List<Row> rows,Validate validate)throws IOException{
        if(input==null)throw new IOException("Нет доступа к файлу");
        int size=model.equals("PA8")?17121:model.equals("PA6")?15029:15003;
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        byte[] block=new byte[4096];
        for(int n;(n=input.read(block))!=-1;){
            if(buffer.size()+n>10+10*(size+6))throw new IOException("Слишком большой файл пресетов");
            buffer.write(block,0,n);
        }
        byte[] file=buffer.toByteArray();
        if(file.length==size)rows.add(new Row(file,0,validate));
        else{
            byte[][] items=PresetArchive.readKapaAsw(model,new ByteArrayInputStream(file));
            for(int i=0;i<items.length;i++)rows.add(new Row(items[i],i+1,validate));
        }
    }

    static void choose(Activity activity,List<Row> rows,String[] names,int active,boolean demo,Write write){
        List<Integer> slots=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        for(int i=2;i<=names.length;i++)if(i!=active){
            slots.add(i);labels.add("["+i+"] "+names[i-1]);
        }
        if(slots.isEmpty()||active<1||active>names.length){
            Toast.makeText(activity,"Активная ячейка не подтверждена",Toast.LENGTH_LONG).show();return;
        }
        ScrollView scroll=new ScrollView(activity);
        LinearLayout form=new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int margin=(int)(16*activity.getResources().getDisplayMetrics().density);
        form.setPadding(margin,0,margin,0);scroll.addView(form);
        TextView hint=new TextView(activity);
        hint.setText("Выбери пресеты и целевые ячейки. Первая и активная ячейки защищены.");
        form.addView(hint);
        List<CheckBox> checks=new ArrayList<>();
        List<Spinner> targets=new ArrayList<>();
        for(int i=0;i<rows.size();i++){
            Row row=rows.get(i);
            CheckBox check=new CheckBox(activity);
            check.setText((row.original>0?row.original:i+1)+" · "+row.label);
            check.setEnabled(row.valid);
            checks.add(check);form.addView(check);
            Spinner target=new Spinner(activity);
            target.setAdapter(new ArrayAdapter<>(activity,android.R.layout.simple_spinner_dropdown_item,labels));
            int selected=row.original>0?slots.indexOf(row.original):i;
            boolean available=row.valid&&selected>=0&&selected<slots.size();
            target.setSelection(available?selected:0);
            check.setChecked(available);target.setEnabled(available);
            check.setOnCheckedChangeListener((v,on)->target.setEnabled(on));
            targets.add(target);
            if(row.valid)form.addView(target);
        }
        AlertDialog dialog=new AlertDialog.Builder(activity)
            .setTitle(demo?"Загрузка пресетов · Демо":"Загрузка пресетов на устройство")
            .setView(scroll).setNegativeButton("Отмена",null).setPositiveButton("Далее",null).create();
        dialog.setOnShowListener(ignored->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            List<Row> chosen=new ArrayList<>();
            Set<Integer> used=new HashSet<>();
            StringBuilder summary=new StringBuilder();
            for(int i=0;i<rows.size();i++){
                if(!checks.get(i).isChecked())continue;
                Row row=rows.get(i);
                row.slot=slots.get(targets.get(i).getSelectedItemPosition());
                if(!used.add(row.slot)){
                    Toast.makeText(activity,"Ячейка "+row.slot+" выбрана дважды",Toast.LENGTH_LONG).show();return;
                }
                summary.append("[").append(row.slot).append("] ").append(names[row.slot-1]).append(" → ").append(row.label).append("\n");
                chosen.add(row);
            }
            if(chosen.isEmpty()){Toast.makeText(activity,"Выбери хотя бы один пресет",Toast.LENGTH_SHORT).show();return;}
            if(!demo)summary.append("\nПеред заменой сохраняется копия. При обрыве часть ячеек может измениться.");
            new AlertDialog.Builder(activity).setTitle(demo?"Заменить в демо?":"Заменить пресеты в DSP?")
                .setMessage(summary).setNegativeButton("Назад",null)
                .setPositiveButton("Начать загрузку",(d,n)->{
                    dialog.dismiss();next(activity,chosen,0,false,write);
                }).show();
        }));
        dialog.show();
    }

    private static void next(Activity activity,List<Row> rows,int index,boolean skipBackup,Write write){
        if(activity.isFinishing()||activity.isDestroyed())return;
        if(index==rows.size()){
            Toast.makeText(activity,"Подтверждено ячеек: "+index,Toast.LENGTH_LONG).show();return;
        }
        Row row=rows.get(index);
        write.send(row.slot,row.raw,skipBackup,()->next(activity,rows,index+1,false,write),()->
            new AlertDialog.Builder(activity).setTitle("Нет копии ячейки "+row.slot)
                .setMessage("Подтверждено ячеек: "+index+". Запись этой ячейки ещё не начата.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Продолжить без копии",(d,n)->next(activity,rows,index,true,write)).show());
    }
}
