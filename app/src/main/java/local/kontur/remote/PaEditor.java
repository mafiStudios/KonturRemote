package local.kontur.remote;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Arrays;

/** Edits a copy. A change contains both the expected ASW and its bench message. */
final class PaEditor {
    static final Charset TEXT = Charset.forName("windows-1251");
    static int tag(int i){return i<8?149+323*i:i<14?2733+310*(i-8):4611+1044*(i-14);}
    final PaProtocol.State state;
    private final PaProtocol.Preview preview;
    PaEditor(PaProtocol.State s) { state=s; preview=new PaProtocol.Preview(s); }

    static final class Change {
        final PaProtocol.State source;
        final boolean mapped;
        final byte[] data, message;
        final byte[][] packets;
        private Change(PaProtocol.State source,byte[] data,byte[] message,boolean mapped) {
            this.source=source; this.data=data; this.message=message; this.mapped=mapped;
            this.packets=new byte[][]{message};
        }
        private Change(PaProtocol.State source,byte[] data,java.util.List<byte[]> packets) {
            this.source=source;this.data=data;this.packets=packets.toArray(new byte[0][]);
            this.message=null;this.mapped=true;
        }
    }

    private Change scalar(byte[] cmd) {
        byte[] data=state.settings.clone();
        int offset=2+(ByteBuffer.wrap(cmd).order(ByteOrder.LITTLE_ENDIAN).getShort(8)&65535);
        System.arraycopy(cmd,15,data,offset,cmd[10]);
        return new Change(state,data,cmd,true);
    }

    private Change group(java.util.List<byte[]> commands) {
        byte[] data=state.settings.clone();
        for(byte[] cmd:commands){
            int offset=2+(ByteBuffer.wrap(cmd).order(ByteOrder.LITTLE_ENDIAN).getShort(8)&65535);
            System.arraycopy(cmd,15,data,offset,cmd[10]);
        }
        return new Change(state,data,commands);
    }

    // Apply the same dB delta to every output. Never clip a subset of the channels.
    Change volume(double delta) {
        if(!(delta>=-60 && delta<=12))throw new IllegalArgumentException("Изменение от −60 до +12 дБ");
        java.util.List<byte[]> commands=new java.util.ArrayList<>();
        for(int i=14;i<14+state.outputs;i++){
            double gain=state.gainDb(i);
            if(gain==Double.NEGATIVE_INFINITY)continue;
            double next=gain+delta;
            if(!(next>=-60.001 && next<=12.001))
                throw new IllegalArgumentException("OUT "+(i-13)+" выйдет за пределы −60…+12 дБ");
            commands.add(preview.gain(10,i,Math.max(-60,Math.min(12,next))));
        }
        return group(commands);
    }

    // Mute deselected inputs before opening any selected ones. Keep mixer routes intact.
    Change inputs(int enabled) {
        if(enabled<0||enabled>=1<<14)throw new IllegalArgumentException("Недопустимый набор входов");
        java.util.List<byte[]> commands=new java.util.ArrayList<>();
        for(boolean mute:new boolean[]{true,false})for(int i=0;i<14;i++){
            if(((enabled&(1<<i))==0)==mute && state.muted(i)!=mute)
                commands.add(preview.mute(10,i,mute));
        }
        return group(commands);
    }
    Change mute(int i,boolean on) { return scalar(preview.mute(10,i,on)); }
    Change polarity(int i,boolean on) { return scalar(preview.polarity(10,i,on)); }
    Change gain(int i,double db) {
        if (!(db>=-60 && db<=12)) throw new IllegalArgumentException("Усиление от −60 до +12 дБ");
        return scalar(preview.gain(10,i,db));
    }
    Change delay(int i,double ms) {
        if (!(ms>=0 && ms<=100)) throw new IllegalArgumentException("Задержка от 0 до 100 мс");
        return scalar(preview.delay(10,i,(int)Math.round(ms*96)));
    }
    Change route(int input,int output,boolean on) { return scalar(preview.route(10,input,output,on)); }

    int eqPosition(int i,int band) {
        if(band<0 || band>=state.bands(i)) throw new IllegalArgumentException("Полоса EQ");
        return state.gainTag(i)+(i>=8 && i<14 ? 18 : 31)+48*band;
    }
    int filterPosition(int i,boolean hp) {
        if(i<14) throw new IllegalArgumentException("Срезы только на выходах");
        return state.gainTag(i)+(hp ? 753 : 846);
    }
    Change eq(int i,int band,double hz,double q,double db,int type,boolean bypass) {
        int p=eqPosition(i,band);
        int[] values=PeqPreview.coefficients(PeqPreview.Type.fromCode(type),hz,q,db);
        if(bypass) values=new int[]{0,0,1<<24,0,0};
        byte[] data=state.settings.clone();
        ByteBuffer out=ByteBuffer.wrap(data);
        out.position(p+20);
        out.put((byte)(bypass?1:0)).put((byte)type).putDouble(hz).putDouble(q).putDouble(db);
        int base=ByteBuffer.wrap(data).getShort(eqPosition(i,0)-2)&65535;
        int addr=ByteBuffer.wrap(data).getShort(p-2)&65535;
        return coefficients(data,p,new int[][]{values},addr==base+5*band && type==0);
    }
    Change filter(int i,boolean hp,double hz,int family,int order,boolean enabled) {
        int p=filterPosition(i,hp);
        if(!(hz>=5 && hz<=22000) || !OutputControl.supportedFilterType(family,order))
            throw new IllegalArgumentException("Проверьте частоту 5–22000 Гц и порядок фильтра");
        int[][] stages=new int[4][];
        for(int j=0;j<4;j++) stages[j]=OutputControl.filterCoefficients(hz,hp,enabled,family,order,j);
        byte[] data=state.settings.clone();
        ByteBuffer out=ByteBuffer.wrap(data);
        out.position(p+80);
        out.put((byte)(enabled?0:1)).put((byte)family).put((byte)order).putDouble(hz);
        return coefficients(data,p,stages,true);
    }
    private Change coefficients(byte[] data,int p,int[][] stages,boolean mapped) {
        int count=stages.length;
        ByteBuffer asw=ByteBuffer.wrap(data);
        // The byte before the 16-bit address belongs to the preceding band's gain.
        int addr=asw.getShort(p-2)&0xffff;
        if(addr==0 || addr+5*count>0x1000000) throw new IllegalArgumentException("Адрес фильтра");
        ByteBuffer wire=ByteBuffer.allocate(count==1?61:136);
        wire.order(ByteOrder.LITTLE_ENDIAN).putShort((short)(p-2)).order(ByteOrder.BIG_ENDIAN);
        wire.put((byte)count).put((byte)5).put((byte)(count==1?0:255));
        asw.position(p);
        for(int j=0;j<count;j++){
            PeqPreview.requireStableFeedback(stages[j]);
            wire.put((byte)0x60).put((byte)0);
            for(int k:stages[j]) { wire.putInt(k); asw.putInt(k); }
            wire.putInt(addr+5*j).putInt(5);
        }
        wire.put(data,p+20*count,wire.remaining());
        return new Change(state,data,wire.array(),mapped);
    }

    PaProtocol.State copy(byte[] data) throws IOException {
        return new PaProtocol.State(state.identity,data.clone(),state.slots,state.meters);
    }

    // Prepare the entire recall before sending anything. Ignore the local title only.
    Change recall(PaProtocol.State saved) throws IOException {
        PaProtocol.requireMap(state);
        PaProtocol.requireMap(saved);
        if(!Arrays.equals(state.identity,saved.identity))throw new IOException("Другой процессор PA");
        Restore plan=new Restore(state);
        byte[] wanted=saved.settings.clone();
        System.arraycopy(state.settings,0,wanted,0,34);
        // Close paths before changing levels, and open the new paths last.
        for(int i=0;i<14+state.outputs;i++)
            if(!state.muted(i)&&saved.muted(i))plan.add(plan.editor.mute(i,true));
        for(int i=14;i<14+state.outputs;i++)for(int j=0;j<14;j++)
            if(state.routed(j,i)&&!saved.routed(j,i))plan.add(plan.editor.route(j,i,false));
        for(int i=0;i<14+state.outputs;i++){
            if(state.inverted(i)!=saved.inverted(i))plan.add(plan.editor.polarity(i,saved.inverted(i)));
            if(state.gainDb(i)!=saved.gainDb(i))plan.add(plan.editor.gain(i,saved.gainDb(i)));
            if(Double.compare(state.delayMs(i),saved.delayMs(i))!=0)
                plan.add(plan.editor.delay(i,saved.delayMs(i)));
            for(int j=0;j<state.bands(i);j++){
                int p=eqPosition(i,j);
                if(different(wanted,p,46))plan.add(plan.editor.eq(i,j,saved.eq(i,j,0),
                    saved.eq(i,j,1),saved.eq(i,j,2),wanted[p+21],wanted[p+20]!=0));
            }
            if(i>=14)for(boolean hp:new boolean[]{true,false}){
                int p=filterPosition(i,hp);
                if(different(wanted,p,91))plan.add(plan.editor.filter(i,hp,saved.crossoverHz(i,hp),
                        wanted[p+81],wanted[p+82],wanted[p+80]==0));
            }
        }
        for(int i=14;i<14+state.outputs;i++)for(int j=0;j<14;j++)
            if(!state.routed(j,i)&&saved.routed(j,i))plan.add(plan.editor.route(j,i,true));
        for(int i=0;i<14+state.outputs;i++)
            if(state.muted(i)&&!saved.muted(i))plan.add(plan.editor.mute(i,false));
        if(!Arrays.equals(plan.editor.state.settings,wanted))
            throw new IOException("В пресете есть неподдерживаемые изменения. Команды не отправлены.");
        return new Change(state,wanted,plan.commands);
    }

    private boolean different(byte[] other,int offset,int length){
        for(int i=offset;i<offset+length;i++)if(other[i]!=state.settings[i])return true;
        return false;
    }

    private static final class Restore {
        PaEditor editor;
        final java.util.List<byte[]> commands=new java.util.ArrayList<>();
        Restore(PaProtocol.State s){editor=new PaEditor(s);}
        void add(Change edit)throws IOException{
            if(!edit.mapped||edit.message==null||edit.source!=editor.state)
                throw new IOException("Неизвестный параметр в пресете PA");
            commands.add(edit.message);
            editor=new PaEditor(editor.copy(edit.data));
        }
    }

    static final class Batch extends Protocol.EditSet {
        private final PaProtocol.State source;
        private PaEditor editor;
        private final java.util.ArrayList<byte[]> packets=new java.util.ArrayList<>();
        private final boolean direct;
        Batch(PaProtocol.State s,boolean direct){source=s;editor=new PaEditor(s);this.direct=direct;}
        private void add(Change c)throws IOException{
            if(Arrays.equals(editor.state.settings,c.data))return;
            if(direct&&!c.mapped)throw new IOException("Параметр доступен только локально");
            packets.add(c.message);
            editor=new PaEditor(editor.copy(c.data));
        }
        Change finish(){return new Change(source,editor.state.settings,packets);}
        void gain(int i,double db)throws IOException{add(editor.gain(i,db));}
        void mute(int i,boolean off)throws IOException{add(editor.mute(i,off));}
        void polarity(int i,boolean inv)throws IOException{add(editor.polarity(i,inv));}
        void delay(int i,int samples)throws IOException{add(editor.delay(i,samples/96.0));}
        void equalizer(int i,Protocol.PeqEdit e)throws IOException{
            add(editor.eq(i,e.band-1,e.hz,e.q,e.db,e.type.ordinal(),e.bypass));
        }
        void filter(int i,boolean hp,boolean on,double hz,int family,int order)throws IOException{
            add(editor.filter(i,hp,hz,family,order,on));
        }
        void mixer(int i,long[] levels)throws IOException{
            for(int j=0;j<levels.length;j++){
                if(levels[j]==Snapshot.value(editor.state.settings,tag(i)+944+4*j))continue;
                if(levels[j]<0||levels[j]>1<<24)throw new IOException("Уровень микшера PA");
                byte[] cmd=editor.preview.route(10,j,i,levels[j]!=0);
                ByteBuffer.wrap(cmd).putInt(15,(int)levels[j]);
                ByteBuffer.wrap(cmd).order(ByteOrder.LITTLE_ENDIAN).putInt(2,(int)Protocol.crc(cmd,6));
                if(direct && levels[j]!=0 && levels[j]!=(1<<24))throw new IOException("Для PA подтверждено только включение маршрута");
                add(editor.scalar(cmd));
            }
        }
        void rename(int i,String name)throws IOException{
            if(direct)throw new IOException("Переименование PA доступно локально");
            byte[] d=editor.state.settings.clone();
            System.arraycopy(editor.named(name),2,d,tag(i)-44,32);
            editor=new PaEditor(editor.copy(d));
        }
        void compressor(int i,Protocol.CompressorSettings c){throw new IllegalArgumentException("Нет компрессора PA");}
        void compressorTime(int i,double[] v)throws IOException{throw new IOException("Нет компрессора PA");}
        void digitalInput(boolean coax)throws IOException{throw new IOException("SPDIF PA недоступен");}
    }

    byte[] named(String name) {
        name=name.trim();
        byte[] title=name.getBytes(TEXT);
        if(title.length==0 || title.length>31 || name.indexOf(0)>=0 || !name.equals(new String(title,TEXT)))
            throw new IllegalArgumentException("Имя пресета — от 1 до 31 символа Windows-1251");
        byte[] data=state.settings.clone();
        Arrays.fill(data,2,34,(byte)0);
        System.arraycopy(title,0,data,2,title.length);
        return data;
    }

    byte[] asw(String name) {
        return Arrays.copyOfRange(named(name),2,state.settings.length);
    }

    // Local slots preserve a checksum, identity and the unmodified snapshot layout.
    byte[] pack(String name) {
        byte[] data=named(name);
        ByteBuffer out=ByteBuffer.allocate(4+128+data.length);
        out.putInt(0).put(state.identity).put(data);
        out.putInt(0,(int)Protocol.crc(out.array(),4));
        return out.array();
    }
    PaProtocol.State unpack(byte[] saved) throws IOException {
        if(saved.length!=132+state.settings.length || ByteBuffer.wrap(saved).getInt()!=(int)Protocol.crc(saved,4) ||
                !Arrays.equals(Arrays.copyOfRange(saved,4,132),state.identity))
            throw new IOException("Повреждённый или несовместимый пресет PA");
        byte[] data=Arrays.copyOfRange(saved,132,saved.length);
        data[0]=state.settings[0];
        return copy(data);
    }
}
