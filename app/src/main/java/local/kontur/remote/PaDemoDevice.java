package local.kontur.remote;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Isolated, in-memory PA demo. No network target or hardware writes. */
final class PaDemoDevice {
    private final byte[] identity=new byte[128],names=new byte[320];
    private final byte[][] slots=new byte[10][];
    private PaProtocol.State current;

    PaDemoDevice(InputStream asset)throws IOException{
        try(DataInputStream input=new DataInputStream(asset)){
            input.readFully(identity);
            int size=Protocol.identificationModel(identity).equals("Kontur Audio PA8")?17123:15031;
            byte[] initial=new byte[size];
            input.readFully(initial,2,size-2);
            if(input.read()!=-1)throw new IOException("Размер демопрофиля PA");
            for(int i=0;i<10;i++){
                byte[] title=("Демо "+(i+1)).getBytes(PaEditor.TEXT);
                System.arraycopy(title,0,names,i*32,title.length);
                slots[i]=initial.clone();
                slots[i][0]=(byte)(i+1);
                java.util.Arrays.fill(slots[i],2,34,(byte)0);
                System.arraycopy(title,0,slots[i],2,title.length);
            }
        }
        select(1);
        PaProtocol.requireMap(current);
    }

    PaProtocol.State state(){return current;}

    void apply(PaEditor.Change change)throws IOException{
        if(change.source!=current)throw new IOException("Демо уже изменилось");
        current=new PaEditor(current).copy(change.data);
    }

    byte[] exportSlot(int slot)throws IOException{
        if(slot<1||slot>slots.length)throw new IOException("Неизвестный слот");
        return java.util.Arrays.copyOfRange(slots[slot-1],2,slots[slot-1].length);
    }

    void select(int slot)throws IOException{
        if(slot<1||slot>10)throw new IOException("Неизвестный слот");
        int index=(int)Protocol.le(identity,66);
        if(index!=96&&index!=104)throw new IOException("Размер демопрофиля PA");
        byte[] meters=new byte[index+29];
        meters[index]=(byte)slot;
        current=new PaProtocol.State(identity,slots[slot-1].clone(),names.clone(),meters);
    }

    void rename(int slot,String title)throws IOException{
        if(slot<2||slot>slots.length||slot==(current.settings[0]&255))
            throw new IOException("Выберите неактивный слот со второго");
        byte[] named=new PaEditor(current).named(title);
        System.arraycopy(named,2,slots[slot-1],2,32);
        System.arraycopy(named,2,names,(slot-1)*32,32);
        current=new PaProtocol.State(identity,current.settings.clone(),names.clone(),current.meters);
    }

    void importSlot(int slot,byte[] asw)throws IOException{
        if(slot<2||slot>slots.length||slot==(current.settings[0]&255))
            throw new IOException("Выберите неактивный слот со второго");
        byte[] data=PaProtocol.importSnapshot(current,asw);
        data[0]=(byte)slot;
        byte[] updated=names.clone();
        System.arraycopy(data,2,updated,(slot-1)*32,32);
        PaProtocol.State next=new PaProtocol.State(identity,current.settings.clone(),updated,current.meters);
        slots[slot-1]=data;
        System.arraycopy(updated,0,names,0,names.length);
        current=next;
    }

    void save(int slot,String title)throws IOException{
        if(slot<1||slot>10)throw new IOException("Неизвестный слот");
        byte[] data=new PaEditor(current).named(title);
        data[0]=(byte)slot;
        slots[slot-1]=data;
        System.arraycopy(data,2,names,(slot-1)*32,32);
        current=new PaProtocol.State(identity,slot==current.settings[0]?data.clone():current.settings.clone(),names.clone(),current.meters);
    }
}
