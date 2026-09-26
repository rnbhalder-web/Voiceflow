---
name: VoiceFlow platform boundary
description: Native Android capabilities for VoiceFlow must remain offline and isolated from the Expo preview layer.
---

The Expo preview can demonstrate the complete workspace and use browser SpeechRecognition where supported, but Android SYSTEM_ALERT_WINDOW, AccessibilityService text insertion, and embedded Whisper inference require a native Android build layer. The native source can live beside the preview, but a real quantized model asset and Android build toolchain are still required for an installable APK. Keep those native bridges explicit; never replace them with a cloud transcription fallback.

**Why:** The product's core promise is zero network traffic and system-wide typing, while Expo Go cannot expose those Android services directly.

**How to apply:** When extending VoiceFlow, add native modules or a custom Android build for the bridge, and keep AsyncStorage/local-only behavior as the preview fallback.