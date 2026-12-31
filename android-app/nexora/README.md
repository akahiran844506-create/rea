# NEXORA AI Android app

This is a separate Android application module (`:nexora`) alongside the existing
REA/StreamTube `:app`. It uses a distinct application ID (`com.nexora.ai`) and
does not replace or share that app's launcher activity.

The current first increment is an offline Compose chat shell. Its “help” and
“privacy” responses are deterministic demo behavior; other messages are echoed
only to demonstrate the conversation UI. Messages remain in screen memory,
there is no network permission or provider call, and no chat history is saved.
This is not an AI model integration.

Build and test from `android-app/`:

```sh
./gradlew :nexora:testDebugUnitTest :nexora:assembleDebug
```

The next integration should add provider configuration and a domain conversation
interface without changing the existing `:app` package or REA agent sources.
