package local.kontur.remote;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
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
    private int replyTimeout=Protocol.SETTINGS_BLOCK_TIMEOUT_MS;
    private final Protocol.CommandTiming timing=new Protocol.CommandTiming();
    private int number = 10;

    PaProtocol(Socket socket) throws IOException {
        this.socket = socket;
        input = new DataInputStream(socket.getInputStream());
        output = socket.getOutputStream();
        deadline = System.nanoTime() + Protocol.DOWNLOAD_TOTAL_TIMEOUT_MS * 1000000L;
    }

    private byte[] read(int size) throws IOException {
        return timing.reply(input, socket, size, replyTimeout, deadline, "PA");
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

    // 0x24 and 0x25 share the level prefix and the two-byte preset number.
    // Their optional feedback can change length even within one session.
    static boolean supportedMeters(byte[] id,int outputs){
        return u16(id,68)==0 && u16(id,66)==4*(14+outputs);
    }

    static boolean knownLevels(int outputs,long size){
        return (outputs==10||outputs==12) && size>=4*(14+outputs)+2 && size<=MAX_TRANSFER;
    }

    private static final long POLL_NANOS=550_000_000L;
    static final int EDIT_CONNECT_MS=1000;
    private static final long EDIT_HANDSHAKE_NANOS=1_000_000_000L;
    private static final long EXTENDED_NANOS=3_000_000_000L;
    // First block holds 498 bytes. Following block IDs run from 11 to 255.
    private static final int MAX_TRANSFER=498+245*503;
    static String describe(byte[] id){
        return "HW "+Protocol.le(id,16)+", FW "+Protocol.le(id,20)+", ADAU "+Protocol.le(id,24)
            +", выходной протокол "+Protocol.le(id,8)+", транспорт "+(id[95]&255)
            +", минимум ПО "+Protocol.le(id,12)+", пресеты "+u16(id,28)
            +", уровни "+u16(id,66)+", компрессия "+u16(id,68);
    }

    static int activeSlot(byte[] identity,byte[] data)throws IOException{
        int offset=u16(identity,66);
        if(u16(identity,68)!=0 || data.length<offset+2)throw new IOException("Неизвестный формат уровней PA");
        return u16(data,offset);
    }

    // Never interpret an unknown extension as a channel. The raw exchange
    // remains available in the diagnostic archive.
    static String feedback(byte[] identity,byte[] data){
        int at=u16(identity,66)+2;
        StringBuilder info=new StringBuilder();
        while(at<data.length){
            int flag=data[at++]&255;
            int size;
            if(flag==3)size=10;
            else if(flag==4)size=4;
            else if(flag>=1 && flag<=7 && at+2<=data.length){
                size=u16(data,at);
                at+=2;
            }else return info+" ?"+flag;
            if(size>data.length-at)return info+" ?"+flag;
            info.append(" ").append(flag).append("/").append(size);
            at+=size;
        }
        return info.toString();
    }

    private static int u16(byte[] data,int offset){
        return (data[offset]&255)|((data[offset+1]&255)<<8);
    }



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
        if(announced==0||announced>MAX_TRANSFER)throw new IOException("Неверная длина пакета PA");
        if(request[1]==0x24||request[1]==0x25||request[1]==0x43||request[1]==0x41&&expected==0){
            expected=(int)announced;
        }else if(announced!=expected){
            if(request[1]==0x41||request[1]==0x45)throw Protocol.settingsSizeError(announced,expected,"Неверный размер ответа PA");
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
        final String[] names;
        final int outputs;

        State(byte[] identity, byte[] settings, byte[] slots, byte[] meters) throws IOException {
            validateIdentity(identity);
            this.identity = identity.clone();
            this.slots = slots.clone();
            model = Protocol.identificationModel(identity);
            firmware = Protocol.firmwareVersion(identity);
            serial = Protocol.le(identity, 4);
            outputs = model.equals("Kontur Audio PA8") ? 12 : 10;
            int expectedSize=outputs==12?17123:15031;
            if(settings.length!=expectedSize)throw Protocol.settingsSizeError(settings.length,expectedSize,"Размер данных PA");
            if (slots.length==0 || slots.length%32!=0 || slots.length/32>255 ||
                    (meters.length!=0 && !knownLevels(outputs,meters.length))) throw new IOException("Размер данных PA");
            names=new String[slots.length/32];
            int declared=u16(identity,28);
            if(declared!=0 && declared!=names.length)throw new IOException("Список пресетов PA неполный");
            this.settings = settings;
            this.meters = meters;
            if ((settings[0]&255) < 1 || (settings[0]&255) > names.length || settings[1] != 0 ||
                    (meters.length!=0 && activeSlot(identity,meters) != (settings[0]&255))) {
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
            return Snapshot.value(settings,gainTag(output)+944+4*input)!=0;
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

    // The slot ACK sequence was verified with KADSP on a simulator, not on physical PA hardware.
    private void upload(int op,int slot,byte[] payload) throws IOException {
        byte[] header=request(op,0);
        ByteBuffer v=ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        v.putInt(7,payload.length).putInt(11,op==0x40||op==0x44 ? slot : payload.length);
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
            if((op==0x40 || (op==0x28 && payload.length==136)) && p+size==payload.length){
                byte[] reply=read(5);
                if(!Arrays.equals(reply,service(7,number,id)) && !Arrays.equals(reply,service(9,number,id)))
                    throw new IOException(op==0x40?"Неверное подтверждение пресета PA":"Неверное подтверждение кроссовера PA");
            }else expect(p+size==payload.length ? 7 : 9,id);
        }
        number=(number+1)&255;
    }

    private static void sameDevice(byte[] expected,byte[] actual)throws IOException{
        if(!Arrays.equals(expected,actual))
            throw new IOException("Изменился ответ идентификации PA. Подключитесь снова для проверки карты.");
    }

    private static void same(byte[] expected,byte[] actual) throws IOException {
        if(!Arrays.equals(expected,actual)) throw new IOException("Данные PA изменились. Подключитесь снова.");
    }

    static State edit(Protocol.Connect link,State before,PaEditor.Change change) throws IOException {
        if(change==null) throw new IllegalArgumentException();
        return transaction(link,before,change,0,null,null);
    }
    static State preset(Protocol.Connect link,State before,int slot,String saveAs) throws IOException {
        if(slot<1 || slot>before.names.length || (saveAs!=null && (slot==1 || slot==(before.settings[0]&255))))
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

    private boolean editAttempted;
    private void sendEdit(PaEditor.Change change,Protocol.WriteCancelled cancelled)throws IOException{
        editAttempted=false;
        replyTimeout=1000;
        for(byte[] packet:change.packets){
            if(cancelled!=null && cancelled.requested())throw new IOException("Запись прервана");
            if(packet.length!=32){editAttempted=true;upload(0x28,0,packet);continue;}
            byte[] cmd=packet.clone();
            cmd[6]=(byte)number;
            seal(cmd);
            editAttempted=true;
            timing.sendPacket(output,cmd);
            expect(8,0);
            number=(number+1)&255;
        }
    }

    static final class SlotChanged extends IOException {
        final State current;
        SlotChanged(){this((State)null);}
        SlotChanged(State current){
            super("На процессоре изменились настройки или пресет. Команда не отправлена.");
            this.current=current;
        }
        SlotChanged(IOException cause){
            super("Переключение пресета PA не подтверждено. Команду не повторяем.",cause);
            current=null;
        }
    }

    static final class NotSent extends IOException {
        NotSent(String message,IOException cause){super(message,cause);}
        NotSent(IOException cause){super("Слот PA не подтверждён. Команда не отправлена.",cause);}
    }

    // Owned by the device worker. A failed write is never replayed.
    static final class Live implements AutoCloseable {
        private final Protocol.Connect link;
        private final Protocol.Log log;
        private PaProtocol pa;
        private byte[] meters;
        private boolean needsSlotCheck, confirmedBySnapshot;
        private boolean pendingWrite;
        boolean consumePendingWrite(){
            boolean pending=pendingWrite;
            pendingWrite=false;
            return pending;
        }
        private long lastExtended;
        interface Clock {long now();}
        private final Clock scheduleClock;

        private final int[] reported=new int[2];
        int meterCommand(long now){
            if(now-lastExtended>=EXTENDED_NANOS){
                lastExtended=now;
                return 0x25;
            }
            return 0x24;
        }
        Live(Protocol.Connect link,Protocol.Log log){this(link,log,System::nanoTime);}
        Live(Protocol.Connect link,Protocol.Log log,Clock clock){this.link=link;this.log=log;this.scheduleClock=clock;}
        public void close(){
            // After a disconnect the preset may have changed even if meters never carried a slot.
            if(pa!=null){
                needsSlotCheck=true;
                try{pa.socket.close();}catch(IOException ignored){}
            }
            pa=null;
            confirmedBySnapshot=false;
            meters=null;
        }
        byte[] poll(State state)throws IOException{
            return poll(state,false);
        }
        private byte[] poll(State state,boolean manual)throws IOException{
            needsSlotCheck|=state.meters.length!=0;
            int op=0x24;
            try{
                if(pa==null){
                    long start=System.nanoTime();
                    Socket socket;
                    try{socket=manual?link.openForEdit():link.open();}
                    catch(IOException unavailable){
                        Protocol.log(log,"PA: подключение TCP за "+(System.nanoTime()-start)/1000000+" мс не удалось: "+unavailable.getMessage());
                        if(manual)throw new NotSent(unavailable);
                        throw unavailable;
                    }
                    try{
                        pa=new PaProtocol(socket);
                        lastExtended=scheduleClock.now();
                        pa.deadline=manual?System.nanoTime()+EDIT_HANDSHAKE_NANOS:start+POLL_NANOS;
                        socket.setTcpNoDelay(true);
                        Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
                        byte[] id=pa.read(128);
                        link.verifyIdentity(id);
                        sameDevice(state.identity,id);
                    }catch(IOException|RuntimeException error){
                        Protocol.log(log,"PA: ошибка идентификации 0x30 через "+(System.nanoTime()-start)/1000000+" мс: "+error.getMessage());
                        try{socket.close();}catch(IOException ignored){}
                        throw error;
                    }
                    Protocol.log(log,"PA: соединение и идентификация "+(System.nanoTime()-start)/1000000+" мс");
                }
                else {
                    long now=System.nanoTime();
                    pa.deadline=now+POLL_NANOS;
                    op=meterCommand(scheduleClock.now());
                }
                if(!supportedMeters(state.identity,state.outputs))return meters=new byte[0];
                try{meters=pa.readData(op,0);}
                catch(java.net.SocketException|java.io.EOFException|java.net.SocketTimeoutException transport){throw transport;}
                catch(IOException invalid){throw new MeterFailure(invalid);}
                if(!knownLevels(state.outputs,meters.length)){
                    Protocol.log(log,"PA: отсутствует полный блок уровней и номера пресета");
                    return meters=new byte[0];
                }
                if(activeSlot(state.identity,meters)!=(state.settings[0]&255))throw new SlotChanged();
                confirmedBySnapshot=false;
                needsSlotCheck=true;
                if(reported[op-0x24]!=meters.length){
                    reported[op-0x24]=meters.length;
                    Protocol.log(log,"PA 0x"+Integer.toHexString(op)+": "+meters.length+" байт, поля"+feedback(state.identity,meters));
                }
                return meters;
            }catch(IOException|RuntimeException error){
                if(op==0x25){
                    lastExtended=scheduleClock.now();
                    Protocol.log(log,"Дополнительный ответ PA недоступен. Продолжаем обычный опрос 0x24.");
                }
                close();
                throw error;
            }
        }
        State edit(State state,PaEditor.Change change,Protocol.WriteCancelled cancelled)throws IOException{
            pendingWrite=false;
            validateEdit(state,change,cancelled);
            if(pa==null){
                try{poll(state,true);}
                catch(MeterFailure|java.net.SocketTimeoutException|java.net.SocketException|java.io.EOFException e){
                    Protocol.log(log,"PA: не удалось подтвердить слот перед записью: "+e.getMessage());
                    throw new NotSent(e);
                }
            }
            if(needsSlotCheck&&meters.length==0&&!confirmedBySnapshot){
                Protocol.log(log,"PA: номер слота отсутствует, однократное чтение настроек перед отправкой");
                byte[] snapshot;
                try{
                    pa.deadline=System.nanoTime()+Protocol.DOWNLOAD_TOTAL_TIMEOUT_MS*1000000L;
                    snapshot=pa.readData(0x41,state.settings.length);
                }catch(IOException error){close();throw new NotSent(error);}
                try{
                    State current=new State(state.identity,snapshot,state.slots,new byte[0]);
                    requireMap(current);
                    // A remote edit can change the active settings without changing the slot.
                    // Reuse the validated snapshot instead of reporting an ambiguous write.
                    if(!Arrays.equals(state.settings,snapshot))throw new SlotChanged(current);
                    confirmedBySnapshot=true;
                }catch(IOException error){close();throw error;}
            }
            try{
                pa.deadline=System.nanoTime()+Protocol.DOWNLOAD_TOTAL_TIMEOUT_MS*1000000L;
                pa.timing.reset();
                try{pa.sendEdit(change,cancelled);}
                catch(IOException error){pendingWrite=pa.editAttempted;throw error;}
                finally{Protocol.log(log,"PA: "+pa.timing.report());}
                return new State(state.identity,change.data,state.slots,meters);
            }catch(IOException|RuntimeException error){close();throw error;}
        }
    }

    static State directEdit(Protocol.Connect link,State before,PaEditor.Change change,Protocol.WriteCancelled cancelled) throws IOException {
        validateEdit(before,change,cancelled);
        return transaction(link,before,change,0,null,cancelled);
    }

    private static void backupSlot(State state,int slot,byte[] stored,File folder,Protocol.Log log)throws IOException{
        File copy=null;
        try{
            if(folder==null)throw new IOException("Нет папки для копии");
            String prefix="Kontur-slot-PA"+(state.outputs==10?6:8)+"-"+state.serial+"-"+slot+"-";
            copy=File.createTempFile(prefix,".asw",folder);
            try(FileOutputStream file=new FileOutputStream(copy)){
                file.write(stored,2,stored.length-2);
                file.getFD().sync();
            }
        }catch(IOException|SecurityException failure){
            if(copy!=null)try{
                if(!copy.delete())Protocol.log(log,"Неполная резервная копия: "+copy.getName());
            }catch(SecurityException denied){failure.addSuppressed(denied);}
            throw new Protocol.BackupFailure(failure);
        }
        Protocol.log(log,"Резервная копия: "+copy.getName());
    }

    /** A KAPA entry is an ASW body. Its slot and identity always come from this session. */
    static String validateImport(State before,byte[] asw)throws IOException{
        return name(importSnapshot(before,asw),2);
    }

    static byte[] importSnapshot(State before,byte[] asw)throws IOException{
        if(before==null||asw==null||asw.length!=before.settings.length-2)
            throw new IOException("Размер ASW не соответствует модели PA");
        PaEditor editor=new PaEditor(before);
        State saved=editor.readAsw(new java.io.ByteArrayInputStream(asw));
        try{
            // recall intentionally ignores the title. Reject hidden bytes rather than
            // rewriting them when committing an exact file to non-volatile memory.
            String title=name(saved.settings,2);
            byte[] canonical=editor.named(title);
            for(int i=2;i<34;i++)if(canonical[i]!=saved.settings[i]||Snapshot.u(canonical,i)<32&&canonical[i]!=0)
                throw new IOException("Некорректное имя пресета PA");
            // recall validates all values once, including unchanged fields.
            // Simulate all changes including their encoders, without sending any.
            // recall requires a byte-for-byte match outside the slot and title.
            editor.recall(saved);
            return saved.settings;
        }catch(IllegalArgumentException invalid){
            throw new IOException("Некорректный параметр ASW. "+(invalid.getMessage()==null?"":invalid.getMessage()),invalid);
        }
    }

    static State importSlot(Protocol.Connect link,State before,int slot,byte[] asw,File backupDir,
                            boolean skipBackup,Protocol.Log log,Protocol.WriteCancelled cancelled)throws IOException{
        byte[] snapshot;
        try{
            if(before==null||slot<2||slot>before.names.length||slot==(before.settings[0]&255))
                throw new IOException("Выберите неактивный слот со второго");
            snapshot=importSnapshot(before,asw);
        }catch(IOException rejected){
            throw new NotSent(rejected);
        }
        if(cancelled==null||cancelled.requested()||Thread.currentThread().isInterrupted())
            throw new NotSent(new IOException("Операция отменена"));
        return storeSlotData(link,before,slot,snapshot,false,backupDir,skipBackup,log,cancelled);
    }

    /** Explicit nonvolatile operation only. Normal live changes never enter this path. */
    static State storeSlot(Protocol.Connect link,State before,int slot,String title,boolean renameOnly,
                           File backupDir,boolean skipBackup,Protocol.Log log,Protocol.WriteCancelled cancelled)throws IOException{
        requireMap(before);
        if(slot<2||slot>before.names.length||slot==(before.settings[0]&255))
            throw new IOException("Выберите неактивный слот со второго");
        if(cancelled==null||cancelled.requested()||Thread.currentThread().isInterrupted())
            throw new NotSent(new IOException("Операция отменена"));
        return storeSlotData(link,before,slot,new PaEditor(before).named(title),renameOnly,
                backupDir,skipBackup,log,cancelled);
    }

    private static State storeSlotData(Protocol.Connect link,State before,int slot,byte[] named,boolean renameOnly,
                                       File backupDir,boolean skipBackup,Protocol.Log log,Protocol.WriteCancelled cancelled)throws IOException{
        boolean attempted=false;
        try(Socket socket=link.open()){
            socket.setTcpNoDelay(true);
            PaProtocol pa=new PaProtocol(socket);
            Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
            byte[] id=pa.read(128);
            link.verifyIdentity(id);
            sameDevice(before.identity,id);
            int n=before.settings.length;
            byte[] names=pa.readData(0x43,0);
            if(!Arrays.equals(names,before.slots))throw new SlotChanged();
            byte[] stored=pa.transfer(pa.request(0x41,slot),n);
            if(stored[0]!=before.settings[0]||stored[1]!=0||!before.names[slot-1].equals(name(stored,2)))
                throw new SlotChanged();
            requireMap(new State(id,stored,names,new byte[0]));
            if(renameOnly)System.arraycopy(stored,34,named,34,n-34);
            boolean unchanged=Arrays.equals(named,stored);
            if(!unchanged&&!skipBackup)backupSlot(before,slot,stored,backupDir,log);
            // Revalidate the active slot after potentially slow local storage.
            if(!Arrays.equals(pa.readData(0x41,n),before.settings))throw new SlotChanged();
            if(unchanged)return before;
            byte[] payload;
            if(renameOnly)payload=Arrays.copyOfRange(named,2,34);
            else{
                payload=new byte[n+2];
                ByteBuffer.wrap(payload).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(n+2).put(named,2,n-2);
            }
            if(cancelled.requested()||Thread.currentThread().isInterrupted())
                throw new NotSent(new IOException("Операция отменена"));
            attempted=true;
            pa.upload(renameOnly?0x44:0x40,slot,payload);
            same(named,pa.transfer(pa.request(0x41,slot),n));
            same(before.settings,pa.readData(0x41,n));
            System.arraycopy(named,2,names,32*(slot-1),32);
            same(names,pa.readData(0x43,0));
            return new State(id,before.settings,names,before.meters);
        }catch(Protocol.BackupFailure|SlotChanged|NotSent failure){
            throw failure;
        }catch(IOException failure){
            if(!attempted)throw new NotSent(failure);
            throw new IOException("Слот "+slot+" мог измениться. Запись не подтверждена, команда не повторялась.",failure);
        }
    }

    static State renameBenchSlot(Protocol.Connect link,State before,int slot,String title)throws IOException{
        if(!bench(before)||slot<2||slot>before.names.length||slot==(before.settings[0]&255))
            throw new IOException("Выберите неактивный слот 2–10 на имитаторе");
        byte[] name=Arrays.copyOfRange(new PaEditor(before).named(title),2,34);
        try(Socket socket=link.open()){
            if(!socket.getInetAddress().isLoopbackAddress())throw new IOException("Требуется локальный имитатор");
            PaProtocol pa=new PaProtocol(socket);
            Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
            byte[] id=pa.read(128);
            link.verifyIdentity(id);
            sameDevice(before.identity,id);
            same(before.slots,pa.readData(0x43,0));
            pa.upload(0x44,slot,name);
            byte[] expected=before.slots.clone();
            System.arraycopy(name,0,expected,(slot-1)*32,32);
            same(expected,pa.readData(0x43,0));
            return new State(id,before.settings,expected,before.meters);
        }
    }

    static void requireSafeValues(State saved)throws IOException{
        PaEditor editor=new PaEditor(saved);
        if(PaEditor.digitalInput(saved.settings)<0)throw new IOException("Недопустимый источник SPDIF PA");
        try{
            for(int i=0;i<14+saved.outputs;i++){
                int tag=saved.gainTag(i);
                int polarity=saved.settings[tag-1]&255;
                long mute=Snapshot.value(saved.settings,tag-5);
                if(polarity>1||(mute!=0&&mute!=(polarity==0?0x01000000L:0xff000000L)))
                    throw new IOException("Недопустимое состояние Mute или полярности PA, канал "+(i+1));
                if(Snapshot.value(saved.settings,tag+5)>Snapshot.encode(ControlBounds.maxGain(true)))
                    throw new IOException("Усиление пресета PA выше допустимого");
                if((i<8||i>=14)&&Snapshot.value(saved.settings,tag+16)>Math.round(ControlBounds.delayMax(true,i>=14)*96))
                    throw new IOException("Задержка пресета PA вне диапазона");
                if(i>=14){
                    for(int j=0;j<14;j++)if(Snapshot.value(saved.settings,tag+944+4*j)>(1L<<24))
                        throw new IOException("Уровень микшера PA вне диапазона");
                    for(boolean hp:new boolean[]{true,false}){
                        editor.checkCoefficients(i,-1,hp);
                    }
                }
                for(int j=0;j<saved.bands(i);j++){
                    editor.checkCoefficients(i,j,false);
                }
            }
        }catch(IllegalArgumentException ex){throw new IOException("Недопустимый параметр пресета PA. "+ex.getMessage(),ex);}
    }

    private State candidate(byte[] id,byte[] names,int slot,int active)throws IOException{
        int size=Protocol.identificationModel(id).equals("Kontur Audio PA8")?17123:15031;
        byte[] raw=transfer(request(0x41,slot),size);
        State result=new State(id,raw,names,new byte[0]);
        if(active!=0&&(raw[0]&255)!=active)throw new SlotChanged();
        if(!name(raw,2).equals(result.names[slot-1]))throw new IOException("Название пресета изменилось. Обновите список.");
        requireMap(result);
        requireSafeValues(result);
        return result;
    }

    private byte[] activate(State target,int slot)throws IOException{
        byte[] expected=target.settings.clone();
        expected[0]=(byte)slot;
        byte[] result=transfer(request(0x45,slot),expected.length);
        if(!Arrays.equals(expected,result))throw new IOException("Ответ PA отличается от проверенного пресета");
        return result;
    }

    static State switchSlot(Protocol.Connect link,State before,int slot,Protocol.WriteCancelled cancelled) throws IOException {
        requireMap(before);
        if(bench(before)||slot<1||slot>before.names.length||cancelled==null||cancelled.requested())
            throw new IOException("Недоступный слот PA");
        return transaction(link,before,null,slot,null,cancelled);
    }

    private static State transaction(Protocol.Connect link,State before,PaEditor.Change change,
                                     int slot,String saveAs,Protocol.WriteCancelled cancelled) throws IOException {
        boolean direct=cancelled!=null;
        validateIdentity(before.identity);
        if(direct){
            if(saveAs!=null || (change==null ? slot<1||slot>before.names.length : slot!=0))
                throw new IOException("Перезапись слота PA заблокирована");
        }else if(!bench(before)) throw new IOException("Запись PA доступна только на имитаторе");
        try(Socket socket=link.open()){
            if(!direct && !socket.getInetAddress().isLoopbackAddress()) throw new IOException("Требуется локальный имитатор");
            PaProtocol pa=new PaProtocol(socket);
            Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
            byte[] id=pa.read(128);
            link.verifyIdentity(id);
            sameDevice(before.identity,id);
            int n=before.settings.length;
            socket.setTcpNoDelay(true);
            // 0x45 returns the selected slot and full settings. Optional meters must not veto the switch.
            boolean selecting=direct && change==null && saveAs==null;
            byte[] meters=selecting?new byte[0]:before.meters.length==0?before.meters:pa.readData(0x24,0);
            if(meters.length!=0 && (!knownLevels(before.outputs,meters.length)||activeSlot(before.identity,meters)!=(before.settings[0]&255)))throw new IOException("Сменился пресет PA");
            if(direct && (cancelled.requested()||Thread.currentThread().isInterrupted())) throw new IOException("Запись отменена");
            if(change!=null){
                pa.sendEdit(change,cancelled);
                // Advance the local snapshot only after every packet was acknowledged.
                return new State(id,change.data,before.slots,meters);
            }
            if(saveAs==null){
                State checked;
                try{checked=pa.candidate(id,before.slots,slot,before.settings[0]&255);}
                catch(SlotChanged changed){throw changed;}
                catch(IOException invalid){throw new NotSent("Пресет не выбран. "+invalid.getMessage(),invalid);}
                if(cancelled!=null&&(cancelled.requested()||Thread.currentThread().isInterrupted()))throw new IOException("Выбор отменён");
                try{
                    byte[] selected=pa.activate(checked,slot);
                    State result=new State(id,selected,pa.readData(0x43,0),meters.length==0?meters:pa.readData(0x24,0));
                    if(direct)requireMap(result);
                    return result;
                }catch(IOException failure){
                    if(!selecting)throw failure;
                    // The panel closes this session and refreshes the active slot once.
                    throw new SlotChanged(failure);
                }
            }
            // Only the local bench can overwrite a stored slot.
            same(before.settings,pa.readData(0x41,n));
            same(before.slots,pa.readData(0x43,0));
            byte[] stored=pa.transfer(pa.request(0x41,slot),n);
            same(Arrays.copyOfRange(before.slots,32*(slot-1),32*slot),Arrays.copyOfRange(stored,2,34));
            byte[] named=new PaEditor(before).named(saveAs);
            byte[] payload=new byte[n+2];
            ByteBuffer.wrap(payload).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(n+2).put(named,2,n-2);
            pa.upload(0x40,slot,payload);
            same(named,pa.transfer(pa.request(0x41,slot),n));
            byte[] actual=pa.readData(0x41,n);
            same(before.settings,actual);
            byte[] slots=pa.readData(0x43,0);
            if(!name(slots,32*(slot-1)).equals(saveAs.trim()))
                throw new IOException("Имя пресета не подтверждено");
            return new State(id,actual,slots,pa.readData(0x24,0));
        }
    }

    private static void validateIdentity(byte[] identity) throws IOException {
        if(identity==null||identity.length!=128)throw new IOException("Неполная идентификация PA");
        String model = Protocol.identificationModel(identity);
        boolean pa8 = model.equals("Kontur Audio PA8");
        if ((!pa8 && !model.equals("Kontur Audio PA6")) || identity[95] != 2) {
            throw new IOException("Неизвестная конфигурация PA");
        }
    }

    // The diagnostic capture opens a fresh connection for each operation.
    private static final class MeterFailure extends IOException {
        MeterFailure(IOException cause){super(cause.getMessage(),cause);}
    }

    static byte[] exportSlot(Protocol.Connect connect,State before,int slot)throws IOException{
        if(slot<1||slot>before.names.length)throw new IOException("Нет такого слота PA");
        try(Socket socket=connect.open()){
            PaProtocol pa=new PaProtocol(socket);
            Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
            byte[] id=pa.read(128);
            connect.verifyIdentity(id);
            sameDevice(before.identity,id);
            byte[] stored=pa.transfer(pa.request(0x41,slot),before.settings.length);
            if(stored[0]!=before.settings[0]||stored[1]!=0)throw new SlotChanged();
            if(!before.names[slot-1].equals(name(stored,2)))throw new IOException("Имя пресета PA изменилось. Обнови список.");
            return Arrays.copyOfRange(stored,2,stored.length);
        }
    }

    private static byte[] fetch(Protocol.Connect connect, byte[] expected, int op, int size) throws IOException {
        try (Socket socket = connect.open()) {
            PaProtocol pa = new PaProtocol(socket);
            if(op==0x24)pa.deadline=System.nanoTime()+POLL_NANOS;
            Protocol.send(pa.output, Protocol.frame(0x30, new byte[0]));
            byte[] identity = pa.read(128);
            connect.verifyIdentity(identity);
            validateIdentity(identity);
            sameDevice(expected,identity);
            if(op==0x24){
                pa.deadline=System.nanoTime()+POLL_NANOS;
                try{return pa.readData(op,size);}
                catch(IOException invalid){throw new MeterFailure(invalid);}
            }
            return pa.readData(op, size);
        }
    }

    // Only initial, read-only transfers may be restarted. No writes, slot
    // selection or user adjustments can enter this path.
    private static byte[] initialRead(Protocol.Connect link,byte[] identity,int op,Protocol.Log log)throws IOException{
        try{return fetch(link,identity,op,0);}
        catch(java.net.SocketTimeoutException|java.io.EOFException|java.net.SocketException interrupted){
            if(Thread.currentThread().isInterrupted())throw interrupted;
            Protocol.log(log,"Обрыв чтения PA 0x"+Integer.toHexString(op)+". Перезапуск незавершённой передачи.");
            return fetch(link,identity,op,0);
        }
    }

    static String[] protectedAccess(Protocol.Connect link,byte[] id,int slot,String expected,Protocol.WriteCancelled cancelled)throws IOException{
        try(Socket socket=link.open()){
            PaProtocol pa=new PaProtocol(socket);
            Protocol.send(pa.output,Protocol.frame(0x30,new byte[0]));
            byte[] actual=pa.read(128);
            link.verifyIdentity(actual);
            validateIdentity(actual);
            sameDevice(id,actual);
            byte[] names=pa.readData(0x43,0);
            if(names.length!=320||(u16(actual,28)!=0&&u16(actual,28)!=10))throw new IOException("Неполный список пресетов PA");
            String[] labels=new String[10];
            for(int i=0;i<10;i++)labels[i]=name(names,i*32);
            if(slot==0)return labels;
            if(!labels[slot-1].equals(expected))throw new IOException("Название пресета изменилось. Обновите список.");
            State checked=pa.candidate(actual,names,slot,0);
            if(cancelled.requested()||Thread.currentThread().isInterrupted())throw new IOException("Выбор отменён");
            pa.activate(checked,slot);
            return null;
        }
    }

    static State refreshActive(Protocol.Connect link,State previous)throws IOException{
        byte[] settings=fetch(link,previous.identity,0x41,previous.settings.length);
        State current=new State(previous.identity,settings,previous.slots,new byte[0]);
        requireMap(current);
        requireSafeValues(current);
        return current;
    }

    static State download(Protocol.Connect connect,byte[] identity)throws IOException{
        return download(connect,identity,null);
    }

    static State download(Protocol.Connect connect, byte[] identity,Protocol.Log log) throws IOException {
        return download(connect,connect,identity,log);
    }

    static State download(Protocol.Connect connect,Protocol.Connect meterLink,byte[] identity,Protocol.Log log)throws IOException{
        validateIdentity(identity);
        boolean pa8 = Protocol.identificationModel(identity).equals("Kontur Audio PA8");
        byte[] settings = initialRead(connect,identity,0x41,log);
        byte[] names = initialRead(connect,identity,0x43,log);
        byte[] meters;
        if(!supportedMeters(identity,pa8?12:10)){
            Protocol.log(log,"Формат индикаторов PA не поддерживается. Настройки считаны.");
            return new State(identity,settings,names,new byte[0]);
        }
        try{meters=fetch(meterLink,identity,0x24,0);}
        catch(MeterFailure|java.net.SocketTimeoutException|java.io.EOFException|java.net.SocketException unavailable){
            Protocol.log(log,"Опрос уровней PA недоступен: "+unavailable.getMessage());
            meters=new byte[0];
        }
        if(u16(identity,68)!=0 || !knownLevels(pa8?12:10,meters.length))meters=new byte[0];
        return new State(identity, settings, names, meters);
    }
}
