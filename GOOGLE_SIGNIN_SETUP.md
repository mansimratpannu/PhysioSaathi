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
  server, which checks it and stores the email and the subject id.
