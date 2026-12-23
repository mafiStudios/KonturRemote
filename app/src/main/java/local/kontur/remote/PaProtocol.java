package local.kontur.remote;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.Arrays;

/** PA protocol revision 2. Offsets in the channel map are relative to the ASW body. */
final class PaProtocol {
    private static final Charset TEXT = Charset.forName("windows-1251");
    private final DataInputStream input;
    private final OutputStream output;
    private final Socket socket;
    private long deadline;
    private final Protocol.CommandTiming timing=new Protocol.CommandTiming();
    private int number = 10;

    PaProtocol(Socket socket) throws IOException {
        this.socket = socket;
        input = new DataInputStream(socket.getInputStream());
        output = socket.getOutputStream();
        deadline = System.nanoTime() + Protocol.DOWNLOAD_TOTAL_TIMEOUT_MS * 1000000L;
    }

    private byte[] read(int size) throws IOException {
        return timing.reply(input, socket, size, Protocol.SETTINGS_BLOCK_TIMEOUT_MS, deadline, "PA");
    }

    private static byte[] service(int status, int number, int id) {
        return new byte[]{(byte) 0xae, (byte) status, (byte) number, (byte) id,
                (byte) (0xae + status + number + id)};
    }

    private void expect(int status, int id) throws IOException {
        if (!Arrays.equals(read(5), service(status, number, id))) {
            throw new IOException("Неверное подтверждение PA, пакет " + number);
        }
    }

    // 0x24 carries an active-slot byte after the channel levels. The trailer
    // varies by model. The distinct 0x25 format is not used by the controls.
    static boolean knownLevels(int outputs,long size){
        return outputs==10 ? size==123 || size==125 : outputs==12 && size==133;
    }

    private static final class UnknownLevels extends IOException {}

    byte[] readData(int op, int expected) throws IOException {
        if (op != 0x41 && op != 0x43 && op != 0x24 && op != 0x25) {
            throw new IOException("Неизвестная команда чтения PA");
        }
        return transfer(Protocol.frame(op, new byte[]{(byte) number}),expected);
    }

    private byte[] transfer(byte[] request,int expected) throws IOException {
        Protocol.send(output, request);
        expect(5, 0);
        byte[] length = read(5);
        if (length[4] != (byte) (length[0] + length[1] + length[2] + length[3]))
            throw new IOException("Повреждён заголовок PA");
        long announced=Protocol.le(length,0);
        if(request[1]==0x24){
            if(!knownLevels(expected==133?12:10,announced))throw new UnknownLevels();
            expected=(int)announced;
        }else if(announced!=expected){
            throw new IOException("Неверный размер ответа PA");
        }
        byte[] result = new byte[expected];
        int position = 0;
        int id = 0;
        while (position < expected) {
            int count = Math.min(position == 0 ? 498 : 503, expected - position);
            byte[] block = read(count + 4);
            Protocol.check(block);
            System.arraycopy(block, 4, result, position, count);
            position += count;
            number = (number + 1) & 255;
            if (position < expected) {
                id = id == 0 ? 11 : id + 1;
                Protocol.send(output, service(5, number, id));
                expect(5, id);
            }
        }
        Protocol.send(output, service(7, number, id));
        expect(7, 0);
        number = (number + 1) & 255;
        return result;
    }

    static String name(byte[] data, int offset) {
        int end = offset;
        while (end < offset + 32 && data[end] != 0) end++;
        return new String(data, offset, end - offset, TEXT).trim();
    }

    static final class State {
        final String model, firmware;
        final long serial;
        final byte[] settings, meters, identity, slots;
        final String[] names = new String[10];
        final int outputs;

        State(byte[] identity, byte[] settings, byte[] slots, byte[] meters) throws IOException {
            validateIdentity(identity);
            this.identity = identity.clone();
            this.slots = slots.clone();
            model = Protocol.identificationModel(identity);
            firmware = Protocol.firmwareVersion(identity);
            serial = Protocol.le(identity, 4);
            outputs = model.equals("Kontur Audio PA8") ? 12 : 10;
            if (settings.length != (outputs == 12 ? 17123 : 15031) || slots.length != 320 ||
                    (meters.length!=0 && !knownLevels(outputs,meters.length))) throw new IOException("Размер данных PA");
            this.settings = settings;
            this.meters = meters;
            if (settings[0] < 1 || settings[0] > 10 || settings[1] != 0 ||
                    (meters.length!=0 && meters[4 * (14 + outputs)] != settings[0])) {
                throw new IOException("Активный пресет PA изменился");
            }
            for (int i = 0; i < names.length; i++) names[i] = name(slots, i * 32);
            for (int i = 0; i < 14 + outputs; i++) {
                int p = gainTag(i);
                if (settings[p] != 16 || settings[p+1] != 0 || settings[p-10] != 17 ||
                        settings[p-9] != 0 || (i >= 14 && (settings[p+937] != 7 || settings[p+939] != 14))) {
                    throw new IOException("Неизвестная карта каналов PA");
                }
            }
        }

        int gainTag(int i) {
            if (i < 0 || i >= 14 + outputs) throw new IndexOutOfBoundsException();
            return PaEditor.tag(i);
        }

        String channelName(int i) { return name(settings, gainTag(i) - 44); }
        int bands(int i) { gainTag(i); return i < 14 ? 5 : 15; }
        double eq(int i, int band, int field) {
            if (band < 0 || band >= bands(i) || field < 0 || field > 2) throw new IndexOutOfBoundsException();
            int p = gainTag(i);
            // Frequency, Q, gain in dB. Digital inputs omit the delay record.
            return ByteBuffer.wrap(settings).getDouble(p + (i >= 8 && i < 14 ? 40 : 53) + 48*band + 8*field);
        }
        double crossoverHz(int i, boolean highPass) {
            if (i < 14) throw new IndexOutOfBoundsException();
            return ByteBuffer.wrap(settings).getDouble(gainTag(i) + (highPass ? 836 : 929));
        }
        boolean routed(int input, int output) {
            if (input < 0 || input >= 14 || output < 14) throw new IndexOutOfBoundsException();
            return settings[gainTag(output) + 944 + 4*input] != 0;
        }
        boolean muted(int i) { return settings[gainTag(i) - 5] == 0; }
        boolean inverted(int i) { return settings[gainTag(i) - 1] != 0; }
        double gainDb(int i) {
            long raw = ByteBuffer.wrap(settings).getInt(gainTag(i) + 5) & 0xffffffffL;
            return 20 * Math.log10(raw / 16777216.0);
        }
        double delayMs(int i) {
            int p = gainTag(i);
            return settings[p + 11] == 4 ? ByteBuffer.wrap(settings).getInt(p + 16) / 96.0 : Double.NaN;
        }
    }

    /** Encode ASW offsets and DSP addresses without opening a connection. */
    static final class Preview {
        private final State state;
        Preview(State state) { this.state = state; }

        byte[] mute(int number, int channel, boolean muted) {
            int word = muted ? 0 : (state.inverted(channel) ? -1 : 1) << 24;
            return scalar(number, channel, state.gainTag(channel)-5, 0x11, word, false);
        }
        byte[] polarity(int number, int channel, boolean inverted) {
            int word = state.muted(channel) ? 0 : (inverted ? -1 : 1) << 24;
            return scalar(number, channel, state.gainTag(channel)-5, 0x12, word, inverted);
        }
        byte[] gain(int number, int channel, double db) {
            double raw = Math.pow(10, db/20) * 16777216;
            if (!(raw >= 1 && raw <= Integer.MAX_VALUE)) throw new IllegalArgumentException();
            return scalar(number, channel, state.gainTag(channel)+5, 0x10, (int)Math.round(raw), false);
        }
        byte[] delay(int number, int channel, int samples) {
            if (samples < 0 || Double.isNaN(state.delayMs(channel))) throw new IllegalArgumentException();
            return scalar(number, channel, state.gainTag(channel)+16, 4, samples, false);
        }
        byte[] route(int number, int input, int output, boolean on) {
            if (output < 14 || input < 0 || input >= 14) throw new IllegalArgumentException();
            int base = state.gainTag(output)+944;
            byte[] b = scalar(number, output, base, 7, on ? 1 << 24 : 0, false);
            ByteBuffer v = ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            v.putShort(8,(short)(base-2+4*input));
            int address = (ByteBuffer.wrap(state.settings).getInt(base-4)&0xffffff)+input;
            if (address>0xffffff) throw new IllegalArgumentException();
            b[12]=(byte)(address>>>16); b[13]=(byte)(address>>>8); b[14]=(byte)address;
            v.putInt(2,(int)Protocol.crc(b,6));
            return b;
        }
        private byte[] scalar(int number, int channel, int pos, int type, int word, boolean inverted) {
            if (number < 0 || number > 255) throw new IllegalArgumentException();
            int size = type == 0x12 ? 5 : 4;
            ByteBuffer b = ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            b.put((byte)0x7b).put((byte)0x20).putInt(0).put((byte)number).put((byte)(size+7));
            b.putShort((short)(pos-2)).putShort((short)size).put(state.settings, pos-3, 3);
            b.order(java.nio.ByteOrder.BIG_ENDIAN).putInt(word);
            if (size == 5) b.put((byte)(inverted ? 1 : 0));
            b.put((byte)type).put((byte)Protocol.wireChannel(channel,14));
            b.order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(2, (int)Protocol.crc(b.array(), 6));
            return b.array();
        }
    }

    static boolean bench(State s) {
        return "KR-PA-BENCH-0001".equals(new String(s.identity,112,16,java.nio.charset.StandardCharsets.US_ASCII));
    }

    private static void seal(byte[] b) {
        ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(2,(int)Protocol.crc(b,6));
    }

    private byte[] request(int op,int param) {
        byte[] b=new byte[32];
        b[0]=123; b[1]=(byte)op; b[6]=(byte)number; b[7]=(byte)param;
        seal(b);
        return b;
    }

    // Only the bench can use 0x40. Its intermediate ACKs are not verified on hardware.
    private void upload(int op,int slot,byte[] payload) throws IOException {
        byte[] header=request(op,0);
        ByteBuffer v=ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        v.putInt(7,payload.length).putInt(11,op==0x40 ? slot : payload.length);
        seal(header);
        timing.sendPacket(output,header);
        expect(8,0);
        int id=11;
        for(int p=0;p<payload.length;p+=503,id++) {
            number=(number+1)&255;
            int size=Math.min(503,payload.length-p);
            byte[] block=new byte[size+4];
            System.arraycopy(payload,p,block,4,size);
            ByteBuffer.wrap(block).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt((int)Protocol.crc(block,4));
            timing.sendPacket(output,service(6,number,id));
            timing.sendPacket(output,block);
            expect(p+size==payload.length ? 7 : 6,id);
        }
        number=(number+1)&255;
    }

    private static void same(byte[] expected,byte[] actual) throws IOException {
        if(!Arrays.equals(expected,actual)) throw new IOException("Данные PA изменились. Подключитесь снова.");
    }

    static State edit(Protocol.Connect link,State before,PaEditor.Change change) throws IOException {
        if(change==null) throw new IllegalArgumentException();
        return transaction(link,before,change,0,null,null);
    }
    static State preset(Protocol.Connect link,State before,int slot,String saveAs) throws IOException {
        if(slot<1 || slot>10 || (saveAs!=null && (slot==1 || slot==before.settings[0])))
            throw new IOException("Выберите другой слот 2–10");
        return transaction(link,before,null,slot,saveAs,null);
    }

    // Exact tag/address fingerprints of the independent KADSP PA6/PA8 ASW profiles.
    // Excludes names, gain, delay samples, coefficients and every editable value.
    static void requireMap(State s) throws IOException {
        validateIdentity(s.identity);
        if(s.serial==0 || s.serial==0xffffffffL)throw new IOException("Нет серийного номера PA");
        java.security.MessageDigest hash;
        try{hash=java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
        byte[] d=s.settings;
        hash.update(d,34,6);
        for(int i=0;i<14+s.outputs;i++){
            int p=s.gainTag(i);
            boolean digital=i>=8 && i<14;
            hash.update(d,p-10,5);
            hash.update(d,p,5);
            hash.update(d,p+9,digital?9:7);
            if(!digital)hash.update(d,p+20,11);
            for(int j=1;j<s.bands(i);j++)hash.update(d,p+(digital?18:31)+48*j-2,2);
            if(i>=14){
                hash.update(d,p+749,4);
                hash.update(d,p+844,2);
                hash.update(d,p+937,7);
            }
        }
        String expected=s.outputs==12
            ?"a42ba71b5a35646149b71c9ab51ca2ada0759934d41b163e03ee86448a1555d0"
            :"8e60c5e4a6b4092dadb337036c6905bbc1af0af68167522ae39f00c6352de0d9";
        if(!expected.equals(Protocol.hex(hash.digest())))throw new IOException("Адреса PA отличаются от карты KADSP. Запись запрещена.");
    }

    static boolean canControl(State state) {
        try {
            requireMap(state);
            return true;
        } catch (IOException incompatible) {
            return false;
        }
    }

    private static void validateEdit(State before,PaEditor.Change change,Protocol.WriteCancelled cancelled)throws IOException{
        requireMap(before);
        if(bench(before)||change==null||change.source!=before||!change.mapped)
            throw new IOException("Для этого параметра доступно только локальное редактирование");
        if(change.packets.length>before.outputs*16+(14+before.outputs)*19)
            throw new IOException("Слишком много команд PA");
        for(byte[] packet:change.packets)if(packet.length!=32 && packet.length!=61 && packet.length!=136)
            throw new IOException("Неизвестный формат PA");
        if(cancelled==null||cancelled.requested())throw new IOException("Сеанс закрыт");
    }

    private void sendEdit(PaEditor.Change change,Protocol.WriteCancelled cancelled)throws IOException{
        for(byte[] packet:change.packets){
            if(cancelled!=null && cancelled.requested())throw new IOException("Запись прервана");
            if(packet.length!=32){upload(0x28,0,packet);continue;}
            byte[] cmd=packet.clone();
            cmd[6]=(byte)number;
            seal(cmd);
            timing.sendPacket(output,cmd);
            expect(8,0);
            number=(number+1)&255;
        }
    }

    // Owned by the device worker. A failed write is never replayed.
    static final class Live implements AutoCloseable {
        private final Protocol.Connect link;
        private final Protocol.Log log;
        private PaProtocol pa;
        private byte[] meters;
        Live(Protocol.Connect link,Protocol.Log log){this.link=link;this.log=log;}
        public void close(){
            if(pa!=null)try{pa.socket.close();}catch(IOException ignored){}
            pa=null;
            meters=null;
        }
        byte[] poll(State state)throws IOException{
            try{
                if(pa==null){
                    long start=System.nanoTime();
                    Socket socket=link.open();
                    try{
                        pa=new PaProtocol(socket);
                        socket.setTcpNoDelay(true);
                        Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
                        byte[] id=pa.read(128);
                        link.verifyIdentity(id);
                        same(state.identity,id);
                    }catch(IOException|RuntimeException error){
                        try{socket.close();}catch(IOException ignored){}
                        throw error;
                    }
                    Protocol.log(log,"PA: соединение и идентификация "+(System.nanoTime()-start)/1000000+" мс");
                }
                pa.deadline=System.nanoTime()+550000000L;
                if(state.meters.length==0)return meters=state.meters;
                meters=pa.readData(0x24,state.meters.length);
                if(meters[4*(14+state.outputs)]!=state.settings[0])throw new IOException("Сменился пресет PA");
                return meters;
            }catch(IOException|RuntimeException error){close();throw error;}
        }
        State edit(State state,PaEditor.Change change,Protocol.WriteCancelled cancelled)throws IOException{
            validateEdit(state,change,cancelled);
            if(pa==null)poll(state);
            try{
                pa.deadline=System.nanoTime()+Protocol.DOWNLOAD_TOTAL_TIMEOUT_MS*1000000L;
                pa.timing.reset();
                try{pa.sendEdit(change,cancelled);}
                finally{Protocol.log(log,"PA: "+pa.timing.report());}
                return new State(state.identity,change.data,state.slots,meters);
            }catch(IOException|RuntimeException error){close();throw error;}
        }
    }

    static State directEdit(Protocol.Connect link,State before,PaEditor.Change change,Protocol.WriteCancelled cancelled) throws IOException {
        validateEdit(before,change,cancelled);
        return transaction(link,before,change,0,null,cancelled);
    }

    static State switchSlot(Protocol.Connect link,State before,int slot,Protocol.WriteCancelled cancelled) throws IOException {
        requireMap(before);
        if(bench(before)||slot<1||slot>10||cancelled==null||cancelled.requested())
            throw new IOException("Недоступный слот PA");
        return transaction(link,before,null,slot,null,cancelled);
    }

    private static State transaction(Protocol.Connect link,State before,PaEditor.Change change,
                                     int slot,String saveAs,Protocol.WriteCancelled cancelled) throws IOException {
        boolean direct=cancelled!=null;
        validateIdentity(before.identity);
        if(direct){
            if(saveAs!=null || (change==null ? slot<1||slot>10 : slot!=0))
                throw new IOException("Перезапись слота PA заблокирована");
        }else if(!bench(before)) throw new IOException("Запись PA доступна только на имитаторе");
        try(Socket socket=link.open()){
            if(!direct && !socket.getInetAddress().isLoopbackAddress()) throw new IOException("Требуется локальный имитатор");
            PaProtocol pa=new PaProtocol(socket);
            Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
            byte[] id=pa.read(128);
            link.verifyIdentity(id);
            same(before.identity,id);
            int n=before.settings.length;
            socket.setTcpNoDelay(true);
            byte[] meters=before.meters.length==0?before.meters:pa.readData(0x24,before.meters.length);
            if(meters.length!=0 && meters[4*(14+before.outputs)]!=before.settings[0])throw new IOException("Сменился пресет PA");
            if(direct && (cancelled.requested()||Thread.currentThread().isInterrupted())) throw new IOException("Запись отменена");
            if(change!=null){
                pa.sendEdit(change,cancelled);
                // Advance the local snapshot only after every packet was acknowledged.
                return new State(id,change.data,before.slots,meters);
            }
            if(saveAs==null){
                // Slot selection itself returns the entire new snapshot.
                byte[] selected=pa.transfer(pa.request(0x45,slot),n);
                if(selected[0]!=slot)throw new IOException("Смена пресета PA не подтверждена");
                State result=new State(id,selected,pa.readData(0x43,320),meters.length==0?meters:pa.readData(0x24,meters.length));
                if(direct)requireMap(result);
                return result;
            }
            // Only the local bench can overwrite a stored slot.
            same(before.settings,pa.readData(0x41,n));
            same(before.slots,pa.readData(0x43,320));
            byte[] stored=pa.transfer(pa.request(0x41,slot),n);
            same(Arrays.copyOfRange(before.slots,32*(slot-1),32*slot),Arrays.copyOfRange(stored,2,34));
            byte[] named=new PaEditor(before).named(saveAs);
            byte[] payload=new byte[n+2];
            ByteBuffer.wrap(payload).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(n+2).put(named,2,n-2);
            pa.upload(0x40,slot,payload);
            same(named,pa.transfer(pa.request(0x41,slot),n));
            byte[] actual=pa.readData(0x41,n);
            same(before.settings,actual);
            byte[] slots=pa.readData(0x43,320);
            if(!name(slots,32*(slot-1)).equals(saveAs.trim()))
                throw new IOException("Имя пресета не подтверждено");
            return new State(id,actual,slots,pa.readData(0x24,before.meters.length));
        }
    }

    private static void validateIdentity(byte[] identity) throws IOException {
        if(identity==null||identity.length!=128)throw new IOException("Неполная идентификация PA");
        String model = Protocol.identificationModel(identity);
        boolean pa8 = model.equals("Kontur Audio PA8");
        if ((!pa8 && !model.equals("Kontur Audio PA6")) || identity[95] != 2 ||
                Protocol.le(identity, 66) != (pa8 ? 104 : 96)) {
            throw new IOException("Неизвестная конфигурация PA");
        }
    }

    // The diagnostic capture opens a fresh connection for each operation.
    private static byte[] fetch(Protocol.Connect connect, byte[] expected, int op, int size) throws IOException {
        try (Socket socket = connect.open()) {
            PaProtocol pa = new PaProtocol(socket);
            Protocol.send(pa.output, Protocol.frame(0x30, new byte[0]));
            byte[] identity = pa.read(128);
            connect.verifyIdentity(identity);
            validateIdentity(identity);
            if (!Arrays.equals(identity, expected)) throw new IOException("Изменилась идентификация PA");
            return pa.readData(op, size);
        }
    }

    static State download(Protocol.Connect connect, byte[] identity) throws IOException {
        validateIdentity(identity);
        boolean pa8 = Protocol.identificationModel(identity).equals("Kontur Audio PA8");
        byte[] settings = fetch(connect, identity, 0x41, pa8 ? 17123 : 15031);
        byte[] names = fetch(connect, identity, 0x43, 320);
        byte[] meters;
        try{meters=fetch(connect,identity,0x24,pa8?133:123);}
        catch(UnknownLevels unavailable){meters=new byte[0];}
        return new State(identity, settings, names, meters);
    }
}
