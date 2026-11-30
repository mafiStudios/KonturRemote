package local.kontur.remote;

import java.nio.file.*;
import java.util.*;

public class WritePreviewTest {
 private static final HexFormat HEX = HexFormat.of();
 private static final WritePreview.Parameter GAIN = WritePreview.Parameter.IN1_GAIN;
 private static final WritePreview.Parameter MUTE = WritePreview.Parameter.IN1_MUTE;
 private static final WritePreview.Parameter DELAY = WritePreview.Parameter.OUT1_DELAY;

 private static void require(boolean passed, String message) {
  if (!passed) throw new AssertionError(message);
 }

 private static void rejects(Runnable action, String message) {
  try {
   action.run();
  } catch (IllegalArgumentException expected) {
   return;
  }
  throw new AssertionError(message);
 }

 private static void assertFrame(byte[] frame, WritePreview.Parameter parameter, int seq, long value) {
  WritePreview.Frame decoded = WritePreview.inspect(frame);
  require(decoded.parameter == parameter && decoded.sequence == seq && decoded.rawValue == value,
    "Wrong decoded fields: " + HEX.formatHex(frame));
  require(Arrays.equals(frame, WritePreview.raw(parameter, seq, value)), "Frame did not round-trip");
 }

 private static Set<String> checkLegacyVectors() throws Exception {
  Set<String> vectors = new HashSet<>();
  EnumSet<WritePreview.Parameter> parameters = EnumSet.noneOf(WritePreview.Parameter.class);
  for (String line : Files.readAllLines(Path.of("tests/write-vectors.txt"))) {
   if (line.isBlank() || line.startsWith("#")) continue;
   String[] parts = line.split("\\s+");
   WritePreview.Parameter parameter = WritePreview.Parameter.valueOf(parts[0]);
   byte[] expected = HEX.parseHex(parts[1]);
   int seq = expected[6] & 255;
   long value = Snapshot.value(expected, 14);
   assertFrame(expected, parameter, seq, value);
   if (parameter.type == 0x10) {
    double db = Math.rint(Snapshot.db(value)*4)/4;
    require(Arrays.equals(expected, WritePreview.gain(parameter, seq, db)), "Gain encoding: " + line);
   }
   require(vectors.add(parts[1]), "Duplicate vector: " + line);
   parameters.add(parameter);
  }
  require(vectors.size() == 23 && parameters.equals(EnumSet.allOf(WritePreview.Parameter.class)),
    "Legacy fixture coverage changed");
  return vectors;
 }

 private static void checkCapturedReplies(Set<String> legacy) throws Exception {
  Set<String> paired = new HashSet<>();
  int supportedExtra = 0, unsupported = 0;
  for (String line : Files.readAllLines(Path.of("tests/write-acks.txt"))) {
   if (line.isBlank() || line.startsWith("#")) continue;
   String[] parts = line.split("\\s+");
   byte[] request = HEX.parseHex(parts[2]);
   byte[] reply = HEX.parseHex(parts[3]);
   int seq = request[6] & 255;
   require(Integer.parseInt(parts[1]) > Integer.parseInt(parts[0]), "Reply precedes request");
   require(paired.add(parts[2]), "Duplicate request: " + line);
   require(Protocol.le(request, 2) == Protocol.crc(request, 6), "Invalid fixture CRC");
   require(WritePreview.ackMatches(reply, seq), "Captured reply mismatch: " + line);
   require(!WritePreview.ackMatches(reply, (seq+1)&255), "Wrong sequence accepted");
   if (legacy.contains(parts[2])) continue;
   if (request[7] == 0x0b) {
    rejects(() -> WritePreview.inspect(request), "Unsupported five-byte profile accepted");
    unsupported++;
   } else {
    WritePreview.Frame decoded = WritePreview.inspect(request);
    assertFrame(request, decoded.parameter, seq, Snapshot.value(request, 14));
    supportedExtra++;
   }
  }
  require(paired.containsAll(legacy) && supportedExtra == 4 && unsupported == 4 && paired.size() == 31,
    "Missing captured replies or extra writes");
 }

 private static void updateCrc(byte[] frame) {
  long crc = Protocol.crc(frame, 6);
  for (int i = 0; i < 4; i++) frame[2+i] = (byte) (crc >>> (8*i));
 }

 private static void checkValidation() {
  long unity = 0x01000000L;
  byte[] valid = WritePreview.raw(GAIN, 255, unity);
  assertFrame(valid, GAIN, 255, unity);
  assertFrame(WritePreview.raw(MUTE, 0, 0), MUTE, 0, 0);
  assertFrame(WritePreview.raw(MUTE, 255, unity), MUTE, 255, unity);
  for (int value = 0; value <= 2; value++) {
   assertFrame(WritePreview.raw(DELAY, 0, value), DELAY, 0, value);
  }
  for (double db : new double[]{-30, 3}) {
   assertFrame(WritePreview.gain(GAIN, 0, db), GAIN, 0, Snapshot.encode(db));
  }
  for (double db : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -30.01, 3.01}) {
   rejects(() -> WritePreview.gain(GAIN, 0, db), "Invalid gain accepted");
  }
  rejects(() -> WritePreview.gain(MUTE, 0, 0), "Non-gain parameter accepted");
  rejects(() -> WritePreview.gain(null, 0, 0), "Null gain parameter accepted");
  rejects(() -> WritePreview.raw(null, 0, 0), "Null raw parameter accepted");
  rejects(() -> WritePreview.raw(GAIN, -1, unity), "Negative sequence accepted");
  rejects(() -> WritePreview.raw(GAIN, 256, unity), "Overflowing sequence accepted");
  rejects(() -> WritePreview.raw(GAIN, 0, Snapshot.encode(-30)-1), "Low raw gain accepted");
  rejects(() -> WritePreview.raw(GAIN, 0, Snapshot.encode(3)+1), "High raw gain accepted");
  rejects(() -> WritePreview.raw(MUTE, 0, 1), "Invalid raw mute accepted");
  rejects(() -> WritePreview.raw(DELAY, 0, 3), "Unobserved delay accepted");
  rejects(() -> WritePreview.raw(DELAY, 0, -1), "Negative raw value accepted");
  rejects(() -> WritePreview.raw(DELAY, 0, 0x100000000L), "Overflowing raw value accepted");

  rejects(() -> WritePreview.inspect(null), "Null frame accepted");
  rejects(() -> WritePreview.inspect(Arrays.copyOf(valid, 31)), "Truncated frame accepted");
  rejects(() -> WritePreview.inspect(Arrays.copyOf(valid, 33)), "Overlong frame accepted");
  for (int i = 0; i < valid.length; i++) {
   byte[] corrupt = valid.clone();
   corrupt[i] ^= 1;
   rejects(() -> WritePreview.inspect(corrupt), "Uncorrected corruption accepted at byte " + i);
  }
  for (int offset : new int[]{0, 1, 7, 8, 9, 10, 11, 12, 13, 14, 18, 19, 20, 31}) {
   byte[] unsupported = valid.clone();
   unsupported[offset] ^= 0x40;
   updateCrc(unsupported);
   rejects(() -> WritePreview.inspect(unsupported), "CRC-valid invalid field at byte " + offset);
  }

  require(WritePreview.ackMatches(new byte[]{1, 0}, 0), "Sequence 0");
  require(WritePreview.ackMatches(new byte[]{1, (byte) 255}, 255), "Unsigned sequence 255");
  require(!WritePreview.ackMatches(new byte[]{1, 0}, -1), "Negative ACK sequence");
  require(!WritePreview.ackMatches(new byte[]{1, 0}, 256), "Overflowing ACK sequence");
  for (byte[] reply : new byte[][]{null, {}, {1}, {2, 0}, {1, 1}, {1, 0, 0}}) {
   require(!WritePreview.ackMatches(reply, 0), "Malformed reply accepted");
  }
 }

 private static void checkTransportAllowlist() {
  Set<Integer> readCommands = Set.of(0x24, 0x30, 0x41, 0x43);
  byte[] payload = Arrays.copyOfRange(WritePreview.raw(GAIN, 0, 0x01000000L), 6, 32);
  for (int command = 0; command <= 255; command++) {
   final int cmd = command;
   if (readCommands.contains(cmd)) {
    require((Protocol.frame(cmd, new byte[0])[1]&255) == cmd, "Read command rejected");
   } else {
    rejects(() -> Protocol.frame(cmd, payload), "Transport accepted command " + cmd);
   }
  }
  rejects(() -> Protocol.frame(-1, payload), "Negative command accepted");
  rejects(() -> Protocol.frame(0x129, payload), "Truncated command accepted");
 }

 public static void main(String[] args) throws Exception {
  checkCapturedReplies(checkLegacyVectors());
  checkValidation();
  checkTransportAllowlist();
  System.out.println("PASS: 23 exact vectors, 31 captured replies, frame validation and read-command allowlist");
 }
}
