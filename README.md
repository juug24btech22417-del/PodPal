<div align="center">

# PodPal

### Your AirPods. Your Android. No compromises.

A free, native Android companion for Apple AirPods — bringing intelligent battery monitoring, noise controls, automatic ear detection and a beautifully crafted listening experience to Android.

[Download](https://github.com/juug24btech22417-del/PodPal/releases) · [Features](#features) · [Installation](#installation) · [Report a Bug](https://github.com/juug24btech22417-del/PodPal/issues)

</div>

---

## Overview

AirPods are an exceptional piece of hardware, but using them outside Apple's ecosystem means losing access to many of their smart features.

**PodPal is built to bridge that gap.**

By combining Bluetooth Low Energy with direct communication through Apple's proprietary accessory protocol, PodPal brings advanced AirPods management to Android without requiring an iPhone or a paid subscription.

Built with Kotlin and designed around simplicity, PodPal combines powerful Bluetooth engineering with a polished, Apple-inspired interface.

## Why PodPal?

- Premium, minimalist user experience.
- Precise battery information through direct Bluetooth communication.
- Native Android application.
- Intelligent background monitoring.
- Customizable appearance and home-screen widgets.
- Free access to implemented features.
- No iPhone required.

---

## Features

### Intelligent Battery Monitoring

- Individual left, right and charging case battery levels.
- Precise 1% battery granularity when the AAP connection is available.
- Elegant circular battery indicators.
- Real-time charging status.
- Smart remaining battery runtime estimates.
- Low-battery notifications.
- Optional spoken battery warnings.
- Charging case completion alerts.

### Battery Insights

Understand how your AirPods consume power over time.

- Historical battery measurements.
- Dedicated battery timeline visualization.
- Left and right earbud battery comparison.
- Charging case battery history.
- Intelligent runtime estimation.
- Locally stored battery history.

Battery runtime predictions are estimates and may vary depending on listening conditions, hardware age and available measurements.

### Advanced Noise Control

Control supported listening modes directly from Android.

| Mode | Description |
| --- | --- |
| Noise Cancellation | Reduce unwanted environmental noise |
| Transparency | Hear your surroundings |
| Off | Disable active noise control |

Noise-control availability depends on the connected AirPods model and Bluetooth protocol compatibility.

### Automatic Ear Detection

Let your AirPods respond naturally to your listening habits.

- Detect individual earbud placement.
- Identify in-ear and in-case states.
- Automatically pause playback when an earbud is removed.
- Resume playback when appropriate.
- Optional spoken battery announcements upon insertion.

### Find Your AirPods

Locate misplaced AirPods using available Bluetooth and location information.

- Play a locating sound through connected earbuds.
- View the last recorded location.
- Check the last-seen timestamp.
- Open the recorded location in a maps application.

**Safety:** Remove your earbuds before activating the locating sound.

PodPal does not connect to Apple's Find My network. Location information represents the phone's recorded location associated with the last detection, not live GPS tracking of the earbuds.

### Smart Connection Popup

An Apple-inspired popup experience when the charging case is detected as opening.

- Individual earbud battery information.
- Charging case percentage.
- Hardware illustrations.
- Charging status.
- Overlay support when the application is not open.

### Home-Screen Widgets

Access essential AirPods information without opening the application.

PodPal includes three widget sizes:

| Widget | Experience |
| --- | --- |
| Small | Compact battery overview |
| Medium | Convenient battery and device information |
| Large | Expanded AirPods dashboard |

Widgets feature redesigned layouts and theme-aware styling.

### Quick Settings Integration

Control compatible AirPods directly from the Android Quick Settings panel.

- Convenient noise-mode switching.
- Device and mode status.
- Quick access without opening the main dashboard.

### Premium Appearance

A carefully crafted interface inspired by modern Apple design principles.

- AMOLED-friendly dark mode.
- Light mode.
- System appearance support.
- Minimalist hardware illustrations.
- Elegant battery visualization.
- Smooth interface transitions.
- Redesigned cards and controls.
- Consistent widget styling.
- Clean, intuitive navigation.

### Intelligent Background Monitoring

A dedicated Android foreground service manages Bluetooth communication and device updates.

- Background battery monitoring.
- Connection management.
- Bluetooth scanning.
- Charging detection.
- Battery alerts.
- Widget synchronization.
- Automatic media controls.

Background availability may depend on Android permissions and manufacturer-specific battery restrictions.

### Voice Assistant Integration

Quickly access your available Android voice assistant through a dedicated shortcut.

---

## What's New

The latest redesign introduces:

- A refreshed premium interface.
- Improved light and dark themes.
- Redesigned home-screen widgets.
- Battery history tracking.
- Battery timeline visualization.
- Updated settings and appearance management.
- Refined dashboard layouts.
- Improved visual consistency across screens.

[View commit history](https://github.com/juug24btech22417-del/PodPal/commits/main/)

---

## Compatibility

### Android Requirements

- Android 10 or later.
- Bluetooth Low Energy support.
- Compatible Bluetooth Classic implementation for advanced features.
- Necessary runtime permissions.

### AirPods Compatibility

| Device | Status |
| --- | --- |
| AirPods Pro (1st generation) | Tested |
| AirPods Pro (2nd generation) | Compatibility testing required |
| AirPods (2nd generation) | Compatibility testing required |
| AirPods (3rd generation) | Compatibility testing required |
| AirPods Max | Compatibility testing required |
| Newer AirPods generations | Not verified |
| Selected Beats devices | Experimental / partial |

PodPal is designed for broad Android compatibility, but advanced features may vary depending on the phone's Bluetooth stack, Android version, firmware and connected AirPods model.

---

## Installation

### Option 1 — Install APK

1. Visit the [GitHub Releases](https://github.com/juug24btech22417-del/PodPal/releases) page.
2. Download an APK if one is available.
3. Allow installation from the selected source when prompted.
4. Install and open PodPal.
5. Pair your AirPods through Android Bluetooth settings.
6. Grant the permissions needed for your desired features.

If no APK is available, build the application from source.

### Option 2 — Build from Source

Requirements:

- Git
- Android SDK
- Compatible JDK
- Android Studio or Gradle Wrapper
- ADB for optional device installation

Clone the repository:

```bash
git clone https://github.com/juug24btech22417-del/PodPal.git
cd PodPal
```

Build on Windows:

```powershell
.\gradlew.bat assembleDebug
```

Build on Linux or macOS:

```bash
./gradlew assembleDebug
```

The generated APK will be located at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install using ADB:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Alternatively, open the project in Android Studio, configure the Android SDK, synchronize Gradle and run the application on a physical Android device.

---

## How It Works

PodPal uses a hybrid Bluetooth communication architecture to combine passive device discovery with advanced direct hardware communication.

### Bluetooth Low Energy

AirPods broadcast proximity advertisements containing encoded device information.

PodPal scans and decodes relevant Apple manufacturer data using:

- Apple Company Identifier: `0x004C`
- Proximity message type: `0x07`

BLE provides device discovery and available battery and placement information.

### Apple Accessory Protocol

PodPal establishes a direct Bluetooth Classic L2CAP connection to compatible paired AirPods.

```text
Protocol: AAP
Transport: Bluetooth Classic BR/EDR
L2CAP PSM: 0x1001
```

This communication channel enables more precise battery readings, placement information and supported noise-control commands.

### Android Compatibility Layer

Some Android Bluetooth implementations restrict access to the socket APIs required for direct communication.

PodPal incorporates a socket compatibility layer and HiddenApiBypass techniques to access the required L2CAP communication channel where possible.

These techniques may behave differently across Android versions and manufacturers.

---

## System Architecture

```mermaid
flowchart TD
    A[AirPods] --> B[BLE Advertisements]
    A <-->|AAP / L2CAP| C[AAP Client]

    B --> D[BLE Scanner]
    D --> E[Pod Monitor Service]
    C <--> E

    E --> F[Device State]
    E --> G[Battery History]
    E --> H[Smart Battery Estimator]

    F --> I[Main Dashboard]
    F --> J[Home Screen Widgets]
    F --> K[Quick Settings]
    E --> L[Notifications and TTS]
    E --> M[Media Controls]

    G --> N[Battery Timeline]
    H --> I
```

### Project Structure

```text
PodPal/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/podpal/
│       │   ├── PodPalApp.kt
│       │   ├── core/
│       │   │   ├── AapClient.kt
│       │   │   ├── PodScanner.kt
│       │   │   ├── PodState.kt
│       │   │   ├── PodLink.kt
│       │   │   ├── PodModels.kt
│       │   │   ├── SmartBatteryEstimator.kt
│       │   │   └── l2cap/
│       │   ├── data/
│       │   │   ├── Prefs.kt
│       │   │   └── BatteryHistory.kt
│       │   ├── service/
│       │   │   ├── PodMonitorService.kt
│       │   │   ├── Notifier.kt
│       │   │   ├── MediaKeys.kt
│       │   │   ├── Speaker.kt
│       │   │   ├── LoudSound.kt
│       │   │   ├── LocationSaver.kt
│       │   │   ├── PodTileService.kt
│       │   │   └── BootReceiver.kt
│       │   └── ui/
│       │       ├── MainActivity.kt
│       │       ├── SettingsActivity.kt
│       │       ├── FindActivity.kt
│       │       ├── PopupActivity.kt
│       │       ├── Appearance.kt
│       │       ├── BatteryTimelineView.kt
│       │       └── widget/
│       └── res/
├── gradle/
└── README.md
```

## Technology Stack

| Technology | Purpose |
| --- | --- |
| Kotlin | Application development |
| Android SDK | Native Android functionality |
| XML Layouts | User interface |
| Bluetooth LE | Discovery and passive monitoring |
| Bluetooth Classic | Direct device communication |
| AAP | Advanced AirPods communication |
| L2CAP | Bluetooth protocol transport |
| HiddenApiBypass | Socket compatibility |
| SharedPreferences | Application preferences |
| Android Canvas | Battery timeline rendering |
| RemoteViews | Home-screen widgets |
| Text-to-Speech | Spoken battery announcements |
| Foreground Services | Background monitoring |
| Gradle | Build management |

---

## Permissions

PodPal uses Android permissions to enable its hardware-management features.

| Permission | Purpose |
| --- | --- |
| Bluetooth Scan | Discover nearby AirPods |
| Bluetooth Connect | Communicate with paired devices |
| Location | Location-based finding and applicable Bluetooth scanning requirements |
| Notifications | Battery alerts and monitoring notifications |
| Display Over Other Apps | Case-opening popup |
| Foreground Service | Background device monitoring |
| Receive Boot Completed | Restore monitoring after restart |
| Modify Audio Settings | Audio-related functionality |

Permission requirements vary across Android versions.

---

## Privacy

PodPal's core Bluetooth monitoring is designed to operate directly on your Android device.

Battery history, application preferences and recorded last-seen information are maintained locally by the application.

Location access is used for device-finding functionality and applicable Android Bluetooth requirements.

External applications, such as maps and voice assistants, may apply their own privacy policies.

---

## Development Roadmap

PodPal is an actively evolving project with the goal of delivering a more intelligent AirPods experience on Android.

### Available Features

- [x] Bluetooth LE monitoring
- [x] Direct AAP communication
- [x] Individual battery information
- [x] Charging detection
- [x] Noise-control switching
- [x] Automatic ear detection
- [x] Automatic playback control
- [x] Smart battery estimation
- [x] Battery history and timeline
- [x] Case-opening popup
- [x] Last-seen location
- [x] Locating sound
- [x] Spoken battery alerts
- [x] Home-screen widgets
- [x] Quick Settings integration
- [x] Redesigned appearance

### Potential Future Features

- [ ] Dynamic hardware-driven AirPods animations
- [ ] Intelligent audio profiles
- [ ] Custom IF–THEN automations
- [ ] Anti-loss notifications
- [ ] Bluetooth proximity radar
- [ ] Advanced battery analytics
- [ ] Conversation Assist
- [ ] Sleep timer
- [ ] Listening insights
- [ ] Advanced connection diagnostics
- [ ] Experimental spatial audio processing
- [ ] Expanded AirPods model compatibility
- [ ] Broader Android manufacturer testing

Future features are subject to hardware support, Android restrictions and technical feasibility.

---

## Known Limitations

- Proprietary Bluetooth communication may not work on every Android device.
- Some AirPods models have not been physically tested.
- Battery information may become unavailable or stale when the case is closed or disconnected.
- Runtime predictions are estimates.
- Background monitoring may be interrupted by manufacturer-specific battery management.
- Apple Find My network integration is unavailable.
- Apple firmware updates are not supported.
- Advanced features depend on the connected hardware and available protocol access.

---

## Contributing

Contributions, suggestions and compatibility reports are welcome.

You can help by:

- Reporting reproducible bugs.
- Testing different AirPods generations.
- Testing different Android devices.
- Improving Bluetooth compatibility.
- Optimizing performance.
- Improving accessibility and interface design.
- Contributing documentation.

### Contribution Workflow

Fork the repository and clone your fork.

```bash
git checkout -b feature/your-feature
git add .
git commit -m "Add your feature"
git push origin feature/your-feature
```

Open a pull request from your fork describing the changes and relevant testing.

### Reporting Issues

When reporting a problem, include:

- Android version.
- Phone model.
- AirPods model and generation.
- Steps to reproduce.
- Expected behavior.
- Actual behavior.
- Relevant screenshots or sanitized logs.

[Report an issue](https://github.com/juug24btech22417-del/PodPal/issues)

---

## Credits

PodPal acknowledges the projects that inspired and supported its development.

- [CAPod](https://github.com/d4rken-org/capod) — AirPods communication research and inspiration.
- [LSPosed HiddenApiBypass](https://github.com/LSPosed/HiddenApiBypass) — Android hidden API compatibility techniques.
- Android and Kotlin developer communities.

---

## Disclaimer

PodPal is an independent application and is not affiliated with, endorsed by or sponsored by Apple Inc.

Apple, AirPods, AirPods Pro and AirPods Max are trademarks of Apple Inc.

---

<div align="center">

### Built for people who don't want their ecosystem to define their experience.

**Great hardware deserves great software.**

If PodPal makes your AirPods experience better, consider giving the repository a star.

</div>
