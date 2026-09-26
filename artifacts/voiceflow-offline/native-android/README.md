# VoiceFlow Offline — native Android source

This folder is the native Android implementation path for the VoiceFlow product. It is intentionally kept beside the Expo preview so the preview remains available while Android-only capabilities are built.

## Native capabilities included

- Kotlin Android app with min SDK 24 and target SDK 34
- Room-backed local session history
- Offline-preferred Android speech recognizer with automatic restart after short pauses
- Foreground microphone service
- Draggable edge-docking floating microphone overlay
- AccessibilityService text insertion with clipboard fallback
- Runtime guidance for microphone, overlay, and accessibility access
- TensorFlow Lite dependencies and an explicit `assets/whisper.tflite` integration point

## Build

Open `native-android` as a standalone Android Studio project. Add the quantized multilingual `whisper.tflite` file to `app/src/main/assets/` before producing a release APK. The app does not request `android.permission.INTERNET`.

The fallback recognizer uses `EXTRA_PREFER_OFFLINE = true`, which requires an offline language pack on the Android device. If neither the bundled Whisper asset nor an offline device recognizer is available, VoiceFlow reports the error instead of inventing transcript text.