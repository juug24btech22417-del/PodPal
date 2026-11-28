# Handoff brief: make PodPal detect AirPods Pro (1st gen) on a Galaxy S24 Ultra

## Your job

You are taking over a working Android project called **PodPal** (`C:/Users/dhruv/Desktop/Airpods`, package `com.podpal`). It is an AirPods companion app for Android. The UI, service, notification, widget, popup, ear-detection and Find-My code all exist and build. **One thing does not work: the app never receives AirPods data.** For ~7 hours across several attempts the battery has never appeared on the phone. Your job is to fix that on real hardware, not to refactor the app.

Treat every fact in this document as verified evidence unless it is explicitly labelled a hypothesis. Do not re-derive it from scratch, and do not "clean up" the project first.

---

## 1. Environment

- Host: Windows 11, bash shell (Git Bash). Use POSIX syntax.
- Project root: `C:/Users/dhruv/Desktop/Airpods`
- Local (not global) toolchain, already installed:
  - JDK 21: `.toolchain/jdk-21.0.13.1+2`
  - Android SDK: `.toolchain/android-sdk` (platform 35, build-tools 35.0.0, `platform-tools/adb.exe`)
  - Gradle 8.13: `.toolchain/gradle-8.13/bin/gradle`
- Build:
  ```bash
  export JAVA_HOME="C:/Users/dhruv/Desktop/Airpods/.toolchain/jdk-21.0.13.1+2"
  export ANDROID_HOME="C:/Users/dhruv/Desktop/Airpods/.toolchain/android-sdk"
  ./.toolchain/gradle-8.13/bin/gradle --no-daemon --console=plain assembleDebug
  ```
  APK: `app/build/outputs/apk/debug/app-debug.apk`
- Install: `.toolchain/android-sdk/platform-tools/adb.exe install -r app/build/outputs/apk/debug/app-debug.apk`
- Version bump after every installable change (`app/build.gradle.kts`, currently `versionCode 13` / `versionName "2.2"`) so screenshots can be attributed.
- Reference source, already cloned locally: `.toolchain/capod` (shallow clone of `https://github.com/d4rken-org/capod`). Read it. It is the app that *does* work on this exact phone. You may port its logic into PodPal; it is GPLv3, so keep attribution in the README if you copy substantial code.
- Min SDK 29, compile/target SDK 35, Kotlin 2.0.21, AGP 8.7.3, XML views + viewBinding (no Compose).

Debugging tools available on the phone: `adb logcat`, `adb shell dumpsys bluetooth_manager`, `adb shell dumpsys bluetooth_a2dp`, and the app's own in-app diagnostics card (see §6). The user can install APKs and report screenshots, and can put the AirPods in the case / in ears on request. Ask them to run `adb` wirelessly if convenient.

---

## 2. Hardware and OS

- Phone: Samsung Galaxy S24 Ultra, Android 16 / One UI 8 (Samsung Bluetooth stack, not AOSP).
- Pods: AirPods Pro, 1st generation (model id `0x0E20`). The user owns no other Apple audio device.
- The pods are paired/bonded with the phone under the name containing "AirPods". Their classic (BR/EDR) address is `00:8A:76:15:4E:22`.
- The same pods were also paired to a Windows laptop at one point, so they can end up connected to another host — that matters a lot (see §3).

---

## 3. What is known for certain (evidence, not guesses)

AirPods expose data through two independent paths. PodPal implements both. Both currently fail on this phone.

### Path A — BLE proximity-pairing advertisement (PodPal's main path)

Apple manufacturer data (company id `0x004C`) is a chain of `type / length / payload` records. Only a `0x07` record whose first payload byte is `0x01` is the 27-byte status frame containing battery, ear state and lid state.

- **Verified on the laptop** with a passive BLE sniffer while the pods were connected to it: the pods broadcast
  `07 19 01 0E 20 25 AA 93 31 …` — 27 bytes, model `0x0E20`, L 100 %, R 100 %, case 30 %.
  Decoding that exact frame with PodPal's decoder yields correct values, so the decoder is not the bug.
- **Verified on the phone:** an open scan (and an Apple-company-filtered scan) only ever yields the 17-byte *pairing-mode* frame
  `07 0F 00 0E 20 00 8A 76 15 4E 22 15 E4 E4 4B 39 00` — model id plus pairing address, no battery.
  Counts from the failing builds: 1,600–4,300 Apple packets per session, all `07 0F`, zero decodable.
- CAPod on this same phone does show battery, and its scanner is not open: it starts with a **controller-level** `ScanFilter` on company `0x004C` with manufacturer bytes `07 19` (`ProximityPairing.getBleScanFilter()`).
- PodPal v1.9+ implements that filter as the first of nine rotating scan variants (`PodScanner.proximityFilter()`), plus the Apple filter, open scan, PendingIntent/broadcast delivery, legacy-only, and "report every advertisement" settings. On this phone the proximity-filter variant reported **0 packets** during its 15 s window, while open/Apple variants reported hundreds — so the pods are not matching `07 19` and exactly one conclusion follows: **the pods are not broadcasting the status frame at all while PodPal looks.**

### Path B — AAP over a BR/EDR L2CAP channel (CAPod's second path)

AAP lives on L2CAP PSM `0x1001`. After connecting, the client sends a 16-byte handshake, two notification-enable packets, InitExt, and a private-key request, then reads battery (`0x0004`) and ear-detection (`0x0006`) notifications. PodPal's byte sequences are identical to CAPod's (checked line by line against `DefaultAapDeviceProfile`).

Failures observed so far, in order:

| Build | Result |
|---|---|
| v2.0 | `NoSuchMethodException: android.bluetooth.BluetoothDevice.createInsecureL2capSocket` — it used only the hidden factory |
| v2.1 | Socket opened, handshake written, first read returned `IOException: read failed, socket might closed or timeout, read ret: -1`; the same run showed the diagnostic "Configurations tried" with the proximity filter at **0 packets** |
| v2.2 | Adds a classic-link gate + `PodLink`, but the user reports it still does not show battery. The exact diagnostics text from v2.2 was never captured — **get it before changing anything.** |

### The gate both paths share (the key insight so far)

Apple's pods only broadcast the long `07 19 01 …` status frame, and only keep an AAP L2CAP channel open, **while they are classically connected to this phone** (HEADSET and/or A2DP). Disconnected — idle in the case, out of range, or connected to a laptop — they broadcast the short `07 0F 00 …` pairing frame instead, and an L2CAP channel to them opens and is dropped at the first read: exactly the `read ret: -1` seen in v2.1.

This is encoded in CAPod's `monitor/core/aap/AapAutoConnect.kt`: `initialConnect()` combines the device profiles with `BluetoothManager.connectedDevices` and only connects to addresses that are actually connected. PodPal v2.2 copies that idea in `core/PodLink.kt`.

---

## 4. Current code (read these files first)

| File | Role |
|---|---|
| `app/src/main/java/com/podpal/core/PodState.kt` | `AirPodsAdv`: frames the manufacturer-data record chain, decodes the `07 19 01` status frame (left/right/case %, charging, ear bits, lid). Rules match CAPod's `ProximityPairing.Decoder` including the primary-is-left mirroring and the in-ear bit-6 XOR. Also reports `AdvResult.PairingMode` for `07 0F` frames. |
| `app/src/main/java/com/podpal/core/PodScanner.kt` | Nine rotating scan variants, 15 s each, controller filter first; watchdog restarts silent scans; `ScanStats.closeConfig()` records what each abandoned configuration achieved. |
| `app/src/main/java/com/podpal/core/AapClient.kt` | AAP worker thread: `PodLink` gate → open socket (insecure channel → secure channel → `BluetoothSocketSettings` → hidden factory) → 5 s connect deadline → handshake/enable/InitExt/key request → read loop → battery/ear handlers. |
| `app/src/main/java/com/podpal/core/PodLink.kt` | HEADSET/A2DP/LE_AUDIO profile proxies, `bondedPods()`, `isConnected()`, `profilesReady()`, `requestConnect()` via reflection on `BluetoothA2dp.connect`. |
| `app/src/main/java/com/podpal/core/ScanStats.kt` | Shared diagnostics counters, per-type histogram, raw-hex ring, `aapStatus`, `linkStatus`, configuration history. |
| `app/src/main/java/com/podpal/service/PodMonitorService.kt` | Foreground service; owns `PodScanner` + `AapClient`; both call `onState`; drives notification, popup, ear auto-pause/resume, case alerts. |
| `app/src/main/java/com/podpal/ui/MainActivity.kt` | 1 s diagnostics card (packet counts, last hex, reject reason, AAP status, link status, configuration history). |
| `docs/airpods-protocol.md` | Full protocol write-up: record chain, field offsets, decode rules, the connection gate, the socket-route history, the Windows L2CAP limitation. |

`AapClient` currently: writes `HANDSHAKE`, both `NOTIFICATION_ENABLE` frames, `INIT_EXT`, `PRIVATE_KEY_REQUEST` immediately after `connect()`, then blocks in `input.read()` with no read timeout and treats each read as exactly one frame.

---

## 5. CAPod's implementation — differences worth auditing

`.toolchain/capod` is the reference. Key files:

- `app/src/main/java/eu/darken/capod/common/bluetooth/l2cap/L2capSocketFactory.kt`
- `.../common/bluetooth/l2cap/HiddenApiBypass.kt` (LSPosed `AndroidHiddenApiBypass` technique, `setHiddenApiExemptions("Landroid/bluetooth/")`)
- `.../pods/core/apple/aap/engine/AapConnection.kt`
- `.../pods/core/apple/aap/engine/AapSessionEngine.kt`
- `.../pods/core/apple/aap/protocol/AapFramer.kt`, `AapPacket.kt`, `DefaultAapDeviceProfile.kt`
- `.../monitor/core/aap/AapAutoConnect.kt`
- `.../monitor/core/ble/BlePodMonitor.kt`, `.../protocol/ProximityPairing.kt`

Concrete divergences to investigate, ranked:

1. **Socket creation route.** CAPod tries `BluetoothSocketSettings` (API 37+; likely unavailable on Android 16) and then the hidden `createInsecureL2capSocket` **with a hidden-API exemption installed first**. PodPal v2.1 removed the exemption and tries the *public* `createInsecureL2capChannel` first, which CAPod never uses. PodPal therefore may be holding a different kind of channel than CAPod does — possibly one the pods refuse after the greeting. Test CAPod's exact route (exemption + hidden factory) as its own build, and log which route actually wins.
2. **Hidden-API denial looks like absence.** `NoSuchMethodException` for a hidden method is also what ART throws when hidden-API enforcement blocks it. v2.0's error may have been policy, not a missing method. Verify with `javap` against `android-35/android.jar` (PodPal already did: `createInsecureL2capChannel(int)` and `createL2capChannel(int)` are public; hidden ones are not in the SDK stub at all).
3. **Read framing.** PodPal assumes one L2CAP SEQPACKET read == one AAP frame. CAPod buffers with `AapFramer` because a read can split or coalesce frames. A framing bug would look like "connected, no battery".
4. **What makes a session READY.** CAPod's `AapSessionEngine` moves HANDSHAKING → READY on the first subsequent Message packet (see its comments around lines 127–210), with a 10 s handshake watchdog that tears the socket down. PodPal keys off the `0x0001` connect response and has no watchdog beyond the read itself.
5. **Connect timeout.** CAPod uses 5 s connect / 10 s handshake. PodPal has 5 s connect and an unbounded read; a half-open channel could sit forever and never retry.
6. **Retry cadence.** CAPod's `RETRY_DELAYS = 3s, 3s, 3s, 5s, 5s, 10s, 10s`, and `AapAutoConnect` combines profile events reactively instead of polling. PodPal polls every 2 s and reconnects every 5 s.
7. **One session only.** CAPod documents that the pods accept exactly one AAP session and that sending command `0x0001` mid-session makes the device close the stream. Confirm PodPal never sends `0x0001` after the handshake (it should not).

Also confirm against CAPod: whether it requires *authentication/encryption* on the L2CAP socket, and whether it starts AAP only after the device shows up in the HEADSET profile's `connectedDevices` (it does — same gate PodPal v2.2 added).

---

## 6. What the app reports today (use this before writing code)

Open PodPal; the diagnostics card refreshes every second and shows:

- `AirPods link:` — `connected to this phone`, `paired but not connected to this phone`, or `no paired AirPods`. This tells you which of the two worlds the pods are in.
- `Direct connection:` — the `AapClient` status, e.g. `AAP: connecting to AirPods…`, `AAP: insecure L2CAP channel open, handshaking…`, `AAP: handshake accepted, waiting for battery`, `AAP: session closed by the AirPods`, `AAP: session closed (read failed…)`, `AAP: pods paired but not connected — asked Android to connect them`.
- `Configurations tried:` — per-variant packets / proximity / decoded counts.
- Counters: total, Apple, per-type histogram, last Apple hex, last proximity hex, last reject reason.

**First action: install the current build (v2.2), open the card, and capture all of that text together with `adb logcat -s PodPalAap PodPalLink PodScanner` while the pods are (a) in the case, (b) out of the case with the lid open next to the phone, (c) actively playing audio from the phone.** Those three states should produce different lines; if they do not, the link-state gate is wrong.

`adb shell dumpsys bluetooth_manager | grep -iE "airpods|00:8A:76|StateMachine|Connected"` tells you what Samsung's stack thinks the connection state is.

---

## 7. Hypotheses, in the order you should test them

1. **The pods are simply not connected to the phone during the test.** Nothing can work in that state on either path. Prove the state with `linkStatus` + `dumpsys`. If connected and still `07 0F` only, continue.
2. **The public `createInsecureL2capChannel` channel is not equivalent to CAPod's hidden insecure socket on this ROM.** Port CAPod's `L2capSocketFactory` + `HiddenApiBypass` exactly (including `setHiddenApiExemptions("Landroid/bluetooth/")`) and make that the first route.
3. **The pods close AAP because PodPal's channel is opened with authentication/encryption requirements on, or without the security the pods expect.** Enumerate all four combinations (secure/insecure × hidden/public) as separate, logged attempts, and record which survives the greeting.
4. **Framing / read-loop bug** — buffer with an `AapFramer`-equivalent and log every raw frame in hex for the first 10 s.
5. **The status frame requires a BLE connection, not just a classic one.** CAPod may, on some devices, hold an LE connection to the pods (its `BlePodMonitor` and its AAP manager are separate, but check `dumpsys bluetooth_manager` for `GATT`/LE links to the pods and whether CAPod's presence changes the advertisement content). A/B test: with CAPod installed and running, have PodPal scan passively. If the status frame appears only while CAPod runs, capture what CAPod does to cause it (LE scan with a specific window/interval, LE create-bond, `createBond` on the LE transport).
6. **Samsung stack limitation on L2CAP CoC to Apple accessories** — there is a known Google issue (`issuetracker 371713238`) about AirPods L2CAP on recent Android. If every route closes at first read while the pods are verifiably connected, document it precisely with the failing status text and stop instead of guessing.

---

## 8. Ground truth you can generate yourself

- BLE: run a scan in PodPal with the diagnostics open and look at `last Apple hex`. Anything starting `07 19 01` contains battery. Anything `07 0F 00` does not, and means the pods are not in the "connected / status" state.
- AAP: the first packet from the pods after the handshake should be `01 00 04 00 00 00 01 00 03 00 …` (connect response, packet type `0x0001`), followed by type `0x0004` battery messages. Log every frame as hex; that log is the deliverable that proves whether the socket died before or after the pods answered.
- Known-good reference frames captured from this exact pair:
  - Status: `07 19 01 0E 20 25 AA 93 31 …` (27 bytes)
  - Pairing: `07 0F 00 0E 20 00 8A 76 15 4E 22 15 E4 E4 4B 39 00` (17 bytes)

---

## 9. Scope and constraints

- **Do not redesign the app.** Do not touch the widget, popup, Find My, theming, or settings UI. Fix detection; keep everything else compiling.
- Keep the app dependency-free where possible; no new libraries unless strictly required for the fix.
- No root, no paid services, no Apple account, no Apple device.
- No user-facing paywalls: everything works for free.
- Work only inside `C:/Users/dhruv/Desktop/Airpods`. Do not clone or modify anything outside it except installing APKs on the phone.
- Persist a short findings section at the end of `docs/airpods-protocol.md` for each experiment (build number → what was tried → what the phone said).
- Bump `versionCode`/`versionName` for every APK you hand over, and tell the user the exact version to install.

## 10. Definition of done

1. With the AirPods connected to the phone, PodPal's diagnostics show a decoded `07 19 01` frame **or** an AAP session that stays up and reports `L x% / R y% / case z%`.
2. The values match what the phone's own Bluetooth settings / CAPod report (within one 10 % BLE step, or exactly if via AAP).
3. Removing a pod from an ear flips the ear state within a few seconds, and the existing auto-pause logic fires.
4. With the app closed (service only), the status notification shows real percentages.
5. A written verdict in `docs/airpods-protocol.md`: which path works, which socket factory/filter won, and — if something still cannot work — the exact evidence that it is a platform limit.

If you get AAP working but not BLE, that is a success: AAP gives 1 % battery and ear detection and is enough for every feature.

## 11. First reply you should give the user

Before changing code, restate in three lines: the current `linkStatus`, the current `AAP:` line, and which hypothesis you are testing first. Then capture logs and go.
