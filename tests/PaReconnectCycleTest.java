package local.kontur.remote;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Reuse the same Live instance across real TCP disconnects on loopback. */
public class PaReconnectCycleTest {
    private static final int CYCLES = 20;

    private static void expect(DataInputStream input, byte[] expected) throws IOException {
        byte[] actual = new byte[expected.length];
        input.readFully(actual);
        if (!Arrays.equals(actual, expected))
            throw new AssertionError("Unexpected client frame " + Arrays.toString(actual));
    }

    private static byte[] service(int status, int sequence) {
        return new byte[]{(byte)0xae, (byte)status, (byte)sequence, 0, (byte)(0xae + status + sequence)};
    }

    private static void meters(DataInputStream input, OutputStream output, byte[] levels) throws IOException {
        expect(input, Protocol.frame(0x24, new byte[]{10}));
        ByteBuffer reply = ByteBuffer.allocate(14 + levels.length).order(ByteOrder.LITTLE_ENDIAN);
        reply.put(service(5, 10)).putInt(levels.length).put((byte)levels.length);
        reply.putInt((int)Protocol.crc(levels, 0)).put(levels);
        output.write(reply.array());
        expect(input, service(7, 11));
        output.write(service(7, 11));
    }

    private static void serve(ServerSocket server, PaProtocol.State state, int size) throws IOException {
        int slot = state.settings[0] & 255;
        int slotOffset = state.outputs == 10 ? 96 : 104;
        for (int cycle = 0; cycle <= CYCLES + 3; cycle++) {
            try (Socket peer = server.accept()) {
                peer.setSoTimeout(3000);
                DataInputStream input = new DataInputStream(peer.getInputStream());
                OutputStream output = peer.getOutputStream();
                expect(input, Protocol.frame(0x30, new byte[0]));
                byte[] identity = state.identity.clone();
                boolean otherDevice = cycle == CYCLES + 1;
                boolean otherFirmware = cycle == CYCLES + 2;
                if (otherDevice) identity[4] ^= 1;
                if (otherFirmware) identity[20] ^= 1;
                output.write(identity);
                if (!otherDevice && !otherFirmware) {
                    byte[] levels = new byte[size];
                    levels[0] = (byte)cycle;
                    levels[slotOffset] = (byte)(cycle == CYCLES + 3 ? slot % 10 + 1 : slot);
                    meters(input, output, levels);
                    if (cycle < CYCLES) {
                        // Drop the reply to the next poll, keeping the input open to detect any extra command.
                        expect(input, Protocol.frame(0x24, new byte[]{12}));
                        peer.shutdownOutput();
                    }
                }
                if (input.read() != -1) throw new AssertionError("Extra command on connection " + cycle);
            }
        }
    }

    private static void run(int model, int size) throws Exception {
        PaProtocol.State state;
        try (FileInputStream file = new FileInputStream("app/src/main/assets/demo/pa" + model + ".bin")) {
            state = new PaDemoDevice(file).state();
        }
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(3000);
            FutureTask<Void> dsp = new FutureTask<>(() -> {
                serve(server, state, size);
                return null;
            });
            Thread worker = new Thread(dsp, "PA" + model + "-loopback");
            worker.setDaemon(true);
            worker.start();
            Protocol.Connect connect = () -> new Socket(server.getInetAddress(), server.getLocalPort());
            try (PaProtocol.Live live = new PaProtocol.Live(connect, null, () -> 0L)) {
                for (int cycle = 0; cycle <= CYCLES; cycle++) {
                    byte[] levels = live.poll(state);
                    if (levels.length != size || levels[0] != cycle || live.consumePendingWrite())
                        throw new AssertionError("Stale levels or pending write at cycle " + cycle);
                    if (cycle == CYCLES) break;
                    try {
                        live.poll(state);
                        throw new AssertionError("Dropped reply accepted");
                    } catch (EOFException expected) {
                        // The next regular poll must establish a new session.
                    }
                }
                live.close();
                for (int change = 0; change < 2; change++) {
                    try {
                        live.poll(state);
                        throw new AssertionError("Changed identity accepted");
                    } catch (IOException expected) {
                        if (!expected.getMessage().contains("идентификации PA")) throw expected;
                    }
                }
                try {
                    live.poll(state);
                    throw new AssertionError("Changed slot accepted");
                } catch (PaProtocol.SlotChanged expected) {
                    if (live.consumePendingWrite()) throw new AssertionError("Unexpected pending write");
                }
            } finally {
                dsp.get(5, TimeUnit.SECONDS);
            }
        }
        System.out.println("PA" + model + " " + size + " bytes: 20 reconnects, SN/FW/slot rejected, no writes");
    }

    public static void main(String[] args) throws Exception {
        run(6, 123);
        run(6, 142);
        run(8, 133);
    }
}
