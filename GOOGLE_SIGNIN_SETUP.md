# Turning on "Continue with Google"

The code is written and builds. It does nothing until a Google Cloud project exists, because
every Android app that signs in with Google needs its own OAuth client, and nobody can create
one on your behalf. These are the exact steps.

Until this is done the app behaves correctly rather than breaking: `GoogleAccounts.isConfigured()`
is false when the build has no client id, so the button is not offered at all, and email and
password sign-in works exactly as before.

## 1. Make the project

1. Go to <https://console.cloud.google.com/> and sign in.
2. Project picker at the top → **New project** → name it `Physio Saathi` → **Create**.

## 2. Fill in the consent screen

1. **APIs & Services → OAuth consent screen**.
2. User type **External** → **Create**.
3. App name `Physio Saathi`, your email for both support and developer contact → **Save and continue**.
4. Scopes: nothing to add, the sign-in only asks for the email and name. **Save and continue**.
5. Test users: add every Google account you will sign in with while testing, including
   `kmansimrat16@gmail.com`. Until the app is published, only accounts on this list can sign in.

## 3. Create the two clients

You need **both**. The Android one authorises the app; the Web one is the audience the id token
is signed for, and it is the value that goes in the build.

**APIs & Services → Credentials → Create credentials → OAuth client ID.**

**a. Android**

- Application type: **Android**
- Name: `Physio Saathi debug`
- Package name: `com.physiosaathi`
- SHA-1: `09:CC:98:48:8A:E2:27:CE:42:E8:1D:F0:CC:A1:F2:B5:FE:27:2B:E5`

That fingerprint is this machine's Android debug key, which is what `assembleDebug` signs with.
A release build is signed with a different key, so when there is a release keystore it needs a
second Android client with that key's SHA-1. There is no release keystore yet; it is on
`RELEASE_CHECKLIST.md`.

**b. Web application**

- Application type: **Web application**
- Name: `Physio Saathi server`
- No redirect URIs needed.
- Copy the client id it gives you. It ends in `.apps.googleusercontent.com`.

## 4. Put the Web client id into the build

Add one line to `local.properties` in the project root (that file is not in git, which is why
the id is read from it rather than hard-coded):

```
googleWebClientId=123456789012-abcdefghijklmnop.apps.googleusercontent.com
```

Then rebuild. `app/build.gradle.kts` reads it into `BuildConfig.GOOGLE_WEB_CLIENT_ID`; an absent
or empty value simply hides the button.

## 5. Give the server the same id

The server verifies the token's signature **and** that it was issued for this project. It reads
the id from the environment:

```
GOOGLE_CLIENT_ID=123456789012-abcdefghijklmnop.apps.googleusercontent.com
```

Set it wherever the server runs. Without it `/v1/signin/google` returns 503 and refuses every
request, deliberately: accepting a token without checking who it was issued for would accept
tokens minted for somebody else's app.

`google-auth` is already in `server/requirements.txt`, so `pip install -r requirements.txt`
is all that is needed there.

## What happens then

- The button appears on the sign-in screen when the build has an id **and** the phone has
  Google Play services. Phones without Play services never see it, and keep email and password.
- Choosing an account creates or opens the local account row with `googleSubject` set. Such an
  account has no password and no security question, so changing a password and recovering by
  security answer are refused for it: there is nothing to change or recover, and Google is the
  way back in.
- Nothing about the Google account is sent anywhere except the id token to this app's own
  server, which checks it and stores the email and the subject id. That happens only when the
  patient presses a backup, restore or delete button, never at sign-in.

## Backing up with a Google account

Settings → Backup works for a Google account without a password: each button opens the Google
sheet, and the id token from it is sent to `/v1/signin/google` (see `server/API_CONTRACT.md`).
On a new phone, the "I already have an account" page offers **Restore with Google**, which needs
only the server address.

All of it needs steps 3 to 5 above, **in both places, with the same Web client id**:

| Missing | What the patient sees |
|---|---|
| `googleWebClientId` in `local.properties` | No Google buttons at all, on sign-in, backup or restore |
| `GOOGLE_CLIENT_ID` on the server | "This backup server is not set up for Google sign-in yet." |
| The Google account not on the consent screen's test users (before publishing) | The Google sheet fails: "Google sign-in did not work." |
| An Android client for the key the APK is signed with | The same sheet failure. A release build needs its own SHA-1. |

None of this can be checked without a real client id, so it has not been tried end to end yet:
the code is covered by unit tests against a fake server and a fake Google sheet only. Worth one
run on a phone once the ids are in: back up with a Google account, then restore it on a second
phone (or after clearing data) with **Restore with Google**.

**When the server already has a password account under the same email**, it answers 409, and the
app asks the patient to type that account's password (joining the two and keeping its backup) or
to start fresh (deleting it, after a confirmation). This is the case for somebody who backed up
with a password before switching the phone's account to Google.
