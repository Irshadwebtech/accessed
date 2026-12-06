# LinkAccess — Android-to-Android Remote Support & Screen Sharing

LinkAccess is a secure, owner-approved Android-to-Android remote support application built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Firebase Authentication (Google Sign-In)**, **Cloud Firestore**, **WebRTC (`stream-webrtc-android`)**, **MediaProjection**, and **AccessibilityService**.

## Key Implemented Capabilities

- **Google Sign-In Authentication**: Uses Jetpack `CredentialManager` (`GetSignInWithGoogleOption` & silent `GetGoogleIdOption`) gated before any Firestore listener starts.
- **Persistent Device Identity & Telemetry**: Generates an Android Keystore EC identity keypair and SHA-256 fingerprint (`DeviceIdentityManager`), combined with live battery, Wi-Fi/Cellular network, and Android version telemetry (`DeviceTelemetryHelper`).
- **Expiring Single-Use Pairing Links**: Generates cryptographically random, 15-minute expiring pairing tokens (`https://linkaccess.app/pair?...`) with SHA-256 hash verification, shareable via WhatsApp, SMS, or Android Share Sheet.
- **Live Screen Streaming (WebRTC + MediaProjection)**: Captures display frames via `ScreenCapturerAndroid` inside `ScreenShareForegroundService` (`foregroundServiceType="mediaProjection"`), with `MediaProjection.Callback.onStop()` cleanup, adaptive quality presets (`AUTO`, `HD`, `BALANCED`, `LOW_BANDWIDTH`), pause/resume, zoom, full-screen, and live FPS/latency telemetry.
- **Authorized Remote Control**: `RemoteControlAccessibilityService` executes tap, swipe/scroll, Back/Home/Recents, and text input strictly when an approved session is active, remote control is toggled ON by the device owner, and the device is unlocked.
- **File Transfer**: Uses Android's zero-permission Photo Picker (`PickVisualMedia`) and Storage Access Framework (`OpenDocument`) over a WebRTC `DataChannel` with progress tracking and cancellation.
- **Bilingual UI (English & Urdu) + Adaptive Layout**: Full RTL Urdu and LTR English localization, Light/Dark/System themes, and responsive `NavigationBar` / `NavigationRail`.

## Firebase & Security Configuration

- **Firestore Database ID**: Configured in `app/src/main/res/values/firebase_applet_config.xml` (`R.string.firestore_database_id`).
- **Security Rules**: Enforced in `firestore.rules` with zero-trust per-user ownership (`/users/{userId}/...`), schema validation, `@DocumentId` exclusion, terminal state locking on pairing requests/sessions/file transfers, and immutable `audit_logs`.
- **Local Rules Testing**:
  ```bash
  FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
  ```

## STUN / TURN Configuration

- Default STUN servers: `stun:stun.l.google.com:19302` and `stun:stun1.l.google.com:19302`.
- For restrictive carrier NATs or symmetric firewalls, configure your own TURN server URL, username, and session credential inside **Settings → STUN / TURN Network Relay**.

## Build & Verification

- Build debug APK: `gradle :app:assembleDebug`
- Run unit tests: `gradle :app:testDebugUnitTest`
- Verify Firestore security rules: `FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js`
