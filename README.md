# Cassini

Riley's Android app for his local assistant: chat, tasks, make, schedule and
voice, in Kotlin and Jetpack Compose. It runs on sample data until it connects
to the Cassini hub on the NixOS desktop.

## Builds and releases

- Every push builds the app on GitHub, unsigned, and runs the unit tests.
- When main carries a version (`versionName` in `app/build.gradle.kts`) that
  has no release yet, that build is also signed on the desktop with Cassini's
  key and published as GitHub Release `v<version>`. Bumping the version is
  what makes a release; nobody pushes tags by hand. The key is kept encrypted
  in Nix-forge and never leaves the desktop; the runner that signs is set up
  in Nix-forge too.
- Every release is signed with the same key, so each one installs as an update
  over the last, and the hub's passkey check accepts it.

## Backend

The code for the desktop side (the hub, the message router and the voice) is
in [`backend/`](backend/README.md). The desktop still runs Nix-forge's own
older copy of it; switching Nix-forge to this repo is the next backend step.

## Docs

The plan, design notes and research are in [`docs/`](docs/README.md).
Coding agents start at [`QWEN.md`](QWEN.md) and
[`docs/build-plan/`](docs/build-plan/README.md).

## Building by hand

```
gradle testDebugUnitTest assembleDebug
```

needs JDK 21, Gradle 9.9.2 and the Android SDK. The on-device UI tests run with
`gradle connectedDebugAndroidTest` on a phone or emulator.
