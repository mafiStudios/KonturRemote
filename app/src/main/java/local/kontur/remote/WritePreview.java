package local.kontur.remote;

import java.util.Arrays;

/** Generates and inspects the captured single-parameter frame profile offline. */
public final class WritePreview {
 private static final int FRAME_SIZE = 32;
 private static final int COMMAND = 0x29;
 private static final long MIN_GAIN_RAW = Snapshot.encode(-30);
 private static final long MAX_GAIN_RAW = Snapshot.encode(3);

 private WritePreview() {}

 // Only exact parameter tuples observed in the single-parameter capture profile.
 public enum Parameter {
  IN1_GAIN(0x8000,0x44f5,0x10,0x00),
  OUT1_GAIN(0x0412,0x4561,0x10,0x80),
  OUT2_GAIN(0x0317,0x455d,0x10,0x81),
  IN1_MUTE(0x7700,0x44d5,0x11,0x00),
  OUT1_MUTE(0xfb11,0x4525,0x11,0x80),
  OUT2_MUTE(0xfa16,0x4529,0x11,0x81),
  OUT1_DELAY(0x0e12,0x0548,0x04,0x80),
  OUT2_DELAY(0x0d17,0x0549,0x04,0x81);
  final int object,address,type,channel;
  Parameter(int object, int address, int type, int channel) {
   this.object = object;
   this.address = address;
   this.type = type;
   this.channel = channel;
  }
 }

 public static final class Frame {
  public final Parameter parameter;
  public final int sequence;
  public final long rawValue;

  private Frame(Parameter parameter, int sequence, long rawValue) {
   this.parameter = parameter;
   this.sequence = sequence;
   this.rawValue = rawValue;
  }
 }

 public static byte[] gain(Parameter parameter, int sequence, double db) {
  if (parameter == null || parameter.type != 0x10 || !Double.isFinite(db) || db < -30 || db > 3) {
   throw new IllegalArgumentException("Offline gain range -30..3 dB");
  }
  return raw(parameter, sequence, Snapshot.encode(db));
 }

 public static byte[] raw(Parameter parameter, int sequence, long value) {
  if (parameter == null || sequence < 0 || sequence > 255 || value < 0 || value > 0xffffffffL) {
   throw new IllegalArgumentException("Invalid offline parameter, sequence or unsigned value");
  }
  if (parameter.type == 0x11 && value != 0 && value != 0x01000000L) {
   throw new IllegalArgumentException("Unsupported raw mute value");
  }
  if (parameter.type == 0x04 && value > 2) {
   throw new IllegalArgumentException("Offline raw delay values 0..2");
  }
  if (parameter.type == 0x10 && (value < MIN_GAIN_RAW || value > MAX_GAIN_RAW)) {
   throw new IllegalArgumentException("Offline gain range -30..3 dB");
  }

  byte[] frame = new byte[FRAME_SIZE];
  frame[0] = 0x7b;
  frame[1] = COMMAND;
  frame[6] = (byte) sequence;
  frame[7] = 0x0a;
  frame[8] = (byte) (parameter.object >>> 8);
  frame[9] = (byte) parameter.object;
  frame[10] = 4;
  frame[12] = (byte) (parameter.address >>> 8);
  frame[13] = (byte) parameter.address;
  for (int i = 0; i < 4; i++) frame[14+i] = (byte) (value >>> (24-8*i));
  frame[18] = (byte) parameter.type;
  frame[19] = (byte) parameter.channel;
  long crc = Protocol.crc(frame, 6);
  for (int i = 0; i < 4; i++) frame[2+i] = (byte) (crc >>> (8*i));
  return frame;
 }

 /** Checks CRC, the exact captured tuple and the offline value bounds. */
 public static Frame inspect(byte[] frame) {
  if (frame == null || frame.length != FRAME_SIZE || frame[0] != 0x7b || frame[1] != COMMAND) {
   throw new IllegalArgumentException("Expected a 32-byte 0x29 frame");
  }
  if (Protocol.le(frame, 2) != Protocol.crc(frame, 6)) {
   throw new IllegalArgumentException("Write preview CRC mismatch");
  }

  int sequence = Snapshot.u(frame, 6);
  long value = Snapshot.value(frame, 14);
  for (Parameter parameter : Parameter.values()) {
   if (parameter.object == Snapshot.id(frame, 8) && parameter.address == Snapshot.id(frame, 12)
     && parameter.type == Snapshot.u(frame, 18) && parameter.channel == Snapshot.u(frame, 19)) {
    if (!Arrays.equals(frame, raw(parameter, sequence, value))) {
     throw new IllegalArgumentException("Unsupported single-parameter frame layout");
    }
    return new Frame(parameter, sequence, value);
   }
  }
  throw new IllegalArgumentException("Parameter tuple is outside the offline preview profile");
 }

 /** Matches the captured two-byte response shape. It provides no readback. */
 public static boolean ackMatches(byte[] ack, int sequence) {
  return sequence >= 0 && sequence <= 255 && ack != null && ack.length == 2
    && ack[0] == 1 && (ack[1] & 255) == sequence;
 }
}
