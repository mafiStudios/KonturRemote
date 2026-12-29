package local.kontur.remote;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;

public final class ChannelCopyTest {
    private static final String DEMO = "app/src/main/assets/demo/";
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private interface Attempt { void run() throws IOException; }
    private static void reject(Attempt a) throws IOException {
        try { a.run(); throw new AssertionError("Expected refusal"); }
        catch (IOException expected) { }
    }

    private static void seed(Protocol.EditSet edits, int source, int target, boolean pa) throws IOException {
        edits.mute(target,true);
        edits.mute(source,false);
        edits.gain(source,1.25);
        edits.gain(target,-2.5);
        edits.polarity(source,true);
        edits.delay(source,97);
        edits.filter(source,true,true,120,OutputControl.BUTTERWORTH,2);
        edits.filter(source,false,true,2200,OutputControl.LINKWITZ,4);
        edits.equalizer(source,new Protocol.PeqEdit(15,4578,1.2,-1.25,PeqPreview.Type.HIGH_SHELF,false));
        long[] levels = new long[pa?14:8];
        levels[0]=Snapshot.encode(-11.25);
        levels[levels.length-1]=Snapshot.encode(-2);
        edits.mixer(source,levels);
        if (!pa) {
            edits.compressor(source,new Protocol.CompressorSettings(-5,2,4));
            edits.compressorTime(source,new double[]{6,8,10});
        }
    }

    private static void validate(ChannelCopy plan, boolean pa) {
        String label=plan.description();
        check(!plan.isEmpty() && label.contains("EQ 15") && label.contains("ФВЧ") && label.contains("ФНЧ")
                && label.contains("Задержка") && label.contains("Полярность") && label.contains("Микшер")
                && label.contains("Усиление") && label.endsWith("Снять Mute"),label);
        check(label.contains("Компрессор")!=pa,label);
        check(label.indexOf("Усиление")>label.indexOf("ФВЧ"),"Boost before crossover");
    }

    private static void classic(boolean c8) throws IOException {
        DemoDevice demo=c8 ? new DemoDevice(new FileInputStream(DEMO+"c8-addresses.txt")) : new DemoDevice();
        try (Protocol.LiveChannels live=new Protocol.LiveChannels(demo::open,null,true)) {
            Protocol.ChannelChanges edits=live.edit();
            seed(edits,8,9,false);
            byte[] before=live.apply(edits), original=before.clone();
            reject(()->ChannelCopy.plan(before,null,c8,0,8));
            reject(()->ChannelCopy.plan(before,null,c8,8,8));
            reject(()->ChannelCopy.plan(before,null,!c8,8,9));
            check(ChannelCopy.plan(before,null,c8,8,16).description().contains("эквалайзер"),"TOSLINK limits");
            ChannelCopy plan=ChannelCopy.plan(before,null,c8,8,9);
            validate(plan,false);
            Protocol.ChannelChanges changes=live.edit();
            plan.prepare(changes);
            check(Arrays.equals(original,before),"Modified source");
            byte[] after=live.apply(changes);
            check(Arrays.equals(after,Protocol.downloadForDisplay(demo::open,null).data),"Demo differs");
            check(ChannelCopy.plan(after,null,c8,8,9).isEmpty(),"Copy not idempotent");
            Snapshot.Channel[] a=Snapshot.channels(before), b=Snapshot.channels(after);
            check(a[9].name.equals(b[9].name) && b[9].inverted && !b[9].isMuted()
                    && b[9].delayRaw==97 && b[9].gainRaw==a[8].gainRaw,"Target mismatch");
            check(Arrays.equals(Snapshot.mixerLevels(after,9),Snapshot.mixerLevels(before,8)),"Routes");
            check(ChannelCopy.plan(after,null,c8,0,1).description().contains("Усиление"),"Input gain");
            byte[] invalid=after.clone();
            invalid[Snapshot.gainOffset(8)+3]^=1;
            reject(()->ChannelCopy.plan(invalid,null,c8,8,9));
        }
    }

    private static void pa(int model) throws IOException {
        PaDemoDevice demo=new PaDemoDevice(new FileInputStream(DEMO+"pa"+model+".bin"));
        PaEditor.Batch initial=new PaEditor.Batch(demo.state(),true);
        seed(initial,14,15,true);
        demo.apply(initial.finish());
        PaProtocol.State before=demo.state();
        byte[] original=before.settings.clone();
        reject(()->ChannelCopy.plan(original,before,false,1,14));
        reject(()->ChannelCopy.plan(original,before,false,14,14));
        check(ChannelCopy.plan(original,before,false,0,8).description().contains("задержка"),"Digital delay");
        ChannelCopy plan=ChannelCopy.plan(original,before,false,14,15);
        validate(plan,true);
        PaEditor.Batch changes=new PaEditor.Batch(before,true);
        plan.prepare(changes);
        PaEditor.Change change=changes.finish();
        check(Arrays.equals(original,before.settings),"PA source changed");
        byte[] last=change.packets[change.packets.length-1];
        check(last[19]==0x11 && last[15]==-1,"Inverted unmute not last");
        demo.apply(change);
        PaProtocol.State after=demo.state();
        check(ChannelCopy.plan(after.settings,after,false,14,15).isEmpty(),"PA copy not idempotent");
        check(before.channelName(15).equals(after.channelName(15)) && after.inverted(15) && !after.muted(15)
                && after.delayMs(15)==97/96.0 && after.gainDb(15)==before.gainDb(14),"PA target mismatch");
        for (int i=0;i<14;i++) check(Snapshot.value(after.settings,PaEditor.tag(15)+944+4*i)
                ==Snapshot.value(original,PaEditor.tag(14)+944+4*i),"PA route");
        reject(()->ChannelCopy.plan(original,after,false,14,15));
        byte[] invalid=original.clone();
        invalid[PaEditor.tag(14)+4]^=1;
        PaProtocol.State changed=new PaEditor(before).copy(invalid);
        reject(()->ChannelCopy.plan(invalid,changed,false,14,15));
        byte[] badMute=original.clone();
        badMute[PaEditor.tag(14)-5]=2;
        PaProtocol.State malformed=new PaEditor(before).copy(badMute);
        reject(()->ChannelCopy.plan(badMute,malformed,false,14,15));
        PaEditor.Batch reduction=new PaEditor.Batch(after,true);
        reduction.mute(14,true);
        reduction.gain(14,-7);
        reduction.delay(14,24);
        demo.apply(reduction.finish());
        PaProtocol.State reduced=demo.state();
        String order=ChannelCopy.plan(reduced.settings,reduced,false,14,15).description();
        check(order.startsWith("Включить Mute") && order.indexOf("Усиление")<order.indexOf("Задержка"),order);
    }

    public static void main(String[] args) throws IOException {
        classic(false);
        classic(true);
        pa(6);
        pa(8);
        System.out.println("Copy, ordering, exclusions and invalid maps OK on four models");
    }
}
