<div align="center">

# PodPal

### Your AirPods. Reimagined for Android.

Great hardware shouldn't be limited by the phone you own.

Meet PodPal — a free, native Android companion that brings intelligent battery insights, effortless listening controls and a beautifully considered AirPods experience together.

[Download](https://github.com/juug24btech22417-del/PodPal/releases) · [Explore features](#designed-around-you) · [Installation](#installation) · [Report an issue](https://github.com/juug24btech22417-del/PodPal/issues)

![Android](https://img.shields.io/badge/Android-10%2B-171717?style=flat-square&logo=android) ![Kotlin](https://img.shields.io/badge/Built_with-Kotlin-171717?style=flat-square&logo=kotlin) ![Free](https://img.shields.io/badge/Free-No_subscription-171717?style=flat-square)

<br>

<img src="docs/screenshots/dashboard.jpeg" width="31%" alt="PodPal dashboard with individual battery indicators" />
<img src="docs/screenshots/battery-insights.jpeg" width="31%" alt="Listening insights and battery history" />
<img src="docs/screenshots/quick-controls.jpeg" width="31%" alt="Quick access to AirPods controls" />

<sub>One experience. Everything within reach.</sub>

</div>

---

## Designed around you

AirPods are remarkable. But on Android, much of their intelligence can feel out of reach. PodPal brings supported capabilities together in one thoughtfully designed experience — without requiring an iPhone or a subscription.

### Know more. Charge smarter.

See individual battery levels for each earbud and the charging case, with charging status and estimated listening time. When direct accessory communication is available, battery readings can reach 1% granularity.

Go beyond percentages with listening history, charging graphs, a 10-day care score, estimated drain rates, left-versus-right battery comparisons and connection history. These insights help you understand your listening habits rather than simply react to a low-battery warning.

<div align="center">
<img src="docs/screenshots/battery-insights.jpeg" width="36%" alt="Ten-day care score and charging graph" />
<img src="docs/screenshots/battery-health.jpeg" width="36%" alt="Battery drain comparison and connection history" />

<sub>Battery intelligence, made personal.</sub>
</div>

Battery care scores and runtime estimates are software-derived indicators, not direct measurements of battery chemistry or remaining physical lifespan.

### The right sound. At the right moment.

Switch between Noise Cancellation, Transparency and Off on compatible AirPods. Smart Auto-ANC settings let you configure mode changes when an earbud is removed, during calls or when battery power runs low. Automatic ear detection can pause playback when you remove an earbud and resume when appropriate.

### Make it yours.

Choose light, dark or system appearance. Select minimal, smooth or cinematic animations. Customize battery alerts, spoken announcements and listening behavior. Access your Android voice assistant through supported earbud gestures.

<div align="center">
<img src="docs/screenshots/smart-settings.jpeg" width="36%" alt="Appearance and Smart Auto-ANC settings" />
<img src="docs/screenshots/notifications.jpeg" width="36%" alt="Battery alerts and voice notification settings" />

<sub>Thoughtful defaults. Personal control.</sub>
</div>

### Always within reach.

- **Connection popup:** an AirPods-inspired battery overview when case opening is detected.
- **Home-screen widgets:** small, medium and large battery dashboards.
- **Quick Settings:** supported noise controls without opening PodPal.
- **Find your AirPods:** play a locating sound or view the last recorded location.
- **Background monitoring:** battery updates, connection management and configurable alerts.
- **Quick actions:** device selection, sound tester, ear detection and assistant shortcuts.

Remove earbuds before playing a locating sound. PodPal does not use Apple's Find My network; last-seen location is recorded by the phone, not live earbud GPS.

---

## Built to feel native. Engineered to go further.

PodPal combines Bluetooth Low Energy discovery with direct Apple Accessory Protocol (AAP) communication over Bluetooth Classic L2CAP. This hybrid approach enables richer device information and supported hardware controls where the Android Bluetooth stack permits them.

```mermaid
flowchart TD
    A[AirPods] --> B[BLE discovery]
    A <-->|AAP / L2CAP| C[Direct communication]
    B --> D[Pod Monitor Service]
    C <--> D
    D --> E[Dashboard and controls]
    D --> F[Battery insights and history]
    D --> G[Widgets and notifications]
    D --> H[Automatic media controls]
```

| Technology | Purpose |
| --- | --- |
| Kotlin & Android SDK | Native Android experience |
| BLE & Bluetooth Classic | Discovery and communication |
| AAP / L2CAP | Advanced accessory communication |
| HiddenApiBypass | Bluetooth socket compatibility |
| Android Canvas & RemoteViews | Charts and widgets |
| SharedPreferences | Local preferences |
| Foreground services & TTS | Monitoring and spoken alerts |
| Gradle | Build system |

## Compatibility

Requires Android 10 or later, Bluetooth LE, applicable runtime permissions and a compatible Bluetooth stack for advanced features.

| AirPods model | Status |
| --- | --- |
| AirPods Pro (1st generation) | Tested |
| AirPods Pro (2nd generation) | Further testing required |
| AirPods (2nd / 3rd generation) | Further testing required |
| AirPods Max | Further testing required |
| Newer AirPods generations | Not verified |
| Selected Beats devices | Experimental / partial |

Feature availability varies with hardware, firmware, Android version and manufacturer Bluetooth restrictions. Screenshots show the app's interface, not universal compatibility guarantees.

## Installation

### Download the app

Visit [GitHub Releases](https://github.com/juug24btech22417-del/PodPal/releases) and download an APK if available. Install it, pair your AirPods through Android Bluetooth settings and grant the permissions required for the features you want to use.

### Build from source

Requires Git, Android SDK and a compatible JDK.

```bash
git clone https://github.com/juug24btech22417-del/PodPal.git
cd PodPal
```

Windows:

```powershell
.\gradlew.bat assembleDebug
```

Linux / macOS:

```bash
./gradlew assembleDebug
```

Install the generated APK using ADB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Alternatively, open the project in Android Studio, sync Gradle and run it on a physical Android device.

## Privacy and permissions

Core Bluetooth monitoring is designed to run on your device. Preferences, battery history and last-seen information are maintained locally. Bluetooth, notifications, location, overlay and background-service permissions support the corresponding features. External maps and assistant applications may have their own privacy policies.

## Known limitations

Advanced communication is dependent on device compatibility. Closed or disconnected cases may report stale battery information. Android battery restrictions may interrupt background monitoring. Apple Find My network access and firmware updates are not supported.

## What's next

PodPal continues to evolve. Potential directions include expanded hardware compatibility, intelligent audio profiles, proximity radar, custom automations, advanced connection diagnostics and experimental spatial audio processing. These are exploration areas, not promises of availability.

## Contributing

Compatibility reports, bug fixes, Bluetooth research and design improvements are welcome. When reporting an issue, include your Android version, phone model, AirPods generation, reproduction steps and sanitized logs or screenshots.

[Open an issue](https://github.com/juug24btech22417-del/PodPal/issues) · [View commit history](https://github.com/juug24btech22417-del/PodPal/commits/main/)

## Credits

- [CAPod](https://github.com/d4rken-org/capod) — AirPods communication research and inspiration.
- [HiddenApiBypass](https://github.com/LSPosed/HiddenApiBypass) — Android hidden API compatibility techniques.
- Android and Kotlin developer communities.

PodPal is an independent application and is not affiliated with, endorsed by or sponsored by Apple Inc. Apple, AirPods, AirPods Pro and AirPods Max are trademarks of Apple Inc.

---

<div align="center">

### Great hardware deserves great software.

**PodPal. Made for the way you listen.**

If PodPal improves your experience, consider giving the project a star.

</div>
