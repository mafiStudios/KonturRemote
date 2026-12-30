package local.kontur.remote;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** A one-shot copy re-encodes values for the destination. It never copies DSP addresses. */
final class ChannelCopy {
    private interface Edit { void apply(Protocol.EditSet batch) throws IOException; }
    private final List<Edit> edits = new ArrayList<>();
    private final StringBuilder changes = new StringBuilder(), exclusions = new StringBuilder();
    private final int target;
    private final boolean pa,c8;

    private ChannelCopy(int target, boolean pa, boolean c8) {
        this.c8 = c8;
        this.target = target;
        this.pa = pa;
    }

    static ChannelCopy plan(byte[] snapshot, PaProtocol.State state, boolean c8, int source, int target)
            throws IOException {
        if (snapshot == null) throw new IOException("Нет настроек для копирования");
        boolean pa = state != null;
        if (pa) {
            if (!Arrays.equals(state.settings, snapshot)) throw new IOException("Настройки PA изменились");
            PaProtocol.requireMap(state);
        } else Snapshot.requireWritableMap(snapshot, c8);
        int inputs = pa ? 14 : 8;
        Snapshot.Channel[] all = pa ? Snapshot.paChannels(snapshot, inputs + state.outputs) : Snapshot.channels(snapshot);
        if (source < 0 || source >= all.length || target < 0 || target >= all.length || source == target
                || (source < inputs) != (target < inputs))
            throw new IOException("Выберите два разных входа или два разных выхода");
        ChannelCopy plan = new ChannelCopy(target, pa, c8);
        try {
            plan.build(snapshot, source, all[source], all[target], source >= inputs);
            // Validate the complete group before showing confirmation, without opening any connections.
            plan.prepare(pa ? new PaEditor.Batch(state, true) : new Protocol.ChannelChanges(snapshot));
        } catch (IllegalArgumentException ex) {
            throw new IOException("Параметры канала вне допустимого диапазона. " +
                    (ex.getMessage() == null ? "" : ex.getMessage()), ex);
        }
        return plan;
    }

    boolean isEmpty() { return edits.isEmpty(); }
    String description() {
        StringBuilder text = new StringBuilder(isEmpty() ? "Нет изменений." : changes.toString().trim());
        if (exclusions.length() > 0) text.append("\nНе копируются — ").append(exclusions);
        return text.toString();
    }

    void prepare(Protocol.EditSet batch) throws IOException {
        for (Edit edit : edits) edit.apply(batch);
    }

    private void add(String text, Edit edit) {
        changes.append(text).append('\n');
        edits.add(edit);
    }

    private void skip(String text) {
        if (exclusions.length() > 0) exclusions.append(", ");
        exclusions.append(text);
    }

    private static String number(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String gain(long raw) {
        return raw == 0 ? "выкл" : String.format(Locale.ROOT, "%.2f дБ", Snapshot.db(raw)).replace('.', ',');
    }

    private void build(byte[] data, int source, Snapshot.Channel from, Snapshot.Channel to, boolean output)
            throws IOException {
        if (pa) {
            requireMute(data, source);
            requireMute(data, target);
        }
        if (from.isMuted() && !to.isMuted()) add("Включить Mute", b -> b.mute(target, true));
        if (from.gainRaw < to.gainRaw) copyGain(from, to);
        long[] before = output ? routes(data, target) : null;
        long[] wanted = output ? routes(data, source) : null;
        if (output) mixer(before, wanted, false);
        if (!pa && (source >= 16 || target >= 16)) skip("полярность");
        else if (from.inverted != to.inverted)
            add("Полярность " + (from.inverted ? "обратная" : "прямая"), b -> b.polarity(target, from.inverted));
        if (!from.hasDelay || !to.hasDelay) skip("задержка");
        else if (from.delayRaw != to.delayRaw) {
            if (from.delayRaw > Math.round(ControlBounds.delayMax(pa, output, c8) * 96))
                throw new IOException("Задержка вне диапазона канала");
            add(String.format(Locale.ROOT, "Задержка %.3f мс", from.delayRaw / 96.0).replace('.', ','),
                    b -> b.delay(target, (int) from.delayRaw));
        }
        if (output) {
            crossover(data, source, from, to, true);
            crossover(data, source, from, to, false);
        }
        if (from.eqBands.length == 0 || to.eqBands.length == 0) skip("эквалайзер");
        else for (int i = 0; i < from.eqBands.length; ++i) {
            Snapshot.EqBand a = from.eqBands[i], z = to.eqBands[i];
            if (!known(data, source, a) || !known(data, target, z)) { skip("EQ " + a.number); continue; }
            if (a.type == z.type && a.frequencyHz == z.frequencyHz && a.q == z.q
                    && a.gainDb == z.gainDb && a.bypassed == z.bypassed) continue;
            Protocol.PeqEdit edit = new Protocol.PeqEdit(a.number, a.frequencyHz, a.q, a.gainDb, a.type, a.bypassed);
            add("EQ " + a.number + " · " + a.type.label + " " + number(a.frequencyHz) + " Гц"
                    + (a.type.usesQuality() ? ", Q " + number(a.q) : "")
                    + (a.type.usesGain() ? ", " + number(a.gainDb) + " дБ" : "") + (a.bypassed ? " (обход)" : ""),
                    b -> b.equalizer(target, edit));
        }
        if (!pa && output) compressor(data, source);
        if (output) mixer(before, wanted, true);
        if (from.gainRaw > to.gainRaw) copyGain(from, to);
        if (!from.isMuted() && to.isMuted()) add("Снять Mute", b -> b.mute(target, false));
    }

    // Never interpret an unknown PA mute word as permission to unmute another channel.
    private static void requireMute(byte[] data, int channel) throws IOException {
        int tag = PaEditor.tag(channel);
        int polarity = Snapshot.u(data, tag - 1);
        long mute = Snapshot.value(data, tag - 5);
        if (polarity > 1 || (mute != 0 && mute != (polarity == 0 ? 0x01000000L : 0xff000000L)))
            throw new IOException("Состояние Mute или полярности не распознано");
    }

    private boolean known(byte[] data, int channel, Snapshot.EqBand band) {
        if (!pa) return Snapshot.supportsLivePeq(channel, band);
        int pos = PaEditor.tag(channel) + (channel >= 8 && channel < 14 ? 18 : 31) + (band.number - 1)*48;
        return band.type != null && Snapshot.u(data, pos + 20) == (band.bypassed ? 1 : 0);
    }

    private void copyGain(Snapshot.Channel from, Snapshot.Channel to) throws IOException {
        double min = ControlBounds.minGain(pa), max = ControlBounds.maxGain(pa);
        if (from.gainRaw < Snapshot.encode(min) || from.gainRaw > Snapshot.encode(max))
            throw new IOException("Усиление источника вне диапазона канала");
        double db = Math.max(min, Math.min(max, from.gainDb));
        add("Усиление " + gain(to.gainRaw) + " → " + gain(from.gainRaw), b -> b.gain(target, db));
    }

    private long[] routes(byte[] data, int channel) throws IOException {
        if (!pa) return Snapshot.mixerLevels(data, channel);
        long[] levels = new long[14];
        for (int i = 0; i < levels.length; ++i)
            levels[i] = Snapshot.value(data, PaEditor.tag(channel) + 944 + i * 4);
        return levels;
    }

    private void mixer(long[] before, long[] wanted, boolean increase) throws IOException {
        if (before.length == 0 || before.length != wanted.length) {
            if (!increase) skip("микшер");
            return;
        }
        long[] next = before.clone();
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < before.length; i++) {
            long level = wanted[i];
            if (before[i] == level || (level > before[i]) != increase) continue;
            if (level > 0x01000000L || (level != 0 && level < Snapshot.encode(Protocol.MIXER_MIN_DB)))
                throw new IOException("Уровень маршрута вне диапазона");
            if (lines.length() > 0) lines.append('\n');
            lines.append("Микшер · вход ").append(i + 1).append(" · ").append(gain(before[i]))
                    .append(" → ").append(gain(level));
            next[i] = level;
        }
        if (lines.length() > 0) {
            System.arraycopy(next, 0, before, 0, next.length);
            add(lines.toString(), b -> b.mixer(target, next));
        }
    }

    private void crossover(byte[] data, int source, Snapshot.Channel from, Snapshot.Channel to, boolean hp) {
        String label = hp ? "ФВЧ" : "ФНЧ";
        if (!pa && (!OutputControl.filterSupported(data, source, hp) || !OutputControl.filterSupported(data, target, hp))) {
            skip(label); return;
        }
        int a = pa ? PaEditor.tag(source) + (hp ? 833 : 926) : OutputControl.offset(source, hp) + 82;
        int z = pa ? PaEditor.tag(target) + (hp ? 833 : 926) : OutputControl.offset(target, hp) + 82;
        int family = Snapshot.u(data, a + 1), order = Snapshot.u(data, a + 2);
        if (Snapshot.u(data, a) > 1 || Snapshot.u(data, z) > 1 || !OutputControl.supportedFilterType(family, order)
                || !OutputControl.supportedFilterType(Snapshot.u(data, z + 1), Snapshot.u(data, z + 2))) {
            skip(label); return;
        }
        double hz = hp ? from.filterFrequencyAHz : from.filterFrequencyBHz;
        if (data[a] == data[z] && data[a+1] == data[z+1] && data[a+2] == data[z+2]
                && hz == (hp ? to.filterFrequencyAHz : to.filterFrequencyBHz)) return;
        boolean enabled = data[a] == 0;
        String type = family == OutputControl.LINKWITZ ? "ЛР" : family == OutputControl.BESSEL ? "БС" : "БВ";
        add(label + " " + (enabled ? "вкл" : "выкл") + ", " + number(hz) + " Гц, " + type + " " + order*6,
                b -> b.filter(target, hp, enabled, hz, family, order));
    }

    private void compressor(byte[] data, int source) {
        Protocol.CompressorSettings a = Protocol.compressorSettings(data, source);
        Protocol.CompressorSettings z = Protocol.compressorSettings(data, target);
        if (a == null || z == null) { skip("компрессор"); return; }
        if (a.threshold != z.threshold || a.ratio != z.ratio || a.knee != z.knee)
            add("Компрессор · порог " + number(a.threshold) + " dBu, степень " + number(a.ratio) + ", мягкость " + a.knee,
                    b -> b.compressor(target, a));
        double[] times = Protocol.compressorTimes(data, source);
        double[] old = Protocol.compressorTimes(data, target);
        if (times.length != 3 || old.length != 3) { skip("времена компрессора"); return; }
        if (!Arrays.equals(times, old))
            add("Атака, удержание, спад · " + number(times[0]) + " / " + number(times[1]) + " / " +
                    number(times[2]) + " мс", b -> b.compressorTime(target, times));
    }
}
