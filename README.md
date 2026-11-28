# PodPal

A free, open-source Android app that gives you full AirPods control on any Android device — battery levels, ear detection, Active Noise Cancellation switching, and more. No Apple hardware required.

Built as a fully-featured alternative to CAPod's premium tier, PodPal reads Apple's AAP protocol over a direct Bluetooth L2CAP connection so you get 1% granularity battery readings, real-time placement detection, and ANC control — all for free.

---

## Features

- **Live battery** — left bud, right bud, and case at 1% granularity (not the coarse 10% from BLE advertisements)
- **Circular battery rings** — glanceable charge level around each bud icon, case with a horizontal bar
- **Placement detection** — In Ear / In Case / Out of Case for each bud, updated in real time
- **Case state** — lid open or closed, charging indicator with bolt icon
- **Noise Control** — switch between Noise Cancellation, Off, and Transparency Mode directly from the app
- **In-Ear Detection** — auto-pause media when a bud is removed
- **Find My AirPods** — ring both buds at full volume and view last-seen location on a map
- **Case-open popup** — a system overlay card when you open the lid, even with the app closed
- **Background service** — foreground service keeps everything running when the app is swiped away
- **Voice assistant shortcut** — one-tap Gemini / Google Assistant launch
- **Low battery alerts** — notifications and optional spoken warnings at 20% and 10%

---

## Compatibility

| AirPods model | Status |
|---|---|
| AirPods Pro (1st gen) | Tested and verified |
| AirPods Pro (2nd gen) | Should work |
| AirPods (2nd / 3rd gen) | Should work |
| AirPods Max | Should work |
| Beats (selected models) | Partial |

Requires Android 10 (API 29) or later. Tested on Samsung Galaxy S24 Ultra running Android 16 / One UI 8.

---

## How it works

AirPods continuously broadcast a BLE advertisement containing a compact proximity-pairing payload (Apple company ID `0x004C`, message type `0x07`). PodPal decodes this to get a quick status snapshot.

For precise battery readings and ANC control, PodPal opens a Classic BR/EDR L2CAP socket to PSM `0x1001` on the paired AirPods and speaks Apple's AAP protocol — the same channel CAPod uses. This gives 1% battery granularity, real placement events, and bidirectional ANC commands.

On Android 16 / Samsung One UI 8, the public `createInsecureL2capChannel` API raises `IllegalArgumentException: invalid socketType - 3` for BR/EDR sockets. PodPal works around this using `HiddenApiBypass` to call the internal `createInsecureL2capSocket` factory, which succeeds on all tested devices.

---

## Building

```bash
# Clone
git clone https://github.com/<your-username>/PodPal.git
cd PodPal

# Build debug APK
./gradlew assembleDebug

# Install
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The project bundles JDK 21 and Android SDK in `.toolchain/` so no extra setup is needed on a clean machine.

---

## Permissions

| Permission | Reason |
|---|---|
| `BLUETOOTH_SCAN` | Discover nearby AirPods |
| `BLUETOOTH_CONNECT` | Open the AAP L2CAP socket |
| `ACCESS_FINE_LOCATION` | Required by Android for BLE scanning |
| `POST_NOTIFICATIONS` | Battery alerts and persistent service notification |
| `SYSTEM_ALERT_WINDOW` | Case-open overlay popup |
| `FOREGROUND_SERVICE` | Background scanning while app is closed |

---

## Architecture

```
app/
├── core/
│   ├── AapClient.kt          L2CAP AAP connection + battery / ear / ANC parsing
│   ├── PodScanner.kt         BLE advertisement scanner and decoder
│   ├── PodState.kt           Data model: Battery, Placement, AncMode
│   └── l2cap/                HiddenApiBypass + socket factory for Android 16
├── service/
│   ├── PodMonitorService.kt  Foreground service orchestrating scanner + AAP
│   ├── Notifier.kt           Battery and case-open notifications
│   ├── Speaker.kt            Text-to-speech battery readout
│   └── LoudSound.kt          Find-my ring tone player
├── ui/
│   ├── MainActivity.kt       Dashboard: circular rings, ANC toggle, animations
│   ├── SettingsActivity.kt   App preferences
│   ├── FindActivity.kt       Ring buds + last-seen map
│   └── PopupActivity.kt      Case-open overlay card
└── data/
    └── Prefs.kt              SharedPreferences wrapper
```

---

## Credits

Protocol research and inspiration from [CAPod](https://github.com/d4rken-org/capod) by d4rken. HiddenApiBypass technique from [LSPosed/HiddenApiBypass](https://github.com/LSPosed/HiddenApiBypass).

---

## License

MIT
