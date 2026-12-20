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

## Making Android Studio use the same key (optional)

A phone that has the CI build will refuse a build from Android Studio, and the other way round, because
each is signed with a different debug key. To swap between them without uninstalling, copy this file
over your own debug key (back yours up first):

- Windows: `copy .github\ci\debug.keystore %USERPROFILE%\.android\debug.keystore`
- macOS / Linux: `cp .github/ci/debug.keystore ~/.android/debug.keystore`

Uninstalling the app deletes its data on the phone, so back up first (Settings → Back up) if it matters.
