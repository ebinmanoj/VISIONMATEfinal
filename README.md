# VisionMate

> **An AI-powered navigation and awareness assistant for the visually impaired**

[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Language-Kotlin-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-29%20(Android%2010)-blue)](https://developer.android.com)
[![License](https://img.shields.io/badge/License-Academic-orange)](#license)

---

VisionMate is a native Android application built to serve as a comprehensive accessibility companion for visually impaired users. It integrates real-time obstacle detection, OCR text reading, GPS turn-by-turn navigation, and ESP32 hardware camera support into a single, voice-and-gesture-first interface — designed so that no visual interaction with the screen is ever required.

The app runs a persistent background engine (foreground service) that keeps ML inference, text-to-speech, and emergency SOS detection alive even when the screen is off. Users interact through voice commands, tap gestures, and hardware buttons (volume keys, wired earphones) — making it usable without looking at the device.

---

## Table of Contents

- [Why VisionMate](#why-visionmate)
- [Features](#features)
- [Architecture Overview](#architecture-overview)
- [Tech Stack](#tech-stack)
- [Project Structure](#project-structure)
- [Getting Started](#getting-started)
- [ESP32-CAM Setup](#esp32-cam-setup-optional)
- [How to Use](#how-to-use)
- [Voice Commands](#voice-commands)
- [Permissions](#permissions)
- [Building a Release APK](#building-a-release-apk)
- [Known Limitations](#known-limitations)
- [Team](#team)
- [License](#license)

---

## Why VisionMate

Visually impaired users face compounding challenges in everyday navigation:

- **Obstacle avoidance** — Detecting poles, vehicles, stairs, and people in real time without sight
- **Text comprehension** — Reading signs, labels, menus, and documents without assistance
- **Navigation** — Getting turn-by-turn walking directions without relying on a sighted guide
- **Device interaction** — Standard touch UIs require visual feedback that isn't available

Existing solutions typically address only one of these problems. VisionMate addresses all four through a unified, voice-first interface, and adds a hardware SOS trigger to handle emergencies — something no general-purpose navigation app offers.

---

## Features

### Obstacle Detection

- Streams camera frames through **ML Kit Image Labeling** (400+ object categories)
- Detects objects with confidence scoring and announces them via text-to-speech
- Includes a directional heuristic: *"Car on your left"*, *"Person directly ahead"*
- **Alert Throttle Manager** suppresses repeated announcements per label using a configurable cooldown window:
  - **Minimal** — 12 s cooldown; only new objects or objects that moved closer
  - **Normal** — 8 s cooldown; re-announces on distance or direction change (default)
  - **Verbose** — 4 s cooldown; most frequent announcements
- Safety override: *"very near"* and *"very close"* objects always bypass the cooldown

### OCR Text Recognition

- Streams camera frames through **ML Kit Text Recognition**
- Reads detected text aloud immediately via TTS
- Draws green bounding boxes around detected text regions on screen
- 3-second deduplication cooldown prevents re-reading the same text repeatedly

### GPS Navigation

- Displays a **Google Maps** view with real-time location tracking
- Voice command: *"I need to go to [location]"* → calculates a walking route
- **Primary API:** Google Directions API; **Fallback:** Mapbox Directions API
- Turn-by-turn voice guidance with proximity warnings at 100 m and 30 m
- Route deviation detection (>100 m off route) triggers automatic recalculation
- Background obstacle detection runs simultaneously during navigation
- Background OCR available as a toggle (mutually exclusive with obstacle detection — enabling OCR pauses obstacle alerts)
- Pre-seeded Kerala landmark database; expandable via *Add Location*

### Voice Control

- Single-tap activates `SpeechRecognizer` from anywhere on the Home screen
- Parses natural-language commands into navigation intents
- Works in foreground via Android's standard speech recognition
- Works in background via `VoiceInputActivity` — a transparent trampoline window that starts `SpeechRecognizer`, fires the result to `VisionEngineService`, and self-terminates in under 1 second

### Tap Gestures

- All gestures are detected on the Home screen via a `Modifier.pointerInput` overlay
- **Single tap** → Obstacle Detection
- **Double tap** → GPS Navigation
- **Triple tap** → OCR Text Reader
- 300 ms classification window; each gesture individually toggleable in Settings

### SOS Emergency Alert

- **Foreground:** Volume-up long-press (≥ 800 ms) from any screen
- **Background / screen-off:** Volume-up long-press via `VisionMateAccessibilityService` (intercepts raw `KeyEvent` objects globally, even when the device is locked)
- **Earphone:** Triple-tap the earphone button
- **Media key:** `KEYCODE_MEDIA_PREVIOUS` maps directly to SOS
- On trigger: sends an SMS to the configured emergency contact with the user's **name**, **GPS coordinates** (Google Maps URL), and **medical conditions**
- A full-screen SOS overlay appears showing contact details and SMS status
- 10-second cooldown prevents accidental double-triggers

### Camera Systems

- **ESP32-CAM (primary):** MJPEG stream over HTTP; auto-tries multiple fallback endpoints; connection diagnostics screen
- **Phone camera (fallback):** CameraX `ImageAnalysis` use-case; switchable in Settings with no app restart required
- Background camera capture: `ServiceCameraCapture` binds a CameraX use-case with a synthetic `RESUMED` lifecycle so `VisionEngineService` can capture frames without a visible Activity

### Background Engine

- `VisionEngineService` runs as an Android **foreground service** with a persistent notification
- Survives the Activity being swiped away
- Owns the ESP32 stream, ML Kit pipelines, TTS engine, wake lock, and WiFi lock
- Exposes an `EngineState` `StateFlow` that the UI observes for real-time status

### User Profile & Onboarding

- Editable profile: home address, emergency contact (name, phone, address), medical conditions
- First-time flow: new users complete profile setup → permission onboarding → Home
- Profile data feeds directly into SOS SMS content

### Saved Locations

- CRUD operations for custom named locations with GPS coordinates
- SQLite-backed; searchable by voice command query

---

## Architecture Overview

```
┌──────────────────────────────────────────────────────────┐
│                        UI Layer                          │
│   Jetpack Compose Screens (11 total)                     │
│   Login · Register · Onboarding · Home                   │
│   CameraStream · ObstacleDetection · OCRTextRecognition  │
│   GPSNavigation · AddLocation · Profile · SOS (overlay)  │
├──────────────────────────────────────────────────────────┤
│                     Service Layer                        │
│   VisionEngineService (foreground service)               │
│   VisionMateAccessibilityService                         │
│   EspStreamManager · OcrProcessor                        │
│   VoiceCommandParser · VoiceInputActivity                │
│   ServiceCameraCapture                                   │
├──────────────────────────────────────────────────────────┤
│                   Navigation Layer                       │
│   Manual back-stack — mutableStateListOf<Screen>         │
│   Screen enum (11 routes) in NavigationController.kt     │
├──────────────────────────────────────────────────────────┤
│                  Business Logic Layer                    │
│   AuthRepository · UserRepository · ValidationUtils      │
│   GlobalSettingsState · AlertThrottleManager             │
│   VoiceCommandParser · PerformanceTracker                │
├──────────────────────────────────────────────────────────┤
│                     Data Layer                           │
│   Room DB v3 — UserDao · AppDatabase · User              │
│   LocationDatabaseHelper (SQLite) · SavedLocation        │
├──────────────────────────────────────────────────────────┤
│                   ML / AI Services                       │
│   ML Kit Image Labeling · ML Kit Object Detection        │
│   ML Kit Text Recognition                               │
├──────────────────────────────────────────────────────────┤
│               Hardware / External APIs                   │
│   ESP32-CAM (MJPEG) · CameraX · Google Maps SDK          │
│   Google / Mapbox Directions API · GPS / FusedLocation   │
│   Android TTS · SpeechRecognizer · SmsManager            │
│   AccessibilityService · Volume keys / earphone buttons  │
└──────────────────────────────────────────────────────────┘
```

**Pattern:** Single-Activity, Compose-driven UI with a hand-rolled navigation back-stack (no Jetpack Navigation Component), Repository pattern for data access, and a persistent foreground service for background ML / SOS.

---

## Tech Stack

| Layer | Technology | Version |
|---|---|---|
| Language | Kotlin | 2.0.21 |
| UI Framework | Jetpack Compose (Material 3) | BOM 2024.09.00 |
| Build System | Gradle (Kotlin DSL) | AGP 8.12.3 |
| ML — Object Detection | ML Kit Image Labeling | 17.0.8 |
| ML — Obstacle Detection | ML Kit Object Detection | 17.0.1 |
| ML — OCR | ML Kit Text Recognition | 16.0.0 |
| Camera (External) | ESP32-CAM via MJPEG stream | — |
| Camera (Phone) | CameraX | 1.3.1 |
| Maps | Google Maps SDK | 18.2.0 |
| Navigation API | Google Directions + Mapbox Directions | — |
| Location | Google Play Services (Fused) | 21.0.1 |
| Database (Users) | Room | 2.6.1 |
| Database (Locations) | SQLiteOpenHelper | Android SDK |
| Permissions | Accompanist Permissions | 0.32.0 |
| Serialization | Kotlinx Serialization | 1.6.0 |
| TTS | Android TextToSpeech | SDK built-in |
| Speech Input | Android SpeechRecognizer | SDK built-in |
| Secrets Management | Secrets Gradle Plugin | 2.0.1 |
| Min SDK | Android 10 (API 29) | — |
| Target SDK | Android 16 (API 36) | — |

---

## Project Structure

```
VisionMate-final/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   └── java/com/example/visionmate/
│   │       ├── MainActivity.kt                 # App entry point; navigation host; SOS
│   │       ├── data/
│   │       │   ├── AppDatabase.kt              # Room database (v3)
│   │       │   ├── AuthRepository.kt           # Session state (StateFlow<User?>)
│   │       │   ├── UserRepository.kt
│   │       │   ├── User.kt                     # Room entity
│   │       │   ├── UserDao.kt
│   │       │   ├── ValidationUtils.kt
│   │       │   ├── LocationDatabaseHelper.kt   # SQLite saved-locations DB
│   │       │   ├── SavedLocation.kt
│   │       │   ├── AlertThrottleManager.kt     # Per-label TTS cooldown gate
│   │       │   ├── CustomObjectDetectorHelper.kt
│   │       │   ├── Esp32Config.kt              # ESP32 URL configuration singleton
│   │       │   └── PerformanceTracker.kt       # Frame-rate & latency profiler
│   │       ├── navigation/
│   │       │   └── NavigationController.kt     # Screen enum (11 routes)
│   │       ├── screens/
│   │       │   ├── LoginScreen.kt
│   │       │   ├── RegisterScreen.kt
│   │       │   ├── OnboardingScreen.kt         # Permission setup wizard
│   │       │   ├── HomeScreen.kt               # Dashboard + settings + gestures
│   │       │   ├── ProfileScreen.kt
│   │       │   ├── CameraStreamScreen.kt
│   │       │   ├── ObstacleDetectionScreen.kt
│   │       │   ├── OCRTextRecognitionScreen.kt
│   │       │   ├── GPSNavigationScreen.kt      # ~1,677 lines; full nav engine
│   │       │   ├── AddLocationScreen.kt
│   │       │   └── SosScreen.kt                # Emergency overlay
│   │       ├── service/
│   │       │   ├── VisionEngineService.kt      # Foreground service — core engine
│   │       │   ├── VisionMateAccessibilityService.kt
│   │       │   ├── EspStreamManager.kt
│   │       │   ├── OcrProcessor.kt
│   │       │   ├── VoiceCommandParser.kt
│   │       │   ├── VoiceInputActivity.kt       # Transparent SpeechRecognizer proxy
│   │       │   └── ServiceCameraCapture.kt     # Background CameraX capture
│   │       ├── components/
│   │       │   ├── MjpegStreamViewer.kt        # ESP32 stream renderer
│   │       │   ├── MobileCameraViewer.kt       # CameraX phone camera
│   │       │   ├── TitleBar.kt
│   │       │   ├── CenteredTitleBar.kt
│   │       │   └── HomeTitleBar.kt
│   │       └── ui/theme/
│   │           ├── Color.kt
│   │           ├── Theme.kt
│   │           └── Type.kt
│   └── build.gradle.kts
├── gradle/
│   └── libs.versions.toml                      # Centralised dependency versions
├── testcase/                                   # Manual test cases & results
├── .env.example                                # Template for local.properties
├── secrets.defaults.properties                 # CI placeholder values
├── local.properties                            # ⚠ gitignored — your real API keys
├── build.gradle.kts
└── settings.gradle.kts
```

---

## Getting Started

### Prerequisites

- **Android Studio** Ladybug (2024.x) or newer
- **JDK 11+**
- **Android SDK** API 29+ installed (set up through Android Studio)
- A **Google Maps API key** — enable *Maps SDK for Android* and *Directions API* in [Google Cloud Console](https://console.cloud.google.com/apis/credentials)
- A **Mapbox Access Token** — free tier is sufficient; get one at [account.mapbox.com](https://account.mapbox.com/access-tokens/)
- A **physical Android device** running Android 10 (API 29) or newer — camera, GPS, and microphone features do not work reliably on emulators

### 1. Clone the repository

```bash
git clone https://github.com/ansonjaison/VisionMate-final.git
cd VisionMate-final
```

### 2. Configure API keys

The project uses the [Android Secrets Gradle Plugin](https://github.com/google/secrets-gradle-plugin) to keep API keys out of source code. Keys live in `local.properties` — a file that is **gitignored and never committed**.

```bash
# Copy the example template (Linux / macOS)
cp .env.example local.properties

# Windows (PowerShell)
Copy-Item .env.example local.properties
```

Open `local.properties` and fill in your values:

```properties
# Path to your Android SDK installation
sdk.dir=/path/to/your/Android/Sdk

# Google Maps + Directions API key
GOOGLE_MAPS_API_KEY=your_google_maps_api_key_here

# Mapbox Directions API access token
MAPBOX_ACCESS_TOKEN=your_mapbox_access_token_here
```

At build time, the Secrets plugin injects these as `BuildConfig` fields. The `AndroidManifest.xml` maps key uses `${GOOGLE_MAPS_API_KEY}` — the plugin handles the substitution automatically.

> ⚠ **Never commit `local.properties`.** It is already excluded in `.gitignore`.

### 3. Open in Android Studio

Go to **File → Open** and select the project root folder. Android Studio will sync Gradle automatically — wait for all dependencies to download before proceeding.

### 4. Run on a physical device

Connect your Android device via USB with **USB debugging** enabled, then either:

```bash
./gradlew installDebug
```

or press **Run ▶** in Android Studio.

> The first launch will ask for Camera, Location, Microphone, and SMS permissions. Grant all of them for full functionality. The **Onboarding** screen (shown on first login) guides you through enabling the Accessibility Service and disabling battery optimisation for the app.

---

## ESP32-CAM Setup (Optional)

VisionMate works with your phone's rear camera out of the box — no extra hardware needed. If you want to use a wearable external camera (e.g., mounted on glasses or a chest harness):

1. **Flash the firmware** — Use Arduino IDE with the ESP32 board package. Open `File → Examples → ESP32 → Camera → CameraWebServer` and flash it to your ESP32-CAM module.
2. **Connect to Wi-Fi** — Edit the SSID and password in the sketch before flashing, or use the serial console to configure it after.
3. **Find the IP address** — Open the serial monitor at 115200 baud; the ESP32 prints its IP on boot (e.g., `192.168.1.105`).
4. **Update the app config** — Open `app/src/main/java/com/example/visionmate/data/Esp32Config.kt` and set `BASE_URL` to your ESP32's IP:
   ```kotlin
   const val BASE_URL = "http://192.168.1.105"
   ```
5. **Select the camera source** — In the app, open the Settings drawer and switch **Camera Source** to *ESP32 Camera*. Both camera sources can be toggled at runtime without restarting the app.

---

## How to Use

### First Launch

1. Register an account (stored locally — no internet required)
2. Complete the **Profile Setup**: enter your home address, emergency contact name and phone number, and any medical conditions (used in the SOS message)
3. Complete the **Onboarding** wizard: grant notification, camera, location, microphone, and SMS permissions; disable battery optimisation for VisionMate; enable the Accessibility Service in Android Settings

### Home Screen Controls

| Action | Tap Control Mode | Voice Control Mode |
|---|---|---|
| Single tap | Opens Obstacle Detection | Activates speech recognizer |
| Double tap | Opens GPS Navigation | Activates speech recognizer |
| Triple tap | Opens OCR Text Reader | Activates speech recognizer |
| Volume-down long-press | Switches to Voice Control | Switches to Tap Control |

### Hardware Controls (work from any screen, including screen-off)

| Input | Action |
|---|---|
| Volume-up long-press (≥ 800 ms) | Trigger SOS emergency alert |
| Volume-up short-press | Raise media volume |
| Volume-down short-press | Lower media volume |
| Earphone single tap | Activate voice command |
| Earphone double tap | Cycle between modes (Idle → Obstacle → OCR → GPS) |
| Earphone triple tap | Trigger SOS |
| `KEYCODE_MEDIA_PREVIOUS` | Trigger SOS |
| `KEYCODE_MEDIA_NEXT` | Cycle modes |

---

## Voice Commands

Speak these commands after activating voice input (single tap in voice mode, or earphone tap):

| Command | Action |
|---|---|
| `"I need to go to [place]"` | Start GPS navigation to a named location |
| `"activate OCR"` / `"start OCR"` / `"read text"` | Enable OCR during GPS navigation |
| `"disable OCR"` / `"stop OCR"` | Disable OCR during GPS navigation |
| `"enable obstacle"` / `"object detection"` | Navigate to Obstacle Detection screen |
| `"enable GPS"` / `"navigation"` | Navigate to GPS Navigation screen |
| `"enable camera"` / `"start camera"` | Navigate to Camera Stream screen |

**Built-in destinations (Kerala, India):**
`kaloor`, `vytila`, `mg road`, `ernakulam south`, `ernakulam north`, `kochi`, `fort kochi`, `maradu`, `tripunithura`, `kalamassery`

Add your own destinations via the **Add Location** screen — they become available immediately as voice command targets.

---

## Permissions

VisionMate requests the following permissions. All are required for full functionality:

| Permission | Reason |
|---|---|
| `CAMERA` | Live camera feed for obstacle detection and OCR |
| `ACCESS_FINE_LOCATION` | High-accuracy GPS for navigation and SOS location |
| `RECORD_AUDIO` | Voice command input |
| `SEND_SMS` | SOS emergency SMS |
| `INTERNET` | Google Maps tiles, Directions API, Mapbox API, ESP32 stream |
| `FOREGROUND_SERVICE` | Persistent background engine |
| `FOREGROUND_SERVICE_CAMERA` | Background camera capture via `ServiceCameraCapture` |
| `FOREGROUND_SERVICE_MICROPHONE` | Background voice recognition |
| `FOREGROUND_SERVICE_LOCATION` | Background GPS for SOS |
| `POST_NOTIFICATIONS` | Foreground service notification (required on Android 13+) |
| `WAKE_LOCK` | Keep CPU active when screen is off for SOS detection |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Prevent Android from killing the foreground service |
| `USE_FULL_SCREEN_INTENT` | Show SOS overlay above the lock screen |
| `MODIFY_AUDIO_SETTINGS` | Adjust media volume on short-press volume keys |

The `AccessibilityService` (`VisionMateAccessibilityService`) must be enabled manually in **Android Settings → Accessibility**. The Onboarding screen guides you through this step.

---

## Building a Release APK

```bash
./gradlew assembleRelease
# Output: app/build/outputs/apk/release/
```

Before distributing publicly, review these steps:

- [ ] **ProGuard / R8** — Set `isMinifyEnabled = true` in `app/build.gradle.kts`
- [ ] **Signing** — Configure a keystore in `app/build.gradle.kts` under `signingConfigs`
- [ ] **API key restrictions** — In Google Cloud Console, restrict your Maps key to your app's package name and SHA-1 fingerprint
- [ ] **Password hashing** — Currently stored as plaintext; implement bcrypt before any public release
- [ ] **Network security config** — Restrict `usesCleartextTraffic` to the ESP32 IP only

---

## Known Limitations

| Limitation | Details |
|---|---|
| Android 10+ only | Minimum API 29; covers ~85% of active Android devices |
| ESP32 IP is static | Requires manual update in `Esp32Config.kt`; no auto-discovery |
| SOS SMS unconfirmed | No delivery receipt; silent failure without cellular coverage |
| Plaintext passwords | Local Room DB stores passwords without hashing (local-only data) |
| Kerala-centric presets | Built-in landmark list is specific to Kerala, India |
| No offline maps | Map tiles and route calculation require internet |
| No unit tests | Only scaffold test files exist; zero coverage |
| ProGuard disabled | Release builds are not minified or obfuscated |

---

## Team

VisionMate was built as a final-year B.Tech project (Computer Science & Engineering, APJ Abdul Kalam Technological University) by a team of four:

| Name | GitHub | Contribution |
|---|---|---|
| Anson Mathew Jaison | [@ansonjaison](https://github.com/ansonjaison) | App architecture · `MainActivity` · `VisionEngineService` · `VisionMateAccessibilityService` · Home dashboard · Settings system · Onboarding flow · Build configuration |
| Arjun Gireesh | [@arjun-gireesh](https://github.com/arjun-gireesh) | User authentication (Room DB) · `AuthRepository` · `ProfileScreen` · `SosScreen` UI · ESP32 stream manager · `EspStreamManager` |
| Ebin Manoj | [@ebinmanoj](https://github.com/ebinmanoj) | `GPSNavigationScreen` · Directions API integration (Google + Mapbox) · `AddLocationScreen` · `LocationDatabaseHelper` · `VoiceCommandParser` |
| Elwin Vincent | [@elwin-vincent](https://github.com/elwin-vincent) | ML Kit obstacle detection · OCR pipeline · `ObstacleDetectionScreen` · `OCRTextRecognitionScreen` · `MjpegStreamViewer` · `MobileCameraViewer` · `ServiceCameraCapture` · UI design system |

---

## License

This project is an academic prototype submitted in partial fulfillment of the requirements for the award of the Degree of Bachelor of Technology in Computer Science and Engineering from APJ Abdul Kalam Technological University.

It is made available publicly for reference and learning purposes. No formal open-source license is attached. If you reuse any part of this project, a credit to the team would be appreciated.
