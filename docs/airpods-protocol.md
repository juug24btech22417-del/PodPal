# What CAPod does, and what PodPal now does with it

This is the decode chain reverse-engineered from
[d4rken-org/capod](https://github.com/d4rken-org/capod) (files:
`protocol/ContinuityProtocol.kt`, `protocol/ProximityPairing.kt`,
`ble/devices/ApplePods.kt`, `ble/devices/DualApplePods.kt`). PodPal keeps its
own implementation, but the rules below are now identical, which is what makes
its numbers trustworthy when a status frame arrives.

## 1. Framing

Apple manufacturer data (company id `0x004C`, stripped by Android) is **not one
message**, it is a chain of `type (1) · length (1) · payload (length)` records.
CAPod walks the chain and keeps every record; PodPal does the same
(`AirPodsAdv.messages`). A device that is both being located and reporting status
sends `0x12` followed by `0x07`, so assuming the first record is the status one
loses the packet.

`length` counts the payload only, so a record is `length + 2` bytes and the
nominal AirPods status record is `07 19 … ` = 27 bytes.

## 2. Which records are decodable

CAPod's `ProximityPairing.Decoder` accepts a `0x07` record **only if its first
payload byte (blob offset 2) is `0x01`**. Everything else is dropped on purpose:

| offset 2 | meaning | usable? |
|---|---|---|
| `0x01` | cleartext status broadcast | yes |
| `0x00` | discoverable / pairing / handshake frame | no — different layout, model id only |
| `0x07` | identity-address frame sent while connecting (CAPod #603) | no — bytes at the status offsets are junk |

Reading the `0x00` / `0x07` frames at the status offsets is what produced ghost
devices with impossible battery values in CAPod before #609. PodPal reports the
`0x00` frame as `AdvResult.PairingMode` (model name only) so the UI can say "your
pods are being heard but are not reporting" instead of staying silent.

**PodPal v1.8 finding:** an unfiltered scan on this phone delivered nothing but
`07 0F 00 0E 20 …` — a 17-byte pairing-mode frame (model `0x0E20`, then the
6-byte pairing address, then random bytes). There is no battery in that frame,
so the fix was not the decoder but *how the scan is started* (section 6).

## 3. Status fields (offsets from the `07` type byte, company id excluded)

| off | field |
|---|---|
| 0–1 | `07`, `19` |
| 2 | prefix, must be `01` |
| 3–4 | model id, big endian (`0E 20` = AirPods Pro) |
| 5 | status bits: b1 primary in ear, b2 both in case, b3 secondary in ear, b4 one pod in case, b5 primary is left, b6 this pod in case |
| 6 | batteries: low nibble primary pod, high nibble secondary pod |
| 7 | low nibble case battery, high nibble charging flags: b0 primary, b1 secondary, b2 case |
| 8 | lid: bits 0–2 open counter, bit 3 = lid shut |
| 9 | colour |
| 10 | suffix, `00` |
| 11–26 | encrypted payload (needs the pod's key; not used) |

## 4. Rules that are easy to get wrong

- **Left/right is not fixed.** Only one pod advertises at a time and they swap
  the primary (microphone) role. Status bit 5 = "primary is left". When it is
  clear, every nibble and bit pair is mirrored (`areValuesFlipped`).
- **In-ear gets a second flip.** CAPod: `isLeftPodInEar = (bit5==1) XOR (bit6==1)
  ? bit3 : bit1`. Ignoring the bit-6 xor reports the wrong bud as worn.
- **Nibbles**: `0..9` → 0–90 %, `0xA` → 100 %, `0xF` → unknown/absent,
  `0xB..0xE` → CAPod clamps to 100 %.
- **Lid is only reliable from a pod inside the case** (bit 6 set) or when both
  pods are in the case (bit 2). An out-of-case pod carries a stale lid byte that
  always reads "open", so PodPal reports lid as unknown in that case.

## 5. Case-only records

`07 11 …` is the case's own broadcast (lid state, case battery in the encrypted
block). PodPal rejects it as a pod status record; a false battery read from it is
a known trap.

## 6. Why CAPod sees battery on the same phone

`monitor/core/ble/BlePodMonitor.kt` does not scan openly. Unless the user
enables "show unfiltered devices", it starts the scan with
`ProximityPairing.getBleScanFilter()` — a **controller-level filter** for
company `0x004C` plus manufacturer bytes `07 19` — and
`ScanFilterPolicy.PROXIMITY_PAIRING`.

That detail matters on this Samsung: an open / company-only scan is handed the
17-byte `07 0F 00 …` pairing variant, while the 27-byte `07 19 01 …` status
frame only shows up when the controller is told to match `07 19`. So the same
pods, same phone, give CAPod decodable data and gave PodPal nothing. PodPal
v1.9 makes that the first scan configuration and only stops rotating settings
once something actually decodes.

## 7. If the filter still yields nothing

CAPod also speaks AAP directly over a BR/EDR L2CAP socket
(`aap/engine/AapConnection.kt`, PSM in `AapConnection`, handshake
`00 00 04 00 01 00 02 00`, battery notification `04 00 04 00 0f 00 ff ff ef ff`).
**The gate neither path mentions on its own:** Apple's pods only broadcast the
full `07 19 01 …` status frame *and* only keep an AAP L2CAP session open while
they are **classically connected to this phone** (HEADSET/A2DP). Disconnected —
idle in the case, or connected to a laptop — they broadcast the short pairing
frame `07 0F 00 …` instead, and an L2CAP channel to them opens and is dropped at
the first read (`IOException: read failed, socket might closed or timeout, read
ret: -1`). That is exactly what CAPod's `AapAutoConnect.initialConnect()` encodes:
it intersects the device profiles with `bluetoothManager.connectedDevices`
(the HEADSET profile's connected list) before it will connect at all. PodPal
v2.2 does the same and reports the link state in its diagnostics.

That path gives 1% battery and ear detection without any advertisement. The
socket itself is a public API — `BluetoothDevice.createInsecureL2capChannel(psm)`
since Android 10 — so no hidden-API exemption is involved. PodPal v2.1 tries that
first, then `createL2capChannel`, then `BluetoothSocketSettings`, and only then
the obsolete hidden `createInsecureL2capSocket`; the AAP line names the factory
that worked, or lists why each one failed. (v2.0 wrongly used the hidden factory
only, so it reported `NoSuchMethodException` on Samsung's Android 16 build.)

## 8. What could not be verified here

AAP cannot be exercised from this Windows laptop: Winsock exposes `AF_BTH` only
with `BTHPROTO_RFCOMM`, and raw L2CAP (`AF_BTH` + `BTHPROTO_L2CAP`, SOCK_SEQPACKET)
is refused with `WSAEAFNOSUPPORT` (WinError 10044). `.toolchain/ble-sniff/aap_test.py`
keeps the exact conversation for a Linux box, where a raw L2CAP socket works.

So the AAP client in PodPal is built from CAPod's source, not from a capture.
Its first sentence on a phone should be either `AAP: connected, …` or a concrete
failure naming the socket factory that failed — both are shown in the
diagnostics card.

## 9. Verified locally

Earlier laptop capture of the same pair (before this state change):

```
07 19 01 0E 20 25 AA 93 31 …   → model 0x0E20, L 100 %, R 100 %, case 30 %
```

That is a real status frame, so the parsing path is exercised; the open problem
is the phone's current traffic, not the decoder.

## 10. Findings & Build Log

### v2.3 / v2.4 (Verified on Samsung Galaxy S24 Ultra, Android 16 / One UI 8)
- **Problem diagnosed**: In v2.1/v2.2, `AapClient.openSocket()` used `BluetoothDevice.createInsecureL2capChannel(AAP_PSM)`. Although public in API 29+, this method creates a **BLE** L2CAP CoC socket (`TYPE_L2CAP_LE`). Apple's AAP protocol operates exclusively over **Classic BR/EDR L2CAP** (PSM 0x1001, `TYPE_L2CAP` = 3). The AirPods firmware dropped the BLE channel immediately upon receiving the handshake, causing the observed `read failed, socket might closed or timeout, read ret: -1`.
- **Why v2.0 had failed**: v2.0 threw `NoSuchMethodException` on `createInsecureL2capSocket` because Android's hidden-API enforcement (greylist/blacklist) intercepts reflection calls to internal methods.
- **Fix applied**: Ported CAPod's `HiddenApiBypass`, `ArtMirror`, and `NeverCall` to grant hidden-API exemptions for `Landroid/bluetooth/`.
- Implemented `L2capSocketFactory` attempting:
  1. `BluetoothSocketSettings` (API 37+ / Android 15 QPR2+, `TYPE_L2CAP = 3`)
  2. `BluetoothDevice.createInsecureL2capSocket` via `HiddenApiBypass`
  3. `BluetoothDevice.createL2capSocket` (secure) via `HiddenApiBypass`
- Added 10-second handshake watchdog to prevent blocking `input.read()` indefinitely on a half-open socket.
- Added comprehensive hex logging for outgoing handshake/enable/InitExt frames and incoming responses under logcat tag `PodPalAap`.
- **Live Device Test Evidence (Galaxy S24 Ultra, serial RZCXB0LKVYJ)**:
  - Strategy 1 (`BluetoothSocketSettings`) rejected with `IllegalArgumentException: invalid socketType - 3` on this Samsung Android 16 build.
  - Strategy 2 (`HiddenApiBypass` + `createInsecureL2capSocket`) **succeeded completely**:
    - `setHiddenApiExemptions OK: [Landroid/bluetooth/]`
    - Socket opened and connected to `Sai’s AirPods Pro` (BR/EDR address `00:8A:76:15:4E:22`).
    - Handshake accepted: `01 00 04 00 00 00 01 00 ...`
    - Live battery packet received: `04 00 04 00 04 00 03 04 01 64 02 01 02 01 64 00 01 08 01 00 04 01` (Left 100%, Right 100%, Case chargingState 0x04 disconnected).
    - Live ear-detection received: `04 00 04 00 06 00 01 01` (out of ear).
    - UI and notification updated to real battery percentages and connected status.
- **v2.4 refinement**: Filtered out disconnected case readings (`chargingState == 0x04`) so the case battery is not falsely displayed as 0% when the buds are outside the closed case.

