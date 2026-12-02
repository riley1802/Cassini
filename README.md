# Cassini

Riley's Android app for his local assistant: chat, tasks, make, schedule and
voice, in Kotlin and Jetpack Compose. It runs on sample data until it connects
to the Cassini hub on the NixOS desktop.

## Builds and releases

- Every push builds the app on GitHub, unsigned, and runs the unit tests.
- A tag such as `v0.3.0` (it must match `versionName` in `app/build.gradle.kts`)
  also signs that build on the desktop with Cassini's key and publishes it as a
  GitHub Release. The key is kept encrypted in Nix-forge and never leaves the
  desktop; the runner that signs is set up in Nix-forge too.
- Every release is signed with the same key, so each one installs as an update
  over the last, and the hub's passkey check accepts it.

## Docs

The plan, design notes and research are in [`docs/`](docs/README.md).

## Building by hand

```
gradle testDebugUnitTest assembleDebug
```

needs JDK 21, Gradle 9.9.2 and the Android SDK. The on-device UI tests run with
`gradle connectedDebugAndroidTest` on a phone or emulator.
