# 0x28: PEQ and crossover writes — original PCAP evidence

Source: user-supplied kontur.zip (SHA-256 a3bfaf2f34e55bfe047d5c3ac494f2c7cad298ae03caabc7c0d42b3cf7ffb0fb), `потыкал эквалайзер.pcapng` (SHA-256 85c423b3996b207470d2b3775c2cd9aecf50733e0082251752b8f349bbb7c2a0).

This is a two-stage **write**, not a read. In 60 complete exchanges in this capture, client port -> TCP 7001 sends a 32-byte 0x28 header; server replies 01; client sends a 64- or 139-byte data packet; server replies 01. Both replies are in the same TCP connection. All 60 data packets pass IEEE CRC32 over bytes 4..end with the stored CRC little endian at 0..3. There are also eight isolated server responses 02; their semantics are not established and they must not be treated as success.

Observed headers (32 bytes):
- PEQ: 7b281b835c313c0000003c000000000000000000000000000000000000000000
- crossover: 7b289c72de0f8700000087000000000000000000000000000000000000000000

The two little-endian length fields at offsets 6 and 10 both equal the size of the following packet minus four CRC bytes (60 and 135 respectively).

## 64-byte PEQ payload (40 complete exchanges)

| Byte offset | Observed meaning |
|---|---|
| 0–3 | CRC32 little endian |
| 4–5 | Offset into snapshot, little endian |
| 6–7 | 01 05 |
| 8–31 | coefficient record (format not fully confirmed) |
| 32–33 | DSP record address, big endian, matches snapshot bytes at the declared offset |
| 34–37 | 00 00 00 05 |
| 38–39 | two flags, exact UI semantics unconfirmed |
| 40–47 | frequency, IEEE754 double big endian |
| 48–55 | Q, IEEE754 double big endian |
| 56–63 | gain dB, IEEE754 double big endian |

Observed first five bands on two synchronized outputs:
- OUT1 offsets 4636, 4684, 4732, 4780, 4828; addresses 04fd, 0502, 0507, 050c, 0511.
- OUT2 offsets 5915, 5963, 6011, 6059, 6107; addresses 04b2, 04b7, 04bc, 04c1, 04c6.
- First band frequency 1000 and 101 Hz (frames 1489/1493); Q 1, 4, 72.134, 4.80033004480248 (1610,1698,1777,1882); gain +1 dB (1300/1304). These are observed values, not safe or supported full ranges.
- At 0 dB the observed coefficient record is neutral; +1 dB changes coefficient bytes. Do not simply modify the three double fields while reusing nonmatching coefficients.

Example frame 1882 (OUT2 B1, 1000 Hz, Q 4.80033004480248, 0 dB):
775358db1b17010560000000000000000000010000000000000000000000000004b2000000050000408f40000000000040133389b821bb410000000000000000
Header 1880 / reply 1881 / data 1882 / reply 1883.

## 139-byte crossover payload (20 complete exchanges)

Offset 4..5 is a little-endian snapshot offset. Four repeated coefficient/address groups and trailing control fields are observed. The trailing double at 131..138 is big endian frequency. The first address (32..33) matches the snapshot bytes at the declared offset.
- OUT1: offset 5357, address 6007, 65 Hz; offset 5450, address 601b, 200 Hz.
- OUT2: offset 6636, address 602f, 65 Hz; offset 6729, address 6043, 200 Hz.
- These map to the snapshot frequency offsets +85 relative to the declared object offset.
- Frames 248/252 and 320/324 show the 65 Hz setting with byte 130 changing 02 -> 04; frames 575/579 and 654/658 show 200 Hz with byte 130 changing 03 -> 04. Frames 908/916 and 944/948 show different flags and neutral coefficient records. Interpretation of slope, family and bypass flags is still provisional.
- There is no basis here for arbitrary coefficient generation or for enabling unverified filter writes.

## Independent snapshot comparison

Reassembled `подключение.pcapng` and `повторный вход.pcapng` from their segmented TCP payloads, validating all 30 block CRCs for each snapshot.
- Initial SHA-256: 7582b9201bca003d2999ebecf06c8ea242649ce6a42de5718d6b5685fb5bbb62.
- Subsequent SHA-256: f7fe3389e1c08b07e7c0fbb8b3d86421ca21cb4a846911fc688660a0d6b0e31a.
- Only 14 bytes differ: 4669–4675 and 5948–5954. The doubles beginning at offsets 4668 and 5947 change from 4.362 to 4.80033004480248, exactly matching the captured PEQ write at frames 1882 and 1886. This is strong independent evidence for the Q field and persistence across these recorded sessions; it does not demonstrate every command or flag.
- Gain and frequency remain unchanged in these snapshots.

No device connection or real write was made during this analysis. This note deliberately does not enable the EQ/crossover transport.

## Reconstructed PEQ coefficient calculation

At payload offsets 10,14,18,22,26: signed big-endian integers scaled by 2^24 (Q24).
The sample rate inferred from the captured nonzero-gain coefficients is 96000 Hz.
Let w=2*pi*f/96000, t=sin(w)/(2Q), A=10^(gain_dB/20).
For positive gain, n=t*A and d=t; for negative gain, n=t and d=t/A.
The observed order is [b2,b1,b0,-a2,-a1]:
[(1-n), -2cos(w), (1+n), -(1-d), 2cos(w)] / (1+d).
Round each coefficient times 2^24 to the nearest integer.
At exactly 0 dB KADSP instead sends the neutral [0,0,1,0,0] profile.
Matches all five signed coefficients for captured +1 dB and five OUT5 bands in a8_settings_v2.bin: (140,5,-9), (1100,5,-9), (380,4,+5), (730,7,-5), (850,2,-3). Snapshot coefficient values begin 22 bytes before each frequency double in the observed layout. OUT6 duplicates the same five records. OUT8 at 49 Hz/-7 dB has neutral coefficients, with a nonzero flag; flag semantics remain unverified.
PeqPreview is intentionally offline-only, and limits packet construction to the first five bands of OUT1/OUT2. Flags are preserved as raw values, not interpreted. Bounds are conservative offline research constraints, not device specifications. No arbitrary PEQ hardware write is enabled by this commit.
