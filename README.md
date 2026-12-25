# Royal YT Music

Royal YT Music is a native Android media streaming, offline vault, and creator studio application built with Kotlin, Jetpack Compose, Material 3, Media3 ExoPlayer, Room, DataStore, and Firebase.

## Core Features

- **Guest MP3 / MP4 Playback & Streaming:** Browse, search, listen to MP3 audio, and watch MP4 video streams immediately without a forced login wall.
- **Background Audio, Mini-Player & Picture-in-Picture:** Foreground media playback service with lock-screen/notification controls, floating edge-docking mini-player, and Android 8+ Picture-in-Picture support.
- **Shorts & Creator Studio:** Dedicated Shorts feed and upload/post studio (`+`) supporting Videos, Shorts, Photo Posts, and Polls.
- **Optional Google Sign-In & Biometric Security:** Gated Email Selector -> Confirm Login flow powered by Android Credential Manager and Firebase Auth, with optional Biometric / device PIN lock and owner-only Firestore user profiles.
- **Offline Multi-Folder Vault:** Room-backed offline downloads, custom folders, watch later, likes, equalizer presets, and JSON backup export/restore.
- **Screen Capture Protection (`FLAG_SECURE`):** App-wide window capture blocking against screenshots, screen recording, live screen sharing, Recents previews, and external assistant content capture.

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose, Material Design 3
- **Media & Web:** AndroidX Media3 ExoPlayer, `MediaSessionService`, Android WebView
- **Persistence:** Room Database, Jetpack DataStore Preferences
- **Backend & Security:** Firebase Authentication, Cloud Firestore (`firestore.rules`), Android BiometricPrompt, Credential Manager

## Project Structure

- `app/src/main/java/com/royalyt/music/MainActivity.kt` — Activity entry point, `FLAG_SECURE`, PiP, and deep-link handling
- `app/src/main/java/com/royalyt/music/service/` — Background audio playback service, WebView extractor, and network monitor
- `app/src/main/java/com/royalyt/music/data/` — Room entities/DAOs, DataStore preferences, and media repository
- `app/src/main/java/com/royalyt/music/auth/` — Credential Manager Google Sign-In, Biometric helper, and Firestore profile repository
- `app/src/main/java/com/royalyt/music/ui/` — Compose screens including Home, Shorts, Create Studio, Settings, and Player
- `firestore.rules` — Owner-only zero-trust Cloud Firestore security rules

## Build & Configuration

1. Copy `.env.example` to `.env` if configuring optional keys (do **not** commit `.env` or signing keystores).
2. Configure `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` via environment variables for release builds.
3. Build the debug APK using Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
