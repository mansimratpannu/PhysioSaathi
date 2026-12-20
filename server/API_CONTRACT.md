# Backup API contract

What the app expects from a backup server. `server/main.py` is one implementation; anything
that satisfies this will do.

All request and response bodies are JSON. The app refuses any address that is not `https://`,
except `localhost`, `127.0.0.1` and `10.0.2.2` for development.

## POST /v1/register

```json
{ "email": "someone@example.com", "password": "..." }
```

→ `200 { "token": "..." }`. Any failure, including an email that already exists, answers
`401`. Deliberately: a distinct "already registered" tells whoever is asking which addresses
have accounts.

## POST /v1/signin

Same body. → `200 { "token": "..." }` or `401`. A wrong password and an unknown account must
be indistinguishable, in the answer and in how long the answer takes.

→ `429` with a `Retry-After` header (seconds) once there have been too many wrong tries. The
reference server allows 10 wrong passwords per email address and 50 per client address in any
15 minutes. While the limit stands, the right password is refused too. The count is kept for
any address that is tried, so an unknown address is stopped exactly like a real one. A right
password clears that address's count.

## POST /v1/signin/google

Signs in with a Google id token, creating the account if there is none.

```
{
  "id_token": "<the JWT from Credential Manager on the phone>",
  "password": "...",            // optional, see below
  "replace_existing": false     // optional, see below
}
```

Returns `{ "token": "..." }`, the same bearer token `/v1/signin` returns. Everything after
this point is identical for a Google account and a password one.

The server verifies the token's signature, issuer and audience against Google's published
keys, and requires `email_verified`. It needs `GOOGLE_CLIENT_ID` in the environment -- the
same "Web application" client id the app is built with -- and returns 503 without it rather
than skipping the audience check.

401 covers a bad or expired token, an unverified email, and an address whose Google subject
does not match the one already stored for it. The phone is not told which.

**When the address already has a password account.** `/v1/register` never proves that the
address belongs to whoever typed it, so a password account under someone's email may be theirs
from before, or may have been set up by somebody else to collect whatever they back up later.
The server never joins the two on its own:

- Without `password` or `replace_existing` → `409 { "detail": "password_account_exists" }`.
  (Here 409 means this, not "backup too new": the phone reads the detail.) Saying so is safe,
  because only the owner of the address can get a verified Google token for it.
- With that account's `password` → the Google account is joined to it, its backup is kept,
  and Google alone signs in from then on. A wrong password is `401` and counts towards the
  same limit as `/v1/signin`, so `429` can come back here too.
- With `"replace_existing": true` → the password account, its backup and all of its tokens are
  deleted and a fresh Google account takes the address. For the person who does not know that
  password. Nothing stored under the old account reaches their phone, and whoever held the old
  password or tokens is shut out.

The phone should ask the patient which one they want; it should never send
`replace_existing` without asking, because it deletes a backup.

**What the app does with it** (`sync/GoogleBackup.kt`). It asks Credential Manager for a fresh id
token each time it has no server token, because id tokens last about an hour. On 409 it keeps that
id token in memory and shows the choice; "join" resends it with `password`, "start fresh" with
`replace_existing: true` after a confirmation. It reads `detail` from the error body to tell this
409 from any other.

## POST /v1/token/refresh

Header `Authorization: Bearer <token>`. Returns `{ "token": "..." }`, a fresh token for
the same account, so automatic daily backup can stay signed in without the app storing
a password. An expired or unknown token gets `401`, like everywhere else.

## GET /v1/backup/meta

`Authorization: Bearer <token>`.

→ `200 { "updatedAt": 1766000000000 }`, or `{ "updatedAt": null }` when the account has no
backup yet. Milliseconds since the epoch.

## POST /v1/backup

`Authorization: Bearer <token>`, body is the snapshot (see below).

→ `200 { "updatedAt": <server time in ms> }`.

**The server stamps `updatedAt` itself and overwrites whatever the app sent.** A phone with a
wrong clock would otherwise claim its backup is the newer one and win every comparison against
a backup that was really made later.

## GET /v1/backup

`Authorization: Bearer <token>`.

→ `200` with the snapshot exactly as stored, or `404` if there is none.

## GET /v1/health

→ `200 { "ok": true }`, no token needed, so a deploy can be checked.
`503` if the server cannot read its database (a missing or broken data disk), so a
container healthcheck catches it.

Every response carries an `X-Request-ID` header, also in the server's log line for that request,
so a failure somebody reports can be found in the log without logging who they are.

## Status codes the app understands

| Code | What the app shows |
|---|---|
| 200–299 | Success |
| 401, 403 | "The server did not accept that email and password" |
| 409 | "That backup was made by a newer version of the app" |
| 429 | "Too many wrong passwords for this email. Wait 15 minutes and try again." |
| anything else | "Something went wrong on the server. Nothing was changed." |

On `/v1/signin/google` some of these mean something else:

| Code | What the app shows |
|---|---|
| 401, 403 | "The backup server did not accept this Google sign-in" -- or, when a `password` was sent, "The server did not accept that email and password" |
| 409 with `detail: password_account_exists` | The join-or-start-fresh choice above. Any other 409 is treated as a server problem. |
| 429 | The same "too many wrong passwords" message |
| 503 | "This backup server is not set up for Google sign-in yet." |

A connection that cannot be made at all becomes "no internet connection" or "could not reach
that address", which is why `/v1/health` is worth having.

## The snapshot

One object per account, replaced whole. The app sends and expects:

```json
{
  "formatVersion": 1,
  "updatedAt": 1766000000000,
  "plan": [...], "medicines": [...], "sessions": [...],
  "doses": [...], "walks": [...], "daySteps": [...]
}
```

**The server must not read inside it.** It is held and handed back, and nothing else. Every
field in it is defined by `app/src/main/java/com/physiosaathi/sync/BackupJson.kt`, which is the
only place the format is written down.

It does **not** contain the password, the password hash, the security question's answer, or
anything from the camera. A backup is not a way to sign in.

## What a server must do

- **Hash passwords.** PBKDF2-HMAC-SHA256, a per-account random salt, and a constant-time
  comparison. Never store the password.
- **Limit wrong sign-in tries,** per email address whether or not it has an account, and per
  client. See `/v1/signin`.
- **Never join a Google sign-in to a password account by email alone.** See
  `/v1/signin/google`.
- **Scope every backup to its token's account.** The test that matters is
  `test_one_account_cannot_read_another_persons_backup`.
- **Expire tokens.** The reference server uses 24 hours.
- **Cap the body size.** The reference server allows 8 MB and answers `413` above that.
- **Serve https.** The app will not send health records in the clear.

## `DELETE /v1/backup`

Deletes the backup and keeps the account.

- **Headers:** `Authorization: Bearer <token>`
- **204** with no body, whether or not a backup was there. "Nothing to delete" and "deleted" are
  the same outcome to the person asking, and distinguishing them would let a token probe for
  whether an account has a backup.
- **401** without a valid token.

## `DELETE /v1/account`

Deletes the account, its backup and all of its tokens, in one transaction.

- **Headers:** `Authorization: Bearer <token>`
- **204** with no body.
- **401** without a valid token, and for every later request made with a token that belonged to
  the deleted account.

No grace period and no soft-delete flag: the rows go. Google Play requires an app that creates
accounts to offer this, and a server holding somebody's medical history should offer it anyway.

A token issued before the deletion must stop working immediately. If it did not, it would be a
key to whatever the next person to register the same email address stored
(`test_deleting_an_account_invalidates_its_tokens`).
