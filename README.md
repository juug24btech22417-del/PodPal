<div align="center">

# PodPal

### Your AirPods. Reimagined for Android.

Great hardware shouldn't be limited by the phone you own.

Meet PodPal — a free, native Android companion that brings intelligent battery insights, effortless listening controls and a beautifully considered AirPods experience together.

[![Download for Android](https://img.shields.io/badge/Download_for_Android-APK-171717?style=for-the-badge&logo=android&logoColor=white)](https://github.com/juug24btech22417-del/PodPal/releases/latest/download/PodPal.apk)

[![Latest release](https://img.shields.io/github/v/release/juug24btech22417-del/PodPal?style=flat-square&color=171717)](https://github.com/juug24btech22417-del/PodPal/releases/latest) [![APK downloads](https://img.shields.io/github/downloads/juug24btech22417-del/PodPal/total?style=flat-square&color=171717)](https://github.com/juug24btech22417-del/PodPal/releases) ![v2.54 APK size](https://img.shields.io/badge/v2.54_APK-15.84_MB-171717?style=flat-square)

[Release notes](https://github.com/juug24btech22417-del/PodPal/releases/latest) · [Explore features](#designed-around-you) · [Installation](#installation) · [Report an issue](https://github.com/juug24btech22417-del/PodPal/issues)

![Android](https://img.shields.io/badge/Android-10%2B-171717?style=flat-square&logo=android) ![Kotlin](https://img.shields.io/badge/Built_with-Kotlin-171717?style=flat-square&logo=kotlin) ![Free](https://img.shields.io/badge/Free-No_subscription-171717?style=flat-square) [![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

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

Go beyond percentages with listening history, charging graphs, a 10-day care score, estimated drain rates, estimated remaining case recharges, left-versus-right battery comparisons, playback interruptions and connection history. These insights help you understand your listening habits rather than simply react to a low-battery warning.

<div align="center">
<img src="docs/screenshots/battery-insights.jpeg" width="36%" alt="Ten-day care score and charging graph" />
<img src="docs/screenshots/battery-health.jpeg" width="36%" alt="Battery drain comparison and connection history" />

<sub>Battery intelligence, made personal.</sub>
</div>

Battery care scores and runtime estimates are software-derived indicators, not direct measurements of battery chemistry or remaining physical lifespan.

### The right sound. At the right moment.

Take control of Noise Cancellation, Transparency and Off on compatible hardware. Adaptive mode is available where supported by the device and protocol.

**Smart Auto-ANC** goes further with configurable, situation-aware listening rules:

| Situation | Automatic response |
| --- | --- |
| One earbud removed | Switch to Transparency |
| Active phone call | Switch to Transparency |
| Low battery | Turn ANC off to conserve power |

Automatic ear detection pauses playback when an earbud is removed and resumes when appropriate. Each automation can be configured independently.

### A little more intelligence in every touch.

PodPal uses Android's native haptic feedback to make buttons, switches, sliders and noise controls feel responsive. Subtle ticks, clicks and confirmation vibrations complement the interface's spring animations and cinematic transitions.

### Your devices. One place.

Manage multiple paired Apple audio devices, select the active device profile, personalize device names and use **Switch here** to request a connection to your Android phone. Model-aware artwork and controls adapt to the selected hardware.

### Hear the difference.

The built-in Sound Tester provides stereo channel checks, fit-oriented listening sweeps and a speaker-mesh pulse mode. These are listening utilities, not certified acoustic diagnostics or a guaranteed way to clean hardware.

### Find what matters.

Use Bluetooth signal-strength radar to estimate proximity, play a locating sound on connected earbuds and revisit the phone's last recorded detection location. Radar indicates relative signal strength, not precise distance or direction.

Remove earbuds before activating a locating sound. PodPal does not use Apple's Find My network.

### Make it yours.

Choose light, dark or system appearance. Select minimal, smooth or cinematic animations. Customize battery alerts, spoken announcements and listening behavior. Set low-battery notification thresholds between 10% and 30%, receive charging-completion alerts and hear optional spoken battery levels when inserting earbuds. Launch Gemini or Google Assistant using supported triple-press or long-press stem gestures over AAP. Gesture availability depends on accessory and Android Bluetooth compatibility.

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
- **Device information:** inspect available model, serial, firmware and hardware details.
- **Connection diagnostics:** inspect Bluetooth discovery and connection information to troubleshoot device communication.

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

PodPal is not limited to AirPods Pro. The developer reports testing across the supported AirPods and Beats models listed below; the model registry explicitly recognizes 16 variants.

| Device family | Supported models | Noise cancellation hardware |
| --- | --- | --- |
| AirPods | 1st, 2nd, 3rd and 4th generation (standard) | No |
| AirPods 4 | ANC edition | Yes |
| AirPods Pro | 1st generation, 2nd generation (Lightning and USB-C) | Yes |
| AirPods Max | Lightning and USB-C | Yes |
| Beats earbuds | Powerbeats Pro, Beats Fit Pro, Beats Studio Buds, Beats Studio Buds + | Model-dependent |
| Beats headphones | Beats Studio Pro, Beats Solo Pro | Yes |

Standard AirPods benefit from compatible battery monitoring, device management and listening features without requiring ANC hardware. Over-ear headphones use a single-headset presentation where applicable.

Feature availability varies with hardware, firmware, Android version and manufacturer Bluetooth restrictions. ANC, Transparency, Adaptive mode, case-specific features and earbud gestures require appropriate hardware and protocol support. Other models not listed above are not covered by this explicit compatibility list.

## Installation

### Download the app

[**Download PodPal.apk**](https://github.com/juug24btech22417-del/PodPal/releases/latest/download/PodPal.apk) directly from the latest official GitHub release.

1. Download the signed APK on your Android phone.
2. Open the downloaded file and allow installation from that source if Android requests it. Keep Google Play Protect enabled.
3. Install PodPal and pair your AirPods through Android Bluetooth settings.
4. Open PodPal and grant the permissions required for the features you want to use.

For updates, download the latest APK from the same link and install it over your existing installation. Do not uninstall first if you want to retain local data. If Android blocks installation, report the warning rather than disabling security protections.

[View release notes and previous versions](https://github.com/juug24btech22417-del/PodPal/releases). The v2.54 APK is approximately 15.84 MB.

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

PodPal continues to evolve. Potential directions include expanded hardware compatibility, intelligent audio profiles, enhanced proximity radar, custom automations, advanced connection diagnostics and experimental spatial audio processing. These are exploration areas, not promises of availability.

## Contributing

Compatibility reports, bug fixes, Bluetooth research and design improvements are welcome. When reporting an issue, include your Android version, phone model, AirPods generation, reproduction steps and sanitized logs or screenshots.

[Open an issue](https://github.com/juug24btech22417-del/PodPal/issues) · [View commit history](https://github.com/juug24btech22417-del/PodPal/commits/main/)

## License

Copyright (c) 2026 Dhruv Bijapur (original PodPal contributions).

PodPal is distributed under the GNU General Public License v3.0; see [LICENSE](LICENSE). Third-party components retain their applicable licenses and copyright notices. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). No rights to third-party trademarks or product designs are granted.

## Credits

- [CAPod](https://github.com/d4rken-org/capod) — AirPods communication research and inspiration.
- [HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) — Android hidden API compatibility techniques.
- Android and Kotlin developer communities.

PodPal is an independent application and is not affiliated with, endorsed by or sponsored by Apple Inc. Apple, AirPods, AirPods Pro and AirPods Max are trademarks of Apple Inc.

---

<div align="center">

### Great hardware deserves great software.

**PodPal. Made for the way you listen.**

If PodPal improves your experience, consider giving the project a star.

</div>
