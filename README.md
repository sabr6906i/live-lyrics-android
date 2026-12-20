# Live Lyrics Android

Floating, click-through live lyrics overlay for Android (`minSdk 29` / Android 10+).

## Features
- **Click-through overlay (`TYPE_APPLICATION_OVERLAY`):** Floats over Spotify, YouTube, Reels, or any app without blocking touches.
- **MediaSession detection:** Reads the active track and exact playback position via `NotificationListenerService`.
- **4s internal audio capture + Gemini 2.5 Flash (`AudioCaptureDetector.kt`):** Captures 4s of internal playback audio via `AudioPlaybackCaptureConfiguration` for songs not exposed via MediaSession.
- **Instant Romanization (`Romanizer.kt`):** Uses Android's built-in `android.icu.text.Transliterator` (`Any-Latin; Latin-ASCII`) to convert Hindi/Punjabi/CJK/Arabic scripts into English letters.
- **Focus Fade & Uniform Scroll modes** + `-0.5s` / `+0.5s` offset controls.

## Build
Open `/home/sarbjeet_v1/.gemini/antigravity/scratch/live-lyrics-android` in **Android Studio** (or build with Gradle + Android SDK installed):
```bash
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```
