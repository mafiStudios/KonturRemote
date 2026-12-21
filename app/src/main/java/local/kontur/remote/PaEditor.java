package local.kontur.remote;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.Arrays;

/** Edits a copy. A change contains both the expected ASW and its bench message. */
final class PaEditor {
    static final Charset TEXT = Charset.forName("windows-1251");
    final PaProtocol.State state;
    private final PaProtocol.Preview preview;
    PaEditor(PaProtocol.State s) { state=s; preview=new PaProtocol.Preview(s); }

    static final class Change {
        final PaProtocol.State source;
        final boolean mapped;
        final byte[] data, message;
        private Change(PaProtocol.State source,byte[] data,byte[] message,boolean mapped) {
            this.source=source; this.data=data; this.message=message; this.mapped=mapped;
        }
    }

    private Change scalar(byte[] cmd) {
        byte[] data=state.settings.clone();
        int offset=2+(ByteBuffer.wrap(cmd).order(ByteOrder.LITTLE_ENDIAN).getShort(8)&65535);
        System.arraycopy(cmd,15,data,offset,cmd[10]);
        // Only the first mixer input has a directly recorded address.
        boolean mapped=true;
        if(cmd[19]==7 && cmd[10]==4){
            mapped=false;
            for(int i=14;i<14+state.outputs;i++)if(offset==state.gainTag(i)+944)mapped=true;
        }
        return new Change(state,data,cmd,mapped);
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
        return coefficients(data,p,new int[][]{values},band==0 && type==0);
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
