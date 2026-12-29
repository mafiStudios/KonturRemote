package local.kontur.remote;

import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Build expected files from demo profiles, independent of Android document I/O. */
public final class AswReference {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) return;
        Path dir = Files.createDirectories(Path.of(args[0]));
        String root = "app/src/main/assets/demo/";
        for (String model : new String[]{"A8","C8","PA6","PA8"}) {
            byte[][] records=new byte[10][];
            for (int slot=1;slot<=10;slot++) {
                byte[] data;
                if (model.startsWith("PA")) {
                    byte[] asset = Files.readAllBytes(Path.of(root + (model.equals("PA6") ? "pa6.bin" : "pa8.bin")));
                    data = Arrays.copyOfRange(asset,128,asset.length);
                    Arrays.fill(data,0,32,(byte)0);
                    byte[] name = ("Демо "+slot).getBytes("windows-1251");
                    System.arraycopy(name,0,data,0,name.length);
                } else {
                    boolean c8 = model.equals("C8");
                    DemoDevice demo = c8 ? new DemoDevice(new FileInputStream(root+"c8-addresses.txt")) : new DemoDevice();
                    try (Protocol.LiveChannels live = new Protocol.LiveChannels(demo::open,null,true)) {
                        data = Protocol.exportSlot(demo::open,live.snapshot(),c8,slot,live.presets(null)[slot-1],null);
                    }
                }
                if (data.length != (model.equals("PA6") ? 15029 : model.equals("PA8") ? 17121 : 15003))
                    throw new AssertionError(model + " unexpected length " + data.length);
                Files.write(dir.resolve(model+"-slot-"+slot+".asw"),data);
                records[slot-1]=data.clone();
                Arrays.fill(records[slot-1],0,32,(byte)0);
                byte[] title=("Import"+slot).getBytes("US-ASCII");
                System.arraycopy(title,0,records[slot-1],0,title.length);
            }
            Files.write(dir.resolve(model+".kapa"),PresetArchive.encodeAsw(model,records));
        }
    }
}
