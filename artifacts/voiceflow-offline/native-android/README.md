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
- Bundled multilingual `whisper-tiny.tflite` model plus `filters_vocab_multilingual.bin`

## Build

Open `native-android` as a standalone Android Studio project. The multilingual model assets are already under `app/src/main/assets/`. The app does not request `android.permission.INTERNET`.

The model assets come from the MIT-licensed `vilassn/whisper_android` project:

- `whisper-tiny.tflite` — 41,484,624 bytes, SHA-256 `e5e346039a093d650a5f273871c3253c3b8ed11cd87b6047730949efcd47e47b`
- `filters_vocab_multilingual.bin` — 572,421 bytes, SHA-256 `27320aaa83a8ebc630f4c96670cd819d4bcacb66b66d2b9417bbfb95d79a9fcd`

The bundled license is at `app/src/main/assets/WHISPER_ANDROID_LICENSE.txt`.

The fallback recognizer uses `EXTRA_PREFER_OFFLINE = true`, which requires an offline language pack on the Android device. If neither the bundled Whisper asset nor an offline device recognizer is available, VoiceFlow reports the error instead of inventing transcript text.