package local.kontur.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.List;

final class PresetDialogs {
    interface Save { void run(String name,boolean skipBackup,Runnable failed); }

    private final Activity context;
    private final List<String> labels=new ArrayList<>();
    private final List<Runnable> actions=new ArrayList<>();
    private final String cell;

    PresetDialogs(Activity context,int slot){
        this.context=context;
        cell=" ["+slot+"]";
    }

    private void add(String label,Runnable action){
        if(action!=null){labels.add(label);actions.add(action);}
    }

    AlertDialog show(String heading,Runnable activate,Runnable export,Runnable save,
                     Runnable load,Runnable rename,Runnable current,Runnable importCurrent,Runnable backups){
        add("Вызвать пресет из ячейки"+cell,activate);
        add("Сохранить пресет из ячейки"+cell+" в файл",export);
        add("Сохранить текущий пресет в ячейку"+cell,save);
        add("Загрузить пресет из файла в ячейку"+cell,load);
        add("Переименовать пресет из ячейки"+cell,rename);
        add("Сохранить текущие настройки в ASW",current);
        add("Загрузить в активные настройки",importCurrent);
        add("Копии перед записью",backups);
        return new AlertDialog.Builder(context).setTitle(heading)
            .setItems(labels.toArray(new String[0]),(d,n)->actions.get(n).run())
            .setNegativeButton("Отмена",null).show();
    }

    AlertDialog edit(String name,boolean rename,boolean demo,PaProtocol.State pa,Save save){
        EditText field=new EditText(context);
        field.setSingleLine(true);
        field.setText(name);
        field.selectAll();
        AlertDialog dialog=new AlertDialog.Builder(context)
            .setTitle((rename?"Переименовать пресет из ячейки":"Сохранить текущий пресет в ячейку")+cell)
            .setMessage((demo?"Демо. ":"")+(rename?"Новое имя пресета":"Содержимое ячейки"+cell+" будет заменено. Имя пресета"))
            .setView(field).setNegativeButton("Отмена",null)
            .setPositiveButton(rename?"Переименовать":"Сохранить",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String title=field.getText().toString().trim();
            try{
                if(pa==null)Protocol.presetNamePacket(title);
                else new PaEditor(pa).named(title);
            }catch(IllegalArgumentException ex){field.setError(ex.getMessage());return;}
            dialog.dismiss();
            save.run(title,false,()->new AlertDialog.Builder(context)
                .setTitle("Не удалось сохранить копию ячейки"+cell)
                .setMessage("Команда не отправлена. Продолжить без резервной копии?")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Продолжить без копии",(a,b)->save.run(title,true,()->{})).show());
        }));
        dialog.show();
        return dialog;
    }
}
