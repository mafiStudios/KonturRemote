package local.kontur.remote;

import java.io.*;
import java.util.Arrays;
import java.util.HexFormat;

/** C8 KADSP capture, inactive slot 4. No socket or device is needed. */
public class C8PresetWireTest {
 private static void exact(String hex,byte[] actual){
  if(!Arrays.equals(HexFormat.of().parseHex(hex),actual))throw new AssertionError(Protocol.hex(actual));
 }
 public static void main(String[] args)throws Exception{
  exact("7b408f3464d29f3a000004000000000000000000000000000000000000000000",Protocol.storedPresetHeader(4));
  exact("7b44839d987c2000000004000000000000000000000000000000000000000000",Protocol.presetNameHeader(4));
  byte[] name=Protocol.presetNamePacket("TestC8");
  exact("5465737443380000000000000000000000000000000000000000000000000000",Arrays.copyOfRange(name,4,36));
  if(Protocol.crc(name,4)!=Protocol.le(name,0))throw new AssertionError("C8 name CRC");
 }
}
