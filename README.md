# TaskBrief AI

Android APK that turns rough text, voice notes, and photos into a structured brief, developer task, user stories, acceptance criteria, or consultation.

## Current Stage

Initial Android project scaffold:

- Kotlin
- Jetpack Compose
- Room-ready dependency setup
- CameraX-ready dependency setup
- ML Kit OCR-ready dependency setup
- Android SpeechRecognizer permission setup
- Cloudflare Worker proxy scaffold for OpenAI API

## Requirements

- Android Studio
- JDK bundled with Android Studio
- Android SDK
- Android phone or emulator
- OpenAI API key
- Cloudflare account for the Worker proxy

## Run Locally

1. Open this folder in Android Studio.
2. Let Gradle sync dependencies.
3. Set `TASKBRIEF_API_BASE_URL` in `app/build.gradle.kts` if needed.
4. Run the `app` configuration on a phone or emulator.

## Build APK

Use Android Studio:

`Build > Build Bundle(s) / APK(s) > Build APK(s)`

## Worker

The Worker proxy is in `worker/openai-proxy.js`.

Set secret:

```bash
wrangler secret put OPENAI_API_KEY
```

Deploy:

```bash
wrangler deploy
```
