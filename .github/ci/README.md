# CI debug key

`debug.keystore` is a throwaway **debug** key. CI copies it to `~/.android/debug.keystore` before
building, so every debug APK it publishes (the `latest-debug` release) is signed with the same key and
installs over the one before it on a phone. Without it, each CI runner would make a new random debug
key and Android would refuse every update ("App not installed").

It is the standard Android debug setup, so its passwords are the usual ones:

| | |
|---|---|
| Store password | `android` |
| Key alias | `androiddebugkey` |
| Key password | `android` |

**This key is public.** Never use it for a release or for Play: anybody can sign an APK with it. The
real release key is set up separately (see `RELEASE_CHECKLIST.md`) and is never committed.

## Builds from a PC use it too

`app/build.gradle.kts` signs every debug build with this file, so builds from Android Studio, a PC and
CI install over each other. It is also the key Firebase has a Google sign-in client for.

A phone holding a debug build signed with a PC's own key (made before 2026-12-22) refuses these builds
until that one is uninstalled.

Uninstalling the app deletes its data on the phone, so back up first (Settings → Back up) if it matters.
