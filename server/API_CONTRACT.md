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
be indistinguishable.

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

## Status codes the app understands

| Code | What the app shows |
|---|---|
| 200–299 | Success |
| 401, 403 | "The server did not accept that email and password" |
| 409 | "That backup was made by a newer version of the app" |
| anything else | "Something went wrong on the server. Nothing was changed." |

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
- **Scope every backup to its token's account.** The test that matters is
  `test_one_account_cannot_read_another_persons_backup`.
- **Expire tokens.** The reference server uses 24 hours.
- **Cap the body size.** The reference server allows 8 MB and answers `413` above that.
- **Serve https.** The app will not send health records in the clear.
