# VoiceFlow Offline

VoiceFlow Offline is a privacy-first mobile dictation workspace for Bengali, Hindi, and English voice notes.

## Run & Operate

- `pnpm --filter @workspace/api-server run dev` — run the API server (port 5000)
- `pnpm run typecheck` — full typecheck across all packages
- `pnpm run build` — typecheck + build all packages
- `pnpm --filter @workspace/api-spec run codegen` — regenerate API hooks and Zod schemas from the OpenAPI spec
- `pnpm --filter @workspace/db run push` — push DB schema changes (dev only)
- Required env: `DATABASE_URL` — Postgres connection string

## Stack

- pnpm workspaces, Node.js 24, TypeScript 5.9
- API: Express 5
- DB: PostgreSQL + Drizzle ORM
- Validation: Zod (`zod/v4`), `drizzle-zod`
- API codegen: Orval (from OpenAPI spec)
- Build: esbuild (CJS bundle)

## Where things live

- `artifacts/voiceflow-offline/app/index.tsx` — main editor, dictation controls, local history, onboarding, and floating mic interaction.
- `artifacts/voiceflow-offline/constants/colors.ts` — VoiceFlow light/dark semantic color tokens.
- `artifacts/voiceflow-offline/app.json` — mobile identity and Android microphone/overlay permissions.
- `artifacts/voiceflow-offline/assets/images/voiceflow-icon.png` — app icon.
- `artifacts/voiceflow-offline/native-android/` — standalone Kotlin Android source for the installable APK path.

## Architecture decisions

- First build is frontend-only and persists sessions with AsyncStorage; no API, account, database, or internet permission is needed.
- Browser preview uses the platform SpeechRecognition API when available; Android’s offline Whisper and AccessibilityService bridge remain native-build hooks rather than mocked cloud behavior.
- The main screen is intentionally single-surface: editor, language switcher, utilities, continuous mic, and local history all stay within one focused workspace.
- Native Android source is kept beside the Expo preview so Android-only services can be built without making the preview depend on unavailable system APIs.

## Product

- Bengali, Hindi, and English workspace language switching.
- Local editor with copy, share, clear, character count, and privacy status.
- Continuous listening controls, a draggable in-app floating mic, and a platform-aware preview path.
- Local session history with restore behavior.
- First-run privacy and permission guidance.

## User preferences

The product brief prioritizes offline behavior, privacy, and regional-language usability.

## Gotchas

- Expo Go cannot provide Android’s SYSTEM_ALERT_WINDOW or AccessibilityService implementation; those capabilities require the native Android build layer.
- The native Android project bundles the multilingual Whisper tiny model and vocabulary assets; an Android SDK/Gradle build environment is still needed before an installable APK can be produced.
- Keep transcription offline-first; do not add a hosted speech or LLM fallback without explicit product approval.

## Pointers

- See the `pnpm-workspace` skill for workspace structure, TypeScript setup, and package details
